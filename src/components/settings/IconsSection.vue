<script setup lang="ts">
/** 设置页：图标缓存重建 */
import { ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ipc } from '../../app/api';
import { shortError } from '../../app/errors';

const { t } = useI18n();
const iconStat = ref('');
const busy = ref(false);

async function refreshIcons(): Promise<void> {
  // 并发守卫：重复点击 / 连点只触发一次，避免并发重建图标缓存
  if (busy.value) return;
  busy.value = true;
  iconStat.value = t('settings.refreshing');
  try {
    const entries = await ipc.rebuildIconCache();
    iconStat.value = t('settings.iconCached', { count: entries.length });
  } catch (e) {
    iconStat.value = t('settings.iconFailed', { error: shortError(e, 40) });
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.sectionIcons') }}</h2>
    <p class="field-hint">{{ $t('settings.iconsHint') }}</p>
    <div class="settings-actions">
      <button class="mini-btn" type="button" :disabled="busy" @click="refreshIcons">
        {{ busy ? t('settings.refreshing') : $t('settings.rebuildIcons') }}
      </button>
      <span class="field-value mono">{{ iconStat }}</span>
    </div>
  </section>
</template>