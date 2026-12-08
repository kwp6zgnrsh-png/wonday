import {confirmFarmDiscard} from "../hooks/useFarmBackAction";
import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { farmEmployerModalOwners } from "../model/farmEmployerModalOwners";
import { postingWorkGroups } from "../model/farmJobCreateModel";
import { workGroupName } from "../model/farmJobPresentation";
import { scheduleHasStarted } from "../model/farmScheduleUpdateModel";
import { validWorkGroup, workGroupBlocked } from "../model/farmWorkGroupUpdateModel";
import type { WorkGroupSnapshot } from "../model/farmWorkGroupUpdateModel";
import { workGroupUpdateKey } from "../hooks/useFarmWorkGroupUpdate";
import type { FarmWorkGroupUpdate } from "../hooks/useFarmWorkGroupUpdate";

// 조회 시각만으로 검증된 저장 버전을 과거 값으로 되돌리지 않는다.
function displayedSnapshot(source: WorkGroupSnapshot, current: WorkGroupSnapshot | null | undefined) {
  if (!current) return source;
  const rows = source.posting.schedules, stored = current.posting.schedules;
  const sameIds = rows.length === stored.length && rows.every(row => stored.some(item => item.workScheduleId === row.workScheduleId));
  if (sameIds) {
    const deltas = stored.map(row => row.termsVersion - rows.find(item => item.workScheduleId === row.workScheduleId)!.termsVersion);
    if (deltas.every(value => value >= 0) && deltas.some(value => value > 0)) return current;
    if (deltas.every(value => value <= 0) && deltas.some(value => value < 0)) return source;
  }
  return Date.parse(current.asOf) >= Date.parse(source.asOf) ? current : source;
}

export default function FarmWorkGroupUpdatePanel({ memberId, postingId, snapshot, sourceLoading, actions, onChanged, hideStartedControl = false }: {
  hideStartedControl?: boolean; memberId: number; postingId: number; snapshot: WorkGroupSnapshot; sourceLoading: boolean; actions: FarmWorkGroupUpdate; onChanged: () => void;
}) {
  const key = workGroupUpdateKey(memberId, postingId), entry = actions.states[key];
  const [base, setBase] = useState<WorkGroupSnapshot | null>(null), [draft, setDraft] = useState("");
  const [mode, setMode] = useState<"editing" | "confirming" | null>(null), [compared, setCompared] = useState(false);
  const actionsRef = useRef(actions), live = useRef(false), reading = useRef(false), writing = useRef(false), sequence = useRef(0), editorEpoch = useRef(0);
  const owner = useRef({}), panel = useRef<HTMLElement>(null), dialog = useRef<HTMLElement>(null), trigger = useRef<HTMLButtonElement | null>(null);
  useLayoutEffect(() => { actionsRef.current = actions; }, [actions]);
  function close() { editorEpoch.current++; sequence.current++; reading.current = false; setMode(null); setBase(null); setDraft(""); setCompared(false); }
  const dismissRef=useRef<()=>void>(()=>{});
  function dismiss(){
    if(!entry?.saving&&!entry?.unresolved){
      if(!confirmFarmDiscard(!!base&&draft!==(base.posting.workGroupId??"")))return;
      actionsRef.current.discardDraft(postingId);
    }
    close();
  }
  useLayoutEffect(()=>{dismissRef.current=dismiss;});
  useEffect(() => {
    live.current = true; const token = owner.current;
    const invalidate = () => { sequence.current++; };
    const hideEditor = () => { close(); if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document); };
    const visibility = () => { if (document.visibilityState === "hidden") hideEditor(); };
    window.addEventListener("blur", hideEditor); window.addEventListener("pagehide", hideEditor); window.addEventListener("focus", hideEditor); window.addEventListener("pageshow", hideEditor);
    document.addEventListener("visibilitychange", visibility);
    return () => {
      live.current = false; invalidate(); actionsRef.current.cancel(key);
      if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
      window.removeEventListener("blur", hideEditor); window.removeEventListener("pagehide", hideEditor); window.removeEventListener("focus", hideEditor); window.removeEventListener("pageshow", hideEditor);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [key]);
  // 세션 확인이 필요하면 이전 편집기를 폐기한다. 여기서 쓰기 요청을 중단하지 않는다.
  useLayoutEffect(() => {
    const token = owner.current;
    const invalidateEditor = () => {
      close();
      // 준비 단계에는 열린 모달의 정리 효과가 없으므로 자기 예약도 직접 해제한다.
      if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
    };
    return invalidateEditor;
  }, [actions.ready]);
  useEffect(() => {
    if (!mode || !actions.ready || !dialog.current) return;
    const element = dialog.current, token = owner.current, savedTrigger = trigger.current, root = panel.current;
    farmEmployerModalOwners.set(document, token);
    const inert: Array<{ node: HTMLElement; was: boolean }> = [];
    let branch = element.parentElement;
    while (branch && branch !== document.body) {
      for (const sibling of Array.from(branch.parentElement?.children ?? [])) if (sibling !== branch && sibling instanceof HTMLElement) {
        inert.push({ node: sibling, was: sibling.hasAttribute("inert") }); sibling.setAttribute("inert", "");
      }
      branch = branch.parentElement;
    }
    const fields = () => Array.from(element.querySelectorAll<HTMLElement>("button:not(:disabled),select:not(:disabled)"));
    const focus = () => (fields()[0] ?? element).focus();
    const focusin = (event: FocusEvent) => { if (event.target instanceof Node && !element.contains(event.target)) focus(); };
    const keyboard = (event: KeyboardEvent) => {
      if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); dismissRef.current(); }
      if (event.key === "Tab") {
        event.preventDefault(); const list = fields(), index = list.indexOf(document.activeElement as HTMLElement);
        if (list.length) list[(index + (event.shiftKey ? -1 : 1) + list.length) % list.length].focus(); else element.focus();
      }
    };
    document.addEventListener("focusin", focusin, true); document.addEventListener("keydown", keyboard, true); focus();
    return () => {
      document.removeEventListener("focusin", focusin, true); document.removeEventListener("keydown", keyboard, true);
      for (const item of inert) if (!item.was) item.node.removeAttribute("inert");
      if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
      if (document.visibilityState !== "hidden") {
        if (savedTrigger?.isConnected && !savedTrigger.disabled) savedTrigger.focus(); else if (root?.isConnected) root.focus();
      }
    };
  }, [mode, actions.ready]);
  // 공고 재조회는 준비 GET·확인만 무효화한다. 이미 전송한 쓰기는 유지한다.
  useLayoutEffect(() => {
    const token = owner.current;
    const invalidate = () => {
      sequence.current++; reading.current = false; actionsRef.current.cancelRead(postingId);
      setCompared(false); setMode(previous => previous ? "editing" : null);
      if (!dialog.current && farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
    };
    return invalidate;
  }, [postingId, sourceLoading, snapshot.posting, snapshot.asOf]);
  async function reload(open = false) {
    if (sourceLoading || reading.current || !actionsRef.current.ready || actionsRef.current.busy) return;
    const attempt = ++sequence.current; reading.current = true; setCompared(false);
    const before = actionsRef.current.states[key];
    try {
      const current = await actionsRef.current.load(postingId);
      if (!live.current || sequence.current !== attempt || !actionsRef.current.ready || !current) return;
      if (open) { setDraft(actionsRef.current.draftFor(postingId) ?? current.posting.workGroupId ?? ""); setMode("editing"); }
      setBase(current); setCompared(true);
      // 열린 편집기에서 미확정 요청의 반영을 확인해도 부모 날짜별 현황을 갱신한다.
      const reflected = !!(before?.unresolved && before.request && current.posting.workGroupId === before.request.workGroupId &&
        before.request.expectedSchedules.every(row => current.posting.schedules.some(now =>
          now.workScheduleId === row.workScheduleId && now.termsVersion >= row.termsVersion)));
      if (!open && (!mode || reflected)) onChanged();
      return current;
    } finally { if (sequence.current === attempt) reading.current = false; }
  }
  async function begin(button: HTMLButtonElement) {
    if (farmEmployerModalOwners.has(document) || document.querySelector('[role="dialog"][aria-modal="true"]') ||
      sourceLoading || !actions.ready || actions.busy || entry?.loading || entry?.unresolved) return;
    trigger.current = button; const token = owner.current, attempt = sequence.current; let opened = false;
    farmEmployerModalOwners.set(document, token);
    try { opened = !!await reload(true); }
    finally {
      if (!opened && sequence.current <= attempt + 1 && farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
    }
  }
  const editBlocked = base ? workGroupBlocked(base) : null;
  const allowed = !!(mode && base && validWorkGroup(draft) && draft !== base.posting.workGroupId && compared && !editBlocked &&
    actions.ready && !sourceLoading && !actions.busy && !entry?.saving && !entry?.loading && !entry?.unresolved && !entry?.needsComparison && entry?.current === base);
  async function save() {
    if (!allowed || !base || writing.current) return;
    writing.current = true; const editor = editorEpoch.current;
    try {
      const result = await actions.save(postingId, draft);
      if (!live.current) return;
      if (result) { if (editor === editorEpoch.current) close(); onChanged(); }
      else if (editor === editorEpoch.current && actionsRef.current.ready) { setMode("editing"); setCompared(false); }
    } finally { writing.current = false; }
  }
  async function retry() {
    if (!entry?.request || !actions.ready || actions.busy || entry.loading) return;
    const result = await actions.save(postingId, entry.request.workGroupId, true);
    if (result && live.current) onChanged();
  }
  const displayed = displayedSnapshot(snapshot, entry?.current);
  const blocked = workGroupBlocked(displayed);
  const hideControl = hideStartedControl && displayed.posting.schedules.some(schedule => schedule.status !== "REMOVED" && scheduleHasStarted({ schedule, timeZone: displayed.posting.timeZone, asOf: displayed.asOf }));
  return <section ref={panel} tabIndex={-1} className="farm-work-group-update" aria-label="공고 작업군 수정">
    {!actions.ready ? <><p role="status">로그인 상태를 확인한 뒤 작업군을 수정하거나 결과를 확인해 주세요.</p>
      {actions.sessionError && <p role="alert">{actions.sessionError.message}</p>}
      <button type="button" className="secondary" onClick={actions.recheckSession}>로그인 상태 확인</button></> : <>
      <div className="farm-work-group-heading"><p className="farm-posting-workgroup"><span>작업군</span><strong>{workGroupName(displayed.posting.workGroupId)}</strong></p>
        {!hideControl && <button type="button" className="secondary" title={blocked || undefined} disabled={!!blocked || sourceLoading || actions.busy || entry?.loading || entry?.unresolved} onClick={event => { void begin(event.currentTarget); }}>작업군 수정</button>}</div>
      {blocked && !hideControl && <p className="farm-edit-blocked-reason">{blocked}</p>}


      {entry?.loading && <p role="status">최신 공고와 전체 일정 버전을 확인하고 있어요.</p>}
      {entry?.saving && <p role="status">작업군을 저장하고 있어요.</p>}
      {entry?.lastSuccess && <div className="farm-query-notice" role="status"><p>이 화면에서 마지막으로 확인한 저장 결과</p>
        <p>작업군: {workGroupName(entry.lastSuccess.workGroupId)} · 변경 일정 {entry.lastSuccess.schedules.filter(row => row.changed).length}개</p></div>}
      {entry?.notice && <p role="status">{entry.notice}</p>}
      {entry?.error && <div className="farm-auth-error" role="alert"><p>{entry.error.message}</p>{entry.error.status !== null && <p>HTTP {entry.error.status}</p>}</div>}
      {entry?.unresolved && <><p role="alert">작업군 수정 결과가 미확정이에요. 새 저장 대신 최신 공고에서 반영 여부를 확인해 주세요.</p>
        <button type="button" className="secondary" disabled={actions.busy || entry.loading} onClick={() => { void retry(); }}>같은 내용으로 작업군 결과 확인</button>
        <p className="fine">이 버튼은 최초 선택 내용으로 저장을 다시 요청해요. 최신 공고 조회로 현재 반영 상태를 먼저 확인할 수 있어요.</p></>}
      {(entry?.unresolved || entry?.needsComparison || entry?.error) && <button type="button" className="secondary" disabled={actions.busy || entry.loading} onClick={() => { void reload(); }}>최신 작업군 확인</button>}
      {entry?.draft !== null && entry?.draft !== undefined && !mode && <p className="fine">선택한 작업군 초안을 보관하고 있어요. 최신 공고와 비교한 뒤 다시 확인해 주세요.</p>}
    </>}
    {mode && base && actions.ready && <div className="modal-shade" onClick={dismiss}><section ref={dialog} tabIndex={-1} className="sheet" role="dialog" aria-modal="true"
      aria-label={mode === "editing" ? "공고 작업군 수정" : "작업군 변경 내용 확인"} onClick={event => event.stopPropagation()}>
      <h3>{mode === "editing" ? "공고 작업군 수정" : "이 공고의 작업군을 변경할까요?"}</h3>
      <p>{base.posting.title}</p>
      <p>{compared ? "최신 비교 기준" : "이전 조회 기록 · 최신 비교 필요"}: {workGroupName(base.posting.workGroupId)}</p>
      {mode === "editing" ? <form onSubmit={event => { event.preventDefault(); if (allowed) setMode("confirming"); }}>
        <label>변경할 작업군<select name="workGroupId" required value={draft} disabled={entry?.saving || entry?.loading || entry?.unresolved}
          onChange={event => { const value = event.currentTarget.value; setDraft(value); actions.rememberDraft(postingId, value); }}>
          <option value="">작업군 선택</option>{postingWorkGroups.map(([code, label]) => <option key={code} value={code}>{label}</option>)}
        </select></label>
        {editBlocked && <p role="alert">{editBlocked}</p>}
        {draft === base.posting.workGroupId && <p className="fine">기존 작업군과 같아요. 변경할 작업군을 선택해 주세요.</p>}
        <button type="submit" className="primary" disabled={!allowed}>변경 내용 확인</button>
      </form> : <>
        <p>변경 전: {workGroupName(base.posting.workGroupId)}</p><p>변경 후: {workGroupName(draft)}</p>
        <p>취소되지 않은 일정 {base.posting.schedules.filter(row => row.status !== "REMOVED").length}개의 조건에 적용됩니다.</p>
        <p>기존 지원자는 변경된 최신 조건을 다시 확인해야 해요. 모집 취소된 날짜의 과거 기록과 기존 약정은 유지돼요.</p>
        <p>일급·정원·근무시간·모집 상태는 바뀌지 않으며 마감된 모집을 자동 재개하지 않아요.</p>
        <button type="button" className="secondary" disabled={entry?.saving} onClick={() => setMode("editing")}>입력 내용 수정</button>
        <button type="button" className="primary" disabled={!allowed} onClick={() => { void save(); }}>작업군 변경 확정</button>
      </>}
      {(entry?.needsComparison || !compared || entry?.unresolved) && <button type="button" className="secondary" disabled={actions.busy || entry?.loading} onClick={() => { void reload(); }}>최신 공고와 비교</button>}
      {entry?.error && <p role="alert">{entry.error.message}</p>}
      {entry?.notice && <p role="status">{entry.notice}</p>}
      {entry?.saving && <p role="status">저장 중이에요. 입력창을 닫아도 이미 보낸 요청은 유지돼요.</p>}
      <button type="button" className="secondary" onClick={dismiss}>{entry?.saving ? "입력창 닫기" : "돌아가기"}</button>
    </section></div>}
  </section>;
}
