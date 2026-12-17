<script setup lang="ts">
/** 引导第 3 步：启动与通知（自动检查、开机自启、通知方式；其余项留在设置页） */
import { useAppSettingsStore } from '../../app/stores';
import { onChecked } from '../../app/dom';
import { useAutostart } from '../../composables/useAutostart';
import { useNotifySettings } from '../../composables/useNotifySettings';

const appSettings = useAppSettingsStore();
const { enabled: autostartEnabled, errorText: autostartError, onAutostartChange } = useAutostart();
const { notify, saveFailed, onNotifModeChange } = useNotifySettings();
</script>

<template>
  <div class="ob-pane">
    <h2 class="ob-pane-title">{{ $t('onboarding.generalTitle') }}</h2>
    <p class="ob-pane-desc">{{ $t('onboarding.generalDesc') }}</p>

    <div class="ob-panel">
      <div class="field-row">
        <label for="obAutoCheck">{{ $t('settings.autoCheck') }}</label>
        <label class="switch">
          <input
            id="obAutoCheck"
            type="checkbox"
            :checked="appSettings.state.autoCheck"
            @change="onChecked(appSettings.setAutoCheck, $event)"
          />
          <span class="switch-track"><span class="switch-thumb"></span></span>
        </label>
      </div>
      <div class="field-row">
        <label for="obAutostart">{{ $t('settings.autostart') }}</label>
        <label class="switch">
          <input
            id="obAutostart"
            type="checkbox"
            :checked="autostartEnabled"
            @change="onAutostartChange"
          />
          <span class="switch-track"><span class="switch-thumb"></span></span>
        </label>
      </div>
      <p v-if="autostartError" class="field-hint field-hint-error">{{ autostartError }}</p>
    </div>

    <div class="ob-panel">
      <h3 class="ob-panel-title">{{ $t('onboarding.notifyLabel') }}</h3>
      <div class="not-mode-row">
        <label class="not-mode-card">
          <input
            type="radio"
            name="obNotifMode"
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
            name="obNotifMode"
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
      <p v-if="saveFailed" class="field-hint field-hint-error">{{ $t('settings.notifySaveFailed') }}</p>
    </div>
  </div>
</template>