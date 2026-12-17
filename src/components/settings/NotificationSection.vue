<script setup lang="ts">
/** 设置页：通知方式 / 位置 / 时长 / 不透明度 / 测试 */
import {
  NOTIFY_DURATION_MAX,
  NOTIFY_DURATION_MIN,
  NOTIFY_OPACITY_MAX,
  NOTIFY_OPACITY_MIN,
} from '../../app/notify-prefs';
import { useNotifySettings } from '../../composables/useNotifySettings';

const {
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
} = useNotifySettings();
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.sectionNotification') }}</h2>
    <div class="not-mode-row">
      <label class="not-mode-card">
        <input
          type="radio"
          name="notifMode"
          value="native"
          :checked="notify.mode === 'native'"
          @change="onNotifModeChange"
        />
        <span class="not-mode-card-body">
          <strong>{{ $t('settings.notifNative') }}</strong>
          <small>{{ $t('settings.notifNativeHint') }}</small>
        </span>
      </label>
      <label class="not-mode-card">
        <input
          type="radio"
          name="notifMode"
          value="app"
          :checked="notify.mode === 'app'"
          @change="onNotifModeChange"
        />
        <span class="not-mode-card-body">
          <strong>{{ $t('settings.notifApp') }}</strong>
          <small>{{ $t('settings.notifAppHint') }}</small>
        </span>
      </label>
    </div>

    <div class="not-app-only" :class="{ active: notify.mode === 'app' }">
      <div class="field-row field-row-stack">
        <label>{{ $t('settings.notifPosition') }}</label>
        <div
          :ref="setPosMiniEl"
          class="pos-mini"
          :data-pos="notify.position"
          :title="posName"
          :aria-label="$t('settings.notifPosition') + ': ' + posName"
          tabindex="0"
          role="button"
          @click="onPosMiniClick"
          @keydown="onPosMiniKeydown"
        >
          <div class="pos-mini-frame"></div>
          <div class="pos-dot"></div>
        </div>
        <p class="field-hint pos-hint">{{ posHintText }}</p>
      </div>

      <div class="field-row">
        <label for="rangeNotifDuration">{{ $t('settings.notifDuration') }}</label>
        <input
          id="rangeNotifDuration"
          type="range"
          :min="NOTIFY_DURATION_MIN"
          :max="NOTIFY_DURATION_MAX"
          step="500"
          :value="notify.durationMs"
          @input="onNotifDurationInput"
        />
        <span class="field-value mono">{{ (notify.durationMs / 1000).toFixed(1) }}s</span>
      </div>

      <div class="field-row">
        <label for="rangeNotifOpacity">{{ $t('settings.notifOpacity') }}</label>
        <input
          id="rangeNotifOpacity"
          type="range"
          :min="NOTIFY_OPACITY_MIN"
          :max="NOTIFY_OPACITY_MAX"
          step="1"
          :value="notify.opacity"
          @input="onNotifOpacityInput"
        />
        <span class="field-value mono">{{ notify.opacity }}%</span>
      </div>

      <div class="settings-actions">
        <button class="mini-btn" type="button" @click="testNotif">
          {{ $t('settings.testNotif') }}
        </button>
      </div>
    </div>
    <p v-if="saveFailed" class="field-hint field-hint-error">{{ $t('settings.notifySaveFailed') }}</p>
  </section>
</template>