<script setup lang="ts">
/** 引导第 1 步：欢迎 + 外观（仅主题模式与强调色预设，其余外观项留在设置页） */
import { PRESETS } from '../../app/theme';
import { useThemeStore } from '../../app/stores';

const theme = useThemeStore();
</script>

<template>
  <div class="ob-pane">
    <h2 class="ob-pane-title">{{ $t('onboarding.welcomeTitle') }}</h2>
    <p class="ob-pane-desc">{{ $t('onboarding.welcomeDesc') }}</p>

    <div class="ob-panel">
      <div class="field-row">
        <label>{{ $t('settings.themeMode') }}</label>
        <div class="mode-selector">
          <button
            class="mode-btn"
            :class="{ active: theme.state.mode === 'light' }"
            type="button"
            @click="theme.setMode('light')"
          >
            {{ $t('settings.themeLight') }}
          </button>
          <button
            class="mode-btn"
            :class="{ active: theme.state.mode === 'dark' }"
            type="button"
            @click="theme.setMode('dark')"
          >
            {{ $t('settings.themeDark') }}
          </button>
          <button
            class="mode-btn"
            :class="{ active: theme.state.mode === 'system' }"
            type="button"
            @click="theme.setMode('system')"
          >
            {{ $t('settings.themeSystem') }}
          </button>
        </div>
      </div>
    </div>

    <div class="ob-panel">
      <h3 class="ob-panel-title">{{ $t('settings.appearancePresets') }}</h3>
      <div class="preset-grid">
        <button
          v-for="p in PRESETS"
          :key="p.id"
          class="preset"
          :class="{ active: theme.state.presetId === p.id }"
          type="button"
          @click="theme.setPreset(p.id)"
        >
          <div class="preset-swatch" :style="{ background: p.accent }"></div>
          <div class="preset-name">{{ $t('settings.preset.' + p.id) }}</div>
        </button>
      </div>
    </div>
  </div>
</template>