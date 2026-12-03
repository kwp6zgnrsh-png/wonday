import { useCallback } from "react";
import ClaimDocuments from "./ClaimDocuments";
import { getInsuranceClaim } from "../api/insuranceClaimApi";
import { claimSource, claimStatus, claimWorkGroup } from "../model/insuranceClaimPresentation";
import { contractTime } from "../model/insuranceContractPresentation";
import { useInsuranceContractQuery } from "../hooks/useInsuranceContractQuery";

const reasons: Record<string, string> = { WEATHER: "기상", FARM_CIRCUMSTANCES: "농장 사정", OTHER: "기타" };
export default function InsuranceClaimDetail({ claimId, onSessionCheck, onRefreshList, reasonOnly = false }: {
  claimId: number; onSessionCheck: () => void; onRefreshList: () => void; reasonOnly?: boolean;
}) {
  const load = useCallback((signal: AbortSignal) => getInsuranceClaim(claimId, signal), [claimId]);
  const query = useInsuranceContractQuery(load);
  if (query.status === "loading") return <div className="claim-record-detail"><p role="status">보상 상세를 불러오는 중이에요.</p></div>;
  if (query.status === "error") return <div className="claim-record-detail">
    <p role="alert">{query.error}</p><button className="secondary" onClick={query.refresh}>보상 상세 다시 조회</button>
    <button className="text-button" onClick={onRefreshList}>보상 목록 다시 조회</button>
    <button className="text-button" onClick={onSessionCheck}>보험 로그인 다시 확인</button>
  </div>;
  const { claim, intakeSource: source, work, weatherStation: station } = query.data;
  if (reasonOnly) return <section className="claim-record-detail claim-decision is-rejected" aria-label={`보상 ${claim.id} 반려 사유`}>
    <h4>반려 사유</h4>
    <p>{claim.status === "REJECTED" ? query.data.rejectionReason?.trim() || "등록된 반려 사유가 없어요." : "청구 상태가 변경됐어요. 목록을 새로고침해 주세요."}</p>
  </section>;
  return <section className="claim-record-detail" aria-label={`보상 ${claim.id} 상세`}>
    <h3>{claimStatus(claim.status)}</h3>
    <section className={`claim-decision ${claim.status === "REJECTED" ? "is-rejected" : ""}`} aria-label="승인·반려 여부 확인">
      <h4>심사 결과 확인</h4>
      <strong>{claim.status === "REJECTED" ? "반려" : claim.status === "APPROVED" ? "승인 · 지급 대기" : claim.status === "PAID" ? "승인 · 지급 완료" : "승인·반려 결과 확인 대기"}</strong>
      {claim.status === "REJECTED" && <p>반려 사유: {query.data.rejectionReason || "등록된 사유가 없어요."}</p>}
    </section>
    <ClaimDocuments claimId={claim.id} title="필요 서류 등록" />
    <dl><dt>접수 번호</dt><dd>{claim.id}</dd><dt>계약 번호</dt><dd>{claim.contractId}</dd>
      <dt>접수 경로</dt><dd>{claimSource(claim.openedVia)}</dd><dt>접수 시각</dt><dd>{contractTime(claim.openedAt)}</dd>
      <dt>최근 변경</dt><dd>{contractTime(claim.updatedAt)}</dd></dl>
    <h4>접수 당시 근무 약정</h4>
    <dl><dt>근무 번호</dt><dd>{work.assignmentId}</dd><dt>약정 근무일</dt><dd>{work.agreedWorkDate}</dd>
      <dt>약정 시작</dt><dd>{contractTime(work.agreedStartAt)}</dd><dt>약정 종료</dt><dd>{contractTime(work.agreedEndAt)}</dd>
      <dt>근무지</dt><dd>{work.agreedWorkLocation}</dd><dt>작업군</dt><dd>{claimWorkGroup(work.agreedWorkGroupId)}</dd>
      <dt>작물 코드</dt><dd>{work.agreedCropCode}</dd>{work.agreedWorkTypeCode!==null&&<><dt>기존 작업 코드</dt><dd>{work.agreedWorkTypeCode}</dd></>}
      <dt>약정 일급</dt><dd>{work.agreedDailyWage.toLocaleString("ko-KR")}원</dd></dl>
    <h4>접수 근거</h4>
    <dl><dt>변경 유형</dt><dd>{source.changeType === "CANCELLED" ? "근무 취소" : source.changeType}</dd>
      <dt>취소 사유</dt><dd>{Object.hasOwn(reasons, source.reasonCode) ? reasons[source.reasonCode] : source.reasonCode}</dd>
      <dt>상세 사유</dt><dd>{source.reasonDetail?.trim() || "등록된 상세 사유 없음"}</dd>
      <dt>취소 시각</dt><dd>{contractTime(source.occurredAt)}</dd></dl>
    <h4>선정 관측소</h4>
    {station ? <dl><dt>관측소</dt><dd>{station.name} ({station.stationCode})</dd>
      {station.address && <><dt>주소</dt><dd>{station.address}</dd></>}
      <dt>근무지와 거리</dt><dd>{(station.distanceMeters / 1000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}km</dd>
      <dt>선정 시각</dt><dd>{contractTime(station.selectedAt)}</dd></dl> : <p role="status">관측소 선정 결과 확인 대기</p>}
    <p className="fine">위험지수와 지급액은 결과 확인 대기 중이에요.</p>
    <button className="text-button" onClick={query.refresh}>보상 상세 다시 조회</button>
  </section>;
}
