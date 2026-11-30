import { useState } from "react";
export default function DemoSmsVerification({ onVerified, autoFill = false, initialPhone = "" }: { initialPhone?: string; onVerified?: () => void; autoFill?: boolean }) {
 const [phone,setPhone]=useState(initialPhone);
 const [requested,setRequested]=useState("");
 const [expires,setExpires]=useState(0);
 const [code,setCode]=useState("");
 const [verified,setVerified]=useState("");
 const [error,setError]=useState("");
 const number=autoFill?"01000000000":phone;
 const ready=/^01[016789]\d{7,8}$/.test(number);
 const valid=verified===number && !!number;
 return <fieldset className="demo-sms"><legend>전화번호 SMS 체험 인증</legend>
 <label>전화번호<input name="memberPhone" type="tel" inputMode="tel" autoComplete="tel" value={number} required pattern="01[016789][0-9]{7,8}" maxLength={11} onChange={e=>{setPhone(e.target.value.replace(/\D/g,""));setVerified("");setRequested("");setCode("")}} /></label>
 <button type="button" className="secondary" disabled={!ready} onClick={()=>{setRequested(number);setExpires(Date.now()+180000);setVerified("");setCode("");setError("")}}>{requested===number?"인증번호 재요청":"인증번호 요청"}</button>
 {requested===number && <><p role="status">체험 인증번호 123456 · 유효시간 3분</p><label>인증번호<input inputMode="numeric" autoComplete="one-time-code" value={code} maxLength={6} onChange={e=>setCode(e.target.value.replace(/\D/g,""))} /></label><button type="button" className="secondary" onClick={()=>{if(Date.now()>expires)return setError("인증 시간이 지났어요. 다시 요청해 주세요.");if(code!=="123456")return setError("인증번호 123456을 입력해 주세요.");setVerified(number);setError("");onVerified?.()}}>인증 확인</button></>}
 {valid && <p role="status">전화번호 인증 완료</p>}{error && <p role="alert">{error}</p>}
 <input name="smsVerified" aria-label="전화번호 인증 완료 여부" value={valid?"verified":""} required readOnly className="demo-sms-validation" tabIndex={-1} />
 <p className="fine">실제 문자 발송 없이 진행하는 체험 인증이에요.</p></fieldset>;
}
