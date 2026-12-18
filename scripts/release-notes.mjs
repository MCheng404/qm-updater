#!/usr/bin/env node
// 生成 GitHub Release 发行说明：更新日志 + 默认附带的「设备安装指导」表格。
// 表格中的链接直接指向本 tag 的 Release 资产下载地址，点击即可下载对应平台的安装包。
//
// 用法：
//   node scripts/release-notes.mjs --tag v2.5.4 --version 2.5.4 \
//     --variant release --repo MCheng404/qm-updater \
//     --changes-file CHANGES.md --output RELEASE_NOTES.md
import { readFileSync, writeFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

export const DEFAULT_REPO = 'MCheng404/qm-updater';

/** 生成指向某个 Release 资产的直接下载链接（兼容中文/空格文件名的 URL 编码） */
export function releaseAssetUrl(repo, tag, fileName) {
  return `https://github.com/${repo}/releases/download/${encodeURIComponent(tag)}/${encodeURIComponent(fileName)}`;
}

function assertValidInput({ tag, version, variant }) {
  if (!tag || !version) throw new Error('tag 和 version 不能为空');
  if (!/^v\d/.test(tag)) throw new Error(`tag 需以 v 开头：${tag}`);
  if (tag !== `v${version}`) throw new Error(`tag (${tag}) 与 version (${version}) 不一致`);
  if (variant !== 'release' && variant !== 'test') {
    throw new Error(`variant 只能是 release 或 test：${variant}`);
  }
}

/** 构建「设备安装指导」Markdown 区块（表格 + 安装提示） */
export function buildInstallGuide({ tag, version, variant = 'release', repo = DEFAULT_REPO }) {
  assertValidInput({ tag, version, variant });

  const link = (fileName) => `[${fileName}](${releaseAssetUrl(repo, tag, fileName)})`;
  const rows = (list) => list.map((cells) => `| ${cells.join(' | ')} |`).join('\n');
  const table = (headers, list) => [
    `| ${headers.join(' | ')} |`,
    `| ${headers.map(() => '---').join(' | ')} |`,
    rows(list),
  ].join('\n');

  const androidAssets = [
    ['arm64-v8a（推荐）', link(`qm-updater-${version}-arm64-v8a.apk`), '绝大多数 64 位 Android 手机 / 平板'],
    ['armeabi-v7a', link(`qm-updater-${version}-armeabi-v7a.apk`), '32 位 ARM 老设备、部分电视盒子'],
    ['x86_64', link(`qm-updater-${version}-x86_64.apk`), '64 位 x86 平板 / 模拟器'],
    ['x86', link(`qm-updater-${version}-x86.apk`), '32 位 x86 模拟器 / 旧设备'],
    ['universal（通用包）', link(`qm-updater-${version}-universal.apk`), '不确定架构时选它，兼容全部 ABI，体积最大'],
  ];

  const sections = [];
  const isTest = variant === 'test';
  sections.push(isTest ? '## 设备安装指导（测试版）' : '## 设备安装指导');
  sections.push(
    isTest
      ? `> 点击表格中的文件链接即可直接下载本测试版 \`${tag}\` 的对应文件。测试版仅提供 Windows x64 便携包与 Android 分包。`
      : `> 点击表格中的文件链接即可直接下载本版本 \`${tag}\` 的对应安装包。`,
  );

  if (isTest) {
    sections.push('### Windows 桌面端');
    sections.push(
      table(['设备类型', '直接下载', '说明'], [
        ['Windows x64（测试版便携包）', link(`qm-updater-${version}-x64.exe`), '免安装，下载后直接运行'],
      ]),
    );
  } else {
    sections.push('### Windows 桌面端');
    sections.push(
      table(['设备类型', '直接下载', '说明'], [
        ['Windows x64 安装版（推荐）', link(`qm-updater-${version}-x64-setup.exe`), '绝大多数 Intel / AMD 电脑，向导式安装'],
        ['Windows x64 便携版', link('qm-updater-x64.exe'), '免安装，下载后直接运行'],
        ['Windows ARM64 安装版', link(`qm-updater-${version}-arm64-setup.exe`), '骁龙等 ARM64 笔记本，向导式安装'],
        ['Windows ARM64 便携版', link('qm-updater-arm64.exe'), '免安装，下载后直接运行'],
      ]),
    );
  }

  sections.push('### Android 手机 / 平板（Android 8.0 及以上）');
  sections.push(table(['设备架构', '直接下载', '说明'], androidAssets));

  sections.push('### 校验文件');
  sections.push(
    table(['文件', '直接下载', '说明'], [
      ['SHA-256 校验和', link('SHA256SUMS.txt'), '全部发布文件的 SHA-256 校验值'],
    ]),
  );

  sections.push(
    [
      '**安装提示**',
      '- **Android**：下载对应架构 APK 后直接打开安装；系统询问时允许浏览器 / 文件管理器「安装未知应用」。已安装旧版且签名一致时可直接覆盖升级。',
      '- **Windows**：安装版双击按向导完成；便携版免安装直接运行。若 SmartScreen 提示，选择「更多信息 → 仍要运行」。',
      '- **校验**：Windows 可用 `Get-FileHash <文件> -Algorithm SHA256`，Linux / macOS 可用 `sha256sum <文件>`，与 `SHA256SUMS.txt` 中的值对照。',
    ].join('\n'),
  );

  return sections.join('\n\n');
}

/** 生成完整 Release 正文：更新日志 + 设备安装指导表 */
export function buildReleaseNotes({
  tag,
  version,
  variant = 'release',
  repo = DEFAULT_REPO,
  changes = '',
}) {
  assertValidInput({ tag, version, variant });

  const header = variant === 'test'
    ? '## Test build\n\n> 自动测试版：版本号为 CI 编号，非正式发布。'
    : "## What's Changed";
  const body = changes.trim();
  const parts = [header];
  if (body) parts.push(body);
  parts.push(buildInstallGuide({ tag, version, variant, repo }));
  return `${parts.join('\n\n')}\n`;
}

function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i++) {
    const token = argv[i];
    if (!token.startsWith('--')) throw new Error(`未知参数：${token}`);
    const key = token.slice(2);
    const value = argv[i + 1];
    if (value === undefined || value.startsWith('--')) throw new Error(`参数 ${token} 缺少值`);
    args[key] = value;
    i++;
  }
  return args;
}

function main() {
  const args = parseArgs(process.argv.slice(2));
  if (!args.tag || !args.version) {
    console.error('usage: node scripts/release-notes.mjs --tag vX.Y.Z --version X.Y.Z [--variant release|test] [--repo owner/repo] [--changes-file FILE] [--output FILE]');
    process.exit(1);
  }
  const changes = args['changes-file'] ? readFileSync(args['changes-file'], 'utf8') : '';
  const notes = buildReleaseNotes({
    tag: args.tag,
    version: args.version,
    variant: args.variant ?? 'release',
    repo: args.repo || DEFAULT_REPO,
    changes,
  });
  if (args.output) {
    writeFileSync(args.output, notes);
    console.log(`Release notes written to ${args.output}`);
  } else {
    process.stdout.write(notes);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    main();
  } catch (error) {
    console.error(error instanceof Error ? error.message : String(error));
    process.exit(1);
  }
}