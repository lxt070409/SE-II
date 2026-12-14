import { computed, ref } from 'vue';
import { defineStore } from 'pinia';
import { clearSession, loadSession, saveSession, type Role, type Session } from '@/auth/session';
import { login as loginApi, toSession } from '@/api/auth';

export const useAuthStore = defineStore('auth', () => {
  const session = ref<Session | null>(loadSession());
  const isAuthenticated = computed(() => session.value !== null);
  const user = computed(() => session.value?.user ?? null);
  const roles = computed<Role[]>(() => session.value?.user.roles ?? []);
  const activeRole = computed<Role | null>(() => session.value?.activeRole ?? null);

  async function login(loginName: string, password: string, roleCode?: Role): Promise<void> {
    const result = await loginApi({ loginName, password, roleCode });
    const next = toSession(result);
    session.value = next;
    saveSession(next);
  }

  function chooseRole(role: Role): void {
    if (!session.value?.user.roles.includes(role)) {
      return;
    }
    session.value = { ...session.value, activeRole: role };
    saveSession(session.value);
  }

  function logout(): void {
    session.value = null;
    clearSession();
  }

  return {
    session,
    isAuthenticated,
    user,
    roles,
    activeRole,
    login,
    chooseRole,
    logout,
  };
});
