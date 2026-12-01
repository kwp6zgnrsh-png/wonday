import type { AdminIdentity } from "./adminClaimApi";

// 인증 정보는 메모리에서만 알린다. 이 알림 자체는 서버 권한을 부여하지 않는다.
export function announceAdminIdentity(member: AdminIdentity) {
  if (typeof window !== "undefined") window.dispatchEvent(new window.CustomEvent("wonday-admin-identity", { detail: member }));
}
export function announceAdminDenied() {
  if (typeof window !== "undefined") window.dispatchEvent(new window.Event("wonday-admin-denied"));
}
