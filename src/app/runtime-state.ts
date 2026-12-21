/**
 * 跨视图共享的轻量运行态与命令分发。
 *
 * 命令面板 / 全局快捷键与 KeepAlive 中的主视图之间通过自定义事件通信，
 * 这里只保留命令面板禁用状态所需的少量只读状态。
 */
import { reactive } from 'vue';

export type ActiveTask = 'check' | 'update' | null;

export interface RuntimeState {
  busy: boolean;
  activeTask: ActiveTask;
  visibleCount: number;
  selectedCount: number;
}

export const runtimeState = reactive<RuntimeState>({
  busy: false,
  activeTask: null,
  visibleCount: 0,
  selectedCount: 0,
});

/** 向主视图发送操作命令（检查更新 / 更新选中 / 全部更新 / 取消 / 聚焦搜索 / 查看日志） */
export function dispatchCommand(command: string): void {
  window.dispatchEvent(new CustomEvent<string>('qm:command', { detail: command }));
}