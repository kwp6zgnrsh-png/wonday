import { useEffect, useRef } from "react";
import type { FormEvent } from "react";
import type { InsuranceAuthController } from "./useInsuranceAuth";

export function InsuranceLogin({ auth, onSuccess, onSignup }: {
  auth: InsuranceAuthController; onSuccess: () => void; onSignup: () => void;
}) {
  const mounted = useRef(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  // 완료 후 다른 앱으로 이동시키지 않도록 화면 변경은 App의 현재 위치도 확인한다.
  const busy = auth.operation !== null;
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = event.currentTarget;
    const fields = new FormData(form);
    const member = await auth.login(String(fields.get("loginId") ?? ""), String(fields.get("password") ?? ""));
    const password = form.elements.namedItem("password");
    if (password instanceof HTMLInputElement) password.value = "";
    if (mounted.current && member?.role === "WORKER") onSuccess();
  }
  return <div className="login-page insurance-server-login">
    <h2>안심의 시작,<br/>WONDAY 보험.</h2>
    <p>보험 서비스에 등록된 계정으로 로그인하세요.</p>
    <form method="post" onSubmit={submit} aria-busy={busy}>
      <label>아이디<input name="loginId" autoComplete="username" required maxLength={100} disabled={busy}/></label>
      <label>비밀번호<input name="password" type="password" autoComplete="current-password" required disabled={busy}/></label>
      <button className="primary" disabled={busy}>{auth.operation === "restore" ? "로그인 상태 확인 중…" : auth.operation === "login" ? "로그인 중…" : "로그인"}</button>
    </form>
    <InsuranceAuthMessage auth={auth}/>
    {auth.member?.role === "ADMIN" && <><p role="alert" className="farm-auth-error">고객용 보험 앱은 근로자 계정으로 이용해 주세요.</p><button className="secondary" disabled={busy} onClick={() => { void auth.logout(); }}>관리자 계정 로그아웃</button></>}
    <button type="button" className="text-button" disabled={busy} onClick={onSignup}>처음이신가요? 회원가입</button>
  </div>;
}

export function InsuranceAuthMessage({ auth }: { auth: InsuranceAuthController }) {
  return <>
    {auth.error && <p className="farm-auth-error" role="alert">{auth.error}</p>}
    {auth.status === "error" && <button type="button" className="secondary" disabled={auth.operation !== null} onClick={() => { void auth.refresh(); }}>로그인 상태 다시 확인</button>}
  </>;
}

export function InsuranceSignup({ auth, onSuccess }: { auth: InsuranceAuthController; onSuccess: () => void }) {
  const mounted = useRef(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  const busy = auth.operation !== null;
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = event.currentTarget;
    const fields = new FormData(form);
    const success = await auth.signup({ loginId: String(fields.get("loginId") ?? ""), name: String(fields.get("name") ?? ""),
      password: String(fields.get("password") ?? ""), nationalityType: fields.get("nationalityType") === "FOREIGN" ? "FOREIGN" : "DOMESTIC" });
    const password = form.elements.namedItem("password");
    if (password instanceof HTMLInputElement) password.value = "";
    if (success && mounted.current) onSuccess();
  }
  return <form method="post" className="insurance-server-signup" onSubmit={submit} aria-busy={busy}>
    <label>이름<input name="name" autoComplete="name" required maxLength={100} disabled={busy}/></label>
    <label>아이디<input name="loginId" autoComplete="username" required maxLength={100} disabled={busy}/></label>
    <label>비밀번호<input name="password" type="password" autoComplete="new-password" required minLength={8} maxLength={72} disabled={busy}/></label>
    <label>내·외국인 구분<select name="nationalityType" defaultValue="DOMESTIC" disabled={busy}><option value="DOMESTIC">내국인</option><option value="FOREIGN">외국인</option></select></label>
    <InsuranceAuthMessage auth={auth}/>
    <button className="primary" disabled={busy}>{auth.operation === "signup" ? "가입 중…" : "회원가입"}</button>
    <p className="fine">가입 후 로그인해 주세요. 본인 확인과 농업 계정 연동은 보험 가입 과정에서 진행합니다.</p>
  </form>;
}
