<script setup lang="ts">
/** 设置页：外观预设 + 自定义配色 */
import { PRESETS } from '../../app/theme';
import { useThemeStore } from '../../app/stores';

const theme = useThemeStore();

function onColorInput(key: 'accent' | 'text' | 'dim', e: Event): void {
  theme.setColor(key, (e.target as HTMLInputElement).value);
}
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.appearancePresets') }}</h2>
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
  </section>

  <section class="settings-section">
    <h2>{{ $t('settings.customColors') }}</h2>
    <div class="field-row">
      <label for="colorAccent">{{ $t('settings.accent') }}</label>
      <input
        id="colorAccent"
        type="color"
        :value="theme.state.accent"
        @input="onColorInput('accent', $event)"
      />
      <span class="field-value mono">{{ theme.state.accent.toUpperCase() }}</span>
      <button class="mini-btn" type="button" @click="theme.resetColor('accent')">
        {{ $t('common.reset') }}
      </button>
    </div>
    <div class="field-row">
      <label for="colorText">{{ $t('settings.textColor') }}</label>
      <input
        id="colorText"
        type="color"
        :value="theme.state.text"
        @input="onColorInput('text', $event)"
      />
      <span class="field-value mono">{{ theme.state.text.toUpperCase() }}</span>
      <button class="mini-btn" type="button" @click="theme.resetColor('text')">
        {{ $t('common.reset') }}
      </button>
    </div>
    <div class="field-row">
      <label for="colorDim">{{ $t('settings.dimColor') }}</label>
      <input
        id="colorDim"
        type="color"
        :value="theme.state.dim"
        @input="onColorInput('dim', $event)"
      />
      <span class="field-value mono">{{ theme.state.dim.toUpperCase() }}</span>
      <button class="mini-btn" type="button" @click="theme.resetColor('dim')">
        {{ $t('common.reset') }}
      </button>
    </div>
    <p class="field-hint">{{ $t('settings.dimHint') }}</p>
  </section>
</template>