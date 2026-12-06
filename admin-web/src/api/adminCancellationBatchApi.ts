import { AdminApiError, adminRequest } from "./adminApi";
import { getAdminIdentity } from "./adminClaimApi";
import { validBatchDate } from "./adminWeatherBatchApi";

export type CancellationBatch = {
  date: string; asOf: string; state: "COMPLETED" | "PARTIAL";
  collection: { totalLinks: number; completedLinks: number; pages: number; savedEvents: number; remainingLinkIds: number[]; failures: { linkId: number; code: string }[] };
  processedEvents: number; outcomes: Record<string, number>; failedEventIds: number[]; hasMoreEvents: boolean;
  remainingEvents: number; retryWaitingEvents: number; nextRetryAt: string | null; newClaimIds: number[];
};
const object = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === "object" && !Array.isArray(v);
const count = (v: unknown): v is number => Number.isSafeInteger(v) && (v as number) >= 0;
const ids = (v: unknown): v is number[] => Array.isArray(v) && v.every(n => count(n) && n > 0) && new Set(v).size === v.length;
const code = (v: unknown) => typeof v === "string" && /^[A-Z][A-Z0-9_]{0,63}$/.test(v);
const time = (v: unknown): v is string => typeof v === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v));
const invalid = () => new AdminApiError("취소 수집·접수 응답을 확인하지 못했어요.");
export const canRunCancellationBatch = (date: string, now = Date.now()) => validBatchDate(date) && Date.parse(date + "T18:00:00+09:00") <= now;
export function parseCancellationBatch(value: unknown, date: string): CancellationBatch {
  if (!object(value) || value.date !== date || value.asOf !== date + "T18:00:00+09:00" || !object(value.collection) || !object(value.outcomes)) throw invalid();
  for (const key of ["processedEvents", "remainingEvents", "retryWaitingEvents"]) if (!count(value[key])) throw invalid();
  if (!ids(value.newClaimIds)) throw invalid();
  const c = value.collection;
  for (const key of ["totalLinks", "completedLinks", "pages", "savedEvents"]) if (!count(c[key])) throw invalid();
  if (!ids(c.remainingLinkIds) || !Array.isArray(c.failures) || !c.failures.every(v => object(v) && count(v.linkId) && v.linkId > 0 && code(v.code))) throw invalid();
  const failures = c.failures as { linkId: number; code: string }[];
  const remainingLinks = c.remainingLinkIds;
  if (new Set(failures.map(v => v.linkId)).size !== failures.length || failures.some(v => remainingLinks.includes(v.linkId))) throw invalid();
  if ((c.completedLinks as number) + c.remainingLinkIds.length + failures.length !== c.totalLinks) throw invalid();
  if (!Object.entries(value.outcomes).every(([key, v]) => code(key) && count(v)) || Object.values(value.outcomes).reduce<number>((sum, v) => sum + (v as number), 0) !== value.processedEvents) throw invalid();
  if (!ids(value.failedEventIds) || typeof value.hasMoreEvents !== "boolean" || value.hasMoreEvents !== ((value.remainingEvents as number) > 0) || (value.retryWaitingEvents as number) > (value.remainingEvents as number)) throw invalid();
  if (value.nextRetryAt !== null && !time(value.nextRetryAt) || ((value.retryWaitingEvents as number) > 0) !== (value.nextRetryAt !== null)) throw invalid();
  const partial = failures.length > 0 || c.remainingLinkIds.length > 0 || value.failedEventIds.length > 0 || value.hasMoreEvents;
  if (value.state !== (partial ? "PARTIAL" : "COMPLETED")) throw invalid();
  return { date, asOf: value.asOf as string, state: partial ? "PARTIAL" : "COMPLETED", collection: {
    totalLinks: c.totalLinks as number, completedLinks: c.completedLinks as number, pages: c.pages as number, savedEvents: c.savedEvents as number,
    remainingLinkIds: c.remainingLinkIds, failures: failures.map(v => ({ linkId: v.linkId, code: v.code })),
  }, processedEvents: value.processedEvents as number, outcomes: Object.fromEntries(Object.entries(value.outcomes)) as Record<string, number>,
    failedEventIds: value.failedEventIds, hasMoreEvents: value.hasMoreEvents, remainingEvents: value.remainingEvents as number,
    retryWaitingEvents: value.retryWaitingEvents as number, nextRetryAt: value.nextRetryAt as string | null, newClaimIds: value.newClaimIds as number[] };
}
const messages = { INVALID_BATCH_DATE: "처리할 근무일을 다시 선택해 주세요.", BATCH_CUTOFF_NOT_REACHED: "선택한 근무일의 한국시간 18시 이후에 실행할 수 있어요." };
export async function runCancellationBatch(date: string, adminId: number, signal?: AbortSignal, onPostStart?: () => void) {
  if (!validBatchDate(date)) throw new AdminApiError(messages.INVALID_BATCH_DATE, 400);
  if (!canRunCancellationBatch(date)) throw new AdminApiError(messages.BATCH_CUTOFF_NOT_REACHED, 400);
  const checkIdentity = async () => { if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요. 접근 상태를 다시 확인해 주세요.", 403); };
  await checkIdentity();
  const token = await adminRequest("auth/csrf", v => {
    if (!object(v) || v.headerName !== "X-CSRF-TOKEN" || typeof v.token !== "string" || !v.token || v.token.length > 2048 || /[\r\n]/.test(v.token)) throw invalid();
    return v.token;
  }, signal);
  await checkIdentity();
  if (signal?.aborted) throw new DOMException("Aborted", "AbortError");
  onPostStart?.();
  return adminRequest("admin/claims/intake-batches", v => parseCancellationBatch(v, date), signal, messages, {
    method: "POST", timeoutMs: 120_000, headers: { "X-CSRF-TOKEN": token, "Content-Type": "application/json" }, body: JSON.stringify({ date }),
  });
}
