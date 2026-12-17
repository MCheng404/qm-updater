<script setup lang="ts">
/** 设置页：字体（来源 / 系统字族 / 字体文件 / 字号缩放 / 预览） */
import {
  FONT_SCALE_MAX_PCT,
  FONT_SCALE_MIN_PCT,
  FONT_SOURCES,
} from '../../app/font';
import { useFontSettings } from '../../composables/useFontSettings';

const {
  font,
  systemFonts,
  fontsLoading,
  dirFonts,
  fontFilePath,
  fontScalePct,
  setSystemFontEl,
  setFontSource,
  onSystemFontChange,
  pickFontFile,
  pickFontDir,
  onDirFontChange,
  onFontScaleInput,
  onFontScaleChange,
  resetFont,
} = useFontSettings();
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.sectionFont') }}</h2>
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

    <div class="font-pane" v-show="font.source === 'system'">
      <div class="field-row">
        <label for="selectSystemFont">{{ $t('settings.systemFontFamily') }}</label>
        <select
          id="selectSystemFont"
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
    </div>

    <div class="font-pane" v-show="font.source === 'file'">
      <div class="field-row">
        <label>{{ $t('settings.pickMethod') }}</label>
        <button class="mini-btn" type="button" @click="pickFontFile">
          {{ $t('settings.pickFontFile') }}
        </button>
        <button class="mini-btn" type="button" @click="pickFontDir">
          {{ $t('settings.pickFontDir') }}
        </button>
      </div>
      <div class="field-row" v-show="dirFonts.length > 0">
        <label for="selectDirFont">{{ $t('settings.dirFont') }}</label>
        <select id="selectDirFont" class="select-input font-select" @change="onDirFontChange">
          <option v-for="f in dirFonts" :key="f" :value="f">
            {{ f.split(/[\\/]/).pop() ?? f }}
          </option>
        </select>
      </div>
      <p class="field-hint mono">{{ fontFilePath }}</p>
    </div>

    <div class="field-row">
      <label for="rangeFontScale">{{ $t('settings.fontScale') }}</label>
      <input
        id="rangeFontScale"
        type="range"
        :min="FONT_SCALE_MIN_PCT"
        :max="FONT_SCALE_MAX_PCT"
        step="1"
        :value="fontScalePct"
        @input="onFontScaleInput"
        @change="onFontScaleChange"
      />
      <span class="field-value mono">{{ fontScalePct }}%</span>
    </div>

    <div class="font-preview">
      <div class="fp-title">{{ $t('settings.fontPreview') }}</div>
      <div class="fp-body">
        {{ $t('settings.fontPreviewBody') }}
      </div>
    </div>

    <div class="settings-actions">
      <button class="mini-btn" type="button" @click="resetFont">
        {{ $t('settings.resetFont') }}
      </button>
    </div>
  </section>
</template>