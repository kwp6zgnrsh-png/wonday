import { useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { validBatchDate } from "../api/adminWeatherBatchApi";
import { weatherToday } from "../api/adminWeatherApi";
import Icon from "./Icon";
import { weatherScenarioDates } from "../lib/weatherScenarioDates";

const parse = (date: string) => new Date(date + "T12:00:00Z");
const keyOf = (date: Date) => date.toISOString().slice(0, 10);
function shift(date: string, days: number) { const d = parse(date); d.setUTCDate(d.getUTCDate() + days); return keyOf(d); }
function shiftMonth(month: string, delta: number) { const date = parse(month + "-01"); date.setUTCMonth(date.getUTCMonth() + delta); return keyOf(date).slice(0, 7); }

export default function WeatherBatchDatePicker({ value, onChange }: { value: string; onChange: (date: string) => void }) {
  const [open, setOpen] = useState(false), [month, setMonth] = useState(value.slice(0, 7));
  const trigger = useRef<HTMLButtonElement>(null), panel = useRef<HTMLDivElement>(null), focusDay = useRef<string | null>(null);
  const id = useId(), today = weatherToday();
  const available = (date: string) => validBatchDate(date) && date <= today;
  function close(focus = false) { setOpen(false); if (focus) trigger.current?.focus(); }
  useEffect(() => {
    if (!open) return;
    const outside = (e: PointerEvent) => { if (!panel.current?.contains(e.target as Node) && !trigger.current?.contains(e.target as Node)) setOpen(false); };
    const escape = (e: KeyboardEvent) => { if (e.key === "Escape") { e.preventDefault(); setOpen(false); trigger.current?.focus(); } };
    document.addEventListener("pointerdown", outside); document.addEventListener("keydown", escape);
    return () => { document.removeEventListener("pointerdown", outside); document.removeEventListener("keydown", escape); };
  }, [open]);
  useLayoutEffect(() => {
    if (!open) return;
    function position() {
      if (!panel.current || !trigger.current) return;
      const rect = trigger.current.getBoundingClientRect(), p = panel.current;
      p.style.left = Math.max(12, Math.min(rect.right - p.offsetWidth, window.innerWidth - p.offsetWidth - 12)) + "px";
      const below = rect.bottom + 10;
      p.style.top = Math.max(12, below + p.offsetHeight <= window.innerHeight - 12 ? below : rect.top - p.offsetHeight - 10) + "px";
    }
    position();
    if (focusDay.current) { panel.current?.querySelector<HTMLButtonElement>(`[data-day="${focusDay.current}"]`)?.focus({ preventScroll: true }); focusDay.current = null; }
    window.addEventListener("resize", position); document.addEventListener("scroll", position, true);
    return () => { window.removeEventListener("resize", position); document.removeEventListener("scroll", position, true); };
  }, [open, month, value]);
  const first = month + "-01", start = shift(first, -parse(first).getUTCDay());
  const days = Array.from({ length: 42 }, (_, i) => shift(start, i));
  function choosePreset(date: string) { focusDay.current = date; setMonth(date.slice(0, 7)); onChange(date); }
  return <div className="station-picker period-picker preview-date-picker">
    <button type="button" ref={trigger} className="station-picker-trigger" aria-label="수집 기준 날짜 선택" aria-haspopup="dialog" aria-expanded={open} aria-controls={id} onClick={() => {
      if (open) close(); else { focusDay.current = value; setMonth(value.slice(0, 7)); setOpen(true); }
    }}><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true"><rect x="3" y="5" width="18" height="16" rx="3"/><path d="M7 3v4m10-4v4M3 11h18"/></svg><span>{value.replaceAll("-", ".")}</span><Icon name="chevron" size={14}/></button>
    {open && createPortal(<div ref={panel} id={id} className="preview-calendar" role="dialog" aria-label="수집 기준일 달력" onBlur={e => {
      if (e.relatedTarget && !e.currentTarget.contains(e.relatedTarget as Node) && !trigger.current?.contains(e.relatedTarget as Node)) close();
    }}><div className="calendar-heading"><strong>수집 기준일</strong><small>18:00 기준</small></div>
      <div className="calendar-navigation"><button type="button" className="calendar-month-button" aria-label="이전 달" disabled={month <= "0001-02"} onClick={() => setMonth(shiftMonth(month, -1))}>‹</button><strong aria-live="polite">{Number(month.slice(0, 4))}년 {Number(month.slice(5))}월</strong><button type="button" className="calendar-month-button" aria-label="다음 달" disabled={month >= today.slice(0, 7)} onClick={() => setMonth(shiftMonth(month, 1))}>›</button></div>
      <div className="calendar-weekdays" aria-hidden="true">{["일", "월", "화", "수", "목", "금", "토"].map(day => <span key={day}>{day}</span>)}</div>
      <div className="calendar-grid" role="group" aria-label={`${month} 날짜 선택`} onKeyDown={e => {
        const button = (e.target as HTMLElement).closest<HTMLButtonElement>("[data-day]"), delta = ({ ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 } as Record<string, number>)[e.key];
        if (!button || delta === undefined) return;
        e.preventDefault(); const date = shift(button.dataset.day!, delta); if (!available(date)) return;
        if (date.slice(0, 7) !== month) { focusDay.current = date; setMonth(date.slice(0, 7)); }
        else panel.current?.querySelector<HTMLButtonElement>(`[data-day="${date}"]`)?.focus();
      }}>{days.map(date => { const preset = weatherScenarioDates.find(p => p.date === date); return <button type="button" key={date} data-day={date} disabled={!available(date)} className={`calendar-day ${date.slice(0, 7) !== month ? "outside-month" : ""} ${preset ? "prepared" : ""}`} aria-label={date.replaceAll("-", ".") + (preset ? ` ${preset.index} ${preset.label} · 지정 날짜` : "")} aria-pressed={date === value} onClick={() => { onChange(date); close(true); }}><span>{Number(date.slice(8))}</span><small>{preset?.index}</small></button>; })}</div>
      <div className="calendar-presets"><span>미리 정한 날짜</span>{weatherScenarioDates.map(p => <button type="button" key={p.date} className="calendar-preset" onClick={() => choosePreset(p.date)}><b>{p.index}</b><span>{p.label}</span><time dateTime={p.date}>{p.date.replaceAll("-", ".")}</time></button>)}</div>
    </div>, document.body)}
  </div>;
}
