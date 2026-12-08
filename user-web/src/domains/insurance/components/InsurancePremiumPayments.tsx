import { useCallback, useEffect, useRef, useState } from 'react';
import { getInsuranceContracts } from '../api/insuranceContractApi';
import type { InsuranceContract } from '../api/insuranceContractApi';
import { requireInsuranceOwner } from '../api/insuranceBankingApi';
import { getPremiumOverview, payInsurancePremium, preparePremiumBills, setPremiumAutomatic, InsurancePremiumError } from '../api/insurancePremiumApi';
import type { PremiumBill, PremiumOverview } from '../api/insurancePremiumApi';
import { useInsuranceContractQuery } from '../hooks/useInsuranceContractQuery';
import '../styles/InsurancePremiumPayments.css';
const money = (v: number) => v.toLocaleString('ko-KR') + '원';
const date = (v: string) => new Date(v).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false });
const billLabels = { READY: '납부 예정', CONFIRMING: '결과 확인 중', PAID: '납부 완료', CANCELLED: '청구 취소' };
type Confirmation = { kind: 'pay'; bill: PremiumBill } | { kind: 'auto'; enabled: boolean };
function ContractPremiumCard({ memberId, contract, onManageAccount, onSessionCheck }: { memberId: number; contract: InsuranceContract; onManageAccount: () => void; onSessionCheck: () => void }) {
  const [data, setData] = useState<PremiumOverview | null>(null);
  const [busy, setBusy] = useState(true); const [error, setError] = useState(''); const [message, setMessage] = useState('');
  const [unknown, setUnknown] = useState(false); const [confirm, setConfirm] = useState<Confirmation | null>(null); const [consented, setConsented] = useState(false);
  const [now, setNow] = useState(Date.now);
  const pending = useRef<AbortController | null>(null);
  const uncertain = useRef<Confirmation | null>(null);
  const confirmRef = useRef<HTMLElement | null>(null);
  useEffect(() => {
    if (!confirm) return;
    const frame = window.requestAnimationFrame(() => { confirmRef.current?.focus({ preventScroll: true }); confirmRef.current?.scrollIntoView({ block: "nearest", behavior: "smooth" }); });
    return () => window.cancelAnimationFrame(frame);
  }, [confirm]);
  const reload = useCallback(async (signal: AbortSignal) => {
    const result = await getPremiumOverview(memberId, contract.id, signal);
    if (!signal.aborted) {
      setData(result); setNow(Date.now());
      const operation = uncertain.current;
      if (operation) {
        const current = operation.kind === 'pay' ? result.bills.find(b => b.installmentNumber === operation.bill.installmentNumber) : null;
        if (operation.kind === 'auto' ? result.auto.enabled === operation.enabled : current?.status === 'PAID' || current?.status === 'CONFIRMING') {
          uncertain.current = null; setUnknown(false);
          if (current?.status === 'PAID') setMessage(`${current.installmentNumber}회차 보험료 납부가 완료됐어요.`);
        }
      }
    }
    return result;
  }, [memberId, contract.id]);
  const update = useCallback(async () => {
    if (pending.current || document.visibilityState === 'hidden') return;
    const controller = new AbortController(); pending.current = controller;
    setBusy(true); setError(''); setConfirm(null);
    try { await reload(controller.signal); }
    catch (failure) { if (!controller.signal.aborted) { setData(null); setError(failure instanceof Error ? failure.message : '보험료 정보를 조회하지 못했어요.'); } }
    finally { if (!controller.signal.aborted) { setBusy(false); pending.current = null; } }
  }, [reload]);
  useEffect(() => {
    void Promise.resolve().then(update);
    const visible = () => { if (document.visibilityState !== 'hidden') void update(); };
    window.addEventListener('focus', visible); document.addEventListener('visibilitychange', visible);
    return () => { pending.current?.abort(); window.removeEventListener('focus', visible); document.removeEventListener('visibilitychange', visible); };
  }, [update]);
  const checking = !!data?.bills.some(b => b.status === 'CONFIRMING');
  const autoPending = !!data?.auto.enabled && !!data?.bills.some(b => b.status === 'READY' && Date.parse(b.dueAt) <= now);
  useEffect(() => {
    if (busy || error || confirm || !(checking || autoPending)) return;
    const timer = window.setTimeout(() => void update(), 10000);
    return () => window.clearTimeout(timer);
  }, [busy, error, confirm, checking, autoPending, data, update]);
  useEffect(() => {
    if (!data?.bills.some(b => b.status === 'READY')) return;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [data]);
  async function execute() {
    if (!confirm || !consented || pending.current) return;
    const operation = confirm; const controller = new AbortController(); pending.current = controller;
    setBusy(true); setConfirm(null); setConsented(false); setError(''); setMessage('');
    try {
      if (operation.kind === 'pay') {
        // 확인한 금액과 최신 청구가 같을 때만 같은 회차에 납부를 요청한다.
        const current = await getPremiumOverview(memberId, contract.id, controller.signal);
        const bill = current.bills.find(b => b.installmentNumber === operation.bill.installmentNumber);
        if (!bill || bill.billId !== operation.bill.billId || bill.amount !== operation.bill.amount || bill.status === 'CANCELLED') throw new InsurancePremiumError('청구 내용이 변경됐어요. 최신 내역을 확인하고 다시 선택해 주세요.', 409);
        const result = bill.status === 'PAID' || bill.status === 'CONFIRMING' ? bill : await payInsurancePremium(memberId, contract.id, bill.installmentNumber, controller.signal);
        if (!controller.signal.aborted) setMessage(result.status === 'PAID' ? `${result.installmentNumber}회차 보험료 납부가 완료됐어요.` : '납부 결과를 확인하고 있어요. 추가 요청 없이 상태를 조회할게요.');
      } else {
        await setPremiumAutomatic(memberId, contract.id, operation.enabled, controller.signal);
        if (!controller.signal.aborted) setMessage(operation.enabled ? '자동출금을 설정했어요. 실제 납부 결과는 청구 내역에서 확인해 주세요.' : '자동출금을 해제했어요. 이미 시작된 출금은 결과가 반영될 수 있어요.');
      }
      if (!controller.signal.aborted) { await reload(controller.signal); uncertain.current = null; setUnknown(false); }
    } catch (failure) {
      if (!controller.signal.aborted) { setData(null); uncertain.current = failure instanceof InsurancePremiumError && failure.unknown ? operation : null; setUnknown(uncertain.current !== null); setError(failure instanceof Error ? failure.message : '처리 결과를 확인하지 못했어요. 다시 조회해 주세요.'); }
    } finally { if (!controller.signal.aborted) { pending.current = null; setBusy(false); } }
  }
  async function prepare() {
    if (pending.current) return;
    const controller = new AbortController(); pending.current = controller; setBusy(true); setError('');
    try { const result = await preparePremiumBills(memberId, contract.id, controller.signal); if (!controller.signal.aborted) setData(result); }
    catch (failure) { if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : '청구 일정을 확인하지 못했어요.'); }
    finally { if (!controller.signal.aborted) { pending.current = null; setBusy(false); } }
  }
  const paid = data?.bills.filter(b => b.status === 'PAID').length ?? 0;
  const next = data?.bills.find(b => b.status === 'CONFIRMING') ?? data?.bills.find(b => b.status === 'READY');
  const active = contract.status === 'ACTIVE';
  const autoAllowed = active && Date.parse(contract.coverageTo) > now;
  function ask(value: Confirmation) { setConfirm(value); setConsented(false); setMessage(''); }
  return <article className="card insurance-premium-card" aria-label={`보험료 계약 ${contract.id}`}>
    <header className="insurance-premium-heading"><div><span className="insurance-premium-eyebrow">나의 보험 · 계약 {contract.id}</span><h3>{contract.productName}</h3></div><span className="badge">{active ? '보장 중' : contract.status === 'EXPIRED' ? '보장 종료' : '계약 상태 확인'}</span></header>
    {busy && <p role="status">보험료 정보를 확인하고 있어요.</p>}
    {error && <p role="alert">{error}</p>}
    {!data && !busy && <button className="secondary" type="button" onClick={() => void update()}>납부 결과 다시 조회</button>}
    {unknown && <p className="insurance-premium-notice">이전 요청의 결과가 불명확해요. 먼저 최신 내역을 조회해 주세요. 조회 후에도 미납이면 같은 회차를 선택해 다시 확인할 수 있어요.</p>}
    {data && <>
      {data.bills.length ? <><div className="insurance-premium-metrics"><div><span>{next ? `${next.installmentNumber}회차 보험료` : '납부 완료 금액'}</span><strong>{money(next?.amount ?? data.bills.filter(b => b.status === 'PAID').reduce((n, b) => n + b.amount, 0))}</strong></div><div><span>납입 횟수</span><strong>{paid}<small> / {data.bills.length}회</small></strong></div></div>
        <progress aria-label={`${contract.productName} 납입률`} max={data.bills.length} value={paid} />
        {next && <p className="insurance-premium-due">납부 예정일 · {date(next.dueAt)} (한국시간)</p>}
      </> : <div className="insurance-premium-notice"><p>아직 생성된 보험료 청구 일정이 없어요.</p><button type="button" className="secondary" disabled={busy || !active} onClick={() => void prepare()}>청구 일정 준비하기</button></div>}
      {next?.status === 'READY' && active && <button type="button" className="primary insurance-premium-pay" disabled={busy || Date.parse(next.dueAt) > now} onClick={() => ask({ kind: 'pay', bill: next })}>{Date.parse(next.dueAt) > now ? '납부 예정일 전이에요' : '보험료 납부하기'}</button>}
      {checking && <p className="insurance-premium-notice">출금 결과를 확인 중이에요. 중복 납부 없이 결과를 갱신할게요.</p>}
      <section className="insurance-premium-auto" aria-label="자동출금 설정"><div><strong>보험료 자동출금</strong><p>{data.auto.enabled ? '설정됨 · 납부일에 연결 계좌에서 출금' : '설정 안 됨 · 직접 납부 가능'}</p></div>
        <button type="button" className={data.auto.enabled ? 'secondary' : 'primary'} disabled={busy || !data.auto.enabled && (!autoAllowed || data.bills.length !== 12)} onClick={() => ask({ kind: 'auto', enabled: !data.auto.enabled })}>{data.auto.enabled ? '자동출금 해제' : '자동출금 설정'}</button>
      </section>
      {!autoAllowed && <p className="fine">보장 기간이 종료됐거나 유효하지 않은 계약은 신규 자동출금을 설정할 수 없어요.</p>}
      <button type="button" className="text-button" disabled={busy} onClick={onManageAccount}>보험료 출금 계좌 관리</button>
      {data.bills.length > 0 && <details className="insurance-premium-installments"><summary>회차별 납부 내역</summary><ol>{data.bills.map(b => <li key={b.billId}>
        <div><strong>{b.installmentNumber}회차 <span>{money(b.amount)}</span></strong><small>{date(b.dueAt)}</small>{b.completedAt && <small>납부 완료 · {date(b.completedAt)}</small>}</div>
        <div className="insurance-premium-row-action"><span className={`insurance-premium-status is-${b.status.toLowerCase()}`}>{b.status === 'READY' && Date.parse(b.dueAt) <= now ? '납부 가능' : billLabels[b.status]}</span>
          {b.status === 'READY' && active && <button type="button" className="secondary" disabled={busy || Date.parse(b.dueAt) > now} onClick={() => ask({ kind: 'pay', bill: b })}>{Date.parse(b.dueAt) > now ? '예정일 전' : unknown ? '납부 다시 시도' : '직접 납부'}</button>}
        </div>
      </li>)}</ol></details>}
      {confirm && <section ref={confirmRef} tabIndex={-1} className="insurance-premium-confirm" role="group" aria-label="보험료 처리 확인">
        <h4>{confirm.kind === 'pay' ? '보험료를 납부할까요?' : confirm.enabled ? '자동출금을 설정할까요?' : '자동출금을 해제할까요?'}</h4>
        {confirm.kind === 'pay' ? <p>{contract.productName}<br />{confirm.bill.installmentNumber}회차 · <strong>{money(confirm.bill.amount)}</strong><br />MY 계좌에 연결된 보험료 출금 계좌에서 출금합니다.</p> : <p>{confirm.enabled ? '납부일이 된 미납 보험료는 연결 계좌에서 자동으로 출금될 수 있어요.' : '앞으로의 자동출금을 해제해요. 이미 처리 중인 출금은 결과 확인을 계속해요.'}</p>}
        <label className="check-row"><input type="checkbox" checked={consented} onChange={e => setConsented(e.target.checked)} />내용을 확인하고 {confirm.kind === 'pay' ? '납부' : '설정 변경'}에 동의합니다.</label>
        <div><button type="button" className="secondary" onClick={() => setConfirm(null)}>취소</button><button type="button" className="primary" disabled={!consented || busy} onClick={() => void execute()}>{confirm.kind === 'pay' ? '납부하기' : '변경하기'}</button></div>
      </section>}
      <button type="button" className="text-button" disabled={busy} onClick={() => void update()}>납부 내역 새로고침</button>
    </>}
    {message && <p className="insurance-premium-result" role="status">{message}</p>}
    {error && <><button type="button" className="text-button" onClick={onManageAccount}>출금 계좌 확인</button><button type="button" className="text-button" onClick={onSessionCheck}>보험 로그인 상태 확인</button></>}
  </article>;
}
export default function InsurancePremiumPayments({ memberId, onManageAccount, onSessionCheck }: { memberId: number; onManageAccount: () => void; onSessionCheck: () => void }) {
  const load = useCallback(async (signal: AbortSignal) => { await requireInsuranceOwner(memberId, signal); const rows = await getInsuranceContracts(signal); await requireInsuranceOwner(memberId, signal); return rows; }, [memberId]);
  const query = useInsuranceContractQuery(load);
  return <section className="insurance-premium-page" aria-label="실제 보험료 납입">
    <div className="insurance-page-intro"><h2>보험료 납입</h2><p>가입한 보험의 납부 내역과 예정일을 확인하세요.</p></div>
    {query.status === 'loading' ? <p role="status">가입한 보험 계약을 불러오고 있어요.</p> : query.status === 'error' ? <><p role="alert">{query.error}</p><button type="button" className="secondary" onClick={query.refresh}>계약 다시 조회</button><button type="button" className="text-button" onClick={onSessionCheck}>보험 로그인 상태 확인</button></> : query.data.length === 0 ? <div className="card insurance-premium-empty"><h3>가입한 보험이 없어요</h3><p>보험에 가입하면 납부할 보험료와 청구 일정을 확인할 수 있어요.</p></div> : query.data.map(contract => <ContractPremiumCard key={`${memberId}:${contract.id}`} memberId={memberId} contract={contract} onManageAccount={onManageAccount} onSessionCheck={onSessionCheck} />)}
  </section>;
}
