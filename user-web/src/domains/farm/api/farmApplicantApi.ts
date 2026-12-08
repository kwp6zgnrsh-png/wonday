import { FarmAuthError, getFarmMe } from "./farmAuthApi";
import { isWorkDate } from "./farmApplicationHistoryApi";
import type { ConditionValues, ConditionConfirmation, ApplicationDetail } from "./farmApplicationHistoryApi";

export const applicantFilters = ["PENDING", "ALL", "SELECTED", "NOT_SELECTED", "WITHDRAWN"] as const;
export type ApplicantFilter = typeof applicantFilters[number];
export type Applicant = { applicationId: number; workerId: number; name: string; maskedPhone: string | null; phoneState: string;
  applicationRound: number; status: string; appliedAt: string | null; legacyAppliedAt: string | null; appliedTimeBasis: string;
  appliedTermsVersion: number | null; latestTermsVersion: number; conditionComparisonStatus: string; canViewContact: boolean;
  assignmentId?: number | null; workStatus?: string; conditionConfirmation: ConditionConfirmation; notSelectedReasonCode: string | null };
export type ApplicantPage = { jobPostingId: number; workScheduleId: number; workDate: string; recruitmentStatus: string;
  headcount: number; confirmedCount: number; remainingSlots: number; items: Applicant[]; nextCursor: string | null; hasMore: boolean };
export type ApplicantDetail = Applicant & { appliedConditions: ConditionValues; latestConditions: ConditionValues; changedFields: string[];
  unavailableComparisonFields: string[]; comparisonComplete: boolean; assignment: ApplicationDetail["assignment"] };
export type ApplicantContact = { applicationId: number; workerId: number; name: string; phone: string | null; phoneState: string };
export class FarmApplicantError extends Error {
  readonly status: number | null; readonly code: string | null; readonly sessionChanged: boolean;
  constructor(message = "지원자 정보를 불러오지 못했어요. 다시 조회해 주세요.", status: number | null = null, code: string | null = null, sessionChanged = false) {
    super(message); this.name = "FarmApplicantError"; this.status = status; this.code = code; this.sessionChanged = sessionChanged;
  }
}
const obj = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === "object" && !Array.isArray(v);
const id = (v: unknown): v is number => typeof v === "number" && Number.isSafeInteger(v) && v > 0;
const count = (v: unknown): v is number => typeof v === "number" && Number.isSafeInteger(v) && v >= 0;
const str = (v: unknown): v is string => typeof v === "string";
const nullable = (v: unknown): v is string | null => v === null || str(v);
const optionalId = (v: unknown): v is number | null => v === null || id(v);
const strings = (v: unknown): v is string[] => Array.isArray(v) && v.every(str);
const instant = (v: unknown): v is string | null => v === null || str(v) && /^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,6})?(?:Z|[+-]\d{2}:\d{2})$/.test(v) && isWorkDate(v.slice(0,10)) && Number.isFinite(Date.parse(v));
function invalid(): never { throw new FarmApplicantError("지원자 조회 응답을 확인하지 못했어요. 다시 조회해 주세요."); }
function confirmation(v: unknown): ConditionConfirmation {
  if (!obj(v) || !str(v.source) || !optionalId(v.confirmedTermsVersion) || typeof v.latestTermsConfirmed !== "boolean" ||
      !optionalId(v.acknowledgementId) || !optionalId(v.acknowledgedTermsVersion) || !instant(v.acknowledgedAt)) invalid();
  return { source: v.source, confirmedTermsVersion: v.confirmedTermsVersion, latestTermsConfirmed: v.latestTermsConfirmed,
    acknowledgementId: v.acknowledgementId, acknowledgedTermsVersion: v.acknowledgedTermsVersion, acknowledgedAt: v.acknowledgedAt };
}
function applicant(v: unknown, list: boolean): Applicant {
  if (!obj(v) || !id(v.applicationId) || !id(v.workerId) || !str(v.name) || !nullable(v.maskedPhone) ||
      !["AVAILABLE", "NOT_REGISTERED", "INVALID_FORMAT"].includes(String(v.phoneState)) ||
      v.phoneState === "AVAILABLE" && (!str(v.maskedPhone) || !/^\d{3}-\*{3,4}-\d{4}$/.test(v.maskedPhone)) || v.phoneState !== "AVAILABLE" && v.maskedPhone !== null ||
      !id(v.applicationRound) || !["PENDING", "SELECTED", "NOT_SELECTED", "CANCELLED"].includes(String(v.status)) || typeof v.canViewContact !== "boolean" ||
      v.canViewContact && !["PENDING", "SELECTED"].includes(String(v.status)) || !instant(v.appliedAt) || !nullable(v.legacyAppliedAt) ||
      !["UTC", "LEGACY_LOCAL_UNKNOWN_ZONE"].includes(String(v.appliedTimeBasis)) || !optionalId(v.appliedTermsVersion) || !id(v.latestTermsVersion) ||
      !["UNCHANGED", "CHANGED", "UNKNOWN"].includes(String(v.conditionComparisonStatus)) || !nullable(v.notSelectedReasonCode)) invalid();
  if (list && (!optionalId(v.assignmentId) || !["PENDING", "CONFIRMED", "NOT_SELECTED", "CANCELLED", "EARLY_ENDED", "COMPLETED", "UNKNOWN"].includes(String(v.workStatus)))) invalid();
  return { applicationId: v.applicationId, workerId: v.workerId, name: v.name, maskedPhone: v.maskedPhone, phoneState: String(v.phoneState),
    applicationRound: v.applicationRound, status: String(v.status), appliedAt: v.appliedAt, legacyAppliedAt: v.legacyAppliedAt, appliedTimeBasis: String(v.appliedTimeBasis),
    appliedTermsVersion: v.appliedTermsVersion, latestTermsVersion: v.latestTermsVersion, conditionComparisonStatus: String(v.conditionComparisonStatus),
    canViewContact: v.canViewContact, conditionConfirmation: confirmation(v.conditionConfirmation), notSelectedReasonCode: v.notSelectedReasonCode,
    ...(list ? { assignmentId: v.assignmentId as number | null, workStatus: String(v.workStatus) } : {}) };
}
function conditions(v: unknown): ConditionValues {
  if (!obj(v) || !["AVAILABLE", "PARTIAL", "UNAVAILABLE"].includes(String(v.availability)) || !(v.workDate === null || isWorkDate(v.workDate)) ||
      !["timeZone", "workLocation", "cropCode", "cropName", "workTypeCode", "workTypeName", "workGroupId"].every(k => nullable(v[k])) ||
      !(v.dailyWage === null || count(v.dailyWage)) || !strings(v.unavailableFields) ||
      !["plannedStartAt", "plannedEndAt", "breakStartAt", "breakEndAt"].every(k => instant(v[k]))) invalid();
  const c: ConditionValues = { availability: v.availability as ConditionValues["availability"], workDate: v.workDate as string | null, timeZone: v.timeZone as string | null,
    workLocation: v.workLocation as string | null, cropCode: v.cropCode as string | null, cropName: v.cropName as string | null, workTypeCode: v.workTypeCode as string | null,
    workTypeName: v.workTypeName as string | null, workGroupId: v.workGroupId as string | null, dailyWage: v.dailyWage as number | null, unavailableFields: [...v.unavailableFields],
    plannedStartAt: v.plannedStartAt as string | null, plannedEndAt: v.plannedEndAt as string | null, breakStartAt: v.breakStartAt as string | null, breakEndAt: v.breakEndAt as string | null };
  if ("description" in v) { if (!nullable(v.description)) invalid(); c.description = v.description; }
  if ("headcount" in v) { if (!(v.headcount === null || count(v.headcount))) invalid(); c.headcount = v.headcount; }
  for (const key of ["latitude", "longitude"] as const) if (key in v) {
    const value = v[key]; if (!(value === null || typeof value === "number" && Number.isFinite(value) && Math.abs(value) <= (key === "latitude" ? 90 : 180))) invalid(); c[key] = value;
  }
  return c;
}
async function read<T>(memberId: number, path: string, signal: AbortSignal | undefined, parse: (v: unknown) => T): Promise<T> {
  if (!id(memberId)) throw new FarmApplicantError("고용주 로그인을 확인해 주세요.", 401, null, true);
  const controller = new AbortController(), abort = () => controller.abort(); let timeout = false;
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(() => { timeout = true; abort(); }, 15000);
  async function same() { const member = await getFarmMe(controller.signal);
    if (!member || member.id !== memberId || member.role !== "EMPLOYER") throw new FarmApplicantError("로그인 계정이 변경됐거나 만료됐어요. 다시 확인해 주세요.", 401, null, true); }
  try {
    if (controller.signal.aborted) throw new FarmApplicantError();
    await same(); if (controller.signal.aborted) throw new FarmApplicantError();
    const response = await fetch("/api/farm/job-postings/" + path, { method: "GET", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal, headers: { Accept: "application/json" } });
    const json = response.headers.get("Content-Type")?.split(";",1)[0].trim().toLowerCase() === "application/json";
    let body: unknown = null; if (json) { try { body = await response.json(); } catch { if (response.status === 200) invalid(); } }
    if (response.status !== 200) {
      const code = obj(body) && str(body.code) && /^[A-Z_]+$/.test(body.code) ? body.code : null;
      const session = response.status === 401 || response.status === 403 && !["CONTACT_ACCESS_DENIED","RESUME_ACCESS_DENIED"].includes(code??"");
      throw new FarmApplicantError(session ? "고용주 로그인 상태를 확인해 주세요." : code === "RESUME_ACCESS_DENIED" ? "현재 상태에서는 이력서를 확인할 수 없어요. 상세를 새로 조회해 주세요." : code === "CONTACT_ACCESS_DENIED" ? "현재 상태에서는 전체 연락처를 확인할 수 없어요. 상세를 새로 조회해 주세요." : code === "INVALID_CURSOR" ? "명단이 변경됐어요. 처음부터 다시 조회해 주세요." : response.status === 404 ? "이 공고·날짜의 지원 내역을 찾을 수 없어요. 목록을 새로 조회해 주세요." : "지원자 조회를 완료하지 못했어요. 다시 조회해 주세요.", response.status, code, session);
    }
    if (!json) invalid(); const result = parse(body);
    await same(); if (controller.signal.aborted) throw new FarmApplicantError(); return result;
  } catch (error) {
    if (signal?.aborted) throw error;
    if (error instanceof FarmApplicantError) throw error;
    throw new FarmApplicantError(timeout ? "지원자 조회 시간이 초과됐어요. 다시 조회해 주세요." : "지원자 정보를 불러오지 못했어요. 다시 조회해 주세요.", error instanceof FarmAuthError ? error.status : null, null, error instanceof FarmAuthError && [401,403].includes(error.status ?? 0));
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
function path(postingId: number, scheduleId: number, applicationId?: number) {
  if (!id(postingId) || !id(scheduleId) || applicationId !== undefined && !id(applicationId)) throw new FarmApplicantError("조회 대상을 확인해 주세요.", 400);
  return postingId + "/schedules/" + scheduleId + "/applications" + (applicationId === undefined ? "" : "/" + applicationId);
}
export function getApplicants(memberId: number, postingId: number, scheduleId: number, status: ApplicantFilter, limit: number, cursor: string | null, signal?: AbortSignal) {
  if (!applicantFilters.includes(status) || !Number.isInteger(limit) || limit < 1 || limit > 100 || cursor !== null && (!cursor || cursor.length > 2048)) throw new FarmApplicantError("조회 조건을 확인해 주세요.",400);
  const query = new URLSearchParams({ status, limit: String(limit) }); if (cursor !== null) query.set("cursor",cursor);
  return read(memberId, path(postingId,scheduleId) + "?" + query, signal, v => {
    if (!obj(v) || v.jobPostingId !== postingId || v.workScheduleId !== scheduleId || !isWorkDate(v.workDate) || !["OPEN","PAUSED","CLOSED","REMOVED"].includes(String(v.recruitmentStatus)) ||
        !id(v.headcount) || !count(v.confirmedCount) || !count(v.remainingSlots) || v.remainingSlots !== Math.max(v.headcount-v.confirmedCount,0) ||
        !Array.isArray(v.items) || v.items.length > limit || typeof v.hasMore !== "boolean" || !(v.nextCursor === null || str(v.nextCursor) && v.nextCursor.length > 0 && v.nextCursor.length <= 2048) || v.hasMore !== (v.nextCursor !== null)) invalid();
    const items = v.items.map(x => applicant(x,true));
    if (new Set(items.map(x=>x.applicationId)).size !== items.length || new Set(items.map(x=>x.workerId)).size !== items.length || items.some(x=>status!=="ALL" && (status==="WITHDRAWN"
      ? x.status!=="NOT_SELECTED" || x.notSelectedReasonCode!=="WORKER_WITHDRAWN" : x.status!==status)) || v.hasMore && !items.length || v.nextCursor !== null && v.nextCursor === cursor) invalid();
    return { jobPostingId: postingId, workScheduleId: scheduleId, workDate: v.workDate, recruitmentStatus: String(v.recruitmentStatus), headcount: v.headcount,
      confirmedCount: v.confirmedCount, remainingSlots: v.remainingSlots, items, nextCursor: v.nextCursor as string|null, hasMore: v.hasMore } satisfies ApplicantPage;
  });
}
export function getApplicantDetail(memberId: number, postingId: number, scheduleId: number, applicationId: number, signal?: AbortSignal) {
  return read(memberId,path(postingId,scheduleId,applicationId),signal,v=>{
    const a=applicant(v,false); if (!obj(v) || a.applicationId!==applicationId || !strings(v.changedFields) || !strings(v.unavailableComparisonFields) || typeof v.comparisonComplete!=="boolean") invalid();
    let assignment: ApplicantDetail["assignment"] = null;
    if (v.assignment!==null) {
      const x=v.assignment; if(!obj(x)||!id(x.assignmentId)||!instant(x.confirmedAt)||!instant(x.completedAt))invalid();
      let change: NonNullable<ApplicantDetail["assignment"]>["change"] = null;
      if(x.change!==null) { const c=x.change; if(!obj(c)||!str(c.changeType)||!str(c.reasonCode)||!nullable(c.weatherReasonCode)||!nullable(c.reasonDetail)||!instant(c.effectiveAt)||!instant(c.recordedAt)||!instant(c.updatedAt))invalid();
        change={changeType:c.changeType,reasonCode:c.reasonCode,weatherReasonCode:c.weatherReasonCode,reasonDetail:c.reasonDetail,effectiveAt:c.effectiveAt,recordedAt:c.recordedAt,updatedAt:c.updatedAt}; }
      assignment={assignmentId:x.assignmentId,confirmedAt:x.confirmedAt,completedAt:x.completedAt,agreedConditions:conditions(x.agreedConditions),change};
    }
    return {...a,appliedConditions:conditions(v.appliedConditions),latestConditions:conditions(v.latestConditions),changedFields:[...v.changedFields],unavailableComparisonFields:[...v.unavailableComparisonFields],comparisonComplete:v.comparisonComplete,assignment} satisfies ApplicantDetail;
  });
}
export function getApplicantContact(memberId:number,postingId:number,scheduleId:number,applicationId:number,workerId:number,signal?:AbortSignal){
  if (!id(workerId)) throw new FarmApplicantError("지원자를 확인해 주세요.", 400);
  return read(memberId,path(postingId,scheduleId,applicationId)+"/contact",signal,v=>{
    if(!obj(v)||v.applicationId!==applicationId||v.workerId!==workerId||!str(v.name)||!["AVAILABLE","NOT_REGISTERED","INVALID_FORMAT"].includes(String(v.phoneState))||
       !(v.phoneState==="AVAILABLE"?str(v.phone)&&/^\d{10,11}$/.test(v.phone):v.phone===null))invalid();
    return {applicationId,workerId,name:v.name,phone:v.phone as string|null,phoneState:String(v.phoneState)} satisfies ApplicantContact;
  });
}

// 같은 권한·세션·타임아웃 계약을 공고별 묶음 조회에서도 사용한다.
export { read as readApplicantResource };
