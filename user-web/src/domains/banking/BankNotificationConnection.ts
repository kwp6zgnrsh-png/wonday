import { BankingApiError, getBankAccounts, getBankCustomer, getBankNotifications, getBankTransactions } from './api/bankingApi';
import type { BankNotification } from './api/bankingApi';
import { signalBankNotifications, signalBankTransactions } from './bankSessionEvents';

export type DepositBanner = Readonly<{
  notification: BankNotification; maskedAccountNumber: string | null; depositorName: string | null;
}>;
const defaults = {
  customer: getBankCustomer, accounts: getBankAccounts, notifications: getBankNotifications,
  transactions: getBankTransactions,
  stream: () => new EventSource('/api/wonbank/notifications/stream'),
};
type Dependencies = typeof defaults;

// App 수명에 연결한다. 은행 화면의 언마운트는 이 연결을 닫지 않는다.
export class BankNotificationConnection {
  private controller = new AbortController();
  private stream: EventSource | null = null;
  private customerRef = '';
  private seen = new Set<string>();
  private stopped = false;
  private disposed = false;
  private checking = false;
  private checkAgain = false;
  private syncing = false;
  private syncAgain = false;
  private retry: ReturnType<typeof setTimeout> | undefined;
  private failures = 0;
  private queue: DepositBanner[] = [];
  private timers = new Set<ReturnType<typeof setTimeout>>();
  private showing = false;

  private readonly show: (banner: DepositBanner | null, closing: boolean) => void;
  private readonly api: Dependencies;
  constructor(show: (banner: DepositBanner | null, closing: boolean) => void, api: Dependencies = defaults) {
    this.show = show; this.api = api;
  }

  check = () => {
    if (this.disposed || this.stopped) return;
    if (this.checking) { this.checkAgain = true; return; }
    this.checking = true;
    const signal = this.controller.signal;
    void this.connect(signal).catch(error => this.failed(error, signal)).finally(() => {
      this.checking = false;
      if (this.checkAgain) { this.checkAgain = false; this.check(); }
    });
  };

  resume = () => { this.stopped = false; this.check(); };
  stop = () => {
    this.stopped = true;
    this.reset();
  };
  dispose = () => { this.disposed = true; this.stop(); };

  private reset() {
    this.controller.abort();
    this.controller = new AbortController();
    this.stream?.close(); this.stream = null;
    clearTimeout(this.retry); this.retry = undefined;
    this.customerRef = ''; this.seen.clear(); this.queue = [];
    this.timers.forEach(clearTimeout); this.timers.clear(); this.showing = false;
    this.show(null, false);
  }

  private async connect(signal: AbortSignal) {
    const customer = await this.api.customer(signal);
    if (signal.aborted || this.disposed || this.stopped) return;
    if (this.customerRef && this.customerRef !== customer.customerRef) {
      this.reset(); this.checkAgain = true; return;
    }
    if (!this.customerRef) {
      // 접속 전의 오래된 알림을 새 입금처럼 띄우지 않는다.
      const page = await this.api.notifications(null, signal);
      if (signal.aborted) return;
      this.customerRef = customer.customerRef;
      page.notifications.forEach(row => this.seen.add(row.notificationRef));
    }
    if (!this.stream) {
      const stream = this.api.stream();
      this.stream = stream;
      stream.addEventListener('ready', () => {
        if (this.stream !== stream) return;
        this.failures = 0; this.sync();
      });
      stream.addEventListener('notification', event => {
        if (this.stream !== stream) return;
        try {
          const value: unknown = JSON.parse((event as MessageEvent).data);
          if (typeof value === 'object' && value !== null && 'notificationRef' in value &&
            typeof value.notificationRef === 'string' &&
            /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(value.notificationRef)) this.sync();
        } catch { /* 잘못된 이벤트로 화면에 임의 내용을 표시하지 않는다. */ }
      });
      stream.onerror = () => {
        if (this.stream !== stream) return;
        stream.close(); this.stream = null; this.schedule();
      };
    } else this.sync();
  }

  private schedule() {
    if (this.retry || this.stopped || this.disposed) return;
    this.retry = setTimeout(() => {
      this.retry = undefined; this.check();
    }, Math.min(30_000, 3_000 * 2 ** Math.min(this.failures++, 4)));
  }
  private failed(error: unknown, signal: AbortSignal) {
    if (signal.aborted || this.disposed || this.stopped) return;
    if (error instanceof BankingApiError && (error.status === 401 || error.status === 403)) {
      this.reset(); return;
    }
    this.schedule();
  }

  private sync() {
    if (!this.stream || this.stopped || this.disposed) return;
    if (this.syncing) { this.syncAgain = true; return; }
    this.syncing = true;
    const signal = this.controller.signal;
    void this.readFresh(signal).catch(error => this.failed(error, signal)).finally(() => {
      this.syncing = false;
      if (this.syncAgain) { this.syncAgain = false; this.sync(); }
    });
  }

  private async readFresh(signal: AbortSignal) {
    // 다른 탭에서 고객이 바뀐 경우에도 이전 고객의 대기 알림을 표시하지 않는다.
    const customer = await this.api.customer(signal);
    if (signal.aborted) return;
    if (customer.customerRef !== this.customerRef) { this.reset(); this.check(); return; }
    const fresh: BankNotification[] = [];
    let cursor: number | null = null;
    const cursors = new Set<number>();
    do {
      const page = await this.api.notifications(cursor, signal);
      if (signal.aborted) return;
      let foundKnown = false;
      for (const row of page.notifications) {
        if (this.seen.has(row.notificationRef)) foundKnown = true;
        else if (!fresh.some(other => other.notificationRef === row.notificationRef)) fresh.push(row);
      }
      if (foundKnown || !page.hasNext) break;
      if (page.nextCursor === null || cursors.has(page.nextCursor)) throw new Error('알림 커서가 반복되었습니다.');
      cursors.add(page.nextCursor); cursor = page.nextCursor;
    } while (!signal.aborted);
    if (!fresh.length || signal.aborted) return;
    const accounts = await this.api.accounts(signal);
    if (signal.aborted) return;
    const entries = new Map<string, Awaited<ReturnType<Dependencies['transactions']>>['transactions']>();
    for (const row of fresh.reverse().sort((a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt))) {
      const account = accounts.find(account => account.accountRef === row.accountRef);
      if (!account) continue;
      if (!entries.has(row.accountRef)) {
        try {
          entries.set(row.accountRef, (await this.api.transactions(row.accountRef, null, signal)).transactions);
        } catch (error) {
          if (error instanceof BankingApiError && (error.status === 401 || error.status === 403)) throw error;
          entries.set(row.accountRef, []);
        }
      }
      if (signal.aborted) return;
      const entry = entries.get(row.accountRef)?.find(entry => entry.transactionRef === row.transactionRef &&
        entry.amountSigned === row.amountSigned && entry.currency === row.currency);
      this.seen.add(row.notificationRef);
      this.queue.push({ notification: row, maskedAccountNumber: account.maskedAccountNumber,
        depositorName: entry?.depositorName ?? null });
    }
    this.next();
    signalBankTransactions();
    signalBankNotifications();
  }

  private later(fn: () => void, delay: number) {
    const timer = setTimeout(() => { this.timers.delete(timer); fn(); }, delay);
    this.timers.add(timer);
  }
  private next() {
    if (this.showing || this.stopped || this.disposed) return;
    const banner = this.queue.shift();
    if (!banner) return;
    this.showing = true;
    this.later(() => {
      this.show(banner, false);
      this.later(() => {
        this.show(banner, true);
        this.later(() => { this.show(null, false); this.showing = false; this.next(); }, 350);
      }, 3_000);
    }, 1_000);
  }
}
