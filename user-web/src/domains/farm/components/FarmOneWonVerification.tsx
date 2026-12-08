import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import type { FarmRole } from '../api/farmAuthApi';
import type { FarmBankVerification } from '../api/farmBankingConnectionApi';
import { confirmFarmOneWon, FarmOneWonError, startFarmOneWon } from '../api/farmOneWonApi';
import { clearOneWonRecovery, readOneWonRecovery, saveOneWonRecovery } from '../model/farmOneWonRecovery';
import type { OneWonRecovery } from '../model/farmOneWonRecovery';

export default function FarmOneWonVerification({ memberId, role, current, expired, onSync, onVerified, onCancel, onCheckSession }: {
  memberId: number; role: FarmRole; current: FarmBankVerification; expired: boolean;
  onSync: () => Promise<void>; onVerified: () => void; onCancel: () => void; onCheckSession: () => void;
}) {
  const [saved, setSaved] = useState(() => {
    const value = readOneWonRecovery(memberId, role);
    // 만료된 인증을 서버가 진행 목록에서 정리한 뒤에만 새 요청을 허용한다.
    return !current.exists && value?.expiresAt && Date.parse(value.expiresAt) <= Date.now() ? null : value;
  });
  const [number, setNumber] = useState(''); const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false); const [error, setError] = useState(''); const [remaining, setRemaining] = useState<number | null>(null);
  const pending = useRef<AbortController | null>(null);
  const [uncertainCode, setUncertainCode] = useState<string | null>(null);
  const requestRef = current.requestRef ?? saved?.requestRef ?? '';
  const confirming = current.exists && current.status === 'PENDING';
  useEffect(() => () => { pending.current?.abort(); }, []);
  function keep(value: OneWonRecovery) { saveOneWonRecovery(memberId, role, value); setSaved(value); }
  async function submit(event: FormEvent) {
    event.preventDefault(); if (pending.current) return;
    const controller = new AbortController(); pending.current = controller; setBusy(true); setError(''); setRemaining(null);
    try {
      if (confirming) {
        if (expired || !current.verificationRef) { setError('인증 시간이 만료됐어요. 최신 상태를 조회해 주세요.'); return; }
        const confirmationRef = saved?.requestRef === requestRef && saved.confirmationRef ? saved.confirmationRef : crypto.randomUUID();
        keep({ requestRef, confirmationRef, expiresAt: current.expiresAt });
        const enteredCode = uncertainCode ?? code;
        setCode('');
        await confirmFarmOneWon(memberId, role, requestRef, current.verificationRef, confirmationRef, enteredCode, controller.signal);
        if (controller.signal.aborted) return;
        clearOneWonRecovery(memberId, role); setUncertainCode(null); onVerified();
      } else {
        const ref = requestRef || crypto.randomUUID(); keep({ requestRef: ref, confirmationRef: null });
        const result = await startFarmOneWon(memberId, role, { requestRef: ref, bankCode: '020', accountNumber: number }, controller.signal);
        if (controller.signal.aborted) return;
        keep({ requestRef: ref, confirmationRef: null, expiresAt: result.expiresAt });
        setNumber(''); await onSync();
      }
    } catch (failure) {
      if (controller.signal.aborted) return;
      const problem = failure instanceof FarmOneWonError ? failure : new FarmOneWonError('복구 정보를 보관하지 못했어요. 브라우저 저장소 설정을 확인해 주세요.');
      setError(problem.message); setRemaining(problem.remaining);
      if (confirming && problem.unknown) setUncertainCode(uncertainCode ?? code);
      if (problem.code === 'ONE_WON_INVALID_CODE') { keep({ requestRef, confirmationRef: null, expiresAt: current.expiresAt }); setUncertainCode(null); }
      if (!confirming && !problem.unknown && ['INVALID_REQUEST', 'ONE_WON_NOT_AUTHORIZED', 'ONE_WON_NOT_FOUND'].includes(problem.code ?? '')) { clearOneWonRecovery(memberId, role); setSaved(null); }
      if (problem.code === 'ONE_WON_EXPIRED' || problem.code === 'ONE_WON_LOCKED') { clearOneWonRecovery(memberId, role); setSaved(null); setUncertainCode(null); await onSync(); }
      if (problem.status === 401 || problem.status === 403 && problem.code !== 'ONE_WON_NOT_AUTHORIZED') onCheckSession();
    } finally { pending.current = null; if (!controller.signal.aborted) setBusy(false); }
  }
  const formatted = number.replace(/^(\d{4})(\d{0,3})(\d{0,6})$/, (_match, first, second, last) => first + (second ? '-' + second : '') + (last ? '-' + last : ''));
  return <form className="farm-one-won-form" aria-label="원뱅킹 1원 인증" onSubmit={event => void submit(event)} aria-busy={busy}>
    <h4>{confirming ? '입금자명의 인증번호를 입력해 주세요' : '본인 명의의 계좌를 연결해 주세요'}</h4>
    <p>{confirming ? '원뱅킹의 1원 입금 내역에서 입금자명에 표시된 숫자 6자리를 확인해 주세요.' : '농업에 등록된 본인 정보로 계좌를 확인하고 1원을 입금해요.'}</p>
    <fieldset disabled={busy}>
      {confirming ? <label>인증번호<input name="oneWonCode" autoComplete="off" inputMode="numeric" maxLength={6} value={code}
        readOnly={uncertainCode !== null} onChange={event => setCode(event.target.value.replace(/\D/g, '').slice(0, 6))} placeholder="숫자 6자리" /></label> : <>
        <label>은행<input value="우리은행" readOnly /></label>
        <label>계좌번호<input name="oneWonAccountNumber" autoComplete="off" inputMode="numeric" value={formatted} maxLength={15}
          onChange={event => setNumber(event.target.value.replace(/\D/g, '').slice(0, 13))} placeholder="1002-000-000000" /></label>
        {requestRef && <p className="fine">처음 요청한 계좌번호를 다시 입력하면 같은 인증 요청으로 확인해요.</p>}
      </>}
    </fieldset>
    {expired && confirming && <p className="farm-banking-error" role="status">인증 시간이 만료됐어요. 상태 다시 조회를 눌러 주세요.</p>}
    {error && <p className="farm-banking-error" role="alert">{error}{remaining !== null && ` 남은 입력 횟수: ${remaining}회`}</p>}
    <div className="farm-one-won-actions"><button type="button" className="secondary" disabled={busy} onClick={onCancel}>취소</button>
      <button type="submit" className="primary" disabled={busy || (confirming ? expired || uncertainCode === null && !/^[0-9]{6}$/.test(code) : !/^[0-9]{13}$/.test(number))}>
        {busy ? '확인 중…' : confirming ? uncertainCode !== null ? '같은 인증 요청 확인' : '인증 완료하기' : requestRef ? '같은 요청으로 확인' : '1원 인증 시작하기'}</button></div>
    <button type="button" className="text-button" disabled={busy} onClick={() => void onSync()}>상태 다시 조회</button>
  </form>;
}
