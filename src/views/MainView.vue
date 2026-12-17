<script setup lang="ts">
/**
 * 主视图（label=main）：更新列表 / 状态栏 / 进度条。
 * 核心逻辑在 composables/useUpdater.ts，日志面板在 components/LogPanel.vue，
 * 版本号距离感应放大在 composables/useProximityZoom.ts。
 */
import { ref } from 'vue';
import UpdateItem from '../components/UpdateItem.vue';
import LogPanel from '../components/LogPanel.vue';
import { ICON } from '../app/icons';
import { useUpdater } from '../composables/useUpdater';
import { useProximityZoom } from '../composables/useProximityZoom';

const {
  checked,
  busy,
  failedIds,
  animateItems,
  progress,
  progressFillKey,
  statusLeftText,
  statusRightText,
  setBtnSelEl,
  setStatusRightEl,
  visibleItems,
  selectedCount,
  headTitle,
  groups,
  emptyState,
  sourceIcon,
  itemDelay,
  onItemToggle,
  onGroupCheck,
  onIgnoreVersion,
  onIgnoreForever,
  doCheck,
  doUpdateSelected,
  doUpdateAll,
} = useUpdater();

const listScroll = ref<HTMLElement>();
const logPanel = ref<InstanceType<typeof LogPanel>>();

useProximityZoom(listScroll, groups);

function jumpToLog(): void {
  logPanel.value?.jumpToLog();
}
</script>

<template>
  <main class="view">
    <header class="updates-head">
      <div class="head-text">
        <h1 class="head-title">{{ headTitle }}</h1>
        <p class="head-sub">
          <span>{{ statusLeftText }}</span>
          <span v-if="statusRightText" :ref="setStatusRightEl" class="head-sub-extra">
            · {{ statusRightText }}
          </span>
        </p>
      </div>
      <div class="head-actions">
        <button class="btn" type="button" :disabled="busy" @click="doCheck">
          <span class="btn-spinner" v-show="busy"></span>
          <span v-html="ICON.refresh"></span>
          <span>{{ busy ? $t('btn.checking') : $t('btn.check') }}</span>
        </button>
        <button
          :ref="setBtnSelEl"
          class="btn btn-primary"
          type="button"
          :disabled="busy || selectedCount === 0"
          @click="doUpdateSelected"
        >
          {{ $t('btn.updateSelectedCount', { count: selectedCount }) }}
        </button>
        <button
          class="btn btn-primary"
          type="button"
          :disabled="busy || visibleItems.length === 0"
          @click="doUpdateAll"
        >
          <span v-html="ICON.download"></span>
          <span>{{ $t('btn.updateAll') }}</span>
        </button>
      </div>
    </header>

    <div class="progress-wrap" v-show="progress.visible">
      <div class="progress-bar">
        <div
          class="progress-fill"
          :key="progressFillKey"
          :class="{ done: progress.done }"
          :style="{ width: progress.pct + '%' }"
        ></div>
      </div>
      <span class="progress-text">{{ progress.text }}</span>
    </div>

    <div class="updates-body">
      <div ref="listScroll" class="list-scroll" :class="{ 'no-anim': !animateItems }">
        <section v-for="group in groups" :key="group.source" class="source-block">
          <div class="source-head">
            <span class="source-icon" v-html="sourceIcon(group.source)"></span>
            <span class="source-title">{{ $t('group.' + group.source) }}</span>
            <span class="source-count">{{ group.items.length }}</span>
            <label
              class="cb source-check"
              :title="$t('action.selectAllIn', { group: $t('group.' + group.source) })"
            >
              <input
                type="checkbox"
                :checked="group.allChecked"
                :indeterminate.prop="group.someChecked"
                :aria-label="$t('action.selectAllIn', { group: $t('group.' + group.source) })"
                @change="onGroupCheck(group.source, $event)"
              />
              <span class="box"></span>
            </label>
          </div>
          <div class="card-grid">
            <UpdateItem
              v-for="(item, ii) in group.items"
              :key="item.id"
              :item="item"
              :checked="checked.has(item.id)"
              :failed="failedIds.has(item.id)"
              :style="itemDelay(group.startIndex + ii)"
              @toggle="onItemToggle"
              @ignore-version="onIgnoreVersion"
              @ignore-forever="onIgnoreForever"
              @view-log="jumpToLog"
            />
          </div>
        </section>
      </div>

      <div v-if="emptyState" class="pane-empty">
        <div class="empty-inner">
          <span class="empty-icon" :class="{ spin: emptyState.spin }" v-html="emptyState.icon"></span>
          <span class="empty-text">{{ $t(emptyState.key, emptyState.vars ?? {}) }}</span>
        </div>
      </div>
    </div>

    <LogPanel ref="logPanel" />
  </main>
</template>