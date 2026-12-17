<script setup lang="ts">
/** 设置页：运行日志目录展示与打开 */
import { onMounted, ref } from 'vue';
import { ipc } from '../../app/api';

const logPath = ref('—');

function openLogDir(): void {
  void ipc.openLogDir().catch((err) => {
    console.warn('[settings] 打开日志文件夹失败', err);
  });
}

onMounted(() => {
  void ipc
    .getLogDir()
    .then((dir) => {
      logPath.value = dir;
    })
    .catch(() => {
      logPath.value = '—';
    });
});
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.sectionLog') }}</h2>
    <p class="field-hint">{{ $t('settings.logHint') }}</p>
    <p class="field-hint mono">{{ logPath }}</p>
    <div class="settings-actions">
      <button class="mini-btn" type="button" @click="openLogDir">
        {{ $t('settings.openLogFolder') }}
      </button>
    </div>
  </section>
</template>