import { CLAIM } from "./fixtures.mjs";
export function dashboardFixture(days = 7) {
  const toDate = "2026-12-01";
  const from = Date.parse(toDate) - (days - 1) * 86_400_000;
  return { generatedAt: "2026-12-01T12:00:00+09:00", timezone: "GMT+9", days, fromDate: new Date(from).toISOString().slice(0, 10), toDate,
    customerCount: 22, contracts: { total: 7, byStatus: [{ status: "ACTIVE", count: 5 }, { status: "EXPIRED", count: 1 }, { status: "PENDING", count: 1 }] },
    claims: { total: 1, byStatus: [{ status: "REVIEWING", count: 1 }] },
    dailyClaims: Array.from({ length: days }, (_, i) => { const date = new Date(from + i * 86_400_000).toISOString().slice(0, 10); return { date, count: date === "2026-11-30" ? 1 : 0 }; }),
    recentClaims: [CLAIM] };
}
