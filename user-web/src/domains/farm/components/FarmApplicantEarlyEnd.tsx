import { useEffect, useRef, useState } from "react";
import { FarmApplicantError, getApplicantDetail } from "../api/farmApplicantApi";
import type { ApplicantDetail } from "../api/farmApplicantApi";
import { FarmEarlyEndError, normalizeEarlyEndDetail, prepareEarlyEnd } from "../api/farmEarlyEndApi";
import type { EarlyEndReason, EarlyEndWeather } from "../api/farmEarlyEndApi";
import { earlyEndKey } from "../hooks/useFarmEarlyEnd";
import type { FarmEarlyEnd } from "../hooks/useFarmEarlyEnd";
import { earlyEndDateInZone, earlyEndMicros, formatEarlyEndAt, localEarlyEndAt } from "../model/farmEarlyEndTime";
import { farmEmployerModalOwners as modalOwners } from "../model/farmEmployerModalOwners";

const reasons: Record<string, string> = { WEATHER: "기상", FARM_CIRCUMSTANCES: "농장 사정", OTHER: "기타" };
const weather: Record<string, string> = { RAIN: "비", WIND: "강풍", HEAT: "폭염", OTHER: "기타" };
type Confirmation = Readonly<{ assignmentId: number; name: string; timeZone: string; start: string; end: string; dailyWage: number | null }>;

export default function FarmApplicantEarlyEnd({ memberId, postingId, scheduleId, applicationId, applicant, actions, onChanged, onCheckSession }: {
  memberId: number; postingId: number; scheduleId: number; applicationId: number; applicant: ApplicantDetail | null;
  actions: FarmEarlyEnd; onChanged: () => void; onCheckSession: () => void;
}) {
  const saved = Object.values(actions.states).find(e => e.request.postingId === postingId && e.request.scheduleId === scheduleId && e.request.applicationId === applicationId);
  const assignment = applicant?.assignment, assignmentId = assignment?.assignmentId ?? saved?.request.assignmentId ?? null;
  const key = assignmentId === null ? null : earlyEndKey(memberId, assignmentId), entry = key ? actions.states[key] : undefined;
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null);
  const [date, setDate] = useState(""), [time, setTime] = useState("");
  const [reasonCode, setReasonCode] = useState<EarlyEndReason | "">(""), [weatherReasonCode, setWeatherReasonCode] = useState<EarlyEndWeather | "">("");
  const [detail, setDetail] = useState(""), [error, setError] = useState<FarmEarlyEndError | null>(null), [loading, setLoading] = useState(false);
  const lookup = useRef<AbortController | null>(null), live = useRef(false), modalOwner = useRef({});
  const panelRef = useRef<HTMLElement | null>(null), dialogRef = useRef<HTMLElement | null>(null), triggerRef = useRef<HTMLButtonElement | null>(null);
  const cancel = actions.cancel;
  useEffect(() => {
    live.current = true; const owner = modalOwner.current;
    const hide = () => {
      lookup.current?.abort(); lookup.current = null; setLoading(false); setConfirmation(null); setError(null); if (key) cancel(key);
      if (modalOwners.get(document) === owner) modalOwners.delete(document);
    };
    const visibility = () => { if (document.visibilityState === "hidden") hide(); };
    window.addEventListener("blur", hide); window.addEventListener("pagehide", hide); document.addEventListener("visibilitychange", visibility);
    return () => {
      live.current = false; lookup.current?.abort(); lookup.current = null; if (key) cancel(key);
      if (modalOwners.get(document) === owner) modalOwners.delete(document);
      window.removeEventListener("blur", hide); window.removeEventListener("pagehide", hide); document.removeEventListener("visibilitychange", visibility);
    };
  }, [cancel, key]);
  useEffect(() => {
    if (!confirmation || !actions.ready || !dialogRef.current) return;
    const dialog = dialogRef.current, panel = panelRef.current, trigger = triggerRef.current, owner = modalOwner.current;
    modalOwners.set(document, owner);
    const background: Array<{ node: HTMLElement; inert: boolean }> = []; let branch = dialog.parentElement;
    while (branch && branch !== document.body) {
      for (const sibling of Array.from(branch.parentElement?.children ?? [])) {
        if (sibling !== branch && sibling instanceof HTMLElement) { background.push({ node: sibling, inert: sibling.hasAttribute("inert") }); sibling.setAttribute("inert", ""); }
      }
      branch = branch.parentElement;
    }
    const fields = () => Array.from(dialog.querySelectorAll<HTMLElement>("button:not(:disabled),input:not(:disabled),select:not(:disabled),textarea:not(:disabled)"));
    const focus = (e: FocusEvent) => { if (e.target instanceof window.Node && !dialog.contains(e.target)) fields()[0]?.focus(); };
    const keyboard = (e: KeyboardEvent) => {
      if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); setConfirmation(null); }
      if (e.key === "Tab") { const list = fields(); if (!list.length) return; const index = list.indexOf(document.activeElement as HTMLElement); e.preventDefault(); list[(index + (e.shiftKey ? -1 : 1) + list.length) % list.length].focus(); }
    };
    document.addEventListener("focusin", focus, true); document.addEventListener("keydown", keyboard, true); fields()[0]?.focus();
    return () => {
      document.removeEventListener("focusin", focus, true); document.removeEventListener("keydown", keyboard, true);
      for (const item of background) if (!item.inert) item.node.removeAttribute("inert");
      if (modalOwners.get(document) === owner) modalOwners.delete(document);
      if (trigger?.isConnected && !trigger.disabled) trigger.focus(); else if (panel?.isConnected) panel.focus();
    };
  }, [confirmation, actions.ready]);

  const normal = applicant?.status === "SELECTED" && !!assignment && !assignment.completedAt && !assignment.change;
  async function begin(button: HTMLButtonElement) {
    if (!normal || assignmentId === null || !actions.ready || actions.busy || lookup.current || entry?.unresolved || entry?.result || modalOwners.has(document) || document.visibilityState === "hidden") return;
    const owner = modalOwner.current; modalOwners.set(document, owner); triggerRef.current = button;
    const controller = new AbortController(); lookup.current = controller; let opened = false;
    setLoading(true); setError(null); setTime(""); setReasonCode(""); setWeatherReasonCode(""); setDetail("");
    try {
      const latest = await getApplicantDetail(memberId, postingId, scheduleId, applicationId, controller.signal);
      if (!live.current || controller.signal.aborted || lookup.current !== controller) return;
      const current = latest.assignment;
      if (latest.status !== "SELECTED" || !current || current.assignmentId !== assignmentId || current.completedAt || current.change) {
        setError(new FarmEarlyEndError("근무 상태가 변경됐어요. 최신 상세에서 취소·조기 종료·완료 기록을 확인해 주세요.")); onChanged(); return;
      }
      const agreed = current.agreedConditions, start = earlyEndMicros(agreed.plannedStartAt), end = earlyEndMicros(agreed.plannedEndAt);
      if (start === null || end === null || end <= start || !agreed.timeZone || !agreed.plannedStartAt || !agreed.plannedEndAt) throw new Error("약정 시각·시간대를 확인할 수 없어 종료 시각을 입력할 수 없어요.");
      const initialDate = earlyEndDateInZone(agreed.plannedStartAt, agreed.timeZone);
      // 약정 끝의 시간대도 확인하되 현재 시각으로 허용 여부를 추측하지 않는다.
      earlyEndDateInZone(agreed.plannedEndAt, agreed.timeZone);
      setDate(initialDate);
      setConfirmation(Object.freeze({ assignmentId, name: latest.name || "이름 미등록", timeZone: agreed.timeZone, start: agreed.plannedStartAt, end: agreed.plannedEndAt, dailyWage: agreed.dailyWage }));
      opened = true;
    } catch (e) {
      if (!live.current || controller.signal.aborted || lookup.current !== controller) return;
      const failure = e instanceof FarmApplicantError ? new FarmEarlyEndError(e.message, e.status, e.code, false, e.sessionChanged) : new FarmEarlyEndError(e instanceof Error ? e.message : "최신 약정을 확인하지 못했어요. 다시 조회해 주세요.");
      setError(failure); if (failure.sessionChanged) actions.blockSession(failure);
    } finally {
      if (!opened && modalOwners.get(document) === owner) modalOwners.delete(document);
      if (lookup.current === controller) { lookup.current = null; if (live.current) setLoading(false); }
    }
  }
  let actualEndAt: string | null = null, timeError: string | null = null;
  if (confirmation && date && time) {
    try {
      const converted = localEarlyEndAt(date, time, confirmation.timeZone), actual = earlyEndMicros(converted), start = earlyEndMicros(confirmation.start), end = earlyEndMicros(confirmation.end);
      if (actual === null || start === null || end === null || actual < start || actual >= end) throw new Error("실제 종료 시각은 약정 시작 이상·약정 종료 미만으로 입력해 주세요.");
      actualEndAt = converted;
    } catch (e) { timeError = e instanceof Error ? e.message : "종료 시각을 확인해 주세요."; }
  }
  const length = Array.from(normalizeEarlyEndDetail(detail) ?? "").length;
  const valid = actualEndAt !== null && !!reasonCode && (reasonCode !== "WEATHER" || !!weatherReasonCode) && length <= 500;
  async function submit() {
    if (!valid || !actualEndAt || !confirmation || !actions.ready || actions.busy || lookup.current) return;
    try {
      const request = prepareEarlyEnd({ postingId, scheduleId, applicationId, assignmentId: confirmation.assignmentId, timeZone: confirmation.timeZone,
        actualEndAt, reasonCode: reasonCode as EarlyEndReason, weatherReasonCode: weatherReasonCode || null, reasonDetail: detail });
      setConfirmation(null); setError(null); const result = await actions.submit(request); if (result && live.current) onChanged();
    } catch (e) { if (live.current) setError(e instanceof FarmEarlyEndError ? e : new FarmEarlyEndError("종료 시각·사유·설명을 확인해 주세요.")); }
  }
  async function retry() { if (assignmentId === null || !actions.ready || actions.busy) return; const result = await actions.retry(assignmentId); if (result && live.current) onChanged(); }
  const recorded = assignment?.change?.changeType === "EARLY_ENDED" ? assignment.change : null;
  const zone = assignment?.agreedConditions.timeZone ?? entry?.request.timeZone ?? null;
  if (!assignment && !entry) return null;
  return <section ref={panelRef} tabIndex={-1} className="farm-applicant-early-end" aria-label="개인별 조기 종료 기록">
    <h3>조기 종료 기록</h3>
    {!actions.ready ? <><p role="status">로그인 상태를 확인한 뒤 조기 종료를 기록하거나 결과를 확인해 주세요.</p><button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button></> : <>
      {entry?.result && <div className="farm-query-notice" role="status"><p>요청 당시 조기 종료 결과</p><p>조기 종료를 기록했어요. 근무 {entry.result.assignmentId} · 변경 {entry.result.changeId} · 버전 {entry.result.sourceVersion}</p>
        <p>실제 종료: {formatEarlyEndAt(entry.result.effectiveAt, entry.request.timeZone)}</p><p>최초 기록: {formatEarlyEndAt(entry.result.recordedAt, entry.request.timeZone)}</p>
        <p>사유: {reasons[entry.result.reasonCode]}{entry.result.weatherReasonCode ? " · " + weather[entry.result.weatherReasonCode] : ""}</p>{entry.result.reasonDetail && <p className="farm-early-end-description">{entry.result.reasonDetail}</p>}
        <p className="fine">요청 당시 결과예요. 현재 기록은 최신 상세에서 확인해 주세요.</p></div>}
      {recorded && <div className="farm-query-notice"><p>현재 저장된 조기 종료 기록</p><p>실제 종료: {formatEarlyEndAt(recorded.effectiveAt, zone)}</p><p>최초 기록: {formatEarlyEndAt(recorded.recordedAt, zone)}</p>
        <p>{reasons[recorded.reasonCode] ?? "사유 확인 필요"}{recorded.weatherReasonCode ? " · " + (weather[recorded.weatherReasonCode] ?? "세부 사유 확인 필요") : ""}</p>
        {recorded.reasonDetail && <p className="farm-early-end-description">{recorded.reasonDetail}</p>}<p className="fine">기존 기록은 여기서 덮어쓰지 않아요. 사유 수정은 사유 보완 기능에서 진행해야 해요.</p></div>}
      {entry?.error && <div className="farm-auth-error" role="alert"><p>{entry.error.message}</p>{entry.error.status !== null && <p>HTTP {entry.error.status}</p>}</div>}
      {error && <p className="farm-auth-error" role="alert">{error.message}</p>}
      {loading && <p role="status">최신 확정 근무와 약정을 확인하고 있어요.</p>}
      {entry?.phase === "submitting" ? <p role="status">조기 종료 결과를 확인하고 있어요.</p> : <>
        {entry?.unresolved && <p role="alert">조기 종료 여부가 아직 확정되지 않았어요. 최초 종료 시각·사유·설명을 유지해 결과를 확인해 주세요.</p>}
        {(entry?.unresolved || entry?.result) && <button type="button" className="secondary" disabled={actions.busy || loading} onClick={() => { void retry(); }}>같은 내용으로 조기 종료 결과 확인</button>}
        {!entry?.unresolved && !entry?.result && normal && <button type="button" className="secondary" disabled={actions.busy || loading} onClick={event => { void begin(event.currentTarget); }}>조기 종료 기록</button>}
        {!normal && assignment && !recorded && <p className="fine">{assignment.completedAt ? "완료된 근무에는 조기 종료를 기록할 수 없어요." : assignment.change?.changeType === "CANCELLED" ? "취소된 근무에는 조기 종료를 기록할 수 없어요." : "최신 근무 상태를 확인해 주세요."}</p>}
        {entry?.error && <button type="button" className="secondary" onClick={onChanged}>최신 근무 상세 다시 조회</button>}
      </>}
      <p className="fine">일을 시작한 뒤 예정 시각보다 일찍 종료한 경우 기록해요. 직접 입력은 약정 종료 후 24시간까지이며, 이후에는 담당자에게 문의해 주세요.</p>
    </>}
    {confirmation && actions.ready && <div className="modal-shade" onClick={() => setConfirmation(null)}><section ref={dialogRef} className="sheet" role="dialog" aria-modal="true" aria-label="조기 종료 기록 확인" onClick={event => event.stopPropagation()}>
      <h3>{confirmation.name}님의 조기 종료를 기록할까요?</h3>
      <p>약정 근무: {formatEarlyEndAt(confirmation.start, confirmation.timeZone)} ~ {formatEarlyEndAt(confirmation.end, confirmation.timeZone)}</p>
      <p>약정 일급: {confirmation.dailyWage === null ? "기록 확인 필요" : confirmation.dailyWage.toLocaleString("ko-KR") + "원"}</p>
      <p>입력 기준: 약정 시간대 {confirmation.timeZone}. PC 시간대로 해석하지 않아요.</p>
      <form onSubmit={event => { event.preventDefault(); if (valid) void submit(); }}>
        <label>실제 종료 날짜<input type="date" required value={date} onChange={event => { setDate(event.target.value); setError(null); }} /></label>
        <label>실제 종료 시각<input type="time" step="1" required value={time} onChange={event => { setTime(event.target.value); setError(null); }} /></label>
        {timeError && <p role="alert">{timeError}</p>}{actualEndAt && <p role="status">확인할 실제 종료: {formatEarlyEndAt(actualEndAt, confirmation.timeZone)}</p>}
        <label>사유<select required value={reasonCode} onChange={event => { setReasonCode(event.target.value as EarlyEndReason | ""); setWeatherReasonCode(""); setError(null); }}><option value="">사유 선택</option><option value="WEATHER">기상</option><option value="FARM_CIRCUMSTANCES">농장 사정</option><option value="OTHER">기타</option></select></label>
        {reasonCode === "WEATHER" && <label>기상 세부 사유<select required value={weatherReasonCode} onChange={event => { setWeatherReasonCode(event.target.value as EarlyEndWeather | ""); setError(null); }}><option value="">세부 사유 선택</option><option value="RAIN">비</option><option value="WIND">강풍</option><option value="HEAT">폭염</option><option value="OTHER">기타</option></select></label>}
        <label>상세 설명 (선택)<textarea value={detail} aria-invalid={length > 500} onChange={event => { setDetail(event.target.value); setError(null); }} /></label>
        <p className="fine">앞뒤 공백 정리 후 {length}/500자</p>{length > 500 && <p role="alert">상세 설명을 500자 이하로 줄여 주세요.</p>}
        <p>이 날짜의 한 사람만 기록해요. 다른 근로자와 모집 상태는 변경하지 않아요. 미래 시각·시작 여부·입력 기한은 서버가 최종 확인해요.</p>
        {error && <p role="alert">{error.message}</p>}
        <button type="button" className="secondary" onClick={() => setConfirmation(null)}>돌아가기</button>
        <button type="submit" className="primary" disabled={!valid || actions.busy}>조기 종료 기록 확정</button>
      </form>
    </section></div>}
  </section>;
}
