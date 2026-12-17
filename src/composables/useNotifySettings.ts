/**
 * 通知偏好（设置页、首次引导共用）：模式、位置、时长、不透明度、测试通知。
 * 所有修改即时保存；保存失败时给出可展示的错误文案。
 */
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ipc } from '../app/api';
import {
  DEFAULT_NOTIFY,
  POS_KEY,
  loadNotifyPrefs,
  movePosition,
  positionFromRatio,
  sanitizeNotifyPrefs,
  saveNotifyPrefs,
} from '../app/notify-prefs';
import type { NotifyPrefs } from '../app/types';

export function useNotifySettings() {
  const { t } = useI18n();
  const notify = ref<NotifyPrefs>({ ...DEFAULT_NOTIFY });
  const posMini = ref<HTMLElement>();
  const saveFailed = ref(false);

  /** 模板回调 ref（替代字符串 ref，避免解构后 vue-tsc 误报未使用） */
  function setPosMiniEl(el: unknown): void {
    posMini.value = (el as HTMLElement | null) ?? undefined;
  }

  const posKey = computed(() => POS_KEY[notify.value.position] ?? 'bottomRight');
  const posName = computed(() => t(`settings.pos.${posKey.value}`));
  const posHintText = computed(() => t(`settings.pos.${posKey.value}Hint`));

  async function load(): Promise<void> {
    notify.value = await loadNotifyPrefs();
  }

  async function commit(): Promise<void> {
    const ok = await saveNotifyPrefs(notify.value);
    saveFailed.value = !ok;
  }

  function patch(p: Partial<NotifyPrefs>): void {
    notify.value = sanitizeNotifyPrefs({ ...notify.value, ...p });
    void commit();
  }

  function onNotifModeChange(e: Event): void {
    const input = e.target as HTMLInputElement;
    if (!input.checked) return;
    patch({ mode: input.value });
  }

  /** 迷你绘制窗口：点击区域 → 选位置 */
  function onPosMiniClick(e: MouseEvent): void {
    if (notify.value.mode !== 'app') return;
    const el = posMini.value;
    if (!el) return;
    const rect = el.getBoundingClientRect();
    const x = (e.clientX - rect.left) / rect.width;
    const y = (e.clientY - rect.top) / rect.height;
    patch({ position: positionFromRatio(x, y) });
  }

  /** 键盘可达：方向键在 3×2 的落点里移动 */
  function onPosMiniKeydown(e: KeyboardEvent): void {
    if (notify.value.mode !== 'app') return;
    const next = movePosition(notify.value.position, e.key);
    if (!next) return;
    e.preventDefault();
    patch({ position: next });
  }

  function onNotifDurationInput(e: Event): void {
    patch({ durationMs: Number((e.target as HTMLInputElement).value) });
  }

  function onNotifOpacityInput(e: Event): void {
    patch({ opacity: Number((e.target as HTMLInputElement).value) });
  }

  function testNotif(): void {
    void ipc
      .sendNotification(
        notify.value.mode === 'native' ? t('settings.testNotifNative') : t('settings.testNotifApp'),
        t('settings.testNotifBody'),
        'info',
      )
      .catch(() => undefined);
  }

  onMounted(() => {
    void load();
  });

  return {
    notify,
    setPosMiniEl,
    posName,
    posHintText,
    saveFailed,
    onNotifModeChange,
    onPosMiniClick,
    onPosMiniKeydown,
    onNotifDurationInput,
    onNotifOpacityInput,
    testNotif,
    load,
  };
}