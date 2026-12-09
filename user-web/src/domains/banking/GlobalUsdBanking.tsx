import { useEffect, useEffectEvent, useRef, useState } from 'react';
import { useBankingSession } from './BankingSessionContext';
import { BankingApiError, getBankTransactions } from './api/bankingApi';
import type { BankTransaction } from './api/bankingApi';
import { createFxQuote, postFxOperation, lookupFxOperation, getUsdAccountNumber } from './api/fxApi';
import { clearFxPending, formatMinorMoney, fxMinor, readFxPending, saveFxPending, usableFxAccount } from './fxModel';
import type { FxKind, FxPending, FxQuote, FxOpenResult, FxResult } from './fxModel';
import { bankTransactionEvent } from './bankSessionEvents';
import { formatTransferAccount } from './transferModel';
import wonIcon from './assets/won-banking-icon.png';

type View = 'home' | 'open' | 'exchange' | 'transfer' | 'quote' | 'confirm' | 'pending' | 'result';
export default function GlobalUsdBanking({ english = false, onClose, initialView = 'home', accountRef }: {
  english?: boolean; onClose: () => void; initialView?: 'home' | 'exchange' | 'transfer'; accountRef?: string;
}) {
  const bank = useBankingSession();
  const owner = bank.customer?.customerRef ?? '';
  const t = (ko: string, en: string) => english ? en : ko;
  const [restored] = useState(() => { try { return { pending: readFxPending(owner), error: false }; } catch { return { pending: null, error: true }; } });
  const [operation, setOperation] = useState<FxPending | null>(restored.pending);
  const [view, setView] = useState<View>(restored.pending ? 'pending' : initialView);
  const [result, setResult] = useState<FxResult | FxOpenResult | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [canRetry, setCanRetry] = useState(false);
  const [consent, setConsent] = useState(false);
  const [direction, setDirection] = useState<'buy' | 'sell'>('buy');
  const [krwRef, setKrwRef] = useState('');
  const [amount, setAmount] = useState('');
  const [recipient, setRecipient] = useState('');
  const [quote, setQuote] = useState<FxQuote | null>(null);
  const [now, setNow] = useState(Date.now);
  const [number, setNumber] = useState('');
  const [copyMessage, setCopyMessage] = useState('');
  const [history, setHistory] = useState<{ rows: readonly BankTransaction[]; cursor: number | null; more: boolean; loading: boolean; error: boolean }>({ rows: [], cursor: null, more: false, loading: false, error: false });
  const [historyAttempt, setHistoryAttempt] = useState(0);
  const pending = useRef<AbortController | null>(null);
  const numberPending = useRef<AbortController | null>(null);
  const historyPending = useRef<AbortController | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const content = useRef<HTMLElement>(null);
  const foreign = bank.customer?.nationalityType === 'FOREIGN';
  const usdAccounts = bank.usdAccounts ?? [];
  const usd = usdAccounts.find(a => a.accountRef === accountRef) ?? usdAccounts.find(usableFxAccount) ?? usdAccounts[0];
  const krwAccounts = bank.accounts.filter(usableFxAccount);
  const krw = krwAccounts.find(a => a.accountRef === krwRef) ?? krwAccounts[0];
  const source = view === 'transfer' || view === 'confirm' ? usd : direction === 'buy' ? krw : usd;
  const destination = direction === 'buy' ? usd : krw;
  const amountCurrency = view === 'transfer' || view === 'confirm' || direction === 'sell' ? 'USD' : 'KRW';
  const minor = fxMinor(amount, amountCurrency);
  const validAmount = minor !== null && !!source && minor <= source.balance;
  const eligibleUsd = !!usd && usableFxAccount(usd);
  const locked = busy || !!operation || restored.error;
  const quoteRemaining = quote ? Math.max(0, Math.ceil((Date.parse(quote.expiresAt) - now) / 1000)) : 0;
  const money = (value: string, currency: 'KRW' | 'USD') => {
    const parsed = fxMinor(value, currency, true); return parsed === null ? '—' : formatMinorMoney(parsed, currency, english);
  };
  const message = (failure: unknown) => {
    if (!english && failure instanceof Error) return failure.message;
    const code = failure instanceof BankingApiError ? failure.code : null;
    return code === 'FX_INVALID_AMOUNT' ? 'Check the amount and decimal places. The credited amount must be at least USD 0.01 or KRW 1.' :
      code === 'FX_BALANCE_LIMIT' ? 'The destination account balance limit would be exceeded.' :
      code === 'FX_INSUFFICIENT_BALANCE' ? 'Insufficient available balance.' :
      code === 'FX_QUOTE_EXPIRED' ? 'The exchange rate has expired. Request a new quote.' :
      code === 'FX_QUOTE_USED' ? 'This quote has already been used. Check the previous exchange.' :
      code === 'FX_TRANSFER_REJECTED' ? 'Check the account status and currency. Only WON Banking USD accounts are supported.' :
      code === 'EXCHANGE_RATES_UNAVAILABLE' ? 'Exchange rates are unavailable. Please try again.' :
      'Could not confirm the request. Check the original transaction status.';
  };
  useEffect(() => { content.current?.scrollTo(0, 0); heading.current?.focus({ preventScroll: true }); }, [view]);
  useEffect(() => {
    if (!quote || view !== 'quote') return;
    const timer = setInterval(() => setNow(Date.now()), 500);
    return () => clearInterval(timer);
  }, [quote, view]);
  const usdRef = usd?.accountRef;
  const expire = bank.expire;
  useEffect(() => {
    if (!usdRef || !foreign) return;
    const controller = new AbortController(); historyPending.current?.abort(); historyPending.current = controller;
    void getBankTransactions(usdRef, null, controller.signal).then(page => {
      if (!controller.signal.aborted) setHistory({ rows: page.transactions, cursor: page.nextCursor, more: page.hasNext, loading: false, error: false });
    }).catch(failure => {
      if (controller.signal.aborted) return;
      if (failure instanceof BankingApiError && failure.status === 401) expire();
      else setHistory({ rows: [], cursor: null, more: false, loading: false, error: true });
    });
    return () => controller.abort();
  }, [usdRef, foreign, historyAttempt, expire]);
  useEffect(() => {
    const changed = () => setHistoryAttempt(v => v + 1);
    window.addEventListener(bankTransactionEvent, changed);
    return () => { window.removeEventListener(bankTransactionEvent, changed); numberPending.current?.abort(); };
  }, []);

  async function complete(snapshot: FxPending, value: FxResult | FxOpenResult) {
    // Stored request is removed only after a matching server result has been validated.
    clearFxPending(owner, snapshot.request.requestRef);
    setOperation(null); setResult(value); setQuote(null); setView('result'); setError(''); setCanRetry(false);
    await bank.refreshAccounts(); setHistoryAttempt(v => v + 1);
  }
  async function run(mode: 'initial' | 'lookup' | 'retry', snapshot: FxPending) {
    if (pending.current || !foreign) return;
    const controller = new AbortController(); pending.current = controller;
    setBusy(true); setError(''); setCanRetry(false);
    let posted = false;
    try {
      let value: FxOpenResult | FxResult;
      if (mode === 'initial') { posted = true; value = await postFxOperation(snapshot, controller.signal); }
      else {
        try { value = await lookupFxOperation(snapshot, controller.signal); }
        catch (failure) {
          if (mode !== 'retry' || !(failure instanceof BankingApiError) || failure.status !== 404) throw failure;
          posted = true; value = await postFxOperation(snapshot, controller.signal);
        }
      }
      if (!controller.signal.aborted) await complete(snapshot, value);
    } catch (failure) {
      if (controller.signal.aborted) return;
      if (failure instanceof BankingApiError && failure.status === 401) { bank.expire(); return; }
      const definitive = posted && failure instanceof BankingApiError && [400,403,409].includes(failure.status ?? 0) &&
        !!failure.code?.startsWith('FX_') && !['FX_PROCESSING','FX_REQUEST_CONFLICT'].includes(failure.code);
      if (definitive) {
        clearFxPending(owner, snapshot.request.requestRef); setOperation(null); setView('home'); setError(message(failure));
      } else {
        // A lost POST response is resolved by GET before any original request can be retried.
        if (posted) {
          try { const value = await lookupFxOperation(snapshot, controller.signal); if (!controller.signal.aborted) await complete(snapshot, value); return; }
          catch (lookupFailure) { if (controller.signal.aborted) return; if (lookupFailure instanceof BankingApiError && lookupFailure.status === 401) { bank.expire(); return; } setCanRetry(lookupFailure instanceof BankingApiError && lookupFailure.status === 404); }
        } else setCanRetry(failure instanceof BankingApiError && failure.status === 404);
        setView('pending'); setError(message(failure));
      }
    } finally { if (!controller.signal.aborted) { pending.current = null; setBusy(false); } }
  }
  const resume = useEffectEvent(() => { if (restored.pending) void run('lookup', restored.pending); });
  useEffect(() => {
    let disposed = false; queueMicrotask(() => { if (!disposed) resume(); });
    return () => { disposed = true; pending.current?.abort(); };
  }, []);
  function start(kind: FxKind) {
    if (locked || !foreign || !bank.accountsReady) return;
    const requestRef = crypto.randomUUID();
    let snapshot: FxPending;
    if (kind === 'OPEN') { if (!consent) return; snapshot = { kind, request: { requestRef } }; }
    else if (kind === 'EXCHANGE') { if (!quote || quoteRemaining === 0) return; snapshot = { kind, request: { requestRef, quoteRef: quote.quoteRef } }; }
    else { if (!validAmount || recipient.length !== 13 || !eligibleUsd) return; snapshot = { kind, request: { requestRef, sourceAccountRef: usd.accountRef, destinationAccountNumber: recipient, amount } }; }
    try { saveFxPending(owner, snapshot); setOperation(snapshot); void run('initial', snapshot); }
    catch { setError(t('거래 요청을 보관하지 못했어요. 브라우저 저장 공간을 확인해 주세요.', 'Could not save the request. Check your browser storage.')); }
  }
  async function requestQuote() {
    if (locked || !validAmount || !source || !destination || !eligibleUsd || !bank.accountsReady) return;
    const controller = new AbortController(); pending.current = controller; setBusy(true); setError('');
    try {
      const value = await createFxQuote(source.accountRef, destination.accountRef, amount, controller.signal);
      if (value.sourceCurrency !== source.currency || value.destinationCurrency !== destination.currency) throw new BankingApiError('환전 통화를 확인하지 못했어요.');
      if (!controller.signal.aborted) { setQuote(value); setNow(Date.now()); setView('quote'); }
    } catch (failure) {
      if (!controller.signal.aborted) { if (failure instanceof BankingApiError && failure.status === 401) bank.expire(); else setError(message(failure)); }
    } finally { if (!controller.signal.aborted) { pending.current = null; setBusy(false); } }
  }
  async function revealNumber() {
    const ref = result && 'accountRef' in result ? result.accountRef : usdRef;
    if (!ref || numberPending.current) return;
    const controller = new AbortController(); numberPending.current = controller; setCopyMessage('');
    try { const value = await getUsdAccountNumber(ref, controller.signal); if (!controller.signal.aborted) setNumber(value); }
    catch (failure) { if (!controller.signal.aborted) { if (failure instanceof BankingApiError && failure.status === 401) bank.expire(); else setError(message(failure)); } }
    finally { if (!controller.signal.aborted) numberPending.current = null; }
  }
  async function copyNumber() {
    try {
      if (!navigator.clipboard?.writeText) throw new Error('Clipboard unavailable');
      await navigator.clipboard.writeText(number);
      setCopyMessage(t('계좌번호를 복사했어요.', 'Account number copied.'));
    } catch { setCopyMessage(t('복사하지 못했어요. 계좌번호를 확인해 주세요.', 'Could not copy. Please use the displayed account number.')); }
  }
  async function moreHistory() {
    if (!usdRef || history.loading || !history.more || history.cursor === null) return;
    const controller = new AbortController(); historyPending.current?.abort(); historyPending.current = controller; setHistory(v => ({ ...v, loading: true, error: false }));
    try { const page = await getBankTransactions(usdRef!, history.cursor, controller.signal); if (!controller.signal.aborted) setHistory(v => ({ rows: [...v.rows, ...page.transactions.filter(row => !v.rows.some(old => old.entryId === row.entryId))], cursor: page.nextCursor, more: page.hasNext, loading: false, error: false })); }
    catch (failure) { if (!controller.signal.aborted) { if (failure instanceof BankingApiError && failure.status === 401) bank.expire(); else setHistory(v => ({ ...v, loading: false, error: true })); } }
  }
  const go = (next: View) => { if (!locked) { setView(next); setAmount(''); setQuote(null); setError(''); setNumber(''); } };
  const title = view === 'open' ? t('USD 계좌 개설', 'Open a USD account') : ['exchange','quote'].includes(view) ? t('원화·달러 환전', 'KRW / USD exchange') : ['transfer','confirm'].includes(view) ? t('달러 이체', 'USD transfer') : view === 'pending' ? t('거래 결과 확인', 'Check transaction status') : view === 'result' ? t('거래 완료', 'Transaction completed') : t('나의 달러 계좌', 'My USD account');
  if (!bank.customer) return null;
  return <section className="global-usd" aria-label={t('USD 뱅킹', 'USD banking')} lang={english ? 'en' : 'ko'}>
    <header className="global-usd-header"><button type="button" disabled={busy} aria-label={t('USD 뱅킹 닫기', 'Close USD banking')} onClick={onClose}>‹</button><strong>{title}</strong><span>USD</span></header>
    <main ref={content} className="global-usd-content" aria-busy={busy}>
      {!foreign ? <><h1 ref={heading} tabIndex={-1}>{t('외국인 회원 전용 서비스예요', 'For foreign national members')}</h1><p>{t('USD 계좌 개설과 환전은 외국인 개인 회원이 이용할 수 있어요.', 'USD accounts and exchange are available to foreign national members.')}</p></> : <>
      {view === 'home' && <><div className="global-usd-intro"><span>WON GLOBAL</span><h1 ref={heading} tabIndex={-1}>{t('달러도 원뱅킹으로', 'Your dollars, connected')}</h1><p>{t('USD 계좌로 환전하고 간편하게 보내세요.', 'Exchange and send with your USD account.')}</p></div>
        {usd ? <div className="global-usd-account"><div><img src={wonIcon} alt=""/><span><strong>{t('WON 달러통장', 'WON USD account')}</strong><small>{usd.maskedAccountNumber}</small></span></div><h2>{formatMinorMoney(usd.balance,'USD',english)}</h2><button type="button" onClick={() => void revealNumber()}>{t('계좌번호 보기', 'View account number')}</button>{number && <p className="global-usd-number">{formatTransferAccount(number)}</p>}<small>{usd.status}</small></div> : <div className="global-usd-empty"><span aria-hidden="true">$</span><h2>{t('나만의 달러 계좌를 만들어 보세요', 'Open your own USD account')}</h2><p>{t('본인 원화 계좌에서 환전해 달러를 채울 수 있어요.', 'Add dollars by exchanging from your KRW account.')}</p><button type="button" className="global-usd-primary" disabled={locked || !bank.accountsReady} onClick={() => go('open')}>{t('USD 계좌 개설하기', 'Open USD account')}</button></div>}
        <div className="global-usd-actions"><button type="button" disabled={locked || !eligibleUsd || !bank.accountsReady} onClick={() => go('exchange')}><span aria-hidden="true">⇄</span>{t('환전하기', 'Exchange')}</button><button type="button" disabled={locked || !eligibleUsd || !bank.accountsReady} onClick={() => go('transfer')}><span aria-hidden="true">↗</span>{t('달러 보내기', 'Send USD')}</button></div>
        {usd && <section className="global-usd-history"><header><h2>{t('거래 내역', 'Transactions')}</h2><button type="button" onClick={() => setHistoryAttempt(v => v + 1)}>{t('새로고침', 'Refresh')}</button></header>{history.rows.map(row => <article key={row.entryId}><div><strong>{row.transactionType === 'FX_EXCHANGE' ? t('환전', 'Exchange') : t('달러 이체', 'USD transfer')}</strong><small>{new Date(row.recordedAt).toLocaleString(english ? 'en-GB' : 'ko-KR', { timeZone: 'Asia/Seoul' })}</small></div><b className={row.amountSigned > 0 ? 'is-credit' : ''}>{row.amountSigned > 0 ? '+' : '−'}{formatMinorMoney(row.amountSigned,row.currency,english)}</b></article>)}{!history.rows.length && !history.error && <p>{t('아직 거래 내역이 없어요.', 'No transactions yet.')}</p>}{history.error && <p role="alert">{t('거래 내역을 조회하지 못했어요.', 'Could not load transactions.')}</p>}{history.more && <button type="button" className="global-usd-secondary" disabled={history.loading} onClick={() => void moreHistory()}>{t('더 불러오기', 'Load more')}</button>}</section>}
      </>}
      {view === 'open' && <><h1 ref={heading} tabIndex={-1}>{t('WON 달러통장을 개설할게요', 'Open your WON USD account')}</h1><div className="global-usd-product"><span>$</span><h2>WON USD</h2><p>{t('USD 전용 · 외국인 개인 회원 · 개설 잔액 0달러', 'USD only · Foreign national members · Opens at $0.00')}</p></div><details open><summary>{t('계좌 이용 안내', 'Account terms')}</summary><p>{t('본인 원화 계좌와 USD 계좌 사이에서 환전하고 원뱅킹 USD 계좌로 이체할 수 있어요. 환전 전 적용 환율과 실제 입금액을 확인해 주세요.', 'Exchange between your own KRW and USD accounts, and transfer to other WON Banking USD accounts. Review the exchange rate and credited amount before confirming.')}</p></details><label className="global-usd-consent"><input type="checkbox" checked={consent} disabled={locked} onChange={event => setConsent(event.target.checked)}/>{t('USD 계좌 이용 안내를 확인하고 개설에 동의합니다.', 'I have reviewed the account terms and agree to open a USD account.')}</label></>}
      {(view === 'exchange' || view === 'transfer') && <><h1 ref={heading} tabIndex={-1}>{view === 'exchange' ? t('어떤 통화로 바꿀까요?', 'Choose your exchange') : t('달러를 어디로 보낼까요?', 'Where would you like to send USD?')}</h1>
        {!eligibleUsd ? <p>{t('USD 계좌를 먼저 개설해 주세요.', 'Open a USD account first.')}</p> : view === 'exchange' && !krw ? <p>{t('환전할 본인 원화 계좌가 필요해요.', 'You need your own KRW account to exchange.')}</p> : <>
        {view === 'exchange' && <><div className="global-usd-direction" role="group" aria-label={t('환전 방향', 'Exchange direction')}><button type="button" aria-pressed={direction === 'buy'} disabled={locked} onClick={() => { setDirection('buy'); setAmount(''); }}>KRW → USD</button><button type="button" aria-pressed={direction === 'sell'} disabled={locked} onClick={() => { setDirection('sell'); setAmount(''); }}>USD → KRW</button></div><label>{t('원화 계좌', 'KRW account')}<select disabled={locked} value={krw?.accountRef ?? ''} onChange={event => { setKrwRef(event.target.value); setAmount(''); }}>{krwAccounts.map(a => <option key={a.accountRef} value={a.accountRef}>{a.maskedAccountNumber} · {formatMinorMoney(a.balance,'KRW',english)}</option>)}</select></label></>}
        <div className="global-usd-source"><span>{t('출금 계좌', 'From account')}</span><strong>{source?.maskedAccountNumber}</strong><small>{t('출금 가능 금액', 'Available balance')} {source ? formatMinorMoney(source.balance, source.currency, english) : '—'}</small></div>
        {view === 'transfer' && <label>{t('받는 USD 계좌번호', 'Recipient USD account number')}<input aria-label={t('받는 USD 계좌번호', 'Recipient USD account number')} inputMode="numeric" autoComplete="off" maxLength={15} value={formatTransferAccount(recipient)} placeholder="0000-000-000000" disabled={locked} onChange={event => setRecipient(event.target.value.replace(/\D/g,'').slice(0,13))}/></label>}
        <label>{t('보낼 금액', 'Amount to send')} ({amountCurrency})<input aria-label={t('보낼 금액', 'Amount to send')} inputMode={amountCurrency === 'USD' ? 'decimal' : 'numeric'} autoComplete="off" placeholder={amountCurrency === 'USD' ? '0.00' : '0'} value={amount} maxLength={19} disabled={locked} onChange={event => setAmount(event.target.value)}/></label>
        {amount && !validAmount && <p className="global-usd-field-error">{t('금액 형식과 출금 가능 잔액을 확인해 주세요.', 'Check the amount format and your available balance.')}</p>}
        <p className="global-usd-note">{view === 'transfer' ? t('원뱅킹 USD 계좌 간 이체예요. 수수료는 없어요.', 'Transfers between WON Banking USD accounts. No fee.') : t('확인 화면에서 적용 환율과 받을 금액을 안내해요.', 'Review the applied rate and amount you will receive on the next screen.')}</p>
        </>}
      </>}
      {view === 'quote' && quote && <><h1 ref={heading} tabIndex={-1}>{t('환전 내용을 확인해 주세요', 'Review your exchange')}</h1><div className="global-usd-conversion"><strong>{money(quote.debitAmount,quote.sourceCurrency)}</strong><span aria-hidden="true">↓</span><strong>{money(quote.creditAmount,quote.destinationCurrency)}</strong></div><dl><div><dt>{t('적용 환율', 'Applied rate')}</dt><dd>1 USD = {Number(quote.krwPerUsd).toLocaleString(english ? 'en-US' : 'ko-KR', { maximumFractionDigits: 8 })} KRW</dd></div><div><dt>{t('기준일', 'Rate date')}</dt><dd>{quote.rateDate}</dd></div><div><dt>{t('수수료', 'Fee')}</dt><dd>{t('없음', 'None')}</dd></div><div><dt>{t('환율 남은 시간', 'Rate valid for')}</dt><dd role="timer">{quoteRemaining}{t('초', ' sec')}</dd></div></dl><p className="global-usd-note">{t('입금액은 USD 0.01달러, KRW 1원 단위로 내림 처리해요. 환율 유효시간이 지나면 다시 확인해 주세요.', 'The credited amount is rounded down to USD 0.01 or KRW 1. Request a new quote after the rate expires.')}</p></>}
      {view === 'confirm' && <><h1 ref={heading} tabIndex={-1}>{t('달러를 이체할까요?', 'Send your USD?')}</h1><div className="global-usd-conversion"><strong>{money(amount,'USD')}</strong><span aria-hidden="true">↓</span><p>{formatTransferAccount(recipient)}</p></div><dl><div><dt>{t('받는 계좌', 'To account')}</dt><dd>WON Banking · USD</dd></div><div><dt>{t('수수료', 'Fee')}</dt><dd>{t('없음', 'None')}</dd></div></dl></>}
      {view === 'pending' && <><h1 ref={heading} tabIndex={-1}>{t('이전 거래 결과를 확인해 주세요', 'Check your previous transaction')}</h1><p>{t('동일한 요청을 유지하고 있어요. 결과가 확인되기 전에는 새 거래를 만들지 않아요.', 'Your original request is preserved. Resolve its result before starting another transaction.')}</p></>}
      {view === 'result' && result && <><div className="global-usd-success" aria-hidden="true">✓</div><h1 ref={heading} tabIndex={-1}>{'accountRef' in result ? t('USD 계좌를 개설했어요', 'Your USD account is open') : result.kind === 'EXCHANGE' ? t('환전을 완료했어요', 'Exchange completed') : t('달러를 이체했어요', 'USD transfer completed')}</h1>{'accountRef' in result ? <><p>{result.maskedAccountNumber}</p><button type="button" className="global-usd-secondary" onClick={() => void revealNumber()}>{t('계좌번호 보기', 'View account number')}</button>{number && <p className="global-usd-number">{formatTransferAccount(number)}</p>}</> : <dl><div><dt>{t('출금액', 'Debited')}</dt><dd>{money(result.debitAmount,result.sourceCurrency)}</dd></div><div><dt>{t('입금액', 'Credited')}</dt><dd>{money(result.creditAmount,result.destinationCurrency)}</dd></div><div><dt>{t('받는 계좌', 'To account')}</dt><dd>···· {result.destinationLastFour}</dd></div></dl>}</>}
      {number && <button type="button" className="global-usd-secondary" onClick={() => void copyNumber()}>{t('계좌번호 복사', 'Copy account number')}</button>}
      {copyMessage && <p role="status">{copyMessage}</p>}
      {restored.error && <p role="alert" className="global-usd-error">{t('저장된 USD 요청을 읽지 못했어요. 새 거래 전에 기존 거래 내역을 확인해 주세요.', 'Could not read the saved request. Check previous transactions before starting another.')}</p>}
      {error && <p role="alert" className="global-usd-error">{error}</p>}
      {busy && <p role="status">{t('처리 결과를 확인하고 있어요…', 'Checking the result…')}</p>}
      </>}
    </main>
    {foreign && <footer className="global-usd-footer">
      {view === 'home' && <button type="button" className="global-usd-secondary" disabled={busy} onClick={onClose}>{t('홈으로 돌아가기', 'Back to home')}</button>}
      {view === 'open' && <button type="button" className="global-usd-primary" disabled={locked || !consent || !bank.accountsReady} onClick={() => start('OPEN')}>{t('계좌 개설하기', 'Open account')}</button>}
      {view === 'exchange' && <button type="button" className="global-usd-primary" disabled={locked || !validAmount || !eligibleUsd || !krw || !bank.accountsReady} onClick={() => void requestQuote()}>{t('환율 확인하기', 'Review exchange rate')}</button>}
      {view === 'transfer' && <button type="button" className="global-usd-primary" disabled={locked || !validAmount || recipient.length !== 13 || !eligibleUsd || !bank.accountsReady} onClick={() => setView('confirm')}>{t('다음', 'Continue')}</button>}
      {view === 'quote' && <button type="button" className="global-usd-primary" disabled={locked || !bank.accountsReady} onClick={() => quoteRemaining ? start('EXCHANGE') : go('exchange')}>{quoteRemaining ? t('환전하기', 'Confirm exchange') : t('환율 다시 확인', 'Request new quote')}</button>}
      {view === 'confirm' && <button type="button" className="global-usd-primary" disabled={locked || !validAmount || !bank.accountsReady} onClick={() => start('TRANSFER')}>{t('달러 이체하기', 'Send USD')}</button>}
      {view === 'pending' && operation && <><button type="button" className="global-usd-primary" disabled={busy} onClick={() => void run('lookup', operation)}>{t('결과 다시 확인', 'Check status again')}</button>{canRetry && <button type="button" className="global-usd-secondary" disabled={busy} onClick={() => void run('retry', operation)}>{t('같은 요청으로 다시 시도', 'Retry original request')}</button>}</>}
      {view === 'result' && <button type="button" className="global-usd-primary" disabled={busy} onClick={() => { setView('home'); setAmount(''); setNumber(''); }}>{t('확인', 'Done')}</button>}
      {!['home','pending','result'].includes(view) && <button type="button" className="global-usd-text" disabled={locked} onClick={() => go('home')}>{t('취소', 'Cancel')}</button>}
    </footer>}
  </section>;
}
