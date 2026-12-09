import { useState } from 'react';
import BankSignup from './BankSignup';
import IdentityNumberInput from './IdentityNumberInput';
import { formatSignupPhone } from './signupFormatting';
import { validSignupIdentity } from './signupValidation';
import type { BankSignupIdentity } from './signupValidation';
import { useFrontendSms } from './useFrontendSms';
import FrontendSmsNotification from './FrontendSmsNotification';

type Step = 'identity' | 'sms' | 'terms' | 'credentials' | 'complete';
export default function GlobalSignup({ english, onClose, onLogin }: {
  english: boolean; onClose: () => void; onLogin: () => void;
}) {
  const t = (ko: string, en: string) => english ? en : ko;
  const [step, setStep] = useState<Step>('identity');
  const [identity, setIdentity] = useState<BankSignupIdentity>({ name: '', phone: '', nationalityType: 'FOREIGN', identityNumber: '' });
  const [verified, setVerified] = useState(false);
  const [consents, setConsents] = useState([false, false, false]);
  const [code, setCode] = useState('');
  const [error, setError] = useState('');
  const sms = useFrontendSms();
  const update = (patch: Partial<BankSignupIdentity>) => { setIdentity(value => ({ ...value, ...patch })); setVerified(false); sms.reset(); setCode(''); setError(''); };
  function request() {
    if (!validSignupIdentity(identity)) return;
    sms.request(identity.phone); setCode(''); setError(''); setVerified(false); setStep('sms');
  }
  function verify() {
    const result = sms.verify(code, identity.phone);
    if (result === 'MATCH') { setVerified(true); sms.reset(); setError(''); setStep('terms'); }
    else setError(result === 'EXPIRED' ? t('인증번호가 만료됐어요. 다시 요청해 주세요.', 'The code has expired. Request a new code.') : t('인증번호를 확인해 주세요.', 'Check your verification code.'));
  }
  const previous = () => {
    setError('');
    if (step === 'sms') { sms.reset(); setStep('identity'); }
    else if (step === 'terms') { setVerified(false); setStep('identity'); }
    else if (step === 'credentials') setStep('terms');
    else onClose();
  };
  return <section className="global-registration global-signup" lang={english ? 'en' : 'ko'}>
    <header className="global-header"><button type="button" className="global-back" aria-label={t('뒤로', 'Back')} onClick={previous}>‹</button><span>{t('회원가입', 'Join WON Global')}</span><button type="button" className="global-close" aria-label={t('닫기', 'Close')} onClick={onClose}>×</button></header>
    <main className="global-content global-signup-content">
      {step === 'identity' && <><h1>{t('본인정보를 입력해 주세요', 'Enter your identity details')}</h1>
        <form id="global-identity" onSubmit={event => { event.preventDefault(); request(); }}>
          <label className="global-field">{t('이름', 'Full name')}<input name="name" autoComplete="name" maxLength={100} value={identity.name} onChange={event => update({ name: event.target.value })}/></label>
          <fieldset className="global-nationality"><legend>{t('내·외국인 구분', 'Nationality')}</legend>{(['DOMESTIC', 'FOREIGN'] as const).map(value => <label key={value}><input type="radio" name="nationality" value={value} checked={identity.nationalityType === value} onChange={() => update({ nationalityType: value, identityNumber: '' })}/>{value === 'DOMESTIC' ? t('내국인', 'Korean') : t('외국인', 'Foreign national')}</label>)}</fieldset>
          <label className="global-field">{identity.nationalityType === 'FOREIGN' ? t('외국인등록번호', 'Alien registration number') : t('주민등록번호', 'Resident registration number')}<IdentityNumberInput value={identity.identityNumber} onValueChange={identityNumber => update({ identityNumber })}/></label>
          <label className="global-field">{t('휴대폰 번호', 'Mobile phone number')}<input name="phone" type="tel" autoComplete="tel-national" inputMode="tel" placeholder="010-1234-5678" value={formatSignupPhone(identity.phone)} onChange={event => update({ phone: event.target.value.replace(/\D/g, '').slice(0, 11) })}/></label>
        </form></>}
      {step === 'sms' && <><h1>{t('문자로 받은 인증번호를 입력해 주세요', 'Enter your verification code')}</h1><p className="global-subtitle">{formatSignupPhone(identity.phone)}</p>
        <form id="global-sms" onSubmit={event => { event.preventDefault(); verify(); }}><label className="global-field">{t('인증번호', 'Verification code')}<div className="global-sms-input"><input autoFocus aria-label={t('6자리 인증번호', '6-digit verification code')} autoComplete="one-time-code" inputMode="numeric" maxLength={6} value={code} placeholder={t('6자리 입력', '6-digit code')} onChange={event => { setCode(event.target.value.replace(/\D/g, '').slice(0, 6)); setError(''); }}/><span>{Math.floor(sms.remaining / 60)}:{String(sms.remaining % 60).padStart(2, '0')}</span></div></label></form>
        <button type="button" className="text-button" onClick={request}>{t('재요청하기', 'Resend code')}</button></>}
      {step === 'terms' && <><h1>{t('서비스 약관에 동의해 주세요', 'Review and agree to the terms')}</h1><div className="global-signup-terms">{[
        [t('전자금융거래 이용약관 (필수)', 'Electronic banking terms (required)'), t('가입한 계정으로 계좌 조회 및 원화 이체 서비스를 이용합니다. 이체 전 받는 계좌와 금액을 확인해 주세요.', 'Use your account to view balances and transfer KRW. Check the recipient account and amount before confirming each transfer.')],
        [t('개인정보 수집·이용 동의 (필수)', 'Collection and use of personal information (required)'), t('이름, 휴대폰 번호, 내·외국인 구분 및 등록번호를 회원 식별과 서비스 연동을 위해 원뱅킹에 전달합니다.', 'Your name, mobile number, nationality and registration number are sent to WON Banking for customer identification and linked services.')],
        [t('혜택 안내 수신 동의 (선택)', 'Offers and updates (optional)'), t('상품 및 혜택 안내를 받을 수 있습니다.', 'Receive information about products and benefits.')],
      ].map(([title, description], index) => <div key={index}><label><input type="checkbox" checked={consents[index]} onChange={event => setConsents(values => values.map((value, i) => i === index ? event.target.checked : value))}/><strong>{title}</strong></label><p>{description}</p></div>)}</div><p className="global-note">{t('선택 항목에 동의하지 않아도 다음 단계로 진행할 수 있어요.', 'You can continue without agreeing to optional items.')}</p></>}
      {step === 'credentials' && <BankSignup english={english} identity={identity} verified={verified} consented={consents[0] && consents[1]} onIdentity={() => setStep('identity')} onTerms={() => setStep('terms')} onSuccess={() => { setIdentity(value => ({ ...value, identityNumber: '', phone: '' })); setStep('complete'); }} onLogin={onLogin}/>}
      {step === 'complete' && <div className="global-complete"><span aria-hidden="true">✓</span><h1>{t('회원가입이 완료됐어요', 'Registration complete')}</h1><p>{identity.name}{t('님, 환영합니다.', ', welcome to WON Global.')}<br/>{t('가입한 계정으로 로그인해 주세요.', 'Log in with your new account.')}</p></div>}
      {error && <p className="error-message" role="alert">{error}</p>}
    </main>
    {step !== 'credentials' && <footer className="global-footer">{step === 'identity' ? <button type="submit" form="global-identity" className="global-primary" disabled={!validSignupIdentity(identity)}>{t('인증번호 받기', 'Request code')}</button> : step === 'sms' ? <button type="submit" form="global-sms" className="global-primary" disabled={code.length !== 6 || sms.remaining === 0}>{t('확인', 'Verify')}</button> : step === 'terms' ? <button type="button" className="global-primary" disabled={!consents[0] || !consents[1] || !verified} onClick={() => setStep('credentials')}>{t('다음', 'Continue')}</button> : <button type="button" className="global-primary" onClick={onLogin}>{t('로그인하기', 'Log in')}</button>}</footer>}
    {sms.noticeOpen && sms.challenge && <FrontendSmsNotification english={english} title={t('원뱅킹 인증번호', 'WON Banking verification')} challenge={sms.challenge} closing={sms.noticeClosing} onClose={sms.dismiss}/>}
  </section>;
}
