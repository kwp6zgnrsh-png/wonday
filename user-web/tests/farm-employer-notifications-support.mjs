// 고용주 지원 알림 단위 테스트 공용 픽스처(검증자 작성, 2026-12-04). *.test.mjs가 아니므로 단독 실행되지 않는다. 모든 값은 가상이다.
import { json } from "./farm-login-support.mjs";
export const ME = "/api/farm/auth/me", CSRF_URL = "/api/farm/auth/csrf", BASE = "/api/farm/me/notifications";
export const LIST = (status = "ALL", limit = 20, cursor = null) => BASE + "?" + new URLSearchParams({ status, limit: String(limit), ...(cursor ? { cursor } : {}) });
export const SUMMARY = BASE + "/summary", READ = id => BASE + "/" + id + "/read";
export const AT = "2026-12-04T01:02:03.123456Z", READ_AT = "2026-12-04T02:00:00Z", FIRST_READ_AT = "2026-12-03T09:00:00Z";
export const T = 20000, AUTH = 15000;
export const note = (id, o = {}) => ({ notificationId: id, kind: "APPLICATION_RECEIVED", applicationId: 9000 + id, jobPostingId: 1, workScheduleId: 11, title: "[가상] 사과 수확", workerName: "가상 지원자", workDate: "2026-12-20", occurredAt: AT, readAt: null, ...o });
export const page = (items, next = null) => ({ items, nextCursor: next, hasMore: next !== null });
export const readOk = (id, readAt = READ_AT) => ({ notificationId: id, readAt });
export const ok = v => json(200, v);
export const puts = fx => fx.calls.filter(c => c.method === "PUT");
export const lists = fx => fx.calls.filter(c => c.method === "GET" && c.url.startsWith(BASE + "?"));
export const summaries = fx => fx.calls.filter(c => c.url === SUMMARY);
export const flow = fx => fx.calls.map(c => c.url === ME ? "me" : c.url === CSRF_URL ? "csrf" : c.method + " " + c.url.slice(BASE.length));
// 공개하면 안 되는 값(가상): 응답에 섞여 와도 화면에 새로 노출하면 안 된다.
export const SECRET = { phone: "010-0000-1234", resumeSummary: "가상 이력서 요약 비공개", reasonDetail: "가상 사유 세부 비공개" };
