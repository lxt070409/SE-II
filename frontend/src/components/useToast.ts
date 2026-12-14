import { readonly, ref } from 'vue';

export type ToastTone = 'info' | 'success' | 'warning' | 'error';

export interface ToastItem {
  id: number;
  message: string;
  tone: ToastTone;
  durationMs: number;
}

const DEFAULT_DURATION_BY_TONE: Record<ToastTone, number> = {
  success: 2600,
  info: 3000,
  warning: 4200,
  error: 5000,
};

const toasts = ref<ToastItem[]>([]);
const timers = new Map<number, ReturnType<typeof setTimeout>>();
let nextId = 1;

export function dismissToast(id: number): void {
  const timer = timers.get(id);
  if (timer) {
    clearTimeout(timer);
    timers.delete(id);
  }
  toasts.value = toasts.value.filter((item) => item.id !== id);
}

export function pushToast(
  message: string,
  tone: ToastTone = 'info',
  durationMs = DEFAULT_DURATION_BY_TONE[tone],
): number {
  const id = nextId++;
  toasts.value = [...toasts.value, { id, message, tone, durationMs }];
  if (durationMs > 0) {
    const timer = setTimeout(() => {
      dismissToast(id);
    }, durationMs);
    timers.set(id, timer);
  }
  return id;
}

export function useToast() {
  return {
    items: readonly(toasts),
    push: pushToast,
    dismiss: dismissToast,
    success: (message: string, durationMs?: number) => pushToast(message, 'success', durationMs),
    info: (message: string, durationMs?: number) => pushToast(message, 'info', durationMs),
    warning: (message: string, durationMs?: number) => pushToast(message, 'warning', durationMs),
    error: (message: string, durationMs?: number) => pushToast(message, 'error', durationMs),
  };
}
