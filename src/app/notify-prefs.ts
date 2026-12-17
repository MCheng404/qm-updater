/**
 * 通知偏好的默认值、校验与读写（设置页、首次引导、通知窗口共用）。
 *
 * 实际持久化在 Rust 侧（%LOCALAPPDATA%\qm-updater\notify-prefs.json）；
 * 读取结果再经 sanitizeNotifyPrefs 兜底，保证旧版本/损坏文件不会把界面弄崩。
 */

import { ipc } from './api';
import { clampInt, isRecord } from './storage';
import type { NotifyPrefs } from './types';

export const NOTIFY_DURATION_MIN = 1500;
export const NOTIFY_DURATION_MAX = 12000;
export const NOTIFY_OPACITY_MIN = 40;
export const NOTIFY_OPACITY_MAX = 100;
export const NOTIFY_MAX_STACK_MIN = 1;
export const NOTIFY_MAX_STACK_MAX = 8;

export const DEFAULT_NOTIFY: Readonly<NotifyPrefs> = Object.freeze({
  mode: 'native',
  position: 'bottom-right',
  durationMs: 4500,
  opacity: 90,
  maxStack: 4,
  stack: 'list',
});

export const NOTIFY_POSITIONS = [
  'top-left',
  'top-center',
  'top-right',
  'bottom-left',
  'bottom-center',
  'bottom-right',
] as const;

export type NotifyPosition = (typeof NOTIFY_POSITIONS)[number];

/** 通知位置 → i18n key 片段 */
export const POS_KEY: Record<string, string> = {
  'top-left': 'topLeft',
  'top-center': 'topCenter',
  'top-right': 'topRight',
  'bottom-left': 'bottomLeft',
  'bottom-center': 'bottomCenter',
  'bottom-right': 'bottomRight',
};

export function isNotifyPosition(v: unknown): v is NotifyPosition {
  return typeof v === 'string' && (NOTIFY_POSITIONS as readonly string[]).includes(v);
}

/** 把任意来源数据规整为合法 NotifyPrefs（向后兼容旧配置） */
export function sanitizeNotifyPrefs(input: unknown): NotifyPrefs {
  const o = isRecord(input) ? input : {};
  return {
    mode: o.mode === 'app' ? 'app' : 'native',
    position: isNotifyPosition(o.position) ? o.position : DEFAULT_NOTIFY.position,
    durationMs: clampInt(
      o.durationMs,
      NOTIFY_DURATION_MIN,
      NOTIFY_DURATION_MAX,
      DEFAULT_NOTIFY.durationMs,
    ),
    opacity: clampInt(o.opacity, NOTIFY_OPACITY_MIN, NOTIFY_OPACITY_MAX, DEFAULT_NOTIFY.opacity),
    maxStack: clampInt(o.maxStack, NOTIFY_MAX_STACK_MIN, NOTIFY_MAX_STACK_MAX, DEFAULT_NOTIFY.maxStack),
    stack: o.stack === 'stacked' ? 'stacked' : 'list',
  };
}

export async function loadNotifyPrefs(): Promise<NotifyPrefs> {
  try {
    return sanitizeNotifyPrefs(await ipc.loadNotifyPrefs());
  } catch {
    return { ...DEFAULT_NOTIFY };
  }
}

export async function saveNotifyPrefs(prefs: NotifyPrefs): Promise<boolean> {
  try {
    await ipc.saveNotifyPrefs(sanitizeNotifyPrefs(prefs));
    return true;
  } catch {
    return false;
  }
}

/** 迷你位置图点击坐标（比例）→ 位置字符串（3×2 网格） */
export function positionFromRatio(x: number, y: number): NotifyPosition {
  const v = y < 0.5 ? 'top' : 'bottom';
  const h = x < 0.34 ? 'left' : x > 0.66 ? 'right' : 'center';
  return `${v}-${h}` as NotifyPosition;
}

/** 键盘方向键在 3×2 落点中的移动；不处理的键返回 null */
export function movePosition(pos: string, key: string): NotifyPosition | null {
  const [v, h] = pos.split('-');
  const colsH = ['left', 'center', 'right'];
  let ci = colsH.indexOf(h);
  if (ci < 0) ci = 2;
  let next: string | null = null;
  switch (key) {
    case 'ArrowLeft':
      next = `${v}-${colsH[Math.max(0, ci - 1)]}`;
      break;
    case 'ArrowRight':
      next = `${v}-${colsH[Math.min(2, ci + 1)]}`;
      break;
    case 'ArrowUp':
      next = `top-${colsH[ci]}`;
      break;
    case 'ArrowDown':
      next = `bottom-${colsH[ci]}`;
      break;
    default:
      break;
  }
  return isNotifyPosition(next) ? next : null;
}