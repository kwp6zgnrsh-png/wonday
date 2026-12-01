import { useState } from "react";
import type { FormEvent } from "react";
import agriworkSymbol from "./assets/agriwork-symbol.png";
import type { FarmSessionMember } from "./farmAuthApi";
import type { FarmAuthController } from "./useFarmAuth";

type FarmRoleChoice = "근로자" | "고용주";
export default function FarmLogin({ auth, role, onRoleChange, workerOnly = false, onSuccess, onSignup, initialLoginId = "" }: {
  initialLoginId?: string;
  auth: FarmAuthController;
  role: string;
  onRoleChange: (role: FarmRoleChoice) => void;
  workerOnly?: boolean;
  onSuccess: (member: FarmSessionMember) => void;
  onSignup: () => void;
}) {
  const [roleError, setRoleError] = useState("");
  const busy = auth.operation !== null;
  const workerMismatch = workerOnly && auth.member?.role === "EMPLOYER";

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = event.currentTarget;
    const fields = new FormData(form);
    const loginId = String(fields.get("loginId") ?? "");
    const password = String(fields.get("password") ?? "");
    setRoleError("");
    const member = await auth.login(loginId, password);
    const passwordInput = form.elements.namedItem("password");
    if (passwordInput instanceof HTMLInputElement) passwordInput.value = "";
    if (!member) return;
    if (workerOnly && member.role !== "WORKER") {
      setRoleError("근로자 계정으로 로그인해 주세요.");
      return;
    }
    onSuccess(member);
  }

  return <div className="login-page farm-server-login">
    <img className="farm-login-symbol" src={agriworkSymbol} width={44} height={44} alt="" />
    <h2>반가워요.<br />오늘의 일을 시작해요.</h2>
    <p>{workerOnly ? "등록된 근로자 계정으로 로그인해 주세요." : "농업 플랫폼에 등록된 계정으로 로그인하세요."}</p>
    {!workerOnly && <div className="segmented" role="group" aria-label="로그인할 이용 유형">
      {(["근로자", "고용주"] as const).map(value => <button key={value} type="button" disabled={busy}
        className={role === value ? "active" : ""} aria-pressed={role === value}
        onClick={() => { setRoleError(""); onRoleChange(value); }}>{value}</button>)}
    </div>}
    <form method="post" onSubmit={submit} aria-busy={busy}>
      <label>아이디<input name="loginId" autoComplete="username" defaultValue={initialLoginId} required disabled={busy} /></label>
      <label>비밀번호<input name="password" type="password" autoComplete="current-password" required disabled={busy} /></label>
      <button type="submit" className="primary" disabled={busy}>
        {auth.operation === "restore" ? "로그인 상태 확인 중…" : auth.operation === "login" ? "로그인 중…" : "로그인"} <span>↗</span>
      </button>
    </form>
    {auth.status === "checking" && <p className="fine" role="status">서버에서 로그인 상태를 확인하고 있어요.</p>}
    {(roleError || workerMismatch || auth.error) && <p className="farm-auth-error" role="alert">
      {auth.error || roleError || (workerMismatch ? "근로자 계정으로 로그인해 주세요." : "")}
    </p>}
    {workerMismatch && <button className="secondary" type="button" disabled={busy} onClick={async () => {
      if (busy) return;
      if (await auth.logout()) setRoleError("");
    }}>{auth.operation === "logout" ? "로그아웃 중…" : "로그아웃하고 다른 계정으로 로그인"}</button>}
    {auth.status === "error" && <button className="secondary" type="button" disabled={busy}
      onClick={() => { void auth.refresh(); }}>로그인 상태 다시 확인</button>}
    {!workerOnly && <button type="button" className="text-button farm-signup-link" disabled={busy} onClick={onSignup}>
      처음이신가요? 회원가입
    </button>}
    <p className="fine">로그인한 계정의 이용 유형에 맞는 화면으로 이동해요.</p>
  </div>;
}
