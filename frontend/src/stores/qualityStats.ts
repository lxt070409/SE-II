import { computed, ref, watch } from 'vue';
import { defineStore } from 'pinia';
import { loadSession } from '@/auth/session';
import { getQualityStats, type QualityDimension } from '@/api/admin';
import { normalizeQualityStats, type NormalizedQualityStats } from '@/utils/qualityRules';
import { ApiError } from '@/api/http';
import { useAuthStore } from '@/stores/auth';
import {
  formatQualityApiError,
  isQualityEndpointUnavailable,
  isStatItemComparable,
  validateQualityStatsFilter,
} from '@/utils/qualityRules';

function resolveSessionScopeKey(authStore: ReturnType<typeof useAuthStore>): string {
  const s = authStore.session ?? loadSession();
  if (!s) return 'anonymous';
  return `${s.user.userId}:${s.activeRole}:${s.token}`;
}

export const useQualityStatsStore = defineStore('qualityStats', () => {
  const authStore = useAuthStore();

  const dimension = ref<QualityDimension>('TASK');
  const taskIdInput = ref('');
  const from = ref('');
  const to = ref('');

  const stats = ref<NormalizedQualityStats | null>(null);
  const loading = ref(false);
  const hasLoaded = ref(false);
  const lastError = ref('');
  const lastErrorCode = ref<number | null>(null);
  const serviceUnavailableNotice = ref('');

  /** 单调递增请求序号：切筛选、校验失败、退出或换角色时均递增，彻底丢弃旧响应。 */
  let requestSeq = 0;
  let boundSessionScope = resolveSessionScopeKey(authStore);

  const items = computed(() => stats.value?.items ?? []);
  const comparableCount = computed(() => items.value.filter(isStatItemComparable).length);
  const uncomparableCount = computed(() => items.value.length - comparableCount.value);
  const insufficientCount = computed(() => uncomparableCount.value);

  function resetState(explicitScope?: string): void {
    requestSeq += 1;
    boundSessionScope = explicitScope ?? resolveSessionScopeKey(authStore);
    dimension.value = 'TASK';
    taskIdInput.value = '';
    from.value = '';
    to.value = '';
    stats.value = null;
    loading.value = false;
    hasLoaded.value = false;
    lastError.value = '';
    lastErrorCode.value = null;
    serviceUnavailableNotice.value = '';
  }

  /** 检测退出登录、切换账号或切换角色：一旦会话身份变化立即失效在途请求并清空全部筛选与数据。 */
  function syncSessionScope(): boolean {
    const currentScope = resolveSessionScopeKey(authStore);
    if (currentScope !== boundSessionScope) {
      resetState(currentScope);
      return true;
    }
    return false;
  }

  // 同步监听登录/退出/切角色，同标签页换号或切角色当场清空前账号数据，不留微任务空窗
  watch(
    () =>
      authStore.session
        ? `${authStore.session.user.userId}:${authStore.session.activeRole}:${authStore.session.token}`
        : 'anonymous',
    (nextScope) => {
      if (nextScope !== boundSessionScope) {
        resetState(nextScope);
      }
    },
    { flush: 'sync' },
  );

  async function fetchStats(): Promise<boolean> {
    syncSessionScope();
    const capturedScope = boundSessionScope;
    const token = ++requestSeq;

    lastError.value = '';
    lastErrorCode.value = null;
    serviceUnavailableNotice.value = '';

    const validated = validateQualityStatsFilter({
      taskIdInput: taskIdInput.value,
      from: from.value,
      to: to.value,
      dimension: dimension.value,
    });
    if (validated.error || !validated.query) {
      // 参数校验失败时已递增 requestSeq（隔离在途旧响应），且严禁沿用旧表或旧错误提示
      stats.value = null;
      hasLoaded.value = false;
      loading.value = false;
      lastErrorCode.value = validated.error?.code ?? 9002;
      lastError.value = validated.error?.message ?? '查询参数校验未通过';
      return false;
    }

    loading.value = true;

    try {
      const data = await getQualityStats(validated.query);
      if (token !== requestSeq || resolveSessionScopeKey(authStore) !== capturedScope) {
        return false;
      }
      stats.value = normalizeQualityStats(data, validated.query.dimension ?? 'TASK');
      hasLoaded.value = true;
      return true;
    } catch (error: unknown) {
      if (token !== requestSeq || resolveSessionScopeKey(authStore) !== capturedScope) {
        return false;
      }
      stats.value = null;
      hasLoaded.value = true;
      if (error instanceof ApiError) {
        lastErrorCode.value = error.code;
        if (isQualityEndpointUnavailable(error)) {
          serviceUnavailableNotice.value =
            '当前服务端尚未开放标注质量统计功能，请待统计服务上线后重试。';
          lastError.value = serviceUnavailableNotice.value;
          return false;
        }
      } else {
        lastErrorCode.value = null;
      }
      lastError.value = formatQualityApiError(error, '查询标注质量统计失败');
      return false;
    } finally {
      if (token === requestSeq && resolveSessionScopeKey(authStore) === capturedScope) {
        loading.value = false;
      }
    }
  }

  async function setDimension(next: QualityDimension): Promise<boolean> {
    syncSessionScope();
    dimension.value = next;
    return fetchStats();
  }

  async function resetFilters(): Promise<boolean> {
    syncSessionScope();
    dimension.value = 'TASK';
    taskIdInput.value = '';
    from.value = '';
    to.value = '';
    return fetchStats();
  }

  return {
    dimension,
    taskIdInput,
    from,
    to,
    stats,
    items,
    comparableCount,
    uncomparableCount,
    insufficientCount,
    loading,
    hasLoaded,
    lastError,
    lastErrorCode,
    serviceUnavailableNotice,
    syncSessionScope,
    fetchStats,
    setDimension,
    resetFilters,
    resetState,
  };
});
