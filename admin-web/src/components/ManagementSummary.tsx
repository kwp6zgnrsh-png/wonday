import Icon from "./Icon";
import type { CollectionJob, Page } from "../demo/types";
import type { ReviewCase } from "../demo/workflow";
import { money } from "../lib/presentation";
import { stations } from "../demo/stations";

export default function ManagementSummary({ page, cases, jobs, navigate }: {
  page: Page;
  navigate: (page: Page, id?: number) => void;
  cases: ReviewCase[];
  jobs: CollectionJob[];
}) {
  const reviewing = cases.filter((item) => item.stage === "REVIEWING").length;
  const waiting = cases.filter((item) => item.stage === "APPROVED").length;
  const paid = cases.filter((item) => item.stage === "PAID");
  const totals = {
    customers: ["전체 고객", `${new Set(cases.map((item) => item.claim.memberId)).size}명`],
    contracts: ["가입 계약", `${new Set(cases.map((item) => item.claim.contractId)).size}건`],
    claims: ["보상 접수", `${cases.length}건`],
    payments: ["모의 지급 누계", money(paid.reduce((sum, item) => sum + (item.assessment?.amount ?? 0), 0))],
    weather: ["수집 작업", `${jobs.length}건`],
    stations: ["등록 관측소", `${stations.length}개`],
    dashboard: ["", ""],
    guide: ["", ""],
    activity: ["", ""],
  };
  const counts = page === "weather" || page === "stations"
    ? [
        { label: "수집 완료", count: jobs.filter((job) => job.state === "SUCCEEDED").length, tone: "green" },
        { label: "수집 중", count: jobs.filter((job) => job.state === "RUNNING").length, tone: "blue" },
        { label: "수집 실패", count: jobs.filter((job) => job.state === "FAILED").length, tone: "red" },
      ]
    : [
        { label: "심사 대기", count: reviewing, tone: "blue" },
        { label: "지급 대기", count: waiting, tone: "amber" },
        { label: "지급 완료", count: paid.length, tone: "green" },
        { label: "반려", count: cases.filter((item) => item.stage === "REJECTED").length, tone: "red" },
      ];
  const [label, total] = totals[page];
  return (
    <section className={`management-summary ${page === "customers" ? "customer-management-summary" : ""}`} aria-label="업무 현황">
      {page === "customers" ? (
        <button className="management-total management-total-link" onClick={() => navigate("customers")} aria-label="전체 고객 목록 보기">
          <span className="management-total-icon"><Icon name="folder" size={22} /></span>
          <div><span>{label}</span><strong>{total}</strong></div>
          <Icon name="arrow" size={18} />
        </button>
      ) : (
<div className="management-total"><span className="management-total-icon"><Icon name={page === "weather" || page === "stations" ? "cloud" : "folder"} size={22} /></span><div><span>{label}</span><strong>{total}</strong></div></div>
      )}
      <div className="management-distribution">
        <div className="management-distribution-bar" aria-hidden="true">{counts.map((item) => <i key={item.label} className={`distribution-${item.tone}`} style={{ flex: item.count }} />)}</div>
        <div className="management-distribution-labels">{counts.map((item) => <span key={item.label}><i className={`distribution-${item.tone}`} />{item.label}<strong>{item.count}</strong></span>)}</div>
      </div>
    </section>
  );
}
