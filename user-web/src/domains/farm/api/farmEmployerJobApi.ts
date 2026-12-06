import { FarmAuthError, getFarmMe } from "./farmAuthApi";

export type EmployerSchedule = { workScheduleId: number; workDate: string; plannedStartAt: string | null; plannedEndAt: string | null;
  breakStartAt: string | null; breakEndAt: string | null; status: "OPEN" | "PAUSED" | "CLOSED" | "REMOVED";
  termsVersion: number; applicantCount: number; pendingCount: number; confirmedCount: number; remainingSlots: number; recruiting: boolean };
export type EmployerPosting = { provinceCode?: string | null; districtCode?: string | null; jobPostingId: number; title: string; description: string; cropCode: string; cropName: string | null;
  workTypeCode: string | null; workTypeName: string | null; workLocation: string; timeZone: string | null; headcount: number; dailyWage: number;
  latitude: number | null; longitude: number | null; workGroupId: string | null; schedules: EmployerSchedule[];
  applicantCount: number; pendingCount: number; recruiting: boolean };
export type EmployerSummary = { postingCount: number; recruitingPostingCount: number; applicantCount: number; pendingCount: number };
export type EmployerPostings = { jobPostings: EmployerPosting[]; summary: EmployerSummary; asOf: string };
export class FarmEmployerJobError extends Error {
  readonly status: number | null;
  readonly sessionChanged: boolean;
  constructor(message = "내 공고를 확인하지 못했어요. 다시 조회해 주세요.", status: number | null = null, sessionChanged = false) {
    super(message); this.name = "FarmEmployerJobError"; this.status = status; this.sessionChanged = sessionChanged;
  }
}
const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === "object" && !Array.isArray(v);
const count = (v: unknown): v is number => Number.isSafeInteger(v) && Number(v) >= 0;
const id = (v: unknown): v is number => count(v) && v > 0;
const text = (v: unknown): v is string => typeof v === "string";
const nullableText = (v: unknown): v is string | null => v === null || text(v);
function day(v: unknown): v is string {
  return text(v) && /^\d{4}-\d{2}-\d{2}$/.test(v) && Number.isFinite(Date.parse(v)) && new Date(v + "T00:00:00Z").toISOString().slice(0, 10) === v;
}
function localTime(v: unknown): v is string {
  return text(v) && day(v.slice(0, 10)) && /^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d(?:\.\d{1,6})?)?$/.test(v);
}
function invalid(): never { throw new FarmEmployerJobError("내 공고 응답을 확인할 수 없어요. 다시 조회해 주세요."); }
function schedule(v: unknown): EmployerSchedule {
  if (!object(v) || !id(v.workScheduleId) || !day(v.workDate) || !(v.plannedStartAt === null || localTime(v.plannedStartAt)) || !(v.plannedEndAt === null || localTime(v.plannedEndAt)) ||
    v.plannedStartAt !== null && v.plannedStartAt.slice(0, 10) !== v.workDate ||
    !(v.breakStartAt === null && v.breakEndAt === null || localTime(v.breakStartAt) && localTime(v.breakEndAt)) ||
    !["OPEN", "PAUSED", "CLOSED", "REMOVED"].includes(String(v.status)) || !id(v.termsVersion) ||
    !count(v.applicantCount) || !count(v.pendingCount) || !count(v.confirmedCount) || !count(v.remainingSlots) ||
    v.pendingCount > v.applicantCount || typeof v.recruiting !== "boolean" || v.recruiting && (v.status !== "OPEN" || v.plannedStartAt === null)) invalid();
  return { workScheduleId: v.workScheduleId, workDate: v.workDate, plannedStartAt: v.plannedStartAt, plannedEndAt: v.plannedEndAt,
    breakStartAt: v.breakStartAt as string | null, breakEndAt: v.breakEndAt as string | null, status: v.status as EmployerSchedule["status"],
    termsVersion: v.termsVersion, applicantCount: v.applicantCount, pendingCount: v.pendingCount, confirmedCount: v.confirmedCount,
    remainingSlots: v.remainingSlots, recruiting: v.recruiting };
}
function posting(v: unknown): EmployerPosting {
  if (!object(v) || !id(v.jobPostingId) || !text(v.title) || !text(v.description) || !text(v.cropCode) || !nullableText(v.workTypeCode) ||
      !nullableText(v.cropName) || !nullableText(v.workTypeName) || !text(v.workLocation) || !nullableText(v.timeZone) || !id(v.headcount) || !id(v.dailyWage) ||
      !nullableText(v.workGroupId) || !count(v.applicantCount) || !count(v.pendingCount) || v.pendingCount > v.applicantCount || typeof v.recruiting !== "boolean" ||
      !Array.isArray(v.schedules)) invalid();
  const coordinates = v.latitude === null && v.longitude === null || typeof v.latitude === "number" && Number.isFinite(v.latitude) && Math.abs(v.latitude) <= 90 &&
    typeof v.longitude === "number" && Number.isFinite(v.longitude) && Math.abs(v.longitude) <= 180;
  if (!coordinates || v.provinceCode != null && (typeof v.provinceCode !== "string" || !/^\d{2}$/.test(v.provinceCode)) || v.districtCode != null && (typeof v.districtCode !== "string" || !/^\d{5}$/.test(v.districtCode))) invalid();
  const rows = v.schedules.map(schedule);
  if (v.timeZone === null && v.recruiting || new Set(rows.map(x => x.workScheduleId)).size !== rows.length || v.recruiting !== rows.some(x => x.recruiting) ||
      v.applicantCount > rows.reduce((sum, row) => sum + row.applicantCount, 0) || v.pendingCount > rows.reduce((sum, row) => sum + row.pendingCount, 0) ||
      rows.some(x => x.applicantCount > Number(v.applicantCount) || x.pendingCount > Number(v.pendingCount) ||
        x.remainingSlots !== Math.max(Number(v.headcount) - x.confirmedCount, 0))) invalid();
  return { jobPostingId: v.jobPostingId, title: v.title, description: v.description, cropCode: v.cropCode, cropName: v.cropName,
    workTypeCode: v.workTypeCode, workTypeName: v.workTypeName, workLocation: v.workLocation, timeZone: v.timeZone,
    headcount: v.headcount, dailyWage: v.dailyWage, latitude: v.latitude as number | null, longitude: v.longitude as number | null,
    ...(v.provinceCode !== undefined ? {provinceCode: v.provinceCode as string | null} : {}), ...(v.districtCode !== undefined ? {districtCode: v.districtCode as string | null} : {}),
    workGroupId: v.workGroupId, schedules: rows, applicantCount: v.applicantCount, pendingCount: v.pendingCount, recruiting: v.recruiting };
}
export async function getEmployerPostings(memberId: number, signal?: AbortSignal): Promise<EmployerPostings> {
  if (!id(memberId)) throw new FarmEmployerJobError("고용주 로그인이 필요해요.", 401, true);
  const controller = new AbortController(); const abort = () => controller.abort(); let timedOut = false;
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(() => { timedOut = true; abort(); }, 15000);
  async function sameMember() {
    const member = await getFarmMe(controller.signal);
    if (!member || member.role !== "EMPLOYER" || member.id !== memberId) throw new FarmEmployerJobError("고용주 로그인 상태를 다시 확인해 주세요.", 401, true);
  }
  try {
    await sameMember(); if (controller.signal.aborted) throw new FarmEmployerJobError();
    const response = await fetch("/api/farm/job-postings/mine", { method: "GET", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", "X-Farm-Posting-Contract": "2" } });
    if (response.status !== 200) throw new FarmEmployerJobError(response.status === 401 || response.status === 403 ? "고용주 로그인 상태를 다시 확인해 주세요." : "내 공고를 불러오지 못했어요. 다시 조회해 주세요.", response.status, response.status === 401 || response.status === 403);
    if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() !== "application/json") invalid();
    let body: unknown; try { body = await response.json(); } catch { invalid(); }
    if (!object(body) || !Array.isArray(body.jobPostings) || !object(body.summary) || !text(body.asOf) || !body.asOf.includes("T") || !/(?:Z|[+-]\d{2}:\d{2})$/.test(body.asOf) || !Number.isFinite(Date.parse(body.asOf))) invalid();
    const items = body.jobPostings.map(posting), q = body.summary;
    if (!count(q.postingCount) || !count(q.recruitingPostingCount) || !count(q.applicantCount) || !count(q.pendingCount) || q.pendingCount > q.applicantCount ||
      q.postingCount !== items.length || q.recruitingPostingCount !== items.filter(x => x.recruiting).length || new Set(items.map(x => x.jobPostingId)).size !== items.length ||
      q.applicantCount > items.reduce((sum, row) => sum + row.applicantCount, 0) || q.pendingCount > items.reduce((sum, row) => sum + row.pendingCount, 0) ||
      items.some(x => x.applicantCount > Number(q.applicantCount) || x.pendingCount > Number(q.pendingCount))) invalid();
    const result = { jobPostings: items, summary: { postingCount: q.postingCount, recruitingPostingCount: q.recruitingPostingCount, applicantCount: q.applicantCount, pendingCount: q.pendingCount }, asOf: body.asOf };
    await sameMember(); if (controller.signal.aborted) throw new FarmEmployerJobError();
    return result;
  } catch (error) {
    if (signal?.aborted) throw error;
    if (timedOut) throw new FarmEmployerJobError("내 공고 요청 시간이 초과됐어요. 다시 조회해 주세요.");
    if (error instanceof FarmEmployerJobError) throw error;
    throw new FarmEmployerJobError(error instanceof FarmAuthError ? error.message : undefined, error instanceof FarmAuthError ? error.status : null,
      error instanceof FarmAuthError && (error.status === 401 || error.status === 403));
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
