import { readPlatformDraft } from "../model/platformConsentDraft";
import PlatformPrivacyConsent from "./PlatformPrivacyConsent";
import PhoneSmsVerification from "../../../shared/components/PhoneSmsVerification";
import { useCallback, useEffect, useRef, useState } from "react";
import InsuranceIdentityMismatchDialog from "./InsuranceIdentityMismatchDialog";
import type { FormEvent } from "react";
import type { InsuranceAuthController } from "../hooks/useInsuranceAuth";

export function InsuranceLogin({ auth, onSuccess, onSignup, initialLoginId = "" }: {
  auth: InsuranceAuthController; onSuccess: () => void; onSignup: () => void; initialLoginId?: string;
}) {
  const mounted = useRef(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  // 완료 후 다른 앱으로 이동시키지 않도록 화면 변경은 App의 현재 위치도 확인한다.
  const busy = auth.operation !== null;
  const credentialError = auth.error?.includes("아이디와 비밀번호") ? auth.error : null;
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
      <label>아이디<input name="loginId" defaultValue={initialLoginId} autoComplete="username" required maxLength={100} disabled={busy} aria-invalid={!!credentialError} aria-describedby={credentialError ? "insurance-login-id-error" : undefined}/>
        {credentialError && <span id="insurance-login-id-error" className="insurance-field-error">아이디를 확인해 주세요.</span>}
      </label>
      <label>비밀번호<input name="password" type="password" autoComplete="current-password" required disabled={busy} aria-invalid={!!credentialError} aria-describedby={credentialError ? "insurance-login-password-error" : undefined}/>
        {credentialError && <span id="insurance-login-password-error" className="insurance-field-error" role="alert">{credentialError}</span>}
      </label>
      <button className="primary" disabled={busy}>{auth.operation === "restore" ? "로그인 상태 확인 중…" : auth.operation === "login" ? "로그인 중…" : "로그인"}</button>
    </form>
    {!credentialError && <InsuranceAuthMessage auth={auth}/>}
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

export function InsuranceSignup({ auth, onSuccess, onLoginRequired }: { auth: InsuranceAuthController; onSuccess: () => void; onLoginRequired?: (loginId: string) => void }) {
  const [foreign,setForeign]=useState(false);
  const [popupHost, setPopupHost] = useState<HTMLElement | null>(null);
  const [mismatchDismissed, setMismatchDismissed] = useState(false);
  const [identityFront, setIdentityFront] = useState("");
  const [identityBack, setIdentityBack] = useState("");
  const formRef=useRef<HTMLFormElement>(null);
  const attachForm = useCallback((node: HTMLFormElement | null) => { formRef.current = node; setPopupHost(node?.closest<HTMLElement>('.phone') ?? null); }, []);
  const [stage,setStage]=useState(0);
  const [smsVerified,setSmsVerified]=useState(false);
  const [formError,setFormError]=useState("");
  const [createdLoginId,setCreatedLoginId]=useState("");
  const mounted = useRef(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  const busy = auth.operation !== null;
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || createdLoginId || stage < 5) return;
    if (!smsVerified) { setFormError("현재 전화번호의 인증을 완료해 주세요."); return; }
    const form = event.currentTarget;
    const fields = new FormData(form);
    if (fields.get("password") !== fields.get("confirmPassword")) return setFormError("비밀번호가 일치하지 않아요.");
    if (fields.get("smsVerified") !== "verified") { setFormError("현재 전화번호의 체험 인증을 완료해 주세요."); return; }
    const identityNumber = identityFront + identityBack;
    if (!/^[0-9]{13}$/.test(identityNumber)) { setFormError("식별번호 13자리를 입력해 주세요."); return; }
    let platformConsentDraft;
    try { platformConsentDraft = readPlatformDraft(form, foreign); } catch (failure) { setFormError((failure as Error).message); return; }
    setFormError(""); setMismatchDismissed(false);
    const success = await auth.signup({ loginId: String(fields.get("loginId") ?? ""), name: String(fields.get("name") ?? ""),
      password: String(fields.get("password") ?? ""), phone: String(fields.get("memberPhone") ?? ""), identityNumber, nationalityType: fields.get("nationalityType") === "FOREIGN" ? "FOREIGN" : "DOMESTIC", ...(platformConsentDraft ? { platformConsentDraft, platformConsentAccepted: fields.get("platformConsentAccepted") === "true", consentVersion: String(fields.get("platformConsentVersion") ?? "") } : {}) });
    const password = form.elements.namedItem("password");
    if (password instanceof HTMLInputElement) password.value = "";
    if (success && mounted.current) {
      setIdentityFront(""); setIdentityBack("");
      setCreatedLoginId(String(fields.get("loginId")??""));
      const member = await auth.login(String(fields.get("loginId") ?? ""), String(fields.get("password") ?? ""));
      if (member && mounted.current) onSuccess();
      else if(mounted.current)onLoginRequired?.(String(fields.get("loginId")??""));
    }
  }
  if(createdLoginId)return <><p role="status">회원가입을 완료했어요. 가입한 아이디로 로그인해 주세요.</p><InsuranceLogin auth={auth} initialLoginId={createdLoginId} onSuccess={onSuccess} onSignup={()=>{}} /></>;
  return <form ref={attachForm} method="post" className="insurance-server-signup" onSubmit={submit} aria-busy={busy} onChange={event=>{
      const form=event.currentTarget;
      const names=["name","memberPhone","loginId","password","confirmPassword"];
      if(stage===1)return;
      const field=form.elements.namedItem(names[stage]) as HTMLInputElement | null;
      if(field?.value.trim() && field.checkValidity())setStage(value=>Math.min(5,value+1));
    }}>
      <label>이름<input name="name" autoComplete="name" required maxLength={100} disabled={busy}/></label>
    <label>내·외국인 구분<select name="nationalityType" value={foreign ? "FOREIGN" : "DOMESTIC"} onChange={event => { setForeign(event.target.value === "FOREIGN"); setIdentityFront(""); setIdentityBack(""); }} disabled={busy}><option value="DOMESTIC">내국인</option><option value="FOREIGN">외국인</option></select></label>
    <fieldset className="insurance-signup-identity" disabled={busy}><legend>{foreign ? "외국인등록번호" : "주민등록번호"}</legend>
      <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
        <input name="identityFront" aria-label={`${foreign ? "외국인등록번호" : "주민등록번호"} 앞 6자리`} inputMode="numeric" autoComplete="off" required pattern="[0-9]{6}" maxLength={6} value={identityFront} onChange={event => setIdentityFront(event.target.value.replace(/\D/g, "").slice(0, 6))} style={{ width: "45%", minWidth: 0 }} />
        <span aria-hidden="true">-</span>
        <input name="identityBack" aria-label={`${foreign ? "외국인등록번호" : "주민등록번호"} 뒤 7자리`} type="password" inputMode="numeric" autoComplete="off" required pattern="[0-9]{7}" maxLength={7} value={identityBack} onChange={event => setIdentityBack(event.target.value.replace(/\D/g, "").slice(0, 7))} style={{ width: "50%", minWidth: 0 }} />
      </div>
    </fieldset>
    <div className="farm-signup-reveal" hidden={stage<1}><PhoneSmsVerification disabled={busy} onVerified={verified => { setSmsVerified(verified); if (verified) setStage(value => Math.max(2, value)); }} /></div>
    <div className="farm-signup-reveal" hidden={stage<2}><label>아이디<input name="loginId" autoComplete="username" required maxLength={100} disabled={busy}/></label>
    </div><div className="farm-signup-reveal" hidden={stage<3}><label>비밀번호<input name="password" type="password" autoComplete="new-password" required minLength={8} maxLength={72} disabled={busy}/></label>
    </div><div className="farm-signup-reveal" hidden={stage<4}><label>비밀번호 확인<input name="confirmPassword" type="password" autoComplete="new-password" required minLength={8} maxLength={72} disabled={busy}/></label></div>
    {stage >= 5 && <PlatformPrivacyConsent foreign={foreign} linkOnSignup />}
    <div className="insurance-signup-actions">
    {formError && <p role="alert" className="farm-auth-error">{formError}</p>}
    {auth.error?.startsWith("인증정보가 다릅니다.") ? null : <InsuranceAuthMessage auth={auth}/>}
    {!busy && !mismatchDismissed && popupHost && auth.error?.startsWith("인증정보가 다릅니다.") && <InsuranceIdentityMismatchDialog host={popupHost} onClose={() => { setMismatchDismissed(true); formRef.current?.querySelector<HTMLInputElement>('[name=name]')?.focus(); }} />}
    <button className="primary" disabled={busy || stage<5 || !smsVerified || identityFront.length !== 6 || identityBack.length !== 7}>{auth.operation === "signup" ? "가입 중…" : "회원가입"}</button>
    </div>
    <p className="fine">가입 완료 후 홈 화면으로 이동해요. 본인 확인과 농업 계정 연동은 보험 가입 과정에서 진행합니다.</p>
  </form>;
}
