import type { ReactNode } from "react";
import Icon from "./Icon";

export function OperationsWorkspace({ left, children, className = "" }: { left: ReactNode; children: ReactNode; className?: string }) {
  return <div className={`review-selection-workspace ${className}`}>
    <div className="review-selection-left">{left}</div>
    <div className="review-selection-right">{children}</div>
  </div>;
}

export function OperationsSummary({ title, count, unit = "건", children }: { title: string; count?: number; unit?: string; children?: ReactNode }) {
  return <section className="panel review-selection-summary live-operation-summary">
    <div><span className="management-total-icon"><Icon name="folder" size={22} /></span><h2>{title}</h2>{count !== undefined && <strong>{count}<small>{unit}</small></strong>}</div>
    {children}
  </section>;
}

export function OperationsPlaceholder({ title, description }: { title: string; description: string }) {
  return <div className="review-selection-placeholder"><span className="selection-empty-icon"><Icon name="folder" size={28} /></span><h3>{title}</h3><p>{description}</p></div>;
}
