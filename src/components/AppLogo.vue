<script setup lang="ts">
/**
 * QM Updater 标志（黄/青双环交织，与 Android 端应用图标同款）。
 * Animated 时首次挂载/refreshKey 变化会重播描线动画（reduce-motion 下由 CSS 直接呈现完成态）。
 */
withDefaults(
  defineProps<{
    size?: number;
    /** 变化时强制重建 SVG 以重播绘制动画 */
    refreshKey?: number | string;
  }>(),
  { size: 56, refreshKey: 0 },
);
</script>

<template>
  <div class="about-logo">
    <svg
      :key="refreshKey"
      class="about-logo-svg"
      viewBox="0 0 64 64"
      :width="size"
      :height="size"
      fill="none"
    >
      <path
        class="icon-seg seg-a2"
        d="M46.55 46.55A12 20 0 0 1 17.45 17.45"
        stroke="var(--warn)"
        stroke-width="6.5"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <path
        class="icon-seg seg-b1"
        d="M17.45 17.45A20 12 0 0 0 46.55 46.55"
        stroke="var(--accent)"
        stroke-width="6.5"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <path
        class="icon-seg seg-a1"
        d="M46.55 46.55A12 20 0 0 0 17.45 17.45"
        stroke="var(--warn)"
        stroke-width="6.5"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
      <path
        class="icon-seg seg-b2"
        d="M17.45 17.45A20 12 0 0 1 46.55 46.55"
        stroke="var(--accent)"
        stroke-width="6.5"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
    </svg>
  </div>
</template>