import { AdminApiError, adminRequest } from "./adminApi";
import { groupLabel } from "../lib/claimPresentation";
import { cropLabel, workTypeLabel } from "../lib/agriculturalCodes";
import { getAdminClaim, getAdminClaimHistory, getAdminClaims, getAdminIdentity } from "./adminClaimApi";
import type { ClaimDetail, ClaimSummary, ClaimHistory, CursorPage } from "./adminClaimApi";
import { getAdminContractClaims, getAdminContract, getAdminContracts } from "./adminContractApi";
import type { AdminContract } from "./adminContractApi";
import { getAdminCustomers, getAdminCustomer, getAdminCustomerContracts } from "./adminCustomerApi";
import type { Customer, CustomerDetail, CustomerContract } from "./adminCustomerApi";
import { getWeatherJobs, getWeatherJob, getWeatherAttempts, getWeatherCollection } from "./adminWeatherApi";
import type { WeatherJob, WeatherFilters } from "./adminWeatherApi";
import type { ReviewCase, CaseStage } from "../demo/workflow";
import type { CollectionJob, Page } from "../demo/types";

export type WorkspaceRow = { id: number; item?: ReviewCase; contract?: AdminContract; customer?: Customer; job?: CollectionJob; related?: ReviewCase[]; detailsError?: string };
export type Selection = { contractRow?: WorkspaceRow; item?: ReviewCase; job?: CollectionJob; customer?: CustomerDetail; contracts?: CustomerContract[]; related?: ReviewCase[] };

// 선택한 접수의 이력은 마지막 커서까지 조회한다. 조회 실패를 빈 이력으로 바꾸지 않는다.
export async function allPages<T>(load: (cursor?: number) => Promise<CursorPage<T>>, signal: AbortSignal): Promise<T[]> {
  const result: T[] = []; let cursor: number | undefined;
  do {
    if (signal.aborted) throw new DOMException("Aborted", "AbortError");
    const page = await load(cursor);
    if (signal.aborted) throw new DOMException("Aborted", "AbortError");
    result.push(...page.items);
    if (!page.hasMore) return result;
    if (page.nextBeforeId === null || cursor !== undefined && page.nextBeforeId >= cursor) throw new AdminApiError("다음 페이지를 확인하지 못했어요.");
    cursor = page.nextBeforeId;
  } while (!signal.aborted);
  throw new DOMException("Aborted", "AbortError");
}
// 계약 시트의 근무 근거를 채울 때 동시 요청을 네 개로 제한한다.
async function mapLimited<T, R>(items: T[], load: (item: T) => Promise<R>): Promise<R[]> {
  const result: R[] = new Array(items.length); let next = 0;
  await Promise.all(Array.from({ length: Math.min(4, items.length) }, async () => {
    while (next < items.length) { const index = next++; result[index] = await load(items[index]); }
  })); return result;
}
export function caseFromServer(summary: ClaimSummary, detail?: ClaimDetail, history: ClaimHistory[] = []): ReviewCase {
  const work = detail?.work, event = detail?.intakeSource;
  const known = ["REVIEWING", "ON_HOLD", "APPROVED", "REJECTED", "PAID"].includes(summary.status);
  const actionLabels: Record<string,string> = { AUTO_RECEIVED: "자동 접수", REJECT: "반려", HOLD: "보류", RESUME: "심사 재개", APPROVE: "승인", PAYMENT_COMPLETED: "지급 완료" };
  const hasAmount = ["APPROVED", "PAID"].includes(summary.status) ? detail?.review?.approved === true
    : ["REVIEWING", "ON_HOLD"].includes(summary.status) && detail?.review?.ready === true;
  return { serverRecord: true, serverStatus: summary.status, stage: (known ? summary.status : "UNKNOWN") as CaseStage,
    // 완료 상태는 저장된 승인 스냅샷만 사용한다. 현재 지급표 미리보기를 과거 승인액으로 표시하지 않는다.
    assessment: hasAmount && detail?.review && detail.review.targetIndex && detail.review.score !== null && detail.review.amount !== null
      ? {score:detail.review.score, model:detail.review.targetIndex, amount:detail.review.amount} : null,
    // 서버 접수의 지급 금액·완료 시각은 지급 조회 API(useClaimPayout)로만 표시한다. 접수 응답에서 지어내지 않는다.
    review: detail?.review, paidAt: null, source: detail,
    // 지급 완료 이력 사유에는 은행 거래참조값이 붙어 있다. 화면에는 거래참조값을 노출하지 않는다.
    history: [...history].reverse().map(entry => ({ action: actionLabels[entry.action] ?? entry.action, at: entry.createdAt, reason: entry.action === "PAYMENT_COMPLETED" ? "원뱅킹 지급 완료" : entry.reason ?? "등록된 사유 없음", actor: entry.actorId === null ? "시스템" : `관리자 #${entry.actorId}` })),
    claim: { id: summary.id, memberId: summary.memberId, memberName: summary.memberName, contractId: summary.contractId,
      assignmentId: summary.assignmentId, productName: summary.productName, status: summary.status, openedAt: summary.openedAt,
      workDate: work?.agreedWorkDate ?? "상세에서 확인", startAt: work?.agreedStartAt ?? "", endAt: work?.agreedEndAt ?? "",
      location: work?.agreedWorkLocation ?? "—", crop: work ? cropLabel(work.agreedCropCode) : "—",
      workType: work?.agreedWorkTypeCode ? workTypeLabel(work.agreedWorkTypeCode) : work?.agreedWorkGroupId ? groupLabel(work.agreedWorkGroupId) : "—",
      dailyWage: work?.agreedDailyWage ?? 0, latitude: work?.agreedLatitude ?? null, longitude: work?.agreedLongitude ?? null,
      cancelledAt: event?.occurredAt ?? "", reason: (["RAIN", "WIND", "HEAT"].includes(event?.weatherReasonCode ?? "") ? event!.weatherReasonCode : "OTHER") as ReviewCase["claim"]["reason"],
      reasonDetail: event?.reasonDetail ?? "등록된 상세 사유 없음", stationCode: detail?.weatherStation?.stationCode ?? null,
      distanceMeters: detail?.weatherStation?.distanceMeters ?? null,
      // 근무 좌표와 선정 관측소가 모두 저장돼 있으면 심사 자료 확인이 끝난 것이다. 상세가 없으면(목록 요약) 확인 중으로 둔다.
      preparation: !work ? "CHECKING" : work.agreedLatitude === null ? "MISSING_COORDINATES" : !detail?.weatherStation ? "MISSING_WEATHER" : "READY" } };
}
export async function loadClaimIds(ids:number[],beforeId:number|undefined,signal:AbortSignal):Promise<CursorPage<WorkspaceRow>> {
  const ordered=[...ids].sort((a,b)=>b-a).filter(id=>beforeId===undefined||id<beforeId);
  const picked=ordered.slice(0,20);
  const items=await mapLimited(picked,async id=>({id,item:await readCase(id,signal)}));
  return {items,hasMore:ordered.length>20,nextBeforeId:ordered.length>20?picked.at(-1)!:null};
}
export async function readCase(id: number, signal: AbortSignal) {
  const detail = await getAdminClaim(id, signal);
  try {
    const history = await allPages(cursor => getAdminClaimHistory(id, cursor, signal), signal);
    return caseFromServer(detail.claim, detail, history);
  } catch (error) {
    if (signal.aborted || error instanceof AdminApiError && [401,403].includes(error.status ?? 0)) throw error;
    return { ...caseFromServer(detail.claim, detail), historyError: "처리 이력을 확인하지 못했어요. 새로고침으로 다시 확인해 주세요." };
  }
}
// 인증·권한·화면 이동 취소는 부분 오류로 낮추지 않는다.
function preserveAccessError(error: unknown, signal: AbortSignal) {
  if (signal.aborted || error instanceof AdminApiError && [401, 403].includes(error.status ?? 0)) throw error;
}
async function contractRow(contract: AdminContract, signal: AbortSignal): Promise<WorkspaceRow> {
  let claims: ClaimSummary[];
  try { claims = await allPages(cursor => getAdminContractClaims(contract.id, contract.memberId, cursor, signal), signal); }
  catch (error) {
    preserveAccessError(error, signal);
    return { id: contract.id, contract, related: [], detailsError: "연결 접수를 확인하지 못했어요. 새로고침으로 다시 조회해 주세요." };
  }
  const related: ReviewCase[] = [];
  for (const summary of claims) {
    try { related.push(await readCase(summary.id, signal)); }
    catch (error) {
      preserveAccessError(error, signal);
      // 계약과 접수 요약은 보존한다. 확보하지 못한 근무를 정상 값으로 표시하지 않는다.
      related.push({ ...caseFromServer(summary), detailError: "근무 상세 조회 실패 · 새로고침하거나 접수 상세에서 다시 확인해 주세요." });
    }
  }
  return { id: contract.id, contract, related };
}
export function jobFromServer(job: WeatherJob): CollectionJob {
  return { id: job.id, stationCode: job.stationCode, date: job.observationDate, state: job.state, updatedAt: job.updatedAt,
    observationCount: null, errorCode: job.lastErrorCode, attempts: [], attemptCount: job.attemptCount, source: job };
}
export async function loadAdminPage(page: Page, cursor: number | undefined, signal: AbortSignal, weatherFilters?: WeatherFilters): Promise<CursorPage<WorkspaceRow>> {
  if (page === "contracts") {
    const result = await getAdminContracts({ name: "", memberId: "", contractId: "", status: "", limit: 20 }, cursor, signal);
    return { ...result, items: await mapLimited(result.items, contract => contractRow(contract, signal)) };
  }
  if (page === "customers") { const result = await getAdminCustomers({ name: "", memberId: "", limit: 20 }, cursor, signal);
    return { ...result, items: result.items.map(customer => ({ id: customer.id, customer })) }; }
  if (page === "weather") {
    const params = new URLSearchParams(window.location.search);
    const result = await getWeatherJobs(weatherFilters ?? { state: "", stationCode: params.get("weatherStation") ?? "", date: params.get("weatherDate") ?? "", limit: 20 }, cursor, signal);
    return { ...result, items: result.items.map(job => ({ id: job.id, job: jobFromServer(job) })) };
  }
  const result = await getAdminClaims({ status: "", memberId: "", limit: 20 }, cursor, signal);
  return { ...result, items: result.items.map(claim => ({ id: claim.id, item: caseFromServer(claim) })) };
}
export async function loadSelection(page: Page, id: number | null, signal: AbortSignal): Promise<Selection> {
  if (id === null || page === "stations") return {};
  if (page === "contracts") {
    const detail = await getAdminContract(id, signal);
    return { contractRow: await contractRow(detail.contract, signal) };
  }
  if (page === "customers") {
    const customer = await getAdminCustomer(id, signal);
    const contracts = await allPages(cursor => getAdminCustomerContracts(id, cursor, signal), signal);
    const claims = await allPages(cursor => getAdminClaims({ status: "", memberId: String(id), limit: 20 }, cursor, signal), signal);
    return { customer, contracts, related: await mapLimited(claims, claim => readCase(claim.id, signal)) };
  }
  if (page === "weather") {
    return { job: jobFromServer(await getWeatherJob(id, signal)) };
  }
  return { item: await readCase(id, signal) };
}
// 작업·재시도 UI와 시도 이력/원본은 서로 다른 조회 수명으로 처리한다.
export async function loadWeatherAttempts(job: WeatherJob, signal: AbortSignal): Promise<CollectionJob["attempts"]> {
  const attempts = await allPages(cursor => getWeatherAttempts(job.id, cursor, signal), signal);
  return attempts.map(attempt => ({ number: attempt.attemptNumber, trigger: attempt.triggerType === "RETRY" ? "RETRY" : "MANUAL", state: attempt.state, startedAt: attempt.startedAt, errorCode: attempt.errorCode, systemRequest: attempt.systemRequest }));
}
export async function loadWeatherOriginal(job: WeatherJob, signal: AbortSignal): Promise<number | null> {
  return job.lastCollectionId === null ? null : (await getWeatherCollection(job.lastCollectionId, job, signal)).observationCount;
}
// 로컬 검증 등 한 번에 근거를 읽는 호출도 일반 오류와 권한 오류를 구분한다.
export async function loadWeatherEvidence(job: WeatherJob, signal: AbortSignal): Promise<CollectionJob> {
  const result = jobFromServer(job);
  await Promise.all([
    loadWeatherAttempts(job, signal).then(value=>{result.attempts=value;}).catch(error=>{preserveAccessError(error,signal);result.attemptsError="수집 시도 이력을 확인하지 못했어요.";}),
    loadWeatherOriginal(job, signal).then(value=>{result.observationCount=value;}).catch(error=>{preserveAccessError(error,signal);result.collectionError="저장 원본 정보를 확인하지 못했어요.";}),
  ]);
  return result;
}
export async function rejectAdminClaim(id: number, reason: string, adminId: number, signal: AbortSignal, expectedUpdatedAt: string | undefined) {
  if (!Number.isSafeInteger(id) || id <= 0) throw new AdminApiError("접수 번호를 확인해 주세요.", 400, "INVALID_CLAIM_ID");
  const text = reason.trim(); if (!text || text.length > 1000) throw new AdminApiError("반려 사유를 1~1000자로 입력해 주세요.", 400);
  if (!expectedUpdatedAt || !Number.isFinite(Date.parse(expectedUpdatedAt))) throw new AdminApiError("접수 상세를 다시 조회해 주세요.", 400);
  if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요.", 403);
  const csrf = await adminRequest("auth/csrf", value => {
    const data = value as Record<string, unknown>;
    if (!data || data.headerName !== "X-CSRF-TOKEN" || typeof data.token !== "string" || !data.token || data.token.length > 2048 || /[\r\n]/.test(data.token)) throw new AdminApiError("접속 정보를 다시 확인해 주세요.");
    return { "X-CSRF-TOKEN": data.token };
  }, signal);
  if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요.", 403);
  await adminRequest(`admin/claims/${id}/reject`, () => undefined, signal, {}, { method: "POST", headers: { ...csrf, "Content-Type": "application/json" }, body: JSON.stringify({ reason: text, expectedUpdatedAt }), successStatus: 204 });
}

// onSend는 실제 POST 직전에 호출된다. 호출 뒤 실패하면 서버 저장 여부가 불확실하므로 호출부는 자동 재전송하지 말고 상세를 다시 조회한다.
export async function reviewAdminClaim(item: ReviewCase, action: "HOLD" | "RESUME" | "APPROVE", reason: string, adminId: number, signal: AbortSignal, onSend?: () => void) {
  const id = item.claim.id, text = reason.trim(), expectedUpdatedAt = item.source?.claim.updatedAt;
  if (!Number.isSafeInteger(id) || id <= 0 || !text || text.length > 1000 || !expectedUpdatedAt || !Number.isFinite(Date.parse(expectedUpdatedAt))) throw new AdminApiError("접수 상세와 처리 사유를 확인해 주세요.", 400);
  const body: Record<string, unknown> = {reason:text, expectedUpdatedAt};
  if (action === "APPROVE") {
    const result = item.review;
    if (!result?.ready || !result.assessmentId || !result.payoutBandId || !result.amount || !result.ruleVersion) throw new AdminApiError("점수와 지급표가 준비되지 않았어요.", 409);
    Object.assign(body, {assessmentId:result.assessmentId,payoutBandId:result.payoutBandId,expectedAmount:result.amount,expectedRuleVersion:result.ruleVersion});
  }
  if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요.", 403);
  const csrf = await adminRequest("auth/csrf", value => {
    const data = value as Record<string,unknown>;
    if (!data || data.headerName !== "X-CSRF-TOKEN" || typeof data.token !== "string" || !data.token || data.token.length > 2048 || /[\r\n]/.test(data.token)) throw new AdminApiError("접속 정보를 다시 확인해 주세요.");
    return {"X-CSRF-TOKEN":data.token};
  }, signal);
  if ((await getAdminIdentity(signal)).id !== adminId) throw new AdminApiError("관리자 계정이 변경됐어요.", 403);
  onSend?.();
  await adminRequest(`admin/claims/${id}/${action.toLowerCase()}`, () => undefined, signal, {}, {
    method:"POST",headers:{...csrf,"Content-Type":"application/json"},body:JSON.stringify(body),successStatus:204,
  });
}
