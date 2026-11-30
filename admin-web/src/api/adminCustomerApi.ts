import { AdminApiError, adminRequest } from "./adminApi";
import { getAdminClaims } from "./adminClaimApi";
import type { CursorPage } from "./adminClaimApi";

export type Customer = { id: number; name: string; nationalityType: "DOMESTIC" | "FOREIGN" | null; phoneMasked: string | null };
export type CustomerDetail = { customer: Customer; platformLink: { linked: boolean; consentRequired: boolean; consentVersion: string | null; consentedAt: string | null } };
export type CustomerContract = { id: number; memberId: number; productVersionId: number; productName: string; productVersionNo: number;
  status: string; acceptedAt: string; coverageFrom: string; coverageTo: string };
export type CustomerFilters = { name: string; memberId: string; limit: number };
const messages = { INVALID_CUSTOMER_QUERY: "이름·회원 ID·표시 개수를 확인해 주세요.", INVALID_CUSTOMER_ID: "고객 번호를 확인해 주세요.",
  CUSTOMER_NOT_FOUND: "고객을 찾을 수 없어요. 목록을 다시 확인해 주세요.", NOT_FOUND: "고객을 찾을 수 없어요. 목록을 다시 확인해 주세요." };
const invalid = () => new AdminApiError("응답 내용을 확인하지 못했어요. 다시 조회해 주세요.");
type Check = (value: unknown) => boolean;
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const id = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const text = (value: unknown) => typeof value === "string" && !!value.trim();
const time = (value: unknown) => typeof value === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const nullable = (check: Check): Check => value => value === null || check(value);
function pick<T>(value: unknown, fields: { [K in keyof T]: Check }): T {
  if (!object(value)) throw invalid();
  const result: Record<string, unknown> = {};
  for (const [key, check] of Object.entries<Check>(fields)) { if (!check(value[key])) throw invalid(); result[key] = value[key]; }
  return result as T;
}
function customer(value: unknown): Customer {
  return pick<Customer>(value, { id, name: text, nationalityType: value => value === null || value === "DOMESTIC" || value === "FOREIGN",
    phoneMasked: nullable(value => typeof value === "string" && /^\*{3}-\*{4}-\d{4}$/.test(value)) });
}
function contract(value: unknown, memberId: number): CustomerContract {
  const result = pick<CustomerContract>(value, { id, memberId: id, productVersionId: id, productName: text, productVersionNo: id,
    status: text, acceptedAt: time, coverageFrom: time, coverageTo: time });
  if (result.memberId !== memberId || Date.parse(result.coverageTo) <= Date.parse(result.coverageFrom)) throw invalid();
  return result;
}
function page<T extends { id: number }>(value: unknown, parse: (value: unknown) => T, limit: number, beforeId?: number): CursorPage<T> {
  if (!object(value) || !Array.isArray(value.items) || value.items.length > limit || typeof value.hasMore !== "boolean") throw invalid();
  const items = value.items.map(parse);
  if (items.some((item, i) => i > 0 && item.id >= items[i - 1].id || beforeId !== undefined && item.id >= beforeId)) throw invalid();
  if (value.hasMore ? !items.length || value.nextBeforeId !== items.at(-1)?.id : value.nextBeforeId !== null) throw invalid();
  return { items, hasMore: value.hasMore, nextBeforeId: value.nextBeforeId as number | null };
}
function requireId(value: number) { if (!id(value)) throw new AdminApiError(messages.INVALID_CUSTOMER_ID, 400, "INVALID_CUSTOMER_ID"); }
function query(limit: number, beforeId?: number) {
  if (!Number.isInteger(limit) || limit < 1 || limit > 100 || beforeId !== undefined && !id(beforeId)) throw new AdminApiError(messages.INVALID_CUSTOMER_QUERY, 400, "INVALID_CUSTOMER_QUERY");
  const result = new URLSearchParams({ limit: String(limit) }); if (beforeId !== undefined) result.set("beforeId", String(beforeId)); return result;
}
export function validateCustomerFilters(filters: CustomerFilters) {
  query(filters.limit);
  if (filters.name.length > 100 || /\p{Cc}/u.test(filters.name) || filters.memberId && (!/^[1-9]\d*$/.test(filters.memberId) || !id(Number(filters.memberId))))
    throw new AdminApiError(messages.INVALID_CUSTOMER_QUERY, 400, "INVALID_CUSTOMER_QUERY");
}
export async function getAdminCustomers(filters: CustomerFilters, beforeId?: number, signal?: AbortSignal) {
  validateCustomerFilters(filters); const params = query(filters.limit, beforeId);
  if (filters.name) params.set("name", filters.name); if (filters.memberId) params.set("memberId", filters.memberId);
  return adminRequest("admin/customers?" + params, value => page(value, customer, filters.limit, beforeId), signal, messages);
}
export async function getAdminCustomer(memberId: number, signal?: AbortSignal) {
  requireId(memberId);
  return adminRequest("admin/customers/" + memberId, (value): CustomerDetail => {
    if (!object(value)) throw invalid(); const profile = customer(value.customer);
    const link = pick<CustomerDetail["platformLink"]>(value.platformLink, { linked: value => typeof value === "boolean", consentRequired: value => typeof value === "boolean",
      consentVersion: nullable(text), consentedAt: nullable(time) });
    if (profile.id !== memberId || (link.linked ? link.consentVersion === null || link.consentedAt === null : !link.consentRequired || link.consentVersion !== null || link.consentedAt !== null)) throw invalid();
    return { customer: profile, platformLink: link };
  }, signal, messages);
}
export async function getAdminCustomerContracts(memberId: number, beforeId?: number, signal?: AbortSignal) {
  requireId(memberId); const params = query(20, beforeId);
  return adminRequest(`admin/customers/${memberId}/contracts?${params}`, value => page(value, item => contract(item, memberId), 20, beforeId), signal, messages);
}
export async function getAdminCustomerClaims(memberId: number, beforeId?: number, signal?: AbortSignal) {
  requireId(memberId);
  const result = await getAdminClaims({ status: "", memberId: String(memberId), limit: 20 }, beforeId, signal);
  if (result.items.some(claim => claim.memberId !== memberId)) throw invalid();
  return result;
}
