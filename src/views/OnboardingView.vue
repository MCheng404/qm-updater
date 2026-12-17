<script setup lang="ts">
/**
 * 首次启动引导（设置向导）外壳。
 *
 * - 首次安装启动（未完成过引导）时由 App.vue 自动展示
 * - 完成后不再自动弹出，可在「设置 → 设置引导」中随时重新打开
 * - 精简为 4 步：外观 / 字体 / 启动与通知 / 完成；各步骤为独立组件
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { useOnboardingStore } from '../app/stores';
import { ICON } from '../app/icons';
import OnboardingStepper from '../components/onboarding/OnboardingStepper.vue';
import AppearanceStep from '../components/onboarding/AppearanceStep.vue';
import FontStep from '../components/onboarding/FontStep.vue';
import GeneralStep from '../components/onboarding/GeneralStep.vue';
import DoneStep from '../components/onboarding/DoneStep.vue';

const onboarding = useOnboardingStore();

const STEPS: ReadonlyArray<{ labelKey: string }> = [
  { labelKey: 'onboarding.stepAppearance' },
  { labelKey: 'onboarding.stepFont' },
  { labelKey: 'onboarding.stepGeneral' },
  { labelKey: 'onboarding.stepDone' },
];
const LAST = STEPS.length - 1;
const step = ref(0);
const bodyEl = ref<HTMLElement>();
const isLast = computed(() => step.value === LAST);

function go(i: number): void {
  const target = Math.max(0, Math.min(LAST, i));
  if (target === step.value) return;
  step.value = target;
  void nextTick(() => bodyEl.value?.scrollTo({ top: 0 }));
}
function back(): void {
  go(step.value - 1);
}
function next(): void {
  if (!isLast.value) go(step.value + 1);
}
function finish(): void {
  onboarding.complete();
}
function closeFromSettings(): void {
  onboarding.close();
}

/** 从设置页重新进入时，Esc 等同于关闭；首次启动不响应，避免误触跳过 */
function onKeydown(e: KeyboardEvent): void {
  if (e.key === 'Escape' && !onboarding.firstRun && onboarding.active) {
    closeFromSettings();
  }
}

onMounted(() => {
  window.addEventListener('keydown', onKeydown);
});
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown);
});
</script>

<template>
  <section class="onboarding" role="dialog" aria-modal="true" :aria-label="$t('onboarding.title')">
    <!-- 顶部：标题 + 步骤进度 + 跳过/关闭 -->
    <header class="ob-top">
      <div class="ob-brand">
        <span class="ob-brand-dot"></span>
        <h1 class="ob-title">{{ $t('onboarding.title') }}</h1>
      </div>
      <div class="ob-top-right">
        <span class="ob-count mono">
          {{ $t('onboarding.stepProgress', { current: step + 1, total: STEPS.length }) }}
        </span>
        <button v-if="onboarding.firstRun" class="mini-btn" type="button" @click="finish">
          {{ $t('onboarding.skip') }}
        </button>
        <button v-else class="mini-btn" type="button" @click="closeFromSettings">
          {{ $t('onboarding.close') }}
        </button>
      </div>
    </header>

    <OnboardingStepper :steps="STEPS" :current="step" @select="go" />

    <!-- 步骤内容 -->
    <div ref="bodyEl" class="ob-body">
      <AppearanceStep v-if="step === 0" />
      <FontStep v-else-if="step === 1" />
      <GeneralStep v-else-if="step === 2" />
      <DoneStep v-else />
    </div>

    <!-- 底部导航 -->
    <footer class="ob-foot">
      <button class="btn" type="button" :disabled="step === 0" @click="back">
        <span v-html="ICON.arrowLeft"></span>
        <span>{{ $t('onboarding.back') }}</span>
      </button>
      <button v-if="!isLast" class="btn btn-primary" type="button" @click="next">
        <span>{{ $t('onboarding.next') }}</span>
        <span v-html="ICON.arrowRight"></span>
      </button>
      <button v-else class="btn btn-primary" type="button" @click="finish">
        <span v-html="ICON.check"></span>
        <span>{{ onboarding.firstRun ? $t('onboarding.finish') : $t('onboarding.finishEdit') }}</span>
      </button>
    </footer>
  </section>
</template>