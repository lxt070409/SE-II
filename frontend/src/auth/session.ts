export type Role = 'ADMIN' | 'ANNOTATOR' | 'ADJUDICATOR' | 'TEACHER' | 'STUDENT';

export interface SessionUser {
  id: number;
  loginName: string;
  displayName: string;
}

export interface Session {
  token: string;
  expiresAt: string;
  user: SessionUser;
  roles: Role[];
  activeRole: Role;
}

const STORAGE_KEY = 'xilitai.session';

export function loadSession(): Session | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) {
      return null;
    }
    const parsed = JSON.parse(raw) as Partial<Session>;
    if (!parsed.token || !parsed.user || !parsed.activeRole || !Array.isArray(parsed.roles)) {
      return null;
    }
    return parsed as Session;
  } catch {
    return null;
  }
}

export function saveSession(session: Session): void {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(session));
}

export function clearSession(): void {
  localStorage.removeItem(STORAGE_KEY);
}

export const ROLE_LABELS: Record<Role, string> = {
  ADMIN: '管理员',
  ANNOTATOR: '标注员',
  ADJUDICATOR: '裁定者',
  TEACHER: '教师',
  STUDENT: '学生',
};
