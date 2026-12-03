import { FarmAuthError, getFarmCsrfHeaders, getFarmMe } from "./farmAuthApi";
import { postingWorkGroups, validPostingDate } from "../model/farmJobCreateModel";
import type { PostingCode, PostingDraft, PostingOptions, PostingReceipt } from "../model/farmJobCreateModel";

export class FarmJobCreateError extends Error {
  readonly status: number | null;
  readonly outcomeUnknown: boolean;
  readonly sessionChanged: boolean;
  constructor(message: string, status: number | null = null, outcomeUnknown = false, sessionChanged = false) {
    super(message); this.name = "FarmJobCreateError"; this.status = status;
    this.outcomeUnknown = outcomeUnknown; this.sessionChanged = sessionChanged;
  }
}
const unknownMessage = "공고 등록 결과를 확인하지 못했어요. 다시 등록하지 말고 내 공고에서 먼저 확인해 주세요.";
const object = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === "object" && !Array.isArray(v);
const positive = (v: unknown): v is number => typeof v === "number" && Number.isSafeInteger(v) && v > 0;
const nonempty = (v: unknown): v is string => typeof v === "string" && !!v.trim();
function invalid(status: number | null = null, unknown = false): never {
  throw new FarmJobCreateError(unknown ? unknownMessage : "공고 등록 정보를 확인할 수 없어요. 다시 조회해 주세요.", status, unknown);
}
async function sameEmployer(id: number, signal: AbortSignal, unknown = false) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== id || member.role !== "EMPLOYER")
    throw new FarmJobCreateError(unknown ? "등록 결과를 확인하지 못했어요. 다시 등록하지 말고 내 공고에서 먼저 확인해 주세요. 로그인 상태도 확인해 주세요." : "고용주 로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.", member ? 403 : 401, unknown, true);
}
async function body(response: Response): Promise<unknown> {
  if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() !== "application/json") return null;
  try { return await response.json(); } catch { return null; }
}
function codes(value: unknown): readonly PostingCode[] {
  if (!Array.isArray(value) || !value.length) invalid();
  const rows = value.map(x => {
    if (!object(x) || !nonempty(x.code) || x.code.length > 40 || !nonempty(x.name)) invalid();
    return Object.freeze({ code: x.code, name: x.name });
  });
  if (new Set(rows.map(x => x.code)).size !== rows.length) invalid();
  return Object.freeze(rows);
}
export async function getPostingOptions(memberId: number, signal?: AbortSignal): Promise<PostingOptions> {
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15000);
  try {
    await sameEmployer(memberId, controller.signal);
    if (controller.signal.aborted) invalid();
    const response = await fetch("/api/farm/job-postings/options", { credentials: "same-origin", redirect: "error", cache: "no-store", signal: controller.signal, headers: { Accept: "application/json" } });
    if (response.status !== 200) throw new FarmJobCreateError("등록 선택지를 불러오지 못했어요. 다시 조회해 주세요.", response.status, false, [401, 403].includes(response.status));
    const value = await body(response);
    if (!object(value)) invalid();
    const result = Object.freeze({ crops: codes(value.crops) });
    await sameEmployer(memberId, controller.signal);
    if (controller.signal.aborted) invalid();
    return result;
  } catch (error) {
    if (error instanceof FarmJobCreateError || signal?.aborted) throw error;
    throw new FarmJobCreateError("등록 선택지 조회를 완료하지 못했어요. 다시 조회해 주세요.", error instanceof FarmAuthError ? error.status : null, false, error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
function snapshot(request: PostingDraft): PostingDraft {
  if (!object(request) || !nonempty(request.title) || request.title.length > 200 || !nonempty(request.description) || new TextEncoder().encode(request.description).length > 65535 ||
      !nonempty(request.cropCode) || request.cropCode.length > 40 ||
      !/^\d{2}$/.test(request.provinceCode) || !/^\d{5}$/.test(request.districtCode) || !request.districtCode.startsWith(request.provinceCode) ||
      !postingWorkGroups.some(x => x[0] === request.workGroupId) || !nonempty(request.workLocation) || request.workLocation.length > 500 || request.timeZone !== "GMT+9" ||
      typeof request.latitude !== "number" || !Number.isFinite(request.latitude) || Math.abs(request.latitude) > 90 || typeof request.longitude !== "number" || !Number.isFinite(request.longitude) || Math.abs(request.longitude) > 180 ||
      !positive(request.headcount) || request.headcount > 2147483647 || !positive(request.dailyWage) || !Array.isArray(request.schedules) || !request.schedules.length) invalid(400);
  const localTime = /^\d{4}-\d{2}-\d{2}T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d$/;
  const rows = request.schedules.map(x => {
    if (!object(x) || typeof x.workDate !== "string" || !validPostingDate(x.workDate) || typeof x.plannedStartAt !== "string" || !localTime.test(x.plannedStartAt) ||
        typeof x.plannedEndAt !== "string" || !localTime.test(x.plannedEndAt) || x.plannedStartAt.slice(0,10) !== x.workDate || !validPostingDate(x.plannedEndAt.slice(0,10)) || x.plannedStartAt >= x.plannedEndAt ||
        (x.breakStartAt === null) !== (x.breakEndAt === null) || x.breakStartAt !== null && (typeof x.breakStartAt !== "string" || typeof x.breakEndAt !== "string" ||
          !localTime.test(x.breakStartAt) || !localTime.test(x.breakEndAt) || !validPostingDate(x.breakStartAt.slice(0,10)) || !validPostingDate(x.breakEndAt.slice(0,10)) || !(x.plannedStartAt < x.breakStartAt && x.breakStartAt < x.breakEndAt && x.breakEndAt < x.plannedEndAt))) invalid(400);
    if (x.breakEndAt !== null && typeof x.breakEndAt !== "string") invalid(400);
    return { workDate: x.workDate, plannedStartAt: x.plannedStartAt, plannedEndAt: x.plannedEndAt, breakStartAt: x.breakStartAt, breakEndAt: x.breakEndAt };
  });
  if (new Set(rows.map(x => x.workDate)).size !== rows.length) invalid(400);
  return { title: request.title, description: request.description, cropCode: request.cropCode, workGroupId: request.workGroupId,
    provinceCode: request.provinceCode, districtCode: request.districtCode,
    workLocation: request.workLocation, latitude: request.latitude, longitude: request.longitude, timeZone: "GMT+9", headcount: request.headcount, dailyWage: request.dailyWage, schedules: rows };
}
function receipt(value: unknown, request: PostingDraft, memberId: number): PostingReceipt {
  if (!object(value) || !positive(value.jobPostingId) || value.employerId !== memberId || value.headcount !== request.headcount || !Array.isArray(value.schedules) || value.schedules.length !== request.schedules.length) invalid(201, true);
  const dates = new Set(request.schedules.map(x => x.workDate));
  const rows = value.schedules.map(x => {
    if (!object(x) || !positive(x.workScheduleId) || typeof x.workDate !== "string" || !dates.has(x.workDate) || x.status !== "OPEN") invalid(201, true);
    return Object.freeze({ workScheduleId: x.workScheduleId, workDate: x.workDate, status: "OPEN" as const });
  });
  if (new Set(rows.map(x => x.workDate)).size !== rows.length || new Set(rows.map(x => x.workScheduleId)).size !== rows.length) invalid(201, true);
  return Object.freeze({ jobPostingId: value.jobPostingId, employerId: memberId, headcount: request.headcount, schedules: Object.freeze(rows) });
}
export async function createFarmPosting(memberId: number, draft: PostingDraft, signal?: AbortSignal, onSend?: () => void): Promise<PostingReceipt> {
  if (!positive(memberId)) invalid(400);
  const request = snapshot(draft), serialized = JSON.stringify(request);
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000);
  let sent = false, responseStatus: number | null = null;
  try {
    await sameEmployer(memberId, controller.signal);
    const csrf = await getFarmCsrfHeaders(controller.signal), entries = Object.entries(csrf);
    if (entries.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(entries[0][0].toLowerCase()) || !entries[0][1])
      throw new FarmJobCreateError("등록 요청 확인 정보를 받지 못했어요. 다시 시도해 주세요.");
    await sameEmployer(memberId, controller.signal);
    if (controller.signal.aborted) throw new FarmJobCreateError("등록 요청 전에 연결이 중단됐어요. 입력 내용을 확인한 뒤 다시 시도해 주세요.");
    onSend?.();
    if (controller.signal.aborted) throw new FarmJobCreateError("등록 요청이 중단됐어요.");
    sent = true;
    const response = await fetch("/api/farm/job-postings", { method: "POST", credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal,
      headers: { Accept: "application/json", "Content-Type": "application/json", ...csrf }, body: serialized });
    responseStatus = response.status;
    if (response.status !== 201) {
      const rejected = [400, 401, 403, 404, 409, 415, 422].includes(response.status);
      throw new FarmJobCreateError(rejected ? "공고가 등록되지 않았어요. 입력 내용·권한·로그인 상태를 확인해 주세요." : unknownMessage, response.status, !rejected, [401, 403].includes(response.status));
    }
    const result = receipt(await body(response), request, memberId);
    await sameEmployer(memberId, controller.signal, true);
    if (controller.signal.aborted) invalid(201, true);
    return result;
  } catch (error) {
    if (error instanceof FarmJobCreateError) throw error;
    throw new FarmJobCreateError(sent ? unknownMessage : "등록 요청을 보내지 못했어요. 입력 내용은 유지했으니 다시 시도해 주세요.", responseStatus ?? (error instanceof FarmAuthError ? error.status : null), sent, error instanceof FarmAuthError && [401, 403].includes(error.status ?? 0));
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
