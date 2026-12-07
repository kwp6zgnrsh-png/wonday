import { useEffect, useId, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import BankingModal from './BankingModal';
import { useBankingSession } from './BankingSessionContext';

function LoginSymbol({ kind }: { kind: 'won' | 'check' | 'key' | 'person' }) {
  return <svg viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {kind === 'person' ? <><circle cx="16" cy="9" r="5"/><path d="M4 28c2-8 22-8 24 0"/></> : <>
      <path d="m16 3 11 4v10c0 6-7 10-11 12C12 27 5 23 5 17V7Z"/>
      {kind === 'won' ? <path d="m10 12 3 7 3-7 3 7 3-7"/> : kind === 'key' ? <><circle cx="16" cy="13" r="2" fill="currentColor"/><path d="M16 15v6"/></> : <path d="m11 16 3 3 7-7"/>}
    </>}
  </svg>;
}

export default function BankLogin({ onBack, english = false, initialView = 'certificate' }: {
  onBack: () => void; english?: boolean; initialView?: 'certificate' | 'id';
}) {
  const bank = useBankingSession();
  const [view, setView] = useState<'certificate' | 'id'>(initialView);
  const [methodsOpen, setMethodsOpen] = useState(false);
  const [loginId, setLoginId] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [methodsOpener, setMethodsOpener] = useState<HTMLButtonElement | null>(null);
  const idInput = useRef<HTMLInputElement>(null);
  const pending = useRef<AbortController | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const id = useId();
  const text = (ko: string, en: string) => english ? en : ko;
  const ready = Boolean(loginId.trim() && password.trim());

  useEffect(() => {
    // 선택 시트가 초점을 돌려준 뒤 입력란 또는 새 화면 제목으로 이동한다.
    queueMicrotask(() => {
      const target = view === 'id' ? idInput.current : heading.current;
      if (target?.isConnected) target.focus({ preventScroll: true });
    });
  }, [view]);
  useEffect(() => () => { pending.current?.abort(); }, []);

  const choose = (method: 'certificate' | 'id') => {
    setMethodsOpen(false); setView(method); setError(''); setNotice('');
    setPassword('');
    if (method === 'certificate') setLoginId('');
  };
  const back = () => {
    if (submitting) return;
    setPassword(''); setLoginId(''); setError(''); setNotice('');
    if (view === 'id') setView('certificate'); else onBack();
  };
  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!ready || pending.current) return;
    const controller = new AbortController();
    pending.current = controller;
    const credentials = { loginId, password };
    setSubmitting(true); setError(''); setNotice(''); setPassword('');
    try {
      await bank.login(credentials, controller.signal);
    } catch (failure) {
      if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : text('로그인을 처리하지 못했어요.', 'Unable to sign in.'));
    } finally {
      if (!controller.signal.aborted) { pending.current = null; setSubmitting(false); }
    }
  };

  return <section className="bank-login" lang={english ? 'en' : 'ko'} aria-label={text('원뱅킹 로그인', 'WON banking sign in')}>
    <div className="bank-login-page" inert={methodsOpen}>
      <header className="bank-login-header"><button type="button" aria-label={text('이전 화면', 'Back')} onClick={back} disabled={submitting}>
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.3" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m14 5-7 7 7 7"/></svg>
      </button></header>
      <main className={`bank-login-body ${view === 'id' ? 'bank-login-id' : 'bank-login-certificate'}`}>
        <h1 ref={heading} tabIndex={-1}>{view === 'id' ? text('아이디 로그인', 'ID login') : text('우리WON인증서', 'Woori WON certificate')}</h1>
        {view === 'certificate' ? <>
          <p className="bank-login-description">{text('지금 바로 발급하고', 'Get your certificate')}<br/>{text('간편하게 본인 인증해 보세요.', 'and verify your identity with ease.')}</p>
          <div className="bank-login-certificate-art" aria-hidden="true"><LoginSymbol kind="check"/></div>
        </> : <form className="bank-login-form" onSubmit={event => void submit(event)} aria-busy={submitting}>
          <label className="bank-login-field" htmlFor={`${id}-login-id`}><span>{text('아이디', 'ID')}</span>
            <input ref={idInput} id={`${id}-login-id`} name="loginId" type="text" autoComplete="username" autoCapitalize="none" spellCheck={false}
              maxLength={100} required value={loginId} disabled={submitting} placeholder={text('아이디 입력', 'Enter your ID')}
              onChange={event => { setLoginId(event.target.value); setError(''); }}/>
          </label>
          <label className="bank-login-field" htmlFor={`${id}-password`}><span>{text('비밀번호', 'Password')}</span>
            <input id={`${id}-password`} name="password" type="password" autoComplete="current-password" maxLength={72} required
              value={password} disabled={submitting} placeholder={text('비밀번호 입력', 'Enter your password')}
              onChange={event => { setPassword(event.target.value); setError(''); }}/>
          </label>
          {(ready || submitting) && <div className="bank-login-submit-row"><button className="bank-login-submit" type="submit" disabled={submitting}>
            {submitting ? text('로그인 중…', 'Signing in…') : text('로그인하기', 'Log in')}
          </button></div>}
          {error && <p className="bank-login-error" role="alert">{error}</p>}
        </form>}
        {notice && <p className="bank-login-notice" role="status">{notice}</p>}
      </main>
      <footer className="bank-login-footer">
        {view === 'id' && <button type="button" className="bank-login-recovery" disabled={submitting}
          onClick={() => setNotice(text('아이디·비밀번호 찾기는 아직 지원하지 않아요. 서비스 담당자에게 문의해 주세요.', 'Account recovery is not available yet. Please contact support.'))}>
          {text('아이디나 비밀번호를 잊으셨나요?', 'Forgot your ID or password?')}
        </button>}
        <button type="button" className="bank-login-other" disabled={submitting} aria-haspopup="dialog" aria-expanded={methodsOpen}
          onClick={event => { setMethodsOpener(event.currentTarget); setNotice(''); setMethodsOpen(true); }}>{text('다른 방법으로 로그인', 'Other ways to sign in')}</button>
      </footer>
    </div>
    {methodsOpen && <div className="bank-login-methods-overlay" onClick={() => setMethodsOpen(false)}>
      <BankingModal className="bank-login-methods" label={text('어떤 방법으로 로그인할까요?', 'How would you like to sign in?')}
        returnFocus={methodsOpener} onClose={() => setMethodsOpen(false)}>
        <div className="bank-login-methods-heading"><h2>{text('어떤 방법으로 로그인할까요?', 'How would you like to sign in?')}</h2>
          <button className="bank-login-methods-close" type="button" aria-label={text('로그인 방법 닫기', 'Close sign-in methods')} onClick={() => setMethodsOpen(false)}>
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" aria-hidden="true"><path d="m5 5 14 14M19 5 5 19"/></svg>
          </button>
        </div>
        {([
          ['won', text('우리WON인증서', 'Woori WON certificate')], ['check', text('금융인증서', 'Financial certificate')],
          ['key', text('공동인증서', 'Joint certificate')], ['person', text('아이디', 'ID')],
        ] as const).map(([kind, label]) => <button type="button" className="bank-login-method" key={kind} onClick={() => {
          if (kind === 'person') choose('id');
          else if (kind === 'won') choose('certificate');
          else { setMethodsOpen(false); setNotice(text('인증서 로그인은 아직 지원하지 않아요. 아이디 로그인을 이용해 주세요.', 'Certificate sign-in is not available yet. Please use ID login.')); }
        }}><LoginSymbol kind={kind}/><span>{label}</span><svg className="bank-login-method-chevron" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="m9 5 7 7-7 7"/></svg></button>)}
      </BankingModal>
    </div>}
  </section>;
}
