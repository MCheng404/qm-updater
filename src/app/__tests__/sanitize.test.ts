import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  AUTOSTART_DELAY_MAX,
  DEFAULT_SETTINGS,
  SETTINGS_KEY,
  SETTINGS_VERSION,
  ignorePermanently,
  ignoreThisVersion,
  isItemIgnored,
  listIgnored,
  loadSettings,
  removeFromIgnore,
  sanitizeSettings,
  saveSettings,
} from '../app-settings';
import { DEFAULT_THEME, sanitizeTheme } from '../theme';
import { DEFAULT_FONT, FONT_SCALE_MAX_PCT, FONT_SCALE_MIN_PCT, sanitizeFont } from '../font';
import {
  DEFAULT_NOTIFY,
  NOTIFY_DURATION_MAX,
  NOTIFY_DURATION_MIN,
  movePosition,
  positionFromRatio,
  sanitizeNotifyPrefs,
} from '../notify-prefs';
import { DEFAULT_ONBOARDING, ONBOARDING_KEY, loadOnboarding, sanitizeOnboarding, saveOnboarding } from '../onboarding';
import { clampInt, isRecord, readJson, writeJson } from '../storage';

/** 内存版 localStorage，避免依赖 jsdom 且测试间互不污染 */
function createMemoryStorage(): Storage {
  const map = new Map<string, string>();
  return {
    get length() {
      return map.size;
    },
    clear: () => map.clear(),
    getItem: (k: string) => (map.has(k) ? map.get(k)! : null),
    key: (i: number) => Array.from(map.keys())[i] ?? null,
    removeItem: (k: string) => void map.delete(k),
    setItem: (k: string, v: string) => void map.set(k, String(v)),
  };
}

beforeEach(() => {
  vi.stubGlobal('localStorage', createMemoryStorage());
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('storage 基础工具', () => {
  it('isRecord 排除 null、数组与原始值', () => {
    expect(isRecord({})).toBe(true);
    expect(isRecord([])).toBe(false);
    expect(isRecord(null)).toBe(false);
    expect(isRecord('x')).toBe(false);
  });

  it('clampInt 夹取并回退非法值', () => {
    expect(clampInt(5, 0, 10, 3)).toBe(5);
    expect(clampInt(99, 0, 10, 3)).toBe(10);
    expect(clampInt(-5, 0, 10, 3)).toBe(0);
    expect(clampInt(4.6, 0, 10, 3)).toBe(5);
    expect(clampInt('7', 0, 10, 3)).toBe(7);
    expect(clampInt('abc', 0, 10, 3)).toBe(3);
    expect(clampInt(undefined, 0, 10, 3)).toBe(3);
  });

  it('损坏的 JSON 读取回退 null，写入可往返', () => {
    localStorage.setItem('bad', '{not json');
    expect(readJson('bad')).toBeNull();
    expect(writeJson('ok', { a: 1 })).toBe(true);
    expect(readJson('ok')).toEqual({ a: 1 });
  });
});

describe('app-settings：校验、迁移与向后兼容', () => {
  it('空 / 垃圾输入回退默认设置', () => {
    expect(sanitizeSettings(null)).toEqual(DEFAULT_SETTINGS);
    expect(sanitizeSettings('oops')).toEqual(DEFAULT_SETTINGS);
    expect(sanitizeSettings([1, 2])).toEqual(DEFAULT_SETTINGS);
  });

  it('旧版无 version 字段的数据可正常读取', () => {
    localStorage.setItem(
      SETTINGS_KEY,
      JSON.stringify({
        autoCheck: true,
        ignoreVersions: { 'winget:a': '1.0.0' },
        blacklist: ['npm:b', 'npm:b', ''],
        autostartDelay: 30,
      }),
    );
    const s = loadSettings();
    expect(s.autoCheck).toBe(true);
    expect(s.ignoreVersions).toEqual({ 'winget:a': '1.0.0' });
    expect(s.blacklist).toEqual(['npm:b']);
    expect(s.autostartDelay).toBe(30);
  });

  it('autostartDelay 越界被夹取，非法字段被丢弃', () => {
    expect(sanitizeSettings({ autostartDelay: 9999 }).autostartDelay).toBe(AUTOSTART_DELAY_MAX);
    expect(sanitizeSettings({ autostartDelay: -5 }).autostartDelay).toBe(0);
    const cleaned = sanitizeSettings({
      ignoreVersions: { ok: '2.0', bad: 123, '': '1.0' },
    });
    expect(cleaned.ignoreVersions).toEqual({ ok: '2.0' });
  });

  it('保存时附带版本号，并可被 loadSettings 读回', () => {
    const next = { ...DEFAULT_SETTINGS, autoCheck: true, autostartDelay: 15 };
    saveSettings(next);
    const raw = JSON.parse(localStorage.getItem(SETTINGS_KEY)!);
    expect(raw.version).toBe(SETTINGS_VERSION);
    expect(loadSettings()).toEqual(next);
  });

  it('忽略规则：版本变化后自动恢复、永久忽略持续生效', () => {
    let s = { ...DEFAULT_SETTINGS };
    s = ignoreThisVersion('npm:a', '1.2.0', s);
    expect(isItemIgnored('npm:a', '1.2.0', s)).toBe(true);
    expect(isItemIgnored('npm:a', '1.3.0', s)).toBe(false);

    s = ignorePermanently('pip:b', s);
    expect(isItemIgnored('pip:b', 'any', s)).toBe(true);
    expect(ignorePermanently('pip:b', s)).toBe(s); // 重复忽略返回原对象

    expect(listIgnored(s)).toEqual([
      { id: 'npm:a', kind: 'version', version: '1.2.0' },
      { id: 'pip:b', kind: 'permanent' },
    ]);

    s = removeFromIgnore('npm:a', s);
    s = removeFromIgnore('pip:b', s);
    expect(listIgnored(s)).toEqual([]);
    expect(isItemIgnored('npm:a', '1.2.0', s)).toBe(false);
  });
});

describe('theme / font / notify 校验', () => {
  it('theme：颜色小写化、圆角夹取、非法模式回退', () => {
    const t = sanitizeTheme({ accent: '#ABCDEF', radius: 100, mode: 'neon', text: 'red' });
    expect(t.accent).toBe('#abcdef');
    expect(t.text).toBe(DEFAULT_THEME.text);
    expect(t.radius).toBe(28);
    expect(t.mode).toBe(DEFAULT_THEME.mode);
    expect(sanitizeTheme(undefined)).toEqual(DEFAULT_THEME);
  });

  it('font：非法来源回退 builtin，缩放越界回退 1', () => {
    expect(sanitizeFont({ source: 'comic', scale: 5 }).source).toBe(DEFAULT_FONT.source);
    expect(sanitizeFont({ source: 'file', scale: 5, customPath: 'D:/a.ttf' })).toMatchObject({
      source: 'file',
      customPath: 'D:/a.ttf',
      scale: 1,
    });
    expect(sanitizeFont({ source: 'system', family: 'SimSun', scale: 1.2 })).toMatchObject({
      source: 'system',
      family: 'SimSun',
      scale: 1.2,
    });
    expect(FONT_SCALE_MIN_PCT).toBe(85);
    expect(FONT_SCALE_MAX_PCT).toBe(140);
  });

  it('notify：旧版缺 stack 字段可读，越界值被夹取', () => {
    const legacy = sanitizeNotifyPrefs({
      mode: 'app',
      position: 'top-left',
      durationMs: 999999,
      opacity: 1,
      maxStack: 99,
    });
    expect(legacy.mode).toBe('app');
    expect(legacy.position).toBe('top-left');
    expect(legacy.durationMs).toBe(NOTIFY_DURATION_MAX);
    expect(legacy.opacity).toBe(40);
    expect(legacy.maxStack).toBe(8);
    expect(legacy.stack).toBe('list');

    const short = sanitizeNotifyPrefs({ durationMs: 10 });
    expect(short.durationMs).toBe(NOTIFY_DURATION_MIN);
    expect(short).toMatchObject({ mode: 'native', position: 'bottom-right', stack: 'list' });
    expect(sanitizeNotifyPrefs(null)).toEqual(DEFAULT_NOTIFY);
  });

  it('通知位置：点击坐标换算与方向键移动', () => {
    expect(positionFromRatio(0.1, 0.1)).toBe('top-left');
    expect(positionFromRatio(0.5, 0.9)).toBe('bottom-center');
    expect(positionFromRatio(0.9, 0.4)).toBe('top-right');

    expect(movePosition('top-right', 'ArrowLeft')).toBe('top-center');
    expect(movePosition('top-right', 'ArrowRight')).toBe('top-right');
    expect(movePosition('bottom-left', 'ArrowDown')).toBe('bottom-left');
    expect(movePosition('bottom-left', 'ArrowUp')).toBe('top-left');
    expect(movePosition('top-center', 'Enter')).toBeNull();
    expect(movePosition('bottom-center', 'ArrowRight')).toBe('bottom-right');
  });
});

describe('onboarding 状态与向后兼容', () => {
  it('兼容旧的布尔值存储与对象存储', () => {
    expect(sanitizeOnboarding(true)).toEqual({ completed: true, completedAt: null });
    expect(sanitizeOnboarding({ completed: 'yes' })).toEqual(DEFAULT_ONBOARDING);
    expect(sanitizeOnboarding('garbage')).toEqual(DEFAULT_ONBOARDING);
    expect(sanitizeOnboarding({ completed: true, completedAt: '2026-01-01T00:00:00.000Z' })).toEqual({
      completed: true,
      completedAt: '2026-01-01T00:00:00.000Z',
    });
  });

  it('未完成引导时默认 completed=false，保存后可读回', () => {
    expect(loadOnboarding()).toEqual(DEFAULT_ONBOARDING);
    const s = { completed: true, completedAt: '2026-12-17T00:00:00.000Z' };
    expect(saveOnboarding(s)).toBe(true);
    expect(JSON.parse(localStorage.getItem(ONBOARDING_KEY)!)).toEqual(s);
    expect(loadOnboarding()).toEqual(s);
  });
});