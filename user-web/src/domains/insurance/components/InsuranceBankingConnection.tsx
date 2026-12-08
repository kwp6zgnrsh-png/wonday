import { useCallback, useEffect, useRef, useState } from 'react';
import { BankingApiError, loginBankCustomer } from '../../banking/api/bankingApi';
import type { BankAccountGrant } from '../../banking/api/bankingApi';
import { signalBankSession } from '../../banking/bankSessionEvents';
import { connectInsuranceAccount, getInsuranceBanking, linkInsuranceBankMember, loadInsuranceBankContext, revokeInsuranceGrant, unlinkInsuranceAccount } from '../api/insuranceBankingApi';
import type { InsuranceAccountPurpose, InsuranceBankContext, InsuranceBankingState } from '../api/insuranceBankingApi';
import '../styles/InsuranceBankingConnection.css';
const purposes: { value: InsuranceAccountPurpose; title: string; description: string }[] = [
  { value: 'PREMIUM_PAYMENT', title: '보험료 출금 계좌', description: '직접 납부하거나 자동출금을 설정하면 이 계좌에서 보험료를 출금합니다.' },
  { value: 'PAYOUT_RECEIVE', title: '보험금 수령 계좌', description: '보험금 최종 승인 후 이 계좌로 보험금을 받습니다. 출금 권한은 부여하지 않습니다.' },
];
export default function InsuranceBankingConnection({ memberId, onSessionCheck }: { memberId: number; onSessionCheck: () => void }) {
  const [state, setState] = useState<InsuranceBankingState | null>(null);
  const [context, setContext] = useState<InsuranceBankContext | null>(null);
  const [checkedAt, setCheckedAt] = useState(Date.now);
  const [busy, setBusy] = useState(true); const [error, setError] = useState(''); const [message, setMessage] = useState('');
  const [login, setLogin] = useState(false); const [loginId, setLoginId] = useState(''); const [password, setPassword] = useState('');
  const [selected, setSelected] = useState<Partial<Record<InsuranceAccountPurpose, string>>>({});
  const [consent, setConsent] = useState<Partial<Record<InsuranceAccountPurpose, boolean>>>({});
  const [confirm, setConfirm] = useState<{ purpose?: InsuranceAccountPurpose; grant?: BankAccountGrant } | null>(null);
  const pending = useRef<AbortController | null>(null);
  const refresh = useCallback(async (signal: AbortSignal) => {
    const result = await getInsuranceBanking(memberId, signal);
    if (signal.aborted) return;
    setContext(null); setLogin(false); setSelected({}); setConsent({}); setConfirm(null);
    setCheckedAt(Date.now()); setState(result);
    if (result.link.linked) {
      try {
        const bank = await loadInsuranceBankContext(memberId, result.link, signal);
        if (!signal.aborted) setContext(bank);
      } catch (failure) {
        if (signal.aborted) return;
        if (failure instanceof BankingApiError && failure.status === 401) setLogin(true);
        else throw failure;
      }
    }
  }, [memberId]);
  useEffect(() => {
    const controller = new AbortController(); pending.current = controller;
    void Promise.resolve().then(() => { if (!controller.signal.aborted) return refresh(controller.signal); }).catch(failure => { if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : '연결 상태를 조회하지 못했어요.'); })
      .finally(() => { if (!controller.signal.aborted) { setBusy(false); pending.current = null; } });
    return () => { controller.abort(); pending.current?.abort(); };
  }, [refresh]);
  async function run(action: (signal: AbortSignal) => Promise<void>, success = '') {
    if (pending.current) return;
    const controller = new AbortController(); pending.current = controller;
    setBusy(true); setState(null); setContext(null); setError(''); setMessage(''); setConfirm(null);
    try {
      await action(controller.signal);
      if (!controller.signal.aborted) await refresh(controller.signal);
      if (!controller.signal.aborted) setMessage(success);
    } catch (failure) {
      if (!controller.signal.aborted) { setContext(null); setConsent({}); setError(failure instanceof Error ? failure.message : '연결 결과를 확인하지 못했어요. 상태를 다시 조회해 주세요.'); }
    } finally { if (!controller.signal.aborted) { pending.current = null; setBusy(false); } }
  }
  const date = (v: string) => new Date(v).toLocaleString('ko-KR');
  return <section className="insurance-bank-connection card" aria-label="원뱅킹 계좌 연결" aria-busy={busy}>
    <div className="insurance-bank-heading"><h3>나의 연결 정보</h3><button type="button" className="text-button" disabled={busy} onClick={() => void run(async () => {})}>새로고침</button></div>
    {busy && <p role="status">연결 상태를 확인하고 있어요.</p>}
    {state && <><div className="insurance-bank-member"><span>은행 회원 연결</span><strong>{state.link.linked ? '연결 완료' : '연결 필요'}</strong></div>
      {!state.link.linked && <><p>보험과 원뱅킹에 등록한 본인 정보가 일치해야 연결할 수 있어요.</p><button type="button" className="primary" disabled={busy} onClick={() => void run(async signal => { await linkInsuranceBankMember(memberId, signal); }, '은행 회원을 연결했어요.')}>은행 회원 연결하기</button></>}
      {state.link.linked && !context && <>
        <p>연결된 본인의 원뱅킹 계정으로 로그인하면 계좌를 선택하고 동의를 관리할 수 있어요.</p>
        {!login && <button type="button" className="secondary" disabled={busy} onClick={() => { setLogin(true); setError(''); }}>원뱅킹 로그인</button>}
        {login && <form aria-label="보험 계좌 연결용 원뱅킹 로그인" onSubmit={event => {
          event.preventDefault(); const credentials = { loginId, password }; setPassword('');
          void run(async signal => { await loginBankCustomer(credentials, signal); signalBankSession('check'); });
        }}><fieldset disabled={busy}><label>원뱅킹 아이디<input autoComplete="username" value={loginId} onChange={event => setLoginId(event.target.value)} required /></label>
          <label>비밀번호<input type="password" autoComplete="current-password" value={password} onChange={event => setPassword(event.target.value)} required /></label>
          <button className="primary" disabled={!loginId.trim() || !password}>로그인</button></fieldset></form>}
      </>}
      {purposes.map(p => {
        const current = state.accounts.find(a => a.purpose === p.value);
        const account = context?.accounts.find(a => a.accountRef === current?.accountRef);
        const grant = context?.grants.find(g => g.grantRef === current?.grantRef);
        const expired = current?.expiresAt !== null && current?.expiresAt !== undefined && Date.parse(current.expiresAt) <= checkedAt;
        const revoked = grant?.revokedAt !== null && grant?.revokedAt !== undefined;
        const selectedRef = selected[p.value] || '';
        return <section className="insurance-bank-purpose" key={p.value} aria-label={p.title}>
          <div className="insurance-bank-purpose-heading"><span aria-hidden="true">{p.value === "PREMIUM_PAYMENT" ? "↗" : "↙"}</span><h4>{p.title}</h4></div><p>{p.description}</p>
          <p className="insurance-bank-current">{current ? `${expired ? '동의 만료' : revoked ? '동의 철회됨' : '보험에 등록됨'} · ${account ? '우리은행 ' + account.maskedAccountNumber : '은행 로그인 후 계좌 확인'}` : '연결된 계좌가 없어요.'}</p>
          {current?.expiresAt && <p className="fine">동의 만료: {date(current.expiresAt)}</p>}
          {context && <form onSubmit={event => { event.preventDefault(); if (consent[p.value] && selectedRef) void run(async signal => {
            await connectInsuranceAccount(memberId, state.link, p.value, selectedRef, signal);
          }, `${p.title}를 연결했어요.`); }}><fieldset disabled={busy}>
            <label>연결할 계좌<span className="insurance-bank-select"><select value={selectedRef} required onChange={event => { setSelected(v => ({ ...v, [p.value]: event.target.value })); setConsent(v => ({ ...v, [p.value]: false })); }}>
              <option value="">계좌를 선택해 주세요</option>{context.accounts.map(a => <option key={a.accountRef} value={a.accountRef}>우리은행 · {a.maskedAccountNumber}</option>)}
            </select><svg className="insurance-bank-select-arrow" viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true"><path d="m5 7.5 5 5 5-5" /></svg></span></label>
            {context.accounts.length === 0 && <p>사용 가능한 원뱅킹 계좌가 없어요. 원뱅킹에서 계좌를 개설해 주세요.</p>}
            <p className="fine">이용 서비스: 보험 · 동의 기간: 철회 시까지</p>
            <label className="check-row"><input type="checkbox" checked={!!consent[p.value]} onChange={event => setConsent(v => ({ ...v, [p.value]: event.target.checked }))} />{p.title} 이용에 동의합니다.</label>
            <button className="primary" disabled={!selectedRef || !consent[p.value] || busy}>{current ? '동의하고 계좌 변경' : '동의하고 연결'}</button>
          </fieldset></form>}
          {current && <button type="button" className="text-button" disabled={busy} onClick={() => setConfirm({ purpose: p.value })}>보험 계좌 연결 해제</button>}
          {context?.grants.filter(g => g.linkId === state.link.linkId && g.serviceCode === 'INSURANCE' && g.scope === p.value && g.revokedAt === null).map(g => <div className="insurance-bank-grant" key={g.grantRef}>
            <span>{context.accounts.find(a => a.accountRef === g.accountRef)?.maskedAccountNumber ?? '기존 계좌'} · {g.expiresAt && Date.parse(g.expiresAt) <= checkedAt ? '만료된 동의' : '은행 이용 동의'}</span>
            <button type="button" className="text-button" disabled={busy} onClick={() => setConfirm({ grant: g })}>동의 철회</button>
          </div>)}
        </section>;
      })}
      {confirm && <div className="insurance-bank-confirm" role="group" aria-label="계좌 이용 변경 확인">
        <p>{confirm.grant ? '원뱅킹의 해당 이용 동의를 철회할까요?' : '보험에서 해당 계좌 연결을 해제할까요? 은행 이용 동의는 별도로 철회할 수 있어요.'}</p>
        <p className="fine">이미 처리 중인 거래는 결과 확인 후 반영될 수 있어요.</p>
        <button type="button" className="secondary" onClick={() => setConfirm(null)}>취소</button>
        <button type="button" className="primary" disabled={busy} onClick={() => void run(async signal => {
          if (confirm.grant) await revokeInsuranceGrant(memberId, state.link, confirm.grant, signal);
          else if (confirm.purpose) await unlinkInsuranceAccount(memberId, confirm.purpose, signal);
        }, confirm.grant ? '은행 이용 동의를 철회했어요.' : '보험 계좌 연결을 해제했어요.')}>확인</button>
      </div>}
    </>}
    {error && <p role="alert">{error}</p>}
    {error && <button type="button" className="text-button" onClick={onSessionCheck}>보험 로그인 상태 확인</button>}
    {message && <p role="status">{message}</p>}
  </section>;
}
