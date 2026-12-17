/**
 * 单窗口视图路由：updates / settings / about。
 *
 * - 视图状态放在 hash（`#updates` / `#settings` / `#about`），刷新后保持；
 * - Rust 侧 open_settings / open_about 通过 `navigate` 事件切换视图；
 * - 纯解析函数 parseView 单独导出便于单测。
 */
import { onMounted, onUnmounted, ref, type Ref } from 'vue';
import { listen, type UnlistenFn } from '@tauri-apps/api/event';

export type ViewKey = 'updates' | 'settings' | 'about';

export const VIEW_KEYS: readonly ViewKey[] = ['updates', 'settings', 'about'] as const;

export function isViewKey(v: unknown): v is ViewKey {
  return typeof v === 'string' && (VIEW_KEYS as readonly string[]).includes(v);
}

/** 把 location.hash 解析成视图 key，未知/空 hash 回退到 updates */
export function parseView(hash: string): ViewKey {
  const h = hash.replace(/^#\/?/, '').split('?')[0];
  return isViewKey(h) ? h : 'updates';
}

export function viewHash(view: ViewKey): string {
  return `#${view}`;
}

export interface AppRouter {
  view: Ref<ViewKey>;
  navigate: (v: ViewKey) => void;
}

export function useAppRouter(): AppRouter {
  const view = ref<ViewKey>(parseView(typeof location !== 'undefined' ? location.hash : ''));
  let hashHandler: (() => void) | null = null;
  let navigateUnlisten: UnlistenFn | null = null;

  function navigate(v: ViewKey): void {
    view.value = v;
    // replaceState：不产生历史记录，也不触发额外滚动
    if (location.hash !== viewHash(v)) {
      history.replaceState(null, '', viewHash(v));
    }
  }

  onMounted(() => {
    hashHandler = () => {
      view.value = parseView(location.hash);
    };
    window.addEventListener('hashchange', hashHandler);
    // Rust 侧 open_settings / open_about 改为向主窗口发导航事件
    void listen<string>('navigate', (e) => {
      if (isViewKey(e.payload)) navigate(e.payload);
    })
      .then((fn) => {
        navigateUnlisten = fn;
      })
      .catch(() => undefined);
  });

  onUnmounted(() => {
    if (hashHandler) window.removeEventListener('hashchange', hashHandler);
    navigateUnlisten?.();
    navigateUnlisten = null;
  });

  return { view, navigate };
}