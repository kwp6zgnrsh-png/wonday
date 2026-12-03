import { FarmAuthError, getFarmMe } from "./farmAuthApi";

export const applicationStatuses = ["ALL", "PENDING", "CONFIRMED", "NOT_SELECTED", "WITHDRAWN", "CANCELLED", "EARLY_ENDED", "COMPLETED"] as const;
export type ApplicationFilter = typeof applicationStatuses[number];
export type ConditionConfirmation = { source: string; confirmedTermsVersion: number | null; latestTermsConfirmed: boolean; acknowledgementId: number | null; acknowledgedTermsVersion: number | null; acknowledgedAt: string | null };
export type ConditionValues = {
  availability: "AVAILABLE" | "PARTIAL" | "UNAVAILABLE"; workDate: string | null; timeZone: string | null;
  workLocation: string | null; cropCode: string | null; cropName: string | null;
  workTypeCode: string | null; workTypeName: string | null; workGroupId: string | null;
  dailyWage: number | null; plannedStartAt: string | null; plannedEndAt: string | null;
  unavailableFields: string[]; breakStartAt?: string | null; breakEndAt?: string | null;
  description?: string | null; headcount?: number | null; latitude?: number | null; longitude?: number | null;
};
export type ApplicationCardSummary = ConditionValues & {
  source: "LATEST" | "AGREED"; changeType: string | null; reasonCode: string | null;
  weatherReasonCode: string | null; effectiveAt: string | null;
};
export type ApplicationItem = {
  applicationId: number; applicationRound: number; current: boolean; jobPostingId: number; title: string;
  workScheduleId: number; workDate: string | null; appliedAt: string | null; legacyAppliedAt: string | null;
  appliedTimeBasis: string; applicationStatus: string; displayStatus: string; cancellationType: string | null;
  assignmentId: number | null; completedAt: string | null; appliedTermsVersion: number | null;
  latestTermsVersion: number; conditionComparisonStatus: "UNCHANGED" | "CHANGED" | "UNKNOWN";
  conditionConfirmation: ConditionConfirmation; notSelectedReasonCode: string | null; cardSummary: ApplicationCardSummary;
};
export type ApplicationDetail = Omit<ApplicationItem, "cardSummary" | "workDate" | "assignmentId" | "completedAt"> & {
  appliedConditions: ConditionValues; latestConditions: ConditionValues; changedFields: string[];
  unavailableComparisonFields: string[]; comparisonComplete: boolean;
  assignment: null | { assignmentId: number; confirmedAt: string | null; completedAt: string | null;
    agreedConditions: ConditionValues; change: null | { changeType: string; reasonCode: string; weatherReasonCode: string | null;
      reasonDetail: string | null; effectiveAt: string | null; recordedAt: string | null; updatedAt: string | null } };
};
export type ApplicationPage = { items: ApplicationItem[]; nextCursor: string | null; hasMore: boolean; currentApplicationId?: number | null };
export class FarmApplicationQueryError extends Error {
  readonly status: number | null;
  readonly code: string | null;
  constructor(message = "지원 내역을 불러오지 못했어요. 다시 조회해 주세요.", status: number | null = null, code: string | null = null) { super(message); this.name = "FarmApplicationQueryError"; this.status = status; this.code = code; }
}
export const isApplicationSessionError = (error: FarmApplicationQueryError | null) => error?.status === 401 || error?.status === 403;
const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === "object" && !Array.isArray(v);
const id = (v: unknown): v is number => Number.isSafeInteger(v) && Number(v) > 0;
const numberOrNull = (v: unknown) => v === null || Number.isSafeInteger(v) && Number(v) >= 0;
const stringOrNull = (v: unknown) => v === null || typeof v === "string";
const strings = (v: unknown): v is string[] => Array.isArray(v) && v.every(x => typeof x === "string");
export function isWorkDate(v: unknown): v is string {
  return typeof v === "string" && /^[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(v) && v.slice(0, 4) !== "0000" &&
    Number.isFinite(Date.parse(v)) && new Date(v).toISOString().slice(0, 10) === v;
}
const dateOrNull = (v: unknown) => v === null || isWorkDate(v);
const instantOrNull = (v: unknown) => v === null || typeof v === "string" &&
  /^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,6})?(?:Z|[+-][0-9]{2}:[0-9]{2})$/.test(v) && Number.isFinite(Date.parse(v));
function invalid(): never { throw new FarmApplicationQueryError("지원 내역 응답을 확인하지 못했어요."); }
function conditions(v: unknown): v is ConditionValues {
  return object(v) && ["AVAILABLE", "PARTIAL", "UNAVAILABLE"].includes(String(v.availability)) && dateOrNull(v.workDate) &&
    ["timeZone", "workLocation", "cropCode", "cropName", "workTypeCode", "workTypeName", "workGroupId"].every(k => stringOrNull(v[k])) &&
    numberOrNull(v.dailyWage) && instantOrNull(v.plannedStartAt) && instantOrNull(v.plannedEndAt) && strings(v.unavailableFields);
}
function common(v: unknown): v is Record<string, unknown> {
  return object(v) && id(v.applicationId) && id(v.applicationRound) && typeof v.current === "boolean" && id(v.jobPostingId) &&
    id(v.workScheduleId) && typeof v.title === "string" && instantOrNull(v.appliedAt) && stringOrNull(v.legacyAppliedAt) &&
    ["UTC", "LEGACY_LOCAL_UNKNOWN_ZONE"].includes(String(v.appliedTimeBasis)) &&
    typeof v.applicationStatus === "string" && ["PENDING", "CONFIRMED", "NOT_SELECTED", "CANCELLED", "EARLY_ENDED", "COMPLETED", "UNKNOWN"].includes(String(v.displayStatus)) &&
    ["UNCHANGED", "CHANGED", "UNKNOWN"].includes(String(v.conditionComparisonStatus)) && numberOrNull(v.appliedTermsVersion) &&
    id(v.latestTermsVersion) && stringOrNull(v.cancellationType) && stringOrNull(v.notSelectedReasonCode) &&
    object(v.conditionConfirmation) && typeof v.conditionConfirmation.latestTermsConfirmed === "boolean" &&
    typeof v.conditionConfirmation.source === "string" && numberOrNull(v.conditionConfirmation.confirmedTermsVersion) &&
    numberOrNull(v.conditionConfirmation.acknowledgementId) && numberOrNull(v.conditionConfirmation.acknowledgedTermsVersion) &&
    instantOrNull(v.conditionConfirmation.acknowledgedAt);
}
function item(v: unknown): ApplicationItem {
  if (!common(v) || !dateOrNull(v.workDate) || !numberOrNull(v.assignmentId) || !instantOrNull(v.completedAt) ||
      !conditions(v.cardSummary) || !object(v.cardSummary) ||
      (v.cardSummary as unknown as Record<string, unknown>).source !== (v.assignmentId === null ? "LATEST" : "AGREED") ||
      !["changeType", "reasonCode", "weatherReasonCode"].every(k => stringOrNull((v.cardSummary as Record<string, unknown>)[k])) ||
      !instantOrNull((v.cardSummary as unknown as Record<string, unknown>).effectiveAt)) invalid();
  return v as unknown as ApplicationItem;
}
async function request(path: string, memberId: number, signal?: AbortSignal): Promise<unknown> {
  if (!id(memberId)) throw new FarmApplicationQueryError("근로자 로그인을 확인해 주세요.", 401);
  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15000);
  async function sameMember() {
    const member = await getFarmMe(controller.signal);
    if (!member || member.id !== memberId || member.role !== "WORKER") throw new FarmApplicationQueryError("로그인 상태가 바뀌었어요. 다시 확인해 주세요.", 401);
  }
  try {
    await sameMember();
    const response = await fetch("/api/farm/me/applications" + path, { method: "GET", credentials: "same-origin", cache: "no-store",
      redirect: "error", headers: { Accept: "application/json" }, signal: controller.signal });
    const json = response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json";
    let body: unknown = null;
    if (json) {
      try { body = await response.json(); }
      catch { if (response.status === 200) invalid(); }
    }
    if (response.status !== 200) {
      const code = object(body) && typeof body.code === "string" ? body.code : null;
      const message = response.status === 401 || response.status === 403 ? "근로자 로그인 상태를 확인해 주세요."
        : response.status === 404 ? "지원 내역을 찾을 수 없어요." : code === "INVALID_CURSOR" ? "목록이 변경됐어요. 처음부터 다시 조회해 주세요."
          : response.status === 400 ? "조회 기간과 조건을 확인해 주세요." : "지원 내역을 불러오지 못했어요. 다시 조회해 주세요.";
      throw new FarmApplicationQueryError(message, response.status, code);
    }
    if (!json) invalid();
    await sameMember();
    if (controller.signal.aborted) throw new FarmApplicationQueryError();
    return body;
  } catch (error) {
    if (signal?.aborted || error instanceof FarmApplicationQueryError) throw error;
    throw new FarmApplicationQueryError(error instanceof FarmAuthError ? error.message : undefined, error instanceof FarmAuthError ? error.status : null);
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
function page(v: unknown, current: boolean): ApplicationPage {
  if (!object(v) || !Array.isArray(v.items) || v.items.length > 100 || typeof v.hasMore !== "boolean" ||
      !(v.nextCursor === null || typeof v.nextCursor === "string" && v.nextCursor.length > 0 && v.nextCursor.length <= 256)) invalid();
  const items = v.items.map(item);
  if (items.some(x => x.current !== current) || new Set(items.map(x => x.applicationId)).size !== items.length ||
      v.hasMore !== (v.nextCursor !== null) || v.hasMore && items.length === 0) invalid();
  return { items, hasMore: v.hasMore, nextCursor: v.nextCursor };
}
export async function getMyApplications(memberId: number, status: ApplicationFilter, from: string | null, to: string | null, cursor: string | null, signal?: AbortSignal, limit = 20) {
  if (!Number.isInteger(limit) || limit < 1 || limit > 100) throw new FarmApplicationQueryError("조회 개수를 확인해 주세요.", 400);
  if (!applicationStatuses.includes(status) || (from === null) !== (to === null) || from !== null && (!isWorkDate(from) || !isWorkDate(to) || from > to!)) throw new FarmApplicationQueryError("조회 기간을 확인해 주세요.", 400);
  const query = new URLSearchParams({ status, limit: String(limit) });
  if (from !== null) { query.set("fromDate", from); query.set("toDate", to!); }
  if (cursor !== null) query.set("cursor", cursor);
  const result = page(await request("?" + query, memberId, signal), true);
  if (result.items.length > limit || result.items.some(row => status !== "ALL" && (status === "WITHDRAWN"
        ? row.applicationStatus !== "NOT_SELECTED" || row.displayStatus !== "NOT_SELECTED" || row.notSelectedReasonCode !== "WORKER_WITHDRAWN"
        : row.displayStatus !== status) ||
      from !== null && (row.cardSummary.workDate === null || row.cardSummary.workDate < from || row.cardSummary.workDate > to!))) invalid();
  return result;
}
export async function getApplicationHistory(memberId: number, applicationId: number, cursor: string | null, signal?: AbortSignal) {
  if (!id(applicationId)) throw new FarmApplicationQueryError("지원 번호를 확인해 주세요.", 400);
  const query = new URLSearchParams({ limit: "20" });
  if (cursor !== null) query.set("cursor", cursor);
  const value = await request("/" + applicationId + "/history?" + query, memberId, signal);
  const result = page(value, false);
  if (!object(value) || !numberOrNull(value.currentApplicationId)) invalid();
  return { ...result, currentApplicationId: value.currentApplicationId as number | null };
}
export async function getApplicationDetail(memberId: number, applicationId: number, signal?: AbortSignal): Promise<ApplicationDetail> {
  if (!id(applicationId)) throw new FarmApplicationQueryError("지원 번호를 확인해 주세요.", 400);
  const v = await request("/" + applicationId, memberId, signal);
  if (!common(v) || v.applicationId !== applicationId || !conditions(v.appliedConditions) || !conditions(v.latestConditions) ||
      !strings(v.changedFields) || !strings(v.unavailableComparisonFields) || typeof v.comparisonComplete !== "boolean") invalid();
  for (const c of [v.appliedConditions, v.latestConditions]) {
    if (!object(c) || !instantOrNull(c.breakStartAt) || !instantOrNull(c.breakEndAt) || !stringOrNull(c.description) ||
        !numberOrNull(c.headcount) || !(c.latitude === null || typeof c.latitude === "number" && Number.isFinite(c.latitude)) ||
        !(c.longitude === null || typeof c.longitude === "number" && Number.isFinite(c.longitude))) invalid();
  }
  if (v.assignment !== null) {
    const a = v.assignment;
    if (!object(a) || !id(a.assignmentId) || !instantOrNull(a.confirmedAt) || !instantOrNull(a.completedAt) ||
        !conditions(a.agreedConditions) || !instantOrNull(a.agreedConditions.breakStartAt) || !instantOrNull(a.agreedConditions.breakEndAt)) invalid();
    if (a.change !== null && (!object(a.change) || typeof a.change.changeType !== "string" ||
        typeof a.change.reasonCode !== "string" || !stringOrNull(a.change.weatherReasonCode) || !stringOrNull(a.change.reasonDetail) ||
        !["effectiveAt", "recordedAt", "updatedAt"].every(k => instantOrNull((a.change as Record<string, unknown>)[k])))) invalid();
  }
  return v as unknown as ApplicationDetail;
}
export async function getApplicationCount(memberId: number, signal?: AbortSignal) {
  const v = await request("/summary", memberId, signal);
  if (!object(v) || !Number.isSafeInteger(v.totalCount) || Number(v.totalCount) < 0) invalid();
  return v.totalCount as number;
}
