import ContractSort from "../components/ContractSort";
import type { ReactNode } from "react";
import { useEffect, useRef, useState } from "react";
import {
  Badge,
  DetailHeader,
  Empty,
  Facts,
  Notice,
  Search,
  SectionHead,
} from "../components/ui";
import Icon from "../components/Icon";
import { calculatedScore, reviewBlockedMessage, unpayableAmountLabel } from "../demo/workflow";
import ReviewProgress from "../components/ReviewProgress";
import { groupLabel } from "../lib/claimPresentation";
import PayoutStatus from "../components/PayoutStatus";
import type { PayoutState } from "../hooks/useClaimPayout";
import type { AssessmentState } from "../hooks/useClaimAssessment";
import { preparationLabels, reasonLabels } from "../demo/fixtures";
import { canApprove, canAnalyze, rejectionHistory, stageLabels, receiptNumber } from "../demo/workflow";
import type { CaseAction, ReviewCase } from "../demo/workflow";
import type { AdminContract } from "../api/adminContractApi";
import type { Customer, CustomerDetail, CustomerContract } from "../api/adminCustomerApi";
import type { Page } from "../demo/types";
import {
  dateTime,
  money,
  timeFormatter,
} from "../lib/presentation";

type Navigate = (page: Page, id?: number) => void;
type Props = {
  cases: ReviewCase[];
  detailMessage?: ReactNode;
  contracts?: AdminContract[];
  profiles?: Customer[];
  profile?: CustomerDetail;
  customerContracts?: CustomerContract[];
  selected: number | null;
  navigate: Navigate;
};
export function CaseBadge({ item }: { item: ReviewCase }) {
  const status = stageLabels[item.stage];
  return <Badge tone={status.tone}>{item.stage === "UNKNOWN" ? `상태 확인 필요 (${item.serverStatus})` : status.label}</Badge>;
}

export function Customers({ cases, selected, navigate, profiles, profile, customerContracts }: Props) {
  const [query, setQuery] = useState("");
  const customers = profiles ? profiles.map(person => ({ memberId: person.id, memberName: person.name })) : Array.from(new Map(cases.map(item => [item.claim.memberId,item.claim])).values());
  const shown = customers.filter((customer) =>
    `${customer.memberName} ${customer.memberId}`.includes(query.trim()),
  );
  const customer = profile ? {memberId:profile.customer.id,memberName:profile.customer.name} : customers.find((item) => item.memberId === selected);
  const related = cases.filter((item) => item.claim.memberId === selected);
  return (
    <div className={`workflow-layout ${selected ? "detail-view" : ""}`}>
      {!selected && (
        <section className="panel">
          <SectionHead
            title="고객 목록"
            description="고객별 계약·보상 진행 상황을 함께 확인하세요."
          />
          <div className="table-toolbar">
            <Search
              label="고객 검색"
              value={query}
              onChange={setQuery}
              placeholder="고객 이름 또는 회원 ID"
            />
          </div>
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>고객</th>
                  <th>진행 상태</th>
                  <th>계약</th>
                  <th>보상 접수</th>
                  <th>지급 누계</th>
                </tr>
              </thead>
              <tbody>
                {shown.map((person) => {
                  const records = cases.filter(
                    (item) => item.claim.memberId === person.memberId,
                  );
                  return (
                    <tr
                      key={person.memberId}
                      className={
                        selected === person.memberId ? "selected-row" : ""
                      }
                    >
                      <td>
                        <button
                          className="table-link customer-identity-link"
                          onClick={() => navigate("customers", person.memberId)}
                        >
                          <span className="customer-initial">{person.memberName[0]}</span>
                          <span><strong>{person.memberName}</strong><small>회원 #{person.memberId}</small></span>
                        </button>
                      </td>
                      <td>{records.length ? <CaseBadge item={records.find(item => item.stage === "APPROVED") ?? records[0]} /> : "상세에서 확인"}</td>
                      <td>상세에서 확인</td><td>상세에서 확인</td><td title="전체 지급 누계 집계 API가 없어 표시하지 않아요.">미집계</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          {!shown.length && <Empty />}
          <div className="table-footer">고객 {shown.length}명</div>
        </section>
      )}
      {selected &&
        (customer ? (
          <aside className="panel detail-panel customer-detail-panel">
            <DetailHeader
              title={`${customer.memberName} 고객`}
              eyebrow={`고객 #${customer.memberId}`}
              onClose={() => navigate("customers")}
            />
            <div className="detail-content customer-detail-columns">
              <section className="customer-detail-column">
              <h3>고객별 업무 현황</h3>
              <Facts
                items={[
                  ["회원 ID", `#${customer.memberId}`],
                  [
                    "진행 중인 접수",
                    `${related.filter((item) => ["REVIEWING", "APPROVED"].includes(item.stage)).length}건`,
                  ],
                  [
                    "지급 완료 접수 (조회 범위)",
                    `${related.filter((item) => item.stage === "PAID").length}건`,
                  ],
                ]}
              />
              </section>
              <section className="customer-detail-column">
              <h3>가입 계약</h3>
              {(customerContracts ?? []).map((contract) => (
                <button
                  className="customer-record"
                  key={contract.id}
                  onClick={() => navigate("contracts", contract.id)}
                >
                  <strong>{contract.productName}</strong>
                  <small>계약 #{contract.id} · {contract.status}</small>
                </button>
              ))}
              </section>
              <section className="customer-detail-column">
              <h3>보상 접수·지급 이력</h3>
              {related.map((item) => (
                <div className="customer-record" key={item.claim.id}>
                  <button
                    className="text-button"
                    onClick={() => navigate("claims", item.claim.id)}
                  >
                    접수 #{receiptNumber(item)} 심사 상세{" "}
                  </button>
                  <CaseBadge item={item} />
                  <small>
                    {item.claim.workDate} · {reasonLabels[item.claim.reason]}
                  </small>
                  {item.stage === "PAID" && (
                    <>
                      <strong>
                        {item.serverRecord ? `승인 금액 ${item.assessment ? money(item.assessment.amount) : "미확인"} · 지급 완료` : `${item.assessment ? money(item.assessment.amount) : "확인 대기"} · 모의 지급`}
                      </strong>
                      <small>{item.paidAt ? dateTime(item.paidAt) : "실제 지급 금액·시각은 접수 상세에서 확인"}</small>
                    </>
                  )}
                </div>
              ))}
              </section>
            </div>
          </aside>
        ) : (
          <Missing close={() => navigate("customers")} />
        ))}
    </div>
  );
}

function rejectionReason(item: ReviewCase) {
  return item.history.findLast(event => event.action === "반려" || event.action === "REJECT")?.reason.trim() || "등록된 반려 사유가 없습니다.";
}

export function Contracts({ cases, contracts = [], selected, navigate, errors = {} }: Props & { errors?: Record<number, string> }) {
  const [query, setQuery] = useState(() => new URLSearchParams(window.location.search).get("contractSearch") ?? "");
  const [sort, setSort] = useState("contract");
  const highlightedRow = useRef<HTMLTableRowElement>(null);
  const selectedLoaded = contracts.some(contract=>contract.id===selected);
  useEffect(() => { if(selected !== null) highlightedRow.current?.scrollIntoView({block:"center",inline:"nearest"}); }, [selected, selectedLoaded]);
  const rows = contracts.flatMap<{contract: AdminContract; item: ReviewCase | null}>(contract => {
    const related = cases.filter(item => item.claim.contractId === contract.id);
    return related.length ? related.map(item => ({contract,item})) : [{contract,item:null}];
  });
  const shown = rows.filter(({contract,item}) => `${contract.id} ${contract.memberId} ${contract.memberName} ${item?.claim.location ?? ""}`.includes(query.trim())).sort((a,b) => sort === "contract" ? a.contract.id-b.contract.id : sort === "member" ? a.contract.memberId-b.contract.memberId || a.contract.id-b.contract.id : a.contract.memberName.localeCompare(b.contract.memberName,"ko") || a.contract.id-b.contract.id);
  return <section className="panel contract-sheet contract-claims-sheet">
    <div className="table-toolbar"><Search label="계약 검색" value={query} onChange={setQuery} placeholder="고객 이름, 회원·계약 번호, 근무 주소 검색"/><ContractSort value={sort} onChange={setSort}/></div>
    <div className="table-scroll contract-sheet-scroll"><table><thead><tr>{["고객","회원 번호","계약 번호","접수 번호","상품","보장 시작","보장 종료 · 직전","약정 버전","근무일","근무 시간","근무 주소지","작물 / 작업","약정 일당","근무 취소일시","취소 사유","보상 접수일시","보상 진행 상태","산정액","지급액","지급 완료 일시","계약 관리"].map(label=><th key={label} scope="col">{label}</th>)}</tr></thead><tbody>{shown.map(({contract,item}) => <tr key={`${contract.id}:${item?.claim.id ?? "none"}`} tabIndex={item?0:undefined} aria-label={`${contract.memberName} 계약 #${contract.id}`} onClick={()=>{if(item)navigate("claims",item.claim.id);}} onKeyDown={event=>{if(item && event.target===event.currentTarget && (event.key==="Enter" || event.key===" ")){event.preventDefault();navigate("claims",item.claim.id);}}} ref={contract.id===selected?highlightedRow:undefined} className={contract.id===selected?"contract-linked-row":""} aria-current={contract.id===selected?"true":undefined}>
      <td><strong>{contract.memberName}</strong></td><td>#{contract.memberId}</td><td>#{contract.id}</td><td>{item?`#${receiptNumber(item)}`:"—"}</td><td>{contract.productName}</td><td>{dateTime(contract.coverageFrom)}</td><td>{dateTime(contract.coverageTo)}</td><td>v{contract.productVersionNo}</td><td>{item?.detailError || errors[contract.id] ? <span role="alert">{item?.detailError ?? errors[contract.id]}</span> : item?.claim.workDate ?? "—"}</td><td>{item?.claim.startAt && item.claim.endAt?`${timeFormatter.format(new Date(item.claim.startAt))} – ${timeFormatter.format(new Date(item.claim.endAt))}`:"—"}</td><td>{item && !item.detailError?<a className="contract-sheet-address" onClick={event=>event.stopPropagation()} href={(()=>{const url=new URL(window.location.href);url.searchParams.set("weatherDate",item.claim.workDate);if(item.claim.stationCode)url.searchParams.set("weatherStation",item.claim.stationCode);else url.searchParams.delete("weatherStation");url.hash="weather";return url.toString();})()}>{item.claim.location} ↗</a>:"—"}</td><td>{item?`${item.claim.crop} / ${item.claim.workType}`:"—"}</td><td>{item && !item.detailError?money(item.claim.dailyWage):"—"}</td><td>{item?dateTime(item.claim.cancelledAt):"—"}</td><td>{item?.detailError ? "미확인" : item?.claim.reasonDetail ?? "—"}</td><td>{item?dateTime(item.claim.openedAt):"—"}</td><td>{item ? item.stage === "REJECTED" ? <details className="contract-rejection-toggle" onClick={event=>event.stopPropagation()} onKeyDown={event=>event.stopPropagation()}><summary aria-label={"접수 #" + receiptNumber(item) + " 반려 사유 보기"}><CaseBadge item={item}/><Icon name="chevron" size={12}/></summary><div className="contract-rejection-message"><strong>반려 사유</strong><p>{rejectionReason(item)}</p></div></details> : <CaseBadge item={item}/> : errors[contract.id] ? "접수 조회 실패" : "접수 없음"}</td><td>확인 대기</td><td>접수 상세에서 확인</td><td>접수 상세에서 확인</td><td><Badge>{contract.status}</Badge><button className="contract-terminate-button" disabled title="계약 해지 기능은 준비 중입니다.">계약 해지</button></td>
    </tr>)}</tbody></table>{!shown.length && <Empty/>}</div>
  </section>;
}

function Missing({ close }: { close: () => void }) {
  return (
    <section className="panel">
      <Empty
        title="자료를 찾을 수 없어요"
        description="조회된 자료에 없는 ID입니다."
        action={
          <button className="secondary" onClick={close}>
            목록으로
          </button>
        }
      />
    </section>
  );
}

export function CaseHistoryView({ item }: { item: ReviewCase }) {
  return (
    <ol className="timeline">
      {[...item.history].reverse().map((event, index) => (
        <li key={`${event.at}-${index}`}>
          <span className="timeline-point" />
          <div>
            <strong>{event.action}</strong>
            <time>
              {dateTime(event.at)} · {event.actor}
            </time>
            <p>{event.reason}</p>
          </div>
        </li>
      ))}
    </ol>
  );
}

function ReviewDetail({
  payment = false,
  item,
  navigate,
  act,
  payout,
  assessment,
}: {
  payment?: boolean;
  item: ReviewCase;
  navigate: Navigate;
  act: (item: ReviewCase, action: CaseAction) => void;
  payout?: PayoutState;
  assessment?: AssessmentState;
}) {
  const claim = item.claim;
  const scoring = !payment && assessment?.claimId === claim.id ? assessment : undefined;
  const calculating = !!scoring?.running;
  // 승인할 수 없거나 반려된 접수도 계산이 끝난 점수는 보여 준다. 산정액은 승인 가능할 때만 표시한다.
  const calculated = calculatedScore(item);
  const rejected = item.stage === "REJECTED";
  const retry = scoring?.available ? <button type="button" className="assessment-retry" disabled={calculating} aria-busy={calculating}
    onClick={scoring.request}>{calculating ? <><span className="assessment-spinner" aria-hidden="true"/>계산 중</> : "재요청"}</button> : null;
  return (
    <section className="panel review-page">
      <div className="review-workspace">
          <div className="review-evidence">
            <section className="review-section review-contract-card">
<strong>{claim.productName}</strong>
<button className="review-contract-link" onClick={() => navigate("contracts", claim.contractId)} aria-label="계약 상세 보기">
<span>계약번호 #{claim.contractId}</span><span className="review-contract-arrow"><Icon name="arrow" size={20} /></span>
</button>
            </section>
            <section className="review-section review-work-facts">
              <h3>근무·취소 근거</h3>
              <Facts
                items={[
                  ["근무일", claim.workDate],
                  [
                    "근무 시간",
                    `${timeFormatter.format(new Date(claim.startAt))} – ${timeFormatter.format(new Date(claim.endAt))}`,
                  ],
                  ["작업지", <a className="review-work-weather-link" href={(() => { const url=new URL(window.location.href); url.searchParams.set("weatherDate",claim.workDate); if(claim.stationCode)url.searchParams.set("weatherStation",claim.stationCode);else url.searchParams.delete("weatherStation");url.hash="weather";return url.toString(); })()}><span>{claim.location}</span><span className="calendar-weather-link-icon"><Icon name="arrow" size={20} /></span></a>],
                  ["작물 / 작업", `${claim.crop} / ${claim.workType}`],
                  ["약정 작업군", groupLabel(item.source?.work.agreedWorkGroupId ?? null)],
                  ["선정 관측소", item.source?.weatherStation ? `${item.source.weatherStation.name} · ${item.source.weatherStation.stationCode}` : "미선정"],
                  ["관측소 거리", item.source?.weatherStation ? `${item.source.weatherStation.distanceMeters.toLocaleString("ko-KR")} m` : "미선정"],
                  ["약정 일당", money(claim.dailyWage)],
                  ["취소 시각", dateTime(claim.cancelledAt)],
                  ["취소 사유", claim.reasonDetail],
                ]}
              />
            </section>

          </div>
          <aside
            className="review-decision"
            aria-label="분석 결과 및 심사 결정"
          >
            <h3>분석 결과·산정 금액</h3>
            {calculating && <p className="assessment-progress" role="status">위험지수를 다시 계산하고 있어요. 완료되면 점수와 산정액이 바뀌어요.</p>}
            {!calculating && scoring?.message && <p className="assessment-progress" role={scoring.slow ? "status" : "alert"}>{scoring.message}</p>}
            {item.assessment ? (
              <>
                <div className={"score-summary" + (calculating ? " assessment-loading" : "")}>
                  <span>{item.assessment.model} 위험지수</span>
                  <strong>
                    {item.assessment.score}
                    <small> / 100</small>
                  </strong>
                </div>
                <div className={"amount-summary" + (retry ? " with-action" : "") + (calculating ? " assessment-loading" : "")}>
                  <span>산정액</span>
                  <strong>{money(item.assessment.amount)}</strong>
                  {retry}
                </div>
                {item.stage === "APPROVED" && (item.serverRecord
                  ? <Notice tone="blue">최종 승인이 완료됐어요. 보험금 지급 완료 여부는 아래 보험금 지급 상태에서 확인해 주세요.</Notice>
                  : <Notice tone="blue">심사가 승인되어 지급 대기 중입니다.<br/>승인 금액을 확인한 뒤 {payment ? "아래 모의 지급 진행 버튼을 눌러 주세요." : "지급 관리에서 모의 지급을 진행해 주세요."}</Notice>)}
              </>
            ) : (
              <>
                <div className={"score-summary" + (calculating ? " assessment-loading" : "")}>
                  <span>{calculated?.model ?? "R1/R2"} 위험지수</span>
                  <strong>{calculated ? <>{calculated.score}<small> / 100</small></> : "-"}</strong>
                </div>
                <div className={"amount-summary" + (retry ? " with-action" : "") + (calculating ? " assessment-loading" : "")}>
                  <span>산정액</span>
                  <strong>{rejected ? "반려로 지급 없음" : calculated ? unpayableAmountLabel(item.review?.blockedReason) : "확인 대기"}</strong>
                  {retry}
                </div>
                {/* 반려된 접수는 아래 심사 결정에 반려 사유가 나오므로 승인 조건 안내를 띄우지 않는다. */}
                {!rejected && <Notice tone="amber">
                  {item.serverRecord ? reviewBlockedMessage(item.review?.blockedReason) : preparationLabels[claim.preparation].label + " · 자료가 준비되면 승인할 수 있습니다."}
                </Notice>}
              </>
            )}
            <div className="decision-section">
              <h3>{payment ? "지급 확인·처리" : "심사 결정"}</h3>
              {payment && !item.serverRecord && <Facts items={[["승인 금액", item.assessment ? money(item.assessment.amount) : "확인 대기"], ["지급 방식", "모의 지급"], ["지급 시각", item.paidAt ? dateTime(item.paidAt) : "지급 전"]]} />}
              {item.serverRecord && payout?.claimId === item.claim.id && ["APPROVED", "PAID"].includes(item.stage) && <PayoutStatus state={payout}/>}
              {item.revision && item.stage === "REVIEWING" ? <Notice tone="neutral">이전 반려 사유: {rejectionReason(item)}</Notice> : null}
              {item.serverRecord && <section className="review-rejection-history" aria-label="접수 처리 이력"><h4>처리 이력</h4>{item.historyError ? <p role="alert">{item.historyError}</p> : <CaseHistoryView item={item}/>}</section>}
              {!item.serverRecord && rejectionHistory(item).length > 0 && <section className="review-rejection-history" aria-label="차수별 반려 이력">
                <h4>반려 이력</h4>
                <ol>{rejectionHistory(item).map((event,index) => <li key={index}>
                  <strong>접수 #{item.claim.id}{event.revision ? "-" + event.revision : ""}</strong>
                  <time dateTime={event.at}>{dateTime(event.at)}</time>
                  <p>{event.reason}</p>
                </li>)}</ol>
              </section>}
              {!item.serverRecord && canAnalyze(item) && <button className="secondary full-width" onClick={() => act(item,"ANALYZE")}>새 차수 예시 분석 결과 준비</button>}
              {item.stage === "ON_HOLD" ? <><Notice tone="amber">보류 중입니다. 자료와 보류 사유를 확인한 뒤 심사를 재개해 주세요.</Notice><button className="primary full-width" disabled={!!item.historyError || !!item.detailError} onClick={()=>act(item,"RESUME")}>심사 재개 검토</button></> : item.stage === "REVIEWING" ? (
                <>
                  <p className="supporting-copy">
                    근거와 금액을 확인한 뒤 처리 사유를 남겨 주세요.
                  </p>
                  <div className="review-actions">
                    {item.serverRecord && <button className="secondary" disabled={!!item.historyError || !!item.detailError} onClick={()=>act(item,"HOLD")}>보류 검토</button>}
                    <button
                      className="secondary"
                      onClick={() => act(item, "REJECT")}
                    >
                      반려 검토
                    </button>
                    <button
                      className="primary"
                      disabled={!canApprove(item) || calculating}
                      title={calculating ? "위험지수 계산이 끝난 뒤 승인할 수 있어요." : undefined}
                      onClick={() => act(item, "APPROVE")}
                    >
                      승인 검토
                    </button>
                  </div>
                  <p className="action-hint">
                    {item.serverRecord ? "최종 승인하면 서버가 승인을 저장한 뒤 보험금 이체를 시작해요. 별도 지급 버튼은 없어요." : "승인 후 지급 관리에서 모의 지급을 진행합니다."}
                  </p>
                </>
              ) : (
                <>
                  <Notice tone={stageLabels[item.stage].tone}>
                    {item.stage === "APPROVED"
                      ? item.serverRecord ? "승인 완료 · 보험금 지급은 은행 처리 결과를 확인하고 있어요." : "승인 완료 · 모의 지급을 진행해 주세요."
                      : item.stage === "PAID"
                        ? item.serverRecord ? "보험금 지급이 완료됐어요." : "모의 지급이 완료되었습니다."
                        : "반려 사유: " + rejectionReason(item)}
                  </Notice>
                  {item.stage === "REJECTED" && <button className="primary full-width" disabled={item.serverRecord} title="재접수 기능은 준비 중입니다." onClick={() => act(item,"RESUBMIT")}>서류 보완 후 재접수</button>}
                  {(payment ? item.stage === "APPROVED" && !item.serverRecord : ["APPROVED", "PAID"].includes(item.stage)) && (
                    <button
                      className="primary full-width"
                      disabled={payment && item.serverRecord}
                      onClick={() => payment ? act(item, "PAY") : navigate("payments", claim.id)}
                    >
                      {payment ? "모의 지급 진행" : "지급 관리로 이동"}
                    </button>
                  )}
                </>
              )}
            </div>
            {payment && <div className="review-actions"><button className="text-button" onClick={() => navigate("customers", claim.memberId)}>고객 이력에서 확인</button><button className="text-button" onClick={() => navigate("claims", claim.id)}>심사 근거 보기</button></div>}
          </aside>
        </div>
    </section>
  );
}

export function Reviews({ cases, selected, navigate, act, payment = false, detailMessage, freshIds=[], payout, assessment }: Props & { payment?: boolean; freshIds?:number[]; act: (item: ReviewCase, action: CaseAction) => void; payout?: PayoutState; assessment?: AssessmentState }) {
  const [query,setQuery] = useState("");
  const [filter,setFilter] = useState("all");
  const activeId = selected;
  const source=cases;
  const records=payment ? source.filter(item=>["APPROVED","PAID"].includes(item.stage)) : source;
  // 서버 접수는 상세에서 좌표·관측소 누락이 확인된 경우만 자료 확인 필요로 본다. 목록 요약만 있는 접수는 판정하지 않는다.
  const pending=(item:ReviewCase)=>item.stage==="REVIEWING" && (item.serverRecord
    ? item.claim.preparation==="MISSING_COORDINATES" || item.claim.preparation==="MISSING_WEATHER"
    : item.claim.preparation!=="READY" || !item.claim.stationCode);
  const shown=records.filter(item=>(item.claim.memberName+" "+receiptNumber(item)).includes(query.trim()) && (filter==="all" || filter==="paid" && item.stage==="PAID" || filter==="review" && item.stage==="REVIEWING" || filter==="hold" && item.stage==="ON_HOLD" || filter==="pending" && pending(item) || filter==="payment" && item.stage==="APPROVED"));
  const current=records.find(item=>item.claim.id===activeId);
  const tabs=payment ? [{value:"all",label:"전체 지급 건",count:records.length},{value:"payment",label:"지급 대기",count:records.filter(item=>item.stage==="APPROVED").length},{value:"paid",label:"지급 완료",count:records.filter(item=>item.stage==="PAID").length}] : [{value:"all",label:"전체 접수",count:records.length},{value:"review",label:"심사 대기",count:records.filter(item=>item.stage==="REVIEWING").length},{value:"hold",label:"보류",count:records.filter(item=>item.stage==="ON_HOLD").length},{value:"pending",label:"자료 확인 필요",count:records.filter(pending).length},{value:"payment",label:"지급 대기",count:records.filter(item=>item.stage==="APPROVED").length}];
  return <div className={"review-selection-workspace" + (payment ? " payment-workspace" : "")}>
    <div className="review-selection-left">
      <section className="panel review-selection-summary"><div><span className="management-total-icon"><Icon name="folder" size={22}/></span><h2>{payment ? "지급 대상" : "보상 접수"}</h2><strong>{records.length}<small>건</small></strong></div><div className="management-distribution-bar">{tabs.slice(1).filter(tab=>tab.value!=="pending").map(tab=><i key={tab.value} className={tab.value==="payment"?"distribution-amber":"distribution-blue"} style={{flex:tab.count}}/>)}</div><div className="management-distribution-labels"><span><i className="distribution-blue"/>{payment ? "지급 완료" : "심사 대기"} <strong>{records.filter(item=>item.stage===(payment ? "PAID" : "REVIEWING")).length}</strong></span><span><i className="distribution-amber"/>지급 대기 <strong>{records.filter(item=>item.stage==="APPROVED").length}</strong></span></div></section>
      <section className="panel review-selection-list-panel"><SectionHead title="고객 리스트" description={payment ? "고객을 선택해 지급 내용을 확인하세요." : "고객을 선택해 보상 심사를 진행하세요."}/><div className="table-toolbar"><Search label="심사 검색" value={query} onChange={setQuery} placeholder="고객 이름, 접수번호 검색"/></div><div className="review-selection-list">{shown.map(item=><button key={item.claim.id} className={activeId===item.claim.id?"active":""} aria-pressed={activeId===item.claim.id} onClick={()=>navigate(payment?"payments":"claims",item.claim.id)}><span><strong>{item.claim.memberName}{freshIds.includes(item.claim.id)&&<em className="claims-new-badge">NEW</em>}<small>#{receiptNumber(item)}</small></strong><small>{item.claim.workDate} · {reasonLabels[item.claim.reason]}</small></span><CaseBadge item={item}/><Icon name="chevron" size={15}/></button>)}{!shown.length && <Empty/>}</div></section>
    </div>
    <div className="review-selection-right"><div className="customer-filters">{tabs.map(tab=><button key={tab.value} className={filter===tab.value?"active":""} aria-pressed={filter===tab.value} onClick={()=>setFilter(tab.value)}>{tab.label}<span>{tab.count}</span></button>)}</div>
      {detailMessage ?? (current ? <section className="review-selected-content"><div className="review-selected-progress"><ReviewProgress item={current} payout={payout?.claimId === current.claim.id ? payout : undefined} open={()=>document.getElementById("selected-review-evidence")?.scrollIntoView({behavior:"smooth",block:"start"})}/></div><div id="selected-review-evidence">{payment ? <PaymentDetail item={current} navigate={navigate} act={act} payout={payout}/> : <ReviewDetail payment={payment} key={current.claim.id} item={current} navigate={(page,id)=>{if(page==="claims" && id===undefined)navigate("claims");else navigate(page,id);}} act={act} payout={payout} assessment={assessment}/>}</div></section> : <div className="review-selection-placeholder"><span className="selection-empty-icon"><Icon name="folder" size={28}/></span><h3>좌측 고객 리스트에서 고객을 선택하세요</h3><p>{payment ? "승인 금액과 보험금 지급 상태를 확인할 수 있습니다." : "선택한 고객의 보상 진행 현황과 심사 정보를 확인할 수 있습니다."}</p></div>)}
    </div>
  </div>;
}

function PaymentDetail({item, navigate, act, payout}: {item: ReviewCase; navigate: Navigate; act: (item: ReviewCase, action: CaseAction) => void; payout?: PayoutState}) {
  const server = item.serverRecord === true;
  return <section className="payment-detail-columns">
    <section className="panel payment-information">
      <header className="payment-detail-top"><h3>지급 상세</h3><button className="payment-history-button" onClick={()=>navigate("customers",item.claim.memberId)}>고객 이력에서 확인</button></header>
      <div className="detail-content">
        <div className="payment-amount-box"><div><span>승인 금액</span><strong>{item.assessment ? money(item.assessment.amount) : "미확인"}</strong></div><div className="payment-amount-action"><button className="payment-evidence-button" onClick={()=>navigate("claims",item.claim.id)}>심사 근거 보기</button>{server ? null : item.stage === "APPROVED" ? <><button className="primary payment-execute-button" onClick={()=>act(item,"PAY")}>모의 지급 진행</button></> : <Notice tone="green">모의 지급이 완료되어 다시 지급할 수 없습니다.</Notice>}</div></div>
        {server
          ? <Facts items={[["고객",item.claim.memberName],["계약번호", "#"+item.claim.contractId],["지급 방식","원뱅킹 이체 · 최종 승인 시 서버가 자동 시작"]]}/>
          : <Facts items={[["고객",item.claim.memberName],["계약번호", "#"+item.claim.contractId],["지급 방식","모의 지급 · 실제 계좌 사용 안 함"],["지급 시각",item.paidAt ? dateTime(item.paidAt) : "지급 전"]]}/>}
        {server && payout?.claimId === item.claim.id && <PayoutStatus state={payout}/>}
      </div>
    </section>
    <section className="panel payment-history"><h3>처리 이력</h3><CaseHistoryView item={item}/></section>
  </section>;
}

export function Payments(props: Props & { act: (item: ReviewCase, action: CaseAction) => void; payout?: PayoutState }) {
  return <Reviews {...props} payment />;
}

export function DecisionDialog({
  item,
  action,
  close,
  confirm,
  busy = false, error = "", live = false,
}: {
  item: ReviewCase;
  action: CaseAction;
  close: () => void;
  confirm: (reason: string) => void;
  busy?: boolean; error?: string; live?: boolean;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [reason, setReason] = useState("");
  const [checked, setChecked] = useState(false);
  useEffect(() => {
    const element = dialog.current!;
    element.showModal();
    return () => element.close();
  }, []);
  const title =
    action === "HOLD" ? "접수 보류" : action === "RESUME" ? "심사 재개" :
    action === "APPROVE"
      ? "접수 승인"
      : action === "REJECT"
        ? "접수 반려"
        : action === "RESUBMIT" ? "서류 보완 재접수" : action === "ANALYZE" ? "새 차수 예시 분석 결과 준비" : "모의 지급";
  return (
    <dialog
      ref={dialog}
      className="confirm-dialog"
      aria-labelledby="decision-title"
      onCancel={close}
    >
      <div className="dialog-heading">
        <Badge tone="blue">{live ? "보험 서버 저장" : "시연 전용"}</Badge>
        <button
          className="icon-button"
          aria-label="처리 확인 닫기"
          onClick={close}
        >
          <Icon name="close" />
        </button>
      </div>
      <h2 id="decision-title">{title} 확인</h2>
      <p>
        {item.claim.memberName} · 접수 #{receiptNumber(item)}
      </p>
      {(action === "APPROVE" || action === "PAY") && (
        <div className="decision-amount">
          {(item.assessment ? money(item.assessment.amount) : "확인 대기")} <small>{live ? item.review?.annualLimit ? "연간 잔여 한도 적용 금액" : "지급표 기준 금액" : "예시 금액"}</small>
        </div>
      )}
      {live && action === "APPROVE" && item.review?.annualLimit && <p>지급표 산정액 {money(item.review.scheduledAmount ?? 0)} · 연간 한도 {money(item.review.annualLimit)} · 승인 전 잔여 한도 {money(item.review.annualRemaining ?? 0)}</p>}
      <Notice>
        {action === "HOLD" ? "보류 사유를 저장합니다. 확인이 끝나면 심사를 재개할 수 있습니다." : action === "RESUME" ? "보류 이력을 유지하고 심사 대기로 돌아갑니다." : action === "APPROVE"
          ? live ? "최종 승인하면 서버가 승인을 저장한 뒤 위 금액의 보험금 이체를 시작합니다. 승인 완료가 지급 완료를 뜻하지는 않으며, 지급 결과는 승인 후 지급 상태에서 확인합니다." : "승인하면 지급 대기로 이동합니다. 이 단계에서 지급되지는 않습니다."
          : action === "REJECT"
            ? "반려 사유가 고객별 접수 이력에 남습니다. 고객에게 실제 알림은 보내지 않습니다."
            : action === "ANALYZE" ? "보완 자료를 확인한 새 차수에 시연용 분석 결과를 준비합니다. 실제 모델을 실행하거나 보험금을 산정하지 않습니다." : action === "RESUBMIT" ? "보완 서류 내용을 확인하면 접수 #" + item.claim.id + "-" + ((item.revision ?? 0)+1) + "로 재접수합니다. 기존 반려 사유와 이력은 유지됩니다." : "화면의 지급 상태와 이력만 변경합니다. 실제 계좌나 은행 송금은 사용하지 않습니다."}
      </Notice>
      <label className="decision-label">
        {action === "PAY" ? "처리 메모" : "처리 사유"}
        <textarea
          value={reason}
          onChange={(event) => setReason(event.target.value)}
          rows={3}
          maxLength={500}
          placeholder="확인한 내용과 처리 사유를 남겨 주세요."
        />
      </label>
      <label className="decision-check">
        <input
          type="checkbox"
          checked={checked}
          onChange={(event) => setChecked(event.target.checked)}
        />
        {action === "PAY"
          ? "대상 고객과 승인 금액을 확인했습니다."
          : "근무·계약 및 처리 근거를 확인했습니다."}
      </label>
      {error && <p role="alert">{error}</p>}
      <div className="dialog-actions">
        <button className="secondary" onClick={close}>
          취소
        </button>
        <button
          className="primary"
          disabled={busy || !!error || !checked || !reason.trim()}
          onClick={() => confirm(reason)}
        >
          {busy ? "저장 중…" : `${title} 확정`}
        </button>
      </div>
    </dialog>
  );
}
