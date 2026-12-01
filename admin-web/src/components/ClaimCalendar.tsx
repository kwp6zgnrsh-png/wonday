import Icon from "./Icon";
import { dateTime, stationName } from "../lib/presentation";
import { useState } from "react";
import type { ReviewCase } from "../demo/workflow";

export default function ClaimCalendar({ cases }: { cases: ReviewCase[] }) {
  const dayOf = (value: string) => new Intl.DateTimeFormat("sv-SE", { timeZone:"Asia/Seoul", year:"numeric", month:"2-digit", day:"2-digit" }).format(new Date(value));
  const dates = [...new Set(cases.map(item => new Intl.DateTimeFormat("sv-SE", { timeZone:"Asia/Seoul", year:"numeric", month:"2-digit", day:"2-digit" }).format(new Date(item.claim.openedAt))))].sort();
  const [selectedDate, setSelectedDate] = useState<string | null>(() => dates.at(-1) ?? null);
  const selectedClaims = cases.filter(item => dayOf(item.claim.openedAt) === selectedDate);
  const [month, setMonth] = useState(() => (dates.at(-1) ?? new Date().toISOString().slice(0,10)).slice(0,7));
  const [year, number] = month.split("-").map(Number);
  const first = new Date(Date.UTC(year,number-1,1)).getUTCDay();
  const length = new Date(Date.UTC(year,number,0)).getUTCDate();
  function shift(delta: number) { setMonth(new Date(Date.UTC(year,number-1+delta,1)).toISOString().slice(0,7)); }
  return <section className="contract-information-card claim-calendar"><header><div><h3>보상 접수 캘린더</h3></div><span className="calendar-legend"><i />접수일</span></header>
    <div className="calendar-month"><button aria-label="이전 달" onClick={() => shift(-1)}>‹</button><strong>{year}년 {number}월</strong><button aria-label="다음 달" onClick={() => shift(1)}>›</button></div>
    <div className="calendar-grid">{["일","월","화","수","목","금","토"].map(day => <span className="calendar-weekday" key={day}>{day}</span>)}{Array.from({length:first},(_,i) => <span key={"blank"+i} />)}{Array.from({length},(_,i) => {
      const day = i+1, date = month+"-"+String(day).padStart(2,"0"), marked = dates.includes(date);
      return marked ? <button key={date} className="calendar-claim-day" aria-label={date+" 보상 접수 상세 보기"} aria-pressed={selectedDate === date} onClick={() => setSelectedDate(date)}>{day}<i /></button> : <span key={date}>{day}</span>;
    })}</div>
    {selectedDate && <div className="calendar-day-details" aria-live="polite">{selectedClaims.map(item => <article key={item.claim.id}><header className="calendar-entry-heading"><h4>{selectedDate}</h4><strong>접수 #{item.claim.id}</strong></header><dl><div><dt>근무 주소지</dt><dd><a className="calendar-address-link" href={(() => { const url = new URL(window.location.href); url.searchParams.set("weatherDate", item.claim.workDate); if(item.claim.stationCode) url.searchParams.set("weatherStation",item.claim.stationCode); else url.searchParams.delete("weatherStation"); url.searchParams.set("weatherLocation",item.claim.location);url.hash="weather";return url.toString(); })()}><span>{item.claim.location}</span><span className="calendar-weather-link-icon"><Icon name="arrow" size={20} /></span></a></dd></div><div><dt>근무 취소 일시</dt><dd>{dateTime(item.claim.cancelledAt)}</dd></div></dl>{item.claim.stationCode && <p>{stationName(item.claim.stationCode)} · 근무일 {item.claim.workDate} 기상 수집 상태 확인</p>}</article>)}</div>}
    {!dates.some(date => date.startsWith(month)) && <p className="calendar-empty">이번 달 보상 접수 내역이 없습니다.</p>}
  </section>;
}
