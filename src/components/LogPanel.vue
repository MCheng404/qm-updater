<script setup lang="ts">
/**
 * 运行日志面板：独立监听 update-log 事件并落屏，支持折叠/清空/跳转高亮。
 */
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { listen, type UnlistenFn } from '@tauri-apps/api/event';
import type { LogLine } from '../app/types';

const MAX_LOG_LINES = 800;
const LOG_BADGE: Record<string, string> = {
  ok: 'OK',
  err: 'ERR',
  warn: 'WARN',
  info: 'INFO',
  cmd: 'OUT',
};

/** 运行日志卡片是否折叠 */
const logCollapsed = ref(false);
const logLines = ref<LogLine[]>([]);
const logFlashing = ref(false);
const copied = ref(false);
const logBody = ref<HTMLElement>();

let unlisten: UnlistenFn | null = null;
let flashTimer = 0;
let copyTimer = 0;

function appendLog(line: LogLine): void {
  const el = logBody.value;
  // 只有用户本就停在底部附近时才自动跟随；翻看历史日志时不打断阅读
  const nearBottom =
    !el || logCollapsed.value || el.scrollHeight - el.scrollTop - el.clientHeight < 32;
  logLines.value.push(line);
  if (logLines.value.length > MAX_LOG_LINES) {
    logLines.value.splice(0, logLines.value.length - MAX_LOG_LINES);
  }
  if (!nearBottom) return;
  void nextTick(() => {
    if (logBody.value) logBody.value.scrollTop = logBody.value.scrollHeight;
  });
}

function clearLog(): void {
  logLines.value = [];
}

/** 复制当前日志面板中的全部文本，便于粘贴到 issue / 对话里排查 */
async function copyLog(): Promise<void> {
  if (logLines.value.length === 0) return;
  const text = logLines.value
    .map((line) => `[${line.at}] [${LOG_BADGE[line.level] ?? 'LOG'}] ${line.text}`)
    .join('\n');

  let ok = false;
  try {
    await navigator.clipboard.writeText(text);
    ok = true;
  } catch {
    // 某些 WebView 环境下 Clipboard API 不可用，回退到临时 textarea
    try {
      const ta = document.createElement('textarea');
      ta.value = text;
      ta.style.position = 'fixed';
      ta.style.opacity = '0';
      document.body.appendChild(ta);
      ta.select();
      ok = document.execCommand('copy');
      ta.remove();
    } catch {
      ok = false;
    }
  }
  if (!ok) return;
  copied.value = true;
  window.clearTimeout(copyTimer);
  copyTimer = window.setTimeout(() => {
    copied.value = false;
  }, 1600);
}

/** 跳转到日志：滚到最新一行 + 闪一下高亮 */
function jumpToLog(): void {
  void nextTick(() => {
    const el = logBody.value;
    if (!el) return;
    el.scrollTop = el.scrollHeight;
    logFlashing.value = true;
    window.clearTimeout(flashTimer);
    flashTimer = window.setTimeout(() => {
      logFlashing.value = false;
    }, 1400);
  });
}

onMounted(() => {
  void listen<LogLine>('update-log', (e) => appendLog(e.payload))
    .then((fn) => {
      unlisten = fn;
    })
    .catch((e) => console.warn('[log] update-log 监听失败', e));
});

onBeforeUnmount(() => {
  unlisten?.();
  unlisten = null;
  window.clearTimeout(flashTimer);
  window.clearTimeout(copyTimer);
});

defineExpose({ jumpToLog });
</script>

<template>
  <section class="log-panel" :class="{ collapsed: logCollapsed }">
    <header class="log-head">
      <button
        class="log-toggle"
        type="button"
        :aria-label="$t('log.toggle')"
        :aria-expanded="!logCollapsed"
        @click="logCollapsed = !logCollapsed"
      >
        <svg viewBox="0 0 12 12" width="10" height="10" fill="none" stroke="currentColor" stroke-width="1.6">
          <path d="M3 4.5l3 3 3-3" />
        </svg>
      </button>
      <span class="log-title">{{ $t('log.title') }}</span>
      <span class="log-count">{{ logLines.length }}</span>
      <div class="log-actions">
        <button
          class="mini-btn"
          type="button"
          :disabled="logLines.length === 0"
          @click="copyLog"
        >
          {{ copied ? $t('common.copied') : $t('btn.copyLog') }}
        </button>
        <button class="mini-btn" type="button" @click="clearLog">{{ $t('btn.clearLog') }}</button>
      </div>
    </header>
    <div v-show="!logCollapsed" ref="logBody" class="log-body" :class="{ 'log-flash': logFlashing }">
      <div
        v-for="(line, i) in logLines"
        :key="i"
        class="log-line"
        :class="'lv-' + line.level"
      >
        <span class="log-time">{{ line.at }}</span>
        <span class="log-badge">{{ LOG_BADGE[line.level] ?? 'LOG' }}</span>
        <span class="log-text">{{ line.text }}</span>
      </div>
    </div>
  </section>
</template>