import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { loginBankCustomer } from '../../banking/api/bankingApi';
import { signalBankSession } from '../../banking/bankSessionEvents';
import { connectSalaryGrant, FarmSalaryGrantError, loadSalaryGrantContext } from '../api/farmSalaryGrantApi';
import type { SalaryGrantContext, SalaryGrantTarget } from '../api/farmSalaryGrantApi';

export default function FarmSalaryGrantConnection({ target, onConnected, onCancel, onRefresh }: {
  target: SalaryGrantTarget; onConnected: () => void; onCancel: () => void; onRefresh: () => Promise<void>;
}) {
  const [context, setContext] = useState<SalaryGrantContext | null>(null);
  const [busy, setBusy] = useState(true); const [error, setError] = useState(''); const [login, setLogin] = useState(false);
  const [number, setNumber] = useState(''); const [consent, setConsent] = useState(false);
  const [loginId, setLoginId] = useState(''); const [password, setPassword] = useState('');
  const pending = useRef<AbortController | null>(null);
  const { memberId, role, version, link } = target;
  const { linkId, verifiedAccountRef, lastVerifiedAt } = link;
  useEffect(() => {
    const controller = new AbortController(); pending.current = controller;
    void loadSalaryGrantContext({ memberId, role, version, link: { linked: true, linkId, verifiedAccountRef, lastVerifiedAt, linkedAt: null } }, controller.signal)
      .then(value => { if (!controller.signal.aborted) setContext(value); })
      .catch(failure => { if (!controller.signal.aborted) { setError(failure instanceof Error ? failure.message : '계좌 정보를 조회하지 못했어요.'); setLogin(failure instanceof FarmSalaryGrantError && failure.bankLoginRequired); } })
      .finally(() => { if (!controller.signal.aborted) { setBusy(false); pending.current = null; } });
    return () => controller.abort();
  }, [memberId, role, version, linkId, verifiedAccountRef, lastVerifiedAt]);
  async function submit(event: FormEvent) {
    event.preventDefault(); if (pending.current) return;
    const controller = new AbortController(); pending.current = controller; setBusy(true); setError('');
    try {
      if (login) {
        const credentials = { loginId, password }; setPassword('');
        await loginBankCustomer(credentials, controller.signal); signalBankSession('check');
        const value = await loadSalaryGrantContext(target, controller.signal);
        if (!controller.signal.aborted) { setContext(value); setLogin(false); setLoginId(''); }
      } else if (context && consent) {
        await connectSalaryGrant(target, context.customer.customerRef, number, controller.signal);
        if (!controller.signal.aborted) { setNumber(''); onConnected(); }
      }
    } catch (failure) {
      if (!controller.signal.aborted) {
        setError(failure instanceof Error ? failure.message : '연결 결과를 확인하지 못했어요. 상태를 다시 조회해 주세요.');
        if (failure instanceof FarmSalaryGrantError && failure.bankLoginRequired) { setContext(null); setConsent(false); setLogin(true); }
      }
    } finally { if (!controller.signal.aborted) { setBusy(false); pending.current = null; } }
  }
  // 조회용 controller와 쓰기용 controller 모두 화면 이탈 시 취소한다.
  useEffect(() => () => pending.current?.abort(), []);
  const employer = role === 'EMPLOYER';
  const formatted = number.replace(/^(\d{4})(\d{0,3})(\d{0,6})$/, (_m, a, b, c) => a + (b ? '-' + b : '') + (c ? '-' + c : ''));
  return <form className="farm-one-won-form farm-salary-grant-form" aria-label="급여계좌 동의 연결" onSubmit={event => void submit(event)} aria-busy={busy}>
    <h4>{login ? '원뱅킹 로그인' : employer ? '급여 출금 계좌 연결' : '급여 수령 계좌 연결'}</h4>
    {busy && <p role="status">계좌 연결 정보를 확인하고 있어요.</p>}
    <fieldset disabled={busy}>
      {login ? <>
        <p>1원 인증한 계좌의 원뱅킹 계정으로 로그인해 주세요.</p>
        <label>아이디<input autoComplete="username" value={loginId} onChange={event => setLoginId(event.target.value)} /></label>
        <label>비밀번호<input type="password" autoComplete="current-password" value={password} onChange={event => setPassword(event.target.value)} /></label>
      </> : context && <>
        <p className="farm-grant-account">우리은행 · {context.account.maskedAccountNumber}<br />예금주 {context.customer.name}</p>
        <label>1원 인증한 계좌번호<input name="salaryGrantAccountNumber" inputMode="numeric" autoComplete="off" maxLength={15} placeholder="1002-000-000000" value={formatted}
          onChange={event => setNumber(event.target.value.replace(/\D/g, '').slice(0, 13))} /></label>
        <div className="farm-grant-terms"><strong>급여 {employer ? '출금' : '수령'} 계좌 이용 동의</strong>
          <p>{employer ? '농업플랫폼에서 근무 완료 후 급여 지급을 요청하면, 이 계좌에서 근로자 계좌로 급여가 이체됩니다.' : '농업플랫폼의 급여 지급 시 이 계좌로 급여를 받습니다. 이 동의로 출금 권한을 부여하지 않습니다.'}</p>
          <p>이용 서비스: 농업플랫폼 · 동의 기간: 철회 시까지</p>
          <label className="farm-grant-consent"><input type="checkbox" checked={consent} onChange={event => setConsent(event.target.checked)} />위 내용을 확인하고 계좌 연결에 동의합니다.</label>
        </div>
      </>}
    </fieldset>
    {error && <p className="farm-banking-error" role="alert">{error}</p>}
    <div className="farm-one-won-actions"><button type="button" className="secondary" disabled={busy} onClick={onCancel}>취소</button>
      <button type="submit" className="primary" disabled={busy || (login ? !loginId.trim() || !password : !context || !consent || number.length !== 13)}>{login ? '원뱅킹 로그인' : '동의하고 연결하기'}</button></div>
    <button type="button" className="text-button" disabled={busy} onClick={() => void onRefresh()}>상태 다시 조회</button>
  </form>;
}
