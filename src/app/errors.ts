/** 统一把 catch 到的未知错误转成可展示文本 */
export function errorMessage(e: unknown): string {
  if (typeof e === 'string') return e;
  if (e instanceof Error) return e.message;
  if (typeof e === 'object' && e !== null && 'message' in e) {
    const msg = (e as { message: unknown }).message;
    if (typeof msg === 'string') return msg;
  }
  try {
    const s = JSON.stringify(e);
    if (s && s !== '{}') return s;
  } catch {
    /* 循环引用等，走 String() */
  }
  return String(e);
}

/** 截断错误文本用于状态栏/提示，避免把整段堆栈塞进 UI */
export function shortError(e: unknown, max = 80): string {
  return errorMessage(e).slice(0, max);
}