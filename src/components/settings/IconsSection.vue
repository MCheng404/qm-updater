<script setup lang="ts">
/** 设置页：图标缓存重建 */
import { ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { ipc } from '../../app/api';
import { shortError } from '../../app/errors';

const { t } = useI18n();
const iconStat = ref('');

async function refreshIcons(): Promise<void> {
  iconStat.value = t('settings.refreshing');
  try {
    const entries = await ipc.rebuildIconCache();
    iconStat.value = t('settings.iconCached', { count: entries.length });
  } catch (e) {
    iconStat.value = t('settings.iconFailed', { error: shortError(e, 40) });
  }
}
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.sectionIcons') }}</h2>
    <p class="field-hint">{{ $t('settings.iconsHint') }}</p>
    <div class="settings-actions">
      <button class="mini-btn" type="button" @click="refreshIcons">
        {{ $t('settings.rebuildIcons') }}
      </button>
      <span class="field-value mono">{{ iconStat }}</span>
    </div>
  </section>
</template>