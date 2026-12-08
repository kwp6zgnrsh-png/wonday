export type InsuranceClaim = Readonly<{
  id: number; contractId: number; productName: string; assignmentId: number; status: string;
  openedVia: string; openedAt: string; updatedAt: string;
}>;
export type ClaimWork = Readonly<{
  assignmentId: number; agreedWorkDate: string; agreedTimeZone: string; agreedWorkLocation: string;
  agreedCropCode: string; agreedWorkTypeCode: string | null; agreedWorkGroupId: string | null;
  agreedStartAt: string; agreedEndAt: string; agreedDailyWage: number;
}>;
export type ClaimStation = Readonly<{
  claimCaseId: number; stationCode: string; name: string; address: string | null;
  distanceMeters: number; selectedAt: string;
}>;
export type InsuranceClaimDetail = Readonly<{
  rejectionReason: string | null;
  claim: InsuranceClaim;
  intakeSource: Readonly<{ changeId: number; sourceVersion: string; changeType: string; reasonCode: string; reasonDetail: string | null; occurredAt: string }>;
  work: ClaimWork; weatherStation: ClaimStation | null;
}>;
export class InsuranceClaimError extends Error {
  readonly status: number | null;
  constructor(message: string, status: number | null = null) { super(message); this.name = "InsuranceClaimError"; this.status = status; }
}
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const text = (value: unknown): value is string => typeof value === "string" && !!value.trim();
const instant = (value: unknown): value is string => typeof value === "string" &&
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const optionalText = (value: unknown): value is string | null => value === null || typeof value === "string";
const invalid = () => new InsuranceClaimError("보상 응답을 확인할 수 없어요. 다시 조회해 주세요.");

function parseClaim(value: unknown): InsuranceClaim {
  if (!object(value) || !id(value.id) || !id(value.contractId) || !id(value.assignmentId) || !text(value.productName) ||
      !text(value.status) || !text(value.openedVia) || !instant(value.openedAt) || !instant(value.updatedAt) ||
      Date.parse(value.updatedAt) < Date.parse(value.openedAt)) throw invalid();
  return { id: value.id, contractId: value.contractId, assignmentId: value.assignmentId, productName: value.productName,
    status: value.status, openedVia: value.openedVia, openedAt: value.openedAt, updatedAt: value.updatedAt };
}
function parseDetail(value: unknown, claimId: number): InsuranceClaimDetail {
  if (!object(value)) throw invalid();
  const claim = parseClaim(value.claim); const source = value.intakeSource; const work = value.work;
  if (claim.id !== claimId || !object(source) || !id(source.changeId) || !text(source.sourceVersion) || !text(source.changeType) ||
      !text(source.reasonCode) || !optionalText(source.reasonDetail) || !instant(source.occurredAt) || !object(work) ||
      work.assignmentId !== claim.assignmentId || !text(work.agreedWorkDate) || !/^\d{4}-\d{2}-\d{2}$/.test(work.agreedWorkDate) ||
      !Number.isFinite(Date.parse(work.agreedWorkDate)) || new Date(work.agreedWorkDate).toISOString().slice(0, 10) !== work.agreedWorkDate ||
      !text(work.agreedTimeZone) || !text(work.agreedWorkLocation) || !text(work.agreedCropCode) || !optionalText(work.agreedWorkTypeCode) ||
      (work.agreedWorkTypeCode===null ? !text(work.agreedWorkGroupId) : !text(work.agreedWorkTypeCode)) ||
      !optionalText(work.agreedWorkGroupId) || !instant(work.agreedStartAt) || !instant(work.agreedEndAt) ||
      Date.parse(work.agreedStartAt) >= Date.parse(work.agreedEndAt) || !id(work.agreedDailyWage)) throw invalid();
  let weatherStation: ClaimStation | null = null;
  if (value.weatherStation !== null) {
    const station = value.weatherStation;
    if (!object(station) || station.claimCaseId !== claimId || !text(station.stationCode) || !text(station.name) ||
        !optionalText(station.address) || typeof station.distanceMeters !== "number" || !Number.isFinite(station.distanceMeters) ||
        station.distanceMeters < 0 || !instant(station.selectedAt)) throw invalid();
    weatherStation = { claimCaseId: claimId, stationCode: station.stationCode, name: station.name, address: station.address,
      distanceMeters: station.distanceMeters, selectedAt: station.selectedAt };
  }
  // 화면에 필요한 약정·관측소 필드만 사용한다. 원문 JSON과 추가 개인정보는 상태에 보관하지 않는다.
  return { claim, rejectionReason: typeof value.rejectionReason === "string" ? value.rejectionReason : null, intakeSource: { changeId: source.changeId, sourceVersion: source.sourceVersion, changeType: source.changeType,
    reasonCode: source.reasonCode, reasonDetail: source.reasonDetail, occurredAt: source.occurredAt },
    work: { assignmentId: claim.assignmentId, agreedWorkDate: work.agreedWorkDate, agreedTimeZone: work.agreedTimeZone,
      agreedWorkLocation: work.agreedWorkLocation, agreedCropCode: work.agreedCropCode, agreedWorkTypeCode: work.agreedWorkTypeCode,
      agreedWorkGroupId: work.agreedWorkGroupId, agreedStartAt: work.agreedStartAt, agreedEndAt: work.agreedEndAt, agreedDailyWage: work.agreedDailyWage }, weatherStation };
}
async function request<T>(path: string, parse: (value: unknown) => T, signal?: AbortSignal): Promise<T> {
  const controller = new AbortController(); const abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  try {
    const response = await fetch("/api/insurance/claims" + path, { method: "GET", credentials: "same-origin", cache: "no-store",
      redirect: "error", headers: { Accept: "application/json" }, signal: controller.signal });
    if (response.status !== 200) {
      const message = response.status === 401 ? "보험 로그인이 만료됐어요. 로그인 상태를 다시 확인해 주세요." :
        response.status === 403 ? "보상 내역을 조회할 권한이 없어요. 보험 로그인 상태를 확인해 주세요." :
        response.status === 404 ? "보상 접수 건을 찾을 수 없어요. 목록을 다시 조회해 주세요." : "보상 내역을 불러오지 못했어요. 다시 시도해 주세요.";
      // 서버 오류 원문에는 저장된 자료가 포함될 수 있어 HTTP 상태별 고정 안내만 사용한다.
      throw new InsuranceClaimError(message, response.status);
    }
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw invalid();
    const value: unknown = await response.json();
    if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
    return parse(value);
  } catch (error) {
    if (signal?.aborted || error instanceof InsuranceClaimError) throw error;
    throw new InsuranceClaimError("보상 내역을 불러오지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요.");
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
export function getInsuranceClaims(signal?: AbortSignal): Promise<InsuranceClaim[]> {
  return request("", value => {
    if (!Array.isArray(value)) throw invalid();
    const claims = value.map(parseClaim);
    if (new Set(claims.map(claim => claim.id)).size !== claims.length) throw invalid();
    return claims;
  }, signal);
}
export function getInsuranceClaim(claimId: number, signal?: AbortSignal): Promise<InsuranceClaimDetail> {
  if (!id(claimId)) return Promise.reject(new InsuranceClaimError("보상 접수 번호를 확인해 주세요.", 400));
  return request("/" + claimId, value => parseDetail(value, claimId), signal);
}

export type InsuranceClaimPayout = Readonly<{
  payoutId: number; claimCaseId: number; amount: number; currency: "KRW";
  status: "READY" | "CONFIRMING" | "PAID"; requestedAt: string | null; paidAt: string | null;
}>;

export async function getInsuranceClaimPayout(claimId: number, signal?: AbortSignal): Promise<InsuranceClaimPayout | null> {
  if (!id(claimId)) throw new InsuranceClaimError("보상 접수 번호를 확인해 주세요.", 400);
  try {
    return await request(`/${claimId}/payout`, value => {
      if (!object(value) || !id(value.payoutId) || value.claimCaseId !== claimId || !id(value.amount) || value.currency !== "KRW" ||
          !["READY", "CONFIRMING", "PAID"].includes(String(value.status)) ||
          !(value.requestedAt === null || instant(value.requestedAt)) || !(value.paidAt === null || instant(value.paidAt)) ||
          (value.status === "PAID") !== (value.paidAt !== null) ||
          value.requestedAt !== null && value.paidAt !== null && Date.parse(value.paidAt as string) < Date.parse(value.requestedAt as string)) {
        throw new InsuranceClaimError("보험금 지급 정보를 확인하지 못했어요. 다시 조회해 주세요.");
      }
      // 은행 거래참조값은 사용자 화면과 상태에 보관하지 않는다.
      return { payoutId: value.payoutId, claimCaseId: claimId, amount: value.amount, currency: "KRW",
        status: value.status as InsuranceClaimPayout["status"], requestedAt: value.requestedAt as string | null, paidAt: value.paidAt as string | null };
    }, signal);
  } catch (error) {
    if (!signal?.aborted && error instanceof InsuranceClaimError && error.status === 404) return null;
    throw error;
  }
}
