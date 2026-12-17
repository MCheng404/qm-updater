/**
 * Pinia stores：主题、应用设置、首次启动引导。
 *
 * 跨窗口同步模式（与旧版一致，但收拢到 store 里）：
 * - 本地修改 → commit()：应用 + 落盘 + emit Tauri 事件广播给其它窗口
 * - 收到广播 → applyRemote()：只应用 + 落盘，**不再广播**（避免多窗口回声环）
 */

import { defineStore } from 'pinia';
import { ref } from 'vue';
import { emit } from '@tauri-apps/api/event';
import {
  DEFAULT_THEME,
  PRESETS,
  RADIUS_MAX,
  RADIUS_MIN,
  applyMode,
  applyTheme,
  loadTheme,
  sanitizeTheme,
  saveTheme,
  type ThemeMode,
  type ThemeState,
} from './theme';
import {
  AUTOSTART_DELAY_MAX,
  AUTOSTART_DELAY_MIN,
  SETTINGS_CHANGED_EVENT,
  DEFAULT_SETTINGS,
  ignorePermanently,
  ignoreThisVersion,
  listIgnored,
  loadSettings,
  removeFromIgnore,
  sanitizeSettings,
  saveSettings,
  type AppSettings,
} from './app-settings';
import { loadOnboarding, saveOnboarding, type OnboardingState } from './onboarding';
import { clampInt } from './storage';

export const useThemeStore = defineStore('theme', () => {
  const state = ref<ThemeState>(loadTheme());

  /** 本地修改：应用 + 落盘 + 广播 */
  function commit(): void {
    applyTheme(state.value);
    saveTheme(state.value);
    void emit('theme-changed', JSON.parse(JSON.stringify(state.value))).catch(() => undefined);
  }

  /** 收到其它窗口的广播：规整后只应用，不广播 */
  function applyRemote(t: ThemeState): void {
    const clean = sanitizeTheme(t);
    state.value = applyMode(clean, clean.mode);
    applyTheme(state.value);
    saveTheme(state.value);
  }

  /* ---- 各项修改 ---- */

  function setPreset(id: string): void {
    const p = PRESETS.find((x) => x.id === id);
    if (!p) return;
    state.value = { ...state.value, presetId: p.id, accent: p.accent, text: p.text, dim: p.dim };
    commit();
  }

  function setColor(key: 'accent' | 'text' | 'dim', value: string): void {
    state.value = sanitizeTheme({ ...state.value, [key]: value, presetId: 'custom' });
    commit();
  }

  function resetColor(key: 'accent' | 'text' | 'dim'): void {
    const preset = PRESETS.find((p) => p.id === state.value.presetId) ?? PRESETS[0];
    state.value = { ...state.value, [key]: preset[key] };
    commit();
  }

  function setMode(mode: ThemeMode): void {
    state.value = applyMode(state.value, mode);
    commit();
  }

  function setRadius(v: number): void {
    state.value = { ...state.value, radius: clampInt(v, RADIUS_MIN, RADIUS_MAX, state.value.radius) };
    commit();
  }

  function setReduceMotion(v: boolean): void {
    state.value = { ...state.value, reduceMotion: v };
    commit();
  }

  function resetAll(): void {
    state.value = applyMode({ ...DEFAULT_THEME }, DEFAULT_THEME.mode);
    commit();
  }

  /** 系统主题变化且处于跟随模式时，就地重新应用（不广播，各窗口各自监听） */
  function reapplyIfSystem(): void {
    if (state.value.mode !== 'system') return;
    // 重新按当前系统模式校正默认文字色（深↔浅切换时白字/黑字要跟着换），
    // 自定义配色不受影响 —— applyMode 只改仍是默认值的那两个字段。
    state.value = applyMode(state.value, 'system');
    applyTheme(state.value);
    saveTheme(state.value);
  }

  return {
    state,
    commit,
    applyRemote,
    setPreset,
    setColor,
    resetColor,
    setMode,
    setRadius,
    setReduceMotion,
    resetAll,
    reapplyIfSystem,
  };
});

export const useAppSettingsStore = defineStore('appSettings', () => {
  const state = ref<AppSettings>(loadSettings());

  function commit(): void {
    saveSettings(state.value);
    void emit(SETTINGS_CHANGED_EVENT, JSON.parse(JSON.stringify(state.value))).catch(
      () => undefined,
    );
  }

  function applyRemote(s: AppSettings): void {
    state.value = sanitizeSettings(s);
  }

  /* ---- 各项修改 ---- */

  function setAutoCheck(v: boolean): void {
    state.value = { ...state.value, autoCheck: v };
    commit();
  }

  function setAutostartDelay(v: number): void {
    state.value = {
      ...state.value,
      autostartDelay: clampInt(v, AUTOSTART_DELAY_MIN, AUTOSTART_DELAY_MAX, state.value.autostartDelay),
    };
    commit();
  }

  function ignoreVersion(itemId: string, latestVersion: string): void {
    state.value = ignoreThisVersion(itemId, latestVersion, state.value);
    commit();
  }

  function ignoreForever(itemId: string): void {
    state.value = ignorePermanently(itemId, state.value);
    commit();
  }

  function removeIgnore(itemId: string): void {
    state.value = removeFromIgnore(itemId, state.value);
    commit();
  }

  const ignoredList = () => listIgnored(state.value);

  return {
    state,
    commit,
    applyRemote,
    setAutoCheck,
    setAutostartDelay,
    ignoreVersion,
    ignoreForever,
    removeIgnore,
    ignoredList,
  };
});

/**
 * 首次启动引导状态。
 * - maybeStartFirstRun()：正常启动且未完成过引导时自动进入（开机自启动静默模式不调用）
 * - open()：从设置页重新进入引导
 * - close()：从设置页重进时直接关闭（不改变已完成状态，已做的修改即时生效）
 * - complete()：完成/跳过引导，持久化标记后关闭
 */
export const useOnboardingStore = defineStore('onboarding', () => {
  const state = ref<OnboardingState>(loadOnboarding());
  const active = ref(false);
  /** 本次是否为首次启动自动进入（首启时引导独占窗口，不挂载主视图） */
  const firstRun = ref(false);

  function maybeStartFirstRun(): void {
    if (state.value.completed) return;
    firstRun.value = true;
    active.value = true;
  }

  function open(): void {
    firstRun.value = false;
    active.value = true;
  }

  function close(): void {
    active.value = false;
    firstRun.value = false;
  }

  function complete(): void {
    state.value = { completed: true, completedAt: new Date().toISOString() };
    saveOnboarding(state.value);
    active.value = false;
    firstRun.value = false;
  }

  return { state, active, firstRun, maybeStartFirstRun, open, close, complete };
});

export { DEFAULT_SETTINGS };