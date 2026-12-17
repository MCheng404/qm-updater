/**
 * 多语言支持（vue-i18n）。
 *
 * 语言包在 src/app/locales/ 下，与 Rust 侧 i18n.rs 的后端消息表相互独立
 * （后端日志文案仍由 Rust 产出，通过 set_language 命令同步当前语言）。
 *
 * 约定：
 * - 模板里用 {{ $t('key') }} / :title="$t('key')" 等，locale 变化时自动重渲染；
 * - 动态文案（含插值）用 $t('key', { name: value })，占位符为 {name} 形式；
 * - 跨窗口同步：一个窗口切换语言后通过 Tauri 事件 lang-changed 广播。
 */

import { createI18n } from 'vue-i18n';
import zhCN from './locales/zh-CN';
import enUS from './locales/en-US';

export type Lang = 'zh-CN' | 'en-US';

export const LANG_KEY = 'qm-updater.lang';

export const LANGS: Array<{ code: Lang; label: string; flag: string }> = [
  { code: 'zh-CN', label: '简体中文', flag: '🇨🇳' },
  { code: 'en-US', label: 'English', flag: '🇺🇸' },
];

/** 规范化语言代码：仅接受 zh-CN / en-US，其它回退英文 */
export function normalizeLang(input: unknown): Lang {
  return input === 'zh-CN' ? 'zh-CN' : 'en-US';
}

/** 检测系统语言：取系统首选语言（navigator.languages[0] → navigator.language），中文 → zh-CN，其它 → en-US */
export function detectSystemLang(): Lang {
  if (typeof navigator !== 'undefined') {
    const list =
      Array.isArray(navigator.languages) && navigator.languages.length > 0
        ? navigator.languages
        : [navigator.language];
    const primary = list.find((l): l is string => typeof l === 'string' && l.length > 0);
    if (primary && primary.toLowerCase().startsWith('zh')) return 'zh-CN';
  }
  return 'en-US';
}

/** 默认跟随系统语言；仅当用户在设置页手动选择过语言（localStorage 有有效记录）时才使用已保存值 */
export function detectLang(): Lang {
  try {
    const saved = localStorage.getItem(LANG_KEY);
    if (saved === 'zh-CN' || saved === 'en-US') return saved;
  } catch {
    /* ignore */
  }
  return detectSystemLang();
}

export const i18n = createI18n({
  legacy: false,
  locale: detectLang(),
  fallbackLocale: 'zh-CN',
  messages: {
    'zh-CN': zhCN,
    'en-US': enUS,
  },
});
