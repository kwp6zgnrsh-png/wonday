import { useEffect, useRef, useState } from "react";
import { FarmApplicantError, getApplicantDetail } from "../api/farmApplicantApi";
import type { ApplicantDetail } from "../api/farmApplicantApi";
import { FarmWorkCancellationError, normalizeCancellationDetail, prepareWorkCancellation } from "../api/farmWorkCancellationApi";
import type { CancellationReason, CancellationWeather, CancellationScope } from "../api/farmWorkCancellationApi";
import { workCancellationKey } from "../hooks/useFarmWorkCancellation";
import type { FarmWorkCancellation } from "../hooks/useFarmWorkCancellation";
import { farmEmployerModalOwners as modalOwners } from "../model/farmEmployerModalOwners";

const reasonNames: Record<string, string> = { WEATHER: "기상", FARM_CIRCUMSTANCES: "농장 사정", OTHER: "기타" };
const weatherNames: Record<string, string> = { RAIN: "비", WIND: "강풍", HEAT: "폭염", OTHER: "기타" };
const at = (value: string | null) => value ? new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", dateStyle: "medium", timeStyle: "short" }).format(new Date(value)) : "기록 확인 필요";
type Confirmation = Readonly<CancellationScope & { name: string; workDate: string | null; start: string | null; end: string | null; dailyWage: number | null }>;

export default function FarmApplicantCancellation({ memberId, postingId, scheduleId, applicationId, applicant, actions, onChanged, onCheckSession }: {
  memberId: number; postingId: number; scheduleId: number; applicationId: number; applicant: ApplicantDetail | null;
  actions: FarmWorkCancellation; onChanged: () => void; onCheckSession: () => void;
}) {
  const saved = Object.values(actions.states).find(entry => entry.request.postingId === postingId && entry.request.scheduleId === scheduleId && entry.request.applicationId === applicationId);
  const assignment = applicant?.assignment;
  const assignmentId = assignment?.assignmentId ?? saved?.request.assignmentId ?? null;
  const key = assignmentId === null ? null : workCancellationKey(memberId, assignmentId);
  const entry = key ? actions.states[key] : undefined;
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null);
  const [reasonCode, setReasonCode] = useState<CancellationReason | "">("");
  const [weatherReasonCode, setWeatherReasonCode] = useState<CancellationWeather | "">("");
  const [reasonDetail, setReasonDetail] = useState("");
  const [loading, setLoading] = useState(false), [error, setError] = useState<FarmWorkCancellationError | null>(null);
  const root = useRef<HTMLElement | null>(null), dialog = useRef<HTMLElement | null>(null), trigger = useRef<HTMLButtonElement | null>(null);
  const lookup = useRef<AbortController | null>(null), live = useRef(false), modalOwner = useRef({});
  const cancel = actions.cancel;

  useEffect(() => {
    live.current = true; const owner = modalOwner.current;
    const hide = () => {
      lookup.current?.abort(); lookup.current = null; setLoading(false); setConfirmation(null); setError(null);
      if (key) cancel(key);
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
    if (!confirmation || !actions.ready || !dialog.current) return;
    const sheet = dialog.current, panel = root.current, button = trigger.current, owner = modalOwner.current;
    modalOwners.set(document, owner);
    const background: Array<{ node: HTMLElement; inert: boolean }> = [];
    let branch = sheet.parentElement;
    while (branch && branch !== document.body) {
      for (const sibling of Array.from(branch.parentElement?.children ?? [])) {
        if (sibling !== branch && sibling instanceof HTMLElement) { background.push({ node: sibling, inert: sibling.hasAttribute("inert") }); sibling.setAttribute("inert", ""); }
      }
      branch = branch.parentElement;
    }
    const fields = () => Array.from(sheet.querySelectorAll<HTMLElement>("button:not(:disabled),select:not(:disabled),textarea:not(:disabled),input:not(:disabled)"));
    const focus = (event: FocusEvent) => { if (event.target instanceof window.Node && !sheet.contains(event.target)) fields()[0]?.focus(); };
    const keyboard = (event: KeyboardEvent) => {
      if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); setConfirmation(null); }
      if (event.key === "Tab") {
        const choices = fields(); if (!choices.length) return;
        const index = choices.indexOf(document.activeElement as HTMLElement);
        event.preventDefault(); choices[(index + (event.shiftKey ? -1 : 1) + choices.length) % choices.length].focus();
      }
    };
    document.addEventListener("focusin", focus, true); document.addEventListener("keydown", keyboard, true); fields()[0]?.focus();
    return () => {
      document.removeEventListener("focusin", focus, true); document.removeEventListener("keydown", keyboard, true);
      for (const item of background) if (!item.inert) item.node.removeAttribute("inert");
      if (modalOwners.get(document) === owner) modalOwners.delete(document);
      if (button?.isConnected && !button.disabled) button.focus(); else if (panel?.isConnected) panel.focus();
    };
  }, [confirmation, actions.ready]);

  const isNormal = applicant?.status === "SELECTED" && !!assignment && !assignment.completedAt && !assignment.change;
  async function begin(button: HTMLButtonElement) {
    if (!isNormal || assignmentId === null || !actions.ready || actions.busy || lookup.current || modalOwners.has(document) || entry?.unresolved || entry?.result || document.visibilityState === "hidden") return;
    trigger.current = button; const owner = modalOwner.current; modalOwners.set(document, owner);
    const controller = new AbortController(); lookup.current = controller;
    // 같은 고용주가 확인된 403은 입력 오류가 아니다. 새 보안 확인 전에 작성 내용을 복구한다.
    const rejectedInput = entry?.error?.code === "CANCELLATION_REQUEST_FORBIDDEN" && !entry.unresolved && !entry.result ? entry.request : null;
    let opened = false; setLoading(true); setError(null); setReasonCode(rejectedInput?.reasonCode ?? ""); setWeatherReasonCode(rejectedInput?.weatherReasonCode ?? ""); setReasonDetail(rejectedInput?.reasonDetail ?? "");
    try {
      // 재인증 후에도 최신 상세에서 대상과 약정을 다시 확인하며, 자동 POST는 하지 않는다.
      const latest = await getApplicantDetail(memberId, postingId, scheduleId, applicationId, controller.signal);
      if (!live.current || controller.signal.aborted || lookup.current !== controller) return;
      const current = latest.assignment;
      if (latest.status !== "SELECTED" || !current || current.assignmentId !== assignmentId || current.completedAt || current.change) {
        setError(new FarmWorkCancellationError("근무 상태가 변경됐어요. 최신 상세에서 취소·조기 종료·완료 기록을 확인해 주세요."));
        onChanged(); return;
      }
      const agreed = current.agreedConditions;
      setConfirmation(Object.freeze({ postingId, scheduleId, applicationId, assignmentId, name: latest.name || "이름 미등록",
        workDate: agreed.workDate, start: agreed.plannedStartAt, end: agreed.plannedEndAt, dailyWage: agreed.dailyWage }));
      opened = true;
    } catch (failure) {
      if (!live.current || controller.signal.aborted || lookup.current !== controller) return;
      const next = failure instanceof FarmApplicantError ? new FarmWorkCancellationError(failure.message, failure.status, failure.code, false, failure.sessionChanged) : new FarmWorkCancellationError("최신 약정 상세를 확인하지 못했어요. 다시 시도해 주세요.");
      setError(next); if (next.sessionChanged) actions.blockSession(next);
    } finally {
      if (!opened && modalOwners.get(document) === owner) modalOwners.delete(document);
      if (lookup.current === controller) { lookup.current = null; if (live.current) setLoading(false); }
    }
  }
  async function submit() {
    if (!confirmation || !actions.ready || actions.busy || lookup.current) return;
    try {
      const request = prepareWorkCancellation({ ...confirmation, reasonCode: reasonCode as CancellationReason, weatherReasonCode: weatherReasonCode || null, reasonDetail });
      setConfirmation(null); setError(null);
      const result = await actions.submit(request); if (result && live.current) onChanged();
    } catch (failure) { if (live.current) setError(failure instanceof FarmWorkCancellationError ? failure : new FarmWorkCancellationError("사유·설명을 확인해 주세요.")); }
  }
  async function retry() {
    if (assignmentId === null || actions.busy || !actions.ready) return;
    const result = await actions.retry(assignmentId); if (result && live.current) onChanged();
  }
  const length = Array.from(normalizeCancellationDetail(reasonDetail) ?? "").length;
  const valid = !!reasonCode && (reasonCode !== "WEATHER" || !!weatherReasonCode) && length <= 500;
  const recorded = assignment?.change?.changeType === "CANCELLED" ? assignment.change : null;
  if (!assignment && !entry) return null;
  return <section ref={root} tabIndex={-1} className="farm-applicant-cancellation" aria-label="개인별 확정 근무 취소">
    <h3>개인별 근무 취소</h3>
    {!actions.ready ? <><p role="status">로그인 상태를 확인한 뒤 취소 결과를 확인하거나 진행해 주세요.</p><button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button></> : <>
      {entry?.result && <div className="farm-query-notice" role="status"><p>요청 당시 개인별 취소 결과</p><p>취소를 완료했어요. 근무 {entry.result.assignmentId} · 변경 {entry.result.changeId} · 버전 {entry.result.sourceVersion}</p>
        <p>취소 사유: {reasonNames[entry.result.reasonCode]}{entry.result.weatherReasonCode ? " · " + weatherNames[entry.result.weatherReasonCode] : ""}</p>
        {entry.result.reasonDetail && <p className="farm-cancellation-description">{entry.result.reasonDetail}</p>}<p>취소일시: {at(entry.result.effectiveAt)}</p>
        <p className="fine">다른 근로자와 모집 상태는 유지돼요. 현재 기록은 최신 상세에서 확인해 주세요.</p></div>}
      {recorded && <div className="farm-query-notice"><p>현재 저장된 취소 기록</p><p>{reasonNames[recorded.reasonCode] ?? "사유 확인 필요"}{recorded.weatherReasonCode ? " · " + (weatherNames[recorded.weatherReasonCode] ?? "세부 사유 확인 필요") : ""}</p>
        {recorded.reasonDetail && <p className="farm-cancellation-description">{recorded.reasonDetail}</p>}<p>취소일시: {at(recorded.effectiveAt)}</p><p className="fine">기존 취소의 사유 수정은 사유 보완 기능에서 진행해야 해요.</p></div>}
      {entry?.error && <div className="farm-auth-error" role="alert"><p>{entry.error.message}</p>{entry.error.status !== null && <p>HTTP {entry.error.status}</p>}</div>}
      {error && <p className="farm-auth-error" role="alert">{error.message}</p>}
      {loading && <p role="status">최신 확정 근무와 약정 조건을 확인하고 있어요.</p>}
      {entry?.phase === "submitting" ? <p role="status">개인별 취소 결과를 확인하고 있어요.</p> : <>
        {entry?.unresolved && <p role="alert">취소 여부가 아직 확정되지 않았어요. 최초 사유·설명을 유지해 같은 요청으로 확인해 주세요.</p>}
        {(entry?.unresolved || entry?.result) && <button type="button" className="secondary" disabled={actions.busy || loading} onClick={() => { void retry(); }}>같은 내용으로 취소 결과 확인</button>}
        {!entry?.unresolved && !entry?.result && isNormal && <button type="button" className="secondary farm-cancellation-trigger" disabled={actions.busy || loading} onClick={event => { void begin(event.currentTarget); }}>이 근로자 근무 취소</button>}
        {!isNormal && assignment && !recorded && <p className="fine">{assignment.completedAt ? "완료된 근무는 취소할 수 없어요." : assignment.change?.changeType === "EARLY_ENDED" ? "조기 종료된 근무는 시작 전 취소할 수 없어요." : "최신 근무 상태를 확인해 주세요."}</p>}
        {entry?.error && <button type="button" className="secondary" onClick={onChanged}>최신 근무 상세 다시 조회</button>}
      </>}
      <p className="fine">이 날짜의 해당 근로자 근무만 취소해요. 다른 근로자와 모집 상태는 유지돼요. 최종 가능 여부는 서버가 약정 시작 시각으로 판단해요.</p>
    </>}
    {confirmation && actions.ready && <div className="modal-shade" onClick={() => setConfirmation(null)}><section ref={dialog} className="sheet" role="dialog" aria-modal="true" aria-label="개인별 근무 취소 확인" onClick={event => event.stopPropagation()}>
      <h3>{confirmation.name}님의 {confirmation.workDate ?? "해당 날짜"} 근무를 취소할까요?</h3>
      <p>약정 근무: {at(confirmation.start)} ~ {at(confirmation.end)}</p><p>약정 일급: {confirmation.dailyWage === null ? "기록 확인 필요" : confirmation.dailyWage.toLocaleString("ko-KR") + "원"}</p>
      <p>이 날짜의 한 사람만 취소해요. 다른 근로자와 모집 상태는 변경하지 않아요.</p>
      <form onSubmit={event => { event.preventDefault(); if (valid) void submit(); }}>
        <label>취소 사유<select required value={reasonCode} onChange={event => { setReasonCode(event.target.value as CancellationReason | ""); setWeatherReasonCode(""); setError(null); }}><option value="">사유 선택</option><option value="WEATHER">기상</option><option value="FARM_CIRCUMSTANCES">농장 사정</option><option value="OTHER">기타</option></select></label>
        {reasonCode === "WEATHER" && <label>기상 세부 사유<select required value={weatherReasonCode} onChange={event => { setWeatherReasonCode(event.target.value as CancellationWeather | ""); setError(null); }}><option value="">세부 사유 선택</option><option value="RAIN">비</option><option value="WIND">강풍</option><option value="HEAT">폭염</option><option value="OTHER">기타</option></select></label>}
        <label>상세 설명 (선택)<textarea value={reasonDetail} aria-invalid={length > 500} onChange={event => { setReasonDetail(event.target.value); setError(null); }} /></label>
        <p className="fine">앞뒤 공백 정리 후 {length}/500자</p>{length > 500 && <p role="alert">상세 설명을 500자 이하로 줄여 주세요.</p>}
        {error && <p role="alert">{error.message}</p>}
        <button type="button" className="secondary" onClick={() => setConfirmation(null)}>돌아가기</button>
        <button type="submit" className="primary farm-cancellation-confirm" disabled={!valid || actions.busy}>이 근로자 근무 취소 확정</button>
      </form>
    </section></div>}
  </section>;
}
