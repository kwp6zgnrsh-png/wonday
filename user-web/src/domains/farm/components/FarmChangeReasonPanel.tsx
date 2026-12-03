import { useEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { farmEmployerModalOwners } from "../model/farmEmployerModalOwners";
import { FarmChangeReasonError, normalizeChangeDetail, prepareChangeReason } from "../api/farmChangeReasonApi";
import type { ChangeReason, ChangeWeather, WorkChangeResult } from "../api/farmChangeReasonApi";
import { changeReasonKey } from "../hooks/useFarmChangeReason";
import type { FarmChangeReason } from "../hooks/useFarmChangeReason";

const names = { WEATHER: "기상", FARM_CIRCUMSTANCES: "농장 사정", OTHER: "기타" };
const weatherNames = { RAIN: "비", WIND: "강풍", HEAT: "폭염", OTHER: "기타" };
// 서버가 약정 시간대로 반환한 날짜·오프셋·소수초를 모두 표시한다.
const at = (value: string) => value.replace("T", " ");
function RecordSummary({ value, title }: { value: WorkChangeResult; title: string }) {
  return <section className="farm-change-reason-record" aria-label={title}>
    <h4>{title} · 버전 {value.sourceVersion}</h4>
    <p>{value.changeType === "CANCELLED" ? "근무 취소" : "조기 종료"} · 변경 번호 {value.changeId}</p>
    <p>사유: {names[value.reasonCode]}{value.weatherReasonCode ? " · " + weatherNames[value.weatherReasonCode] : ""}</p>
    <p className="farm-change-reason-description">{value.reasonDetail ?? "상세 설명 없음"}</p>
    <p>{value.changeType === "CANCELLED" ? "취소 확정일시" : "실제 종료일시"}: {at(value.effectiveAt)}</p>
    <p>최초 기록일시: {at(value.recordedAt)}</p><p>마지막 수정일시: {at(value.updatedAt)}</p>
    <p className="fine">약정 시간대 {value.agreedTimeZone} · 각 시각의 오프셋을 함께 표시해요.</p>
  </section>;
}
export default function FarmChangeReasonPanel({ memberId, assignmentId, editable, actions, onCheckSession, onSessionBlocked, onChanged }: {
  memberId: number; assignmentId: number; editable: boolean; actions: FarmChangeReason; onCheckSession: () => void;
  onSessionBlocked: (error: FarmChangeReasonError) => void; onChanged: () => void;
}) {
  const key = changeReasonKey(memberId, assignmentId, actions.role ?? (editable ? "EMPLOYER" : "WORKER")), entry = actions.states[key];
  const [verified, setVerified] = useState(false), [base, setBase] = useState<WorkChangeResult | null>(null);
  const [reasonCode, setReasonCode] = useState<ChangeReason>("OTHER"), [weatherReasonCode, setWeatherReasonCode] = useState<ChangeWeather | "">("");
  const [detail, setDetail] = useState(""), [localError, setLocalError] = useState<string | null>(null), [compared, setCompared] = useState(false);
  const panel = useRef<HTMLElement>(null), dialog = useRef<HTMLElement>(null), trigger = useRef<HTMLButtonElement | null>(null);
  const owner = useRef({}), live = useRef(false), sequence = useRef(0), actionsRef = useRef(actions);
  const reading = useRef<number | null>(null);
  useEffect(() => { actionsRef.current = actions; });
  async function reload(open = false, compare = false) {
    if (reading.current !== null) return;
    const version = ++sequence.current;
    reading.current = version;
    setLocalError(null);
    if (open || compare) setCompared(false);
    const result = await actionsRef.current.load(assignmentId);
    if (reading.current === version) reading.current = null;
    if (!live.current || version !== sequence.current) return;
    if (result) {
      setVerified(true);
      if (open) {
        const draft = editable ? actionsRef.current.draftFor(key) : null;
        setBase(result); setReasonCode(draft?.reasonCode ?? result.reasonCode);
        setWeatherReasonCode(draft ? draft.weatherReasonCode ?? "" : result.weatherReasonCode ?? "");
        setDetail(draft ? draft.reasonDetail ?? "" : result.reasonDetail ?? ""); setCompared(true);
      } else if (compare) { setBase(result); setCompared(true); }
    } else {
      const error = actionsRef.current.errorFor(key);
      if (error?.status === 404) setBase(null);
      if (error?.sessionChanged) { setVerified(false); setBase(null); setDetail(""); }
    }
  }
  useEffect(() => {
    live.current = true;
    const hide = () => {
      sequence.current++; reading.current = null; actionsRef.current.cancel(key);
      if (farmEmployerModalOwners.get(document) === owner.current) farmEmployerModalOwners.delete(document);
      flushSync(() => { setVerified(false); setBase(null); setDetail(""); setLocalError(null); });
    };
    const restore = () => { if (document.visibilityState !== "hidden") void reload(); };
    const visibility = () => { if (document.visibilityState === "hidden") hide(); else restore(); };
    window.addEventListener("blur", hide); window.addEventListener("pagehide", hide); window.addEventListener("focus", restore);
    window.addEventListener("pageshow", restore); document.addEventListener("visibilitychange", visibility);
    void Promise.resolve().then(() => { if (live.current) void reload(); });
    const invalidate = () => { sequence.current++; };
    return () => {
      live.current = false; invalidate(); actionsRef.current.cancel(key);
      window.removeEventListener("blur", hide); window.removeEventListener("pagehide", hide); window.removeEventListener("focus", restore);
      window.removeEventListener("pageshow", restore); document.removeEventListener("visibilitychange", visibility);
    };
    // 함수 참조 변화로 재조회하지 않는다. 최신 actions는 ref로 읽는다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, assignmentId]);
  useEffect(() => {
    if (entry?.error?.sessionChanged) onSessionBlocked(entry.error);
  }, [entry?.error, onSessionBlocked]);
  useEffect(() => {
    if (!base || !verified || entry?.blocked) return;
    const element = dialog.current, savedTrigger = trigger.current, root = panel.current;
    if (!element) return;
    farmEmployerModalOwners.set(document, owner.current);
    const inert: Array<{ node: HTMLElement; was: boolean }> = [];
    let branch = element.parentElement;
    while (branch && branch !== document.body) {
      for (const sibling of Array.from(branch.parentElement?.children ?? [])) if (sibling !== branch && sibling instanceof HTMLElement) {
        inert.push({ node: sibling, was: sibling.hasAttribute("inert") }); sibling.setAttribute("inert", "");
      }
      branch = branch.parentElement;
    }
    const fields = () => Array.from(element.querySelectorAll<HTMLElement>("button:not(:disabled),select:not(:disabled),textarea:not(:disabled),input:not(:disabled)"));
    const focus = () => (fields()[0] ?? element).focus();
    const focusin = (e: FocusEvent) => { if (e.target instanceof Node && !element.contains(e.target)) focus(); };
    const keyboard = (e: KeyboardEvent) => {
      if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); setBase(null); }
      if (e.key === "Tab") {
        e.preventDefault(); const list = fields(), index = list.indexOf(document.activeElement as HTMLElement);
        if (list.length) list[(index + (e.shiftKey ? -1 : 1) + list.length) % list.length].focus(); else element.focus();
      }
    };
    document.addEventListener("keydown", keyboard, true); document.addEventListener("focusin", focusin, true); focus();
    const token = owner.current;
    return () => {
      document.removeEventListener("keydown", keyboard, true); document.removeEventListener("focusin", focusin, true);
      for (const item of inert) if (!item.was) item.node.removeAttribute("inert");
      if (farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
      if (savedTrigger?.isConnected && !savedTrigger.disabled) savedTrigger.focus(); else if (root?.isConnected) root.focus();
    };
  }, [base, verified, entry?.blocked]);
  async function begin(button: HTMLButtonElement) {
    if (farmEmployerModalOwners.has(document) || entry?.unresolved || entry?.saving || entry?.loading) return;
    trigger.current = button; farmEmployerModalOwners.set(document, owner.current);
    try { await reload(true); } finally { if (!dialog.current && farmEmployerModalOwners.get(document) === owner.current) farmEmployerModalOwners.delete(document); }
  }
  async function save(retry = false) {
    if (!base && !retry) return;
    setLocalError(null);
    try {
      const request = retry ? entry?.request : prepareChangeReason({ expectedSourceVersion: base!.sourceVersion, reasonCode,
        weatherReasonCode: reasonCode === "WEATHER" ? weatherReasonCode as ChangeWeather : null, reasonDetail: normalizeChangeDetail(detail) });
      if (!request) return;
      const result = await actionsRef.current.save(assignmentId, request, retry);
      if (!live.current) return;
      if (result) {
        // 입력창 정리에서 현재 호출 버튼으로 복원한다. 나중의 재진입용 예약은 남기지 않는다.
        setBase(null); setDetail("");
        // 보관된 성공 결과는 상세 재조회와 별개로 App에 남는다.
        onChanged();
      } else {
        const error = actionsRef.current.errorFor(key);
        if (error?.status === 404) setBase(null);
        if (error?.sessionChanged) { setVerified(false); setBase(null); setDetail(""); }
      }
    } catch (e) { setLocalError(e instanceof Error ? e.message : "입력 내용을 확인해 주세요."); }
  }
  const error = entry?.error;
  const conflict = error?.status === 409;
  const canSave = verified && !entry?.blocked && !entry?.saving && !entry?.loading && !entry?.unresolved && !entry?.needsComparison && compared && !conflict && error?.status !== 403 && error?.status !== 404 && base?.sourceVersion === entry?.current?.sourceVersion;
  return <section ref={panel} tabIndex={-1} className="farm-change-reason" aria-label="변경 결과 조회·사유 보완">
    <h3>변경 결과</h3>
    {!verified || entry?.blocked ? <><p role="status">최신 변경 기록과 로그인 상태를 확인해 주세요.</p>
      {error && <p role="alert">{error.message}</p>}<button type="button" className="secondary" disabled={entry?.loading} onClick={error?.sessionChanged ? onCheckSession : () => { void reload(); }}>{error?.sessionChanged ? "로그인 상태 확인" : "최신 기록 확인"}</button></> : <>
      {entry?.current && <RecordSummary value={entry.current} title="현재 저장된 변경 기록" />}
      {entry?.lastSuccess && entry.lastSuccess !== entry.current && <RecordSummary value={entry.lastSuccess} title="이 화면에서 마지막으로 저장한 결과" />}
      {entry?.notice && <p role="status">{entry.notice}</p>}
      {error && <p role="alert">{error.message}</p>}
      {entry?.loading && <p role="status">최신 변경 기록을 불러오고 있어요.</p>}
      {entry?.saving && <p role="status">사유 보완 저장 결과를 확인하고 있어요.</p>}
      {entry?.unresolved && <p role="alert">저장 결과가 미확정이에요. 새 내용으로 저장하기 전에 최신 기록을 확인해 주세요.</p>}
      <button type="button" className="secondary" disabled={entry?.loading || entry?.saving} onClick={() => { void reload(); }}>최신 기록 확인</button>
      {editable && entry?.current && <button type="button" className="secondary" disabled={entry.unresolved || entry.loading || entry.saving} onClick={e => { void begin(e.currentTarget); }}>사유 보완</button>}
      {editable && entry?.unresolved && entry.request && <button type="button" className="secondary" disabled={entry.loading || entry.saving} onClick={() => { void save(true); }}>같은 요청으로 저장 결과 확인</button>}
      {error?.status === 404 && <p>새 변경 기록을 만들지 않아요. 상세를 다시 확인해 주세요.</p>}
    </>}
    {base && verified && !entry?.blocked && <div className="modal-shade" onClick={() => setBase(null)}><section ref={dialog} tabIndex={-1} className="sheet" role="dialog" aria-modal="true" aria-label="변경 사유 보완" onClick={e => e.stopPropagation()}>
      <h3>변경 사유 보완</h3><RecordSummary value={base} title={entry?.needsComparison || !compared ? "이전 조회 기록 · 최신 비교 필요" : "수정 기준 기록"} />
      {entry?.draft && <p role="status">제출한 초안을 유지하고 있어요. 위 최신 기록과 아래 작성 내용을 비교한 뒤 저장해 주세요.</p>}
      <p>사유와 설명만 변경하며, 취소·실제 종료 시각과 최초 기록일시는 유지해요.</p>
      {entry?.unresolved && <p role="alert">이전 저장 결과를 먼저 확인해 주세요.</p>}
      {(error || localError) && <p role="alert">{localError ?? error?.message}</p>}
      {entry?.notice && <p role="status">{entry.notice}</p>}
      {(entry?.needsComparison || conflict || error?.status === 403 || entry?.unresolved || !compared) && <><p>작성한 내용은 유지했어요. 최신 기록과 비교한 뒤 다시 저장해 주세요.</p><button type="button" className="secondary" disabled={entry?.loading || entry?.saving} onClick={() => { void reload(false, true); }}>{entry?.unresolved ? "최신 기록으로 저장 결과 확인" : "최신 기록과 비교"}</button></>}
      <form onSubmit={e => { e.preventDefault(); if (canSave) void save(); }}>
        <fieldset disabled={!!entry?.saving || !!entry?.unresolved}>
          <label>사유<select value={reasonCode} onChange={e => { setReasonCode(e.target.value as ChangeReason); setWeatherReasonCode(""); }}><option value="WEATHER">기상</option><option value="FARM_CIRCUMSTANCES">농장 사정</option><option value="OTHER">기타</option></select></label>
          {reasonCode === "WEATHER" && <label>기상 세부 사유<select required value={weatherReasonCode} onChange={e => setWeatherReasonCode(e.target.value as ChangeWeather)}><option value="">세부 사유 선택</option>{Object.entries(weatherNames).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>}
          <label>상세 설명 (선택)<textarea value={detail} onChange={e => setDetail(e.target.value)} rows={4} /></label>
          <p className="fine">최대 500자 · 비우고 저장하면 기존 설명이 삭제돼요.</p>
        </fieldset>
        <button type="button" className="secondary" onClick={() => setBase(null)}>돌아가기</button>
        <button type="submit" className="primary" disabled={!canSave}>{entry?.saving ? "저장 중…" : "사유 보완 저장"}</button>
      </form>
    </section></div>}
  </section>;
}
