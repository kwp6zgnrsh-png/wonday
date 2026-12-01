import { AdminApiError, adminRequest } from "./adminApi";
import { parseClaimSummary } from "./adminClaimApi";
import type { ClaimSummary } from "./adminClaimApi";

export type StatusCount = { status: string; count: number };
export type DashboardCounts = { total: number; byStatus: StatusCount[] };
export type Dashboard = { generatedAt: string; timezone: "GMT+9"; days: number; fromDate: string; toDate: string; customerCount: number;
  contracts: DashboardCounts; claims: DashboardCounts; dailyClaims: { date: string; count: number }[]; recentClaims: ClaimSummary[] };
const invalid = () => new AdminApiError("집계 응답을 확인하지 못했어요. 다시 조회해 주세요.");
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === "object" && !Array.isArray(value);
const count = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) >= 0;
const date = (value: unknown): value is string => typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value) && Number.isFinite(Date.parse(value)) && new Date(value).toISOString().slice(0, 10) === value;
const time = (value: unknown): value is string => typeof value === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));
const shiftDate = (value: string, days: number) => new Date(Date.parse(value) + days * 86_400_000).toISOString().slice(0, 10);
function counts(value: unknown): DashboardCounts {
  if (!object(value) || !count(value.total) || !Array.isArray(value.byStatus)) throw invalid();
  const byStatus = value.byStatus.map(row => {
    if (!object(row) || typeof row.status !== "string" || !row.status.trim() || !count(row.count)) throw invalid();
    return { status: row.status, count: row.count };
  });
  if (new Set(byStatus.map(row => row.status)).size !== byStatus.length || byStatus.reduce((sum, row) => sum + row.count, 0) !== value.total) throw invalid();
  return { total: value.total, byStatus };
}
function parse(value: unknown, days: number): Dashboard {
  if (!object(value) || !time(value.generatedAt) || value.timezone !== "GMT+9" || value.days !== days || !date(value.fromDate) || !date(value.toDate) || !count(value.customerCount) || !Array.isArray(value.dailyClaims) || !Array.isArray(value.recentClaims)) throw invalid();
  const contracts = counts(value.contracts), claims = counts(value.claims);
  const today = new Date(Date.parse(value.generatedAt) + 9 * 3_600_000).toISOString().slice(0, 10);
  if (value.toDate !== today || value.fromDate !== shiftDate(today, 1 - days) || value.dailyClaims.length !== days) throw invalid();
  const from = value.fromDate;
  const dailyClaims = value.dailyClaims.map((row, i) => {
    if (!object(row) || row.date !== shiftDate(from, i) || !count(row.count)) throw invalid();
    return { date: row.date as string, count: row.count };
  });
  const recentClaims = value.recentClaims.map(parseClaimSummary);
  if (recentClaims.length !== Math.min(10, claims.total) || recentClaims.some((row, i) => i > 0 && row.id >= recentClaims[i - 1].id) ||
    dailyClaims.reduce((sum, row) => sum + row.count, 0) > claims.total) throw invalid();
  return { generatedAt: value.generatedAt, timezone: "GMT+9", days, fromDate: from, toDate: today, customerCount: value.customerCount, contracts, claims, dailyClaims, recentClaims };
}
export async function getAdminDashboard(days: number, signal?: AbortSignal) {
  if (days !== 7 && days !== 14) throw new AdminApiError("조회 기간은 7일 또는 14일로 선택해 주세요.", 400, "INVALID_DASHBOARD_QUERY");
  return adminRequest("admin/dashboard?days=" + days, value => parse(value, days), signal, { INVALID_DASHBOARD_QUERY: "조회 기간은 7일 또는 14일로 선택해 주세요." });
}
