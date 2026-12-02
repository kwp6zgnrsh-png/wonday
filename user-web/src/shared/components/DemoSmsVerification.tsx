import { useEffect, useEffectEvent, useState } from "react";
export default function DemoSmsVerification({ onVerified, autoFill = false }: { onVerified?: () => void; autoFill?: boolean }) {
 const [phone,setPhone]=useState("");
 const [requested,setRequested]=useState("");
 const [expires,setExpires]=useState(0);
 const [code,setCode]=useState("");
 const [verified,setVerified]=useState("");
 const [error,setError]=useState("");
 const completeAutoVerification = useEffectEvent(() => onVerified?.());
 useEffect(() => {
   if (!autoFill) return;
   let length = 0;
   const timer = window.setInterval(() => {
     length += 1;
     if (length <= 11) setPhone("01000000000".slice(0, length));
     if (length === 15) {
       setRequested("01000000000");
       setExpires(Date.now() + 180000);
       setVerified("");
       setCode("");
       setError("");
     }
     if (length >= 19 && length <= 24) setCode("123456".slice(0, length - 18));
     if (length === 30) {
       setVerified("01000000000");
       completeAutoVerification();
       window.clearInterval(timer);
     }
   }, 65);
   return () => window.clearInterval(timer);
 }, [autoFill]);
 const number=phone;
 const ready=/^01[016789]\d{7,8}$/.test(number);
 const valid=verified===number && !!number;
 return <fieldset className="demo-sms"><legend>전화번호 SMS 체험 인증</legend>
 <div className="demo-sms-phone-row">
 <label>전화번호<input name="memberPhone" type="tel" inputMode="tel" autoComplete="tel" value={number} required pattern="01[016789][0-9]{7,8}" maxLength={11} onChange={e=>{setPhone(e.target.value.replace(/\D/g,""));setVerified("");setRequested("");setCode("");setError("")}} /></label>
 <button type="button" className="secondary demo-sms-request" disabled={!ready} onClick={()=>{setRequested(number);setExpires(Date.now()+180000);setVerified("");setCode("");setError("")}}>{requested===number?"인증번호 재요청":"인증번호 요청"}</button>
 </div>
 {requested===number && <><label><span className="demo-sms-code-heading"><span>인증번호</span><span className="demo-sms-code-hint" role="status">체험 인증번호 123456 · 유효시간 3분</span></span><input inputMode="numeric" autoComplete="one-time-code" value={code} maxLength={6} disabled={valid} onChange={e=>setCode(e.target.value.replace(/\D/g,""))} /></label><button type="button" className={`secondary${valid ? " demo-sms-verified" : ""}`} disabled={valid} onClick={()=>{if(Date.now()>expires)return setError("인증 시간이 지났어요. 다시 요청해 주세요.");if(code!=="123456")return setError("인증번호 123456을 입력해 주세요.");setVerified(number);setError("");onVerified?.()}}>{valid ? "인증 완료" : "인증 확인"}</button></>}
 {valid && <span className="demo-sms-complete" role="status">전화번호 인증 완료</span>}{error && <p role="alert">{error}</p>}
 <input name="smsVerified" aria-label="전화번호 인증 완료 여부" value={valid?"verified":""} required readOnly className="demo-sms-validation" tabIndex={-1} />
 </fieldset>;
}
