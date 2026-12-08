import { AdminApiError as AdminClaimError, adminRequest } from "./adminApi";
import { prepareAdminDemoSession, showPublicAdminPreview } from "./adminSessionApi";
export { AdminApiError as AdminClaimError } from "./adminApi";
export type AdminIdentity = { id: number; name: string; role: "ADMIN" };
export type ClaimSummary = { id: number; memberId: number; memberName: string; contractId: number; productName: string;
  productVersionNo: number; assignmentId: number; status: string; openedVia: string; openedAt: string; updatedAt: string };
export type ClaimContract = { id: number; productVersionId: number; productCode: string; productName: string; productVersionNo: number;
  status: string; acceptedAt: string; coverageFrom: string; coverageTo: string; termsText: string };
export type ClaimSource = { eventId: number; changeId: number; sourceVersion: string; changeType: string; reasonCode: string;
  weatherReasonCode: string | null; reasonDetail: string | null; occurredAt: string; sourceUpdatedAt: string; receivedAt: string };
export type ClaimWork = { assignmentId: number; workerId: number; confirmedAt: string; agreedWorkDate: string; agreedTimeZone: string;
  agreedWorkLocation: string; agreedCropCode: string; agreedWorkTypeCode: string | null; agreedWorkGroupId: string | null;
  agreedStartAt: string; agreedEndAt: string; agreedBreakStartAt: string | null; agreedBreakEndAt: string | null;
  agreedDailyWage: number; agreedLatitude: number | null; agreedLongitude: number | null };
export type ClaimStation = { claimCaseId: number; stationId: number; provider: string; stationCode: string; name: string;
  address: string | null; latitude: number; longitude: number; distanceMeters: number; selectionRule: string; selectedAt: string };
export type ReviewDecision = { ready: boolean; blockedReason: string | null; assessmentId: number | null; targetIndex: "R1" | "R2" | null;
  score: number | null; payoutBandId: number | null; amount: number | null; ruleVersion: string | null; approved: boolean;
  scheduledAmount?: number | null; annualLimit?: number | null; annualRemaining?: number | null };
// 접수별 최근 위험지수 계산 요청. 서버 자동 요청(automatic)과 관리자 재요청을 모두 포함한다.
export type AssessmentRequestState = { requestId: string; status: string; targetIndex: "R1" | "R2" | null; assessmentId: number | null;
  errorCode: string | null; requestedAt: string; completedAt: string | null; automatic: boolean;
  // 계산 완료 요청의 워커 점수. 승인 가능 여부와 별개로 표시만 한다.
  score: number | null };
export type ClaimAssessment = { enabled: boolean; requestable: boolean; latest: AssessmentRequestState | null };
export type ClaimDetail = { claim: ClaimSummary; contract: ClaimContract; intakeSource: ClaimSource; work: ClaimWork; weatherStation: ClaimStation | null; review?: ReviewDecision;
  assessment?: ClaimAssessment };
export type ClaimHistory = { id: number; action: string; fromStatus: string | null; toStatus: string; reason: string | null;
  actorId: number | null; assessmentId: number | null; createdAt: string };
export type CursorPage<T> = { items: T[]; hasMore: boolean; nextBeforeId: number | null };
export type ClaimFilters = { status: string; memberId: string; contractId?: string; limit: number };
export { summary as parseClaimSummary };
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
    agreedWorkLocation: text, agreedCropCode: text, agreedWorkTypeCode: nullable(text), agreedWorkGroupId: nullable(text), agreedStartAt: time, agreedEndAt: time,
    agreedBreakStartAt: nullable(time), agreedBreakEndAt: nullable(time), agreedDailyWage: id, agreedLatitude: nullable(latitude), agreedLongitude: nullable(longitude) });
  const weatherStation = value.weatherStation === null ? null : pick<ClaimStation>(value.weatherStation, {
    claimCaseId: id, stationId: id, provider: text, stationCode: text, name: text, address: nullable(string), latitude, longitude,
    distanceMeters: value => number(value) && value >= 0, selectionRule: text, selectedAt: time });
  if (claim.id !== claimId || contract.id !== claim.contractId || contract.productVersionNo !== claim.productVersionNo ||
      work.assignmentId !== claim.assignmentId || weatherStation && weatherStation.claimCaseId !== claimId ||
      work.agreedWorkTypeCode === null && work.agreedWorkGroupId === null ||
      (work.agreedLatitude === null) !== (work.agreedLongitude === null) || Date.parse(work.agreedEndAt) <= Date.parse(work.agreedStartAt) ||
      Date.parse(contract.coverageTo) <= Date.parse(contract.coverageFrom)) throw invalid();
  const review = value.review === undefined ? undefined : pick<ReviewDecision>(value.review, {
    ready: v => typeof v === "boolean", approved: v => typeof v === "boolean", blockedReason: nullable(text),
    assessmentId: nullable(id), targetIndex: v => v === null || v === "R1" || v === "R2",
    score: nullable(v => number(v) && v >= 0 && v <= 100), payoutBandId: nullable(id), amount: nullable(id), ruleVersion: nullable(text),
  });
  if (review && object(value.review) && value.review.annualLimit !== undefined) {
    Object.assign(review,pick(value.review,{scheduledAmount:nullable(id),annualLimit:nullable(id),annualRemaining:nullable(id)}));
    if (review.annualLimit !== null && review.annualLimit !== undefined &&
        (review.annualRemaining === null || review.annualRemaining === undefined || review.annualRemaining > review.annualLimit ||
         review.amount !== null && review.amount > review.annualRemaining)) throw invalid();
  }
  if (review && (review.ready || review.approved) && (!review.assessmentId || !review.targetIndex || review.score === null || !review.payoutBandId || !review.amount || !review.ruleVersion || review.ready && review.approved)) throw invalid();
  const assessment = value.assessment === undefined ? undefined : claimAssessment(value.assessment);
  return { claim, contract, intakeSource, work, weatherStation, ...(review ? {review} : {}), ...(assessment ? {assessment} : {}) };
}
const uuid = (value: unknown) => typeof value === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
const code = (value: unknown) => typeof value === "string" && /^[A-Z][A-Z0-9_]{0,63}$/.test(value);
function claimAssessment(value: unknown): ClaimAssessment {
  if (!object(value) || typeof value.enabled !== "boolean" || typeof value.requestable !== "boolean") throw invalid();
  const latest = value.latest === null || value.latest === undefined ? null : pick<AssessmentRequestState>(value.latest, {
    requestId: uuid, status: code, targetIndex: v => v === null || v === "R1" || v === "R2", assessmentId: nullable(id),
    errorCode: nullable(code), requestedAt: time, completedAt: nullable(time), automatic: v => typeof v === "boolean",
    score: v => v === null || v === undefined || typeof v === "number" && Number.isFinite(v) && v >= 0 && v <= 100 });
  if (latest && latest.score === undefined) latest.score = null;
  if (latest && latest.score !== null && latest.status !== "CALCULATED") throw invalid();
  if (value.requestable && (!value.enabled || latest?.status === "REQUESTED")) throw invalid();
  return { enabled: value.enabled, requestable: value.requestable, latest };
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
  NOT_FOUND: "접수 건을 찾을 수 없어요. 목록을 다시 확인해 주세요.",
  INVALID_CLAIM_QUERY: "필터나 페이지 입력을 확인해 주세요.", INVALID_CLAIM_ID: "접수 번호를 확인해 주세요.",
  CLAIM_NOT_FOUND: "접수 건을 찾을 수 없어요. 목록을 다시 확인해 주세요.",
  CLAIM_DATA_INVALID: "저장된 상세 근거를 확인해야 해요. 처리 이력은 별도로 조회할 수 있어요.",
};
function requireId(value: number) { if (!id(value)) throw new AdminClaimError(messages.INVALID_CLAIM_ID, 400, "INVALID_CLAIM_ID"); }
function queryPage(limit: number, beforeId?: number) {
  if (!Number.isInteger(limit) || limit < 1 || limit > 100 || beforeId !== undefined && !id(beforeId)) throw new AdminClaimError(messages.INVALID_CLAIM_QUERY, 400, "INVALID_CLAIM_QUERY");
  const query = new URLSearchParams({ limit: String(limit) }); if (beforeId !== undefined) query.set("beforeId", String(beforeId)); return query;
}
export function validateClaimFilters(filters: ClaimFilters) {
  queryPage(filters.limit);
  if (filters.status && !/^[A-Z][A-Z0-9_]{0,39}$/.test(filters.status) || filters.memberId && (!/^[1-9]\d*$/.test(filters.memberId) || !id(Number(filters.memberId))) || filters.contractId && (!/^[1-9]\d*$/.test(filters.contractId) || !id(Number(filters.contractId)))) {
    throw new AdminClaimError(messages.INVALID_CLAIM_QUERY, 400, "INVALID_CLAIM_QUERY");
  }
}
function readAdminIdentity(signal?: AbortSignal): Promise<AdminIdentity> {
  return adminRequest("auth/me", value => {
    if (object(value) && value.role === "DEMO_ADMIN") throw new AdminClaimError("합성 데이터 시연으로 전환합니다.", 403, "ADMIN_DEMO_PREVIEW");
    if (!object(value) || value.role !== "ADMIN") throw new AdminClaimError("관리자 조회 권한이 없어요. 접근 상태를 다시 확인해 주세요.", 403);
    return pick<AdminIdentity>(value, { id, name: text, role: value => value === "ADMIN" });
  }, signal, messages);
}
export async function getAdminIdentity(signal?: AbortSignal, onAccessLost?: (error: AdminClaimError) => void): Promise<AdminIdentity> {
  try { return await readAdminIdentity(signal); }
  catch (error) {
    if (!(error instanceof AdminClaimError) || ![401, 403].includes(error.status ?? 0) || signal?.aborted) throw error;
    // Notify sensitive views before asynchronous public-session preparation can fail or change identity.
    onAccessLost?.(error);
    // 기존 일반·시연 세션은 서버가 공개 ADMIN 모드를 명시할 때만 공유 관리자 세션으로 교체한다.
    const prepared = await prepareAdminDemoSession(signal, error.status === 403);
    if (prepared === "PREVIEW" || prepared !== "SESSION" && error.code === "ADMIN_DEMO_PREVIEW") { showPublicAdminPreview(signal); throw error; }
    if (prepared !== "SESSION") throw error;
    // 세션 발급 응답만 믿지 않고 실제 쿠키가 적용됐는지 다시 확인한다.
    return readAdminIdentity(signal).catch(failure => {
      if (failure instanceof AdminClaimError && failure.code === "ADMIN_DEMO_PREVIEW") showPublicAdminPreview(signal);
      throw failure;
    });
  }
}
export async function getAdminClaims(filters: ClaimFilters, beforeId?: number, signal?: AbortSignal): Promise<CursorPage<ClaimSummary>> {
  validateClaimFilters(filters); const query = queryPage(filters.limit, beforeId);
  if (filters.status) query.set("status", filters.status); if (filters.memberId) query.set("memberId", filters.memberId);
  if (filters.contractId) query.set("contractId", filters.contractId);
  return adminRequest("admin/claims?" + query, value => page(value, summary, filters.limit, beforeId), signal, messages);
}
export async function getAdminClaim(claimId: number, signal?: AbortSignal): Promise<ClaimDetail> {
  requireId(claimId); return adminRequest("admin/claims/" + claimId, value => detail(value, claimId), signal, messages);
}
export async function getAdminClaimHistory(claimId: number, beforeId?: number, signal?: AbortSignal): Promise<CursorPage<ClaimHistory>> {
  requireId(claimId); const query = queryPage(20, beforeId);
  return adminRequest(`admin/claims/${claimId}/history?${query}`, value => page(value, history, 20, beforeId), signal, messages);
}
