/**
 * localStorage 安全读写工具。
 *
 * - 所有配置模块共用，统一吞掉「隐私模式 / 配额满 / 存储被禁用」等异常；
 * - 读取返回 unknown，交给各模块自己的 sanitize 函数校验（保证旧数据向后兼容）。
 */

export function readJson(key: string): unknown {
  try {
    const raw = localStorage.getItem(key);
    if (raw === null || raw === '') return null;
    return JSON.parse(raw) as unknown;
  } catch {
    return null;
  }
}

export function writeJson(key: string, value: unknown): boolean {
  try {
    localStorage.setItem(key, JSON.stringify(value));
    return true;
  } catch {
    return false;
  }
}

export function isRecord(v: unknown): v is Record<string, unknown> {
  return typeof v === 'object' && v !== null && !Array.isArray(v);
}

/** 把未知值夹到 [min, max] 的整数，非法时回退 fallback */
export function clampInt(v: unknown, min: number, max: number, fallback: number): number {
  const n = typeof v === 'number' ? v : Number(v);
  if (!Number.isFinite(n)) return fallback;
  return Math.min(max, Math.max(min, Math.round(n)));
}