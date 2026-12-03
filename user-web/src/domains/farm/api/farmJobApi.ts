import { FarmAuthError, getFarmMe } from "./farmAuthApi";
import { emptyServerSearch, serverSearchParams } from "../model/farmServerSearch";
import type { FarmServerSearch } from "../model/farmServerSearch";

export type RecruitmentStatus = "OPEN" | "PAUSED" | "CLOSED" | "REMOVED";
export type RecruitingSchedule = {
  workScheduleId: number; workDate: string; confirmedCount: number; remainingSlots: number;
  canApply: boolean; unavailableReason: string | null;
};
export type FarmPosting = {
  jobPostingId: number; title: string; workLocation: string;
  cropCode: string; cropName: string | null; workTypeCode: string | null; workTypeName: string | null;
  headcount: number; dailyWage: number; recruitingWorkDates: string[];
  recruitingSchedules: RecruitingSchedule[]; latitude: number | null; longitude: number | null;
  workGroupId: string | null;
};
export type FarmPostingPage = { jobPostings: FarmPosting[]; page: number; size: number; hasNext: boolean };
export type FarmPostingSchedule = RecruitingSchedule & {
  plannedStartAt: string; plannedEndAt: string; breakStartAt: string | null; breakEndAt: string | null;
  status: RecruitmentStatus; termsVersion: number; beforeStart?: boolean;
};
export type FarmPostingDetail = Omit<FarmPosting, "recruitingWorkDates" | "recruitingSchedules"> & {
  description: string; timeZone: string; schedules: FarmPostingSchedule[];
};

export class FarmJobApiError extends Error {
  readonly status: number | null;
  readonly sessionChanged: boolean;
  constructor(message: string, status: number | null = null, sessionChanged = false) {
    super(message);
    this.status = status;
    this.sessionChanged = sessionChanged;
    this.name = "FarmJobApiError";
  }
}
export function isFarmJobSessionError(error: FarmJobApiError) {
  return error.sessionChanged || error.status === 401 || error.status === 403;
}
function object(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}
function integer(value: unknown, minimum = 0): value is number {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= minimum;
}
function text(value: unknown): value is string { return typeof value === "string"; }
function nullableText(value: unknown): value is string | null { return value === null || text(value); }
function date(value: unknown): value is string {
  if (!text(value) || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const instant = Date.parse(value + "T00:00:00Z");
  return Number.isFinite(instant) && new Date(instant).toISOString().slice(0, 10) === value;
}
function localTime(value: unknown): value is string {
  return text(value) && date(value.slice(0, 10)) &&
    /^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d(?:\.\d{1,6})?)?$/.test(value);
}
const groups = new Set(["OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
  "FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"]);
function common(value: unknown): value is FarmPosting & Record<string, unknown> {
  if (!object(value)) return false;
  const coordinates = value.latitude === null && value.longitude === null ||
    typeof value.latitude === "number" && Number.isFinite(value.latitude) && Math.abs(value.latitude) <= 90 &&
    typeof value.longitude === "number" && Number.isFinite(value.longitude) && Math.abs(value.longitude) <= 180;
  return integer(value.jobPostingId, 1) && text(value.title) && text(value.workLocation) &&
    text(value.cropCode) && nullableText(value.cropName) && nullableText(value.workTypeCode) && nullableText(value.workTypeName) &&
    integer(value.headcount, 1) && integer(value.dailyWage, 1) && coordinates &&
    (value.workGroupId == null || typeof value.workGroupId === "string" && groups.has(value.workGroupId));
}
function recruiting(value: unknown): value is RecruitingSchedule & Record<string, unknown> {
  return object(value) && integer(value.workScheduleId, 1) && date(value.workDate) &&
    integer(value.confirmedCount) && integer(value.remainingSlots) && typeof value.canApply === "boolean" &&
    nullableText(value.unavailableReason) &&
    (value.canApply ? value.remainingSlots > 0 && value.unavailableReason === null : typeof value.unavailableReason === "string");
}
function schedule(value: unknown): value is FarmPostingSchedule {
  return recruiting(value) && object(value) && (value.beforeStart === undefined || typeof value.beforeStart === "boolean") && localTime(value.plannedStartAt) && localTime(value.plannedEndAt) &&
    (value.breakStartAt === null && value.breakEndAt === null ||
      localTime(value.breakStartAt) && localTime(value.breakEndAt)) &&
    ["OPEN", "PAUSED", "CLOSED", "REMOVED"].includes(String(value.status)) && integer(value.termsVersion, 1) &&
    value.plannedStartAt.slice(0, 10) === value.workDate && (!value.canApply || value.status === "OPEN");
}
function uniqueIds(items: { workScheduleId: number }[]) {
  return new Set(items.map(item => item.workScheduleId)).size === items.length;
}
function invalid(): never { throw new FarmJobApiError("공고 응답을 확인할 수 없어요. 잠시 후 다시 조회해 주세요."); }
async function requireWorker(memberId: number, signal: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member) throw new FarmJobApiError("로그인이 만료됐어요. 로그인 상태를 다시 확인해 주세요.", 401);
  if (member.id !== memberId || member.role !== "WORKER")
    throw new FarmJobApiError("로그인 계정이 변경됐어요. 로그인 상태를 다시 확인해 주세요.", 409, true);
}
async function request(path: string, memberId: number, signal?: AbortSignal): Promise<unknown> {
  if (!integer(memberId, 1)) throw new FarmJobApiError("근로자 로그인이 필요해요.", 401);
  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) abort();
  else signal?.addEventListener("abort", abort, { once: true });
  let timedOut = false;
  const timer = globalThis.setTimeout(() => { timedOut = true; abort(); }, 15_000);
  try {
    // 공고의 지원 가능 여부는 개인화되므로 요청 전후 동일 근로자 세션인지 확인한다.
    await requireWorker(memberId, controller.signal);
    const response = await fetch("/api/farm/job-postings" + path, {
      method: "GET", credentials: "same-origin", cache: "no-store", redirect: "error",
      headers: { Accept: "application/json", "X-Farm-Posting-Contract": "2" }, signal: controller.signal,
    });
    if (!response.ok) {
      const messages: Record<number, string> = {
        401: "로그인이 만료됐어요. 로그인 상태를 다시 확인해 주세요.",
        403: "근로자 계정으로 공고를 조회해 주세요.",
        404: "공고를 찾을 수 없어요. 목록을 새로 조회해 주세요.",
      };
      throw new FarmJobApiError(messages[response.status] ?? "공고를 불러오지 못했어요. 잠시 후 다시 시도해 주세요.", response.status);
    }
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) invalid();
    let body: unknown;
    try { body = await response.json(); } catch (error) {
      if (controller.signal.aborted) throw error;
      invalid();
    }
    await requireWorker(memberId, controller.signal);
    if (controller.signal.aborted) throw new FarmJobApiError("요청 시간이 초과됐어요. 다시 조회해 주세요.");
    return body;
  } catch (error) {
    if (signal?.aborted) throw error;
    if (timedOut) throw new FarmJobApiError("요청 시간이 초과됐어요. 다시 조회해 주세요.");
    if (error instanceof FarmJobApiError) throw error;
    if (error instanceof FarmAuthError) throw new FarmJobApiError(error.message, error.status);
    throw new FarmJobApiError("농업 서버에 연결하지 못했어요. 잠시 후 다시 조회해 주세요.");
  } finally {
    globalThis.clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
  }
}
export async function getFarmPostings(memberId: number, page = 0, size = 20, signal?: AbortSignal, search: FarmServerSearch = emptyServerSearch): Promise<FarmPostingPage> {
  if (!integer(page) || page > 2147483647 || !integer(size, 1) || size > 100) throw new FarmJobApiError("페이지 입력값을 확인해 주세요.", 400);
  const params = new URLSearchParams({ page: String(page), size: String(size) });
  for (const [key, value] of serverSearchParams(search)) params.append(key, value);
  const value = await request("?" + params, memberId, signal);
  if (!object(value) || value.page !== page || value.size !== size || typeof value.hasNext !== "boolean" ||
      !Array.isArray(value.jobPostings) || value.jobPostings.length > size) invalid();
  const items: FarmPosting[] = value.jobPostings.map(item => {
    if (!common(item) || !Array.isArray(item.recruitingSchedules) || !item.recruitingSchedules.every(recruiting) ||
        !uniqueIds(item.recruitingSchedules) || !Array.isArray(item.recruitingWorkDates) || !item.recruitingWorkDates.every(date) ||
        item.recruitingWorkDates.length === 0 ||
        item.recruitingWorkDates.length !== new Set(item.recruitingWorkDates).size ||
        item.recruitingSchedules.length !== item.recruitingWorkDates.length ||
        item.recruitingSchedules.some(row => !item.recruitingWorkDates.includes(row.workDate))) invalid();
    return { ...item, workGroupId: item.workGroupId ?? null };
  });
  if (new Set(items.map(item => item.jobPostingId)).size !== items.length || value.hasNext && items.length === 0) invalid();
  return { jobPostings: items, page, size, hasNext: value.hasNext };
}
export async function getFarmPosting(memberId: number, postingId: number, signal?: AbortSignal): Promise<FarmPostingDetail> {
  if (!integer(postingId, 1)) throw new FarmJobApiError("공고 번호를 확인해 주세요.", 400);
  const value = await request("/" + postingId, memberId, signal);
  if (!common(value) || !object(value) || value.jobPostingId !== postingId || !text(value.description) ||
      !text(value.timeZone) || !value.timeZone || !Array.isArray(value.schedules) ||
      !value.schedules.every(schedule) || !uniqueIds(value.schedules)) invalid();
  return { ...value, description: value.description, timeZone: value.timeZone,
    schedules: value.schedules, workGroupId: value.workGroupId ?? null };
}
