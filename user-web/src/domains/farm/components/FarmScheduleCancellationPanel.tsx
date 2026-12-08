import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import { FarmScheduleCancellationError, getScheduleCancellationPreview, prepareScheduleCancellation } from "../api/farmScheduleCancellationApi";
import type { ScheduleCancellationPreview } from "../api/farmScheduleCancellationApi";
import { scheduleHasStarted } from "../model/farmScheduleUpdateModel";
import { scheduleCancellationBlocked, scheduleCancellationGuidance } from "../model/farmScheduleCancellationModel";
import { farmEmployerModalOwners } from "../model/farmEmployerModalOwners";
import { timeRange } from "../model/farmJobPresentation";
import { scheduleCancellationKey } from "../hooks/useFarmScheduleCancellation";
import type { FarmScheduleCancellation } from "../hooks/useFarmScheduleCancellation";

const cancelledAt = (value: string | null) => value === null ? "기존 기록에 시각이 없어요."
  : new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", dateStyle: "medium", timeStyle: "short" }).format(new Date(value)) + " (한국 시간)";

export default function FarmScheduleCancellationPanel({ memberId, postingId, scheduleId, snapshot, sourceLoading, actions, onChanged }: {
  memberId: number; postingId: number; scheduleId: number; snapshot: ScheduleCancellationPreview; sourceLoading: boolean;
  actions: FarmScheduleCancellation; onChanged: () => void;
}) {
  const key = scheduleCancellationKey(memberId, postingId, scheduleId), entry = actions.states[key];
  const [confirmation, setConfirmation] = useState<ScheduleCancellationPreview | null>(null);
  const [loading, setLoading] = useState(false);
  const [retrying, setRetrying] = useState(false);
  const snapshotRef = useRef(snapshot);
  const [observation, setObservation] = useState<{ latest: ScheduleCancellationPreview; source: ScheduleCancellationPreview } | null>(null);
  const [error, setError] = useState<FarmScheduleCancellationError | null>(null);
  const live = useRef(false), sequence = useRef(0), epoch = useRef(0), owner = useRef({});
  const lookup = useRef<AbortController | null>(null), actionsRef = useRef(actions);
  const root = useRef<HTMLElement>(null), dialog = useRef<HTMLElement>(null), trigger = useRef<HTMLButtonElement | null>(null);
  const writing = useRef(false);
  useLayoutEffect(() => { actionsRef.current = actions; }, [actions]);
  useLayoutEffect(() => { snapshotRef.current = snapshot; }, [snapshot]);
  const releaseOwner = useCallback(() => { if (farmEmployerModalOwners.get(document) === owner.current) farmEmployerModalOwners.delete(document); }, []);
  const close = useCallback(() => {
    epoch.current++; sequence.current++; lookup.current?.abort(); lookup.current = null;
    setLoading(false); setConfirmation(null); releaseOwner();
  }, [releaseOwner]);
  useEffect(() => {
    live.current = true; const token = owner.current;
    const hide = () => { close(); setError(null); setObservation(null); };
    const visibility = () => { if (document.visibilityState === "hidden") hide(); };
    window.addEventListener("blur", hide); window.addEventListener("pagehide", hide);
    document.addEventListener("visibilitychange", visibility);
    return () => {
      live.current = false; close();
      actionsRef.current.cancel(key);
      if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
      window.removeEventListener("blur", hide); window.removeEventListener("pagehide", hide);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [key, close]);
  // 포커스 복귀의 세션 확인 중에도 이미 전송한 POST는 중단하지 않는다.
  useLayoutEffect(() => {
    return () => { close(); setError(null); setObservation(null); };
  }, [actions.ready, close]);
  // 부모 재조회는 준비 GET·확인창만 무효화하고 전송한 POST는 유지한다.
  useLayoutEffect(() => {
    return () => { close(); };
  }, [postingId, scheduleId, sourceLoading, snapshot.posting, snapshot.asOf, close]);
  useEffect(() => {
    if (!confirmation || !actions.ready || !dialog.current) return;
    const element = dialog.current, token = owner.current, button = trigger.current, panel = root.current;
    farmEmployerModalOwners.set(document, token);
    const background: Array<{ node: HTMLElement; was: boolean }> = [];
    let branch = element.parentElement;
    while (branch && branch !== document.body) {
      for (const sibling of Array.from(branch.parentElement?.children ?? []))
        if (sibling !== branch && sibling instanceof HTMLElement) {
          background.push({ node: sibling, was: sibling.hasAttribute("inert") }); sibling.setAttribute("inert", "");
        }
      branch = branch.parentElement;
    }
    const fields = () => Array.from(element.querySelectorAll<HTMLButtonElement>("button:not(:disabled)"));
    const focusFirst = () => (fields()[0] ?? element).focus();
    const focusin = (event: FocusEvent) => { if (event.target instanceof Node && !element.contains(event.target)) focusFirst(); };
    const keyboard = (event: KeyboardEvent) => {
      if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); close(); }
      if (event.key === "Tab") {
        event.preventDefault(); const list = fields(), index = list.indexOf(document.activeElement as HTMLButtonElement);
        if (list.length) list[(index + (event.shiftKey ? -1 : 1) + list.length) % list.length].focus(); else element.focus();
      }
    };
    document.addEventListener("keydown", keyboard, true); document.addEventListener("focusin", focusin, true); focusFirst();
    return () => {
      document.removeEventListener("keydown", keyboard, true); document.removeEventListener("focusin", focusin, true);
      for (const item of background) if (!item.was) item.node.removeAttribute("inert");
      if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
      if (document.visibilityState !== "hidden") {
        if (button?.isConnected && !button.disabled) button.focus(); else if (panel?.isConnected) panel.focus();
      }
    };
  }, [confirmation, actions.ready, close]);
  async function load(button?: HTMLButtonElement) {
    if (!actionsRef.current.ready || actionsRef.current.busy || sourceLoading || lookup.current ||
      farmEmployerModalOwners.has(document) || document.querySelector('[role="dialog"][aria-modal="true"]')) return;
    if (button && (entry?.unresolved || entry?.result || entry?.observedRemoved)) return;
    const controller = new AbortController(), attempt = ++sequence.current, token = owner.current;
    lookup.current = controller; setLoading(true); setError(null);
    if (button) { trigger.current = button; farmEmployerModalOwners.set(document, token); }
    let opened = false;
    try {
      const latest = await getScheduleCancellationPreview(memberId, postingId, scheduleId, controller.signal);
      if (!live.current || sequence.current !== attempt || controller.signal.aborted || !actionsRef.current.ready || actionsRef.current.busy) return;
      actionsRef.current.observe(latest);
      if (latest.schedule.status === "REMOVED") {
        setObservation({ latest, source: snapshot });
        onChanged(); return;
      }
      if (!button) {
        setObservation({ latest, source: snapshot });
        onChanged(); return;
      }
      const blocked = scheduleCancellationBlocked(latest);
      if (blocked) { setObservation({ latest, source: snapshot }); onChanged(); return; }
      setObservation({ latest, source: snapshot });
      setConfirmation(latest); opened = true;
    } catch (failure) {
      if (!live.current || sequence.current !== attempt || controller.signal.aborted) return;
      const e = failure instanceof FarmScheduleCancellationError ? failure : new FarmScheduleCancellationError("최신 일정을 확인하지 못했어요.");
      setError(e); if (e.sessionChanged) actionsRef.current.blockSession(e);
    } finally {
      if (lookup.current === controller) { lookup.current = null; if (live.current) setLoading(false); }
      if (!opened && sequence.current === attempt && farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
    }
  }
  async function submit() {
    if (!confirmation || !actionsRef.current.ready || actionsRef.current.busy || sourceLoading || writing.current) return;
    const currentEpoch = epoch.current;
    writing.current = true; setError(null);
    try {
      const request = prepareScheduleCancellation({ postingId, scheduleId, expectedTermsVersion: confirmation.schedule.termsVersion });
      const result = await actionsRef.current.submit(request);
      if (!live.current) return;
      if (currentEpoch === epoch.current) close();
      if (result) onChanged();
    } catch (failure) {
      if (live.current) setError(failure instanceof FarmScheduleCancellationError ? failure : new FarmScheduleCancellationError("일정과 조건 버전을 확인해 주세요."));
    } finally { writing.current = false; }
  }
  async function retry() {
    if (!actionsRef.current.ready || actionsRef.current.busy || lookup.current || writing.current) return;
    writing.current = true; setRetrying(true); setError(null);
    // 현재 부모 자료에 연결된 최신 차단만 보존하고, 새 부모 조회로 대체된 안내는 정리한다.
    setObservation(current => current && current.source.posting === snapshot.posting && current.source.asOf === snapshot.asOf
      && scheduleCancellationBlocked(current.latest) ? current : null);
    try { const result = await actionsRef.current.retry(postingId, scheduleId); if (live.current && result) onChanged(); }
    finally {
      writing.current = false;
      if (live.current) {
        // 시작 시점이 아닌 완료 시점의 부모 자료로 오래된 관찰을 정리한다.
        setObservation(current => current && current.source.posting === snapshotRef.current.posting && current.source.asOf === snapshotRef.current.asOf
          ? current : null);
        setRetrying(false);
      }
    }
  }
  // 대기 중 부모가 바뀌어도 판정과 안내 모두 현재 자료에 연결된 관찰만 사용한다.
  const currentObservation = observation && observation.source.posting === snapshot.posting && observation.source.asOf === snapshot.asOf
    ? observation : null;
  const observedSnapshot = currentObservation?.latest ?? snapshot;
  const blocked = scheduleCancellationBlocked(observedSnapshot);
  const startedNotice = observedSnapshot.schedule.status !== "REMOVED" && scheduleHasStarted({ schedule: observedSnapshot.schedule, timeZone: observedSnapshot.posting.timeZone, asOf: observedSnapshot.asOf }) && !entry?.unresolved && !entry?.result && !entry?.observedRemoved;
  const guidance = scheduleCancellationGuidance(observedSnapshot, entry);
  // 평소에는 부모 재조회 결과로 안내를 갱신한다. 재확인 대기 중의 오래된 안내만 감춘다.
  const notice = observation && (!retrying || currentObservation) ? guidance.notice : null;
  return <section ref={root} tabIndex={-1} className="farm-schedule-cancellation" aria-label="날짜별 모집 취소">
    {!actions.ready ? <>
      <p role="status">로그인 상태를 확인한 뒤 모집 취소를 진행하거나 결과를 확인해 주세요.</p>
      {actions.sessionError && <p role="alert">{actions.sessionError.message}</p>}
      <button type="button" className="secondary" onClick={actions.recheckSession}>로그인 상태 확인</button>
    </> : <>
      <button type="button" className="secondary farm-schedule-cancellation-trigger"
        disabled={!guidance.canStart && !startedNotice || sourceLoading || loading || actions.busy}
        onClick={event => { if (startedNotice) { window.alert("서버 조회 기준 이미 시작한 날짜는 모집을 취소할 수 없어요."); return; } void load(event.currentTarget); }}>이 날짜 모집 취소</button>

      {blocked && !startedNotice && <p className="fine">{blocked}</p>}
      {loading && <p role="status">최신 일정과 조건 버전을 확인하고 있어요.</p>}
      {entry?.phase === "submitting" && <p role="status">모집 취소를 처리하고 있어요.</p>}
      {entry?.result && <div role="status" className="farm-query-notice">
        <p>이 화면에서 마지막으로 확인한 모집 취소 결과</p>
        <p>{entry.result.workDate} · 모집 취소</p><p>취소 시각: {cancelledAt(entry.result.cancelledAt)}</p>
      </div>}
      {(notice || entry?.observedRemoved) && <p role="status">{notice ?? "현재 모집 취소 상태입니다. 최초 요청의 성공 여부와 별도로 최신 상태를 확인했어요."}</p>}
      {entry?.error && <div role="alert" className="farm-auth-error"><p>{entry.error.message}</p>
        {entry.error.status !== null && <p>HTTP {entry.error.status}</p>}</div>}
      {error && <div role="alert" className="farm-auth-error"><p>{error.message}</p>
        {error.status !== null && <p>HTTP {error.status}</p>}</div>}
      {entry?.unresolved && <>
        <p role="alert">모집 취소 결과가 미확정이에요. 최초 조건 버전과 같은 요청으로 확인할 수 있어요.</p>
        <button type="button" className="secondary" disabled={actions.busy || loading} onClick={() => { void retry(); }}>같은 요청으로 모집 취소 결과 확인</button>
        <p className="fine">이 버튼은 최초 조건 버전으로 모집 취소를 다시 요청해요. 자동으로 재전송하지 않아요.</p>
      </>}
      {entry?.result && <button type="button" className="secondary" disabled={actions.busy || loading} onClick={() => { void retry(); }}>모집 취소 결과 다시 확인</button>}
      {(entry?.unresolved || entry?.error || error || observation && !guidance.canStart) && <button type="button" className="secondary"
        disabled={actions.busy || loading || sourceLoading} onClick={() => { void load(); }}>최신 모집 상태 확인</button>}
    </>}
    {confirmation && actions.ready && <div className="modal-shade" onClick={close}>
      <section ref={dialog} className="sheet farm-schedule-cancellation-dialog" role="dialog" tabIndex={-1} aria-modal="true" aria-label="날짜 모집 취소 확인" onClick={event => event.stopPropagation()}>
        <h3>이 날짜의 모집을 취소할까요?</h3><p>{confirmation.posting.title}</p>
        <dl><dt>근무일</dt><dd>{confirmation.schedule.workDate}</dd><dt>지원 현황</dt><dd>지원자 {confirmation.schedule.applicantCount}명 / 지원 대기 {confirmation.schedule.pendingCount}명 / 확정 {confirmation.schedule.confirmedCount}명</dd></dl>
        <p>근무 {confirmation.schedule.plannedStartAt && confirmation.schedule.plannedEndAt
          ? timeRange(confirmation.schedule.plannedStartAt, confirmation.schedule.plannedEndAt, confirmation.schedule.workDate) : "시각 확인 필요"}
          {" (" + (confirmation.posting.timeZone ?? "시간대 확인 필요") + ")"}</p>
        <p>이 날짜는 모집 취소 상태로 바뀌며 신규 지원을 받지 않습니다. 기존 지원 내역은 보존됩니다.</p>
        <p>현재 모집을 다시 여는 기능은 없습니다. 다른 날짜나 기존 근무를 함께 취소하지 않습니다.</p>
        <button type="button" className="secondary" onClick={close}>{entry?.phase === "submitting" ? "확인창 닫기" : "돌아가기"}</button>
        <button type="button" className="primary farm-schedule-cancellation-confirm" disabled={actions.busy || sourceLoading}
          onClick={() => { void submit(); }}>모집 취소 확정</button>
        {entry?.phase === "submitting" && <p role="status">확인창을 닫아도 이미 전송한 요청은 유지돼요.</p>}
      </section>
    </div>}
  </section>;
}
