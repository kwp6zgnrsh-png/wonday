import { getInsuranceCsrfHeaders } from "./insuranceAuthApi";

export type ConsultationTurn = { role: "USER" | "ASSISTANT"; content: string };
export type ConsultationClaim = { id: number; contractId: number; productName: string | null; status: string;
  openedAt: string; updatedAt: string; workDate: string | null };
export type ConsultationApproval = { amount: number; currency: string; assessmentId: number | null;
  targetIndex: string | null; score: number | null; ruleVersion: string | null;
  scheduledAmount: number | null; annualLimit: number | null; annualRemaining: number | null };
export type PolicyClause = { id: string; title: string; text: string; startOffset: number; endOffset: number };
export type PolicyEvidence = { kind: "POLICY_TERMS"; claimId: number | null; facts: {
  productVersionId: number | null; productName: string | null; versionNo: number | null;
  scope: "CLAIM" | "CURRENT_PRODUCT" | "SELECT_PRODUCT";
  products: { productId: number; productVersionId: number; productName: string; versionNo: number }[]; clauses: PolicyClause[];
} };
export type ConsultationEvidence =
  | PolicyEvidence
  | { kind: "CLAIM_LIST"; claimId: null; facts: { claims: ConsultationClaim[]; hasMore: boolean; nextBeforeClaimId: number | null } }
  | { kind: "CLAIM_PROGRESS"; claimId: number; facts: { claim: ConsultationClaim; holdReason: string | null; eventType: string | null; reasonCode: string | null } }
  | { kind: "CLAIM_DECISION"; claimId: number; facts: { claim: ConsultationClaim; rejectionReason: string | null; approval: ConsultationApproval | null } }
  | { kind: "CLAIM_PAYMENT"; claimId: number; facts: { claim: ConsultationClaim; paymentRecordExists: boolean; amount: number | null;
      currency: string | null; paymentStatus: string | null; requestedAt: string | null; paidAt: string | null } };
export type ConsultationResponse = { answer: string; evidence: ConsultationEvidence[];
  toolsUsed: { name: string; claimId: number | null; outcome: string }[]; answeredAt: string };
export type ConsultationAvailability = { enabled: boolean; available: boolean };

export class InsuranceConsultationError extends Error {
  readonly status: number | null;
  readonly code: string | null;
  constructor(message: string, status: number | null = null, code: string | null = null) {
    super(message); this.name = "InsuranceConsultationError"; this.status = status; this.code = code;
  }
}
const object = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === "object" && !Array.isArray(v);
const text = (v: unknown, max: number): v is string => typeof v === "string" && v.length <= max;
const id = (v: unknown): v is number => Number.isSafeInteger(v) && (v as number) > 0;
const instant = (v: unknown): v is string => text(v, 50) && /^\d{4}-\d{2}-\d{2}T/.test(v) && Number.isFinite(Date.parse(v));
const invalid = () => new InsuranceConsultationError("상담 응답을 확인할 수 없어요. 다시 시도해 주세요.");
function nullableText(v: unknown, max: number): string | null { if (v === null) return null; if (!text(v, max)) throw invalid(); return v; }
function number(v: unknown): number | null { if (v === null) return null; if (!Number.isSafeInteger(v) || (v as number) < 0) throw invalid(); return v as number; }
function nullableInstant(v: unknown): string | null { if (v === null) return null; if (!instant(v)) throw invalid(); return v; }
function claim(v: unknown): ConsultationClaim {
  if (!object(v) || !id(v.id) || !id(v.contractId) || !text(v.status, 64) || !v.status || !instant(v.openedAt) || !instant(v.updatedAt)) throw invalid();
  const workDate = nullableText(v.workDate, 10);
  if (workDate !== null && (!/^\d{4}-\d{2}-\d{2}$/.test(workDate) || !Number.isFinite(Date.parse(workDate)) || new Date(workDate).toISOString().slice(0, 10) !== workDate)) throw invalid();
  return { id: v.id, contractId: v.contractId, productName: nullableText(v.productName, 160), status: v.status,
    openedAt: v.openedAt, updatedAt: v.updatedAt, workDate };
}
function approval(v: unknown): ConsultationApproval | null {
  if (v === null) return null;
  if (!object(v) || !id(v.amount) || !text(v.currency, 8) || !v.currency ||
      (v.score !== null && (typeof v.score !== "number" || !Number.isFinite(v.score)))) throw invalid();
  return { amount: v.amount, currency: v.currency, assessmentId: number(v.assessmentId), targetIndex: nullableText(v.targetIndex, 32),
    score: v.score as number | null, ruleVersion: nullableText(v.ruleVersion, 100), scheduledAmount: number(v.scheduledAmount),
    annualLimit: number(v.annualLimit), annualRemaining: number(v.annualRemaining) };
}
function evidence(v: unknown): ConsultationEvidence {
  if (!object(v) || !object(v.facts)) throw invalid();
  const f = v.facts;
  if (v.kind === "POLICY_TERMS") {
    if ((v.claimId !== null && !id(v.claimId)) || !["CLAIM", "CURRENT_PRODUCT", "SELECT_PRODUCT"].includes(String(f.scope)) ||
      !Array.isArray(f.clauses) || f.clauses.length > 4 || !Array.isArray(f.products) || f.products.length > 10) throw invalid();
    const version = number(f.productVersionId), versionNo = number(f.versionNo);
    if (f.scope === "SELECT_PRODUCT") {
      if (v.claimId !== null || version !== null || versionNo !== null || f.clauses.length) throw invalid();
    } else if (!id(version) || !id(versionNo) || (f.scope === "CLAIM" ? !id(v.claimId) : v.claimId !== null)) throw invalid();
    const clauses = f.clauses.map(c => {
      if (!object(c) || !text(c.id, 80) || !text(c.title, 160) || !text(c.text, 1200) || !c.text.trim() ||
        !Number.isSafeInteger(c.startOffset) || (c.startOffset as number) < 0 || !Number.isSafeInteger(c.endOffset) ||
        (c.endOffset as number) - (c.startOffset as number) !== c.text.length || c.id !== `p${c.startOffset}-${c.endOffset}`) throw invalid();
      return {id: c.id, title: c.title, text: c.text, startOffset: c.startOffset as number, endOffset: c.endOffset as number};
    });
    if (new Set(clauses.map(c => c.id)).size !== clauses.length) throw invalid();
    const products = f.products.map(p => {
      if (!object(p) || !id(p.productId) || !id(p.productVersionId) || !id(p.versionNo) || !text(p.productName, 160)) throw invalid();
      return {productId: p.productId, productVersionId: p.productVersionId, productName: p.productName, versionNo: p.versionNo};
    });
    return { kind: "POLICY_TERMS", claimId: v.claimId as number | null, facts: {productVersionId: version, versionNo,
      productName: nullableText(f.productName, 160), scope: f.scope as PolicyEvidence["facts"]["scope"], clauses, products} };
  }
  if (v.kind === "CLAIM_LIST") {
    if (v.claimId !== null || !Array.isArray(f.claims) || f.claims.length > 10 || typeof f.hasMore !== "boolean") throw invalid();
    const claims = f.claims.map(claim), next = number(f.nextBeforeClaimId);
    if (new Set(claims.map(c => c.id)).size !== claims.length || (f.hasMore && !id(next))) throw invalid();
    return { kind: v.kind, claimId: null, facts: { claims, hasMore: f.hasMore, nextBeforeClaimId: next } };
  }
  if (!id(v.claimId)) throw invalid();
  const saved = claim(f.claim);
  if (saved.id !== v.claimId) throw invalid();
  if (v.kind === "CLAIM_PROGRESS") return { kind: v.kind, claimId: v.claimId, facts: { claim: saved,
    holdReason: nullableText(f.holdReason, 1000), eventType: nullableText(f.eventType, 64), reasonCode: nullableText(f.reasonCode, 64) } };
  if (v.kind === "CLAIM_DECISION") return { kind: v.kind, claimId: v.claimId, facts: { claim: saved,
    rejectionReason: nullableText(f.rejectionReason, 1000), approval: approval(f.approval) } };
  if (v.kind === "CLAIM_PAYMENT") {
    if (typeof f.paymentRecordExists !== "boolean") throw invalid();
    return { kind: v.kind, claimId: v.claimId, facts: { claim: saved, paymentRecordExists: f.paymentRecordExists,
      amount: number(f.amount), currency: nullableText(f.currency, 8), paymentStatus: nullableText(f.paymentStatus, 64),
      requestedAt: nullableInstant(f.requestedAt), paidAt: nullableInstant(f.paidAt) } };
  }
  throw invalid();
}
const tools = new Set(["findMyClaims", "getClaimProgress", "getClaimDecision", "getClaimPayment", "searchPolicyTerms"]);
function response(v: unknown): ConsultationResponse {
  if (!object(v) || !text(v.answer, 6000) || !v.answer.trim() || !instant(v.answeredAt) ||
      !Array.isArray(v.evidence) || v.evidence.length > 8 || !Array.isArray(v.toolsUsed) || v.toolsUsed.length > 8) throw invalid();
  return { answer: v.answer, answeredAt: v.answeredAt, evidence: v.evidence.map(evidence), toolsUsed: v.toolsUsed.map(t => {
    if (!object(t) || typeof t.name !== "string" || !tools.has(t.name) || (t.claimId !== null && !id(t.claimId)) || !text(t.outcome, 64)) throw invalid();
    return { name: t.name, claimId: t.claimId as number | null, outcome: t.outcome };
  }) };
}
async function request<T>(path: string, parse: (v: unknown) => T, init: RequestInit, signal?: AbortSignal): Promise<T> {
  const controller = new AbortController(), abort = () => controller.abort();
  if (signal?.aborted) controller.abort(); else signal?.addEventListener("abort", abort, { once: true });
  // 기본 서버 호출 예산(모델 최대 4회 × 15초)과 도구 조회 시간을 허용한다.
  const timer = globalThis.setTimeout(abort, path === "/messages" ? 75_000 : 15_000);
  try {
    const res = await fetch("/api/insurance/consultation" + path, { ...init, credentials: "same-origin", cache: "no-store",
      redirect: "error", headers: { Accept: "application/json", ...init.headers }, signal: controller.signal });
    // 인증 오류는 본문이 지연되더라도 즉시 처리한다. 오류 원문은 표시하지 않는다.
    if (res.status === 401 || res.status === 403) throw new InsuranceConsultationError(res.status === 401
      ? "보험 로그인이 만료됐어요. 다시 로그인해 주세요." : "상담 요청 권한을 확인하지 못했어요. 로그인 상태를 다시 확인해 주세요.", res.status);
    if (res.status !== 200) {
      let code: string | null = null;
      if (res.status === 503 && res.headers.get("Content-Type")?.toLowerCase().includes("application/json")) {
        const value: unknown = await res.json();
        if (object(value) && ["CONSULTATION_DISABLED", "CONSULTATION_UNAVAILABLE", "CONSULTATION_LIMIT_REACHED"].includes(String(value.code))) code = String(value.code);
      }
      throw new InsuranceConsultationError(code === "CONSULTATION_DISABLED" ? "AI 상담을 준비 중이에요. 잠시 후 다시 이용해 주세요." :
        res.status === 429 ? "상담 요청이 많아요. 잠시 후 다시 보내주세요." :
        res.status === 400 ? "질문을 2,000자 이내로 입력해 주세요." : "상담을 완료하지 못했어요. 잠시 후 다시 시도해 주세요.", res.status, code);
    }
    if (!res.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw invalid();
    const value: unknown = await res.json();
    if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
    return parse(value);
  } catch (error) {
    if (signal?.aborted || error instanceof InsuranceConsultationError) throw error;
    throw new InsuranceConsultationError(controller.signal.aborted ? "상담 응답 대기 시간이 길어졌어요. 잠시 후 다시 보내주세요." :
      "상담 서버에 연결하지 못했어요. 연결 상태를 확인해 주세요.");
  } finally { globalThis.clearTimeout(timer); signal?.removeEventListener("abort", abort); }
}
export function getConsultationAvailability(signal?: AbortSignal): Promise<ConsultationAvailability> {
  return request("/status", v => {
    if (!object(v) || typeof v.enabled !== "boolean" || typeof v.available !== "boolean" || (!v.enabled && v.available)) throw invalid();
    return { enabled: v.enabled, available: v.available };
  }, {}, signal);
}
export async function sendConsultationMessage(message: string, history: ConsultationTurn[], signal?: AbortSignal): Promise<ConsultationResponse> {
  if (!message.trim() || message.length > 2000 || history.length > 8 || history.some(t =>
    !["USER", "ASSISTANT"].includes(t.role) || !t.content.trim() || t.content.length > 2000)) {
    throw new InsuranceConsultationError("질문을 2,000자 이내로 입력해 주세요.", 400);
  }
  const headers = await getInsuranceCsrfHeaders(signal);
  return request("/messages", response, { method: "POST", headers: { ...headers, "Content-Type": "application/json" },
    body: JSON.stringify({ message: message.trim(), history }) }, signal);
}
