import { AdminApiError, adminRequest } from "./adminApi";
import { getAdminClaims } from "./adminClaimApi";
import type { CursorPage } from "./adminClaimApi";

export type AdminContract = { id: number; memberId: number; memberName: string; productVersionId: number; productCode: string;
  productName: string; productVersionNo: number; status: string; acceptedAt: string; coverageFrom: string; coverageTo: string };
export type AdminContractDetail = { contract: AdminContract; termsText: string };
export type ContractFilters = { name: string; memberId: string; contractId: string; status: string; limit: number };
const messages = { INVALID_CONTRACT_QUERY: "이름·회원 ID·계약 ID·상태·표시 개수를 확인해 주세요.", INVALID_CONTRACT_ID: "계약 번호를 확인해 주세요.",
  CONTRACT_NOT_FOUND: "계약을 찾을 수 없어요. 목록을 다시 확인해 주세요.", NOT_FOUND: "계약을 찾을 수 없어요. 목록을 다시 확인해 주세요." };
const invalid = () => new AdminApiError("응답 내용을 확인하지 못했어요. 다시 조회해 주세요.");
type Check = (value: unknown) => boolean;
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const text = (value: unknown) => typeof value === "string" && !!value.trim();
const time = (value: unknown) => typeof value === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
function contract(value: unknown): AdminContract {
  if (!object(value)) throw invalid();
  const fields: { [K in keyof AdminContract]: Check } = { id, memberId: id, memberName: text, productVersionId: id, productCode: text,
    productName: text, productVersionNo: id, status: text, acceptedAt: time, coverageFrom: time, coverageTo: time };
  const result: Record<string, unknown> = {};
  for (const [key, check] of Object.entries<Check>(fields)) { if (!check(value[key])) throw invalid(); result[key] = value[key]; }
  const parsed = result as AdminContract;
  if (Date.parse(parsed.coverageTo) <= Date.parse(parsed.coverageFrom)) throw invalid();
  return parsed;
}
function page(value: unknown, limit: number, beforeId?: number): CursorPage<AdminContract> {
  if (!object(value) || !Array.isArray(value.items) || value.items.length > limit || typeof value.hasMore !== "boolean") throw invalid();
  const items = value.items.map(contract);
  if (items.some((item, i) => i > 0 && item.id >= items[i - 1].id || beforeId !== undefined && item.id >= beforeId)) throw invalid();
  if (value.hasMore ? !items.length || value.nextBeforeId !== items.at(-1)?.id : value.nextBeforeId !== null) throw invalid();
  return { items, hasMore: value.hasMore, nextBeforeId: value.nextBeforeId as number | null };
}
function requireId(value: number) { if (!id(value)) throw new AdminApiError(messages.INVALID_CONTRACT_ID, 400, "INVALID_CONTRACT_ID"); }
export function validateContractFilters(filters: ContractFilters) {
  if (filters.name.length > 100 || /\p{Cc}/u.test(filters.name) || !Number.isInteger(filters.limit) || filters.limit < 1 || filters.limit > 100 ||
    filters.status && !/^[A-Z][A-Z0-9_]{0,31}$/.test(filters.status) ||
    [filters.memberId, filters.contractId].some(value => value && (!/^[1-9]\d*$/.test(value) || !id(Number(value)))))
    throw new AdminApiError(messages.INVALID_CONTRACT_QUERY, 400, "INVALID_CONTRACT_QUERY");
}
export async function getAdminContracts(filters: ContractFilters, beforeId?: number, signal?: AbortSignal) {
  validateContractFilters(filters);
  if (beforeId !== undefined && !id(beforeId)) throw new AdminApiError(messages.INVALID_CONTRACT_QUERY, 400, "INVALID_CONTRACT_QUERY");
  const query = new URLSearchParams({ limit: String(filters.limit) }); if (beforeId !== undefined) query.set("beforeId", String(beforeId));
  for (const key of ["name", "memberId", "contractId", "status"] as const) if (filters[key]) query.set(key, filters[key]);
  return adminRequest("admin/contracts?" + query, value => page(value, filters.limit, beforeId), signal, messages);
}
export async function getAdminContract(contractId: number, signal?: AbortSignal) {
  requireId(contractId);
  return adminRequest("admin/contracts/" + contractId, (value): AdminContractDetail => {
    if (!object(value) || typeof value.termsText !== "string") throw invalid(); const parsed = contract(value.contract);
    if (parsed.id !== contractId) throw invalid();
    return { contract: parsed, termsText: value.termsText };
  }, signal, messages);
}
export async function getAdminContractClaims(contractId: number, memberId: number, beforeId?: number, signal?: AbortSignal) {
  requireId(contractId); requireId(memberId);
  // 고객이 같아도 다른 계약의 접수가 섞이지 않게 서버 필터와 응답 연결 ID를 함께 검사한다.
  const result = await getAdminClaims({ status: "", memberId: String(memberId), contractId: String(contractId), limit: 20 }, beforeId, signal);
  if (result.items.some(claim => claim.contractId !== contractId || claim.memberId !== memberId)) throw invalid();
  return result;
}
