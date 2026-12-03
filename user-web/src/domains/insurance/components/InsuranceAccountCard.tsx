import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import InsuranceAccountFields from "./InsuranceAccountFields";
import { readInsuranceAccount } from "../model/insuranceAccountForm";
import { getInsuranceCsrfHeaders } from "../api/insuranceAuthApi";
import { insuranceGet } from "../../../../../shared/insuranceApi";
import { signupBanks } from "../../farm/model/farmSignupForm";

type Account = { registered: boolean; bankCode: string | null; maskedAccountNumber: string | null; accountHolderName: string | null };
function AccountEditor({ onSessionCheck, initiallyEditing = false }: { onSessionCheck: () => void; initiallyEditing?: boolean }) {
  const [account, setAccount] = useState<Account | null>(null);
  const [editing, setEditing] = useState(initiallyEditing);
  const [started, setStarted] = useState(initiallyEditing);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  const [retry, setRetry] = useState(0);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => {
    if (!started) return;
    const controller = new AbortController();
    void insuranceGet<Account>("/member/account", controller.signal).then(value => {
      if (!controller.signal.aborted) { setAccount(value); setError(""); }
    }).catch(() => { if (!controller.signal.aborted) setError("계좌를 조회하지 못했어요. 다시 조회해 주세요."); });
    return () => { controller.abort(); pending.current?.abort(); };
  }, [retry, started]);
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (pending.current) return;
    let input;
    try { input = readInsuranceAccount(event.currentTarget); } catch (failure) { setError((failure as Error).message); return; }
    const controller = new AbortController(); pending.current = controller;
    setBusy(true); setError(""); setMessage("");
    try {
      const headers = await getInsuranceCsrfHeaders(controller.signal);
      const response = await fetch("/api/insurance/member/account", { method: "PUT", credentials: "same-origin", signal: controller.signal,
        headers: { ...headers, "Content-Type": "application/json" }, body: JSON.stringify(input) });
      if (response.status === 401 || response.status === 403) { onSessionCheck(); throw new Error("로그인 상태를 다시 확인해 주세요."); }
      if (!response.ok) throw new Error("계좌를 저장하지 못했어요. 입력 정보와 서버 연결을 확인해 주세요.");
      const result = await response.json() as Account;
      if (!controller.signal.aborted) { setAccount(result); setEditing(false); setMessage("계좌를 등록했어요."); }
    } catch (failure) { if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : "계좌 등록에 실패했어요."); }
    finally {
      if (pending.current === controller) pending.current = null;
      if (!controller.signal.aborted) setBusy(false);
    }
  }
  return <section className="insurance-account-card card" aria-label="MY 계좌 등록">
    <h3>MY 계좌</h3>
    {!started && <button type="button" className="primary" onClick={() => { setStarted(true); setEditing(true); }}>계좌 등록</button>}
    {started && !account && !error && <p role="status">계좌 정보를 확인하고 있어요.</p>}
    {editing && account?.registered && <p>현재 계좌: {account.maskedAccountNumber}</p>}
    {!editing && account && <>{account.registered ? <p className="insurance-account-summary">{signupBanks.find(([code]) => code === account.bankCode)?.[1] ?? account.bankCode} · {account.maskedAccountNumber} · {account.accountHolderName}</p> : <p>등록된 계좌가 없어요.</p>}
      <button type="button" className="primary" onClick={() => { setEditing(true); setMessage(""); setError(""); }}>{account.registered ? "계좌 수정" : "계좌 등록"}</button></>}
    {editing && account && <form onSubmit={save}><fieldset disabled={busy} className="insurance-account-editor"><InsuranceAccountFields />
      <button className="primary">{busy ? "저장 중…" : "계좌 저장"}</button><button type="button" className="text-button" onClick={() => { setEditing(false); setError(""); }}>취소</button>
    </fieldset></form>}
    {error && <><p role="alert">{error}</p>{!account && <button type="button" className="text-button" onClick={() => setRetry(value => value + 1)}>다시 조회</button>}</>}
    {message && <p role="status">{message}</p>}
  </section>;
}

export default function InsuranceAccountCard(props: { onSessionCheck: () => void; initiallyEditing?: boolean }) {
  return import.meta.env.VITE_INSURANCE_ACCOUNT_ENABLED === "true" ? <AccountEditor {...props} /> : <section className="insurance-account-card card" aria-label="MY 계좌"><h3>MY 계좌</h3><p className="fine" role="status">계좌 등록 기능을 준비 중이에요.</p></section>;
}
