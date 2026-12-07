import { useEffect, useId, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { signupBankCustomer } from './api/bankingApi';
import type { BankSignupResponse } from './api/bankingApi';
import { signupCredentialErrors, validSignupIdentity } from './signupValidation';
import type { BankSignupIdentity } from './signupValidation';

export default function BankSignup({ identity, consented, verified, onSuccess, onIdentity, onTerms, onLogin }: {
  identity: BankSignupIdentity; consented: boolean; verified: boolean;
  onSuccess: (result: BankSignupResponse) => void; onIdentity: () => void; onTerms: () => void; onLogin: () => void;
}) {
  const id = useId();
  const [loginId, setLoginId] = useState('');
  const [password, setPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');
  const [touched, setTouched] = useState<Record<string, boolean>>({});
  const pending = useRef<AbortController | null>(null);
  const idInput = useRef<HTMLInputElement>(null);
  useEffect(() => { idInput.current?.focus(); return () => pending.current?.abort(); }, []);
  const errors = signupCredentialErrors(loginId, password, confirmation);
  const identityReady = validSignupIdentity(identity) && verified;
  const ready = identityReady && consented && !Object.values(errors).some(Boolean);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setTouched({ loginId: true, password: true, confirmation: true });
    if (!ready || pending.current) return;
    const controller = new AbortController(); pending.current = controller;
    setSubmitting(true); setError('');
    try {
      const result = await signupBankCustomer({ ...identity, loginId, password }, controller.signal);
      if (!controller.signal.aborted) onSuccess(result);
    } catch (failure) {
      if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : '가입 결과를 확인하지 못했어요.');
    } finally {
      if (!controller.signal.aborted) {
        pending.current = null; setSubmitting(false); setPassword(''); setConfirmation('');
      }
    }
  }

  return <form className="bank-signup-form" aria-label="회원가입 로그인 정보" aria-busy={submitting} onSubmit={event => void submit(event)} noValidate>
    <div className="page-title"><h1>로그인 정보를 등록해 주세요</h1><p>원뱅킹에서 사용할 아이디와 비밀번호예요.</p></div>
    <label className="field" htmlFor={`${id}-loginId`}><span className="field-label">아이디</span>
      <input ref={idInput} id={`${id}-loginId`} name="signupLoginId" aria-label="아이디" autoComplete="username" autoCapitalize="none" spellCheck={false}
        value={loginId} maxLength={12} disabled={submitting} placeholder="아이디 입력" required
        aria-describedby={`${id}-id-help`} aria-invalid={Boolean(touched.loginId && errors.loginId)}
        onBlur={() => setTouched(value => ({ ...value, loginId: true }))} onChange={event => { setLoginId(event.target.value); setError(''); }}/>
      <small className={touched.loginId && errors.loginId ? 'bank-signup-field-error' : 'field-hint'} id={`${id}-id-help`}>
        {touched.loginId && errors.loginId || '영문·숫자·마침표(.)·밑줄(_)·하이픈(-), 4~12자'}</small>
    </label>
    <label className="field" htmlFor={`${id}-password`}><span className="field-label">비밀번호</span>
      <input id={`${id}-password`} name="signupPassword" aria-label="비밀번호" type="password" autoComplete="new-password" value={password} maxLength={72}
        disabled={submitting} placeholder="비밀번호 입력" required aria-describedby={`${id}-password-help`}
        aria-invalid={Boolean(touched.password && errors.password)} onBlur={() => setTouched(value => ({ ...value, password: true }))}
        onChange={event => { setPassword(event.target.value); setError(''); }}/>
      <small className={touched.password && errors.password ? 'bank-signup-field-error' : 'field-hint'} id={`${id}-password-help`}>
        {touched.password && errors.password || '8~72자로 입력해 주세요.'}</small>
    </label>
    <label className="field" htmlFor={`${id}-confirmation`}><span className="field-label">비밀번호 확인</span>
      <input id={`${id}-confirmation`} name="passwordConfirmation" aria-label="비밀번호 확인" type="password" autoComplete="new-password" value={confirmation} maxLength={72}
        disabled={submitting} placeholder="비밀번호 다시 입력" required aria-describedby={`${id}-confirmation-help`}
        aria-invalid={Boolean((touched.confirmation || confirmation) && errors.confirmation)}
        onBlur={() => setTouched(value => ({ ...value, confirmation: true }))} onChange={event => { setConfirmation(event.target.value); setError(''); }}/>
      <small className={(touched.confirmation || confirmation) && errors.confirmation ? 'bank-signup-field-error' : 'field-hint'} id={`${id}-confirmation-help`}>
        {(touched.confirmation || confirmation) && errors.confirmation || '동일한 비밀번호를 한 번 더 입력해 주세요.'}</small>
    </label>
    {!identityReady && <p className="bank-signup-field-error">본인정보 입력과 문자 인증을 먼저 완료해 주세요. <button type="button" className="text-button" disabled={submitting} onClick={onIdentity}>본인확인으로 이동</button></p>}
    {!consented && <p className="bank-signup-field-error">필수 약관에 동의해 주세요. <button type="button" className="text-button" disabled={submitting} onClick={onTerms}>약관으로 이동</button></p>}
    {error && <p className="error-message" role="alert">{error}</p>}
    <button type="submit" className="primary bank-signup-submit" disabled={!ready || submitting}>{submitting ? '가입 중…' : '회원가입 완료'}</button>
    <button type="button" className="text-button bank-signup-login" disabled={submitting} onClick={onLogin}>기존 계정으로 로그인</button>
  </form>;
}
