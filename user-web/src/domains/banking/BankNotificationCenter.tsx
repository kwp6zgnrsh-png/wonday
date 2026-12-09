import { formatMinorMoney } from './fxModel';
import { useCallback, useEffect, useRef, useState } from 'react';
import { BankingApiError, getBankNotifications, readBankNotification } from './api/bankingApi';
import type { BankNotification } from './api/bankingApi';
import { useBankingSession } from './BankingSessionContext';
import { useBankNotificationCount } from './useBankNotificationCount';
import { bankNotificationEvent, signalBankNotifications } from './bankSessionEvents';
import wonIcon from './assets/won-banking-icon.png';

export default function BankNotificationCenter({ onClose, onTransaction, english = false }: {
  onClose: () => void; onTransaction: (notification: BankNotification) => void; english?: boolean;
}) {
  const bank = useBankingSession();
  const { expire } = bank;
  const allAccounts = [...bank.accounts, ...(bank.usdAccounts ?? [])];
  const { count, error: countError, refresh: refreshCount } = useBankNotificationCount();
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [page, setPage] = useState<{ rows: readonly BankNotification[]; cursor: number | null; hasNext: boolean; loading: boolean; error: string }>({ rows: [], cursor: null, hasNext: false, loading: true, error: '' });
  const [reading, setReading] = useState('');
  const [readError, setReadError] = useState('');
  const pending = useRef<AbortController | null>(null);
  const readPending = useRef<AbortController | null>(null);
  const text = (ko: string, en: string) => english ? en : ko;
  const load = useCallback(async (cursor: number | null) => {
    if (cursor !== null && pending.current) return;
    pending.current?.abort(); const controller = new AbortController(); pending.current = controller;
    setPage(previous => ({ ...previous, rows: cursor === null ? [] : previous.rows, loading: true, error: '' }));
    try {
      const result = await getBankNotifications(cursor, controller.signal, { size: 20, unreadOnly });
      if (controller.signal.aborted) return;
      setPage(previous => ({ rows: [...new Map([...(cursor === null ? [] : previous.rows), ...result.notifications].map(row => [row.notificationRef, row])).values()],
        cursor: result.nextCursor, hasNext: result.hasNext, loading: false, error: '' }));
    } catch (error) {
      if (controller.signal.aborted) return;
      if (error instanceof BankingApiError && error.status === 401) { expire(); return; }
      setPage(previous => ({ ...previous, loading: false, error: error instanceof Error ? error.message : '알림을 불러오지 못했어요.' }));
    } finally { if (pending.current === controller) pending.current = null; }
  }, [unreadOnly, expire]);
  useEffect(() => {
    let disposed = false;
    queueMicrotask(() => { if (!disposed) void load(null); });
    // 목록을 읽는 중에는 새 신호로 클릭 대상을 교체하지 않는다. 복귀 시 최신 목록을 읽는다.
    const changed = () => { if (!readPending.current) void load(null); };
    window.addEventListener(bankNotificationEvent, changed);
    window.addEventListener('focus', changed);
    return () => { disposed = true; pending.current?.abort(); window.removeEventListener(bankNotificationEvent, changed); window.removeEventListener('focus', changed); };
  }, [load]);
  useEffect(() => () => { readPending.current?.abort(); }, []);
  const open = async (row: BankNotification) => {
    if (readPending.current) return;
    if (!allAccounts.some(account => account.accountRef === row.accountRef)) {
      setReadError(text('이 계좌의 정보를 확인하지 못했어요. 홈에서 계좌 정보를 새로고침해 주세요.', 'Refresh your accounts from home before opening this transaction.')); return;
    }
    const controller = new AbortController(); readPending.current = controller; setReading(row.notificationRef); setReadError('');
    try {
      const read = row.readAt ? { readAt: row.readAt } : await readBankNotification(row.notificationRef, controller.signal);
      if (controller.signal.aborted) return;
      setPage(previous => ({ ...previous, rows: previous.rows.map(item => item.notificationRef === row.notificationRef ? { ...item, readAt: read.readAt } : item) }));
      signalBankNotifications();
      if (row.currency === 'KRW') bank.selectAccount(row.accountRef);
      onTransaction({ ...row, readAt: read.readAt });
    } catch (error) {
      if (controller.signal.aborted) return;
      if (error instanceof BankingApiError && error.status === 401) { bank.expire(); return; }
      setReadError(text('읽음 처리를 완료하지 못했어요. 알림을 다시 눌러 주세요.', 'Could not mark this notification read. Please try again.'));
    } finally { if (!controller.signal.aborted) setReading(''); readPending.current = null; }
  };
  return <section className="bank-notification-center" aria-label={text('알림함', 'Notification inbox')}>
    <header><button onClick={onClose} aria-label={text('알림함 닫기', 'Close notifications')}>‹</button><h1>{text('알림', 'Notifications')}</h1>
      <button disabled={page.loading || !!reading} onClick={() => { void load(null); void refreshCount(); }}>{text('새로고침', 'Refresh')}</button></header>
    <div className="bank-notification-summary"><h2>{text('입출금 알림', 'Account activity')}</h2><p>{countError ? text('안 읽은 개수를 확인하지 못했어요.', 'Unread count unavailable.') : count === null ? text('확인 중…', 'Checking…') : text(`안 읽은 알림 ${count}개`, `${count} unread notifications`)}</p></div>
    <div className="bank-notification-filters" role="group" aria-label={text('알림 필터', 'Notification filter')}>
      <button aria-pressed={!unreadOnly} disabled={!!reading} onClick={() => setUnreadOnly(false)}>{text('전체', 'All')}</button>
      <button aria-pressed={unreadOnly} disabled={!!reading} onClick={() => setUnreadOnly(true)}>{text('안 읽음', 'Unread')}</button></div>
    <div className="bank-notification-list" aria-busy={page.loading || !!reading}>
      {page.rows.map(row => <button key={row.notificationRef} className={row.readAt ? 'is-read' : 'is-unread'} disabled={!!reading}
        onClick={() => void open(row)} aria-label={`${row.amountSigned > 0 ? text('입금', 'Deposit') : text('출금', 'Withdrawal')} ${formatMinorMoney(row.amountSigned, row.currency, english)}, ${row.readAt ? text('읽음', 'Read') : text('안 읽음', 'Unread')}`}>
        <img src={wonIcon} alt="" /><div><div className="bank-notification-row-heading"><strong>{row.amountSigned > 0 ? text('입금', 'Deposit') : text('출금', 'Withdrawal')} <b>{formatMinorMoney(row.amountSigned, row.currency, english)}</b></strong>{!row.readAt && <i aria-label={text('안 읽음', 'Unread')} />}</div>
          <p>{allAccounts.find(account => account.accountRef === row.accountRef)?.maskedAccountNumber ?? text('원뱅킹 계좌', 'WON account')}</p>
          <time dateTime={row.recordedAt}>{new Intl.DateTimeFormat(english ? 'en-GB' : 'ko-KR', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(new Date(row.recordedAt))}</time>
          {reading === row.notificationRef && <small>{text('거래내역으로 이동 중…', 'Opening transaction…')}</small>}</div><span aria-hidden="true">›</span>
      </button>)}
      {page.loading && <p role="status">{text('알림을 불러오는 중이에요.', 'Loading notifications.')}</p>}
      {page.error && <div role="alert"><p>{page.error}</p><button onClick={() => void load(page.rows.length ? page.cursor : null)}>{text('다시 시도', 'Retry')}</button></div>}
      {readError && <p role="alert">{readError}</p>}
      {!page.loading && !page.error && !page.rows.length && <div className="bank-notification-empty"><img src={wonIcon} alt="" /><h3>{unreadOnly ? text('모든 알림을 읽었어요', 'You are all caught up') : text('아직 알림이 없어요', 'No notifications yet')}</h3><p>{text('입출금이 발생하면 여기에서 확인할 수 있어요.', 'Account activity will appear here.')}</p></div>}
      {page.hasNext && !page.error && <button className="bank-notification-more" disabled={page.loading || !!reading} onClick={() => void load(page.cursor)}>{text('알림 더보기', 'Load more notifications')}</button>}
    </div>
  </section>;
}
