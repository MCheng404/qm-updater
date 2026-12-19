<script setup lang="ts">
/**
 * 关于窗口（label=about）。
 * 由旧版 src/about.ts + about.html 移植为 Vue 响应式实现。
 */
import { computed, onActivated, onBeforeUnmount, onMounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import { getVersion } from '@tauri-apps/api/app';
import { open } from '@tauri-apps/plugin-shell';
import AppLogo from '../components/AppLogo.vue';
import { pickLatestDesktopRelease, isNewerVersion } from '../app/release';
import { ipc } from '../app/api';
import { errorMessage } from '../app/errors';

const { t } = useI18n();

/** 每次进入关于视图自增，重建 hero SVG → 图标"绘制出现"动画重新播放 */
const drawKey = ref(0);
onActivated(() => {
  drawKey.value++;
});

const GITHUB_PROFILE = 'https://github.com/MCheng404';
const GITHUB_REPO = 'https://github.com/MCheng404/qm-updater';
const COOLAPK_PROFILE = 'https://www.coolapk.com/u/22414815';
const CODEBERG_PROFILE = 'https://codeberg.org/MCheng404';
const CODEBERG_REPO = 'https://codeberg.org/MCheng404/qm-updater';
/** GitHub Releases 列表（需要多条才能筛出桌面版，故用列表接口而非 /latest） */
const REPO_API = 'https://api.github.com/repos/MCheng404/qm-updater/releases?per_page=20';
/**
 * 国内网络直连 api.github.com 经常被 403 限流或超时；这些代理会转发 API 且带
 * Access-Control-Allow-Origin: *，可与官方直连并行竞速，取最先成功的一份。
 */
const REPO_API_MIRRORS = ['https://gh-proxy.org/', 'https://gh-proxy.com/'];

/** 并行请求多个 GitHub 入口（直连 + 加速），返回最先成功的 JSON；全部失败才抛出错误。 */
async function fetchGithubReleases(urls: string[], timeoutMs: number): Promise<unknown> {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), timeoutMs);
  try {
    const attempts = urls.map(async (url) => {
      const res = await fetch(url, {
        headers: { Accept: 'application/vnd.github.v3+json' },
        signal: controller.signal,
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      return (await res.json()) as unknown;
    });
    return await new Promise<unknown>((resolve, reject) => {
      let pending = attempts.length;
      let firstError: unknown = null;
      for (const attempt of attempts) {
        attempt.then(resolve).catch((error: unknown) => {
          if (firstError === null) firstError = error;
          pending -= 1;
          if (pending === 0) reject(firstError);
        });
      }
    });
  } finally {
    window.clearTimeout(timer);
  }
}

const version = ref('2.5.15');
const arch = ref('x64');
const platform = ref('Windows');
const checking = ref(false);

type StatusKind = 'idle' | 'checking' | 'new' | 'ok' | 'error';
const status = ref<{ kind: StatusKind; version?: string; url?: string }>({ kind: 'idle' });

/** 组件是否仍挂载：卸载后不再回写状态 */
let mounted = true;
onBeforeUnmount(() => {
  mounted = false;
});

const statusText = computed(() => {
  switch (status.value.kind) {
    case 'checking':
      return t('about.checking');
    case 'ok':
      return t('about.upToDate');
    case 'error':
      return t('common.error');
    case 'new':
      return `${t('about.newVersion')}: v${status.value.version ?? ''}`;
    default:
      return '';
  }
});

/** 检查 GitHub 最新桌面版 */
async function checkUpdate(): Promise<void> {
  if (checking.value) return;
  checking.value = true;
  status.value = { kind: 'checking' };

  // GitHub API 在国内网络下可能限流或长时间无响应：直连与镜像并行竞速，整体加超时
  try {
    const releases = await fetchGithubReleases(
      [REPO_API, ...REPO_API_MIRRORS.map((prefix) => `${prefix}${REPO_API}`)],
      8000,
    );
    if (!mounted) return;
    const latest = pickLatestDesktopRelease(releases);
    const current = await getVersion();
    if (!mounted) return;

    if (!latest) {
      // 列表里一个桌面版都没有：不能报"已是最新"，那是错误结论
      status.value = { kind: 'error' };
    } else if (isNewerVersion(latest.version, current)) {
      status.value = { kind: 'new', version: latest.version, url: latest.url };
    } else {
      status.value = { kind: 'ok' };
    }
  } catch (e) {
    if (!mounted) return;
    console.warn('[about] 检查更新失败', e);
    // 网络失败时明确提示错误，而不是谎报"已是最新版本"
    status.value = { kind: 'error' };
  } finally {
    if (mounted) checking.value = false;
  }
}

function openExternal(url: string): void {
  void open(url);
}

function openDownload(): void {
  void open(status.value.url ?? GITHUB_REPO);
}

onMounted(() => {
  // 版本号 + 架构 + 平台
  void getVersion()
    .then((v) => {
      if (mounted) version.value = v;
    })
    .catch(() => {
      if (mounted) version.value = '—';
    });

  void ipc
    .getSystemInfo()
    .then((info) => {
      if (!mounted) return;
      arch.value = info.arch === 'x86_64' ? 'x64' : info.arch === 'aarch64' ? 'ARM64' : info.arch;
      platform.value = info.platform === 'windows' ? 'Windows' : info.platform;
    })
    .catch((e) => {
      console.warn('[about] 获取架构信息失败', errorMessage(e));
    });
});

/* 文档标题由 App.vue 统一维护 */
</script>

<template>
  <div class="about-scroll">
      <div class="about-hero">
        <!-- :refresh-key 保证每次进入都重建 → 绘制动画重播；reduce-motion 下直接呈现完成态 -->
        <AppLogo :size="56" :refresh-key="drawKey" />
        <h1 class="about-app-name">{{ $t('about.appName') }}</h1>
        <div class="about-version-badge">
          <span>{{ $t('about.version') }}</span>
          <span class="mono">{{ version }}</span>
        </div>
        <div class="about-arch-badge">
          <svg
            viewBox="0 0 16 16"
            width="12"
            height="12"
            fill="none"
            stroke="currentColor"
            stroke-width="1.5"
          >
            <rect x="2" y="3" width="12" height="10" rx="1.5" /><path d="M6 7h4M6 10h4" />
          </svg>
          <span class="mono">{{ arch }}</span>
          <span class="arch-sep">·</span>
          <span>{{ platform }}</span>
        </div>
      </div>

      <p class="about-description">{{ $t('about.description') }}</p>

      <div class="about-section">
        <h3>{{ $t('about.features') }}</h3>
        <ul class="about-features">
          <li><span class="feature-dot"></span><span>{{ $t('about.feature1') }}</span></li>
          <li><span class="feature-dot"></span><span>{{ $t('about.feature2') }}</span></li>
          <li><span class="feature-dot"></span><span>{{ $t('about.feature3') }}</span></li>
          <li><span class="feature-dot"></span><span>{{ $t('about.feature4') }}</span></li>
          <li><span class="feature-dot"></span><span>{{ $t('about.feature5') }}</span></li>
        </ul>
      </div>

      <div class="about-section">
        <h3>{{ $t('about.links') }}</h3>
        <div class="about-links">
          <a
            class="about-link"
            href="#"
            @click.prevent="openExternal(GITHUB_PROFILE)"
          >
            <svg viewBox="0 0 24 24" width="20" height="20" fill="currentColor">
              <path
                d="M12 0C5.37 0 0 5.37 0 12c0 5.31 3.435 9.795 8.205 11.385.6.105.825-.255.825-.57 0-.285-.015-1.23-.015-2.235-3.015.555-3.795-.735-4.035-1.41-.135-.345-.72-1.41-1.23-1.695-.42-.225-1.02-.78-.015-.795.945-.015 1.62.87 1.845 1.23 1.08 1.815 2.805 1.305 3.495.99.105-.78.42-1.305.765-1.605-2.67-.3-5.46-1.335-5.46-5.925 0-1.305.465-2.385 1.23-3.225-.12-.3-.54-1.53.12-3.18 0 0 1.005-.315 3.3 1.23.96-.27 1.98-.405 3-.405s2.04.135 3 .405c2.295-1.56 3.3-1.23 3.3-1.23.66 1.65.24 2.88.12 3.18.765.84 1.23 1.905 1.23 3.225 0 4.605-2.805 5.625-5.475 5.925.435.375.81 1.095.81 2.22 0 1.605-.015 2.895-.015 3.3 0 .315.225.69.825.57A12.02 12.02 0 0024 12c0-6.63-5.37-12-12-12z"
              />
            </svg>
            <span>{{ $t('about.githubProfile') }}</span>
            <svg viewBox="0 0 12 12" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.5">
              <path d="M3 9l6-6M5 3h4v4" />
            </svg>
          </a>
          <a class="about-link" href="#" @click.prevent="openExternal(GITHUB_REPO)">
            <svg
              viewBox="0 0 24 24"
              width="20"
              height="20"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
            >
              <path d="M4 19.5A2.5 2.5 0 016.5 17H20" />
              <path d="M6.5 2H20v20H6.5A2.5 2.5 0 014 19.5v-15A2.5 2.5 0 016.5 2z" />
            </svg>
            <span>{{ $t('about.repository') }}</span>
            <svg viewBox="0 0 12 12" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.5">
              <path d="M3 9l6-6M5 3h4v4" />
            </svg>
          </a>
          <a class="about-link" href="#" @click.prevent="openExternal(COOLAPK_PROFILE)">
            <svg
              viewBox="0 0 24 24"
              width="20"
              height="20"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
            >
              <circle cx="12" cy="8" r="3.2" />
              <path d="M5 20a7 7 0 0114 0" />
            </svg>
            <span>{{ $t('about.coolapkProfile') }}</span>
            <svg viewBox="0 0 12 12" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.5">
              <path d="M3 9l6-6M5 3h4v4" />
            </svg>
          </a>
          <a class="about-link" href="#" @click.prevent="openExternal(CODEBERG_PROFILE)">
            <svg
              viewBox="0 0 24 24"
              width="20"
              height="20"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
            >
              <path d="M8 6l-5 6 5 6M16 6l5 6-5 6M13.5 4l-3 16" />
            </svg>
            <span>{{ $t('about.codebergProfile') }}</span>
            <svg viewBox="0 0 12 12" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.5">
              <path d="M3 9l6-6M5 3h4v4" />
            </svg>
          </a>
          <a class="about-link" href="#" @click.prevent="openExternal(CODEBERG_REPO)">
            <svg
              viewBox="0 0 24 24"
              width="20"
              height="20"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
            >
              <path d="M4 19.5A2.5 2.5 0 016.5 17H20" />
              <path d="M6.5 2H20v20H6.5A2.5 2.5 0 014 19.5v-15A2.5 2.5 0 016.5 2z" />
            </svg>
            <span>{{ $t('about.codebergRepository') }}</span>
            <svg viewBox="0 0 12 12" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.5">
              <path d="M3 9l6-6M5 3h4v4" />
            </svg>
          </a>
        </div>
      </div>

      <div class="about-section">
        <h3>{{ $t('about.checkUpdate') }}</h3>
        <div class="about-update">
          <button class="btn btn-primary" type="button" :disabled="checking" @click="checkUpdate">
            <svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.8">
              <path d="M2 8a6 6 0 0110.5-4M14 8a6 6 0 01-10.5 4M12 2v3h3M4 14v-3H1" />
            </svg>
            <span>{{ $t('about.checkUpdate') }}</span>
          </button>
          <div
            v-if="status.kind !== 'idle'"
            class="about-update-status"
            :class="status.kind === 'new' ? 'new' : status.kind === 'ok' ? 'ok' : status.kind === 'checking' ? 'checking' : ''"
          >
            <span>{{ statusText }}</span>
            <button
              v-if="status.kind === 'new'"
              class="btn btn-primary"
              style="margin-left: 8px"
              type="button"
              @click="openDownload"
            >
              {{ $t('about.download') }}
            </button>
          </div>
        </div>
      </div>

      <div class="about-footer">
        <span>{{ $t('about.madeWith') }}</span>
      </div>
  </div>
</template>
