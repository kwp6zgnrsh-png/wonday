import { useState } from "react";

export default function DemoAccountVerification({ ready }: { ready: boolean }) {
  const [requested, setRequested] = useState(false);
  const [expires, setExpires] = useState(0);
  const [code, setCode] = useState("");
  const [verified, setVerified] = useState(false);
  const [error, setError] = useState("");
  return <section className="farm-account-verification" aria-label="1원 계좌 체험 인증">
    <strong>1원 계좌 인증</strong>
    <p className="fine">실제 입금 없이 진행하는 체험 인증이에요.</p>
    <button type="button" className="secondary" disabled={!ready || verified} onClick={() => {
      setRequested(true); setExpires(Date.now() + 180000); setCode(""); setError("");
    }}>{verified ? "인증 완료" : requested ? "1원 인증 다시 요청" : "1원 인증 요청"}</button>
    {!ready && <p className="fine">은행, 계좌번호와 예금주명을 먼저 입력해 주세요.</p>}
    {requested && !verified && <>
      <label>입금자명 뒤 숫자 4자리<input name="accountDemoCode" inputMode="numeric" autoComplete="one-time-code" maxLength={4} value={code} onChange={event => { setCode(event.target.value.replace(/\D/g, "")); setError(""); }} /></label>
      <p role="status">체험 입금자명: WON1234 · 유효시간 3분</p>
      <button type="button" className="secondary" onClick={() => {
        if (Date.now() >= expires) { setError("인증 시간이 지났어요. 다시 요청해 주세요."); return; }
        if (code !== "1234") { setError("인증번호가 일치하지 않아요. 다시 확인해 주세요."); return; }
        setVerified(true); setError("");
      }}>인증 확인</button>
    </>}
    {verified && <p role="status" className="farm-account-verification-label">계좌 체험 인증 완료</p>}
    {error && <p role="alert" className="farm-signup-error">{error}</p>}
    <input type="hidden" name="accountDemoVerified" value={verified && ready ? "verified" : ""} />
  </section>;
}
