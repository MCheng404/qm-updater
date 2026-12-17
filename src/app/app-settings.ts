/**
 * 应用设置：启动自动检查 + 忽略列表（忽略此版本 / 永久忽略）+ 自启动延迟。
 * 存储在 localStorage，主窗口与设置窗口通过 Tauri 事件同步。
 *
 * 持久化格式带 `version` 字段（当前为 v2），读取时统一走 sanitizeSettings：
 * 缺字段/旧版本/脏数据都能兜底成合法结构，保证向后兼容。
 */

import { clampInt, isRecord, readJson, writeJson } from './storage';
import type { IgnoredEntry } from './types';

export const SETTINGS_KEY = 'qm-updater.settings';
export const SETTINGS_CHANGED_EVENT = 'app-settings-changed';
export const SETTINGS_VERSION = 2;

export const AUTOSTART_DELAY_MIN = 0;
export const AUTOSTART_DELAY_MAX = 120;

export interface AppSettings {
  /** 启动时自动检查更新 */
  autoCheck: boolean;
  /** 忽略指定版本：itemId -> 被忽略的版本号。版本号变化后自动恢复显示。 */
  ignoreVersions: Record<string, string>;
  /** 永久忽略黑名单：itemId 列表。 */
  blacklist: string[];
  /** 开机自启动检查延迟（秒）。自启动模式下等待网络就绪后再检查更新。 */
  autostartDelay: number;
}

export const DEFAULT_SETTINGS: Readonly<AppSettings> = Object.freeze({
  autoCheck: false,
  ignoreVersions: {},
  blacklist: [],
  autostartDelay: 10,
});

/** 把任意来源的未知数据（旧版 / 损坏 / 缺字段）规整为合法 AppSettings */
export function sanitizeSettings(input: unknown): AppSettings {
  const o = isRecord(input) ? input : {};

  const autoCheck = typeof o.autoCheck === 'boolean' ? o.autoCheck : DEFAULT_SETTINGS.autoCheck;

  const ignoreVersions: Record<string, string> = {};
  if (isRecord(o.ignoreVersions)) {
    for (const [id, ver] of Object.entries(o.ignoreVersions)) {
      if (id && typeof ver === 'string') ignoreVersions[id] = ver;
    }
  }

  const blacklist: string[] = [];
  if (Array.isArray(o.blacklist)) {
    const seen = new Set<string>();
    for (const id of o.blacklist) {
      if (typeof id === 'string' && id && !seen.has(id)) {
        seen.add(id);
        blacklist.push(id);
      }
    }
  }

  const autostartDelay = clampInt(
    o.autostartDelay,
    AUTOSTART_DELAY_MIN,
    AUTOSTART_DELAY_MAX,
    DEFAULT_SETTINGS.autostartDelay,
  );

  return { autoCheck, ignoreVersions, blacklist, autostartDelay };
}

/** 兼容旧版（无 version 字段）与 v2 数据 */
export function loadSettings(): AppSettings {
  return sanitizeSettings(readJson(SETTINGS_KEY));
}

export function saveSettings(s: AppSettings): void {
  writeJson(SETTINGS_KEY, {
    version: SETTINGS_VERSION,
    autoCheck: s.autoCheck,
    ignoreVersions: s.ignoreVersions,
    blacklist: s.blacklist,
    autostartDelay: s.autostartDelay,
  });
}

/** 判断一个更新项是否应被过滤（忽略此版本 或 永久忽略） */
export function isItemIgnored(
  itemId: string,
  latestVersion: string,
  s: AppSettings,
): boolean {
  if (s.blacklist.includes(itemId)) return true;
  const ignoredVer = s.ignoreVersions[itemId];
  return Boolean(ignoredVer) && ignoredVer === latestVersion;
}

/** 忽略此版本：仅当最新版本号与当前一致时隐藏，版本变化后自动恢复 */
export function ignoreThisVersion(
  itemId: string,
  latestVersion: string,
  s: AppSettings,
): AppSettings {
  const next = { ...s, ignoreVersions: { ...s.ignoreVersions, [itemId]: latestVersion } };
  saveSettings(next);
  return next;
}

/** 永久忽略：加入黑名单 */
export function ignorePermanently(itemId: string, s: AppSettings): AppSettings {
  if (s.blacklist.includes(itemId)) return s;
  const next = { ...s, blacklist: [...s.blacklist, itemId] };
  saveSettings(next);
  return next;
}

/** 从忽略列表移除（同时清除版本忽略和永久忽略） */
export function removeFromIgnore(itemId: string, s: AppSettings): AppSettings {
  const nextIgnoreVersions = { ...s.ignoreVersions };
  delete nextIgnoreVersions[itemId];
  const nextBlacklist = s.blacklist.filter((id) => id !== itemId);
  const next = { ...s, ignoreVersions: nextIgnoreVersions, blacklist: nextBlacklist };
  saveSettings(next);
  return next;
}

/** 获取所有被忽略的条目（用于设置面板展示） */
export function listIgnored(s: AppSettings): IgnoredEntry[] {
  const out: IgnoredEntry[] = [];
  for (const [id, ver] of Object.entries(s.ignoreVersions)) {
    out.push({ id, kind: 'version', version: ver });
  }
  for (const id of s.blacklist) {
    if (!s.ignoreVersions[id]) {
      out.push({ id, kind: 'permanent' });
    }
  }
  return out;
}