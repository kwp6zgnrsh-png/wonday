import type { FrontendSmsChallenge } from './frontendSms';

export default function FrontendSmsNotification({ challenge, onClose, closing = false, title = '원뱅킹 인증번호', className = '', english = false }: {
  challenge: FrontendSmsChallenge; onClose: () => void; closing?: boolean; title?: string; className?: string; english?: boolean;
}) {
  return <aside className={`bank-signup-sms-notification ${className}${closing ? ' is-leaving' : ''}`} aria-label={english ? 'Message notification' : '문자메시지 알림'}>
    <div className="bank-signup-message-icon" aria-hidden="true"><svg viewBox="0 0 32 32" fill="none"><path d="M27 14c0 6-5 10-11 10-2 0-3 0-5-1l-6 3 2-6c-2-2-3-4-3-6C4 8 9 4 16 4s11 4 11 10Z" fill="white"/></svg></div>
    <div className="bank-signup-message-copy" role="status" aria-live="polite" aria-atomic="true">
      <div className="bank-signup-message-meta"><span>{english ? 'Messages' : '메시지'}</span><span>{english ? 'now' : '지금'}</span></div>
      <strong>{title}</strong>
      <p>{english ? 'Verification code ' : '인증번호 '}<b className="bank-signup-message-code">{challenge.code}</b></p>
    </div>
    <button type="button" aria-label={english ? 'Dismiss message' : '문자 알림 닫기'} onClick={onClose}><svg viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" aria-hidden="true"><path d="m5 5 10 10M15 5 5 15"/></svg></button>
  </aside>;
}
