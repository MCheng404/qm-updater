/**
 * 版本号「距离感应放大」：鼠标靠近版本号时平滑放大，离开恢复。
 * 只操作 .item-ver 元素的 fontSize / opacity，通过 rAF 合并并在无实质变化时跳过，
 * 避免每帧全表重排。列表结构变化（watchSource）时重新测量节点坐标。
 */
import { nextTick, onBeforeUnmount, onMounted, watch, type Ref, type WatchSource } from 'vue';

const VER_BASE_SIZE = 11.5;
const VER_MAX_SIZE = 15.5;
const VER_RADIUS = 150;

interface VerNode {
  el: HTMLElement;
  cx: number;
  cy: number;
  t: number;
}

export function useProximityZoom(
  container: Ref<HTMLElement | undefined>,
  watchSource?: WatchSource,
): void {
  let verCache: VerNode[] = [];
  let removeListeners: (() => void) | null = null;

  function cacheVerNodes(): void {
    const root = container.value;
    if (!root) {
      verCache = [];
      return;
    }
    verCache = Array.from(root.querySelectorAll<HTMLElement>('.item-ver')).map((el) => {
      const r = el.getBoundingClientRect();
      // t 置 -1：强制下一帧写一次初始值
      return { el, cx: r.left + r.width / 2, cy: r.top + r.height / 2, t: -1 };
    });
  }

  function setupProximityZoom(): void {
    const el = container.value;
    if (!el) return;

    let frame = 0;
    let px = -9999;
    let py = -9999;

    const paint = (): void => {
      frame = 0;
      for (const node of verCache) {
        const dx = px - node.cx;
        const dy = py - node.cy;
        const dist = Math.sqrt(dx * dx + dy * dy);

        // smoothstep：靠近时变化柔和，远离时快速回落
        const raw = Math.max(0, Math.min(1, 1 - dist / VER_RADIUS));
        const t = raw * raw * (3 - 2 * raw);

        // 无实质变化就跳过，避免每帧全表重排
        if (Math.abs(t - node.t) < 0.008) continue;
        node.t = t;

        node.el.style.fontSize = `${(VER_BASE_SIZE + (VER_MAX_SIZE - VER_BASE_SIZE) * t).toFixed(2)}px`;
        node.el.style.opacity = (0.86 + 0.14 * t).toFixed(3);
      }
    };

    const onMove = (e: MouseEvent): void => {
      px = e.clientX;
      py = e.clientY;
      if (!frame) frame = requestAnimationFrame(paint);
    };
    const onLeave = (): void => {
      px = -9999;
      py = -9999;
      if (!frame) frame = requestAnimationFrame(paint);
    };

    // 滚动 / 缩放时重算坐标（rAF 合并，避免反复强制重排）
    let cacheQueued = false;
    const queueCache = (): void => {
      if (cacheQueued) return;
      cacheQueued = true;
      requestAnimationFrame(() => {
        cacheQueued = false;
        cacheVerNodes();
      });
    };

    el.addEventListener('mousemove', onMove);
    el.addEventListener('mouseleave', onLeave);
    el.addEventListener('scroll', queueCache, { passive: true });
    window.addEventListener('resize', queueCache);

    removeListeners = () => {
      if (frame) cancelAnimationFrame(frame);
      el.removeEventListener('mousemove', onMove);
      el.removeEventListener('mouseleave', onLeave);
      el.removeEventListener('scroll', queueCache);
      window.removeEventListener('resize', queueCache);
    };
  }

  onMounted(() => {
    setupProximityZoom();
    cacheVerNodes();
  });

  if (watchSource !== undefined) {
    watch(watchSource, () => {
      void nextTick(cacheVerNodes);
    });
  }

  onBeforeUnmount(() => {
    removeListeners?.();
    removeListeners = null;
    verCache = [];
  });
}