import type { InsuranceClaim } from "../api/insuranceClaimApi";

const labels: Record<string, string> = { REVIEWING: "심사 중", ON_HOLD: "심사 보류", APPROVED: "승인 · 지급 대기", PAID: "지급 완료", REJECTED: "미지급" };
export function claimStatus(status: string) { return Object.hasOwn(labels, status) ? labels[status] : `상태 확인 필요 (${status})`; }
export function claimGroup(status: string) {
  if (["REVIEWING", "ON_HOLD", "APPROVED"].includes(status)) return "진행 중";
  if (status === "PAID") return "지급 완료";
  if (status === "REJECTED") return "미지급";
  return "상태 확인 필요";
}
export const claimFilters = ["전체", "진행 중", "지급 완료", "미지급"] as const;
export const inProgressClaimCount = (claims: readonly InsuranceClaim[]) => claims.filter(claim => claimGroup(claim.status) === "진행 중").length;
export const unknownClaimCount = (claims: readonly InsuranceClaim[]) => claims.filter(claim => claimGroup(claim.status) === "상태 확인 필요").length;
export const claimSource = (source: string) => source === "AUTO" ? "자동 접수" : source === "MANUAL" ? "수동 접수" : "접수 경로 확인 필요";
const groups: Record<string, string> = {
  OPEN_FIELD_HARVEST: "노지 수확", OPEN_FIELD_TRANSPLANTING: "노지 정식", OPEN_FIELD_PESTICIDE_SPRAYING: "노지 농약 살포",
  FACILITY_HARVEST: "시설 수확", FACILITY_TRANSPLANTING: "시설 정식", FACILITY_PESTICIDE_SPRAYING: "시설 농약 살포",
};
export const claimWorkGroup = (group: string | null) => group && Object.hasOwn(groups, group) ? groups[group] : "작업군 확인 필요";

// 청구 화면 색 구분. 상태 문구는 claimStatus가 정하고, 여기서는 표시 톤만 고른다.
export type ClaimTone = "progress" | "hold" | "approved" | "paid" | "rejected" | "unknown";
export function claimTone(status: string): ClaimTone {
  return status === "REVIEWING" ? "progress" : status === "ON_HOLD" ? "hold" : status === "APPROVED" ? "approved"
    : status === "PAID" ? "paid" : status === "REJECTED" ? "rejected" : "unknown";
}
