import type { FarmRole } from '../api/farmAuthApi';
export type OneWonRecovery = { requestRef: string; confirmationRef: string | null; expiresAt?: string | null };
const key = (id: number, role: FarmRole) => `wonday.farm.one-won.${id}.${role}`;
const uuid = (v: unknown): v is string => typeof v === 'string' && /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(v);
export function readOneWonRecovery(id: number, role: FarmRole): OneWonRecovery | null {
  try {
    const v = JSON.parse(sessionStorage.getItem(key(id, role)) ?? 'null');
    return v && uuid(v.requestRef) && (v.confirmationRef === null || uuid(v.confirmationRef)) &&
      (v.expiresAt == null || typeof v.expiresAt === 'string' && Number.isFinite(Date.parse(v.expiresAt))) ?
      { requestRef: v.requestRef, confirmationRef: v.confirmationRef, expiresAt: v.expiresAt ?? null } : null;
  } catch { return null; }
}
export function saveOneWonRecovery(id: number, role: FarmRole, value: OneWonRecovery) {
  // 요청 식별자·만료 시각만 보존한다. 계좌번호·인증번호·서비스 토큰은 저장하지 않는다.
  sessionStorage.setItem(key(id, role), JSON.stringify({ requestRef: value.requestRef, confirmationRef: value.confirmationRef, expiresAt: value.expiresAt ?? null }));
}
export function clearOneWonRecovery(id: number, role: FarmRole) { try { sessionStorage.removeItem(key(id, role)); } catch { /* 종료된 요청은 서버 상태로도 확인한다. */ } }
