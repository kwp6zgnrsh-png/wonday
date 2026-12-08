import { useEffect, useRef, useState } from 'react';
import { FarmSalaryPaymentError, getFarmSalaryPayment } from '../api/farmSalaryPaymentApi';
import type { FarmSalaryPayment } from '../api/farmSalaryPaymentApi';
import type { FarmRole } from '../api/farmAuthApi';

const when = (value: string) => new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value));
const labels = { READY: '지급 준비 중', CONFIRMING: '지급 결과 확인 중', PAID: '지급 완료' };
export default function FarmSalaryPaymentPanel({ memberId, role, assignmentId, onCheckSession }: {
  memberId: number; role: FarmRole; assignmentId: number; onCheckSession: () => void;
}) {
  const owner = `${memberId}:${role}:${assignmentId}`;
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<{ owner: string; data: FarmSalaryPayment | null; error: FarmSalaryPaymentError | null; loading: boolean } | null>(null);
  const hidden = useRef(false);
  useEffect(() => {
    let disposed = false; let controller: AbortController | null = null; let timer: ReturnType<typeof setTimeout> | null = null;
    const clear = () => { controller?.abort(); controller = null; if (timer !== null) clearTimeout(timer); timer = null; };
    async function load() {
      if (disposed || hidden.current) return;
      clear(); const task = new AbortController(); controller = task;
      setState({ owner, data: null, error: null, loading: true });
      try {
        const data = await getFarmSalaryPayment(memberId, role, assignmentId, task.signal);
        if (disposed || task.signal.aborted || controller !== task) return;
        setState({ owner, data, error: null, loading: false });
        if (data.status !== 'PAID') timer = setTimeout(() => { void load(); }, 10000);
      } catch (error) {
        if (!disposed && !task.signal.aborted && controller === task) setState({ owner, data: null, loading: false,
          error: error instanceof FarmSalaryPaymentError ? error : new FarmSalaryPaymentError() });
      }
    }
    const hide = () => { hidden.current = true; clear(); setState(null); };
    const show = () => { if (document.visibilityState !== 'hidden') { hidden.current = false; void load(); } };
    const visibility = () => { if (document.visibilityState === 'hidden') hide(); else show(); };
    hidden.current = document.visibilityState === 'hidden'; queueMicrotask(() => { if (!disposed) void load(); });
    window.addEventListener('blur', hide); window.addEventListener('focus', show);
    window.addEventListener('pagehide', hide); window.addEventListener('pageshow', show); document.addEventListener('visibilitychange', visibility);
    return () => {
      disposed = true; clear(); window.removeEventListener('blur', hide); window.removeEventListener('focus', show);
      window.removeEventListener('pagehide', hide); window.removeEventListener('pageshow', show); document.removeEventListener('visibilitychange', visibility);
    };
  }, [memberId, role, assignmentId, owner, attempt]);
  const view = state?.owner === owner ? state : null;
  const payment = view?.data;
  const denied = view?.error && [401, 403].includes(view.error.status ?? 0);
  return <section className="farm-salary-payment-panel" aria-label="급여 지급 내역" aria-busy={!view || view.loading}>
    <div className="farm-salary-payment-heading"><h3>{role === 'EMPLOYER' ? '급여 지급 내역' : '급여 수령 내역'}</h3>
      <button type="button" className="text-button" disabled={!view || view.loading} onClick={() => setAttempt(n => n + 1)}>새로고침</button></div>
    {(!view || view.loading) && <p role="status">급여 지급 상태를 확인하고 있어요.</p>}
    {view?.error && <div role="alert"><p>{view.error.message}</p><button type="button" className="secondary" onClick={denied ? onCheckSession : () => setAttempt(n => n + 1)}>{denied ? '로그인 상태 확인' : '다시 조회'}</button></div>}
    {payment && <>
      <p className={'farm-payment-status is-' + payment.status.toLowerCase()} role="status">{labels[payment.status]}</p>
      <dl><div><dt>지급 금액</dt><dd>{payment.amount.toLocaleString('ko-KR')}원</dd></div>
        <div><dt>근무 완료</dt><dd>{when(payment.workCompletedAt)}</dd></div>
        {payment.requestedAt && <div><dt>지급 요청</dt><dd>{when(payment.requestedAt)}</dd></div>}
        {payment.paidAt && <div><dt>지급 완료</dt><dd>{when(payment.paidAt)}</dd></div>}</dl>
      {payment.status !== 'PAID' && <p className="fine">{payment.status === 'READY' ? '급여 지급을 준비하고 있어요. 처리가 지연되면 양쪽 급여계좌 연결과 출금 잔액을 확인해 주세요.' : '은행 처리 결과를 확인하고 있어요. 완료 처리를 반복하지 않아도 지급 상태가 갱신돼요.'}</p>}
    </>}
  </section>;
}
