<script setup lang="ts">
/** 引导最后一步：简洁完成页（设置已即时保存，后续可随时在设置中调整） */
import { ICON } from '../../app/icons';
</script>

<template>
  <div class="ob-pane ob-done">
    <div class="ob-done-icon" v-html="ICON.check"></div>
    <h2 class="ob-done-title">{{ $t('onboarding.doneTitle') }}</h2>
    <p class="ob-done-hint">{{ $t('onboarding.doneHint') }}</p>
  </div>
</template>