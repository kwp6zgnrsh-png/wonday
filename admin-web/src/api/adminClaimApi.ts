export type AdminIdentity = { id: number; name: string; role: "ADMIN" };
export type ClaimSummary = { id: number; memberId: number; memberName: string; contractId: number; productName: string;
  productVersionNo: number; assignmentId: number; status: string; openedVia: string; openedAt: string; updatedAt: string };
export type ClaimContract = { id: number; productVersionId: number; productCode: string; productName: string; productVersionNo: number;
  status: string; acceptedAt: string; coverageFrom: string; coverageTo: string; termsText: string };
export type ClaimSource = { eventId: number; changeId: number; sourceVersion: string; changeType: string; reasonCode: string;
  weatherReasonCode: string | null; reasonDetail: string | null; occurredAt: string; sourceUpdatedAt: string; receivedAt: string };
export type ClaimWork = { assignmentId: number; workerId: number; confirmedAt: string; agreedWorkDate: string; agreedTimeZone: string;
  agreedWorkLocation: string; agreedCropCode: string; agreedWorkTypeCode: string; agreedWorkGroupId: string | null;
  agreedStartAt: string; agreedEndAt: string; agreedBreakStartAt: string | null; agreedBreakEndAt: string | null;
  agreedDailyWage: number; agreedLatitude: number | null; agreedLongitude: number | null };
export type ClaimStation = { claimCaseId: number; stationId: number; provider: string; stationCode: string; name: string;
  address: string | null; latitude: number; longitude: number; distanceMeters: number; selectionRule: string; selectedAt: string };
export type ClaimDetail = { claim: ClaimSummary; contract: ClaimContract; intakeSource: ClaimSource; work: ClaimWork; weatherStation: ClaimStation | null };
export type ClaimHistory = { id: number; action: string; fromStatus: string | null; toStatus: string; reason: string | null;
  actorId: number | null; assessmentId: number | null; createdAt: string };
export type CursorPage<T> = { items: T[]; hasMore: boolean; nextBeforeId: number | null };
export type ClaimFilters = { status: string; memberId: string; limit: number };
export class AdminClaimError extends Error {
  readonly status: number | null; readonly code: string | null;
  constructor(message: string, status: number | null = null, code: string | null = null) {
    super(message); this.name = "AdminClaimError"; this.status = status; this.code = code;
  }
}
type Validator = (value: unknown) => boolean;
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const text = (value: unknown) => typeof value === "string" && !!value.trim();
const string = (value: unknown) => typeof value === "string";
const time = (value: unknown) => typeof value === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const date = (value: unknown) => typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value) && Number.isFinite(Date.parse(value)) && new Date(value).toISOString().slice(0, 10) === value;
const number = (value: unknown): value is number => typeof value === "number" && Number.isFinite(value);
const latitude = (value: unknown) => number(value) && value >= -90 && value <= 90;
const longitude = (value: unknown) => number(value) && value >= -180 && value <= 180;
const nullable = (check: Validator): Validator => value => value === null || check(value);
const invalid = () => new AdminClaimError("응답 내용을 확인하지 못했어요. 다시 조회해 주세요.");
function pick<T>(value: unknown, fields: { [K in keyof T]: Validator }): T {
  if (!object(value)) throw invalid();
  const result: Record<string, unknown> = {};
  for (const [key, check] of Object.entries(fields) as [string, Validator][]) {
    if (!check(value[key])) throw invalid();
    result[key] = value[key];
  }
  return result as T;
}
function summary(value: unknown): ClaimSummary {
  return pick<ClaimSummary>(value, { id, memberId: id, memberName: text, contractId: id, productName: text,
    productVersionNo: id, assignmentId: id, status: text, openedVia: text, openedAt: time, updatedAt: time });
}
function detail(value: unknown, claimId: number): ClaimDetail {
  if (!object(value)) throw invalid();
  const claim = summary(value.claim);
  const contract = pick<ClaimContract>(value.contract, { id, productVersionId: id, productCode: text, productName: text, productVersionNo: id,
    status: text, acceptedAt: time, coverageFrom: time, coverageTo: time, termsText: string });
  const intakeSource = pick<ClaimSource>(value.intakeSource, { eventId: id, changeId: id, sourceVersion: text, changeType: text, reasonCode: text,
    weatherReasonCode: nullable(text), reasonDetail: nullable(string), occurredAt: time, sourceUpdatedAt: time, receivedAt: time });
  const work = pick<ClaimWork>(value.work, { assignmentId: id, workerId: id, confirmedAt: time, agreedWorkDate: date, agreedTimeZone: text,
    agreedWorkLocation: text, agreedCropCode: text, agreedWorkTypeCode: text, agreedWorkGroupId: nullable(text), agreedStartAt: time, agreedEndAt: time,
    agreedBreakStartAt: nullable(time), agreedBreakEndAt: nullable(time), agreedDailyWage: id, agreedLatitude: nullable(latitude), agreedLongitude: nullable(longitude) });
  const weatherStation = value.weatherStation === null ? null : pick<ClaimStation>(value.weatherStation, {
    claimCaseId: id, stationId: id, provider: text, stationCode: text, name: text, address: nullable(string), latitude, longitude,
    distanceMeters: value => number(value) && value >= 0, selectionRule: text, selectedAt: time });
  if (claim.id !== claimId || contract.id !== claim.contractId || contract.productVersionNo !== claim.productVersionNo ||
      work.assignmentId !== claim.assignmentId || weatherStation && weatherStation.claimCaseId !== claimId ||
      (work.agreedLatitude === null) !== (work.agreedLongitude === null) || Date.parse(work.agreedEndAt) <= Date.parse(work.agreedStartAt) ||
      Date.parse(contract.coverageTo) <= Date.parse(contract.coverageFrom)) throw invalid();
  return { claim, contract, intakeSource, work, weatherStation };
}
function history(value: unknown): ClaimHistory {
  return pick<ClaimHistory>(value, { id, action: text, fromStatus: nullable(text), toStatus: text, reason: nullable(string),
    actorId: nullable(id), assessmentId: nullable(id), createdAt: time });
}
function page<T extends { id: number }>(value: unknown, parse: (value: unknown) => T, limit: number, beforeId?: number): CursorPage<T> {
  if (!object(value) || !Array.isArray(value.items) || value.items.length > limit || typeof value.hasMore !== "boolean") throw invalid();
  const items = value.items.map(parse);
  if (items.some((item, index) => index > 0 && item.id >= items[index - 1].id || beforeId !== undefined && item.id >= beforeId)) throw invalid();
  if (value.hasMore ? !items.length || value.nextBeforeId !== items.at(-1)?.id : value.nextBeforeId !== null) throw invalid();
  return { items, hasMore: value.hasMore, nextBeforeId: value.nextBeforeId as number | null };
}
const messages: Record<string, string> = {
  INVALID_CLAIM_QUERY: "필터나 페이지 입력을 확인해 주세요.", INVALID_CLAIM_ID: "접수 번호를 확인해 주세요.",
  CLAIM_NOT_FOUND: "접수 건을 찾을 수 없어요. 목록을 다시 확인해 주세요.",
  CLAIM_DATA_INVALID: "저장된 상세 근거를 확인해야 해요. 처리 이력은 별도로 조회할 수 있어요.",
};
async function request<T>(path: string, parse: (value: unknown) => T, signal?: AbortSignal): Promise<T> {
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  try {
    const response = await fetch("/api/insurance/" + path, { method: "GET", credentials: "same-origin", cache: "no-store",
      redirect: "error", headers: { Accept: "application/json" }, signal: controller.signal });
    if (signal?.aborted) throw new DOMException("Aborted", "AbortError");
    if (response.status === 401 || response.status === 403) {
      // 권한 거부는 헤더만으로 확정한다. 본문 대기·시간 초과가 권한 상태를 덮어쓰지 않게 한다.
      controller.abort();
      throw new AdminClaimError(response.status === 401
        ? "관리자 세션이 필요해요. 기존 관리자 세션을 준비한 뒤 접근 상태를 다시 확인해 주세요."
        : "관리자 조회 권한이 없어요. 계정 권한을 확인해 주세요.", response.status);
    }
    if (response.status !== 200) {
      let code: string | null = null;
      if (response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
        try { const value: unknown = await response.json(); if (object(value) && typeof value.code === "string" && Object.hasOwn(messages, value.code)) code = value.code; }
        catch { /* 오류 원문 대신 HTTP 상태와 허용한 코드만 사용한다. */ }
      }
      if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
      throw new AdminClaimError(code ? messages[code] :
        response.status === 404 ? messages.CLAIM_NOT_FOUND : "자료를 불러오지 못했어요. 다시 조회해 주세요.", response.status, code);
    }
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw invalid();
    const value: unknown = await response.json();
    if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
    return parse(value);
  } catch (error) {
    if (signal?.aborted || error instanceof AdminClaimError) throw error;
    throw new AdminClaimError("연결 상태를 확인하고 다시 조회해 주세요.");
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
function requireId(value: number) { if (!id(value)) throw new AdminClaimError(messages.INVALID_CLAIM_ID, 400, "INVALID_CLAIM_ID"); }
function queryPage(limit: number, beforeId?: number) {
  if (!Number.isInteger(limit) || limit < 1 || limit > 100 || beforeId !== undefined && !id(beforeId)) throw new AdminClaimError(messages.INVALID_CLAIM_QUERY, 400, "INVALID_CLAIM_QUERY");
  const query = new URLSearchParams({ limit: String(limit) }); if (beforeId !== undefined) query.set("beforeId", String(beforeId)); return query;
}
export function validateClaimFilters(filters: ClaimFilters) {
  queryPage(filters.limit);
  if (filters.status && !/^[A-Z][A-Z0-9_]{0,39}$/.test(filters.status) || filters.memberId && (!/^[1-9]\d*$/.test(filters.memberId) || !id(Number(filters.memberId)))) {
    throw new AdminClaimError(messages.INVALID_CLAIM_QUERY, 400, "INVALID_CLAIM_QUERY");
  }
}
export function getAdminIdentity(signal?: AbortSignal): Promise<AdminIdentity> {
  return request("auth/me", value => {
    if (!object(value) || value.role !== "ADMIN") throw new AdminClaimError("관리자 조회 권한이 없어요. 계정 권한을 확인해 주세요.", 403);
    return pick<AdminIdentity>(value, { id, name: text, role: value => value === "ADMIN" });
  }, signal);
}
export async function getAdminClaims(filters: ClaimFilters, beforeId?: number, signal?: AbortSignal): Promise<CursorPage<ClaimSummary>> {
  validateClaimFilters(filters); const query = queryPage(filters.limit, beforeId);
  if (filters.status) query.set("status", filters.status); if (filters.memberId) query.set("memberId", filters.memberId);
  return request("admin/claims?" + query, value => page(value, summary, filters.limit, beforeId), signal);
}
export async function getAdminClaim(claimId: number, signal?: AbortSignal): Promise<ClaimDetail> {
  requireId(claimId); return request("admin/claims/" + claimId, value => detail(value, claimId), signal);
}
export async function getAdminClaimHistory(claimId: number, beforeId?: number, signal?: AbortSignal): Promise<CursorPage<ClaimHistory>> {
  requireId(claimId); const query = queryPage(20, beforeId);
  return request(`admin/claims/${claimId}/history?${query}`, value => page(value, history, 20, beforeId), signal);
}
