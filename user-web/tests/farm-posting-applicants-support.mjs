// 공고별 지원자별 보기 공용 픽스처(검증자 작성, 2026-12-04). 모든 값은 가상이다.
export const ME = "/api/farm/auth/me";
export const URL_ = ({ status = "ALL", limit = 20, cursor = null, posting = 1 } = {}) => { const q = new URLSearchParams({ status, limit: String(limit) }); if (cursor) q.set("cursor", cursor); return `/api/farm/job-postings/${posting}/applicant-groups?${q}`; };
export const date = (n, extra = {}) => ({ applicationId: 100 + n, workScheduleId: 11, workDate: "2026-12-20", applicationRound: 1, status: "PENDING", workStatus: "PENDING", notSelectedReasonCode: null, ...extra });
export const withdrawn = (n, extra = {}) => date(n, { status: "NOT_SELECTED", workStatus: "WITHDRAWN", notSelectedReasonCode: "WORKER_WITHDRAWN", ...extra });
export const person = (n, dates = [date(n)], extra = {}) => ({ workerId: 500 + n, name: "가상 지원자 " + n, maskedPhone: "010-****-" + String(5670 + n).padStart(4, "0"), phoneState: "AVAILABLE", dates, ...extra });
export const gpage = (items, extra = {}) => ({ jobPostingId: 1, items, nextCursor: null, hasMore: false, ...extra });
export const groupCalls = fx => fx.calls.filter(c => c.url.includes("/applicant-groups"));
