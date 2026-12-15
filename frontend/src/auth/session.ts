export type Role = 'ADMIN' | 'ANNOTATOR' | 'ADJUDICATOR' | 'TEACHER' | 'STUDENT';
export type UserType = 'A' | 'N' | 'J' | 'T' | 'S';

export interface SessionUser {
  userId: number;
  loginName: string;
  displayName: string;
  userType: UserType;
  roles: Role[];
}

export interface Session {
  token: string;
  expiresAt: string;
  activeRole: Role;
  user: SessionUser;
}

const STORAGE_KEY = 'xilitai.session';

export function loadSession(): Session | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) {
      return null;
    }
    const parsed = JSON.parse(raw) as Partial<Session>;
    const user = parsed.user;
    if (
      !parsed.token ||
      typeof parsed.expiresAt !== 'string' ||
      !parsed.activeRole ||
      !user ||
      typeof user.userId !== 'number' ||
      !user.loginName ||
      !user.displayName ||
      !user.userType ||
      !Array.isArray(user.roles) ||
      !user.roles.includes(parsed.activeRole)
    ) {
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
