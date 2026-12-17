/**
 * 类型化的 Tauri IPC 封装层。
 *
 * 所有 `invoke('cmd_name', args)` 集中在这里，命令名与参数形状只写一次；
 * 视图与 composables 只依赖本模块，便于测试替换与后续重构。
 */
import { invoke } from '@tauri-apps/api/core';
import type {
  EnvStatus,
  IconEntry,
  ItemResult,
  NotifyPrefs,
  SystemInfo,
  UpdateItem,
} from './types';

export type NotifyLevel = 'info' | 'ok' | 'warn' | 'err';

export const ipc = {
  /* ---- 应用 / 环境 ---- */
  getStartupMode: () => invoke<boolean>('get_startup_mode'),
  getSystemInfo: () => invoke<SystemInfo>('get_system_info'),
  detectEnv: () => invoke<EnvStatus>('detect_env'),

  /* ---- 语言 ---- */
  setLanguage: (lang: string) => invoke<void>('set_language', { lang }),

  /* ---- 更新检查 / 执行 ---- */
  checkUpdates: () => invoke<UpdateItem[]>('check_updates'),
  startUpdate: (items: UpdateItem[]) => invoke<ItemResult[]>('start_update', { items }),
  /** 取消进行中的检查 / 更新任务：后端触发令牌并终止子进程 */
  cancelPendingTasks: () => invoke<void>('cancel_pending_tasks'),
  fetchIcons: (items: UpdateItem[]) => invoke<Record<string, string>>('fetch_icons', { items }),

  /* ---- 图标缓存 ---- */
  rebuildIconCache: () => invoke<IconEntry[]>('rebuild_icon_cache'),

  /* ---- 通知 ---- */
  sendNotification: (title: string, body: string, level: NotifyLevel = 'info') =>
    invoke<void>('send_notification', { title, body, level }),
  loadNotifyPrefs: () => invoke<NotifyPrefs>('load_notify_prefs'),
  saveNotifyPrefs: (prefs: NotifyPrefs) => invoke<void>('save_notify_prefs', { prefs }),
  layoutNotify: (height: number) => invoke<void>('layout_notify', { height }),

  /* ---- 开机自启动 ---- */
  getAutostart: () => invoke<boolean>('get_autostart'),
  setAutostart: (enable: boolean) => invoke<void>('set_autostart', { enable }),

  /* ---- 字体 ---- */
  listSystemFonts: () => invoke<string[]>('list_system_fonts'),
  listFontFiles: (dir: string) => invoke<string[]>('list_font_files', { dir }),
  pickFontDir: () => invoke<string | null>('pick_font_dir'),
  pickFontFile: () => invoke<string | null>('pick_font_file'),
  setUiFontFile: (path: string | null) => invoke<void>('set_ui_font_file', { path }),

  /* ---- 日志 ---- */
  getLogDir: () => invoke<string>('get_log_dir'),
  openLogDir: () => invoke<void>('open_log_dir'),
} as const;