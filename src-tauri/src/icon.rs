//! Windows 应用图标解析与提取。
//!
//! 设计结论（基于 2026-12-21 对 winget-cli / UniGetUI / viap 等实现的调研）：
//!  1. winget-pkgs 的 GitHub raw YAML 几乎不包含 `Icons`（图标由源流水线注入），
//!     且 `winget export` 单次耗时可达十几秒 —— 旧的「拉 raw YAML 找 IconUrl」链路
//!     既慢又几乎不可能命中，故移除。
//!  2. 已安装应用的真实图标应优先从本机取：注册表 Uninstall（ARP）`DisplayIcon`
//!     （MSI 缺失时回退 `MsiGetProductInfoW(ProductIcon)`）+ 开始菜单 `.lnk`
//!     （`IconLocation` → `TargetPath`）。
//!  3. 提取用 `SHDefExtractIconW`（支持负资源 ID、显式尺寸）→ `PrivateExtractIconsW`
//!     → `ExtractAssociatedIcon` 逐级回退；位图走 `GetIconInfo` + `GetDIBits`
//!     手工拷 ARGB，避免 .NET Framework 下 `Icon.ToBitmap()` 的透明区变黑底问题。
//!  4. 名称匹配只做「归一化精确 → 单向（带长度保护的）前缀」，绝不做短名双向
//!     contains（旧实现里 "Git" 会误配 "GitHub CLI"、短名误配 "微信输入法"）。
//!  5. 图标按「路径 + 索引 + mtime + 大小」哈希落盘缓存（`.b64`），exe 升级后
//!     mtime 变化自然换 key；ARP/快捷方式索引单独缓存，避免每次重新扫描。

use crate::model::{Source, UpdateItem};
use crate::util::run_powershell;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::hash::{Hash, Hasher};
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};

/// 输出图标边长（前端瓷片 34px，按 200%+ DPI 预留清晰度）
const ICON_OUT_SIZE: i32 = 96;
/// 索引 / 图标缓存格式版本：结构变更时递增即可让旧缓存自动失效
const CACHE_VERSION: u32 = 3;
/// ARP / 快捷方式索引缓存有效期（秒）
const INDEX_TTL_SECS: u64 = 12 * 3600;
const INDEX_TIMEOUT_SECS: u64 = 30;
const EXTRACT_TIMEOUT_SECS: u64 = 30;

/// PowerShell 脚本 — 只扫描元数据，不提取图标：
///  - 四个 Uninstall 根（HKLM/HKCU × 64/32 位视图），过滤系统组件 / 更新项 / 不可见项；
///  - MSI 条目缺 DisplayIcon 时用 MsiGetProductInfoW 取 ARP 缓存图标；
///  - 扫描公共/用户开始菜单 `.lnk`，记录 IconLocation 与 TargetPath。
///
/// 输出 JSON 数组：`[{name, publisher, icon, source, target}]`
const PS_INDEX: &str = r##"
$ErrorActionPreference = 'SilentlyContinue'
$out = New-Object System.Collections.Generic.List[object]

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;
public static class QmMsiIcon {
    [DllImport("msi.dll", CharSet = CharSet.Unicode)]
    private static extern uint MsiGetProductInfoW(string product, string prop, StringBuilder buf, ref uint len);
    public static string ProductIcon(string product) {
        try {
            uint len = 1024;
            StringBuilder sb = new StringBuilder(1024);
            uint r = MsiGetProductInfoW(product, "ProductIcon", sb, ref len);
            return r == 0 ? sb.ToString() : "";
        } catch { return ""; }
    }
}
'@

$roots = @(
  'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*',
  'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*',
  'HKCU:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*',
  'HKCU:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*'
)

foreach ($root in $roots) {
  Get-ItemProperty -Path $root -ErrorAction SilentlyContinue | ForEach-Object {
    $dn = $_.DisplayName
    if (-not ($dn -is [string]) -or -not $dn.Trim()) { return }
    if ($_.SystemComponent -eq 1) { return }
    if ($_.NoDisplay -eq 1) { return }
    if ($_.ParentKeyName) { return }
    if ($_.ReleaseType -and ($_.ReleaseType -match 'Update|Hotfix')) { return }
    $keyName = [string]$_.PSChildName
    if ($keyName -match '^KB\d+') { return }

    $icon = [string]$_.DisplayIcon
    if ((-not $icon -or -not $icon.Trim()) -and ($_.WindowsInstaller -eq 1 -or ($keyName -match '^\{[0-9A-Fa-f\-]{36}\}$'))) {
      $prodIcon = [QmMsiIcon]::ProductIcon($keyName)
      if ($prodIcon) { $icon = $prodIcon }
    }

    $out.Add([PSCustomObject]@{
      name = $dn.Trim()
      publisher = [string]$_.Publisher
      icon = [string]$icon
      source = 'arp'
      target = ''
    })
  }
}

$shell = New-Object -ComObject WScript.Shell
$dirs = @(
  "$env:ProgramData\Microsoft\Windows\Start Menu\Programs",
  "$env:APPDATA\Microsoft\Windows\Start Menu\Programs"
)
foreach ($dir in $dirs) {
  if (-not (Test-Path -LiteralPath $dir)) { continue }
  Get-ChildItem -LiteralPath $dir -Recurse -Filter '*.lnk' -ErrorAction SilentlyContinue | ForEach-Object {
    try {
      $name = $_.BaseName
      if (-not $name) { return }
      if ($name -match '^(卸载|Uninstall)') { return }
      $link = $shell.CreateShortcut($_.FullName)
      $target = [string]$link.TargetPath
      $loc = [string]$link.IconLocation
      if (-not $target.Trim() -and (-not $loc.Trim() -or $loc.Trim() -eq ',0')) { return }
      $out.Add([PSCustomObject]@{
        name = $name
        publisher = ''
        icon = $loc
        source = 'lnk'
        target = $target
      })
    } catch {}
  }
}

# MSIX / Store 应用：ARP 里没有这些条目，读 AppxManifest.xml 的 Logo 资源
try {
  Get-AppxPackage -ErrorAction SilentlyContinue | ForEach-Object {
    try {
      if ($_.IsFramework) { return }
      if ([string]$_.Name -match 'ShareTarget$') { return }
      $dir = [string]$_.InstallLocation
      if (-not $dir -or -not (Test-Path -LiteralPath $dir)) { return }
      $manifest = Join-Path $dir 'AppxManifest.xml'
      if (-not (Test-Path -LiteralPath $manifest)) { return }
      [xml]$xml = Get-Content -LiteralPath $manifest -Raw -Encoding UTF8 -ErrorAction Stop
      $displayName = [string]$xml.Package.Properties.DisplayName
      if (-not $displayName -or $displayName -match '^ms-resource:') { return }
      $logoRel = $null
      foreach ($a in @($xml.Package.Applications.Application)) {
        foreach ($v in @($a.VisualElements)) {
          $s = [string]$v.Square44x44Logo
          if (-not $s) { $s = [string]$v.Square150x150Logo }
          if ($s) { $logoRel = $s; break }
        }
        if ($logoRel) { break }
      }
      if (-not $logoRel) { return }
      $rel = $logoRel -replace '/', '\'
      $iconPath = Join-Path $dir $rel
      if (-not (Test-Path -LiteralPath $iconPath)) {
        $relDir = Split-Path $rel -Parent
        $baseName = [IO.Path]::GetFileNameWithoutExtension($rel)
        $ext = [IO.Path]::GetExtension($rel)
        $searchDir = if ($relDir) { Join-Path $dir $relDir } else { $dir }
        $cand = Get-ChildItem -LiteralPath $searchDir -Filter ($baseName + '.*' + $ext) -ErrorAction SilentlyContinue |
          Sort-Object Length -Descending | Select-Object -First 1
        if ($cand) { $iconPath = $cand.FullName }
      }
      if (-not (Test-Path -LiteralPath $iconPath)) { return }
      $out.Add([PSCustomObject]@{
        name = $displayName.Trim()
        publisher = [string]$xml.Package.Properties.PublisherDisplayName
        icon = $iconPath
        source = 'msix'
        target = ''
      })
    } catch {}
  }
} catch {}

ConvertTo-Json -InputObject @($out.ToArray()) -Depth 3 -Compress
"##;

/// PowerShell 脚本 — 按 `[{key, path, index}]` 批量提取图标并输出 PNG base64。
///
/// 占位符 `__SPECS_JSON__` 由 Rust 侧替换为 JSON 数组（单引号字面量，不展开 `$`）。
/// 提取优先级：SHDefExtractIconW → PrivateExtractIconsW → ExtractAssociatedIcon；
/// `.png/.jpg/.bmp` 走 System.Drawing 解码。
const PS_EXTRACT: &str = r##"
$ErrorActionPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.Drawing

Add-Type -ReferencedAssemblies System.Drawing -TypeDefinition @'
using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;

public static class QmIconExtractor {
    [DllImport("shell32.dll", CharSet = CharSet.Unicode)]
    private static extern int SHDefExtractIconW(string pszIconFile, int iIndex, uint uIconSize,
        out IntPtr phiconLarge, out IntPtr phiconSmall, uint nIconSize);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern uint PrivateExtractIconsW(string lpszFile, int nIconIndex, int cxIcon, int cyIcon,
        IntPtr[] phicon, uint[] piconid, uint nIcons, uint flags);

    [DllImport("user32.dll")]
    private static extern bool DestroyIcon(IntPtr hIcon);

    [DllImport("user32.dll")]
    private static extern bool GetIconInfo(IntPtr hIcon, out ICONINFO piconinfo);

    [DllImport("user32.dll")]
    private static extern bool DrawIconEx(IntPtr hdc, int x, int y, IntPtr hIcon, int cx, int cy, uint step, IntPtr fg, uint flags);

    [DllImport("gdi32.dll")]
    private static extern bool GetObject(IntPtr hObject, int nCount, out BITMAP lpBitmap);

    [DllImport("gdi32.dll")]
    private static extern int GetDIBits(IntPtr hdc, IntPtr hbm, uint start, uint cLines, byte[] lpvBits, ref BITMAPINFOHEADER lpbmi, uint usage);

    [DllImport("gdi32.dll")]
    private static extern bool DeleteObject(IntPtr hObject);

    [DllImport("user32.dll")]
    private static extern IntPtr GetDC(IntPtr hWnd);

    [DllImport("user32.dll")]
    private static extern int ReleaseDC(IntPtr hWnd, IntPtr hDC);

    [StructLayout(LayoutKind.Sequential)]
    private struct ICONINFO {
        public bool fIcon;
        public int xHotspot;
        public int yHotspot;
        public IntPtr hbmMask;
        public IntPtr hbmColor;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct BITMAP {
        public int bmType;
        public int bmWidth;
        public int bmHeight;
        public int bmWidthBytes;
        public ushort bmPlanes;
        public ushort bmBitsPixel;
        public IntPtr bmBits;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct BITMAPINFOHEADER {
        public uint biSize;
        public int biWidth;
        public int biHeight;
        public ushort biPlanes;
        public ushort biBitCount;
        public uint biCompression;
        public uint biSizeImage;
        public int biXPelsPerMeter;
        public int biYPelsPerMeter;
        public uint biClrUsed;
        public uint biClrImportant;
    }

    private static Bitmap HIconToBitmap(IntPtr hIcon) {
        ICONINFO ii;
        if (GetIconInfo(hIcon, out ii)) {
            try {
                Bitmap bmp = TryReadColor(ii);
                if (bmp != null) return bmp;
            } finally {
                if (ii.hbmColor != IntPtr.Zero) DeleteObject(ii.hbmColor);
                if (ii.hbmMask != IntPtr.Zero) DeleteObject(ii.hbmMask);
            }
        }
        return DrawFallback(hIcon, 64);
    }

    private static Bitmap TryReadColor(ICONINFO ii) {
        if (ii.hbmColor == IntPtr.Zero) return null;
        BITMAP bm;
        if (!GetObject(ii.hbmColor, Marshal.SizeOf(typeof(BITMAP)), out bm)) return null;
        int w = bm.bmWidth, h = bm.bmHeight;
        if (w <= 0 || h <= 0 || w > 1024 || h > 1024) return null;

        BITMAPINFOHEADER bi = new BITMAPINFOHEADER();
        bi.biSize = (uint)Marshal.SizeOf(typeof(BITMAPINFOHEADER));
        bi.biWidth = w;
        bi.biHeight = -h;
        bi.biPlanes = 1;
        bi.biBitCount = 32;
        bi.biCompression = 0;

        byte[] buf = new byte[w * h * 4];
        IntPtr screen = GetDC(IntPtr.Zero);
        int lines;
        try {
            lines = GetDIBits(screen, ii.hbmColor, 0, (uint)h, buf, ref bi, 0);
        } finally {
            ReleaseDC(IntPtr.Zero, screen);
        }
        if (lines == 0) return null;

        bool hasAlpha = false;
        for (int i = 3; i < buf.Length; i += 4) {
            if (buf[i] != 0) { hasAlpha = true; break; }
        }
        if (!hasAlpha) return null;

        Bitmap bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb);
        BitmapData data = bmp.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
        try {
            for (int y = 0; y < h; y++) {
                Marshal.Copy(buf, y * w * 4, new IntPtr(data.Scan0.ToInt64() + (long)y * data.Stride), w * 4);
            }
        } finally {
            bmp.UnlockBits(data);
        }
        return bmp;
    }

    private static Bitmap DrawFallback(IntPtr hIcon, int size) {
        Bitmap bmp = new Bitmap(size, size, PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(bmp)) {
            g.Clear(Color.Transparent);
            IntPtr hdc = g.GetHdc();
            try { DrawIconEx(hdc, 0, 0, hIcon, size, size, 0, IntPtr.Zero, 3); }
            finally { g.ReleaseHdc(hdc); }
        }
        return bmp;
    }

    public static Bitmap Resize(Bitmap src, int size) {
        if (src.Width == size && src.Height == size) return src;
        Bitmap dst = new Bitmap(size, size, PixelFormat.Format32bppArgb);
        using (Graphics g = Graphics.FromImage(dst)) {
            g.Clear(Color.Transparent);
            g.InterpolationMode = InterpolationMode.HighQualityBicubic;
            g.SmoothingMode = SmoothingMode.HighQuality;
            g.PixelOffsetMode = PixelOffsetMode.HighQuality;
            g.DrawImage(src, new Rectangle(0, 0, size, size), 0, 0, src.Width, src.Height, GraphicsUnit.Pixel);
        }
        src.Dispose();
        return dst;
    }

    // .exe / .dll / .ico 等：按资源索引（正数）或资源 ID（负数）提取
    public static Bitmap FromPe(string path, int index, int outSize) {
        IntPtr large = IntPtr.Zero, small = IntPtr.Zero;
        int hr = SHDefExtractIconW(path, index, 0, out large, out small, (uint)(256 | (256 << 16)));
        if (hr == 0 && large != IntPtr.Zero) {
            try { return Resize(HIconToBitmap(large), outSize); }
            finally {
                DestroyIcon(large);
                if (small != IntPtr.Zero) DestroyIcon(small);
            }
        }
        if (small != IntPtr.Zero) DestroyIcon(small);
        if (large != IntPtr.Zero) DestroyIcon(large);

        IntPtr[] hicons = new IntPtr[1];
        uint[] ids = new uint[1];
        uint n = PrivateExtractIconsW(path, index, 256, 256, hicons, ids, 1, 0);
        if (n >= 1 && hicons[0] != IntPtr.Zero) {
            try { return Resize(HIconToBitmap(hicons[0]), outSize); }
            finally { DestroyIcon(hicons[0]); }
        }
        return null;
    }

    public static Bitmap FromImageFile(string path, int outSize) {
        try {
            byte[] bytes = System.IO.File.ReadAllBytes(path);
            using (var ms = new System.IO.MemoryStream(bytes))
            using (Image img = Image.FromStream(ms)) {
                Bitmap raw = new Bitmap(img.Width, img.Height, PixelFormat.Format32bppArgb);
                using (Graphics g = Graphics.FromImage(raw)) {
                    g.Clear(Color.Transparent);
                    g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                    g.DrawImage(img, new Rectangle(0, 0, img.Width, img.Height));
                }
                return Resize(raw, outSize);
            }
        } catch { return null; }
    }

    public static Bitmap FromAssociated(string path, int outSize) {
        try {
            using (Icon ico = Icon.ExtractAssociatedIcon(path)) {
                if (ico == null) return null;
                Bitmap raw = new Bitmap(ico.Width, ico.Height, PixelFormat.Format32bppArgb);
                using (Graphics g = Graphics.FromImage(raw)) {
                    g.Clear(Color.Transparent);
                    g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                    g.DrawIcon(ico, new Rectangle(0, 0, ico.Width, ico.Height));
                }
                return Resize(raw, outSize);
            }
        } catch { return null; }
    }
}
'@

$outSize = __ICON_OUT_SIZE__
$specs = '__SPECS_JSON__' | ConvertFrom-Json
$out = New-Object System.Collections.Generic.List[object]

foreach ($s in @($specs)) {
  try {
    $path = [string]$s.path
    $key = [string]$s.key
    if (-not $path -or -not $key) { continue }
    if (-not (Test-Path -LiteralPath $path)) { continue }
    $idx = [int]$s.index
    $ext = [IO.Path]::GetExtension($path).ToLower()
    $bmp = $null
    if ($ext -in '.png','.jpg','.jpeg','.bmp','.webp') {
      $bmp = [QmIconExtractor]::FromImageFile($path, $outSize)
    } else {
      $bmp = [QmIconExtractor]::FromPe($path, $idx, $outSize)
      if (-not $bmp -and $idx -eq 0) {
        $bmp = [QmIconExtractor]::FromAssociated($path, $outSize)
      }
    }
    if (-not $bmp) { continue }
    $ms = New-Object System.IO.MemoryStream
    $bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
    $b64 = [Convert]::ToBase64String($ms.ToArray())
    $ms.Dispose(); $bmp.Dispose()
    $out.Add([PSCustomObject]@{ key = $key; png = $b64 })
  } catch {}
}

ConvertTo-Json -InputObject @($out.ToArray()) -Depth 3 -Compress
"##;

/// 默认品牌图标（SVG data URL），用于无法从本机匹配到图标的情况
mod default_icons {
    /// npm 品牌图标：红色圆角方块 + 白色 npm 文字
    pub const NPM: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Crect width='48' height='48' rx='8' fill='%23CB3837'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='14' font-weight='bold' fill='white' text-anchor='middle'%3Enpm%3C/text%3E%3C/svg%3E";

    /// pip 品牌图标：蓝色圆角方块 + 白色 pip 文字
    pub const PIP: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Crect width='48' height='48' rx='8' fill='%233776AB'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='14' font-weight='bold' fill='white' text-anchor='middle'%3Epip%3C/text%3E%3C/svg%3E";

    /// Agent 平台兜底图标：蓝紫渐变圆角方块 + 白色 AI 文字
    pub const AGENT: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%230EA5E9'/%3E%3Cstop offset='1' stop-color='%236366F1'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='14' font-weight='bold' fill='white' text-anchor='middle'%3EAI%3C/text%3E%3C/svg%3E";

    /// OpenClaw 品牌图标：紫色渐变圆角方块 + 白色 OC 文字
    pub const OPENCLAW: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%238B5CF6'/%3E%3Cstop offset='1' stop-color='%236366F1'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='13' font-weight='bold' fill='white' text-anchor='middle'%3EOC%3C/text%3E%3C/svg%3E";

    /// T3 Code：深灰蓝渐变 + 白色 T3
    pub const T3: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%23111827'/%3E%3Cstop offset='1' stop-color='%23334155'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='14' font-weight='bold' fill='white' text-anchor='middle'%3ET3%3C/text%3E%3C/svg%3E";

    /// WorkBuddy：青蓝渐变 + 白色 WB
    pub const WORKBUDDY: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%2306B6D4'/%3E%3Cstop offset='1' stop-color='%232563EB'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='13' font-weight='bold' fill='white' text-anchor='middle'%3EWB%3C/text%3E%3C/svg%3E";

    /// Claude：暖橙渐变 + 白色 C
    pub const CLAUDE: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%23E08A63'/%3E%3Cstop offset='1' stop-color='%23C15F3C'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='32' font-family='Arial,sans-serif' font-size='17' font-weight='bold' fill='white' text-anchor='middle'%3EC%3C/text%3E%3C/svg%3E";

    /// Claude Code：暖橙渐变 + 白色 CC
    pub const CLAUDE_CODE: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%23E08A63'/%3E%3Cstop offset='1' stop-color='%23C15F3C'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='13' font-weight='bold' fill='white' text-anchor='middle'%3ECC%3C/text%3E%3C/svg%3E";

    /// Antigravity：Google 风格四色渐变 + 白色 AG
    pub const ANTIGRAVITY: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%234285F4'/%3E%3Cstop offset='0.55' stop-color='%239B72CB'/%3E%3Cstop offset='1' stop-color='%23EA4335'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='13' font-weight='bold' fill='white' text-anchor='middle'%3EAG%3C/text%3E%3C/svg%3E";

    /// Codex CLI：深色渐变 + 绿色 CX
    pub const CODEX: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%230F172A'/%3E%3Cstop offset='1' stop-color='%231E293B'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='13' font-weight='bold' fill='%2334D399' text-anchor='middle'%3ECX%3C/text%3E%3C/svg%3E";

    /// Gemini CLI：Google 渐变 + 白色 G
    pub const GEMINI: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%234285F4'/%3E%3Cstop offset='0.5' stop-color='%239B72CB'/%3E%3Cstop offset='1' stop-color='%23EA4335'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='32' font-family='Arial,sans-serif' font-size='17' font-weight='bold' fill='white' text-anchor='middle'%3EG%3C/text%3E%3C/svg%3E";

    /// OpenCode：炭灰渐变 + 白色 OP
    pub const OPENCODE: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%2318181B'/%3E%3Cstop offset='1' stop-color='%233F3F46'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='13' font-weight='bold' fill='white' text-anchor='middle'%3EOP%3C/text%3E%3C/svg%3E";

    /// Qwen Code：紫色渐变 + 白色 Q
    pub const QWEN: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%237C3AED'/%3E%3Cstop offset='1' stop-color='%234F46E5'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='32' font-family='Arial,sans-serif' font-size='17' font-weight='bold' fill='white' text-anchor='middle'%3EQ%3C/text%3E%3C/svg%3E";

    /// GitHub Copilot CLI：深灰渐变 + 白色 CP
    pub const COPILOT: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Cdefs%3E%3ClinearGradient id='g' x1='0' y1='0' x2='1' y2='1'%3E%3Cstop offset='0' stop-color='%2324292F'/%3E%3Cstop offset='1' stop-color='%234B5563'/%3E%3C/linearGradient%3E%3C/defs%3E%3Crect width='48' height='48' rx='10' fill='url(%23g)'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='13' font-weight='bold' fill='white' text-anchor='middle'%3ECP%3C/text%3E%3C/svg%3E";

    /// winget 品牌图标：蓝色圆角方块 + 白色 winget 文字
    pub const WINGET: &str = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 48 48'%3E%3Crect width='48' height='48' rx='8' fill='%230078D4'/%3E%3Ctext x='24' y='30' font-family='Arial,sans-serif' font-size='11' font-weight='bold' fill='white' text-anchor='middle'%3Ewinget%3C/text%3E%3C/svg%3E";
}

/// 单个 Agent 平台的品牌图标（由当前生效的 Agent 更新源直接填入 UpdateItem.icon）
pub fn agent_icon(kind: &str) -> &'static str {
    match kind {
        "openclaw" => default_icons::OPENCLAW,
        "t3" => default_icons::T3,
        "workbuddy" => default_icons::WORKBUDDY,
        "claude" => default_icons::CLAUDE,
        "claude_code" => default_icons::CLAUDE_CODE,
        "antigravity" => default_icons::ANTIGRAVITY,
        "codex" => default_icons::CODEX,
        "gemini" => default_icons::GEMINI,
        "opencode" => default_icons::OPENCODE,
        "qwen" => default_icons::QWEN,
        "copilot" => default_icons::COPILOT,
        _ => default_icons::AGENT,
    }
}

/// 根据源类型获取默认品牌图标
fn default_icon_for_source(source: Source) -> &'static str {
    match source {
        Source::Npm => default_icons::NPM,
        Source::Pip => default_icons::PIP,
        Source::Agent => default_icons::AGENT,
        Source::Winget => default_icons::WINGET,
    }
}

/* ============ 缓存路径 ============ */

fn cache_dir() -> Option<PathBuf> {
    let local = std::env::var("LOCALAPPDATA").ok()?;
    Some(PathBuf::from(local).join("qm-updater"))
}

fn index_cache_path() -> Option<PathBuf> {
    Some(cache_dir()?.join("icon-index.json"))
}

fn blob_cache_dir() -> Option<PathBuf> {
    Some(cache_dir()?.join("icon-blobs"))
}

/// 已安装应用索引条目（ARP 或开始菜单快捷方式）
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase", default)]
struct IndexedApp {
    /// DisplayName 或快捷方式名
    name: String,
    /// ARP Publisher（快捷方式为空）
    publisher: String,
    /// DisplayIcon / IconLocation 原始值
    icon: String,
    /// `arp` | `lnk`
    source: String,
    /// 快捷方式 TargetPath
    target: String,
}

#[derive(Debug, Serialize, Deserialize)]
struct IndexFile {
    version: u32,
    built_at: u64,
    apps: Vec<IndexedApp>,
}

fn now_unix() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

fn parse_json_list<T: serde::de::DeserializeOwned>(value: serde_json::Value) -> Vec<T> {
    match value {
        serde_json::Value::Array(items) => items
            .into_iter()
            .filter_map(|v| serde_json::from_value(v).ok())
            .collect(),
        serde_json::Value::Object(_) => serde_json::from_value(value)
            .ok()
            .into_iter()
            .collect(),
        _ => Vec::new(),
    }
}

fn read_index_file(require_fresh: bool) -> Option<Vec<IndexedApp>> {
    let path = index_cache_path()?;
    let text = std::fs::read_to_string(path).ok()?;
    let file: IndexFile = serde_json::from_str(&text).ok()?;
    if file.version != CACHE_VERSION {
        return None;
    }
    if require_fresh {
        let age = now_unix().saturating_sub(file.built_at);
        if age > INDEX_TTL_SECS {
            return None;
        }
    }
    if file.apps.is_empty() {
        return None;
    }
    Some(file.apps)
}

fn save_index_file(apps: &[IndexedApp]) {
    let Some(path) = index_cache_path() else { return };
    if let Some(parent) = path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    let file = IndexFile {
        version: CACHE_VERSION,
        built_at: now_unix(),
        apps: apps.to_vec(),
    };
    if let Ok(text) = serde_json::to_string(&file) {
        let _ = std::fs::write(path, text);
    }
}

/// 运行扫描脚本，返回 ARP + 快捷方式候选列表
fn scan_index_via_ps() -> Vec<IndexedApp> {
    let Ok(out) = run_powershell(PS_INDEX, INDEX_TIMEOUT_SECS) else {
        return Vec::new();
    };
    let trimmed = out.trim();
    if trimmed.is_empty() || trimmed == "null" || trimmed == "[]" {
        return Vec::new();
    }
    match serde_json::from_str::<serde_json::Value>(trimmed) {
        Ok(v) => parse_json_list::<IndexedApp>(v),
        Err(_) => Vec::new(),
    }
}

/// 取或构建索引；扫描失败时退回过期缓存（总比没有强）。
fn load_or_build_index() -> Vec<IndexedApp> {
    if let Some(cached) = read_index_file(true) {
        return cached;
    }
    let scanned = scan_index_via_ps();
    if !scanned.is_empty() {
        save_index_file(&scanned);
        return scanned;
    }
    read_index_file(false).unwrap_or_default()
}

/* ============ 图标数据缓存（内存 + 磁盘 .b64） ============ */

fn mem_icon_cache() -> &'static Mutex<HashMap<String, String>> {
    static CACHE: OnceLock<Mutex<HashMap<String, String>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

fn read_cached_icon(key: &str) -> Option<String> {
    if let Ok(map) = mem_icon_cache().lock() {
        if let Some(v) = map.get(key) {
            return Some(v.clone());
        }
    }
    let path = blob_cache_dir()?.join(format!("{}.b64", key));
    let text = std::fs::read_to_string(path).ok()?;
    let text = text.trim().to_string();
    if text.is_empty() {
        return None;
    }
    if let Ok(mut map) = mem_icon_cache().lock() {
        map.insert(key.to_string(), text.clone());
    }
    Some(text)
}

fn save_cached_icon(key: &str, b64: &str) {
    if let Ok(mut map) = mem_icon_cache().lock() {
        map.insert(key.to_string(), b64.to_string());
    }
    let Some(dir) = blob_cache_dir() else { return };
    let _ = std::fs::create_dir_all(&dir);
    let dest = dir.join(format!("{}.b64", key));
    if dest.exists() {
        return;
    }
    let tmp = dir.join(format!("{}.{}.tmp", key, std::process::id()));
    if std::fs::write(&tmp, b64).is_ok() && std::fs::rename(&tmp, &dest).is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
}

/// 以「小写路径 + 资源索引 + mtime + 大小 + 输出尺寸」生成缓存 key。
/// exe 升级后 mtime 变化 → 自动换 key，旧图标自然淘汰。
fn icon_cache_key(path: &Path, index: i32) -> Option<String> {
    let meta = std::fs::metadata(path).ok()?;
    if !meta.is_file() {
        return None;
    }
    let modified = meta.modified().ok()?;
    let dur = modified.duration_since(UNIX_EPOCH).ok()?;
    let mut h = std::collections::hash_map::DefaultHasher::new();
    CACHE_VERSION.hash(&mut h);
    ICON_OUT_SIZE.hash(&mut h);
    path.to_string_lossy().to_lowercase().hash(&mut h);
    index.hash(&mut h);
    dur.as_secs().hash(&mut h);
    dur.subsec_nanos().hash(&mut h);
    meta.len().hash(&mut h);
    Some(format!("{:016x}", h.finish()))
}

/* ============ DisplayIcon / IconLocation 解析 ============ */

/// 展开 `%VAR%` 形式的环境变量（未定义的原样保留）
fn expand_env_vars(input: &str) -> String {
    let chars: Vec<char> = input.chars().collect();
    let mut out = String::with_capacity(input.len());
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '%' {
            if let Some(rel) = chars[i + 1..].iter().position(|&c| c == '%') {
                let end = i + 1 + rel;
                if end > i + 1 {
                    let name: String = chars[i + 1..end].iter().collect();
                    if let Ok(val) = std::env::var(&name) {
                        out.push_str(&val);
                        i = end + 1;
                        continue;
                    }
                }
            }
        }
        out.push(chars[i]);
        i += 1;
    }
    out
}

/// 解析 DisplayIcon / IconLocation / TargetPath：
///  - 剥前导 `@`（Shell 间接字符串）；
///  - 展开 `%SystemRoot%` 等环境变量；
///  - 支持 `"C:\a b\app.exe",0`、`app.exe,-123`、`icon.ico`、`,0`（空路径 → None）；
///  - 索引为负表示资源 ID，原样保留；返回的路径**未做存在性检查**。
fn parse_icon_spec(raw: &str) -> Option<(PathBuf, i32)> {
    let mut s = raw.trim();
    if let Some(stripped) = s.strip_prefix('@') {
        s = stripped.trim();
    }
    if s.is_empty() {
        return None;
    }
    let expanded = expand_env_vars(s);
    let s = expanded.trim();
    if s.is_empty() {
        return None;
    }

    let mut index = 0i32;
    let path_part: &str;

    if let Some(rest) = s.strip_prefix('"') {
        // 引号包裹路径："C:\...\app.exe",0
        if let Some(endq) = rest.find('"') {
            let after = rest[endq + 1..].trim();
            if let Some(num) = after.strip_prefix(',') {
                if let Ok(v) = num.trim().parse::<i32>() {
                    index = v;
                }
            }
            path_part = &rest[..endq];
        } else {
            path_part = rest;
        }
    } else if let Some(pos) = s.rfind(',') {
        // 按最后一个逗号拆分，只有尾部能解析为整数时才视为索引
        let tail = s[pos + 1..].trim();
        if let Ok(v) = tail.parse::<i32>() {
            index = v;
            path_part = s[..pos].trim();
        } else {
            path_part = s;
        }
    } else {
        path_part = s;
    }

    let path_part = path_part.trim().trim_matches('"').trim();
    if path_part.is_empty() {
        return None;
    }
    let lower = path_part.to_ascii_lowercase();
    // 卸载命令行/msiexec 不是图标源
    if lower.ends_with("msiexec.exe") || lower.contains("msiexec.exe ") {
        return None;
    }
    Some((PathBuf::from(path_part), index))
}

fn looks_like_uninstaller(s: &str) -> bool {
    let l = s.to_lowercase();
    l.contains("unins") || l.contains("uninstall") || l.contains("卸载")
}

/// 把索引条目解析为「真实存在的图标文件 + 资源索引」。
/// 快捷方式优先 IconLocation，无效时回退 TargetPath。
fn resolve_app_icon(app: &IndexedApp) -> Option<(PathBuf, i32)> {
    let mut raw = app.icon.trim().to_string();
    if app.source == "lnk" {
        let loc_ok = parse_icon_spec(&raw)
            .map(|(p, _)| p.is_file())
            .unwrap_or(false);
        if !loc_ok && !app.target.trim().is_empty() {
            raw = app.target.clone();
        }
    }
    if raw.trim().is_empty() && !app.target.trim().is_empty() {
        raw = app.target.clone();
    }
    let (path, index) = parse_icon_spec(&raw)?;
    if !path.is_file() {
        return None;
    }
    // 带引号/空格但实际是目录（如 LLVM 的 DisplayIcon 指向安装目录）不作为图标
    if path.is_dir() {
        return None;
    }
    Some((path, index))
}

/* ============ 匹配逻辑 ============ */

/// 归一化：去掉括号及其内容（中英文括号/方括号），只保留 Unicode 字母数字并转小写。
/// 例："T3 Code (Beta) 0.1.12" → "t3code0112"；"微信输入法" → "微信输入法"。
fn normalize_name(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut depth = 0i32;
    for ch in s.chars() {
        match ch {
            '(' | '（' | '[' | '【' | '{' => {
                depth += 1;
                continue;
            }
            ')' | '）' | ']' | '】' | '}' => {
                if depth > 0 {
                    depth -= 1;
                }
                continue;
            }
            _ => {}
        }
        if depth > 0 {
            continue;
        }
        if ch.is_alphanumeric() {
            for lc in ch.to_lowercase() {
                out.push(lc);
            }
        }
    }
    out
}

fn char_len(s: &str) -> usize {
    s.chars().count()
}

/// 候选别名与目标名的匹配分：
///  - 归一化完全相等：1.0
///  - 候选名以目标名开头（ARP 名 = 包名 + 版本/edition 后缀）：0.90，目标名至少 4 字符
///  - 目标名以候选名开头（winget 名带版本尾巴）：0.86，候选名至少 4 字符
///
/// 刻意不做双向 contains："Git" 不会命中 "GitHub Desktop" / "GitHub CLI"，
/// "微信" 不会命中 "微信输入法"。
fn alias_score(target: &str, candidate: &str) -> Option<f64> {
    if target.is_empty() || candidate.is_empty() {
        return None;
    }
    if target == candidate {
        return Some(1.0);
    }
    let tl = char_len(target);
    let cl = char_len(candidate);
    if tl >= 4 && cl > tl && candidate.starts_with(target) {
        return Some(0.90);
    }
    if cl >= 4 && tl > cl && target.starts_with(candidate) {
        return Some(0.86);
    }
    None
}

/// 候选图标来源质量：可启动的快捷方式目标 > 普通 ARP 图标 > 卸载器图标
fn candidate_quality(app: &IndexedApp) -> i32 {
    if app.name.starts_with("卸载") || app.name.to_lowercase().starts_with("uninstall") {
        return 0;
    }
    let icon_uninst = looks_like_uninstaller(&app.icon);
    let target_uninst = looks_like_uninstaller(&app.target);
    match app.source.as_str() {
        "lnk" if !app.target.trim().is_empty() && !target_uninst => 3,
        "lnk" if target_uninst || icon_uninst => 1,
        "lnk" => 2,
        _ if icon_uninst => 1,
        _ => 2,
    }
}

#[derive(Debug, Clone)]
struct PreparedCandidate {
    /// 归属的显示名（用于调试/测试）
    name: String,
    /// 归一化后的候选别名（DisplayName / 快捷方式名 / 目标 exe 词干）
    aliases: Vec<String>,
    /// 归一化 Publisher
    publisher: String,
    /// 已解析且存在的图标规格
    spec: (PathBuf, i32),
    quality: i32,
}

fn prepare_candidates(apps: &[IndexedApp]) -> Vec<PreparedCandidate> {
    let mut out = Vec::new();
    for app in apps {
        let Some(spec) = resolve_app_icon(app) else {
            continue;
        };
        let mut aliases = Vec::new();
        let n = normalize_name(&app.name);
        if !n.is_empty() {
            aliases.push(n);
        }
        // 快捷方式目标 exe 词干（如 "Flydigi Space Station.exe" → "flydigispace station"）
        if app.source == "lnk" && !app.target.trim().is_empty() {
            let target_path = parse_icon_spec(&app.target)
                .map(|(p, _)| p)
                .unwrap_or_else(|| PathBuf::from(app.target.trim()));
            if let Some(stem) = target_path.file_stem().and_then(|s| s.to_str()) {
                let ns = normalize_name(stem);
                if !ns.is_empty() && !aliases.contains(&ns) {
                    aliases.push(ns);
                }
            }
        }
        if aliases.is_empty() {
            continue;
        }
        out.push(PreparedCandidate {
            name: app.name.clone(),
            aliases,
            publisher: normalize_name(&app.publisher),
            spec,
            quality: candidate_quality(app),
        });
    }
    out
}

/// 从条目提取匹配目标名：显示名 + winget 包 ID 的尾段（去 Publisher）。
/// 返回 (目标归一化名列表, Publisher 归一化名)。
fn item_targets(item: &UpdateItem) -> (Vec<String>, Option<String>) {
    let mut targets = Vec::new();
    let n = normalize_name(&item.name);
    if !n.is_empty() {
        targets.push(n);
    }

    let mut publisher = None;
    let raw_pkg = item.pkg_id.as_deref().unwrap_or("");
    let pkg = raw_pkg
        .strip_prefix("winget:")
        .unwrap_or(raw_pkg)
        .trim();
    if pkg.contains('.') {
        let segs: Vec<&str> = pkg.split('.').filter(|s| !s.is_empty()).collect();
        if segs.len() >= 2 {
            let pub_norm = normalize_name(segs[0]);
            if !pub_norm.is_empty() {
                publisher = Some(pub_norm);
            }
            let tail = normalize_name(&segs[1..].join(""));
            if char_len(&tail) >= 4 {
                targets.push(tail);
            }
            if let Some(last) = segs.last() {
                let last_n = normalize_name(last);
                if char_len(&last_n) >= 4 {
                    targets.push(last_n);
                }
            }
        }
    }

    targets.sort();
    targets.dedup();
    (targets, publisher)
}

/// 在候选中找最佳匹配；返回候选下标。低于阈值或并列不可分辨时返回 None。
fn best_match(item: &UpdateItem, candidates: &[PreparedCandidate]) -> Option<usize> {
    let (targets, publisher) = item_targets(item);
    if targets.is_empty() {
        return None;
    }

    let mut best: Option<(usize, f64, i32, bool)> = None;
    for (idx, cand) in candidates.iter().enumerate() {
        let mut score = 0.0f64;
        for t in &targets {
            for a in &cand.aliases {
                if let Some(s) = alias_score(t, a) {
                    if s > score {
                        score = s;
                    }
                }
            }
        }
        if score < 0.86 {
            continue;
        }
        // Publisher 仅用于同分排序，不改变名称匹配分（避免带 Publisher 的辅助包压过主程序）
        let pub_match = publisher
            .as_ref()
            .map(|p| char_len(p) >= 3 && cand.publisher.contains(p.as_str()))
            .unwrap_or(false);
        let better = match best {
            None => true,
            Some((_, bscore, bq, bpub)) => {
                if (score - bscore).abs() > 1e-6 {
                    score > bscore
                } else if cand.quality != bq {
                    cand.quality > bq
                } else {
                    pub_match && !bpub
                }
            }
        };
        if better {
            best = Some((idx, score, cand.quality, pub_match));
        }
    }
    best.map(|(idx, _, _, _)| idx)
}

/* ============ 批量提取 ============ */

/// 调 PowerShell 批量提取图标；返回 key → PNG base64（不含 `data:` 前缀）。
fn extract_icons_via_ps(specs: &HashMap<String, (PathBuf, i32)>) -> HashMap<String, String> {
    let mut out = HashMap::new();
    if specs.is_empty() {
        return out;
    }
    let mut list = Vec::with_capacity(specs.len());
    for (key, (path, index)) in specs {
        list.push(serde_json::json!({
            "key": key,
            "path": path.to_string_lossy(),
            "index": *index,
        }));
    }
    let Ok(json) = serde_json::to_string(&list) else {
        return out;
    };
    // 嵌入 PowerShell 单引号字面量：只需把 ' 翻倍
    let quoted = json.replace('\'', "''");
    let script = PS_EXTRACT
        .replace("__ICON_OUT_SIZE__", &ICON_OUT_SIZE.to_string())
        .replace("__SPECS_JSON__", &quoted);
    let Ok(output) = run_powershell(&script, EXTRACT_TIMEOUT_SECS) else {
        return out;
    };
    let trimmed = output.trim();
    if trimmed.is_empty() || trimmed == "null" || trimmed == "[]" {
        return out;
    }
    let Ok(value) = serde_json::from_str::<serde_json::Value>(trimmed) else {
        return out;
    };
    #[derive(Deserialize)]
    struct Entry {
        key: String,
        png: String,
    }
    for entry in parse_json_list::<Entry>(value) {
        if entry.key.is_empty() || entry.png.is_empty() {
            continue;
        }
        save_cached_icon(&entry.key, &entry.png);
        out.insert(entry.key, entry.png);
    }
    out
}

/// 异步命令版本，调用方传入 items，返回 id → data_url 映射。
/// 同时返回耗时（毫秒），方便前端调试。
///
/// 流程：
///  1. 读取/构建本机应用索引（ARP 注册表 + 开始菜单快捷方式，缓存 12h）；
///  2. 归一化精确/前缀匹配（不做短名 contains），只对命中的图标源提取；
///  3. 图标按「路径+索引+mtime+大小」缓存到内存与磁盘，未命中才起一次 PowerShell 批量提取；
///  4. 仍未命中的项回退来源品牌默认图标。
pub fn fetch_icons_blocking(items: &[UpdateItem]) -> (HashMap<String, String>, u128) {
    let started = SystemTime::now();
    let mut out: HashMap<String, String> = HashMap::new();

    let need: Vec<&UpdateItem> = items.iter().filter(|i| i.icon.is_none()).collect();
    if need.is_empty() {
        return (out, elapsed_ms(started));
    }

    let apps = load_or_build_index();
    let candidates = prepare_candidates(&apps);

    // 每个条目命中的图标规格：item.id → (cache_key, data_url?)
    let mut matched: Vec<(String, String)> = Vec::new(); // (item.id, cache_key)
    let mut pending: HashMap<String, (PathBuf, i32)> = HashMap::new();

    for item in &need {
        let Some(ci) = best_match(item, &candidates) else {
            continue;
        };
        let (path, index) = &candidates[ci].spec;
        let Some(key) = icon_cache_key(path, *index) else {
            continue;
        };
        if let Some(b64) = read_cached_icon(&key) {
            out.insert(item.id.clone(), format!("data:image/png;base64,{}", b64));
        } else {
            pending
                .entry(key.clone())
                .or_insert_with(|| (path.clone(), *index));
            matched.push((item.id.clone(), key));
        }
    }

    if !pending.is_empty() {
        let extracted = extract_icons_via_ps(&pending);
        for (item_id, key) in &matched {
            if let Some(b64) = extracted.get(key) {
                out.insert(item_id.clone(), format!("data:image/png;base64,{}", b64));
            }
        }
    }

    // 未命中的回退品牌默认图标
    for item in &need {
        if !out.contains_key(&item.id) {
            out.insert(
                item.id.clone(),
                default_icon_for_source(item.source).to_string(),
            );
        }
    }

    (out, elapsed_ms(started))
}

fn elapsed_ms(started: SystemTime) -> u128 {
    SystemTime::now()
        .duration_since(started)
        .map(|d| d.as_millis())
        .unwrap_or(0)
}

/// 主动刷新缓存（设置里手动触发）：清空索引与图标缓存后重新扫描，
/// 并尽量为所有扫描到的应用预提取图标（返回 name → PNG base64，不含 data 前缀）。
pub fn rebuild_cache() -> HashMap<String, String> {
    if let Some(dir) = blob_cache_dir() {
        let _ = std::fs::remove_dir_all(&dir);
    }
    if let Some(path) = index_cache_path() {
        let _ = std::fs::remove_file(&path);
    }
    // 清理旧版单 JSON base64 缓存（已废弃）
    if let Some(base) = cache_dir() {
        let _ = std::fs::remove_file(base.join("icon-cache.json"));
    }
    if let Ok(mut map) = mem_icon_cache().lock() {
        map.clear();
    }

    let apps = scan_index_via_ps();
    if apps.is_empty() {
        return HashMap::new();
    }
    save_index_file(&apps);

    let candidates = prepare_candidates(&apps);
    let mut pending: HashMap<String, (PathBuf, i32)> = HashMap::new();
    let mut key_by_name: Vec<(String, String)> = Vec::new();
    for cand in &candidates {
        let (path, index) = &cand.spec;
        let Some(key) = icon_cache_key(path, *index) else {
            continue;
        };
        pending
            .entry(key.clone())
            .or_insert_with(|| (path.clone(), *index));
        key_by_name.push((cand.name.clone(), key));
    }

    let extracted = extract_icons_via_ps(&pending);
    let mut out = HashMap::new();
    for (name, key) in key_by_name {
        if let Some(b64) = extracted.get(&key) {
            out.entry(name).or_insert_with(|| b64.clone());
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn item(name: &str, pkg_id: Option<&str>) -> UpdateItem {
        UpdateItem {
            id: format!("winget:{}", pkg_id.unwrap_or(name)),
            source: Source::Winget,
            name: name.to_string(),
            current: "1.0".into(),
            latest: "1.1".into(),
            tag: None,
            pkg_id: pkg_id.map(|s| s.to_string()),
            icon: None,
        }
    }

    fn cand(name: &str, publisher: &str, aliases: &[&str], quality: i32) -> PreparedCandidate {
        PreparedCandidate {
            name: name.to_string(),
            aliases: aliases.iter().map(|s| s.to_string()).collect(),
            publisher: normalize_name(publisher),
            spec: (PathBuf::from("C:/dummy/app.exe"), 0),
            quality,
        }
    }

    #[test]
    fn normalize_strips_brackets_versions_spaces() {
        assert_eq!(normalize_name("T3 Code (Beta) 0.1.12"), "t3code0112");
        assert_eq!(normalize_name("WizTree v4.33"), "wiztreev433");
        assert_eq!(normalize_name("7-Zip"), "7zip");
        assert_eq!(normalize_name("微信输入法"), "微信输入法");
        assert_eq!(normalize_name("Microsoft Visual Studio (x64) [Beta]"), "microsoftvisualstudio");
    }

    #[test]
    fn alias_score_blocks_short_substring() {
        assert_eq!(alias_score("git", "git"), Some(1.0));
        // "Git" 不能命中 "GitHub Desktop"
        assert_eq!(alias_score("git", "githubdesktop"), None);
        // 短中文名不因前缀命中长名
        assert_eq!(alias_score("微信", "微信输入法"), None);
        // 反向（winget 名带版本尾巴）允许，但要求候选名至少 4 字符
        assert_eq!(alias_score("wiztreev433", "wiztree"), Some(0.86));
        assert_eq!(alias_score("t3code0112", "t3code"), Some(0.86));
        // ARP 名 = 包名 + 后缀
        assert_eq!(alias_score("wiztree", "wiztreev433"), Some(0.90));
    }

    #[test]
    fn parse_icon_spec_variants() {
        let (p, i) = parse_icon_spec(r#""C:\Program Files\App\app.exe",0"#).unwrap();
        assert_eq!(p, PathBuf::from(r"C:\Program Files\App\app.exe"));
        assert_eq!(i, 0);

        let (p, i) = parse_icon_spec(r"C:\Windows\System32\shell32.dll,-154").unwrap();
        assert_eq!(p, PathBuf::from(r"C:\Windows\System32\shell32.dll"));
        assert_eq!(i, -154);

        let (p, i) = parse_icon_spec(r"C:\Program Files\Git\git-for-windows.ico").unwrap();
        assert_eq!(p, PathBuf::from(r"C:\Program Files\Git\git-for-windows.ico"));
        assert_eq!(i, 0);

        let (p, _) = parse_icon_spec(r"@%SystemRoot%\system32\shell32.dll,-154").unwrap();
        assert!(p.to_string_lossy().to_lowercase().ends_with("system32\\shell32.dll"));

        assert!(parse_icon_spec(",0").is_none());
        assert!(parse_icon_spec("").is_none());
        assert!(parse_icon_spec("msiexec.exe /I{ABC}").is_none());
    }

    #[test]
    fn item_targets_use_pkg_id_tail_and_publisher() {
        let (targets, publisher) = item_targets(&item("WizTree v4.33", Some("AntibodySoftware.WizTree")));
        assert!(targets.contains(&"wiztreev433".to_string()));
        assert!(targets.contains(&"wiztree".to_string()));
        assert_eq!(publisher.as_deref(), Some("antibodysoftware"));

        let (targets, _) = item_targets(&item("OBS Studio", Some("OBSProject.OBSStudio")));
        assert!(targets.contains(&"obsstudio".to_string()));

        let (targets, _) = item_targets(&item("Git", Some("Git.Git")));
        assert_eq!(targets, vec!["git".to_string()]);
    }

    #[test]
    fn git_does_not_match_github_cli() {
        let candidates = vec![
            cand("Git", "The Git Development Community", &["git"], 2),
            cand("GitHub Desktop", "GitHub, Inc.", &["githubdesktop"], 2),
        ];
        // "Git" 应精确命中 Git
        assert_eq!(best_match(&item("Git", Some("Git.Git")), &candidates), Some(0));

        // "GitHub CLI" 的候选里只有 GitHub Desktop（不同产品），应不命中而不是错配
        let hub = item("GitHub CLI", Some("GitHub.cli"));
        assert_eq!(best_match(&hub, &candidates), None);
    }

    #[test]
    fn chinese_names_do_not_cross_match() {
        let candidates = vec![
            cand("微信", "Tencent", &["微信"], 3),
            cand("微信输入法", "Tencent", &["微信输入法"], 2),
        ];
        assert_eq!(
            best_match(&item("微信", Some("Tencent.WeChat.Universal")), &candidates),
            Some(0)
        );
        assert_eq!(
            best_match(&item("微信输入法", Some("Tencent.WeType")), &candidates),
            Some(1)
        );
    }

    #[test]
    fn shortcut_target_stem_matches_pkg_id() {
        // 快捷方式名是中文「飞智空间站 4.0」，但目标 exe 词干是 Flydigi Space Station
        let candidates = vec![cand(
            "飞智空间站 4.0",
            "",
            &["飞智空间站40", "flydigispacestation"],
            3,
        )];
        let it = item("Flydigi Space Station 4.2.2.3", Some("Flydigi.FlydigiSpaceStation"));
        assert_eq!(best_match(&it, &candidates), Some(0));
    }

    #[test]
    fn uninstaller_icon_loses_to_launch_shortcut() {
        // 剪映：ARP 指向 uninst.exe，开始菜单快捷方式指向 JianyingPro.exe
        let candidates = vec![
            PreparedCandidate {
                name: "剪映专业版".into(),
                aliases: vec!["剪映专业版".into()],
                publisher: "".into(),
                spec: (PathBuf::from("C:/dummy/uninst.exe"), 0),
                quality: 1,
            },
            PreparedCandidate {
                name: "剪映专业版".into(),
                aliases: vec!["剪映专业版".into(), "jianyingpro".into()],
                publisher: "".into(),
                spec: (PathBuf::from("C:/dummy/JianyingPro.exe"), 0),
                quality: 3,
            },
        ];
        let it = item("剪映专业版", Some("ByteDance.JianyingPro"));
        assert_eq!(best_match(&it, &candidates), Some(1));
    }

    #[test]
    fn publisher_breaks_ties() {
        let candidates = vec![
            cand("Cloud Music", "NetEase", &["cloudmusic"], 2),
            cand("Cloud Music", "Other Company", &["cloudmusic"], 2),
        ];
        let it = item("网易云音乐", Some("NetEase.CloudMusic"));
        assert_eq!(best_match(&it, &candidates), Some(0));
    }

    /// 实机冒烟测试（仅本机手动运行）：
    /// cargo test --lib icon::tests::smoke_real_machine -- --ignored --nocapture
    #[test]
    #[ignore]
    fn smoke_real_machine() {
        let names: &[(&str, &str)] = &[
            ("123云盘", "123.123pan"),
            ("Flydigi Space Station 4.2.2.3", "Flydigi.FlydigiSpaceStation"),
            ("Ghost Downloader 版本 4.5.5", "XiaoYouChR.GhostDownloader"),
            ("Git", "Git.Git"),
            ("GitHub CLI", "GitHub.cli"),
            ("Google Chrome", "Google.Chrome.EXE"),
            ("ima", "Tencent.ima-copilot"),
            ("LLVM", "LLVM.LLVM"),
            ("Microsoft Teams", "Microsoft.Teams"),
            ("Microsoft Visual Studio Installer", "Microsoft.VisualStudio.2022.BuildTools"),
            ("OBS Studio", "OBSProject.OBSStudio"),
            ("Python 3.14.10 (64-bit)", "Python.Python.3.14"),
            ("Python Launcher", "Python.Launcher"),
            ("QQ", "Tencent.QQ.NT"),
            ("QuickLook", "QL-Win.QuickLook"),
            ("T3 Code (Beta) 0.1.12", "T3Tools.T3Code"),
            ("WinDbg", "Microsoft.WinDbg"),
            ("WizTree v4.33", "AntibodySoftware.WizTree"),
            ("WorkBuddy 5.12.1", "Tencent.WorkBuddy"),
            ("元宝", "Tencent.Yuanbao"),
            ("剪映专业版", "ByteDance.JianyingPro"),
            ("图吧工具箱CE (x64)", "luolangaga.tubatools"),
            ("微信", "Tencent.WeChat.Universal"),
            ("微信输入法", "Tencent.WeType"),
            ("汽水音乐", "ByteDance.SodaMusic"),
            ("网易云音乐", "NetEase.CloudMusic"),
        ];
        let items: Vec<UpdateItem> = names
            .iter()
            .map(|(n, id)| item(n, Some(id)))
            .collect();

        // 清空缓存，测冷启动
        if let Some(dir) = blob_cache_dir() {
            let _ = std::fs::remove_dir_all(&dir);
        }
        if let Some(path) = index_cache_path() {
            let _ = std::fs::remove_file(&path);
        }
        if let Ok(mut map) = mem_icon_cache().lock() {
            map.clear();
        }

        let t0 = std::time::Instant::now();
        let (out, ms) = fetch_icons_blocking(&items);
        eprintln!("cold fetch: {} icons in {} ms ({} ms reported)", out.len(), t0.elapsed().as_millis(), ms);
        let apps = load_or_build_index();
        let cands = prepare_candidates(&apps);
        for ((n, id), it) in names.iter().zip(items.iter()) {
            let key = format!("winget:{}", id);
            let v = out.get(&key).map(|s| s.as_str()).unwrap_or("");
            let kind = if v.starts_with("data:image/png") {
                format!("PNG {}B", v.len())
            } else if v.is_empty() {
                "MISSING".to_string()
            } else {
                "FALLBACK(svg)".to_string()
            };
            let src = best_match(it, &cands)
                .map(|ci| {
                    let c = &cands[ci];
                    format!(" <- '{}' [{},{}] q={}", c.name, c.spec.0.display(), c.spec.1, c.quality)
                })
                .unwrap_or_default();
            eprintln!("  {:40} => {}{}", n, kind, src);
        }

        // 热缓存二次调用
        let t1 = std::time::Instant::now();
        let (out2, ms2) = fetch_icons_blocking(&items);
        eprintln!("warm fetch: {} icons in {} ms ({} ms reported)", out2.len(), t1.elapsed().as_millis(), ms2);
    }
}