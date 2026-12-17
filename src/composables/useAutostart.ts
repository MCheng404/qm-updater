/**
 * 开机自启动开关（设置页与首次引导共用）。
 * 写入失败时回滚 UI 并给出可展示的错误文案（语言切换自动重建）。
 */
import { computed, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ipc } from '../app/api';
import { shortError } from '../app/errors';

export function useAutostart() {
  const { t } = useI18n();
  const enabled = ref(false);
  const errorDetail = ref('');

  const errorText = computed(() =>
    errorDetail.value ? t('settings.autostartFailed', { error: errorDetail.value }) : '',
  );

  async function load(): Promise<void> {
    try {
      enabled.value = await ipc.getAutostart();
    } catch {
      enabled.value = false;
    }
  }

  async function setEnabled(v: boolean): Promise<void> {
    const prev = enabled.value;
    enabled.value = v;
    errorDetail.value = '';
    try {
      await ipc.setAutostart(v);
    } catch (e) {
      enabled.value = prev; // 写入失败时回滚 UI
      errorDetail.value = shortError(e, 60);
      console.warn('[autostart] 开机自启动设置失败', e);
    }
  }

  function onAutostartChange(e: Event): void {
    void setEnabled((e.target as HTMLInputElement).checked);
  }

  onMounted(() => {
    void load();
  });

  return { enabled, errorText, load, setEnabled, onAutostartChange };
}