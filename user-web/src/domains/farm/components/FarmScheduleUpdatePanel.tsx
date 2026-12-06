import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { farmEmployerModalOwners } from "../model/farmEmployerModalOwners";
import type { FarmScheduleUpdate } from "../hooks/useFarmScheduleUpdate";
import { scheduleUpdateKey } from "../hooks/useFarmScheduleUpdate";
import { prepareScheduleUpdate, sameSchedule, scheduleDraft, scheduleHasStarted, scheduleEditBlocked, scheduleFields, scheduleInstant, scheduleServerNanos } from "../model/farmScheduleUpdateModel";
import type { ScheduleSnapshot, ScheduleUpdateBody, ScheduleValues } from "../model/farmScheduleUpdateModel";

const labels = { workDate: "근무일", plannedStartAt: "시작 일시", plannedEndAt: "종료 일시", breakStartAt: "휴게 시작", breakEndAt: "휴게 종료" };
const at = (value: string | null) => value ? value.replace("T", " ") : "없음";
// 기본 선택기는 유지하고 밀리초보다 정밀한 값은 텍스트로 편집한다.
// 한번 텍스트로 표시한 칸은 같은 편집기에서 비교·삭제·확인 왕복 중에도 타입을 유지한다.
const preciseTime = (value: string | null, original: string | null) => [value, original].some(time => /\.\d{4,6}$/.test(time ?? ""));
const timeFields = ["plannedStartAt", "plannedEndAt", "breakStartAt", "breakEndAt"] as const;
type TextInputs = Partial<Record<typeof timeFields[number], boolean>>;
function precisionInputs(values: ScheduleValues, original: Readonly<Record<typeof timeFields[number], string | null>>, previous: TextInputs = {}): TextInputs {
  return Object.fromEntries(timeFields.map(field => [field, !!previous[field] || preciseTime(values[field], original[field])]));
}
function Summary({ title, value }: { title: string; value: ScheduleValues }) {
  return <section className="farm-schedule-update-summary" aria-label={title}><h4>{title}</h4>
    {scheduleFields.map(field => <p key={field}>{labels[field]}: {at(value[field])}</p>)}
  </section>;
}
export default function FarmScheduleUpdatePanel({ memberId, postingId, scheduleId, snapshot, actions, onChanged, onCheckSession }: {
  memberId: number; postingId: number; scheduleId: number; snapshot: ScheduleSnapshot;
  actions: FarmScheduleUpdate; onChanged: () => void; onCheckSession: () => void;
}) {
  const key = scheduleUpdateKey(memberId, postingId, scheduleId), entry = actions.states[key];
  const [base, setBase] = useState<ScheduleSnapshot | null>(null), [draft, setDraft] = useState<ScheduleUpdateBody | null>(null);
  const [textInputs, setTextInputs] = useState<TextInputs>({});
  const [mode, setMode] = useState<"editing" | "confirming" | null>(null), [compared, setCompared] = useState(false), [localError, setLocalError] = useState<string | null>(null);
  const actionsRef = useRef(actions), live = useRef(false), reading = useRef(false), writing = useRef(false), sequence = useRef(0), owner = useRef({});
  const panel = useRef<HTMLElement>(null), dialog = useRef<HTMLElement>(null), trigger = useRef<HTMLButtonElement | null>(null);
  useLayoutEffect(() => { actionsRef.current = actions; }, [actions]);
  function close() { sequence.current++; reading.current = false; setMode(null); setBase(null); setDraft(null); setTextInputs({}); setLocalError(null); }
  useEffect(() => {
    live.current = true;
    const token = owner.current;
    // 창 복귀 확인은 쓰기 요청을 중단하지 않는다. 편집기는 닫되 초안은 원장에 남긴다.
    const hideEditor = () => { close(); if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document); };
    const invalidate = () => { sequence.current++; };
    const visibility = () => { if (document.visibilityState === "hidden") hideEditor(); };
    window.addEventListener("blur", hideEditor); window.addEventListener("pagehide", hideEditor); window.addEventListener("focus", hideEditor);
    document.addEventListener("visibilitychange", visibility);
    return () => {
      live.current = false; invalidate(); actionsRef.current.cancel(key);
      if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
      window.removeEventListener("blur", hideEditor); window.removeEventListener("pagehide", hideEditor); window.removeEventListener("focus", hideEditor);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [key]);
  useEffect(() => {
    if (!mode || !actions.ready || !dialog.current) return;
    const element = dialog.current, savedTrigger = trigger.current, root = panel.current, token = owner.current;
    const inert: Array<{ node: HTMLElement; was: boolean }> = [];
    let branch = element.parentElement;
    while (branch && branch !== document.body) {
      for (const sibling of Array.from(branch.parentElement?.children ?? [])) if (sibling !== branch && sibling instanceof HTMLElement) {
        inert.push({ node: sibling, was: sibling.hasAttribute("inert") }); sibling.setAttribute("inert", "");
      }
      branch = branch.parentElement;
    }
    const fields = () => Array.from(element.querySelectorAll<HTMLElement>("button:not(:disabled),input:not(:disabled)"));
    const focus = () => (fields()[0] ?? element).focus();
    const focusin = (event: FocusEvent) => { if (event.target instanceof Node && !element.contains(event.target)) focus(); };
    const keyboard = (event: KeyboardEvent) => {
      if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); close(); }
      if (event.key === "Tab") { event.preventDefault(); const list = fields(), index = list.indexOf(document.activeElement as HTMLElement);
        if (list.length) list[(index + (event.shiftKey ? -1 : 1) + list.length) % list.length].focus(); else element.focus(); }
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
  // 입력 단계와 최종 확인 단계 사이에도 같은 모달 소유권을 유지한다.
  useEffect(() => { if (mode) farmEmployerModalOwners.set(document, owner.current); }, [mode]);
  useEffect(() => {
    if (entry?.lastSuccess && snapshot.schedule.termsVersion >= entry.lastSuccess.termsVersion &&
      (document.activeElement === trigger.current || document.activeElement === panel.current)) {
      panel.current?.scrollIntoView?.({ block: "nearest" });
    }
  }, [snapshot.schedule.termsVersion, snapshot.schedule.workDate, entry?.lastSuccess]);
  async function reload(open = false) {
    if (reading.current || !actionsRef.current.ready || actionsRef.current.busy) return;
    const attempt = ++sequence.current; reading.current = true; setLocalError(null); setCompared(false);
    try {
      const current = await actionsRef.current.load(postingId, scheduleId);
      if (!live.current || sequence.current !== attempt || !actionsRef.current.ready) return;
      if (!current) return;
      if (current.schedule.termsVersion !== snapshot.schedule.termsVersion || current.schedule.status !== snapshot.schedule.status ||
        current.schedule.confirmedCount !== snapshot.schedule.confirmedCount) onChanged();
      let nextDraft = draft;
      if (open) {
        const blocked = scheduleEditBlocked(current);
        if (blocked) { setLocalError(blocked); onChanged(); return; }
        const savedDraft = actionsRef.current.draftFor(key);
        nextDraft = { ...(savedDraft ?? scheduleDraft(current.schedule)), expectedTermsVersion: current.schedule.termsVersion };
      } else if (draft) nextDraft = { ...draft, expectedTermsVersion: current.schedule.termsVersion };
      if (nextDraft) {
        const values = nextDraft;
        setDraft(values);
        setTextInputs(previous => precisionInputs(values, current.schedule, open ? {} : previous));
      }
      setBase(current); setCompared(true); if (open) setMode("editing");
    } finally { if (sequence.current === attempt) reading.current = false; }
  }
  async function begin(button: HTMLButtonElement) {
    if (farmEmployerModalOwners.has(document) || !actions.ready || actions.busy || entry?.loading || entry?.unresolved) return;
    trigger.current = button; const token = owner.current; farmEmployerModalOwners.set(document, token);
    try { await reload(true); } finally { if (!dialog.current && farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document); }
  }
  function edit(patch: Partial<ScheduleUpdateBody>) {
    if (!draft || entry?.saving || entry?.loading || entry?.unresolved) return;
    const next = { ...draft, ...patch }; setDraft(next);
    if (base) setTextInputs(previous => precisionInputs(next, base.schedule, previous));
    setLocalError(null); actions.rememberDraft(postingId, scheduleId, next);
  }
  let prepared: ScheduleUpdateBody | null = null, invalid: string | null = null;
  if (draft && base) try {
    prepared = prepareScheduleUpdate({ ...draft, expectedTermsVersion: base.schedule.termsVersion }, base.timeZone ?? "");
    const now = scheduleServerNanos(base.asOf);
    if (now === null || scheduleInstant(prepared.plannedStartAt, base.timeZone!) * 1000n <= now) throw new Error("변경 후 시작 시각은 서버 조회 기준보다 미래여야 해요.");
    const blocked = scheduleEditBlocked(base); if (blocked) throw new Error(blocked);
  } catch (error) { invalid = error instanceof Error ? error.message : "입력값을 확인해 주세요."; prepared = null; }
  const dirty = !!(prepared && base && !sameSchedule(base.schedule, prepared));
  const allowed = !!(prepared && dirty && compared && actions.ready && !actions.busy && !entry?.loading && !entry?.saving && !entry?.unresolved && !entry?.needsComparison &&
    base?.schedule.termsVersion === entry?.current?.schedule.termsVersion);
  async function save() {
    if (!allowed || !prepared || writing.current) return;
    writing.current = true; const attempt = sequence.current;
    try {
      const result = await actions.save(postingId, scheduleId, prepared);
      if (!live.current) return;
      if (result) { if (attempt === sequence.current) close(); onChanged(); }
      else if (attempt === sequence.current) { setMode("editing"); setCompared(false); }
    } finally { writing.current = false; }
  }
  async function retry() {
    if (!entry?.request || !actions.ready || actions.busy) return;
    const result = await actions.save(postingId, scheduleId, entry.request, true);
    if (result && live.current) onChanged();
  }
  const blocked = scheduleEditBlocked(snapshot);
  const startedNotice = snapshot.schedule.status !== "REMOVED" && scheduleHasStarted(snapshot);
  return <section ref={panel} tabIndex={-1} className="farm-schedule-update" aria-label="날짜·근무시간·휴게 수정">
    {!actions.ready ? <><p role="status">로그인 상태를 확인한 뒤 일정을 수정해 주세요.</p>
      {actions.sessionError && <p role="alert">{actions.sessionError.message}</p>}
      <button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button></> : <>
      <button type="button" className="secondary" title={blocked || undefined} disabled={!!blocked && !startedNotice || actions.busy || entry?.loading || entry?.unresolved} onClick={event => { if (startedNotice) { window.alert("서버 조회 기준 이미 시작한 일정은 수정할 수 없어요."); return; } void begin(event.currentTarget); }}>날짜·시간 수정</button>
      {blocked && !startedNotice && <p className="farm-edit-blocked-reason">{blocked}</p>}

      {entry?.loading && <p role="status">최신 일정을 확인하고 있어요.</p>}
      {entry?.saving && <p role="status">일정을 저장하고 있어요.</p>}
      {entry?.lastSuccess && <div className="farm-query-notice" role="status"><p>이 화면에서 마지막으로 저장한 결과 · 버전 {entry.lastSuccess.termsVersion}</p>
        <p>작업지 시간대: {entry.requestBase?.timeZone ?? snapshot.timeZone}</p><Summary title="마지막 저장 일정" value={entry.lastSuccess} /></div>}
      {entry?.notice && <p role="status">{entry.notice}</p>}
      {entry?.error && <div className="farm-auth-error" role="alert"><p>{entry.error.message}</p>{entry.error.status !== null && <p>HTTP {entry.error.status}</p>}</div>}
      {localError && <p className="farm-auth-error" role="alert">{localError}</p>}
      {entry?.unresolved && <><p role="alert">수정 결과가 미확정이에요. 최신 조회로 반영 여부를 확인해 주세요.</p>
        <button type="button" className="secondary" disabled={actions.busy || entry.loading} onClick={() => { void retry(); }}>같은 내용으로 수정 결과 확인</button></>}
      {(entry?.unresolved || entry?.needsComparison || entry?.error) && <button type="button" className="secondary" disabled={actions.busy || entry?.loading} onClick={() => { void reload(); }}>최신 일정 확인</button>}
      {entry?.draft && !mode && <p className="fine">작성한 초안을 보관하고 있어요. 최신 일정 확인 후 수정창에서 비교할 수 있어요.</p>}
    </>}
    {mode && base && draft && actions.ready && <div className="modal-shade" onClick={close}><section ref={dialog} tabIndex={-1} className="sheet" role="dialog" aria-modal="true" aria-label={mode === "editing" ? "날짜·근무시간·휴게 수정" : "일정 변경 내용 확인"} onClick={event => event.stopPropagation()}>
      <h3>{mode === "editing" ? "날짜·근무시간·휴게 수정" : "변경 내용을 확인해 주세요"}</h3>
      <p>작업지 시간대: {base.timeZone} · 기준 조건 버전 {base.schedule.termsVersion}</p>
      <p className="fine">일정 ID {scheduleId}의 조건만 바꿔요. 일급·정원·모집 상태는 유지하며 마감된 모집을 자동 재개하지 않아요.</p>
      <Summary title={compared ? "최신 비교 기준" : "이전 조회 기록 · 최신 비교 필요"} value={scheduleDraft(base.schedule)} />
      {mode === "editing" ? <form onSubmit={event => { event.preventDefault(); if (allowed) setMode("confirming"); }}>
        <fieldset className="farm-schedule-update-fields" disabled={entry?.saving || entry?.loading || entry?.unresolved}>
          <label>근무일<input type="date" required value={draft.workDate} onChange={event => edit({ workDate: event.target.value,
            plannedStartAt: event.target.value + "T" + (draft.plannedStartAt.split("T")[1] ?? "") })} /></label>
          <label>시작 시각<input type={textInputs.plannedStartAt ? "text" : "time"} required step="0.000001" placeholder="08:00:00.123456" value={draft.plannedStartAt.split("T")[1] ?? ""} onChange={event => edit({ plannedStartAt: draft.workDate + "T" + event.target.value })} /></label>
          <label>종료 일시<input type={textInputs.plannedEndAt ? "text" : "datetime-local"} required step="0.000001" placeholder="YYYY-MM-DDTHH:mm:ss.ffffff" value={draft.plannedEndAt} onChange={event => edit({ plannedEndAt: event.target.value })} /></label>
          <label><input type="checkbox" checked={draft.breakStartAt !== null || draft.breakEndAt !== null} onChange={event => edit(event.target.checked ? { breakStartAt: "", breakEndAt: "" } : { breakStartAt: null, breakEndAt: null })} />무급 휴게 있음</label>
          {(draft.breakStartAt !== null || draft.breakEndAt !== null) && <>
            <label>휴게 시작 일시<input type={textInputs.breakStartAt ? "text" : "datetime-local"} required step="0.000001" placeholder="YYYY-MM-DDTHH:mm:ss.ffffff" value={draft.breakStartAt ?? ""} onChange={event => edit({ breakStartAt: event.target.value })} /></label>
            <label>휴게 종료 일시<input type={textInputs.breakEndAt ? "text" : "datetime-local"} required step="0.000001" placeholder="YYYY-MM-DDTHH:mm:ss.ffffff" value={draft.breakEndAt ?? ""} onChange={event => edit({ breakEndAt: event.target.value })} /></label>
          </>}
        </fieldset>
        <p className="fine">자정을 넘는 근무·휴게는 종료 날짜도 입력해 주세요. 근무일을 바꾸면 종료·휴게 날짜도 직접 확인해 주세요.</p>
        <p className="fine">소수초 4~6자리가 있는 시각은 원래 값을 보존하는 텍스트 입력으로 표시해요. 시각은 HH:mm:ss.ffffff, 날짜·일시는 YYYY-MM-DDTHH:mm:ss.ffffff 형식이며 소수초는 생략할 수 있어요.</p>
        {invalid && <p role="alert">{invalid}</p>}
        {!dirty && prepared && <p className="fine">변경된 내용이 없어요.</p>}
        {(entry?.needsComparison || !compared) && <button type="button" className="secondary" disabled={actions.busy || entry?.loading} onClick={() => { void reload(); }}>최신 일정과 비교</button>}
        {entry?.error && <p role="alert">{entry.error.message}</p>}
        <button type="submit" className="primary" disabled={!allowed}>변경 내용 확인</button>
      </form> : <>
        <Summary title="변경 후 일정" value={prepared ?? draft} />
        <p>기존 지원자는 변경된 최신 조건을 다시 확인해야 해요. 확정 근무가 생겼거나 시작 시각이 지났으면 서버가 수정을 거절해요.</p>
        <button type="button" className="secondary" disabled={entry?.saving} onClick={() => setMode("editing")}>입력 내용 수정</button>
        <button type="button" className="primary" disabled={!allowed} onClick={() => { void save(); }}>일정 수정 확정</button>
      </>}
      {entry?.saving && <p role="status">저장 중이에요. 입력창을 닫아도 이미 보낸 요청은 취소되지 않아요.</p>}
      <button type="button" className="secondary" onClick={close}>{entry?.saving ? "입력창 닫기" : "돌아가기"}</button>
    </section></div>}
  </section>;
}
