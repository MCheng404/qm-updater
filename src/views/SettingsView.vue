<script setup lang="ts">
/**
 * 设置视图：由若干独立 section 组件拼装而成（components/settings/*）。
 */
import { useThemeStore } from '../app/stores';
import GuideSection from '../components/settings/GuideSection.vue';
import AppearanceSection from '../components/settings/AppearanceSection.vue';
import InterfaceSection from '../components/settings/InterfaceSection.vue';
import FontSection from '../components/settings/FontSection.vue';
import NotificationSection from '../components/settings/NotificationSection.vue';
import IconsSection from '../components/settings/IconsSection.vue';
import IgnoreSection from '../components/settings/IgnoreSection.vue';
import LogSection from '../components/settings/LogSection.vue';

const theme = useThemeStore();
</script>

<template>
  <div class="settings-scroll">
    <GuideSection />
    <AppearanceSection />
    <InterfaceSection />
    <FontSection />
    <NotificationSection />
    <IconsSection />
    <IgnoreSection />
    <LogSection />

    <div class="settings-actions">
      <button class="btn" type="button" @click="theme.resetAll()">
        {{ $t('settings.resetAppearance') }}
      </button>
    </div>
  </div>
</template>