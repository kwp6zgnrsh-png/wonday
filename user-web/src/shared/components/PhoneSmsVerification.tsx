import { useRef, useState } from 'react';
import '../../domains/banking/FrontendSmsNotification.css';
import '../../domains/banking/notificationGlass.css';
import './PhoneSmsVerification.css';
import { createPortal } from 'react-dom';
import { useFrontendSms } from '../../domains/banking/useFrontendSms';
import FrontendSmsNotification from '../../domains/banking/FrontendSmsNotification';

// 은행 가입의 랜덤 코드·알림 시간·등장/퇴장 애니메이션을 함께 사용한다.
// 실제 SMS 발송이나 서버 본인인증 결과로 취급하지 않는다.
export default function PhoneSmsVerification({ onVerified, disabled = false }: { onVerified: (verified: boolean) => void; disabled?: boolean }) {
  const sms = useFrontendSms();
  const [phone, setPhone] = useState(''); const [code, setCode] = useState('');
  const [verifiedPhone, setVerifiedPhone] = useState(''); const [error, setError] = useState('');
  // 문자 알림은 휴대폰 화면(.phone) 안에서 내려오게 한다. 데스크톱 화면에서 브라우저 창 위쪽에 뜨지 않도록.
  const fieldRef = useRef<HTMLFieldSetElement>(null);
  const [noticeHost, setNoticeHost] = useState<HTMLElement | null>(null);
  const valid = !!phone && verifiedPhone === phone;
  const ready = /^01[016789]\d{7,8}$/.test(phone);
  function request() {
    if (!ready || disabled) return;
    setNoticeHost(fieldRef.current?.closest<HTMLElement>('.phone') ?? null);
    sms.request(phone); setCode(''); setVerifiedPhone(''); setError(''); onVerified(false);
  }
  return <fieldset ref={fieldRef} className="demo-sms" disabled={disabled}><legend>휴대폰 인증</legend>
    <div className="demo-sms-phone-row"><label>전화번호<input name="memberPhone" type="tel" inputMode="tel" autoComplete="tel" required pattern="01[016789][0-9]{7,8}" maxLength={11} value={phone}
      onChange={event => { setPhone(event.target.value.replace(/\D/g, '').slice(0, 11)); setCode(''); setVerifiedPhone(''); setError(''); sms.reset(); onVerified(false); }} /></label>
      <button type="button" className="secondary demo-sms-request" disabled={!ready} onClick={request}>{sms.challenge ? '인증번호 재요청' : '인증번호 요청'}</button>
    </div>
    {sms.challenge && <><label>인증번호<input aria-label="인증번호 6자리" inputMode="numeric" autoComplete="one-time-code" placeholder="6자리 입력" value={code} maxLength={6} disabled={valid} onChange={event => setCode(event.target.value.replace(/\D/g, ''))} /></label>
      {!valid && <span className="fine" role="status">남은 시간 {Math.floor(sms.remaining / 60)}:{String(sms.remaining % 60).padStart(2, '0')}</span>}
      <button type="button" className={`secondary${valid ? ' demo-sms-verified' : ''}`} disabled={valid || code.length !== 6} onClick={() => {
        const result = sms.verify(code, phone);
        if (result !== 'MATCH') { setError(result === 'EXPIRED' ? '인증 시간이 지났어요. 다시 요청해 주세요.' : '인증번호가 일치하지 않아요.'); return; }
        setVerifiedPhone(phone); setError(''); sms.dismiss(); onVerified(true);
      }}>{valid ? '인증 완료' : '인증 확인'}</button>
    </>}
    {valid && <span className="demo-sms-complete" role="status">전화번호 인증 완료</span>}
    {error && <p role="alert">{error}</p>}
    <input name="smsVerified" aria-label="전화번호 인증 완료 여부" value={valid ? 'verified' : ''} required readOnly className="demo-sms-validation" tabIndex={-1} />
    {sms.noticeOpen && sms.challenge && createPortal(<FrontendSmsNotification className={noticeHost ? "insurance-sms-notification in-phone" : "insurance-sms-notification"} title="WONDAY 보험 인증번호" challenge={sms.challenge} closing={sms.noticeClosing} onClose={sms.dismiss} />, noticeHost ?? document.body)}
  </fieldset>;
}
