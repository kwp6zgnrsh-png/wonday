import { useEffect, useId, useRef, useState } from "react";
import { formatSignupAccount, signupBanks } from "../model/farmSignupForm";
import DemoAccountVerification from "../../../shared/components/DemoAccountVerification";
import { normalizeSalaryAccount } from "../api/farmSalaryAccountApi";
import type { SalaryAccountInput, SalaryAccountState } from "../api/farmSalaryAccountApi";
import { useFarmSalaryAccount } from "../hooks/useFarmSalaryAccount";

const bankName = (code: string | null) => signupBanks.find(([value]) => value === code)?.[1] ?? ("은행 코드 " + (code ?? "미확인"));
export default function FarmServerSalaryAccountCard({ memberId, initiallyEditing = false, onInitialEditConsumed, onCheckSession }: {
  memberId: number; initiallyEditing?: boolean; onInitialEditConsumed?: () => void; onCheckSession: () => void;
}) {
  const query = useFarmSalaryAccount(memberId);
  const [editing, setEditing] = useState(initiallyEditing);
  const [confirmRemoval, setConfirmRemoval] = useState(false);
  const [editorRevision, setEditorRevision] = useState(0);
  const titleId = useId();
  const section = useRef<HTMLElement>(null);
  const initialEdit = useRef(initiallyEditing);
  const account = query.account;
  const [autoOpened, setAutoOpened] = useState(false);
  if (account?.registered === false && !autoOpened) { setAutoOpened(true); setEditing(true); }
  const showEditor = editing || account?.registered === false;
  useEffect(() => {
    if (!initialEdit.current) return;
    onInitialEditConsumed?.();
    const frame = window.requestAnimationFrame(() => section.current?.scrollIntoView({ block: "start", behavior: "instant" }));
    return () => window.cancelAnimationFrame(frame);
  }, [onInitialEditConsumed]);
  function reload() {
    if (query.refresh()) { setEditing(false); setConfirmRemoval(false); }
  }
  async function save(input: SalaryAccountInput, beforeSend: () => void) {
    const success = await query.save(input, beforeSend);
    if (success) { setEditing(false); setConfirmRemoval(false); }
  }
  async function remove() {
    setConfirmRemoval(false);
    const success = await query.remove();
    if (success) setEditing(false);
  }
  return <section ref={section} className="farm-profile-section farm-salary-section" aria-labelledby={titleId}>
    <h3 id={titleId}>급여 수령 계좌</h3>
    <div className="farm-salary-card">
      {(account?.registered || query.error || query.needsRefresh) && <button type="button" className="text-button" disabled={query.busy} onClick={reload}>최신 계좌 조회</button>}
      {query.loading && <p role="status">계좌 정보를 불러오고 있어요.</p>}
      {query.notice && <p className="farm-salary-note" role="status">{query.notice}</p>}
      {query.error && <p className="farm-salary-error" role="alert">{query.error.message}</p>}
      {query.sessionBlocked && <button type="button" className="secondary" onClick={onCheckSession}>로그인 상태 확인</button>}
      {!query.sessionBlocked && query.needsRefresh && !query.loading && <p className="fine" role="status">추가 저장·해제 전에 최신 계좌를 조회하고 확인해 주세요. 요청은 자동으로 다시 보내지 않아요.</p>}
      {!query.sessionBlocked && account && <>
        {query.needsRefresh && <p className="fine">아래는 이전 조회 정보예요.</p>}
            {account.registered && (!showEditor || query.needsRefresh) && <div className="farm-salary-summary">
              <strong>{bankName(account.bankCode)}</strong><span>{account.maskedAccountNumber}</span><span>{account.accountHolderName}</span>
            </div>}
            {!confirmRemoval ? (!showEditor || query.needsRefresh) && <div className="farm-salary-actions">
              {account.registered && (!showEditor || query.needsRefresh) && <button type="button" className="secondary" disabled={query.busy || query.needsRefresh} onClick={() => setConfirmRemoval(true)}>계좌 해제</button>}
              <button type="button" className="primary" aria-expanded={showEditor} disabled={query.busy || query.needsRefresh} onClick={() => setEditing(value => !value)}>{account.registered ? "계좌 수정" : "계좌 등록"}</button>
            </div> : <div className="farm-salary-removal" role="group" aria-label="계좌 해제 확인">
              <p>급여 수령 계좌 연결을 해제할까요?</p>
              <div className="farm-salary-actions"><button type="button" className="secondary" disabled={query.busy} onClick={() => setConfirmRemoval(false)}>취소</button>
                <button type="button" className="primary" disabled={query.busy || query.needsRefresh} onClick={() => { void remove(); }}>계좌 해제 확인</button></div>
            </div>}
        <div className="farm-salary-reward-info"><div className="farm-salary-reward-description"><span className="farm-salary-reward-condition">우리은행 계좌로 월 급여 <strong>100만원 이상 3개월</strong> 수령 시,</span><span className="farm-salary-reward-points"><strong>5,000P</strong> 지급</span></div></div>
        {showEditor && !query.needsRefresh && <>
          <AccountEditor key={memberId+":"+editorRevision} account={account} busy={query.busy} onSave={save} onCancel={() => {setEditing(false);setEditorRevision(value=>value+1);}} />
        </>}
      </>}
      {query.phase === "saving" && <p role="status">계좌를 저장하고 있어요.</p>}
      {query.phase === "removing" && <p role="status">계좌를 해제하고 최신 상태를 확인하고 있어요.</p>}
    </div>
  </section>;
}
function AccountEditor({ account, busy, onSave, onCancel }: {
  account: SalaryAccountState; busy: boolean; onSave: (input: SalaryAccountInput, beforeSend: () => void) => Promise<void>; onCancel: () => void;
}) {
  const noteId = useId();
  const picker = useRef<HTMLDetailsElement>(null);
  const known = signupBanks.some(([code]) => code === account.bankCode);
  const [bank, setBank] = useState(account.registered ? known ? account.bankCode! : "custom" : "");
  const [custom, setCustom] = useState(account.registered && !known ? account.bankCode! : "");
  const [number, setNumber] = useState("");
  const numberField = useRef<HTMLInputElement>(null);
  const [holder, setHolder] = useState(account.accountHolderName ?? "");
  const [error, setError] = useState("");
  const code = bank === "custom" ? custom : bank;
  const bankReady = /^[0-9]{3}$/.test(code);
  const label = bank === "custom" ? "직접 입력 (" + custom + ")" : signupBanks.find(([value]) => value === bank)?.[1] ?? "은행 선택";
  useEffect(() => {
    const clear = () => {
      if (numberField.current) numberField.current.value = "";
      setNumber(""); setHolder(""); setBank(""); setCustom("");
    };
    window.addEventListener("pagehide", clear);
    return () => window.removeEventListener("pagehide", clear);
  }, []);
  function choose(value: string) {
    if (busy) return;
    setBank(value); setNumber(""); setError("");
    if (picker.current) picker.current.open = false;
  }
  return <form method="post" autoComplete="off" aria-label="급여 수령 계좌 수정" aria-busy={busy} onSubmit={async event => {
    event.preventDefault();
    if (busy) return;
    let input: SalaryAccountInput;
    try { input = normalizeSalaryAccount({ bankCode: code, accountNumber: number, accountHolderName: holder }); }
    catch (problem) { setError(problem instanceof Error ? problem.message : "입력값을 확인해 주세요."); return; }
    if (new FormData(event.currentTarget).get("accountDemoVerified") !== "verified") {
      setError("계좌의 1원 체험 인증을 완료해 주세요."); return;
    }
    setError("");
    // 전처리 실패는 입력을 보존하고 실제 PUT 직전에만 번호를 지운다.
    await onSave(input, () => {
      if (numberField.current) numberField.current.value = "";
      setNumber("");
    });
  }}>
    <fieldset className="farm-salary-fields farm-my-account-fields" disabled={busy}>
      <legend>계좌 정보</legend>
      <div className="farm-bank-field"><span id={noteId + "-bank"}>은행명</span>
        <details className="farm-multi-select farm-bank-picker" ref={picker}>
          <summary aria-labelledby={noteId + "-bank " + noteId + "-selected"} aria-disabled={busy}
            onClick={event => { if (busy) event.preventDefault(); }}>
            <span id={noteId + "-selected"}>{label}</span><svg className="farm-multi-chevron" viewBox="0 0 12 12" fill="currentColor" aria-hidden="true"><path d="M1 1.67h10L6 10.33Z" /></svg>
          </summary>
          <div className="farm-bank-options" role="group" aria-label="은행 선택">
            <button type="button" aria-pressed={bank === ""} onClick={() => choose("")}>선택 안 함</button>
            {signupBanks.map(([value, name]) => <button key={value} type="button" aria-pressed={bank === value} onClick={() => choose(value)}>
              {name}{bank === value && <span aria-hidden="true">✓</span>}</button>)}
            <button type="button" aria-pressed={bank === "custom"} onClick={() => choose("custom")}>기타 은행 · 코드 직접 입력</button>
          </div>
        </details>
      </div>
      {bank === "custom" && <label>은행 코드<input name="bankCode" inputMode="numeric" value={custom} maxLength={3} pattern="[0-9]{3}" required
        onChange={event => { setCustom(event.currentTarget.value); setNumber(""); }} placeholder="숫자 3자리" /></label>}
      <label>계좌번호<input ref={numberField} name="accountNumber" value={number} disabled={!bankReady || busy} onChange={event => {
        setNumber(formatSignupAccount(event.currentTarget.value, code)); setError("");
      }} inputMode="numeric" maxLength={100} placeholder={bankReady ? "" : "은행을 먼저 선택하세요"} autoComplete="off" required /></label>
      {account.registered && <p className="fine">기존 번호는 불러오지 않아요. 교체할 계좌번호 전체를 새로 입력해 주세요.</p>}
      <label>예금주<input name="accountHolderName" value={holder} onChange={event => setHolder(event.currentTarget.value)} maxLength={100} placeholder="예금주 이름" autoComplete="off" required /></label>
      <DemoAccountVerification key={JSON.stringify([code, number.replace(/-/g, ""), holder])} ready={bankReady && /^[0-9]{1,30}$/.test(number.replace(/-/g, "")) && !!holder.trim()} />
      {error && <p className="farm-salary-error" role="alert">{error}</p>}
      <div className="farm-salary-actions">
        <button type="button" className="secondary" onClick={() => { setNumber(""); onCancel(); }}>취소</button>
        <button type="submit" className="primary" disabled={!bankReady || !number || !holder.trim()}>{busy ? "저장 중…" : "계좌 저장"}</button>
      </div>
    </fieldset>
  </form>;
}
