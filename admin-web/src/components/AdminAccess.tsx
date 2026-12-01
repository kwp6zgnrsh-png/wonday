import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import type { AdminIdentity } from "../api/adminClaimApi";
import { AdminApiError } from "../api/adminApi";
import { checkAdminSession, connectAdmin, disconnectAdmin } from "../api/adminAccessApi";

type Props = { member: AdminIdentity | null; contextKey: string; preview: boolean; onStart: () => void;
  onConnected: (member: AdminIdentity, sameContext: boolean) => void; onDisconnected: () => void; onUnknown: () => void; onPreview: () => void };
export default function AdminAccess(props: Props) {
  const [open, setOpen] = useState(false); const [busy, setBusy] = useState(false); const [error, setError] = useState<string | null>(null);
  const dialog = useRef<HTMLDialogElement>(null); const pending = useRef<AbortController | null>(null); const context = useRef(props.contextKey);
  useEffect(() => { context.current = props.contextKey; }, [props.contextKey]);
  useEffect(() => () => pending.current?.abort(), []);
  useEffect(() => {
    if (!open) return; const element = dialog.current!; element.showModal();
    return () => element.close();
  }, [open]);
  async function run(action: "login" | "check" | "logout", credentials?: { loginId: string; password: string }) {
    if (pending.current) return;
    const controller = new AbortController(), startedAt = context.current; pending.current = controller;
    setBusy(true); setError(null); props.onStart();
    try {
      const member = action === "login" ? await connectAdmin(credentials!.loginId, credentials!.password, controller.signal)
        : action === "check" ? await checkAdminSession(controller.signal) : (await disconnectAdmin(controller.signal), null);
      if (controller.signal.aborted || pending.current !== controller) return;
      pending.current = null; setBusy(false); setOpen(false);
      if (member) props.onConnected(member, startedAt === context.current); else props.onDisconnected();
    } catch (failure) {
      if (controller.signal.aborted || pending.current !== controller) return;
      pending.current = null; setBusy(false); props.onUnknown();
      setError(failure instanceof AdminApiError ? failure.message : "접속 결과를 확인하지 못했어요. 접속 상태를 다시 확인해 주세요.");
    }
  }
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); const form = event.currentTarget, data = new FormData(form);
    const loginId = String(data.get("loginId") ?? ""), password = String(data.get("password") ?? "");
    (form.elements.namedItem("password") as HTMLInputElement).value = "";
    void run("login", { loginId, password });
  }
  return <section className="admin-session-bar" aria-label="관리자 접속">
    <div><strong>{props.member ? `${props.member.name} · 관리자 접속됨` : "관리자 접속"}</strong>
      <small>{props.preview ? "합성 데이터 시연 화면" : props.member ? "실제 보험 서버 조회" : "관리자 인증 후 서버 조회"}</small></div>
    <div className="admin-session-actions">
      <button className="secondary small" disabled={busy} onClick={() => { setError(null); setOpen(true); }}>관리자 계정으로 접속</button>
      <button className="secondary small" disabled={busy} onClick={() => { void run("check"); }}>접속 상태 확인</button>
      {props.member && <><button className="secondary small" disabled={busy} onClick={() => { void run("check"); }}>실제 고객 목록</button>
        <button className="secondary small" disabled={busy} onClick={() => { void run("logout"); }}>로그아웃</button></>}
      {!busy && <button className="text-button" onClick={() => { setError(null); props.onPreview(); }}>시연 화면 보기</button>}
    </div>
    {error && !open && <p role="alert">{error}</p>}
    {open && <dialog ref={dialog} className="admin-session-dialog" aria-labelledby="admin-connect-title" onCancel={event => { if (busy) event.preventDefault(); else setOpen(false); }}>
      <h2 id="admin-connect-title">관리자 계정으로 접속</h2><p>보험 서버에 등록된 관리자 계정으로 실제 고객 정보를 조회합니다.</p>
      <form onSubmit={submit} aria-busy={busy}>
        <fieldset disabled={busy}><label>관리자 아이디<input name="loginId" autoComplete="username" maxLength={100} required autoFocus /></label>
          <label>비밀번호<input name="password" type="password" autoComplete="current-password" maxLength={72} required /></label></fieldset>
        {error && <p role="alert">{error}</p>}
        <div className="dialog-actions"><button className="secondary" type="button" disabled={busy} onClick={() => setOpen(false)}>닫기</button>
          <button className="primary" disabled={busy}>{busy ? "접속 확인 중…" : "접속"}</button></div>
      </form>
    </dialog>}
  </section>;
}
