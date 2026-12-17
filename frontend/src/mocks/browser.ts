import { setupWorker } from 'msw/browser';
import { handlers } from './handlers';
import { registerMockWorkerReadyBarrier } from './annotationMockBridge';
import { createMockWorkerRecoveryController } from './mockWorkerRecovery';

export const worker = setupWorker(...handlers);

type StartOptions = NonNullable<Parameters<typeof worker.start>[0]>;

const recoveryController = createMockWorkerRecoveryController<StartOptions>({
  start: async (options) => {
    const registration = await worker.start(options);
    if (typeof navigator !== 'undefined' && 'serviceWorker' in navigator && !registration) {
      throw new Error('MSW ServiceWorker 未完成激活注册');
    }
    return registration;
  },
  stop: () => worker.stop(),
  scheduleTimer: (fn, delayMs) => {
    if (typeof window !== 'undefined') {
      window.setTimeout(fn, delayMs);
    } else {
      globalThis.setTimeout(fn, delayMs);
    }
  },
});

let recoveryListenerBound = false;

export function recoverMockWorker(): Promise<void> {
  return recoveryController.recover();
}

export async function startMockWorker(options: StartOptions = {}): Promise<void> {
  // 先注册屏障，确保即便首次或后续重启异常也不会让 DEV+MSW 请求穿透到真实代理
  registerMockWorkerReadyBarrier(() => recoveryController.ensureReady());
  await recoveryController.start(options);

  if (!recoveryListenerBound && typeof window !== 'undefined') {
    recoveryListenerBound = true;
    window.addEventListener('beforeunload', () => {
      recoveryController.handleBeforeUnload();
    });
  }
}
