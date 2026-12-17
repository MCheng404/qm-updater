<script setup lang="ts">
/**
 * 单窗口外壳：标题栏 + 左侧导航 + 右侧内容。
 * 更新 / 设置 / 关于 三个视图在同一个无边框窗口内切换（KeepAlive 保留列表状态），
 * 视图路由见 app/router.ts，跨窗口同步见 app/shared.ts。
 */
import { onMounted, onUnmounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { getVersion } from '@tauri-apps/api/app';
import TitleBar from './components/TitleBar.vue';
import MainView from './views/MainView.vue';
import SettingsView from './views/SettingsView.vue';
import AboutView from './views/AboutView.vue';
import OnboardingView from './views/OnboardingView.vue';
import { ICON } from './app/icons';
import { useCrossWindowSync } from './app/shared';
import { useAppRouter, type ViewKey } from './app/router';
import { useOnboardingStore } from './app/stores';
import { ipc } from './app/api';

const { t, locale } = useI18n();

useCrossWindowSync();
const onboarding = useOnboardingStore();
const { view, navigate } = useAppRouter();
/** 启动模式与引导状态判定完成前不渲染主内容，避免首次引导前闪一下主界面 */
const booted = ref(false);
const version = ref('');
/** 组件是否仍挂载：卸载后不再回写状态 */
const alive = ref(true);

const NAV: Array<{ key: ViewKey; labelKey: string; icon: string }> = [
  { key: 'updates', labelKey: 'nav.updates', icon: ICON.refresh },
  { key: 'settings', labelKey: 'nav.settings', icon: ICON.settings },
  { key: 'about', labelKey: 'nav.about', icon: ICON.info },
];

onMounted(() => {
  void getVersion()
    .then((v) => {
      if (alive.value) version.value = v;
    })
    .catch(() => undefined);

  // 首次安装启动引导：开机自启动的静默启动不弹出引导，避免后台检查时打扰用户
  void (async () => {
    let autostart = false;
    try {
      autostart = await ipc.getStartupMode();
    } catch {
      autostart = false;
    }
    if (!alive.value) return;
    if (!autostart) onboarding.maybeStartFirstRun();
    booted.value = true;
  })();
});

onUnmounted(() => {
  alive.value = false;
  // 卸载时取消进行中的检查 / 更新任务，后端终止子进程，避免残留孤儿进程
  void ipc.cancelPendingTasks().catch(() => undefined);
});

/* 文档标题固定为应用名（视图切换不改标题） */
const applyTitle = (): void => {
  document.title = t('app.title');
};
watch(locale, applyTitle);
applyTitle();
</script>

<template>
  <div class="app-shell">
    <TitleBar title-key="app.title" :show-min-max="true" />

    <template v-if="booted">
      <!-- 从设置页重新进入引导时保留底层视图并禁用交互；首次启动时引导独占内容区 -->
      <div
        v-if="!onboarding.active || !onboarding.firstRun"
        class="app-body"
        :class="{ 'is-covered': onboarding.active }"
        :inert="onboarding.active"
        :aria-hidden="onboarding.active ? 'true' : undefined"
      >
        <aside class="sidebar">
          <nav class="nav">
            <button
              v-for="item in NAV"
              :key="item.key"
              class="nav-item"
              :class="{ active: view === item.key }"
              type="button"
              :aria-current="view === item.key ? 'page' : undefined"
              @click="navigate(item.key)"
            >
              <span class="nav-icon" v-html="item.icon"></span>
              <span class="nav-label">{{ $t(item.labelKey) }}</span>
            </button>
          </nav>
          <div class="sidebar-foot">
            <span class="mono">v{{ version || '—' }}</span>
          </div>
        </aside>

        <div class="content-pane">
          <KeepAlive>
            <MainView v-if="view === 'updates'" />
            <SettingsView v-else-if="view === 'settings'" />
            <AboutView v-else />
          </KeepAlive>
        </div>
      </div>

      <OnboardingView
        v-if="onboarding.active"
        class="onboarding-host"
        :class="{ 'is-overlay': !onboarding.firstRun }"
      />
    </template>
  </div>
</template>