/**
 * 首次启动引导状态：是否已完成引导（存在 localStorage，跨窗口同源共享）。
 *
 * 首次安装启动（未完成）时自动进入引导；完成后不再自动弹出，
 * 但可在「设置 → 设置引导」中随时重新打开。
 */

import { isRecord, readJson, writeJson } from './storage';

export const ONBOARDING_KEY = 'qm-updater.onboarding';

export interface OnboardingState {
  /** 是否已完成（或跳过）首次引导 */
  completed: boolean;
  /** 完成时间（ISO 字符串），仅用于记录 */
  completedAt: string | null;
}

export const DEFAULT_ONBOARDING: Readonly<OnboardingState> = Object.freeze({
  completed: false,
  completedAt: null,
});

/** 兼容旧数据（含早期可能写入的布尔值）与损坏 JSON */
export function sanitizeOnboarding(input: unknown): OnboardingState {
  if (typeof input === 'boolean') {
    return { completed: input, completedAt: null };
  }
  const o = isRecord(input) ? input : {};
  return {
    completed: o.completed === true,
    completedAt: typeof o.completedAt === 'string' ? o.completedAt : null,
  };
}

export function loadOnboarding(): OnboardingState {
  return sanitizeOnboarding(readJson(ONBOARDING_KEY));
}

export function saveOnboarding(s: OnboardingState): boolean {
  return writeJson(ONBOARDING_KEY, s);
}

export function isOnboardingCompleted(): boolean {
  return loadOnboarding().completed;
}