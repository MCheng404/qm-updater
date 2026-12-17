<script setup lang="ts">
/** 设置页：设置引导入口 — 重新打开首次启动的向导 */
import { useOnboardingStore } from '../../app/stores';
import { ICON } from '../../app/icons';

const onboarding = useOnboardingStore();
</script>

<template>
  <section class="settings-section">
    <h2>{{ $t('settings.sectionGuide') }}</h2>
    <p class="field-hint">{{ $t('settings.guideHint') }}</p>
    <div class="settings-actions">
      <button class="btn" type="button" @click="onboarding.open()">
        <span v-html="ICON.arrowRight"></span>
        <span>{{ $t('settings.reopenGuide') }}</span>
      </button>
    </div>
  </section>
</template>