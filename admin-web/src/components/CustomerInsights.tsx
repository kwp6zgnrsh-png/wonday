import Icon from "./Icon";
import { Badge } from "./ui";
import type { Page } from "../demo/types";
import type { ReviewCase } from "../demo/workflow";
import { dateTime } from "../lib/presentation";

export default function CustomerInsights({ cases, navigate }: { cases: ReviewCase[]; navigate: (page: Page, id?: number) => void }) {
  const attention = cases.filter(item => item.stage === "APPROVED" || (item.stage === "REVIEWING" && (item.claim.preparation !== "READY" || !item.claim.stationCode)));
  const recent = cases.flatMap(item => item.history.map(event => ({ item, event }))).sort((a,b) => b.event.at.localeCompare(a.event.at)).slice(0,3);
  return <div className="customer-insights">
    <section className="panel customer-insight-card">
      <header><span className="customer-insight-symbol"><Icon name="alert" size={18} /></span><h2>확인 필요한 고객</h2><span className="customer-insight-count">{attention.length}건</span></header>
      <p>자료 준비와 지급 대기 상태를 확인하세요.</p>
      <div className="customer-attention-list">{attention.map(item => <button key={item.claim.id} onClick={() => navigate("customers", item.claim.memberId)}><span className="customer-initial">{item.claim.memberName[0]}</span><span><strong>{item.claim.memberName}</strong><small>접수 #{item.claim.id}</small></span><Badge tone={item.stage === "APPROVED" ? "amber" : "blue"}>{item.stage === "APPROVED" ? "지급 대기" : "자료 확인 필요"}</Badge><Icon name="chevron" size={15} /></button>)}{!attention.length && <p>확인이 필요한 고객이 없습니다.</p>}</div>
    </section>
    <section className="panel customer-insight-card"><header><span className="customer-insight-symbol"><Icon name="clock" size={18} /></span><h2>최근 처리 이력</h2></header><ol className="customer-recent-list">{recent.map(({item,event},index) => <li key={item.claim.id + "-" + index}><button onClick={() => navigate("claims",item.claim.id)}><span className="customer-event-dot" /><span><strong>{item.claim.memberName} <span>· {event.action}</span></strong><small>{dateTime(event.at)}</small></span><Icon name="arrow" size={15} /></button></li>)}</ol></section>
  </div>;
}
