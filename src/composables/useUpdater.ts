/**
 * 主视图的更新检查 / 更新执行状态机。
 *
 * 负责：
 * - 多源检查（check_updates）与逐源结果合并（check-source-result）
 * - 勾选、忽略、分组、空状态、状态栏文案
 * - 执行更新（start_update）与进度事件（update-progress）
 * - 启动时的自动检查 / 开机自启动静默检查
 *
 * 日志面板由 components/LogPanel.vue 独立监听 update-log 事件。
 */
import { computed, onMounted, onUnmounted, ref, watch } from 'vue';
import { useI18n } from 'vue-i18n';
import { listen, type UnlistenFn } from '@tauri-apps/api/event';
import { getCurrentWindow, ProgressBarStatus } from '@tauri-apps/api/window';
import { ipc } from '../app/api';
import { isItemIgnored } from '../app/app-settings';
import { matchBuiltinIcon } from '../app/builtin-icons';
import { ICON, SOURCE_ICON } from '../app/icons';
import { errorMessage, shortError } from '../app/errors';
import { pulse, popCheckbox } from '../app/dom';
import { useAppSettingsStore } from '../app/stores';
import { runtimeState } from '../app/runtime-state';
import type { Progress, SourceKind, UpdateItem } from '../app/types';

export const SOURCE_ORDER: SourceKind[] = ['agent', 'npm', 'winget', 'pip'];
export const STAGGER_STEP_MS = 30;
export const STAGGER_CAP = 20;

export interface ItemGroup {
  source: SourceKind;
  items: UpdateItem[];
  startIndex: number;
  allChecked: boolean;
  someChecked: boolean;
}

export interface EmptyState {
  key: string;
  icon: string;
  vars?: Record<string, string | number>;
  spin?: boolean;
}

interface StatusText {
  key: string | null;
  vars?: Record<string, string | number>;
}

export function sourceIcon(source: SourceKind): string {
  return SOURCE_ICON[source] ?? ICON.package;
}

export function useUpdater() {
  const { t } = useI18n();
  const appSettingsStore = useAppSettingsStore();
  const appSettings = computed(() => appSettingsStore.state);

  /* ============ 状态 ============ */
  const items = ref<UpdateItem[]>([]);
  const checked = ref(new Set<string>());
  const busy = ref(false);
  const scanned = ref(false);
  const failedIds = ref(new Set<string>());
  const lastCheckError = ref<string | null>(null);
  const lastCheckCancelled = ref(false);
  /** 当前正在执行的任务类型，供取消按钮与命令面板判断 */
  const activeTask = ref<'check' | 'update' | null>(null);
  const cancelling = ref(false);
  /** 正在等待中的取消请求是否来自用户主动点击（区分任务正常结束） */
  let cancelRequested = false;
  /** 仅"新一次扫描完成"为 true：播放入场动画；其余渲染一律 false */
  const animateItems = ref(false);
  /** 列表筛选：来源 + 关键词 */
  const filterSource = ref<SourceKind | 'all'>('all');
  const filterQuery = ref('');
  const isAutostart = ref(false);
  /** 组件是否仍挂载：卸载后不再回写状态、不再响应事件 */
  const alive = ref(true);
  /** 已注册的 Tauri 事件取消函数，卸载时统一注销 */
  const unlisteners: UnlistenFn[] = [];

  const btnSel = ref<HTMLElement>();
  const statusRightEl = ref<HTMLElement>();

  /** 模板回调 ref（替代字符串 ref，避免解构后 vue-tsc 误报未使用） */
  function setBtnSelEl(el: unknown): void {
    btnSel.value = (el as HTMLElement | null) ?? undefined;
  }
  function setStatusRightEl(el: unknown): void {
    statusRightEl.value = (el as HTMLElement | null) ?? undefined;
  }

  const progress = ref({ visible: false, pct: 0, text: '', done: false });
  const progressFillKey = ref(0);

  /* 状态栏内容以 key + 插值保存，语言切换时 computed 自动重建 */
  const statusLeft = ref<StatusText>({ key: 'status.idle' });
  const statusRight = ref<StatusText>({ key: null });
  const statusLeftText = computed(() =>
    statusLeft.value.key ? t(statusLeft.value.key, statusLeft.value.vars ?? {}) : '',
  );
  const statusRightText = computed(() =>
    statusRight.value.key ? t(statusRight.value.key, statusRight.value.vars ?? {}) : '',
  );

  /* ============ 计算属性 ============ */

  /** 当前"未被忽略"的项 —— 列表里真正显示出来的那些（items 是全量，含黑名单项） */
  const visibleItems = computed(() =>
    items.value.filter((i) => !isItemIgnored(i.id, i.latest, appSettings.value)),
  );
  const ignoredCount = computed(() => items.value.length - visibleItems.value.length);
  const selectedCount = computed(
    () => visibleItems.value.filter((i) => checked.value.has(i.id)).length,
  );

  /** 页面标题：未扫描显示"可更新项"，扫描后显示数量 */
  const headTitle = computed(() =>
    scanned.value ? t('updates.title', { count: visibleItems.value.length }) : t('updates.titleIdle'),
  );

  const groups = computed<ItemGroup[]>(() => {
    const out: ItemGroup[] = [];
    let startIndex = 0;
    for (const source of SOURCE_ORDER) {
      const groupItems = filteredItems.value.filter((i) => i.source === source);
      if (groupItems.length === 0) continue;
      const sel = groupItems.filter((i) => checked.value.has(i.id)).length;
      out.push({
        source,
        items: groupItems,
        startIndex,
        allChecked: sel === groupItems.length,
        someChecked: sel > 0 && sel < groupItems.length,
      });
      startIndex += groupItems.length;
    }
    return out;
  });

  /** 各来源数量（用于筛选胶囊） */
  const sourceCounts = computed<Record<SourceKind, number>>(() => {
    const counts: Record<SourceKind, number> = { agent: 0, npm: 0, winget: 0, pip: 0 };
    for (const item of visibleItems.value) counts[item.source] += 1;
    return counts;
  });

  /** 经过来源与关键词筛选后的项（只用于展示，选中集合仍基于完整可见列表） */
  const filteredItems = computed<UpdateItem[]>(() => {
    const query = filterQuery.value.trim().toLowerCase();
    return visibleItems.value.filter((item) => {
      if (filterSource.value !== 'all' && item.source !== filterSource.value) return false;
      if (!query) return true;
      return [item.name, item.pkgId ?? '', item.current, item.latest, item.source].some((field) =>
        field.toLowerCase().includes(query),
      );
    });
  });

  const hasActiveFilter = computed(
    () => filterSource.value !== 'all' || filterQuery.value.trim().length > 0,
  );

  const selectedFilteredCount = computed(
    () => filteredItems.value.filter((i) => checked.value.has(i.id)).length,
  );
  const allFilteredSelected = computed(
    () => filteredItems.value.length > 0 && selectedFilteredCount.value === filteredItems.value.length,
  );
  const someFilteredSelected = computed(
    () => selectedFilteredCount.value > 0 && selectedFilteredCount.value < filteredItems.value.length,
  );

  /** 有可更新项但全部被筛选条件过滤掉了 */
  const noMatch = computed(
    () =>
      scanned.value &&
      !lastCheckError.value &&
      visibleItems.value.length > 0 &&
      filteredItems.value.length === 0,
  );

  /** 列表空状态：传 i18n key 而非成品文本，语言切换自动重建 */
  const emptyState = computed<EmptyState | null>((): EmptyState | null => {
    if (!scanned.value) {
      if (busy.value) return { key: 'empty.scanning', icon: ICON.refresh, spin: true };
      return { key: 'empty.notScanned', icon: ICON.search };
    }
    if (lastCheckError.value) {
      return {
        key: 'status.checkFailedDetail',
        icon: ICON.alert,
        vars: { error: lastCheckError.value.slice(0, 90) },
      };
    }
    if (visibleItems.value.length === 0) {
      if (items.value.length === 0) {
        if (lastCheckCancelled.value) return { key: 'empty.checkCancelled', icon: ICON.search };
        return { key: 'empty.allLatest', icon: ICON.checkCircle };
      }
      return { key: 'empty.allIgnored', icon: ICON.eyeOffBig, vars: { count: items.value.length } };
    }
    return null;
  });

  /* ============ 勾选 ============ */

  function onItemToggle(id: string, on: boolean): void {
    if (on) checked.value.add(id);
    else checked.value.delete(id);
  }

  function setFilterSource(source: SourceKind | 'all'): void {
    filterSource.value = source;
  }

  function setFilterQuery(query: string): void {
    filterQuery.value = query;
  }

  function clearFilters(): void {
    filterSource.value = 'all';
    filterQuery.value = '';
  }

  function onSelectFiltered(on: boolean): void {
    for (const item of filteredItems.value) {
      if (on) checked.value.add(item.id);
      else checked.value.delete(item.id);
    }
  }

  function onGroupCheck(items: UpdateItem[], e: Event): void {
    const input = e.target as HTMLInputElement;
    // 只作用于传入的可见（且经过筛选的）项，不能把被忽略的项塞进 checked
    for (const item of items) {
      if (input.checked) checked.value.add(item.id);
      else checked.value.delete(item.id);
    }
    popCheckbox(input);
  }

  function onIgnoreVersion(item: UpdateItem): void {
    appSettingsStore.ignoreVersion(item.id, item.latest);
    checked.value.delete(item.id);
  }

  function onIgnoreForever(item: UpdateItem): void {
    appSettingsStore.ignoreForever(item.id);
    checked.value.delete(item.id);
  }

  /** 选中集合收敛到可见项（黑名单在设置页改过之后） */
  watch(visibleItems, () => {
    const visible = new Set(visibleItems.value.map((i) => i.id));
    for (const id of Array.from(checked.value)) {
      if (!visible.has(id)) checked.value.delete(id);
    }
  });

  /** 选中数变化时弹一下，给"选中了几个"一个即时反馈 */
  watch(selectedCount, () => pulse(btnSel.value, 'pulse-pop'));

  watch(
    [busy, activeTask, visibleItems, selectedCount],
    () => {
      runtimeState.busy = busy.value;
      runtimeState.activeTask = activeTask.value;
      runtimeState.visibleCount = visibleItems.value.length;
      runtimeState.selectedCount = selectedCount.value;
    },
    { immediate: true },
  );

  /** 更新结束：隐藏进度条 */
  watch(busy, (v) => {
    if (!v) progress.value = { ...progress.value, visible: false };
  });

  /* ============ 状态栏 ============ */

  function setStatusLeft(key: string, vars?: Record<string, string | number>): void {
    statusLeft.value = { key, vars };
  }

  function setStatusRight(key: string | null, vars?: Record<string, string | number>): void {
    statusRight.value = { key, vars };
  }

  /* ============ Windows 任务栏进度 ============ */

function setTaskbar(status: ProgressBarStatus, progress?: number): void {
    const win = getWindow();
    if (!win) return;
    const payload =
      status === ProgressBarStatus.Normal && progress !== undefined
        ? { status, progress: Math.max(0, Math.min(1, progress)) }
        : { status };
    void win.setProgressBar(payload).catch(() => undefined);
  }

  /* ============ 进度 ============ */

  function onProgress(p: Progress): void {
    if (p.status === 'done') {
      progress.value = { visible: true, pct: 100, text: `${p.total} / ${p.total}`, done: true };
      setTaskbar(ProgressBarStatus.None);
      // key 变化 → 元素重建 → done 收尾动画重新播放
      progressFillKey.value++;
      return;
    }
    if (p.status === 'cancelled') {
      const pct = p.total > 0 ? Math.round((p.done / p.total) * 100) : 0;
      progress.value = {
        visible: true,
        pct,
        text: `${p.done} / ${p.total}`,
        done: false,
      };
      return;
    }
    const pct = p.total > 0 ? Math.round((p.done / p.total) * 100) : 0;
    setTaskbar(ProgressBarStatus.Normal, p.total > 0 ? p.done / p.total : 0);
    progress.value = {
      visible: true,
      pct,
      text: p.currentName ? `${p.done} / ${p.total} · ${p.currentName}` : `${p.done} / ${p.total}`,
      done: false,
    };
  }

  /** 合并多批结果（按 id 去重，后到的覆盖先到的同 id 项） */
  function mergeById(base: UpdateItem[], incoming: UpdateItem[]): UpdateItem[] {
    const map = new Map<string, UpdateItem>();
    for (const item of base) map.set(item.id, item);
    for (const item of incoming) map.set(item.id, item);
    return Array.from(map.values());
  }

  /** 用户取消当前检查 / 更新任务 */
  async function doCancel(): Promise<void> {
    if (!busy.value || cancelling.value) return;
    cancelling.value = true;
    cancelRequested = true;
    setStatusLeft('status.cancelling');
    try {
      await ipc.cancelPendingTasks();
    } catch (e) {
      cancelRequested = false;
      cancelling.value = false;
      if (alive.value) setStatusLeft('status.cancelFailed', { error: shortError(e, 60) });
    }
  }

  /* ============ 主流程 ============ */

  async function fetchIconsFor(list: UpdateItem[]): Promise<void> {
    // 已有图标的项（如 Agent 平台品牌图标）无需被动获取，
    // 其余项交给后端（首次会触发 PowerShell 扫描注册表，5~10s）
    try {
      const needIcons = list.filter((i) => !i.icon && !matchBuiltinIcon(i));
      const icons = await ipc.fetchIcons(needIcons);
      if (!alive.value) return;
      if (icons && Object.keys(icons).length > 0) {
        for (const item of items.value) {
          if (icons[item.id]) item.icon = icons[item.id];
        }
      }
    } catch (e) {
      if (!alive.value) return;
      setStatusRight('status.iconFailed', { error: shortError(e, 40) });
    }
  }

  async function doCheck(): Promise<void> {
    if (busy.value) return;
    busy.value = true;
    activeTask.value = 'check';
    cancelling.value = false;
    cancelRequested = false;
    setTaskbar(ProgressBarStatus.Indeterminate);
    setStatusLeft('status.checking');
    setStatusRight(null);

    items.value = [];
    checked.value = new Set();
    failedIds.value = new Set();
    lastCheckError.value = null;
    lastCheckCancelled.value = false;
    scanned.value = false; // 进入"扫描中"空状态
    animateItems.value = false;

    try {
      const found = await ipc.checkUpdates();
      if (!alive.value) return;
      const wasCancelled = cancelRequested;
      // 取消时逐源推送过的结果可能比收尾返回值更全，合并保留已发现的项
      items.value = wasCancelled ? mergeById(items.value, found) : found;
      // 只默认勾选「未被忽略」的项
      checked.value = new Set(
        items.value
          .filter((i) => !isItemIgnored(i.id, i.latest, appSettings.value))
          .map((i) => i.id),
      );
      scanned.value = true;
      animateItems.value = true; // 新一次扫描完成 —— 播放入场动画
      if (wasCancelled) {
        lastCheckCancelled.value = visibleItems.value.length === 0;
        if (visibleItems.value.length > 0) {
          setStatusLeft('status.checkCancelledPartial', { count: visibleItems.value.length });
        } else {
          setStatusLeft('status.checkCancelled');
        }
        setStatusRight(
          ignoredCount.value > 0 ? 'status.ignoredCount' : null,
          ignoredCount.value > 0 ? { count: ignoredCount.value } : undefined,
        );
        setTaskbar(ProgressBarStatus.None);
        return;
      }
      setStatusLeft('status.checkDone', { count: items.value.length });
      setStatusRight(
        ignoredCount.value > 0 ? 'status.ignoredCount' : null,
        ignoredCount.value > 0 ? { count: ignoredCount.value } : undefined,
      );
      setTaskbar(ProgressBarStatus.None);

      // 图标走后台补全，不阻塞检查完成后的按钮解锁
      void fetchIconsFor(found);
    } catch (e) {
      if (!alive.value) return;
      // 检查失败时给明确的错误态，而不是让空列表谎报"全部最新"
      scanned.value = true;
      if (cancelRequested) {
        lastCheckError.value = null;
        lastCheckCancelled.value = true;
        setStatusLeft('status.checkCancelled');
      } else {
        items.value = [];
        checked.value = new Set();
        lastCheckError.value = errorMessage(e);
        lastCheckCancelled.value = false;
        setStatusLeft('status.checkFailed');
      }
    } finally {
      if (alive.value) {
        busy.value = false;
        activeTask.value = null;
        cancelling.value = false;
        cancelRequested = false;
        setTaskbar(ProgressBarStatus.None);
      }
    }
  }

  async function doUpdate(target: UpdateItem[]): Promise<void> {
    if (busy.value || target.length === 0) return;
    busy.value = true;
    activeTask.value = 'update';
    cancelling.value = false;
    cancelRequested = false;
    setTaskbar(ProgressBarStatus.Indeterminate);
    setStatusLeft('status.updatingCount', { count: target.length });
    setStatusRight(null);

    try {
      const results = await ipc.startUpdate(target);
      if (!alive.value) return;
      const wasCancelled = cancelRequested;
      const ok = results.filter((r) => r.ok).length;
      const bad = results.length - ok;

      // 失败项留在列表里并带上「查看日志」入口
      failedIds.value = new Set(results.filter((r) => !r.ok).map((r) => r.id));

      // 已成功的项从列表中移除，让「成功 N · 失败 M」保持可见
      if (ok > 0) {
        const doneIds = new Set(results.filter((r) => r.ok).map((r) => r.id));
        items.value = items.value.filter((i) => !doneIds.has(i.id));
        doneIds.forEach((id) => checked.value.delete(id));
      }

      if (wasCancelled) {
        setStatusLeft('status.updateCancelled');
        setStatusRight('status.updateCancelledResult', { ok });
        setTaskbar(ProgressBarStatus.None);
        return;
      }

      setStatusLeft('status.updateDone');
      setStatusRight('status.updateResult', { ok, failed: bad });
      setTaskbar(ProgressBarStatus.None);
      pulse(statusRightEl.value, 'pulse-pop'); // 结果数字弹一下

      const level = bad === 0 ? 'ok' : ok === 0 ? 'err' : 'warn';
      void ipc
        .sendNotification(t('notify.updateComplete'), t('notify.updateResult', { ok, failed: bad }), level)
        .catch(() => undefined);
    } catch (e) {
      if (!alive.value) return;
      const detail = errorMessage(e);
      setStatusLeft(cancelRequested ? 'status.updateCancelled' : 'status.updateFailed', {
        error: detail,
      });
      if (!cancelRequested) {
        void ipc
          .sendNotification(t('notify.updateFailed'), detail.slice(0, 80), 'err')
          .catch(() => undefined);
      }
    } finally {
      if (alive.value) {
        busy.value = false;
        activeTask.value = null;
        cancelling.value = false;
        cancelRequested = false;
        setTaskbar(ProgressBarStatus.None);
      }
    }
  }

  function doUpdateSelected(): void {
    void doUpdate(visibleItems.value.filter((i) => checked.value.has(i.id)));
  }

  function doUpdateAll(): void {
    void doUpdate(visibleItems.value);
  }

  function itemDelay(globalIndex: number): Record<string, string> | undefined {
    if (!animateItems.value) return undefined;
    const slot = Math.min(globalIndex, STAGGER_CAP);
    return { animationDelay: `${slot * STAGGER_STEP_MS}ms` };
  }

  /* ============ 窗口与初始化 ============ */

  function getWindow(): ReturnType<typeof getCurrentWindow> | null {
    try {
      return getCurrentWindow();
    } catch {
      return null;
    }
  }

  function listenSafe<T>(event: string, handler: (payload: T) => void): void {
    void listen<T>(event, (e) => handler(e.payload))
      .then((fn) => {
        unlisteners.push(fn);
      })
      .catch((e) => console.warn(`[main] ${event} 监听失败`, e));
  }

  /**
   * 开机自启动模式下的静默检查：
   * 有更新 → 显示主窗口并发送通知；无更新 → 保持后台静默运行
   */
  async function autostartCheck(): Promise<void> {
    try {
      const result = await ipc.checkUpdates();
      if (!alive.value) return;
      // 与手动检查保持一致：items 保留全量，过滤交给 computed，
      // 这样状态栏才能算出"已忽略 N 项"
      items.value = result || [];
      checked.value = new Set(visibleItems.value.map((i) => i.id));
      scanned.value = true;

      // 全被忽略时不该弹窗打扰 —— 必须用可见项判断
      if (visibleItems.value.length > 0) {
        const win = getWindow();
        if (win) {
          await win.show();
          await win.setFocus();
        }
        void ipc
          .sendNotification(
            t('notify.foundTitle'),
            t('notify.foundBody', { count: visibleItems.value.length }),
            'info',
          )
          .catch(() => undefined);
      } else {
        // 无更新：不再后台常驻（隐藏的 WebView2 仍占几十 MB 内存）。
        // 先发"已是最新"通知，留一点时间让 toast 播完，然后退出进程。
        void ipc.sendNotification(t('notify.noUpdateTitle'), t('notify.noUpdate'), 'ok').catch(() => undefined);
        exitTimer = window.setTimeout(() => {
          void getWindow()?.close(); // 关闭主窗口 = 退出进程（Rust 侧已绑定）
        }, 5000);
      }
    } catch (e) {
      if (!alive.value) return;
      console.warn('[autostart] 静默检查失败', e);
      // 检查失败时也显示窗口，让用户知道出了问题
      const win = getWindow();
      if (win) await win.show();
    }
  }

  let checkTimer = 0;
  let exitTimer = 0;

  /** 命令面板 / 全局快捷键通过自定义事件触发更新操作 */
  function onAppCommand(e: Event): void {
    const command = (e as CustomEvent<string>).detail;
    if (command === 'check') void doCheck();
    else if (command === 'update-selected') doUpdateSelected();
    else if (command === 'update-all') doUpdateAll();
    else if (command === 'cancel') void doCancel();
  }

  onMounted(async () => {
    window.addEventListener('qm:command', onAppCommand);
    listenSafe<Progress>('update-progress', onProgress);

    // 逐源结果：检查过程中哪个源先完成就先显示，不必等最慢的（通常是 winget）
    listenSafe<{ source: SourceKind; items: UpdateItem[] }>('check-source-result', (payload) => {
      if (!busy.value) return; // 只在"检查中"合并；收尾时 doCheck 会用完整结果再渲一次
      const incoming = payload.items;
      if (incoming.length === 0) return;

      const ids = new Set(incoming.map((i) => i.id));
      items.value = [...items.value.filter((i) => !ids.has(i.id)), ...incoming];
      for (const i of incoming) {
        if (!isItemIgnored(i.id, i.latest, appSettings.value)) checked.value.add(i.id);
      }
      scanned.value = true;
      animateItems.value = false; // 每来一个源就闪一下不好看
      setStatusLeft('status.checkPartial', { count: visibleItems.value.length });
    });

    // 启动模式检测（开机自启动 vs 正常启动）—— 必须先于自动检查逻辑
    try {
      isAutostart.value = await ipc.getStartupMode();
    } catch {
      isAutostart.value = false;
    }

    // 自动检查更新
    // - 开机自启动模式：无论 autoCheck 设置如何，都静默检查
    // - 正常启动模式：仅当用户开启 autoCheck 时自动检查
    if (isAutostart.value) {
      const delayMs = Math.max(0, appSettings.value.autostartDelay ?? 10) * 1000;
      checkTimer = window.setTimeout(() => void autostartCheck(), delayMs);
    } else if (appSettings.value.autoCheck) {
      checkTimer = window.setTimeout(() => void doCheck(), 500);
    }
  });

  onUnmounted(() => {
    alive.value = false;
    runtimeState.busy = false;
    runtimeState.activeTask = null;
    runtimeState.visibleCount = 0;
    runtimeState.selectedCount = 0;
    window.removeEventListener('qm:command', onAppCommand);
    window.clearTimeout(checkTimer);
    window.clearTimeout(exitTimer);
    setTaskbar(ProgressBarStatus.None);
    for (const fn of unlisteners) {
      fn();
    }
    unlisteners.length = 0;
  });

  return {
    items,
    checked,
    busy,
    activeTask,
    cancelling,
    scanned,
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
    ignoredCount,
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
  };
}