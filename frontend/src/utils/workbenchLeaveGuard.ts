/**
 * 标注工作台未保存离开保护控制器（支持路由离开、同组件切换文书、关闭标签页 beforeunload）。
 * 独立于 Vue Router 实现，确保工作台组件与自动化回归测试共用同一套状态机。
 */

import { ref, type Ref } from 'vue';

export interface LeaveGuardDeps {
  isReady: () => boolean;
  hasUnsavedChanges: () => boolean;
  isSaving: () => boolean;
  hasConflict: () => boolean;
  saveAllDirty: () => Promise<boolean>;
}

export interface WorkbenchLeaveGuard {
  modalOpen: Ref<boolean>;
  savingBeforeLeave: Ref<boolean>;
  needsProtection: () => boolean;
  requestNavigation: () => Promise<boolean>;
  confirmSaveAndLeave: () => Promise<boolean>;
  confirmDiscardAndLeave: () => void;
  cancelLeave: () => void;
  handleBeforeUnload: (event: Pick<BeforeUnloadEvent, 'preventDefault' | 'returnValue'>) => boolean;
}

export function createWorkbenchLeaveGuard(deps: LeaveGuardDeps): WorkbenchLeaveGuard {
  const modalOpen = ref(false);
  const savingBeforeLeave = ref(false);
  let pendingResolve: ((allow: boolean) => void) | null = null;

  function settle(allow: boolean): void {
    modalOpen.value = false;
    savingBeforeLeave.value = false;
    const resolver = pendingResolve;
    pendingResolve = null;
    resolver?.(allow);
  }

  function needsProtection(): boolean {
    if (!deps.isReady()) return false;
    return deps.hasUnsavedChanges() || deps.isSaving() || deps.hasConflict();
  }

  function requestNavigation(): Promise<boolean> {
    if (!needsProtection()) {
      return Promise.resolve(true);
    }
    if (pendingResolve !== null) {
      return Promise.resolve(false);
    }
    modalOpen.value = true;
    return new Promise<boolean>((resolve) => {
      pendingResolve = resolve;
    });
  }

  async function confirmSaveAndLeave(): Promise<boolean> {
    if (savingBeforeLeave.value) return false;
    // 存在未解决版本冲突（3001）时禁止盲目保存，必须先留在当前页处理冲突或显式放弃
    if (deps.hasConflict()) {
      settle(false);
      return false;
    }
    savingBeforeLeave.value = true;
    try {
      const ok = await deps.saveAllDirty();
      const cleanAfterSave = ok && !deps.hasUnsavedChanges() && !deps.hasConflict();
      settle(cleanAfterSave);
      return cleanAfterSave;
    } catch {
      settle(false);
      return false;
    }
  }

  function confirmDiscardAndLeave(): void {
    if (savingBeforeLeave.value) return;
    settle(true);
  }

  function cancelLeave(): void {
    if (savingBeforeLeave.value) return;
    settle(false);
  }

  function handleBeforeUnload(
    event: Pick<BeforeUnloadEvent, 'preventDefault' | 'returnValue'>,
  ): boolean {
    if (!needsProtection()) return false;
    event.preventDefault();
    event.returnValue = '';
    return true;
  }

  return {
    modalOpen,
    savingBeforeLeave,
    needsProtection,
    requestNavigation,
    confirmSaveAndLeave,
    confirmDiscardAndLeave,
    cancelLeave,
    handleBeforeUnload,
  };
}
