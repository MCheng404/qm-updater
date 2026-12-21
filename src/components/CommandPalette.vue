<script setup lang="ts">
/**
 * 命令面板（Ctrl+K）：快速切换视图、执行更新任务、切换外观与工具入口。
 * 键盘：↑/↓ 选择，Enter 执行，Esc 关闭。
 */
import { computed, nextTick, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { ICON } from '../app/icons';
import { ipc } from '../app/api';
import { runtimeState, type ActiveTask } from '../app/runtime-state';
import type { ViewKey } from '../app/router';
import { useOnboardingStore, useThemeStore } from '../app/stores';

type GroupKey = 'nav' | 'update' | 'appearance' | 'system';

interface PaletteCommand {
  id: string;
  group: GroupKey;
  icon: string;
  label: string;
  hint?: string;
  keywords: string;
  shortcut?: string;
  disabled?: boolean;
  run: () => void;
}

const props = defineProps<{ open: boolean }>();
const emit = defineEmits<{
  close: [];
  navigate: [view: ViewKey];
  command: [command: string];
}>();

const { t } = useI18n();
const theme = useThemeStore();
const onboarding = useOnboardingStore();

const query = ref('');
const activeIndex = ref(0);
const inputRef = ref<HTMLInputElement>();
const listRef = ref<HTMLElement>();

const GROUP_ORDER: GroupKey[] = ['nav', 'update', 'appearance', 'system'];
const GROUP_LABEL: Record<GroupKey, string> = {
  nav: 'palette.groupNav',
  update: 'palette.groupUpdate',
  appearance: 'palette.groupAppearance',
  system: 'palette.groupSystem',
};

function taskText(task: ActiveTask): string {
  if (task === 'check') return t('btn.checking');
  if (task === 'update') return t('palette.updating');
  return '';
}

const commands = computed<PaletteCommand[]>(() => {
  const busy = runtimeState.busy;
  return [
    {
      id: 'nav-updates',
      group: 'nav',
      icon: ICON.refresh,
      label: t('palette.navUpdates'),
      keywords: 'updates main home check updates',
      shortcut: 'Ctrl 1',
      run: () => go('updates'),
    },
    {
      id: 'nav-settings',
      group: 'nav',
      icon: ICON.settings,
      label: t('palette.navSettings'),
      keywords: 'settings preferences options config',
      shortcut: 'Ctrl 2',
      run: () => go('settings'),
    },
    {
      id: 'nav-about',
      group: 'nav',
      icon: ICON.info,
      label: t('palette.navAbout'),
      keywords: 'about version info',
      shortcut: 'Ctrl 3',
      run: () => go('about'),
    },
    {
      id: 'check',
      group: 'update',
      icon: ICON.refresh,
      label: t('palette.check'),
      hint: busy && runtimeState.activeTask === 'check' ? taskText(runtimeState.activeTask) : undefined,
      keywords: 'check update scan refresh',
      shortcut: 'F5',
      disabled: busy,
      run: () => runUpdateCommand('check'),
    },
    {
      id: 'update-selected',
      group: 'update',
      icon: ICON.download,
      label: t('palette.updateSelected'),
      hint: t('btn.updateSelectedCount', { count: runtimeState.selectedCount }),
      keywords: 'update selected install upgrade',
      disabled: busy || runtimeState.selectedCount === 0,
      run: () => runUpdateCommand('update-selected'),
    },
    {
      id: 'update-all',
      group: 'update',
      icon: ICON.download,
      label: t('palette.updateAll'),
      keywords: 'update all install upgrade everything',
      disabled: busy || runtimeState.visibleCount === 0,
      run: () => runUpdateCommand('update-all'),
    },
    {
      id: 'cancel-task',
      group: 'update',
      icon: ICON.x,
      label: t('palette.cancelTask'),
      hint: busy ? taskText(runtimeState.activeTask) : undefined,
      keywords: 'cancel abort stop task',
      disabled: !busy,
      run: () => runUpdateCommand('cancel'),
    },
    {
      id: 'focus-search',
      group: 'update',
      icon: ICON.searchSmall,
      label: t('palette.searchList'),
      keywords: 'search filter find list',
      shortcut: 'Ctrl F',
      disabled: runtimeState.visibleCount === 0,
      run: () => runUpdateCommand('focus-search'),
    },
    {
      id: 'theme-light',
      group: 'appearance',
      icon: ICON.monitor,
      label: t('palette.themeLight'),
      keywords: 'theme light appearance white',
      run: () => applyTheme('light'),
    },
    {
      id: 'theme-dark',
      group: 'appearance',
      icon: ICON.monitor,
      label: t('palette.themeDark'),
      keywords: 'theme dark appearance black',
      run: () => applyTheme('dark'),
    },
    {
      id: 'theme-system',
      group: 'appearance',
      icon: ICON.monitor,
      label: t('palette.themeSystem'),
      hint: theme.state.mode === 'system' ? '✓' : undefined,
      keywords: 'theme system auto appearance',
      run: () => applyTheme('system'),
    },
    {
      id: 'toggle-motion',
      group: 'appearance',
      icon: ICON.check,
      label: t('palette.toggleMotion'),
      hint: theme.state.reduceMotion ? t('palette.motionOn') : t('palette.motionOff'),
      keywords: 'motion animation reduce accessibility',
      run: () => {
        theme.setReduceMotion(!theme.state.reduceMotion);
        emit('close');
      },
    },
    {
      id: 'reopen-guide',
      group: 'system',
      icon: ICON.info,
      label: t('palette.reopenGuide'),
      keywords: 'guide onboarding wizard setup',
      run: () => {
        emit('close');
        onboarding.open();
      },
    },
    {
      id: 'show-log',
      group: 'system',
      icon: ICON.code,
      label: t('palette.showLog'),
      keywords: 'log runtime console output',
      run: () => {
        emit('close');
        emit('navigate', 'updates');
        emit('command', 'show-log');
      },
    },
    {
      id: 'open-log-dir',
      group: 'system',
      icon: ICON.code,
      label: t('palette.openLogDir'),
      keywords: 'log folder explorer directory open',
      run: () => {
        emit('close');
        void ipc.openLogDir().catch(() => undefined);
      },
    },
  ];
});

function go(view: ViewKey): void {
  emit('close');
  emit('navigate', view);
}

function applyTheme(mode: 'light' | 'dark' | 'system'): void {
  theme.setMode(mode);
  emit('close');
}

function runUpdateCommand(command: string): void {
  emit('close');
  emit('command', command);
}

const filtered = computed<PaletteCommand[]>(() => {
  const tokens = query.value.trim().toLowerCase().split(/\s+/).filter(Boolean);
  if (tokens.length === 0) return commands.value;
  return commands.value.filter((cmd) => {
    const haystack = `${cmd.label} ${cmd.hint ?? ''} ${cmd.keywords}`.toLowerCase();
    return tokens.every((token) => haystack.includes(token));
  });
});

const grouped = computed(() =>
  GROUP_ORDER.map((group) => ({
    group,
    items: filtered.value.filter((cmd) => cmd.group === group),
  })).filter((entry) => entry.items.length > 0),
);

function commandIndex(cmd: PaletteCommand): number {
  return filtered.value.indexOf(cmd);
}

function isActive(cmd: PaletteCommand): boolean {
  return commandIndex(cmd) === activeIndex.value;
}

function moveActive(delta: number): void {
  const list = filtered.value;
  if (list.length === 0) {
    activeIndex.value = 0;
    return;
  }
  activeIndex.value = (activeIndex.value + delta + list.length) % list.length;
  void nextTick(() => {
    const el = listRef.value?.querySelector<HTMLElement>(`[data-cmd-index="${activeIndex.value}"]`);
    el?.scrollIntoView({ block: 'nearest' });
  });
}

function runCommand(cmd: PaletteCommand | undefined): void {
  if (!cmd || cmd.disabled) return;
  cmd.run();
}

function onKeydown(e: KeyboardEvent): void {
  if (e.isComposing) return;
  if (e.key === 'ArrowDown') {
    e.preventDefault();
    moveActive(1);
  } else if (e.key === 'ArrowUp') {
    e.preventDefault();
    moveActive(-1);
  } else if (e.key === 'Home') {
    e.preventDefault();
    activeIndex.value = 0;
  } else if (e.key === 'End') {
    e.preventDefault();
    activeIndex.value = Math.max(0, filtered.value.length - 1);
  } else if (e.key === 'Enter') {
    e.preventDefault();
    runCommand(filtered.value[activeIndex.value]);
  } else if (e.key === 'Escape') {
    e.preventDefault();
    emit('close');
  }
}

watch(query, () => {
  activeIndex.value = 0;
});

watch(
  () => filtered.value.length,
  (len) => {
    if (len === 0) activeIndex.value = 0;
    else if (activeIndex.value >= len) activeIndex.value = len - 1;
  },
);

watch(
  () => props.open,
  (open) => {
    if (!open) return;
    query.value = '';
    activeIndex.value = 0;
    void nextTick(() => inputRef.value?.focus());
  },
  { immediate: true },
);
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="cmdk-backdrop" @mousedown.self="emit('close')">
      <section
        class="cmdk"
        role="dialog"
        aria-modal="true"
        :aria-label="$t('app.commandPalette')"
        @keydown="onKeydown"
      >
        <header class="cmdk-search">
          <span class="cmdk-search-icon" v-html="ICON.searchSmall"></span>
          <input
            ref="inputRef"
            v-model="query"
            class="cmdk-input"
            type="text"
            :placeholder="$t('palette.placeholder')"
            :aria-label="$t('palette.placeholder')"
            spellcheck="false"
            autocomplete="off"
          />
          <kbd class="cmdk-esc">Esc</kbd>
        </header>

        <div ref="listRef" class="cmdk-list">
          <div v-if="filtered.length === 0" class="cmdk-empty">
            <span v-html="ICON.searchSmall"></span>
            <span>{{ $t('palette.empty') }}</span>
          </div>

          <template v-for="entry in grouped" :key="entry.group">
            <div class="cmdk-group-label">{{ $t(GROUP_LABEL[entry.group]) }}</div>
            <button
              v-for="cmd in entry.items"
              :key="cmd.id"
              class="cmdk-item"
              :class="{ active: isActive(cmd), disabled: cmd.disabled }"
              :data-cmd-index="commandIndex(cmd)"
              type="button"
              :disabled="cmd.disabled"
              @mouseenter="activeIndex = commandIndex(cmd)"
              @click="runCommand(cmd)"
            >
              <span class="cmdk-item-icon" v-html="cmd.icon"></span>
              <span class="cmdk-item-body">
                <span class="cmdk-item-label">{{ cmd.label }}</span>
                <span v-if="cmd.hint" class="cmdk-item-hint">{{ cmd.hint }}</span>
              </span>
              <kbd v-if="cmd.shortcut" class="cmdk-shortcut">{{ cmd.shortcut }}</kbd>
              <span v-else-if="isActive(cmd) && !cmd.disabled" class="cmdk-enter" v-html="ICON.cornerDownLeft"></span>
            </button>
          </template>
        </div>

        <footer class="cmdk-foot">
          <span class="cmdk-foot-hint"><kbd>↑</kbd><kbd>↓</kbd>{{ $t('palette.hintMove') }}</span>
          <span class="cmdk-foot-hint"><kbd>Enter</kbd>{{ $t('palette.hintRun') }}</span>
          <span class="cmdk-foot-hint"><kbd>Esc</kbd>{{ $t('palette.hintClose') }}</span>
        </footer>
      </section>
    </div>
  </Teleport>
</template>