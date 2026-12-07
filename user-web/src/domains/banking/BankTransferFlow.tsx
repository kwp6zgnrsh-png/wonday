import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { useBankingSession } from './BankingSessionContext';
import { BankingApiError } from './api/bankingApi';
import type { BankAccount } from './api/bankingApi';
import type { BankTransferRequest, BankTransferResult } from './transferModel';
import { formatTransferAccount, parseTransferAmount } from './transferModel';
import { clearPendingTransfer, readPendingTransfer, savePendingTransfer } from './pendingTransfer';
import { lookupTransfer, retryTransfer, submitTransfer } from './transferRecovery';
import BankingModal from './BankingModal';
import logo from '../../shared/assets/woori-financial-symbol.ico';

type Stage = 'recipient' | 'amount' | 'details' | 'confirm' | 'working' | 'pending' | 'failed' | 'complete';
const eligible = (account: BankAccount) => account.status === 'ACTIVE' && account.currency === 'KRW' && account.accountType === 'CUSTOMER';
const koreanTime = (time: string | null) => time ? new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'short',
}).format(new Date(time)) : '—';

function BankAvatar() { return <span className="bank-transfer-avatar"><img src={logo} alt=""/></span>; }

export default function BankTransferFlow({ onClose }: { onClose: (refresh: boolean) => void }) {
  const bank = useBankingSession();
  const customerRef = bank.customer?.customerRef ?? '';
  const accounts = bank.accounts.filter(eligible);
  const [restored] = useState(() => customerRef ? readPendingTransfer(customerRef) : null);
  const [snapshot, setSnapshot] = useState<BankTransferRequest | null>(restored);
  const [stage, setStage] = useState<Stage>(restored ? 'pending' : 'recipient');
  const [sourceRef, setSourceRef] = useState(restored?.sourceAccountRef ?? (bank.account && eligible(bank.account) ? bank.account.accountRef : accounts[0]?.accountRef ?? ''));
  const [destination, setDestination] = useState(restored?.destinationAccountNumber ?? '');
  const [amountText, setAmountText] = useState(restored ? String(restored.amount) : '');
  const [bankCode, setBankCode] = useState(restored?.destinationBankCode ?? accounts[0]?.bankCode ?? '020');
  const [pinOpen, setPinOpen] = useState(false);
  const [pin, setPin] = useState('');
  const [pinAccepted, setPinAccepted] = useState(false);
  const [accountsOpen, setAccountsOpen] = useState(false);
  const [receiptOpen, setReceiptOpen] = useState(false);
  const [result, setResult] = useState<BankTransferResult | null>(null);
  const [error, setError] = useState('');
  const [canRetry, setCanRetry] = useState(false);
  const [busy, setBusy] = useState(false);
  const pending = useRef<AbortController | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const amountInput = useRef<HTMLInputElement>(null);
  const pinInput = useRef<HTMLInputElement>(null);
  const content = useRef<HTMLElement>(null);
  const source = bank.accounts.find(account => account.accountRef === sourceRef);
  const amount = parseTransferAmount(amountText);
  const displayedAmount = /^[0-9]+$/.test(amountText) ? amountText.replace(/\B(?=(\d{3})+(?!\d))/g, ',') : amountText;
  const amountError = amountText && amount === null ? '금액은 입력 가능한 범위의 양의 정수로 입력해 주세요.' :
    amount !== null && source && amount > source.balance ? '출금 가능 금액을 초과했어요.' : '';
  const ready = Boolean(source && eligible(source) && /^[0-9]{13}$/.test(destination) && amount !== null && amount <= source.balance && !amountError);
  useEffect(() => {
    content.current?.scrollTo(0, 0);
    if (stage === 'amount') amountInput.current?.focus({ preventScroll: true }); else heading.current?.focus({ preventScroll: true });
  }, [stage]);

  async function run(mode: 'initial' | 'query' | 'retry', request: BankTransferRequest) {
    if (pending.current || !customerRef) return;
    const controller = new AbortController(); pending.current = controller;
    setBusy(true); setStage('working'); setError(''); setCanRetry(false);
    try {
      const outcome = mode === 'initial' ? await submitTransfer(request, controller.signal, true) :
        mode === 'retry' ? await retryTransfer(request, controller.signal) : await lookupTransfer(request, controller.signal);
      if (controller.signal.aborted) return;
      if (outcome.kind === 'success') {
        clearPendingTransfer(customerRef, request.transferRef); setResult(outcome.result); setStage('complete');
      } else if (outcome.kind === 'failed') {
        clearPendingTransfer(customerRef, request.transferRef); setError(outcome.message); setStage('failed');
      } else { setStage('pending'); setError(outcome.message); setCanRetry(outcome.canRetry); }
    } catch (failure) {
      if (controller.signal.aborted) return;
      if (failure instanceof BankingApiError && failure.status === 401) { bank.expire(); return; }
      setStage('pending'); setError('이체 결과를 확인하지 못했어요. 기존 결과를 다시 확인해 주세요.');
    } finally {
      if (!controller.signal.aborted) { pending.current = null; setBusy(false); }
    }
  }
  const resume = useEffectEvent(() => { if (restored) void run('query', restored); });
  useEffect(() => {
    let disposed = false;
    queueMicrotask(() => { if (!disposed && restored) resume(); });
    return () => { disposed = true; pending.current?.abort(); };
  }, [restored]);
  if (!bank.customer) return null;

  const close = () => { if (!pending.current) { setPin(''); onClose(Boolean(snapshot)); } };
  const go = (next: Stage) => { if (!pending.current) { setError(''); setPinAccepted(false); setStage(next); } };
  function back() {
    if (busy) return;
    if (stage === 'recipient') close();
    else if (stage === 'amount') go('recipient');
    else if (stage === 'details') go('amount');
    else if (stage === 'confirm') go('details');
  }
  function changeAmount(value: string) { setAmountText(value.slice(0, 20)); setError(''); setPinAccepted(false); }
  function append(value: string) {
    const current = /^[0-9]*$/.test(amountText) ? amountText : '';
    changeAmount((current + value).replace(/^0+(?=\d)/, ''));
  }
  function add(value: number) {
    const next = BigInt(amount ?? 0) + BigInt(value);
    if (next > BigInt(Number.MAX_SAFE_INTEGER)) { setError('입력 가능한 금액을 초과했어요.'); return; }
    changeAmount(String(next));
  }
  function enterPin(value: string) {
    const digits = value.replace(/\D/g, '').slice(0, 4);
    if (digits.length === 4) { setPin(''); setPinOpen(false); setPinAccepted(true); setStage('confirm'); }
    else { setPin(digits); pinInput.current?.focus({ preventScroll: true }); }
  }
  function start() {
    if (!ready || !pinAccepted || pending.current || !amount) return;
    const request: BankTransferRequest = Object.freeze({ transferRef: crypto.randomUUID(), sourceAccountRef: sourceRef,
      destinationBankCode: bankCode, destinationAccountNumber: destination, amount });
    try { savePendingTransfer(customerRef, request); }
    catch (failure) { setError(failure instanceof Error ? failure.message : '이체 요청 정보를 보관하지 못했어요.'); return; }
    setSnapshot(request); void run('initial', request);
  }
  const maskedSource = source?.maskedAccountNumber ?? '이전 출금 계좌';
  const shownDestination = snapshot?.destinationAccountNumber ?? destination;
  const shownAmount = result?.amount ?? snapshot?.amount ?? amount ?? 0;
  const transferSummary = <dl className="bank-transfer-summary">
    <div><dt>출금 계좌</dt><dd>원뱅킹 {maskedSource}</dd></div>
    <div><dt>받는 계좌</dt><dd>원뱅킹 {formatTransferAccount(shownDestination)}</dd></div>
    <div><dt>이체 금액</dt><dd>{shownAmount.toLocaleString('ko-KR')}원</dd></div>
    <div><dt>수수료</dt><dd>없음</dd></div>
  </dl>;
  const parties = <div className="bank-transfer-parties">
    <button type="button" className="bank-transfer-party" onClick={() => setAccountsOpen(true)}><BankAvatar/><span><strong>원뱅킹 계좌에서 <span aria-hidden="true">⌄</span></strong><small>입출금통장 {maskedSource}</small></span></button>
    <button type="button" className="bank-transfer-party" onClick={() => go('recipient')}><BankAvatar/><span><strong>원뱅킹 계좌로 <span aria-hidden="true">⌄</span></strong><small>{formatTransferAccount(destination)}</small></span></button>
  </div>;
  const inFlight = ['working', 'pending'].includes(stage);
  return <section className={`bank-transfer-flow transfer-${stage}`} aria-label="계좌 이체">
    <div className="bank-transfer-page" inert={pinOpen || accountsOpen || receiptOpen}>
      <header className="bank-transfer-header"><button type="button" aria-label="이전 화면" onClick={back} disabled={busy || inFlight || stage === 'complete' || stage === 'failed'}>‹</button>
        <button type="button" onClick={close} disabled={busy}>{['complete', 'pending', 'failed'].includes(stage) ? '닫기' : '취소'}</button></header>
      <main ref={content} className="bank-transfer-content" aria-busy={busy}>
        {stage === 'recipient' && <><h1 ref={heading} tabIndex={-1}>어디로 이체하시겠어요?</h1>
          <div className="bank-transfer-bank"><BankAvatar/><strong>원뱅킹</strong><span>원뱅킹 계좌 간 이체</span></div>
          <form id="bank-transfer-recipient" onSubmit={event => { event.preventDefault(); if (destination.length === 13 && accounts.length) go('amount'); }}>
            <label className="bank-transfer-destination"><span className="bank-transfer-label">받는 계좌번호</span>
              <input aria-label="받는 계좌번호" autoComplete="off" value={formatTransferAccount(destination)} maxLength={15} inputMode="numeric" placeholder="계좌번호 입력"
                onChange={event => { setDestination(event.target.value.replace(/\D/g, '').slice(0, 13)); setPinAccepted(false); }}/></label>
          </form>
          <div className="bank-transfer-entry-note"><svg viewBox="0 0 40 40" fill="none" aria-hidden="true"><rect x="5" y="10" width="30" height="23" rx="5" stroke="currentColor" strokeWidth="2"/><path d="M5 18h30m-23 8h8" stroke="currentColor" strokeWidth="2" strokeLinecap="round"/></svg><p>받는 분의 원뱅킹 계좌번호를<br/>입력해 주세요.</p></div>
          {!accounts.length && <p role="alert" className="bank-transfer-error">{bank.accountsReady ? '이체할 수 있는 출금 계좌가 없어요.' : '계좌 정보를 불러오지 못했어요. 홈에서 계좌 정보를 다시 확인해 주세요.'}</p>}
        </>}
        {(stage === 'amount' || stage === 'details') && <>{parties}
          {stage === 'amount' ? <><h1 ref={heading} className="bank-transfer-sr-only" tabIndex={-1}>이체 금액 입력</h1>
            <div className={`bank-transfer-amount-field ${amountText ? 'has-amount' : ''}`}><input ref={amountInput} aria-label="이체 금액" value={displayedAmount} inputMode="none" autoComplete="off" placeholder="얼마를 이체하시겠어요?"
              style={amountText ? { width: `${Math.max(1, displayedAmount.length)}ch`, maxWidth: 'calc(100% - 36px)', fontSize: displayedAmount.length > 15 ? '19px' : displayedAmount.length > 10 ? '27px' : undefined } : undefined}
              onChange={event => changeAmount(event.target.value.replace(/,/g, ''))}/>{amountText && <span>원</span>}</div>
            <p className="bank-transfer-balance">출금가능금액 <strong>{source?.balance.toLocaleString('ko-KR') ?? '—'}원</strong></p>
            {amountError && <p role="alert" className="bank-transfer-error">{amountError}</p>}
          </> : <><h1 ref={heading} className="bank-transfer-chosen-amount" tabIndex={-1}>{amount?.toLocaleString('ko-KR')}원</h1>
            <p className="bank-transfer-balance">출금가능금액 {source?.balance.toLocaleString('ko-KR') ?? '—'}원</p>
            <div className="bank-transfer-detail-lines"><div><span>받는 계좌</span><strong>{formatTransferAccount(destination)}</strong></div><div><span>출금 계좌</span><strong>{maskedSource}</strong></div><div><span>수수료</span><strong>없음</strong></div></div>
          </>}
        </>}
        {stage === 'confirm' && <><div className="bank-transfer-symbols"><BankAvatar/><span aria-hidden="true">→</span><BankAvatar/></div>
          <h1 ref={heading} tabIndex={-1}>받는 계좌로<br/><em>{amount?.toLocaleString('ko-KR')}원</em>을 이체하시겠어요?</h1>
          <p className="bank-transfer-recipient-description">원뱅킹 {formatTransferAccount(destination)} 계좌로 보냅니다.</p>{transferSummary}</>}
        {stage === 'working' && <div className="bank-transfer-state"><span className="bank-transfer-spinner" aria-hidden="true"/><h1 ref={heading} tabIndex={-1}>이체 결과를 확인하고 있어요</h1><p>같은 요청을 중복해서 보내지 않고 처리 결과를 확인합니다.</p></div>}
        {stage === 'pending' && <><h1 ref={heading} tabIndex={-1}>이체 결과를 확인해 주세요</h1><p className="bank-transfer-recipient-description">이전 요청의 계좌와 금액을 유지하고 있어요.</p>{transferSummary}</>}
        {stage === 'failed' && <><h1 ref={heading} tabIndex={-1}>이체를 완료하지 못했어요</h1>{transferSummary}</>}
        {stage === 'complete' && result && <><div className="bank-transfer-success" aria-hidden="true"><svg viewBox="0 0 60 60" fill="none"><path d="m16 30 10 10 19-22" stroke="white" strokeWidth="7" strokeLinecap="round" strokeLinejoin="round"/></svg></div>
          <h1 ref={heading} tabIndex={-1}>받는 계좌로<br/>이체했어요</h1>{transferSummary}
          <p className="bank-transfer-completed-at">{koreanTime(result.completedAt)}</p>
          <button type="button" className="bank-transfer-receipt-button" onClick={() => setReceiptOpen(true)}>이체확인증 보기 <span aria-hidden="true">›</span></button></>}
        {error && <p role="alert" className="bank-transfer-error">{error}</p>}
      </main>
      <footer className="bank-transfer-footer">
        {stage === 'recipient' && <button type="submit" className="bank-transfer-primary" form="bank-transfer-recipient" disabled={destination.length !== 13 || !accounts.length}>다음</button>}
        {stage === 'amount' && <><div className="bank-transfer-presets">{[[10000, '+1만'], [50000, '+5만'], [100000, '+10만'], [1000000, '+100만']].map(([value, label]) => <button key={value} type="button" onClick={() => add(Number(value))}>{label}</button>)}<button type="button" onClick={() => changeAmount(String(source?.balance ?? 0))}>전액</button></div>
          <div className="bank-transfer-keypad">{['1', '2', '3', '4', '5', '6', '7', '8', '9', '00', '0', '⌫'].map(value => <button type="button" key={value} aria-label={value === '⌫' ? '한 자리 지우기' : value} onClick={() => value === '⌫' ? changeAmount(amountText.slice(0, -1)) : append(value)}>{value}</button>)}</div>
          <button type="button" className="bank-transfer-primary" disabled={!ready} onClick={() => go('details')}>확인</button></>}
        {stage === 'details' && <button type="button" className="bank-transfer-primary" disabled={!ready} onClick={() => { setPin(''); setPinOpen(true); }}>다음</button>}
        {stage === 'confirm' && <button type="button" className="bank-transfer-primary" disabled={!ready || !pinAccepted || busy} onClick={start}>이체</button>}
        {stage === 'pending' && snapshot && <><button type="button" className="bank-transfer-primary" disabled={busy} onClick={() => void run('query', snapshot)}>결과 다시 확인</button>
          {canRetry && <button type="button" className="bank-transfer-secondary" disabled={busy} onClick={() => void run('retry', snapshot)}>같은 요청으로 다시 전송</button>}</>}
        {stage === 'failed' && <button type="button" className="bank-transfer-primary" onClick={() => { setSnapshot(null); go('recipient'); }}>계좌 정보 다시 입력</button>}
        {stage === 'complete' && <button type="button" className="bank-transfer-primary" onClick={close}>확인</button>}
      </footer>
    </div>
    {accountsOpen && <div className="bank-transfer-overlay"><BankingModal className="bank-transfer-sheet" label="출금 계좌 선택" onClose={() => setAccountsOpen(false)}>
      <header><h2>어느 계좌에서 보낼까요?</h2><button type="button" aria-label="계좌 선택 닫기" onClick={() => setAccountsOpen(false)}>×</button></header>
      <div className="bank-transfer-source-list">{accounts.map(account => <button type="button" key={account.accountRef} aria-pressed={sourceRef === account.accountRef} onClick={() => { setSourceRef(account.accountRef); setBankCode(account.bankCode); setPinAccepted(false); setAccountsOpen(false); }}><BankAvatar/><span><strong>입출금통장 {account.maskedAccountNumber}</strong><small>{account.balance.toLocaleString('ko-KR')}원</small></span></button>)}</div>
    </BankingModal></div>}
    {pinOpen && <div className="bank-transfer-overlay"><BankingModal className="bank-transfer-sheet bank-transfer-pin-sheet" label="계좌 비밀번호" onClose={() => { setPinOpen(false); setPin(''); }}>
      <button type="button" className="bank-transfer-sheet-close" aria-label="비밀번호 입력 닫기" onClick={() => { setPinOpen(false); setPin(''); }}>×</button><h2>계좌 비밀번호</h2>
      <input ref={pinInput} className="bank-transfer-pin-input" type="password" aria-label="계좌 비밀번호 입력" autoComplete="off" inputMode="none" maxLength={4} value={pin} onChange={event => enterPin(event.target.value)}/>
      <div className="bank-transfer-pin-dots" aria-label={`${pin.length}자리 입력됨`}>{[0, 1, 2, 3].map(index => <span key={index} className={index < pin.length ? 'filled' : ''}/>)}</div>
      <div className="bank-transfer-keypad">{['5', '9', '2', '8', '1', '4', '7', '3', '0', '전체삭제', '6', '⌫'].map(value => <button key={value} type="button" aria-label={value === '⌫' ? '한 자리 지우기' : value}
        onClick={() => enterPin(value === '전체삭제' ? '' : value === '⌫' ? pin.slice(0, -1) : pin + value)}>{value}</button>)}</div>
    </BankingModal></div>}
    {receiptOpen && result && <div className="bank-transfer-overlay"><BankingModal className="bank-transfer-sheet bank-transfer-receipt" label="이체확인증" onClose={() => setReceiptOpen(false)}>
      <header><h2>이체확인증</h2><button type="button" aria-label="이체확인증 닫기" onClick={() => setReceiptOpen(false)}>×</button></header>{transferSummary}
      <dl className="bank-transfer-summary"><div><dt>완료 시각</dt><dd>{koreanTime(result.completedAt)}</dd></div><div><dt>거래 참조값</dt><dd>{result.transactionRef}</dd></div></dl>
      <button type="button" className="bank-transfer-primary" onClick={() => setReceiptOpen(false)}>확인</button>
    </BankingModal></div>}
  </section>;
}
