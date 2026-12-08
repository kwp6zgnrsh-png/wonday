import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { FarmApplicantError, getApplicantDetail } from "../api/farmApplicantApi";
import type { ApplicantDetail } from "../api/farmApplicantApi";
import { FarmWorkCompletionError, prepareCompletion } from "../api/farmWorkCompletionApi";
import type { CompletionRequest } from "../api/farmWorkCompletionApi";
import { workCompletionKey } from "../hooks/useFarmWorkCompletion";
import type { FarmWorkCompletion } from "../hooks/useFarmWorkCompletion";
import { earlyEndMicros, formatEarlyEndAt } from "../model/farmEarlyEndTime";
import { farmEmployerModalOwners as modalOwners } from "../model/farmEmployerModalOwners";
import FarmSalaryPaymentPanel from './FarmSalaryPaymentPanel';

type Confirmation = { request: CompletionRequest; name: string; workDate: string | null; start: string | null; end: string; dailyWage: number | null };
export default function FarmApplicantCompletion({ memberId, postingId, scheduleId, applicationId, applicant, detailGeneration, actions, onChanged, onCheckSession }: {
  memberId: number; postingId: number; scheduleId: number; applicationId: number; applicant: ApplicantDetail | null;
  detailGeneration: object; actions: FarmWorkCompletion; onChanged: () => void; onCheckSession: () => void;
}) {
  const saved = Object.values(actions.states).find(entry => entry.request.postingId === postingId && entry.request.scheduleId === scheduleId && entry.request.applicationId === applicationId);
  const assignment = applicant?.assignment;
  const scope = `${memberId}:${postingId}:${scheduleId}:${applicationId}`;
  // 표시용 자료가 가려져도 요청 수명에 쓰는 식별자만 유지한다. 이름·약정·결과는 캐시하지 않는다.
  // undefined는 일시적인 자료 부재, null은 최신 상세에서 확정 근무가 없음을 확인한 경우다.
  const observedId = applicant ? applicant.assignment?.assignmentId ?? null : undefined;
  const initialId = observedId !== undefined ? observedId : saved?.request.assignmentId ?? null;
  const [target, setTarget] = useState<{ scope: string; assignmentId: number | null }>(() => ({ scope, assignmentId: initialId }));
  if (target.scope !== scope || observedId !== undefined && target.assignmentId !== observedId) {
    setTarget({ scope, assignmentId: target.scope !== scope ? initialId : observedId ?? null });
  }
  const assignmentId = observedId !== undefined ? observedId : target.scope === scope ? target.assignmentId : initialId;
  const key = assignmentId === null ? null : workCompletionKey(memberId, assignmentId), entry = key ? actions.states[key] : undefined;
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null);
  const [error, setError] = useState<FarmWorkCompletionError | null>(null), [loading, setLoading] = useState(false);
  const lookup = useRef<AbortController | null>(null), live = useRef(false), modalOwner = useRef({});
  const actionsRef = useRef(actions);
  useLayoutEffect(() => { actionsRef.current = actions; }, [actions]);
  const panelRef = useRef<HTMLElement | null>(null), dialogRef = useRef<HTMLElement | null>(null), triggerRef = useRef<HTMLButtonElement | null>(null);
  const cancel = actions.cancel;
  // 상세 재조회는 준비 GET·확인창만 폐기한다. 이미 전송한 완료 요청의 수명은 건드리지 않는다.
  useLayoutEffect(() => {
    const owner = modalOwner.current;
    return () => {
      lookup.current?.abort(); lookup.current = null;
      setLoading(false); setConfirmation(null); setError(null);
      if (modalOwners.get(document) === owner) modalOwners.delete(document);
    };
  }, [detailGeneration, applicant?.status, assignment?.change, assignment?.completedAt]);
  useEffect(() => {
    live.current = true; const owner = modalOwner.current;
    const hide = () => {
      lookup.current?.abort(); lookup.current = null; setLoading(false); setConfirmation(null); setError(null);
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
    const background: Array<{ node: HTMLElement; inert: boolean }> = [];
    let branch = dialog.parentElement;
    while (branch && branch !== document.body) {
      for (const sibling of Array.from(branch.parentElement?.children ?? [])) {
        if (sibling !== branch && sibling instanceof HTMLElement) {
          background.push({ node: sibling, inert: sibling.hasAttribute("inert") }); sibling.setAttribute("inert", "");
        }
      }
      branch = branch.parentElement;
    }
    const buttons = () => Array.from(dialog.querySelectorAll<HTMLButtonElement>("button:not(:disabled)"));
    const focus = (event: FocusEvent) => { if (event.target instanceof window.Node && !dialog.contains(event.target)) buttons()[0]?.focus(); };
    const keyboard = (event: KeyboardEvent) => {
      if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); setConfirmation(null); }
      if (event.key === "Tab") {
        event.preventDefault(); const list = buttons(); if (!list.length) { dialog.focus(); return; }
        const index = list.indexOf(document.activeElement as HTMLButtonElement);
        list[(index + (event.shiftKey ? -1 : 1) + list.length) % list.length].focus();
      }
    };
    document.addEventListener("focusin", focus, true); document.addEventListener("keydown", keyboard, true); buttons()[0]?.focus();
    return () => {
      document.removeEventListener("focusin", focus, true); document.removeEventListener("keydown", keyboard, true);
      for (const item of background) if (!item.inert) item.node.removeAttribute("inert");
      if (modalOwners.get(document) === owner) modalOwners.delete(document);
      if (document.visibilityState !== "hidden") {
        if (trigger?.isConnected && !trigger.disabled) trigger.focus(); else if (panel?.isConnected) panel.focus();
      }
    };
  }, [confirmation, actions.ready]);
  const normal = applicant?.status === "SELECTED" && !!assignment && !assignment.change && !assignment.completedAt;
  const recorded = assignment?.completedAt ?? null;
  async function begin(button: HTMLButtonElement) {
    if (assignmentId === null || !assignment || assignment.change || !normal && !recorded || !actions.ready || actions.busy || lookup.current ||
      entry?.unresolved || entry?.result || modalOwners.has(document) || document.querySelector('[role="dialog"][aria-modal="true"]') || document.visibilityState === "hidden") return;
    const owner = modalOwner.current; modalOwners.set(document, owner); triggerRef.current = button;
    const controller = new AbortController(); lookup.current = controller;
    const timer = globalThis.setTimeout(() => controller.abort(), 20000);
    let opened = false; setLoading(true); setError(null);
    try {
      const latest = await getApplicantDetail(memberId, postingId, scheduleId, applicationId, controller.signal);
      if (!live.current || controller.signal.aborted || lookup.current !== controller) return;
      if (!actionsRef.current.ready || actionsRef.current.busy || modalOwners.get(document) !== owner) return;
      const current = latest.assignment;
      if (!current || current.assignmentId !== assignmentId || current.change || latest.status !== "SELECTED") {
        setError(new FarmWorkCompletionError("근무 상태가 변경됐어요. 최신 상세의 취소·조기 종료 기록을 확인해 주세요.")); onChanged(); return;
      }
      const agreed = current.agreedConditions;
      const request = prepareCompletion({ postingId, scheduleId, applicationId, assignmentId, timeZone: agreed.timeZone ?? "" });
      if (current.completedAt) {
        // 이미 완료된 근무는 새 완료 확인창 없이 명시적으로 최초 완료 결과만 확인한다.
        const result = await actionsRef.current.submit(request); if (result && live.current) onChanged(); return;
      }
      if (earlyEndMicros(agreed.plannedEndAt) === null || !agreed.plannedEndAt) throw new FarmWorkCompletionError("약정 종료 시각을 확인할 수 없어요. 최신 상세를 확인해 주세요.");
      if (document.querySelector('[role="dialog"][aria-modal="true"]')) return;
      setConfirmation({ request, name: latest.name || "이름 미등록", workDate: agreed.workDate,
        start: agreed.plannedStartAt, end: agreed.plannedEndAt, dailyWage: agreed.dailyWage }); opened = true;
    } catch (failure) {
      if (!live.current || lookup.current !== controller) return;
      const value = failure instanceof FarmWorkCompletionError ? failure : failure instanceof FarmApplicantError
        ? new FarmWorkCompletionError(failure.message, failure.status, failure.code, false, failure.sessionChanged)
        : new FarmWorkCompletionError("최신 확정 근무를 확인하지 못했어요. 다시 조회해 주세요.");
      setError(value); if (value.sessionChanged) actions.blockSession(value);
    } finally {
      globalThis.clearTimeout(timer);
      if (!opened && lookup.current === controller && modalOwners.get(document) === owner) modalOwners.delete(document);
      if (lookup.current === controller) { lookup.current = null; if (live.current) setLoading(false); }
    }
  }
  async function submit() {
    if (!confirmation || !actions.ready || actions.busy || lookup.current) return;
    const request = confirmation.request; setConfirmation(null); setError(null);
    const result = await actions.submit(request); if (result && live.current) onChanged();
  }
  async function retry() {
    if (assignmentId === null || !actions.ready || actions.busy || lookup.current) return;
    const result = await actions.retry(assignmentId); if (result && live.current) onChanged();
  }
  if (assignmentId === null) return null;
  const zone = assignment?.agreedConditions.timeZone ?? entry?.request.timeZone ?? null;
  return <section ref={panelRef} tabIndex={-1} className="farm-applicant-completion" aria-label="개인별 근무 완료">
    <h3>근무 완료</h3><p className="farm-stage-label">확정 근무의 완료 기록</p>
    {!actions.ready ? <><p role="status">로그인 상태를 확인한 뒤 근무를 완료하거나 결과를 확인해 주세요.</p>
      {actions.sessionError && <p role="alert">{actions.sessionError.message}</p>}
      <button type="button" className="secondary" onClick={actions.recheckSession}>로그인 상태 확인</button></> : <>
      {entry?.result && <div className="farm-query-notice" role="status"><p>서버에서 완료를 확인했어요. 확정 근무 {entry.result.assignmentId}</p>
        <p>최초 완료 일시: {formatEarlyEndAt(entry.result.completedAt, entry.request.timeZone)}</p></div>}
      {recorded && !entry?.result && <p className="farm-query-notice">저장된 완료 일시: {formatEarlyEndAt(recorded, zone)}</p>}
      {entry?.error && <div className="farm-auth-error" role="alert"><p>{entry.error.message}</p>{entry.error.status !== null && <p>HTTP {entry.error.status}</p>}</div>}
      {error && <p className="farm-auth-error" role="alert">{error.message}</p>}
      {loading && <p role="status">최신 확정 근무와 약정을 확인하고 있어요.</p>}
      {entry?.phase === "submitting" ? <p role="status">근무 완료 결과를 확인하고 있어요.</p> : <>
        {entry?.unresolved && <p role="alert">완료 여부가 미확정이에요. 새 완료 처리 대신 같은 근무로 결과를 확인해 주세요.</p>}
        {(entry?.unresolved || entry?.result) && <button type="button" className="secondary" disabled={actions.busy || loading} onClick={() => { void retry(); }}>같은 근무로 완료 결과 확인</button>}
        {!entry?.unresolved && !entry?.result && (normal || recorded) && <button type="button" className={recorded ? "secondary" : "primary"} disabled={actions.busy || loading} onClick={event => { void begin(event.currentTarget); }}>{recorded ? "기존 완료 결과 확인" : "근무 완료 처리"}</button>}
        {!normal && !recorded && assignment?.change && <p className="fine">취소·조기 종료된 근무는 정상 완료로 변경하지 않아요.</p>}
        {(error || entry?.error) && <button type="button" className="secondary" onClick={onChanged}>최신 근무 상세 다시 조회</button>}
      </>}
      <p className="fine">약정 종료 시각 이후에 완료할 수 있어요. 근무가 완료되면 연결한 계좌로 급여 지급을 시작해요. 실제 지급 여부는 아래 지급 내역에서 확인해 주세요. 완료 취소·정정은 제공하지 않아요.</p>
      {applicant && (recorded || entry?.result) && <FarmSalaryPaymentPanel key={memberId + ':' + assignmentId} memberId={memberId} role="EMPLOYER" assignmentId={assignmentId} onCheckSession={onCheckSession} />}
    </>}
    {confirmation && actions.ready && <div className="modal-shade" onClick={() => setConfirmation(null)}><section ref={dialogRef} tabIndex={-1} className="sheet" role="dialog" aria-modal="true" aria-label="근무 완료 확인" onClick={event => event.stopPropagation()}>
      <h3>{confirmation.name}님의 근무를 완료할까요?</h3>
      <p>근무일: {confirmation.workDate ?? "기록 확인 필요"}</p>
      <p>약정 근무: {formatEarlyEndAt(confirmation.start, confirmation.request.timeZone)} ~ {formatEarlyEndAt(confirmation.end, confirmation.request.timeZone)}</p>
      <p>약정 일급: {confirmation.dailyWage === null ? "기록 확인 필요" : confirmation.dailyWage.toLocaleString("ko-KR") + "원"}</p>
      <p>이 날짜의 한 사람만 완료해요. 다른 근로자와 모집 조건은 변경하지 않아요.</p>
      <p>확정하면 근무 완료와 함께 급여 지급을 시작해요. 고용주의 출금 계좌에서 근로자의 수령 계좌로 이체하며, 결과는 지급 내역에서 확인할 수 있어요. 완료 취소·정정은 제공하지 않아요.</p>
      <div className="farm-salary-actions"><button type="button" className="secondary" onClick={() => setConfirmation(null)}>돌아가기</button>
        <button type="button" className="primary" disabled={actions.busy} onClick={() => { void submit(); }}>근무 완료 확정</button></div>
    </section></div>}
  </section>;
}
