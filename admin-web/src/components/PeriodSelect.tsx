import { useEffect, useRef, useState } from "react";
import Icon from "./Icon";

export default function PeriodSelect({ value, onChange, options = [7, 14, 30], label = "보험금 발생 조회 기간" }: { value: number; onChange: (value: number) => void; options?: number[]; label?: string }) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (!open) return;
    const dismiss = (event: PointerEvent) => { if (!root.current?.contains(event.target as Node)) setOpen(false); };
    document.addEventListener("pointerdown", dismiss);
    return () => document.removeEventListener("pointerdown", dismiss);
  }, [open]);
  return <div className="station-picker period-picker" ref={root} onKeyDown={event => {
    if (event.key === "Escape") { setOpen(false); trigger.current?.focus(); }
    if (event.key === "Tab") setOpen(false);
  }}>
    <button className="station-picker-trigger" ref={trigger} aria-label={label} aria-expanded={open} onClick={() => setOpen(!open)}><Icon name="clock" size={16} /><span>최근 {value}일</span><Icon name="chevron" size={14} /></button>
    {open && <div className="station-picker-panel period-picker-panel"><div className="station-picker-options">{options.map(days => <button key={days} aria-pressed={value === days} onClick={() => { onChange(days); setOpen(false); trigger.current?.focus(); }}><span>최근 {days}일</span>{value === days && <Icon name="check" size={15} />}</button>)}</div></div>}
  </div>;
}
