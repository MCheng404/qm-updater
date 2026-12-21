<script setup lang="ts">
/**
 * 主视图（label=main）：更新列表 / 状态栏 / 进度条 / 筛选工具条。
 * 核心逻辑在 composables/useUpdater.ts，日志面板在 components/LogPanel.vue，
 * 版本号距离感应放大在 composables/useProximityZoom.ts。
 */
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue';
import { useI18n } from 'vue-i18n';
import UpdateItem from '../components/UpdateItem.vue';
import LogPanel from '../components/LogPanel.vue';
import { ICON } from '../app/icons';
import { useUpdater, SOURCE_ORDER } from '../composables/useUpdater';
import { useProximityZoom } from '../composables/useProximityZoom';

const { t } = useI18n();

const {
  checked,
  busy,
  activeTask,
  cancelling,
  failedIds,
  animateItems,
  progress,
  progressFillKey,
  statusLeftText,
  statusRightText,
  setBtnSelEl,
  setStatusRightEl,
  visibleItems,
  filteredItems,
  selectedCount,
  selectedFilteredCount,
  allFilteredSelected,
  someFilteredSelected,
  filterSource,
  filterQuery,
  hasActiveFilter,
  noMatch,
  sourceCounts,
  headTitle,
  groups,
  emptyState,
  sourceIcon,
  itemDelay,
  onItemToggle,
  onGroupCheck,
  onIgnoreVersion,
  onIgnoreForever,
  setFilterSource,
  setFilterQuery,
  clearFilters,
  onSelectFiltered,
  doCheck,
  doCancel,
  doUpdateSelected,
  doUpdateAll,
} = useUpdater();

const listScroll = ref<HTMLElement>();
const searchInput = ref<HTMLInputElement>();
const logPanel = ref<InstanceType<typeof LogPanel>>();

useProximityZoom(listScroll, groups);

const checking = computed(() => busy.value && activeTask.value === 'check');
const progressVisible = computed(() => checking.value || progress.value.visible);
const progressText = computed(() => (checking.value ? t('status.checking') : progress.value.text));

function jumpToLog(): void {
  logPanel.value?.jumpToLog();
}

function onSearchInput(e: Event): void {
  setFilterQuery((e.target as HTMLInputElement).value);
}

function onFilteredCheck(e: Event): void {
  onSelectFiltered((e.target as HTMLInputElement).checked);
}

/** 命令面板 / Ctrl+F 聚焦搜索框、查看日志 */
function onViewCommand(e: Event): void {
  const command = (e as CustomEvent<string>).detail;
  if (command === 'focus-search') {
    void nextTick(() => searchInput.value?.focus());
  } else if (command === 'show-log') {
    jumpToLog();
  }
}

onMounted(() => {
  window.addEventListener('qm:command', onViewCommand);
});

onUnmounted(() => {
  window.removeEventListener('qm:command', onViewCommand);
});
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

    <div v-if="visibleItems.length > 0" class="updates-toolbar">
      <div class="filter-search">
        <span class="filter-search-icon" v-html="ICON.searchSmall"></span>
        <input
          ref="searchInput"
          class="filter-input"
          type="search"
          :value="filterQuery"
          :placeholder="$t('toolbar.search')"
          :aria-label="$t('toolbar.search')"
          spellcheck="false"
          @input="onSearchInput"
          @keydown.esc="clearFilters"
        />
        <button
          v-if="filterQuery"
          class="filter-clear"
          type="button"
          :title="$t('action.clearFilter')"
          :aria-label="$t('action.clearFilter')"
          @click="setFilterQuery('')"
        >
          ×
        </button>
      </div>

      <div class="source-chips" role="group" :aria-label="$t('nav.updates')">
        <button
          class="source-chip"
          :class="{ active: filterSource === 'all' }"
          type="button"
          @click="setFilterSource('all')"
        >
          <span>{{ $t('toolbar.allSources') }}</span>
          <span class="chip-count">{{ visibleItems.length }}</span>
        </button>
        <button
          v-for="source in SOURCE_ORDER"
          :key="source"
          class="source-chip"
          :class="{ active: filterSource === source }"
          type="button"
          :disabled="sourceCounts[source] === 0"
          :title="$t('group.' + source)"
          @click="setFilterSource(source)"
        >
          <span class="source-chip-icon" v-html="sourceIcon(source)"></span>
          <span>{{ $t('sourceShort.' + source) }}</span>
          <span class="chip-count">{{ sourceCounts[source] }}</span>
        </button>
      </div>

      <div class="toolbar-selection">
        <span v-if="hasActiveFilter" class="toolbar-showing">
          {{ $t('toolbar.showing', { shown: filteredItems.length, total: visibleItems.length }) }}
        </span>
        <button
          v-if="selectedFilteredCount > 0"
          class="toolbar-link"
          type="button"
          @click="onSelectFiltered(false)"
        >
          {{ $t('toolbar.clearSelection') }}
        </button>
        <button
          v-else-if="filteredItems.length > 0"
          class="toolbar-link"
          type="button"
          @click="onSelectFiltered(true)"
        >
          {{ $t('toolbar.selectAll') }}
        </button>
        <label
          class="cb toolbar-cb"
          :title="$t('action.selectAllFiltered')"
          :aria-label="$t('action.selectAllFiltered')"
        >
          <input
            type="checkbox"
            :checked="allFilteredSelected"
            :indeterminate.prop="someFilteredSelected"
            :aria-label="$t('action.selectAllFiltered')"
            @change="onFilteredCheck"
          />
          <span class="box"></span>
        </label>
      </div>
    </div>

    <div class="progress-wrap" v-show="progressVisible">
      <div class="progress-bar" :class="{ indeterminate: checking }">
        <div
          class="progress-fill"
          :key="progressFillKey"
          :class="{ done: progress.done }"
          :style="checking ? undefined : { width: progress.pct + '%' }"
        ></div>
      </div>
      <span class="progress-text">{{ progressText }}</span>
      <button
        v-if="busy"
        class="progress-cancel"
        type="button"
        :disabled="cancelling"
        @click="doCancel"
      >
        <span v-html="ICON.x"></span>
        <span>{{ cancelling ? $t('status.cancelling') : $t('btn.cancelTask') }}</span>
      </button>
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
                @change="onGroupCheck(group.items, $event)"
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

      <div v-else-if="noMatch" class="pane-empty">
        <div class="empty-inner">
          <span class="empty-icon" v-html="ICON.search"></span>
          <span class="empty-text">{{ $t('toolbar.noMatch') }}</span>
          <button class="mini-btn empty-action" type="button" @click="clearFilters">
            {{ $t('btn.clearFilters') }}
          </button>
        </div>
      </div>
    </div>

    <LogPanel ref="logPanel" />
  </main>
</template>