import { ApiError } from '@/api/http';

export type MockWorkerRecoveryState = 'idle' | 'ready' | 'needs_recovery' | 'recovering' | 'failed';

export const MOCK_WORKER_RECOVERY_FAILED_MESSAGE =
  'MSW 模拟服务恢复失败，已阻止请求透传至后端代理；请重试操作或刷新页面';

export interface MockWorkerRecoveryDeps<TOptions extends object> {
  start: (options: TOptions) => Promise<unknown>;
  stop: () => void;
  scheduleTimer?: (fn: () => void, delayMs: number) => void;
}

export interface MockWorkerRecoveryController<TOptions extends object> {
  start: (options: TOptions) => Promise<void>;
  handleBeforeUnload: () => void;
  recover: () => Promise<void>;
  ensureReady: () => Promise<void>;
  getState: () => MockWorkerRecoveryState;
  getLastError: () => unknown;
}

/**
 * 仅供 DEV+MSW 使用的 Service Worker 生命周期恢复状态机（零 msw 运行时依赖，便于单测）。
 * - 浏览器触发 beforeunload 后标记 needs_recovery，取消卸载时自动经 stop + start(quiet) 重建拦截；
 * - 若启动/重启抛错，保留 failed 状态，拒绝后续业务请求（抛出 ApiError 503）阻止绕过 MSW 进入 Vite 代理；
 * - 定时器的自动恢复单独吸收异常不触发未捕获拒绝；后续业务请求再次进入 ensureReady 时会自动重试恢复。
 */
export function createMockWorkerRecoveryController<TOptions extends object>(
  deps: MockWorkerRecoveryDeps<TOptions>,
): MockWorkerRecoveryController<TOptions> {
  const scheduleTimer =
    deps.scheduleTimer ??
    ((fn: () => void, delayMs: number) => {
      globalThis.setTimeout(fn, delayMs);
    });

  let state: MockWorkerRecoveryState = 'idle';
  let savedOptions: TOptions | null = null;
  let recoveryPromise: Promise<void> | null = null;
  let lastError: unknown = null;
  const getState = (): MockWorkerRecoveryState => state;

  async function start(options: TOptions): Promise<void> {
    savedOptions = options;
    lastError = null;
    try {
      await deps.start(options);
      state = 'ready';
    } catch (error: unknown) {
      state = 'failed';
      lastError = error;
      throw error;
    }
  }

  function recover(): Promise<void> {
    if (!savedOptions) {
      state = 'idle';
      return Promise.resolve();
    }
    if (recoveryPromise) return recoveryPromise;

    const opts = savedOptions;
    state = 'recovering';
    lastError = null;

    recoveryPromise = (async () => {
      try {
        // MSW 2.x 的 network.enable() 在 source.enable() 异步抛错前就已将 readyState 置为 ENABLED；
        // 每次恢复前必须先 stop() 重置状态，否则下次重试 start() 会被误判为冗余调用并静默 resolve。
        deps.stop();
        await deps.start({ ...opts, quiet: true } as TOptions);
        // 若恢复期间再次触发 beforeunload，保持 needs_recovery 供外层继续重连
        if (getState() === 'recovering') {
          state = 'ready';
          lastError = null;
        }
      } catch (error: unknown) {
        state = 'failed';
        lastError = error;
        throw new ApiError(503, MOCK_WORKER_RECOVERY_FAILED_MESSAGE, 503, {
          cause: error instanceof Error ? error.message : String(error),
        });
      } finally {
        recoveryPromise = null;
      }
    })();

    return recoveryPromise;
  }

  function handleBeforeUnload(): void {
    if (!savedOptions) return;
    state = 'needs_recovery';
    lastError = null;
    // 若页面真正卸载，定时器不会运行；若用户取消刷新留在当前页，立即尝试恢复，并独立吸收拒绝防 unhandledRejection。
    scheduleTimer(() => {
      if (state === 'needs_recovery') {
        void recover().catch(() => undefined);
      }
    }, 0);
  }

  function ensureReady(): Promise<void> {
    if (getState() === 'idle' || getState() === 'ready') {
      return Promise.resolve();
    }
    return (async () => {
      while (getState() !== 'ready' && getState() !== 'idle') {
        if (recoveryPromise) {
          await recoveryPromise;
          continue;
        }
        // needs_recovery 与 failed 均在此执行（或重试）恢复；失败时向上抛 ApiError(503) 阻断 fetch
        await recover();
      }
    })();
  }

  return {
    start,
    handleBeforeUnload,
    recover,
    ensureReady,
    getState,
    getLastError: () => lastError,
  };
}
