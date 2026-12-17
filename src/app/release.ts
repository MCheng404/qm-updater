/**
 * 「关于」页的 GitHub 发布版本选择（纯函数，可单测）。
 *
 * 为什么必须筛：本仓库同时发布 Android 版，tag 形如 `app-v3.1.4`，
 * 且全部标记为 prerelease=false / draft=false —— /releases/latest 必定返回 Android 版。
 * 桌面版 tag 规则：`v<semver>`（v2.3.0 / v2.2.2 …），按该形状过滤再按 semver 取最大值。
 */
export interface ReleaseLike {
  tag_name?: unknown;
  html_url?: unknown;
  draft?: unknown;
  prerelease?: unknown;
  name?: unknown;
  body?: unknown;
}

export interface LatestRelease {
  tag: string;
  version: string;
  url?: string;
}

const DESKTOP_TAG_RE = /^v(\d+)\.(\d+)\.(\d+)(?:[-+][0-9A-Za-z.-]+)?$/;

/** 从 GitHub releases 数组里挑出最新的桌面版（排除 draft / prerelease / 非 v 开头的 Android tag） */
export function pickLatestDesktopRelease(releases: unknown): LatestRelease | null {
  if (!Array.isArray(releases)) return null;

  let best: LatestRelease | null = null;
  let bestKey: [number, number, number] | null = null;

  for (const rel of releases as ReleaseLike[]) {
    if (!rel || typeof rel !== 'object') continue;
    if (rel.draft === true || rel.prerelease === true) continue;
    const tag = typeof rel.tag_name === 'string' ? rel.tag_name.trim() : '';
    const m = DESKTOP_TAG_RE.exec(tag);
    if (!m) continue; // app-v3.1.4 等非桌面版在此被排除

    const key: [number, number, number] = [Number(m[1]), Number(m[2]), Number(m[3])];
    const isNewer =
      !bestKey ||
      key[0] > bestKey[0] ||
      (key[0] === bestKey[0] && key[1] > bestKey[1]) ||
      (key[0] === bestKey[0] && key[1] === bestKey[1] && key[2] > bestKey[2]);

    if (!best || isNewer) {
      best = {
        tag,
        version: `${m[1]}.${m[2]}.${m[3]}`,
        url: typeof rel.html_url === 'string' ? rel.html_url : undefined,
      };
      bestKey = key;
    }
  }
  return best;
}

/** 宽松比较 latest 是否高于 current（忽略前导 v，支持任意段数） */
export function isNewerVersion(latest: string, current: string): boolean {
  const parse = (v: string): number[] =>
    v
      .trim()
      .replace(/^v/i, '')
      .split(/[.\-+]/)
      .map((p) => Number.parseInt(p, 10))
      .map((n) => (Number.isFinite(n) ? n : 0));
  const a = parse(latest);
  const b = parse(current);
  const len = Math.max(a.length, b.length);
  for (let i = 0; i < len; i++) {
    const x = a[i] ?? 0;
    const y = b[i] ?? 0;
    if (x !== y) return x > y;
  }
  return false;
}