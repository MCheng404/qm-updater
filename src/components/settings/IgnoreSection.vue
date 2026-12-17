<script setup lang="ts">
/** 设置页：忽略列表管理 */
import { computed } from 'vue';
import { useAppSettingsStore } from '../../app/stores';

const appSettings = useAppSettingsStore();
const ignoredList = computed(() => appSettings.ignoredList());
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.sectionIgnore') }}</h2>
    <p class="field-hint">{{ $t('settings.ignoreHint') }}</p>
    <div class="ignore-list">
      <div v-if="ignoredList.length === 0" class="ignore-empty">
        {{ $t('settings.ignoreEmpty') }}
      </div>
      <div v-for="item in ignoredList" :key="item.id" class="ignore-row">
        <div class="ignore-info">
          <span class="ignore-name">{{ item.id }}</span>
          <span class="ignore-kind">{{
            item.kind === 'version'
              ? $t('settings.ignoreVersionLabel', { version: item.version ?? '' })
              : $t('settings.ignoreForeverLabel')
          }}</span>
        </div>
        <button class="mini-btn" type="button" @click="appSettings.removeIgnore(item.id)">
          {{ $t('common.remove') }}
        </button>
      </div>
    </div>
  </section>
</template>