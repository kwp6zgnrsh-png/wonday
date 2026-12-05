import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { farmEmployerModalOwners } from "../model/farmEmployerModalOwners";
import FarmSearchRegionFields from "./FarmSearchRegionFields";
import type { RegionChoice } from "./FarmSearchRegionFields";
import type { PostingSearchRegion } from "../api/farmJobSearchApi";
import type { FarmPostingRegion } from "../hooks/useFarmPostingRegion";
import { useFarmSearchOptions } from "../hooks/useFarmSearchOptions";

export default function FarmPostingRegionPanel({ memberId, postingId, sourceLoading, sourceToken, actions, onChanged }: {
  memberId: number; postingId: number; sourceLoading: boolean; sourceToken: object; actions: FarmPostingRegion; onChanged: () => void;
}) {
  const entry = actions.states[memberId + ":" + postingId];
  const identity = useMemo(() => ({ memberId, postingId }), [memberId, postingId]);
  const sessionChanged = actions.sessionError?.sessionChanged === true;
  const [baseScope, setBaseScope] = useState<typeof identity | null>(null);
  const [away, setAway] = useState(document.visibilityState === "hidden");
  const awayRef = useRef(document.visibilityState === "hidden");
  const [base, setBase] = useState<PostingSearchRegion | null>(null), [mode, setMode] = useState<"editing" | "confirming" | null>(null);
  const options = useFarmSearchOptions(memberId, mode !== null && actions.ready && !away);
  const [choice, setChoice] = useState<RegionChoice>({ provinceCode: "", districtCode: "" }), [confirmed, setConfirmed] = useState(false);
  const [preparing, setPreparing] = useState(false), seq = useRef(0), epoch = useRef(0), live = useRef(false);
  const preparingRef = useRef(false), writing = useRef(false), modeRef = useRef(mode);
  useLayoutEffect(() => { modeRef.current = mode; }, [mode]);
  const owner = useRef({}), actionsRef = useRef(actions), panel = useRef<HTMLElement>(null), dialog = useRef<HTMLElement>(null), trigger = useRef<HTMLButtonElement | null>(null);
  useLayoutEffect(() => { actionsRef.current = actions; }, [actions]);
  useEffect(() => { if (options.error?.sessionChanged) actionsRef.current.blockSession(options.error); }, [options.error]);
  const close = useCallback(() => {
    epoch.current++; seq.current++; preparingRef.current = false; actionsRef.current.cancelRead(postingId); setPreparing(false); modeRef.current = null; setMode(null); setBase(null); setBaseScope(null); setConfirmed(false);
    if (farmEmployerModalOwners.get(document) === owner.current) farmEmployerModalOwners.delete(document);
  }, [postingId]);
  useEffect(() => {
    live.current = true;
    const pause = () => {
      awayRef.current = true; seq.current++; preparingRef.current = false;
      actionsRef.current.cancelRead(postingId);
      flushSync(() => { setAway(true); setPreparing(false); setConfirmed(false); setMode(value => value ? "editing" : null); });
      if (!modeRef.current && farmEmployerModalOwners.get(document) === owner.current) farmEmployerModalOwners.delete(document);
    };
    const resume = () => { if (document.visibilityState !== "hidden") { awayRef.current = false; setAway(false); } };
    const hide = () => { pause(); close(); };
    const visible = () => { if (document.visibilityState === "hidden") pause(); else resume(); };
    window.addEventListener("blur", pause); window.addEventListener("pagehide", hide);
    window.addEventListener("focus", resume); window.addEventListener("pageshow", resume); document.addEventListener("visibilitychange", visible);
    return () => { live.current = false; close(); actionsRef.current.cancel(postingId);
      window.removeEventListener("blur", pause); window.removeEventListener("pagehide", hide);
      window.removeEventListener("focus", resume); window.removeEventListener("pageshow", resume); document.removeEventListener("visibilitychange", visible); };
  }, [close, postingId]);
  // 일반 세션 대기·500은 편집을 유지한다. 원본·회원·인증 거절 경계 변경은 paint 전에 정리한다.
  useLayoutEffect(() => () => close(), [sourceLoading, sourceToken, identity, sessionChanged, close]);
  useEffect(() => {
    if (!mode || !actions.ready || away || baseScope !== identity || !dialog.current) return;
    const el = dialog.current, token = owner.current, button = trigger.current, root = panel.current;
    farmEmployerModalOwners.set(document, token);
    const inert: Array<{ node: HTMLElement; was: boolean }> = [];
    let branch = el.parentElement;
    while (branch && branch !== document.body) {
      for (const sibling of Array.from(branch.parentElement?.children ?? [])) if (sibling !== branch && sibling instanceof HTMLElement) {
        inert.push({ node: sibling, was: sibling.hasAttribute("inert") }); sibling.setAttribute("inert", "");
      }
      branch = branch.parentElement;
    }
    const fields = () => Array.from(el.querySelectorAll<HTMLElement>("button:not(:disabled),select:not(:disabled),input:not(:disabled)"));
    const focus = () => (fields()[0] ?? el).focus();
    const keydown = (e: KeyboardEvent) => {
      if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); close(); }
      if (e.key === "Tab") { e.preventDefault(); const list = fields(), n = list.indexOf(document.activeElement as HTMLElement);
        if (list.length) list[(n + (e.shiftKey ? -1 : 1) + list.length) % list.length].focus(); else el.focus(); }
    };
    const focusin = (e: FocusEvent) => { if (e.target instanceof Node && !el.contains(e.target)) focus(); };
    document.addEventListener("keydown", keydown, true); document.addEventListener("focusin", focusin, true); focus();
    return () => {
      document.removeEventListener("keydown", keydown, true); document.removeEventListener("focusin", focusin, true);
      for (const item of inert) if (!item.was) item.node.removeAttribute("inert");
      if (!modeRef.current && farmEmployerModalOwners.get(document) === token) farmEmployerModalOwners.delete(document);
      if (!awayRef.current && actionsRef.current.ready && document.visibilityState !== "hidden") { if (button?.isConnected && !button.disabled) button.focus(); else root?.focus(); }
    };
  }, [mode, actions.ready, away, baseScope, identity, close]);
  async function load(button?: HTMLButtonElement) {
    const currentOwner = farmEmployerModalOwners.get(document);
    const otherDialog = () => Array.from(document.querySelectorAll('[role="dialog"][aria-modal="true"]')).some(el => el !== dialog.current);
    if (awayRef.current || !actions.ready || actions.busy || sourceLoading || preparingRef.current || entry?.loading ||
      (currentOwner && currentOwner !== owner.current) || otherDialog()) return;
    const hadDialog = dialog.current !== null;
    const n = ++seq.current; preparingRef.current = true; setPreparing(true); setConfirmed(false);
    // 비교 조회도 편집창을 열므로 일반 준비와 같은 소유권을 사용한다.
    if (button) trigger.current = button;
    farmEmployerModalOwners.set(document, owner.current);
    let opened = false;
    try {
      const current = await actionsRef.current.load(postingId);
      if (!live.current || n !== seq.current || !actionsRef.current.ready || awayRef.current || !current || farmEmployerModalOwners.get(document) !== owner.current || otherDialog()) return;
      setConfirmed(false); setBase(current); setBaseScope(identity); setChoice(actionsRef.current.draftFor(postingId) ?? { provinceCode: current.provinceCode ?? "", districtCode: current.districtCode ?? "" });
      setMode("editing"); opened = true;
    } finally {
      if (n === seq.current) { preparingRef.current = false; setPreparing(false); if (!opened && !hadDialog && farmEmployerModalOwners.get(document) === owner.current) farmEmployerModalOwners.delete(document); }
    }
  }
  const valid = !!options.data?.districts.some(d => d.provinceCode === choice.provinceCode && d.code === choice.districtCode);
  const allow = !away && baseScope === identity && actions.ready && !actions.busy && !sourceLoading && !entry?.loading && !entry?.unresolved && !entry?.needsComparison &&
    confirmed && valid && !!base && entry?.current === base;
  const name = (province: string | null, district: string | null) => {
    const row = options.data?.districts.find(d => d.provinceCode === province && d.code === district);
    return row ? row.name === row.provinceName ? row.name : row.provinceName + " " + row.name : district ?? "지역 미등록";
  };
  async function save() {
    if (!allow || writing.current) return;
    writing.current = true; const e = epoch.current;
    try {
      const result = await actionsRef.current.save(postingId, choice);
      if (!live.current) return;
      if (result) { if (epoch.current === e) close(); onChanged(); }
      else if (epoch.current === e) { setMode("editing"); setConfirmed(false); }
    } finally { writing.current = false; }
  }
  async function retry() {
    if (awayRef.current || !entry?.request || !actions.ready || actions.busy || writing.current) return;
    writing.current = true;
    try { const result = await actionsRef.current.save(postingId, entry.request, true); if (live.current && result) onChanged(); }
    finally { writing.current = false; }
  }
  return <section ref={panel} className="farm-posting-region" tabIndex={-1} aria-label="공고 검색 지역 보완">
    <h3>검색 지역 확인</h3>
    {away || !actions.ready ? <><p role="status">{away ? "창으로 돌아오면 로그인 상태를 확인하고 보관한 지역 선택을 복원해요." : "로그인 상태를 확인한 뒤 검색 지역을 확인해 주세요."}</p>
      {!away && actions.sessionError && <p role="alert">{actions.sessionError.message}</p>}
      {!away && <button type="button" className="secondary" onClick={actions.recheckSession}>로그인 상태 확인</button>}
      {!away && mode && baseScope === identity && !actions.sessionError?.sessionChanged && <button type="button" className="secondary"
        onClick={() => { close(); panel.current?.focus(); }}>보관한 지역 편집 닫기</button>}</> : <>
      <p className="fine">지역 미등록 공고는 지역을 선택하지 않은 검색에만 나와요. 주소·좌표·약정은 변경하지 않아요.</p>
      <button type="button" className="secondary" disabled={actions.busy || sourceLoading || preparing || entry?.unresolved || entry?.loading}
        onClick={e => { void load(e.currentTarget); }}>검색 지역 확인·보완</button>
      {preparing && <p role="status">최신 검색 지역을 확인하고 있어요.</p>}
      {entry?.saving && <p role="status">검색 지역을 저장하고 있어요.</p>}
      {entry?.success && <p role="status">최근 저장 응답: {name(entry.success.provinceCode, entry.success.districtCode)}</p>}
      {entry?.notice && <p role="status">{entry.notice}</p>}
      {entry?.error && <p role="alert">{entry.error.message}</p>}{entry?.readError && <p role="alert">{entry.readError.message}</p>}
      {entry?.unresolved && <><p role="alert">검색 지역 저장 결과가 미확정이에요. 새 저장 대신 최신 조회 또는 최초 본문으로 확인해 주세요.</p>
        <button type="button" className="secondary" disabled={actions.busy || preparing} onClick={() => { void retry(); }}>같은 요청으로 검색 지역 결과 확인</button></>}
      {(entry?.unresolved || entry?.needsComparison) && !mode && <button type="button" className="secondary" disabled={actions.busy || preparing}
        onClick={e => { void load(e.currentTarget); }}>최신 검색 지역과 비교</button>}
    </>}
    {mode && base && baseScope === identity && !away && actions.ready && <div className="modal-shade" onClick={close}><section ref={dialog} className="sheet" tabIndex={-1} role="dialog"
      aria-modal="true" aria-label="검색 지역 확인·보완" onClick={e => e.stopPropagation()}>
      <h3>{mode === "editing" ? "검색 지역을 확인해 주세요" : "이 검색 지역을 저장할까요?"}</h3>
      <p>현재 작업지: {base.workLocation}</p><p>최신 검색 지역: {name(base.provinceCode, base.districtCode)} · 버전 {base.version}</p>
      <p className="fine">기존 주소·좌표·공고 조건·과거 약정은 그대로 유지합니다.</p>
      {options.error && <><p role="alert">{options.error.message}</p><button type="button" onClick={options.retry}>지역 목록 다시 조회</button></>}
      {mode === "editing" ? <form onSubmit={e => { e.preventDefault(); if (allow) setMode("confirming"); }}>
        <FarmSearchRegionFields districts={options.data?.districts ?? []} value={choice} disabled={actions.busy || entry?.unresolved}
          onChange={v => { setChoice(v); setConfirmed(false); actions.remember(postingId, v); }} />
        <label><input type="checkbox" checked={confirmed} disabled={actions.busy || entry?.unresolved || !valid}
          onChange={e => setConfirmed(e.currentTarget.checked)} />작업지 주소와 선택한 검색 지역을 확인했어요.</label>
        <button type="submit" className="primary" disabled={!allow}>저장 내용 확인</button>
      </form> : <><p>저장할 검색 지역: {name(choice.provinceCode, choice.districtCode)}</p>
        <button type="button" className="secondary" disabled={actions.busy} onClick={() => setMode("editing")}>선택 다시 확인</button>
        <button type="button" className="primary" disabled={!allow} onClick={() => { void save(); }}>검색 지역 저장</button></>}
      {(entry?.needsComparison || entry?.unresolved) && <button type="button" className="secondary" disabled={actions.busy || preparing}
        onClick={e => { void load(e.currentTarget); }}>최신 검색 지역과 비교</button>}
      {entry?.error && <p role="alert">{entry.error.message}</p>}{entry?.readError && <p role="alert">{entry.readError.message}</p>}
      {entry?.notice && <p role="status">{entry.notice}</p>}
      {entry?.unresolved && <><p role="alert">이전 저장 결과가 미확정이라 새 저장은 잠겨 있어요. 최초 요청으로 결과를 확인할 수 있어요.</p>
        <button type="button" className="secondary" disabled={actions.busy || preparing} onClick={() => { void retry(); }}>같은 요청으로 검색 지역 결과 확인</button></>}
      <button type="button" className="secondary" onClick={close}>{entry?.saving ? "입력창 닫기" : "돌아가기"}</button>
    </section></div>}
  </section>;
}
