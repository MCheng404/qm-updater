/**
 * 应用入口插件与跨窗口同步 composable。
 *
 * sharedPlugin：安装 Pinia 与 vue-i18n（各入口共用）。
 * useCrossWindowSync：每个窗口的 setup 里调用一次，负责：
 * - 初始应用主题 / 字体
 * - 监听 theme-changed / app-settings-changed / lang-changed / font-changed
 * - 语言切换时同步到 Rust 后端（set_language）并广播给其它窗口
 * - 系统主题变化时，跟随模式的窗口就地重新应用
 */

import { createPinia } from 'pinia';
import { onUnmounted, watch } from 'vue';
import type { App } from 'vue';
import { emit, listen, type UnlistenFn } from '@tauri-apps/api/event';
import { i18n, LANG_KEY, normalizeLang, type Lang } from './i18n';
import { applyTheme, sanitizeTheme, watchSystemTheme } from './theme';
import { applyFont, loadFont, watchFont } from './font';
import { SETTINGS_CHANGED_EVENT, type AppSettings } from './app-settings';
import { ipc } from './api';
import { useThemeStore, useAppSettingsStore } from './stores';
import type { ThemeState } from './theme';

export const sharedPlugin = {
  install(app: App): void {
    app.use(createPinia());
    app.use(i18n);
  },
};

export function useCrossWindowSync(): void {
  const theme = useThemeStore();
  const appSettings = useAppSettingsStore();
  const unlisteners: UnlistenFn[] = [];
  const cleanups: Array<() => void> = [];

  /** 监听 Tauri 事件（非 Tauri 环境下静默失败），卸载时统一注销 */
  function safeListen<T>(event: string, handler: (payload: T) => void): void {
    void listen<T>(event, (e) => handler(e.payload))
      .then((fn) => unlisteners.push(fn))
      .catch(() => undefined);
  }

  // 1. 初始应用主题与字体
  applyTheme(theme.state);
  applyFont(loadFont());

  // 2. 主题广播：其它窗口改主题 → 应用（数据规整在 store.applyRemote 里做）
  safeListen<ThemeState>('theme-changed', (t) => theme.applyRemote(sanitizeTheme(t)));

  // 3. 系统主题变化：跟随模式的窗口就地重新应用（各窗口各自监听，无需广播）
  cleanups.push(watchSystemTheme(() => theme.reapplyIfSystem()));

  // 4. 应用设置广播：设置页改忽略列表 / 自动检查 → 其它窗口应用
  safeListen<AppSettings>(SETTINGS_CHANGED_EVENT, (s) => appSettings.applyRemote(s));

  // 5. 字体广播：设置页换字体 → 其它窗口应用
  cleanups.push(watchFont((f) => applyFont(f)));

  // 6. 语言：本地切换 → 推送后端 + 广播；远端广播 → 应用（不再二次广播）
  const { locale } = i18n.global;
  let lastBroadcast: Lang = locale.value as Lang;

  watch(locale, (l) => {
    const lang = normalizeLang(l);
    document.documentElement.lang = lang;
    // 持久化（LANG_KEY 与旧版保持一致）
    try {
      localStorage.setItem(LANG_KEY, lang);
    } catch {
      /* 存储不可用时忽略 */
    }
    if (lang === lastBroadcast) return; // 来自远端广播，不再回声
    lastBroadcast = lang;
    void ipc.setLanguage(lang).catch(() => undefined);
    void emit('lang-changed', lang).catch(() => undefined);
  });

  safeListen<Lang>('lang-changed', (l) => {
    const lang = normalizeLang(l);
    if (lang === locale.value) return;
    lastBroadcast = lang;
    locale.value = lang;
    void ipc.setLanguage(lang).catch(() => undefined);
  });

  // 7. 启动即把当前语言推给后端（后端 setup 阶段就要产出日志文案）
  void ipc.setLanguage(locale.value).catch(() => undefined);

  onUnmounted(() => {
    for (const fn of unlisteners) fn();
    unlisteners.length = 0;
    for (const cleanup of cleanups) cleanup();
    cleanups.length = 0;
  });
}