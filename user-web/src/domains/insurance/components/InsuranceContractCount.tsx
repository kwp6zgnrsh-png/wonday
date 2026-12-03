import { getInsuranceContracts } from "../api/insuranceContractApi";
import { useInsuranceContractQuery } from "../hooks/useInsuranceContractQuery";

// 홈 진입마다 현재 세션의 계약을 조회한다. 회원별 모의 계약이나 이전 조회 결과를 재사용하지 않는다.
export default function InsuranceContractCount({ onSessionExpired }: { onSessionExpired?: () => void }) {
  const query = useInsuranceContractQuery(getInsuranceContracts, onSessionExpired);
  if (query.status === "loading") return <strong role="status">조회 중…</strong>;
  if (query.status === "error") return <strong role="alert">조회 실패 · MY에서 재확인</strong>;
  return <strong>{query.data.length}건</strong>;
}
