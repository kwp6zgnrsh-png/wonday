import type { InsuranceClaimsQuery } from "../hooks/useInsuranceClaims";
import { inProgressClaimCount, unknownClaimCount } from "../model/insuranceClaimPresentation";

export default function InsuranceClaimCount({ query }: { query: InsuranceClaimsQuery }) {
  if (query.status === "idle" || query.status === "loading") return <strong role="status">조회 중…</strong>;
  if (query.status === "error") return <strong role="alert">조회 실패 · 청구현황에서 재확인</strong>;
  const unknown = unknownClaimCount(query.data);
  return <strong>{inProgressClaimCount(query.data)}건{unknown > 0 && <small> · 상태 확인 {unknown}건</small>}</strong>;
}
