import { getFarmMe, getFarmCsrfHeaders, FarmAuthError } from "./farmAuthApi";
import type { FarmRole } from "./farmAuthApi";
import type { SearchDistrict } from "../model/farmServerSearch";
export type SearchOptions = Readonly<{ crops: readonly Readonly<{ code: string; name: string }>[]; districts: readonly SearchDistrict[] }>;
export type PostingSearchRegion = Readonly<{ jobPostingId: number; workLocation: string; provinceCode: string | null;
  districtCode: string | null; version: number; confirmedAt: string | null; source: string | null }>;
export type RegionRequest = Readonly<{ expectedVersion: number; provinceCode: string; districtCode: string; confirmed: true }>;
export class FarmJobSearchError extends Error {
  readonly status: number | null; readonly code: string | null; readonly sessionChanged: boolean; readonly outcomeUnknown: boolean;
  constructor(message: string, status: number | null = null, code: string | null = null, sessionChanged = false, outcomeUnknown = false) {
    super(message); this.name = "FarmJobSearchError"; this.status = status; this.code = code; this.sessionChanged = sessionChanged; this.outcomeUnknown = outcomeUnknown;
  }
}
const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === "object" && !Array.isArray(v);
export async function requireSearchMember(id: number, role?: FarmRole, signal?: AbortSignal) {
  const member = await getFarmMe(signal);
  if (!member || member.id !== id || role && member.role !== role)
    throw new FarmJobSearchError("로그인 계정이 변경됐거나 만료됐어요.", 401, null, true);
}
async function request(member: number, path: string, role: FarmRole | undefined, signal?: AbortSignal, body?: RegionRequest, onSent?: () => void) {
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 20000);
  let sent = false, status: number | null = null, code: string | null = null;
  const active = () => { if (controller.signal.aborted) throw new Error("aborted"); };
  try {
    active(); await requireSearchMember(member, role, controller.signal); active();
    const headers: Record<string, string> = { Accept: "application/json" };
    if (body) {
      const csrf = await getFarmCsrfHeaders(controller.signal), entries = Object.entries(csrf); active();
      if (entries.length !== 1 || !["x-csrf-token", "x-xsrf-token"].includes(entries[0][0].toLowerCase()) ||
        !entries[0][1].trim() || /[\r\n]/.test(entries[0][1])) throw new FarmJobSearchError("보안 확인 정보를 받지 못했어요.");
      Object.assign(headers, csrf, { "Content-Type": "application/json" });
      await requireSearchMember(member, role, controller.signal); active(); sent = true; onSent?.();
    }
    const response = await fetch("/api/farm/" + path, { method: body ? "PUT" : "GET", headers,
      body: body ? JSON.stringify(body) : undefined, credentials: "same-origin", cache: "no-store", redirect: "error", signal: controller.signal });
    status = response.status;
    if (status === 401) throw new FarmJobSearchError("로그인 상태를 확인해 주세요.", status, null, true);
    let value: unknown;
    try { if (response.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() === "application/json") value = await response.json(); }
    catch { /* 받은 HTTP 상태는 보존한다. */ }
    code = object(value) && typeof value.code === "string" ? value.code : null;
    if (status !== 200) {
      let changed = code === "EMPLOYER_ROLE_REQUIRED";
      try { await requireSearchMember(member, role, controller.signal); active(); }
      catch (e) { changed ||= e instanceof FarmJobSearchError && e.sessionChanged || e instanceof FarmAuthError && [401, 403].includes(e.status ?? 0); }
      throw new FarmJobSearchError(changed ? "로그인 계정이 변경됐거나 만료됐어요." : status === 409 ? "검색 지역이 변경됐어요. 최신 기록과 선택값을 비교해 주세요."
        : "요청을 처리하지 못했어요. 최신 기록과 로그인 상태를 확인해 주세요.", status, code, changed);
    }
    active(); await requireSearchMember(member, role, controller.signal); active(); return value;
  } catch (e) {
    const known = e instanceof FarmJobSearchError ? e : null;
    throw new FarmJobSearchError(known?.message ?? (sent ? "검색 지역 저장 결과가 미확정이에요. 최신 기록으로 확인해 주세요." : "조회·보안 확인을 완료하지 못했어요."),
      status ?? known?.status ?? (e instanceof FarmAuthError ? e.status : null), code ?? known?.code ?? null,
      known?.sessionChanged ?? (e instanceof FarmAuthError && [401, 403].includes(e.status ?? 0)),
      sent && ![400, 401, 403, 404, 409, 415].includes(status ?? 0));
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
export async function getJobSearchOptions(member: number, signal?: AbortSignal): Promise<SearchOptions> {
  const v = await request(member, "job-search/options", undefined, signal);
  if (!object(v) || !Array.isArray(v.crops) || !Array.isArray(v.districts) ||
    !v.crops.every(c => object(c) && typeof c.code === "string" && typeof c.name === "string") ||
    !v.districts.every(d => object(d) && typeof d.provinceCode === "string" && /^\d{2}$/.test(d.provinceCode) &&
      typeof d.code === "string" && /^\d{5}$/.test(d.code) && d.code.startsWith(d.provinceCode) &&
      typeof d.provinceName === "string" && typeof d.name === "string"))
    throw new FarmJobSearchError("검색 선택지 응답을 확인하지 못했어요.");
  return v as unknown as SearchOptions;
}
function region(value: unknown, postingId: number): PostingSearchRegion {
  if (!object(value) || value.jobPostingId !== postingId || typeof value.workLocation !== "string" ||
    !Number.isInteger(value.version) || Number(value.version) < 0 || Number(value.version) > 2147483647 ||
    !(value.provinceCode === null && value.districtCode === null || typeof value.provinceCode === "string" &&
      /^\d{2}$/.test(value.provinceCode) && typeof value.districtCode === "string" && /^\d{5}$/.test(value.districtCode) &&
      value.districtCode.startsWith(value.provinceCode)) ||
    !(value.confirmedAt === null || typeof value.confirmedAt === "string" && Number.isFinite(Date.parse(value.confirmedAt))) ||
    !(value.source === null || value.source === "EMPLOYER" || value.source === "REVIEWED_BATCH"))
    throw new FarmJobSearchError("검색 지역 응답을 확인하지 못했어요.");
  return value as unknown as PostingSearchRegion;
}
export async function getPostingSearchRegion(member: number, postingId: number, signal?: AbortSignal) {
  return region(await request(member, "job-postings/" + postingId + "/search-region", "EMPLOYER", signal), postingId);
}
export async function putPostingSearchRegion(member: number, postingId: number, input: RegionRequest, signal?: AbortSignal, onSent?: () => void) {
  if (!input || typeof input.provinceCode !== "string" || typeof input.districtCode !== "string" || !Number.isInteger(input.expectedVersion) || input.expectedVersion < 0 || input.expectedVersion > 2147483647 ||
    !/^\d{2}$/.test(input.provinceCode) || !/^\d{5}$/.test(input.districtCode) || !input.districtCode.startsWith(input.provinceCode) || input.confirmed !== true)
    throw new FarmJobSearchError("지역과 확인 여부·버전을 확인해 주세요.", 400);
  const body = Object.freeze({ expectedVersion: input.expectedVersion, provinceCode: input.provinceCode, districtCode: input.districtCode, confirmed: true as const });
  const value = await request(member, "job-postings/" + postingId + "/search-region", "EMPLOYER", signal, body, onSent);
  try {
    const r = region(value, postingId);
    if (r.provinceCode !== body.provinceCode || r.districtCode !== body.districtCode || r.version < body.expectedVersion) throw new Error();
    return r;
  } catch { throw new FarmJobSearchError("검색 지역 저장 결과를 확인하지 못했어요. 최신 기록으로 확인해 주세요.", 200, null, false, true); }
}
