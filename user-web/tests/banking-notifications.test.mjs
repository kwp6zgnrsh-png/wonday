import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { readFile } from 'node:fs/promises';
import { installDom, flush, viteServer, json, deferred } from './farm-login-support.mjs';
import { installBankingFetch, BANK_CUSTOMER, BANK_ACCOUNT, BANK_TRANSACTIONS } from './banking-api-support.mjs';
installDom();
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/banking/api/bankingApi.ts');
const { BankNotificationConnection } = await vite.ssrLoadModule('/src/domains/banking/BankNotificationConnection.ts');
const { BankTransactionBanner } = await vite.ssrLoadModule('/src/domains/banking/BankTransactionNotification.tsx');
const React = await import('react'); const { renderToStaticMarkup } = await import('react-dom/server');
const row = (n = 1, amount = 1) => ({ notificationRef: `51000000-0000-4000-8000-${String(n).padStart(12, '0')}`, accountRef: BANK_ACCOUNT.accountRef,
  transactionRef: BANK_TRANSACTIONS[0].transactionRef, transactionType: 'ONE_WON_VERIFICATION', amountSigned: amount, currency: 'KRW', recordedAt: '2026-12-08T12:00:00+09:00', createdAt: '2026-12-08T12:00:00+09:00', readAt: null });
const page = rows => ({ notifications: rows, nextCursor: null, hasNext: false });
class Stream extends window.EventTarget {
  onerror = null; closed = false;
  close() { this.closed = true; }
  send(name, data = {}) { this.dispatchEvent(new window.MessageEvent(name, { data: JSON.stringify(data) })); }
  fail() { this.onerror?.(); }
}
function fixture(t, overrides = {}) {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  let rows = [row(1)], customer = BANK_CUSTOMER;
  const visible = [], streams = [], calls = [];
  const deps = {
    customer: async () => { if (!customer) throw new api.BankingApiError('login', 401); return customer; },
    notifications: async cursor => { calls.push(cursor); return page(rows); },
    accounts: async () => [BANK_ACCOUNT],
    transactions: async () => ({ transactions: BANK_TRANSACTIONS, nextCursor: null, hasNext: false }),
    stream: () => { const s = new Stream(); streams.push(s); return s; }, ...overrides,
  };
  const connection = new BankNotificationConnection((banner, closing) => visible.push({ banner, closing }), deps);
  t.after(() => connection.dispose());
  return { connection, visible, streams, calls, rows: value => { rows = value; }, customer: value => { customer = value; },
    async tick(ms) { t.mock.timers.tick(ms); await flush(10); },
    async start() { connection.check(); await flush(10); streams.at(-1)?.send('ready'); await flush(10); },
    async signal() { streams.at(-1).send('notification', { notificationRef: rows[0].notificationRef }); await flush(10); } };
}

test('알림 API는 세션 쿠키·no-store로 호출하고 커서와 응답 형식을 검증한다', async () => {
  const mock = installBankingFetch();
  mock.api.on('GET', '/api/wonbank/notifications?size=100', json(200, page([row()])));
  assert.equal((await api.getBankNotifications()).notifications[0].amountSigned, 1);
  assert.equal(mock.api.calls[0].init.credentials, 'same-origin');
  assert.equal(mock.api.calls[0].init.cache, 'no-store');
  await assert.rejects(api.getBankNotifications(-1));
  mock.api.on('GET', '/api/wonbank/notifications?size=100', json(200, page([{ ...row(), amountSigned: 1.5 }])));
  await assert.rejects(api.getBankNotifications());
  mock.api.on('GET', '/api/wonbank/notifications?size=100', json(200, { ...page([row()]), hasNext: true }));
  await assert.rejects(api.getBankNotifications());
});
test('로그인 전에는 SSE를 열지 않고 기존 알림은 새 알림으로 띄우지 않는다', async t => {
  const f = fixture(t); f.customer(null); await f.start(); assert.equal(f.streams.length, 0);
  f.customer(BANK_CUSTOMER); f.connection.resume(); await flush(10); f.streams[0].send('ready'); await flush(10);
  await f.tick(5000); assert.equal(f.visible.filter(v => v.banner).length, 0);
});
test('1원 입금은 1초 뒤 실제 입금자명으로 표시하고 3초 뒤 위로 퇴장하며 중복 신호를 무시한다', async t => {
  const f = fixture(t); await f.start(); f.rows([row(2), row(1)]); await f.signal(); await f.signal();
  await f.tick(999); assert.equal(f.visible.length, 0);
  await f.tick(1); assert.equal(f.visible.at(-1).banner.depositorName, '원데이1234'); assert.equal(f.visible.at(-1).closing, false);
  await f.tick(2999); assert.equal(f.visible.at(-1).closing, false);
  await f.tick(1); assert.equal(f.visible.at(-1).closing, true);
  await f.tick(350); assert.equal(f.visible.at(-1).banner, null);
  await f.tick(5000); assert.equal(f.visible.filter(v => v.banner && !v.closing).length, 1);
});
test('여러 입출금 신호는 한 번씩 시간순으로 표시한다', async t => {
  const f = fixture(t); await f.start(); f.rows([row(3, -25000), row(2, 1), row(1)]); await f.signal();
  await f.tick(1000); assert.equal(f.visible.at(-1).banner.notification.notificationRef, row(2).notificationRef);
  await f.tick(3000); await f.tick(350); await f.tick(1000);
  assert.equal(f.visible.at(-1).banner.notification.notificationRef, row(3).notificationRef);
});
test('세션 종료는 배너·대기열·SSE를 즉시 지우고 포커스만으로 재개하지 않는다', async t => {
  const f = fixture(t); await f.start(); f.rows([row(2), row(1)]); await f.signal();
  f.connection.stop(); assert.equal(f.streams[0].closed, true);
  f.connection.check(); await f.tick(10000);
  assert.equal(f.visible.filter(v => v.banner).length, 0); assert.equal(f.streams.length, 1);
});
test('재연결 ready에서 누락된 알림을 조회하고 성공한 알림을 다시 표시하지 않는다', async t => {
  const f = fixture(t); await f.start(); f.streams[0].fail(); f.rows([row(2), row(1)]);
  await f.tick(3000); assert.equal(f.streams.length, 2); assert.equal(f.streams[0].closed, true);
  f.streams[1].send('ready'); await flush(10); await f.tick(1000);
  assert.equal(f.visible.at(-1).banner.notification.notificationRef, row(2).notificationRef);
  f.streams[1].send('ready'); await flush(10); await f.tick(3000); await f.tick(350); await f.tick(5000);
  assert.equal(f.visible.filter(v => v.banner && !v.closing).length, 1);
});
test('알림 조회가 늦게 끝나도 로그아웃 후 표시하지 않는다', async t => {
  const wait = deferred(); let count = 0;
  const f = fixture(t, { notifications: async () => ++count <= 2 ? page([row(1)]) : wait.promise });
  await f.start(); f.streams[0].send('notification', { notificationRef: row(2).notificationRef }); await flush(10);
  f.connection.stop(); wait.resolve(page([row(2), row(1)])); await flush(10); await f.tick(10000);
  assert.equal(f.visible.filter(v => v.banner).length, 0);
});
test('고객이 바뀌면 이전 고객의 대기 알림을 지우고 새 고객 기준선을 만든다', async t => {
  const f = fixture(t); await f.start(); f.rows([row(2), row(1)]); await f.signal();
  f.customer({ ...BANK_CUSTOMER, customerRef: '10000000-0000-4000-8000-000000000002' });
  f.connection.check(); await flush(20); await f.tick(5000);
  assert.equal(f.streams[0].closed, true); assert.equal(f.visible.filter(v => v.banner).length, 0);
});
test('거래내역 조회 장애여도 입출금 금액은 표시하되 입금자명을 만들지 않는다', async t => {
  const f = fixture(t, { transactions: async () => { throw new Error('unavailable'); } });
  await f.start(); f.rows([row(2), row(1)]); await f.signal(); await f.tick(1000);
  assert.equal(f.visible.at(-1).banner.depositorName, null); assert.equal(f.visible.at(-1).banner.notification.amountSigned, 1);
});
test('배너는 WON 아이콘·입출금·마스킹 계좌·한국 시각을 사용하고 현재 잔액을 거래 잔액으로 만들지 않는다', () => {
  const html = renderToStaticMarkup(React.createElement(BankTransactionBanner, { closing: false,
    banner: { notification: row(1, -25000), maskedAccountNumber: BANK_ACCOUNT.maskedAccountNumber, depositorName: null } }));
  assert.match(html, /won-banking-icon/); assert.match(html, /우리WON뱅킹 입출금알림/);
  assert.match(html, /출금/); assert.match(html, /25,000/); assert.match(html, /12:00/); assert.doesNotMatch(html, /잔액|97,531/);
});
test('공통 App에 알림이 한 번 마운트되어 농업·보험·은행 화면 분기 밖에 있다', async () => {
  const app = await readFile(new URL('../src/app/App.tsx', import.meta.url), 'utf8');
  assert.equal(app.split('<BankTransactionNotification />').length - 1, 1);
  assert.ok(app.indexOf('<BankTransactionNotification />') < app.indexOf('{app === "banking" || app === "global" ? <WooriBankingApp'));
});
