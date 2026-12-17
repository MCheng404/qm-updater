<script setup lang="ts">
/** 设置页：界面与启动（主题模式、语言、圆角、减弱动画、自动检查、开机自启动） */
import { useI18n } from 'vue-i18n';
import { RADIUS_MAX, RADIUS_MIN } from '../../app/theme';
import { AUTOSTART_DELAY_MAX, AUTOSTART_DELAY_MIN } from '../../app/app-settings';
import { useThemeStore, useAppSettingsStore } from '../../app/stores';
import { normalizeLang } from '../../app/i18n';
import { onChecked, onNumberInput } from '../../app/dom';
import { useAutostart } from '../../composables/useAutostart';

const { locale } = useI18n();
const theme = useThemeStore();
const appSettings = useAppSettingsStore();
const { enabled: autostartEnabled, errorText: autostartError, onAutostartChange } = useAutostart();

function onLangChange(e: Event): void {
  locale.value = normalizeLang((e.target as HTMLSelectElement).value);
}
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.sectionUi') }}</h2>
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
    <div class="field-row">
      <label for="selectLang">{{ $t('settings.language') }}</label>
      <select id="selectLang" class="select-input" :value="locale" @change="onLangChange">
        <option value="zh-CN">简体中文</option>
        <option value="en-US">English</option>
      </select>
    </div>
    <div class="field-row">
      <label for="rangeRadius">{{ $t('settings.radius') }}</label>
      <input
        id="rangeRadius"
        type="range"
        :min="RADIUS_MIN"
        :max="RADIUS_MAX"
        step="1"
        :value="theme.state.radius"
        @input="onNumberInput(theme.setRadius, $event)"
      />
      <span class="field-value mono">{{ theme.state.radius }}px</span>
    </div>
    <div class="field-row">
      <label for="toggleMotion">{{ $t('settings.reduceMotion') }}</label>
      <label class="switch">
        <input
          id="toggleMotion"
          type="checkbox"
          :checked="theme.state.reduceMotion"
          @change="onChecked(theme.setReduceMotion, $event)"
        />
        <span class="switch-track"><span class="switch-thumb"></span></span>
      </label>
    </div>
    <div class="field-row">
      <label for="toggleAutoCheck">{{ $t('settings.autoCheck') }}</label>
      <label class="switch">
        <input
          id="toggleAutoCheck"
          type="checkbox"
          :checked="appSettings.state.autoCheck"
          @change="onChecked(appSettings.setAutoCheck, $event)"
        />
        <span class="switch-track"><span class="switch-thumb"></span></span>
      </label>
    </div>
    <div class="field-row">
      <label for="toggleAutostart">{{ $t('settings.autostart') }}</label>
      <label class="switch">
        <input
          id="toggleAutostart"
          type="checkbox"
          :checked="autostartEnabled"
          @change="onAutostartChange"
        />
        <span class="switch-track"><span class="switch-thumb"></span></span>
      </label>
    </div>
    <div class="field-row" v-show="autostartEnabled">
      <label for="rangeAutostartDelay">{{ $t('settings.autostartDelay') }}</label>
      <input
        id="rangeAutostartDelay"
        type="range"
        :min="AUTOSTART_DELAY_MIN"
        :max="AUTOSTART_DELAY_MAX"
        step="1"
        :value="appSettings.state.autostartDelay"
        @input="onNumberInput(appSettings.setAutostartDelay, $event)"
      />
      <span class="field-value mono">{{ appSettings.state.autostartDelay }}s</span>
    </div>
    <p v-if="autostartError" class="field-hint field-hint-error">{{ autostartError }}</p>
    <p class="field-hint">{{ $t('settings.startupHint') }}</p>
  </section>
</template>