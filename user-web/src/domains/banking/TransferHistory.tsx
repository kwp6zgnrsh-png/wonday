import { useCallback, useEffect, useRef, useState } from 'react';
import BankingModal from './BankingModal';
import BankAccountPanelContent from './BankAccountPanelContent';
import TransactionFilters from './TransactionFilters';
import { createInitialConditions, conditionDates, koreanDate } from './transactionConditions';
import { BankingApiError, getBankTransactions } from './api/bankingApi';
import type { BankTransaction } from './api/bankingApi';
import { useBankingSession } from './BankingSessionContext';
import { bankTransactionEvent } from './bankSessionEvents';
import wooriSymbol from '../../shared/assets/woori-financial-symbol.ico';

const typeNames: Record<string, [string, string]> = {
  FX_EXCHANGE: ['환전', 'Currency exchange'], TRANSFER: ['이체', 'Transfer'], SALARY: ['급여', 'Salary'], PREMIUM: ['보험료', 'Premium'],
  CLAIM_PAYOUT: ['보험금', 'Insurance payout'], REWARD: ['리워드', 'Reward'], REFUND: ['환급', 'Refund'],
  ONE_WON_VERIFICATION: ['1원 인증', 'Account verification'], MOCK_FUNDING: ['모의 자금 공급', 'Simulation funding'],
};
type Page = { accountRef: string; entries: readonly BankTransaction[]; cursor: number | null; hasNext: boolean; loading: boolean; error: string };

export default function TransferHistory({ english = false, onClose, notificationTarget, onTransfer, manageAccounts = false }: {
  english?: boolean; onClose: () => void; notificationTarget?: { transactionRef: string; recordedAt: string; accountRef?: string } | null;
  onTransfer?: () => void; manageAccounts?: boolean;
}) {
  const { account, expire, refreshAccounts, accountsReady, accountsRefreshing } = useBankingSession();
  const accountRef = account?.accountRef ?? '';
  const [page, setPage] = useState<Page>({ accountRef: '', entries: [], cursor: null, hasNext: false, loading: false, error: '' });
  const pending = useRef<AbortController | null>(null);
  const generation = useRef(0);
  const [selected, setSelected] = useState<BankTransaction | null>(null);
  const [opener, setOpener] = useState<HTMLElement | null>(null);
  const [totals, setTotals] = useState(false);
  const [search, setSearch] = useState(false);
  const [query, setQuery] = useState('');
  const [searchDraft, setSearchDraft] = useState('');
  const [recent, setRecent] = useState<string[]>([]);
  const [filters, setFilters] = useState(false);
  const linkedTarget = notificationTarget && (!notificationTarget.accountRef || notificationTarget.accountRef === accountRef) ? notificationTarget : null;
  const targetRef = linkedTarget?.transactionRef ?? '';
  const [conditions, setConditions] = useState(() => linkedTarget ? {
    ...createInitialConditions(), period: 'custom',
    start: koreanDate(new Date(linkedTarget.recordedAt)), end: koreanDate(new Date(linkedTarget.recordedAt)),
  } : createInitialConditions());
  const [panel, setPanel] = useState('');
  const text = (ko: string, en: string) => english ? en : ko;
  const money = (amount: number | bigint, currency = account?.currency ?? 'KRW') => {
    const absolute = typeof amount === 'bigint' ? (amount < 0n ? -amount : amount) : Math.abs(amount);
    return `${absolute.toLocaleString(english ? 'en-US' : 'ko-KR')}${currency === 'KRW' && !english ? '원' : ` ${currency}`}`;
  };
  const type = (entry: BankTransaction) => typeNames[entry.transactionType]?.[english ? 1 : 0] ?? entry.transactionType;
  const dateTime = (entry: BankTransaction) => new Intl.DateTimeFormat(english ? 'en-GB' : 'ko-KR', {
    timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
  }).format(new Date(entry.recordedAt));

  const load = useCallback(async (cursor: number | null, refreshBalance = true) => {
    if (!accountRef || (cursor !== null && pending.current && !pending.current.signal.aborted)) return;
    if (cursor === null && refreshBalance) void refreshAccounts();
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    const version = ++generation.current;
    setPage(previous => ({ accountRef, entries: cursor === null ? [] : previous.entries, cursor, hasNext: false, loading: true, error: '' }));
    try {
      let result = await getBankTransactions(accountRef, cursor, controller.signal);
      const entries = [...result.transactions];
      const visited = new Set<number>();
      // 알림의 거래가 첫 페이지에 없거나 기본 조회 기간보다 오래됐어도 해당 거래로 이동한다.
      while (targetRef && cursor === null && !entries.some(entry => entry.transactionRef === targetRef) && result.hasNext) {
        if (controller.signal.aborted) return;
        if (result.nextCursor === null || visited.has(result.nextCursor)) throw new Error('거래내역의 다음 페이지를 확인하지 못했어요.');
        visited.add(result.nextCursor);
        result = await getBankTransactions(accountRef, result.nextCursor, controller.signal);
        entries.push(...result.transactions);
      }
      if (controller.signal.aborted || generation.current !== version) return;
      setPage(previous => ({ accountRef,
        entries: [...new Map([...(cursor === null ? [] : previous.entries), ...entries].map(entry => [entry.entryId, entry])).values()],
        cursor: result.nextCursor, hasNext: result.hasNext, loading: false,
        error: targetRef && cursor === null && !entries.some(entry => entry.transactionRef === targetRef) ? '알림에 연결된 거래를 찾지 못했어요.' : '',
      }));
      if (targetRef && cursor === null) setSelected(entries.find(entry => entry.transactionRef === targetRef) ?? null);
    } catch (error) {
      if (controller.signal.aborted || generation.current !== version) return;
      if (error instanceof BankingApiError && error.status === 401) { expire(); return; }
      setPage(previous => ({ ...previous, loading: false, hasNext: cursor !== null,
        error: error instanceof Error ? error.message : '거래 내역을 불러오지 못했어요.',
      }));
    } finally {
      if (generation.current === version) pending.current = null;
    }
  }, [accountRef, expire, targetRef, refreshAccounts]);
  useEffect(() => {
    let disposed = false;
    queueMicrotask(() => { if (!disposed) void load(null); });
    return () => { disposed = true; pending.current?.abort(); };
  }, [load]);
  useEffect(() => {
    // 계좌 잔액은 Provider가 같은 입출금 이벤트에서 갱신한다.
    const changed = () => { void load(null, false); };
    window.addEventListener(bankTransactionEvent, changed);
    return () => window.removeEventListener(bankTransactionEvent, changed);
  }, [load]);
  useEffect(() => {
    try { localStorage.removeItem('wonday:transaction-searches'); } catch { /* 이전 버전의 공용 검색 이력을 제거한다. */ }
  }, []);

  const rows = page.accountRef === accountRef ? page.entries : [];
  const loading = Boolean(accountRef) && (page.loading || page.accountRef !== accountRef);
  const [start, end] = conditionDates(conditions);
  const visible = rows.filter(entry => {
    const date = koreanDate(new Date(entry.recordedAt));
    return date >= start && date <= end && (conditions.kind !== 'in' || entry.amountSigned > 0) &&
      (conditions.kind !== 'out' || entry.amountSigned < 0) &&
      (!conditions.min || Math.abs(entry.amountSigned) >= Number(conditions.min)) &&
      (!conditions.max || Math.abs(entry.amountSigned) <= Number(conditions.max)) &&
      `${entry.depositorName ?? ''} ${type(entry)} ${entry.transactionRef}`.toLowerCase().includes(query.toLowerCase());
  }).sort((left, right) => (conditions.oldest ? 1 : -1) * (Date.parse(left.recordedAt) - Date.parse(right.recordedAt) || left.entryId - right.entryId));
  const selectedEntry = selected && rows.find(entry => entry.entryId === selected.entryId);
  const accountName = account?.accountType === 'CUSTOMER' ? text('원뱅킹 입출금통장', 'WON deposit account') : text('원뱅킹 계좌', 'WON account');
  const periodLabel = conditions.period === 'month' ? text('이번달', 'This month') : conditions.period === 'custom' ? text('직접 입력', 'Custom') : conditions.period + text('개월', ' months');
  const submitSearch = (value: string) => {
    const term = value.trim(); setQuery(term);
    if (term) setRecent(previous => [term, ...previous.filter(item => item !== term)].slice(0, 5));
    setSearch(false);
  };

  return <div className={`salary-history transaction-history${selectedEntry ? ' is-transfer-detail' : ''}`} lang={english ? 'en' : 'ko'}>
    <header inert={filters || search || !!panel}>
      <button aria-label={text('뒤로', 'Back')} onClick={() => selectedEntry ? setSelected(null) : onClose()}>‹</button>
      <h1>{selectedEntry ? text('이체 상세 내역', 'Transfer Details') : text('거래내역조회', 'Transactions')}</h1>
      {!selectedEntry && <button className="transaction-manage" data-banking-available={manageAccounts || undefined}
        onClick={event => { setOpener(event.currentTarget); setPanel(text('계좌 관리', 'Account management')); }}>{text('관리', 'Manage')}</button>}
    </header>
    <main inert={filters || search || !!panel}>
      {!account ? <p className="transaction-empty">{text('조회할 계좌가 없어요.', 'No account to display.')}</p> : selectedEntry ? <>
        <section className="salary-history-receipt transfer-detail-receipt">
          <div className={`transfer-detail-summary${selectedEntry.amountSigned > 0 ? ' is-income' : ' is-outgoing'}`}>
            <span className="transfer-detail-mark" aria-hidden="true"><svg viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round"><path d="M16 6v20m-8-8 8 8 8-8"/></svg></span>
            <span className="transfer-detail-direction">{selectedEntry.amountSigned > 0 ? text('입금', 'Deposit') : text('출금', 'Withdrawal')}</span>
            <h2>{selectedEntry.depositorName || type(selectedEntry)}</h2>
            <strong>{selectedEntry.amountSigned > 0 ? '+' : '-'}{money(selectedEntry.amountSigned, selectedEntry.currency)}</strong>
            <p>{type(selectedEntry)}</p>
          </div>
          <div className="transfer-detail-account"><span><img src={wooriSymbol} alt="" /></span><div><small>{text('조회 계좌', 'Account')}</small><b>{accountName}</b></div></div>
          <dl className="transfer-detail-facts">{[
            [text('거래 구분', 'Transaction type'), selectedEntry.amountSigned > 0 ? text('입금', 'Deposit') : text('출금', 'Withdrawal')],
            [text('거래 내용', 'Description'), type(selectedEntry)],
            ...(selectedEntry.depositorName ? [[text('입금자명', 'Depositor'), selectedEntry.depositorName]] : []),
            [text('거래 일시', 'Transaction time'), dateTime(selectedEntry)],
          ].map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>
        </section><footer className="transfer-detail-footer"><button className="salary-history-confirm" onClick={() => setSelected(null)}>{text('거래내역으로', 'Back to transactions')}</button></footer>
      </> : <>
        <section className="transaction-account">
          <div className="transaction-account-name"><span className="transaction-logo"><img src={wooriSymbol} alt={text('우리은행', 'Woori Bank')} /></span><div><h2>WON {text('통장', 'Account')}</h2><p>{account.bankCode} · {account.maskedAccountNumber}</p></div></div>
          <div className="transaction-balance" aria-busy={accountsRefreshing}><strong>{accountsRefreshing ? text('조회 중…', 'Refreshing…') : accountsReady ? money(account.balance) : text('조회 불가', 'Unavailable')}</strong><p>{text('계좌 조회 시점의 잔액', 'Balance at account lookup')}</p></div>
          <div className="transaction-actions"><button onClick={() => setPanel(text('모으기', 'Collect'))}>{text('모으기', 'Collect')}</button><button data-banking-available={onTransfer ? true : undefined}
            disabled={!!onTransfer && (account.status !== 'ACTIVE' || account.accountType !== 'CUSTOMER' || account.currency !== 'KRW')}
            onClick={() => onTransfer ? onTransfer() : setPanel(text('이체', 'Transfer'))}>{text('이체', 'Transfer')}</button></div>
        </section>
        <section className="transaction-records">
          <div className="transaction-toolbar"><button className="transaction-search" aria-label={text('거래 내역 검색', 'Search transactions')} aria-expanded={search} onClick={event => { setOpener(event.currentTarget); setSearchDraft(query); setSearch(true); }}><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true"><circle cx="10" cy="10" r="7"/><path d="m15 15 6 6"/></svg></button>
            <button onClick={event => { setOpener(event.currentTarget); setFilters(true); }} aria-expanded={filters}>{periodLabel} · {conditions.kind === 'out' ? text('출금', 'Withdrawals') : conditions.kind === 'in' ? text('입금', 'Deposits') : text('전체', 'All')} · {conditions.oldest ? text('과거순', 'Oldest') : text('최신순', 'Newest')} <svg className="transaction-filter-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" aria-hidden="true"><path d="M3 7h10m6 0h2M3 17h2m6 0h10"/><circle cx="16" cy="7" r="3"/><circle cx="8" cy="17" r="3"/></svg></button></div>
          <div className="transaction-period"><strong>{start.replaceAll('-', '.')} ~ {end.replaceAll('-', '.')}</strong></div>
          <button className="transaction-totals" aria-expanded={totals} onClick={() => setTotals(!totals)}>{text('불러온 내역 합계', 'Loaded transaction totals')}<span>{totals ? '⌃' : '⌄'}</span></button>
          {totals && <div className="transaction-total-detail"><span>{text('입금', 'Deposits')} <b>{money(visible.filter(entry => entry.amountSigned > 0).reduce((sum, entry) => sum + BigInt(entry.amountSigned), 0n))}</b></span><span>{text('출금', 'Withdrawals')} <b>{money(visible.filter(entry => entry.amountSigned < 0).reduce((sum, entry) => sum - BigInt(entry.amountSigned), 0n))}</b></span></div>}
          <div className="transaction-list">{visible.map(entry => <button key={entry.entryId} onClick={() => setSelected(entry)}><small>{dateTime(entry)}</small><div><strong>{entry.depositorName || type(entry)}</strong><b>{entry.amountSigned > 0 ? '+' : '-'}{money(entry.amountSigned, entry.currency)}</b></div><p>{type(entry)}</p></button>)}</div>
          {loading && <p role="status">{text('거래 내역을 불러오는 중이에요.', 'Loading transactions.')}</p>}
          {page.error && <p role="alert">{page.error}</p>}
          {!loading && !page.error && !visible.length && <p className="transaction-empty">{text('불러온 내역 중 조회 조건에 맞는 거래가 없어요.', 'No loaded transactions match these filters.')}</p>}
          {page.hasNext && <button className="salary-history-confirm" disabled={loading} onClick={() => void load(page.cursor)}>{text('거래 내역 더 보기', 'Load more transactions')}</button>}
          {page.error && !page.hasNext && <button onClick={() => void load(null)}>{text('다시 시도', 'Retry')}</button>}
          <p className="transaction-demo">{text('조회 조건과 합계는 불러온 내역에만 적용돼요. 거래별 잔액은 서버에서 제공하지 않아요.', 'Filters and totals apply only to loaded transactions. Per-transaction balances are not provided.')}</p>
        </section>
      </>}
    </main>
    {filters && <TransactionFilters returnFocus={opener} value={conditions} english={english} onClose={() => setFilters(false)} onApply={value => { setConditions(value); setFilters(false); }} />}
    {search && <BankingModal returnFocus={opener} className="transaction-search-page" label={text('거래내역 검색', 'Search transactions')} onClose={() => setSearch(false)}>
      <div className="search-page-heading"><h2>{text('거래내역 검색', 'Search transactions')}</h2><button aria-label={text('검색 닫기', 'Close search')} onClick={() => setSearch(false)}>×</button></div>
      <form onSubmit={event => { event.preventDefault(); submitSearch(searchDraft); }}><button type="submit" aria-label={text('검색 실행', 'Run search')}><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true"><circle cx="10" cy="10" r="7"/><path d="m15 15 6 6"/></svg></button><input aria-label={text('검색어', 'Search term')} placeholder={text('입금자명·거래 유형·참조값 검색', 'Search depositor, type or reference')} value={searchDraft} onChange={event => setSearchDraft(event.target.value)} enterKeyHint="search" /></form>
      <h3>{text('최근 검색어', 'Recent searches')}</h3><div className="transaction-recent">{recent.map(term => <div key={term}><button onClick={() => submitSearch(term)}>{term}</button><button aria-label={term + text(' 검색어 삭제', ' remove search')} onClick={() => setRecent(recent.filter(value => value !== term))}>×</button></div>)}</div>
    </BankingModal>}
    {panel && (manageAccounts && panel === text('계좌 관리', 'Account management') ?
      <div className="transaction-overlay" onClick={() => setPanel('')}><BankingModal className="transaction-account-management" label={panel} returnFocus={opener} onClose={() => setPanel('')}>
        <div className="transaction-account-management-heading"><h2>{panel}</h2><button aria-label={text('계좌 관리 닫기', 'Close account management')} onClick={() => setPanel('')}>×</button></div>
        <BankAccountPanelContent title="계좌 관리" english={english} onClose={() => setPanel('')} />
      </BankingModal></div> :
      <div className="transaction-overlay" onClick={() => setPanel('')}><section role="dialog" aria-modal="true" aria-label={panel} onClick={event => event.stopPropagation()}><h2>{panel}</h2><p>{text('이 기능의 입력 화면은 아직 연결되지 않았어요.', 'The input screen for this feature is not connected yet.')}</p><button onClick={() => setPanel('')}>{text('확인', 'OK')}</button></section></div>)}
  </div>;
}
