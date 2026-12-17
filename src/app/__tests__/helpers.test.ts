import { afterEach, describe, expect, it, vi } from 'vitest';
import { errorMessage, shortError } from '../errors';
import { detectLang, detectSystemLang, normalizeLang } from '../i18n';
import { isNewerVersion, pickLatestDesktopRelease } from '../release';
import { VIEW_KEYS, isViewKey, parseView, viewHash } from '../router';
import zhCN from '../locales/zh-CN';
import enUS from '../locales/en-US';

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('i18n 语言检测：默认跟随系统，设置页手动选择优先', () => {
  it('无手动保存时跟随系统语言', () => {
    vi.stubGlobal('localStorage', { getItem: () => null });
    vi.stubGlobal('navigator', { language: 'zh-TW', languages: ['zh-TW', 'en'] });
    expect(detectSystemLang()).toBe('zh-CN');
    expect(detectLang()).toBe('zh-CN');

    vi.stubGlobal('navigator', { language: 'en-GB', languages: ['en-GB', 'zh'] });
    expect(detectSystemLang()).toBe('en-US');
    expect(detectLang()).toBe('en-US');
  });

  it('设置页保存过的语言优先生效，非法保存值回退系统', () => {
    vi.stubGlobal('navigator', { language: 'zh-CN', languages: ['zh-CN'] });
    vi.stubGlobal('localStorage', { getItem: () => 'en-US' });
    expect(detectLang()).toBe('en-US');
    vi.stubGlobal('localStorage', { getItem: () => 'fr-FR' });
    expect(detectLang()).toBe('zh-CN');
    expect(normalizeLang('fr-FR')).toBe('en-US');
  });
});

describe('引导精简后的 i18n 完整性', () => {
  it('新四步引导与设置页入口 key 在中英文中都存在', () => {
    const zh = zhCN as Record<string, string>;
    const en = enUS as Record<string, string>;
    for (const key of [
      'onboarding.stepAppearance',
      'onboarding.stepFont',
      'onboarding.stepGeneral',
      'onboarding.stepDone',
      'onboarding.welcomeTitle',
      'onboarding.welcomeDesc',
      'onboarding.fontTitle',
      'onboarding.fontDesc',
      'onboarding.generalTitle',
      'onboarding.generalDesc',
      'onboarding.notifyLabel',
      'onboarding.doneTitle',
      'onboarding.doneHint',
      'settings.sectionGuide',
      'settings.guideHint',
      'settings.reopenGuide',
    ]) {
      expect(zh[key], `zh 缺少 ${key}`).toBeTruthy();
      expect(en[key], `en 缺少 ${key}`).toBeTruthy();
    }
  });

  it('已删除的旧引导（语言选择/摘要）key 不再残留', () => {
    for (const removed of [
      'onboarding.langTitle',
      'onboarding.langHint',
      'onboarding.stepWelcome',
      'onboarding.stepStartup',
      'onboarding.stepNotify',
      'onboarding.summaryLanguage',
      'onboarding.edit',
      'onboarding.doneDesc',
    ]) {
      expect(removed in (zhCN as Record<string, string>), `zh 残留 ${removed}`).toBe(false);
      expect(removed in (enUS as Record<string, string>), `en 残留 ${removed}`).toBe(false);
    }
  });
});

describe('errors 统一错误文本', () => {
  it('识别字符串 / Error / 带 message 的对象', () => {
    expect(errorMessage('boom')).toBe('boom');
    expect(errorMessage(new Error('bad'))).toBe('bad');
    expect(errorMessage({ message: 'oops' })).toBe('oops');
    expect(errorMessage({ code: 500 })).toBe('{"code":500}');
    expect(errorMessage(null)).toBe('null');
  });

  it('shortError 截断过长文本', () => {
    expect(shortError('x'.repeat(200), 10)).toBe('x'.repeat(10));
    expect(shortError(new Error('short'))).toBe('short');
  });
});

describe('release 桌面版发布选择', () => {
  const releases = [
    { tag_name: 'app-v3.1.4', html_url: 'u1' }, // Android 版，必须排除
    { tag_name: 'v2.2.2', html_url: 'u2' },
    { tag_name: 'v2.4.0', html_url: 'u4' },
    { tag_name: 'v2.4.0', html_url: 'u4b', draft: true }, // draft 排除
    { tag_name: 'v2.5.0', prerelease: true }, // prerelease 排除
    { tag_name: 'v2.3.9', html_url: 'u3' },
  ];

  it('排除 Android tag / draft / prerelease，并取 semver 最大', () => {
    expect(pickLatestDesktopRelease(releases)).toEqual({
      tag: 'v2.4.0',
      version: '2.4.0',
      url: 'u4',
    });
  });

  it('非数组或空数组返回 null', () => {
    expect(pickLatestDesktopRelease(null)).toBeNull();
    expect(pickLatestDesktopRelease([])).toBeNull();
    expect(pickLatestDesktopRelease([{ tag_name: 'app-v3.1.4' }])).toBeNull();
  });

  it('版本比较忽略 v 前缀与不等长段数', () => {
    expect(isNewerVersion('v2.4.1', '2.4.0')).toBe(true);
    expect(isNewerVersion('2.4.0', '2.4.0')).toBe(false);
    expect(isNewerVersion('2.4', '2.4.0')).toBe(false);
    expect(isNewerVersion('2.10.0', '2.9.9')).toBe(true);
  });
});

describe('router hash 路由解析', () => {
  it('解析已知视图并兜底未知 hash', () => {
    expect(parseView('#settings')).toBe('settings');
    expect(parseView('#/about')).toBe('about');
    expect(parseView('#updates')).toBe('updates');
    expect(parseView('#settings?x=1')).toBe('settings');
    expect(parseView('')).toBe('updates');
    expect(parseView('#nope')).toBe('updates');
  });

  it('isViewKey / viewHash 与视图集合一致', () => {
    for (const v of VIEW_KEYS) {
      expect(isViewKey(v)).toBe(true);
      expect(parseView(viewHash(v))).toBe(v);
    }
    expect(isViewKey('onboarding')).toBe(false);
  });
});

describe('i18n 中英文资源一致性', () => {
  const zh = zhCN as Record<string, string>;
  const en = enUS as Record<string, string>;

  it('中英文 key 集合完全一致', () => {
    const zhKeys = Object.keys(zh).sort();
    const enKeys = Object.keys(en).sort();
    expect(enKeys).toEqual(zhKeys);
  });

  it('所有文案非空且插值占位符一致', () => {
    const placeholders = (s: string): string[] =>
      Array.from(s.matchAll(/\{(\w+)\}/g), (m) => m[1]).sort();
    for (const key of Object.keys(zh)) {
      expect(String(zh[key]).trim().length, `${key} 缺中文文案`).toBeGreaterThan(0);
      expect(String(en[key] ?? '').trim().length, `${key} 缺英文文案`).toBeGreaterThan(0);
      expect(placeholders(zh[key]), `${key} 中英文占位符不一致`).toEqual(placeholders(en[key]));
    }
  });

  it('首次引导与设置页重进入口文案在两种语言中都存在', () => {
    for (const key of ['settings.sectionGuide', 'settings.guideHint', 'settings.reopenGuide', 'onboarding.title', 'onboarding.skip', 'onboarding.back', 'onboarding.next', 'onboarding.finish']) {
      expect(zh[key], `zh 缺少 ${key}`).toBeTruthy();
      expect(en[key], `en 缺少 ${key}`).toBeTruthy();
    }
  });
});