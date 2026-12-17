<script setup lang="ts">
/** 引导顶部步骤条：显示进度，可点击任意步骤跳转 */
import { ICON } from '../../app/icons';

defineProps<{
  steps: ReadonlyArray<{ labelKey: string }>;
  current: number;
}>();

const emit = defineEmits<{ select: [index: number] }>();
</script>

<template>
  <ol class="ob-stepper">
    <li v-for="(s, i) in steps" :key="s.labelKey">
      <button
        class="ob-step"
        :class="{ active: current === i, done: i < current }"
        type="button"
        :title="$t(s.labelKey)"
        :aria-current="current === i ? 'step' : undefined"
        @click="emit('select', i)"
      >
        <span class="ob-step-num">
          <span v-if="i < current" v-html="ICON.check"></span>
          <template v-else>{{ i + 1 }}</template>
        </span>
        <span class="ob-step-label">{{ $t(s.labelKey) }}</span>
      </button>
    </li>
  </ol>
</template>