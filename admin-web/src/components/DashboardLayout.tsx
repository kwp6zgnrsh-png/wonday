import type { ReactNode } from "react";
import Icon from "./Icon";

// 운영 데이터와 합성 시안이 같은 카드·목록·선택 상세 배치를 사용한다.
export default function DashboardLayout({ className = "", toolbar, cards, heading, filters, list, detail }: {
  className?: string; toolbar?: ReactNode; cards: ReactNode; heading: ReactNode;
  filters: ReactNode; list: ReactNode; detail: ReactNode;
}) {
  return <div className={`overview ${className}`}>
    {toolbar}
    <div className="overview-cards">{cards}</div>
    <section className="customer-workspace" aria-label="고객 접수 관리">
      <header className="customer-workspace-header">{heading}{filters}</header>
      <div className="customer-workspace-body">{list}{detail}</div>
    </section>
  </div>;
}

export function DashboardSelectionEmpty({ hasItems }: { hasItems: boolean }) {
  return <div className="dashboard-detail dashboard-selection-empty" role="status">
    <span className="selection-empty-icon"><Icon name="folder" size={28} /></span>
    <p>{hasItems ? "좌측 고객 리스트에서 고객을 선택하세요" : "검색 조건에 맞는 고객이 없습니다"}</p>
    {hasItems && <span>선택한 고객의 계약과 보상 진행 현황을 확인할 수 있습니다.</span>}
  </div>;
}
