import { useCallback } from "react";
import ClaimDocuments from "./ClaimDocuments";
import InsuranceClaimPayout from "./InsuranceClaimPayout";
import { getInsuranceClaim } from "../api/insuranceClaimApi";
import { claimSource, claimTone, claimWorkGroup } from "../model/insuranceClaimPresentation";
import type { ClaimTone } from "../model/insuranceClaimPresentation";
import { contractTime } from "../model/insuranceContractPresentation";
import { useInsuranceContractQuery } from "../hooks/useInsuranceContractQuery";

const reasons: Record<string, string> = { WEATHER: "기상", FARM_CIRCUMSTANCES: "농장 사정", OTHER: "기타" };
// 심사 결과 카드 문구. 상태 판정은 서버 청구 상태만 사용한다.
const results: Record<ClaimTone, { title: string; body: string }> = {
  progress: { title: "심사하고 있어요", body: "근무 약정과 기상 자료를 확인하고 있어요. 결과가 나오면 알려 드릴게요." },
  hold: { title: "심사가 잠시 보류됐어요", body: "추가 확인이 끝나면 심사를 이어서 진행해요." },
  approved: { title: "승인됐어요", body: "보험금 지급을 준비하고 있어요." },
  paid: { title: "보험금이 지급됐어요", body: "지급 내역에서 금액과 시각을 확인해 주세요." },
  rejected: { title: "반려됐어요", body: "반려 사유를 확인하고, 필요하면 서류를 추가로 등록해 주세요." },
  unknown: { title: "상태를 확인하고 있어요", body: "잠시 후 다시 조회해 주세요." },
};
const icons: Record<ClaimTone, string> = {
  progress: "M12 7v5l3 2", hold: "M10 9v6M14 9v6", approved: "m8 12 3 3 5-6", paid: "m8 12 3 3 5-6", rejected: "m9 9 6 6M15 9l-6 6", unknown: "M12 8v5M12 16h.01",
};
function Steps({ tone, openedAt, updatedAt }: { tone: ClaimTone; openedAt: string; updatedAt: string }) {
  const decided = tone === "approved" || tone === "paid" || tone === "rejected";
  const steps = [
    { label: "접수", detail: contractTime(openedAt).replace(/ \(GMT\+9\)$/, ""), state: "done" },
    { label: "심사", detail: decided ? "완료" : tone === "hold" ? "보류 중" : "진행 중", state: decided ? "done" : tone === "hold" ? "hold" : "current" },
    tone === "rejected" ? { label: "반려", detail: contractTime(updatedAt).replace(/ \(GMT\+9\)$/, ""), state: "rejected" }
      : { label: "지급", detail: tone === "paid" ? "완료" : tone === "approved" ? "준비 중" : "심사 후 진행", state: tone === "paid" ? "done" : tone === "approved" ? "current" : "todo" },
  ];
  return <ol className="claim-steps" aria-label="보상 진행 단계">{steps.map(step => <li key={step.label} className={`is-${step.state}`}>
    <span className="claim-step-dot" aria-hidden="true" /><strong>{step.label}</strong><small>{step.detail}</small></li>)}</ol>;
}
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
  if (reasonOnly) return <section className="claim-record-detail claim-reason is-compact" aria-label={`보상 ${claim.id} 반려 사유`}>
    <h4>반려 사유</h4>
    <p>{claim.status === "REJECTED" ? query.data.rejectionReason?.trim() || "등록된 반려 사유가 없어요." : "청구 상태가 변경됐어요. 목록을 새로고침해 주세요."}</p>
  </section>;
  const tone = claimTone(claim.status);
  return <section className={`claim-record-detail tone-${tone}`} aria-label={`보상 ${claim.id} 상세`}>
    <section className="claim-result" aria-label="승인·반려 여부 확인">
      <span className="claim-result-icon" aria-hidden="true"><svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
        {tone === "progress" && <circle cx="12" cy="12" r="8" />}<path d={icons[tone]} /></svg></span>
      <div><small>심사 결과</small><strong>{results[tone].title}</strong><p>{results[tone].body}</p></div>
    </section>
    {claim.status === "REJECTED" && <section className="claim-reason" aria-label="반려 사유"><h4>반려 사유</h4>
      <p>{query.data.rejectionReason?.trim() || "등록된 사유가 없어요."}</p></section>}
    <Steps tone={tone} openedAt={claim.openedAt} updatedAt={claim.updatedAt} />
    {(claim.status === "APPROVED" || claim.status === "PAID") && <InsuranceClaimPayout key={claim.id} claimId={claim.id} onSessionCheck={onSessionCheck} />}
    <ClaimDocuments claimId={claim.id} title="필요 서류 등록" />
    <section className="claim-info"><h4>접수 정보</h4>
    <dl><dt>접수 번호</dt><dd>{claim.id}</dd><dt>계약 번호</dt><dd>{claim.contractId}</dd>
      <dt>접수 경로</dt><dd>{claimSource(claim.openedVia)}</dd><dt>접수 시각</dt><dd>{contractTime(claim.openedAt)}</dd>
      <dt>최근 변경</dt><dd>{contractTime(claim.updatedAt)}</dd></dl></section>
    <section className="claim-info"><h4>접수 당시 근무 약정</h4>
    <dl><dt>근무 번호</dt><dd>{work.assignmentId}</dd><dt>약정 근무일</dt><dd>{work.agreedWorkDate}</dd>
      <dt>약정 시작</dt><dd>{contractTime(work.agreedStartAt)}</dd><dt>약정 종료</dt><dd>{contractTime(work.agreedEndAt)}</dd>
      <dt>근무지</dt><dd>{work.agreedWorkLocation}</dd><dt>작업군</dt><dd>{claimWorkGroup(work.agreedWorkGroupId)}</dd>
      <dt>작물 코드</dt><dd>{work.agreedCropCode}</dd>{work.agreedWorkTypeCode!==null&&<><dt>기존 작업 코드</dt><dd>{work.agreedWorkTypeCode}</dd></>}
      <dt>약정 일급</dt><dd>{work.agreedDailyWage.toLocaleString("ko-KR")}원</dd></dl></section>
    <section className="claim-info"><h4>접수 근거</h4>
    <dl><dt>변경 유형</dt><dd>{source.changeType === "CANCELLED" ? "근무 취소" : source.changeType}</dd>
      <dt>취소 사유</dt><dd>{Object.hasOwn(reasons, source.reasonCode) ? reasons[source.reasonCode] : source.reasonCode}</dd>
      <dt>상세 사유</dt><dd>{source.reasonDetail?.trim() || "등록된 상세 사유 없음"}</dd>
      <dt>취소 시각</dt><dd>{contractTime(source.occurredAt)}</dd></dl></section>
    <section className="claim-info"><h4>선정 관측소</h4>
    {station ? <dl><dt>관측소</dt><dd>{station.name} ({station.stationCode})</dd>
      {station.address && <><dt>주소</dt><dd>{station.address}</dd></>}
      <dt>근무지와 거리</dt><dd>{(station.distanceMeters / 1000).toLocaleString("ko-KR", { maximumFractionDigits: 2 })}km</dd>
      <dt>선정 시각</dt><dd>{contractTime(station.selectedAt)}</dd></dl> : <p role="status" className="claim-info-empty">관측소 선정 결과 확인 대기</p>}</section>
    <button className="text-button claim-detail-refresh" onClick={query.refresh}>보상 상세 다시 조회</button>
  </section>;
}
