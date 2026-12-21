<script setup lang="ts">
/**
 * 单窗口外壳：标题栏 + 左侧导航 + 右侧内容。
 * 更新 / 设置 / 关于 三个视图在同一个无边框窗口内切换（KeepAlive 保留列表状态），
 * 视图路由见 app/router.ts，跨窗口同步见 app/shared.ts。
 */
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { getVersion } from '@tauri-apps/api/app';
import TitleBar from './components/TitleBar.vue';
import MainView from './views/MainView.vue';
import SettingsView from './views/SettingsView.vue';
import AboutView from './views/AboutView.vue';
import OnboardingView from './views/OnboardingView.vue';
import CommandPalette from './components/CommandPalette.vue';
import { ICON } from './app/icons';
import { useCrossWindowSync } from './app/shared';
import { useAppRouter, type ViewKey } from './app/router';
import { useOnboardingStore } from './app/stores';
import { ipc } from './app/api';
import { dispatchCommand } from './app/runtime-state';

const { t, locale } = useI18n();

useCrossWindowSync();
const onboarding = useOnboardingStore();
const { view, navigate } = useAppRouter();
/** 启动模式与引导状态判定完成前不渲染主内容，避免首次引导前闪一下主界面 */
const booted = ref(false);
const version = ref('');
const paletteOpen = ref(false);
/** 组件是否仍挂载：卸载后不再回写状态 */
const alive = ref(true);

const NAV: Array<{ key: ViewKey; labelKey: string; icon: string }> = [
  { key: 'updates', labelKey: 'nav.updates', icon: ICON.refresh },
  { key: 'settings', labelKey: 'nav.settings', icon: ICON.settings },
  { key: 'about', labelKey: 'nav.about', icon: ICON.info },
];

function isTypingTarget(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  const tag = target.tagName;
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target.isContentEditable;
}

/** 命令面板里需要主视图执行的命令：先切到更新页，等组件挂载/恢复后再派发 */
function handlePaletteCommand(command: string): void {
  navigate('updates');
  void nextTick(() => dispatchCommand(command));
}

function onGlobalKeydown(e: KeyboardEvent): void {
  if (e.isComposing) return;
  const mod = e.ctrlKey || e.metaKey;
  const key = e.key.toLowerCase();

  if (mod && key === 'k') {
    if (onboarding.active) return;
    e.preventDefault();
    paletteOpen.value = !paletteOpen.value;
    return;
  }
  if (paletteOpen.value) {
    // 面板内自行处理方向键 / Enter / Esc，这里不触发全局快捷键
    if (e.key === 'Escape') paletteOpen.value = false;
    return;
  }
  if (onboarding.active) return;

  if (mod && e.key === ',') {
    e.preventDefault();
    navigate('settings');
    return;
  }
  if (mod && (key === '1' || key === '2' || key === '3') && !isTypingTarget(e.target)) {
    e.preventDefault();
    const target = NAV[Number(key) - 1];
    if (target) navigate(target.key);
    return;
  }
  if (mod && key === 'f') {
    e.preventDefault();
    navigate('updates');
    void nextTick(() => dispatchCommand('focus-search'));
    return;
  }
  if ((e.key === 'F5' || (mod && key === 'r')) && !isTypingTarget(e.target)) {
    e.preventDefault();
    navigate('updates');
    void nextTick(() => dispatchCommand('check'));
  }
}

watch(
  () => onboarding.active,
  (active) => {
    if (active) paletteOpen.value = false;
  },
);

onMounted(() => {
  window.addEventListener('keydown', onGlobalKeydown);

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
  window.removeEventListener('keydown', onGlobalKeydown);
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
          <button
            class="cmdk-trigger"
            type="button"
            :title="$t('app.commandPalette') + ' (Ctrl+K)'"
            @click="paletteOpen = true"
          >
            <span class="cmdk-trigger-icon" v-html="ICON.searchSmall"></span>
            <span class="cmdk-trigger-label">{{ $t('app.commandPalette') }}</span>
            <kbd class="cmdk-trigger-kbd">Ctrl K</kbd>
          </button>
          <nav class="nav">
            <button
              v-for="(item, index) in NAV"
              :key="item.key"
              class="nav-item"
              :class="{ active: view === item.key }"
              type="button"
              :aria-current="view === item.key ? 'page' : undefined"
              @click="navigate(item.key)"
            >
              <span class="nav-icon" v-html="item.icon"></span>
              <span class="nav-label">{{ $t(item.labelKey) }}</span>
              <kbd class="nav-key">{{ index + 1 }}</kbd>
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

    <CommandPalette
      :open="paletteOpen"
      @close="paletteOpen = false"
      @navigate="navigate"
      @command="handlePaletteCommand"
    />
  </div>
</template>