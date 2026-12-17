<script setup lang="ts">
/** 引导第 2 步：字体（仅字体来源与预览，字号/文件夹等留在设置页） */
import { FONT_SOURCES } from '../../app/font';
import { useFontSettings } from '../../composables/useFontSettings';

const {
  font,
  systemFonts,
  fontsLoading,
  fontFilePath,
  setSystemFontEl,
  setFontSource,
  onSystemFontChange,
  pickFontFile,
} = useFontSettings();
</script>

<template>
  <div class="ob-pane">
    <h2 class="ob-pane-title">{{ $t('onboarding.fontTitle') }}</h2>
    <p class="ob-pane-desc">{{ $t('onboarding.fontDesc') }}</p>

    <div class="ob-panel">
      <div class="field-row">
        <label>{{ $t('settings.fontSource') }}</label>
        <div class="mode-selector">
          <button
            v-for="f in FONT_SOURCES"
            :key="f.src"
            class="mode-btn"
            :class="{ active: font.source === f.src }"
            type="button"
            @click="setFontSource(f.src)"
          >
            {{ $t(f.labelKey) }}
          </button>
        </div>
      </div>

      <div v-show="font.source === 'system'" class="field-row">
        <label for="obSystemFont">{{ $t('settings.systemFontFamily') }}</label>
        <select
          id="obSystemFont"
          :ref="setSystemFontEl"
          class="select-input font-select"
          :value="font.family"
          @change="onSystemFontChange"
        >
          <option v-if="fontsLoading" value="">{{ $t('common.loading') }}</option>
          <option v-else-if="systemFonts.length === 0" value="">
            {{ $t('settings.noSystemFont') }}
          </option>
          <option v-for="name in systemFonts" :key="name" :value="name">{{ name }}</option>
        </select>
      </div>

      <div v-show="font.source === 'file'" class="field-row field-row-stack">
        <button class="mini-btn" type="button" @click="pickFontFile">
          {{ $t('settings.pickFontFile') }}
        </button>
        <p class="field-hint mono">{{ fontFilePath }}</p>
      </div>

      <div class="font-preview">
        <div class="fp-title">{{ $t('settings.fontPreview') }}</div>
        <div class="fp-body">{{ $t('settings.fontPreviewBody') }}</div>
      </div>
    </div>
  </div>
</template>