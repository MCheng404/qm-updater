/**
 * 字体设置状态与操作（设置页与首次引导共用）。
 * 替换系统字体 / 字体文件 / 字号缩放，全部即时生效并落盘。
 */
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ipc } from '../app/api';
import {
  DEFAULT_FONT,
  FONT_SCALE_MAX_PCT,
  FONT_SCALE_MIN_PCT,
  commitFont,
  loadFont,
  previewFont,
  sanitizeFont,
  type FontSettings,
  type FontSource,
} from '../app/font';

export function useFontSettings() {
  const { t } = useI18n();

  const font = ref<FontSettings>(loadFont());
  const systemFonts = ref<string[]>([]);
  const fontsLoading = ref(true);
  const dirFonts = ref<string[]>([]);
  /** 文件夹无字体时的提示文案覆盖（否则显示 customPath） */
  const fontPathOverride = ref('');
  const systemFontSelect = ref<HTMLSelectElement>();
  /** 模板回调 ref（替代字符串 ref，避免解构后 vue-tsc 误报未使用） */
  function setSystemFontEl(el: unknown): void {
    systemFontSelect.value = (el as HTMLSelectElement | null) ?? undefined;
  }

  const fontFilePath = computed(
    () => fontPathOverride.value || font.value.customPath || t('settings.noFontFile'),
  );
  const fontScalePct = computed(() => Math.round(font.value.scale * 100));

  function setFontSource(src: FontSource): void {
    fontPathOverride.value = '';
    font.value = { ...font.value, source: src };
    // 首次切到系统字体时，先把下拉框当前值带上，避免出现"选了来源但没字族"
    if (src === 'system' && !font.value.family) {
      const v = systemFontSelect.value?.value;
      if (v) font.value = { ...font.value, family: v };
    }
    commitFont(sanitizeFont(font.value));
  }

  function onSystemFontChange(e: Event): void {
    fontPathOverride.value = '';
    font.value = {
      ...font.value,
      family: (e.target as HTMLSelectElement).value,
      source: 'system',
    };
    commitFont(font.value);
  }

  async function loadSystemFonts(): Promise<void> {
    let fonts: string[] = [];
    try {
      fonts = await ipc.listSystemFonts();
    } catch (e) {
      console.warn('[font] 读取系统字体失败', e);
    }
    systemFonts.value = fonts;
    fontsLoading.value = false;
  }

  /** 把某个字体文件设为当前字体（先校验 + 落盘到 Rust 侧，成功后再更新前端状态） */
  async function useFontFile(path: string): Promise<void> {
    try {
      await ipc.setUiFontFile(path);
    } catch (e) {
      console.warn('[font] 设置字体文件失败', e);
      return;
    }
    fontPathOverride.value = '';
    font.value = {
      ...font.value,
      source: 'file',
      customPath: path,
      customName: path.split(/[\\/]/).pop() ?? path,
    };
    commitFont(font.value);
  }

  function pickFontFile(): void {
    void (async () => {
      const path = await ipc.pickFontFile().catch(() => null);
      if (path) await useFontFile(path);
    })();
  }

  function pickFontDir(): void {
    void (async () => {
      const dir = await ipc.pickFontDir().catch(() => null);
      if (!dir) return;

      const files = await ipc.listFontFiles(dir).catch(() => []);
      dirFonts.value = files;
      if (files.length === 0) {
        fontPathOverride.value = t('settings.noFontInDir', { dir });
        return;
      }
      await useFontFile(files[0]);
    })();
  }

  function onDirFontChange(e: Event): void {
    const path = (e.target as HTMLSelectElement).value;
    if (path) void useFontFile(path);
  }

  function onFontScaleInput(e: Event): void {
    const pct = Number((e.target as HTMLInputElement).value);
    font.value = { ...font.value, scale: pct / 100 };
    // 拖动时只做实时预览；松手（change）才落盘 + 广播，避免刷爆 localStorage
    previewFont(font.value);
  }

  function onFontScaleChange(): void {
    const scale = Math.min(
      FONT_SCALE_MAX_PCT,
      Math.max(FONT_SCALE_MIN_PCT, Math.round(font.value.scale * 100)),
    );
    font.value = sanitizeFont({ ...font.value, scale: scale / 100 });
    commitFont(font.value);
  }

  function resetFont(): void {
    void (async () => {
      await ipc.setUiFontFile(null).catch(() => undefined);
      fontPathOverride.value = '';
      dirFonts.value = [];
      font.value = { ...DEFAULT_FONT };
      commitFont(font.value);
    })();
  }

  onMounted(() => {
    // 系统字体（异步，不阻塞面板）
    void loadSystemFonts();
  });

  return {
    font,
    systemFonts,
    fontsLoading,
    dirFonts,
    fontFilePath,
    fontScalePct,
    setSystemFontEl,
    setFontSource,
    onSystemFontChange,
    pickFontFile,
    pickFontDir,
    onDirFontChange,
    onFontScaleInput,
    onFontScaleChange,
    resetFont,
  };
}