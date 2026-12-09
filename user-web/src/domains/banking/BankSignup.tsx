import { useEffect, useId, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { BankingApiError, signupBankCustomer } from './api/bankingApi';
import type { BankSignupResponse } from './api/bankingApi';
import { signupCredentialErrors, validSignupIdentity } from './signupValidation';
import type { BankSignupIdentity } from './signupValidation';

export default function BankSignup({ identity, consented, verified, onSuccess, onIdentity, onTerms, onLogin, english = false }: {
  english?: boolean; identity: BankSignupIdentity; consented: boolean; verified: boolean;
  onSuccess: (result: BankSignupResponse) => void; onIdentity: () => void; onTerms: () => void; onLogin: () => void;
}) {
  const t = (ko: string, en: string) => english ? en : ko;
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
  const rawErrors = signupCredentialErrors(loginId, password, confirmation);
  const errors = english ? { loginId: rawErrors.loginId ? 'Use 4–12 letters, numbers, periods, underscores or hyphens.' : '', password: rawErrors.password ? 'Use 8–72 characters. If the password is too long, use fewer characters.' : '', confirmation: rawErrors.confirmation ? 'The passwords must match.' : '' } : rawErrors;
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
      if (!controller.signal.aborted) setError(english ? (failure instanceof BankingApiError && failure.code === 'LOGIN_ID_ALREADY_EXISTS' ? 'This login ID is already in use. Choose another ID.' : failure instanceof BankingApiError && failure.code === 'IDENTITY_ALREADY_REGISTERED' ? 'This identity is already registered. Log in with your existing account.' : 'Could not confirm registration. Check your details or log in before trying again.') : failure instanceof Error ? failure.message : '가입 결과를 확인하지 못했어요.');
    } finally {
      if (!controller.signal.aborted) {
        pending.current = null; setSubmitting(false); setPassword(''); setConfirmation('');
      }
    }
  }

  return <form className="bank-signup-form" aria-label={t('회원가입 로그인 정보', 'Registration credentials')} aria-busy={submitting} onSubmit={event => void submit(event)} noValidate>
    <div className="page-title"><h1>{t('로그인 정보를 등록해 주세요', 'Create your login details')}</h1><p>{t('원뱅킹에서 사용할 아이디와 비밀번호예요.', 'Choose an ID and password for WON Banking.')}</p></div>
    <label className="field" htmlFor={`${id}-loginId`}><span className="field-label">{t('아이디', 'Login ID')}</span>
      <input ref={idInput} id={`${id}-loginId`} name="signupLoginId" aria-label={t('아이디', 'Login ID')} autoComplete="username" autoCapitalize="none" spellCheck={false}
        value={loginId} maxLength={12} disabled={submitting} placeholder={t('아이디 입력', 'Enter login ID')} required
        aria-describedby={`${id}-id-help`} aria-invalid={Boolean(touched.loginId && errors.loginId)}
        onBlur={() => setTouched(value => ({ ...value, loginId: true }))} onChange={event => { setLoginId(event.target.value); setError(''); }}/>
      <small className={touched.loginId && errors.loginId ? 'bank-signup-field-error' : 'field-hint'} id={`${id}-id-help`}>
        {touched.loginId && errors.loginId || t('영문·숫자·마침표(.)·밑줄(_)·하이픈(-), 4~12자', '4–12 letters, numbers, periods (.), underscores (_) or hyphens (-).')}</small>
    </label>
    <label className="field" htmlFor={`${id}-password`}><span className="field-label">{t('비밀번호', 'Password')}</span>
      <input id={`${id}-password`} name="signupPassword" aria-label={t('비밀번호', 'Password')} type="password" autoComplete="new-password" value={password} maxLength={72}
        disabled={submitting} placeholder={t('비밀번호 입력', 'Enter password')} required aria-describedby={`${id}-password-help`}
        aria-invalid={Boolean(touched.password && errors.password)} onBlur={() => setTouched(value => ({ ...value, password: true }))}
        onChange={event => { setPassword(event.target.value); setError(''); }}/>
      <small className={touched.password && errors.password ? 'bank-signup-field-error' : 'field-hint'} id={`${id}-password-help`}>
        {touched.password && errors.password || t('8~72자로 입력해 주세요.', 'Enter 8–72 characters.')}</small>
    </label>
    <label className="field" htmlFor={`${id}-confirmation`}><span className="field-label">{t('비밀번호 확인', 'Confirm password')}</span>
      <input id={`${id}-confirmation`} name="passwordConfirmation" aria-label={t('비밀번호 확인', 'Confirm password')} type="password" autoComplete="new-password" value={confirmation} maxLength={72}
        disabled={submitting} placeholder={t('비밀번호 다시 입력', 'Re-enter password')} required aria-describedby={`${id}-confirmation-help`}
        aria-invalid={Boolean((touched.confirmation || confirmation) && errors.confirmation)}
        onBlur={() => setTouched(value => ({ ...value, confirmation: true }))} onChange={event => { setConfirmation(event.target.value); setError(''); }}/>
      <small className={(touched.confirmation || confirmation) && errors.confirmation ? 'bank-signup-field-error' : 'field-hint'} id={`${id}-confirmation-help`}>
        {(touched.confirmation || confirmation) && errors.confirmation || t('동일한 비밀번호를 한 번 더 입력해 주세요.', 'Re-enter the same password.')}</small>
    </label>
    {!identityReady && <p className="bank-signup-field-error">{t('본인정보 입력과 문자 인증을 먼저 완료해 주세요.', 'Complete your identity details and SMS verification first.')} <button type="button" className="text-button" disabled={submitting} onClick={onIdentity}>{t('본인확인으로 이동', 'Verify identity')}</button></p>}
    {!consented && <p className="bank-signup-field-error">{t('필수 약관에 동의해 주세요.', 'Agree to the required terms.')} <button type="button" className="text-button" disabled={submitting} onClick={onTerms}>{t('약관으로 이동', 'Review terms')}</button></p>}
    {error && <p className="error-message" role="alert">{error}</p>}
    <button type="submit" className="primary bank-signup-submit" disabled={!ready || submitting}>{submitting ? t('가입 중…', 'Registering…') : t('회원가입 완료', 'Complete registration')}</button>
    <button type="button" className="text-button bank-signup-login" disabled={submitting} onClick={onLogin}>{t('기존 계정으로 로그인', 'Log in with an existing account')}</button>
  </form>;
}
