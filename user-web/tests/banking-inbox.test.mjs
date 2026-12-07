import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, flush, click, viteServer, json, deferred } from './farm-login-support.mjs';
import { installBankingFetch, BANK_ACCOUNT, BANK_TRANSACTIONS } from './banking-api-support.mjs';
installDom(); window.matchMedia = () => ({ matches: true, addEventListener() {}, removeEventListener() {} });
globalThis.IntersectionObserver = class { observe() {} disconnect() {} };
const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/banking/api/bankingApi.ts');
const { default: Screen } = await vite.ssrLoadModule('/src/domains/banking/BankingScreen.tsx');
const { signalBankNotifications } = await vite.ssrLoadModule('/src/domains/banking/bankSessionEvents.ts');
const ref = n => `61000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const row = (n = 1, extra = {}) => ({ notificationRef: ref(n), accountRef: BANK_ACCOUNT.accountRef, transactionRef: BANK_TRANSACTIONS[0].transactionRef,
  transactionType: 'ONE_WON_VERIFICATION', amountSigned: 1, currency: 'KRW', recordedAt: BANK_TRANSACTIONS[0].recordedAt, createdAt: BANK_TRANSACTIONS[0].recordedAt, readAt: null, ...extra });
const first = '/api/wonbank/notifications?size=20';
const page = (rows, cursor = null) => ({ notifications: rows, nextCursor: cursor, hasNext: cursor !== null });
const press = async b => { assert.ok(b, '누를 버튼'); await React.act(async () => { click(b); await flush(20); }); };
const button = (v, name) => [...v.shadow.querySelectorAll('button')].find(b => b.textContent === name || b.getAttribute('aria-label') === name);
async function mount({ rows = [row()], global = false, more = null, accounts = [BANK_ACCOUNT] } = {}) {
  const mock = installBankingFetch(); mock.setAccounts(accounts); let items = rows;
  mock.api.always('GET', '/api/wonbank/notifications/unread-count', () => json(200, { unreadCount: items.filter(row => !row.readAt).length }));
  mock.api.always('GET', first, () => json(200, page(items, more)));
  mock.api.always('GET', first + '&unreadOnly=true', () => json(200, page(items.filter(row => !row.readAt))));
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Screen, { global, initialHoney: false })); await flush(25); });
  return { ...mock, get shadow() { return host.firstElementChild.shadowRoot; }, items: () => items, setItems(value) { items = value; },
    async inbox() { await press(this.shadow.querySelector('.bank-notification-bell')); },
    async close() { await React.act(async () => { root.unmount(); await flush(); }); host.remove(); } };
}
test('개수는 안전한 정수이며 읽음 API는 CSRF를 보내고 서버 시각·요청 참조값을 검증한다', async () => {
  const mock = installBankingFetch(); mock.api.on('GET', '/api/wonbank/notifications/unread-count', json(200, { unreadCount: -1 }));
  await assert.rejects(api.getBankNotificationUnreadCount());
  mock.api.on('POST', `/api/wonbank/notifications/${ref(1)}/read`, json(200, { notificationRef: ref(1), readAt: '2026-12-08T12:00:00+09:00' }));
  const read = await api.readBankNotification(ref(1)); assert.equal(read.notificationRef, ref(1));
  const call = mock.api.calls.find(c => c.method === 'POST'); assert.equal(call.init.headers['X-CSRF-TOKEN'], 'banking-csrf-test'); assert.equal(call.init.body, undefined);
  mock.api.on('POST', `/api/wonbank/notifications/${ref(1)}/read`, json(200, { notificationRef: ref(2), readAt: '2026-12-08T12:00:00+09:00' }));
  await assert.rejects(api.readBankNotification(ref(1)));
});
test('종의 개수와 알림 목록·읽음 구분을 서버에서 가져오고 더보기는 중복을 제거한다', async () => {
  const v = await mount({ rows: [row(2), row(1, { readAt: '2026-12-08T12:00:00+09:00' })], more: 20 });
  v.api.always('GET', first + '&cursor=20', () => json(200, page([row(1), row(3)])));
  try {
    assert.equal(v.shadow.querySelector('.bank-notification-badge').textContent, '1'); await v.inbox();
    assert.equal(v.shadow.querySelectorAll('.bank-notification-list > button.is-unread').length, 1);
    assert.equal(v.shadow.querySelectorAll('.bank-notification-list > button.is-read').length, 1);
    await press(button(v, '알림 더보기')); assert.equal(v.shadow.querySelectorAll('.bank-notification-list > button.is-unread,.bank-notification-list > button.is-read').length, 3);
    assert.equal(button(v, '알림 더보기'), undefined); assert.deepEqual(v.api.unexpected, []);
  } finally { await v.close(); }
});
test('안 읽음 필터를 서버에 보내고 빈 목록과 조회 실패를 구분한다', async () => {
  const v = await mount({ rows: [row(1, { readAt: '2026-12-08T12:00:00+09:00' })] });
  try {
    await v.inbox(); await press(button(v, '안 읽음')); assert.match(v.shadow.textContent, /모든 알림을 읽었어요/);
    v.api.on('GET', first + '&unreadOnly=true', json(503, {})); await press(button(v, '새로고침'));
    assert.ok(v.shadow.querySelector('[role=alert]')); assert.equal(v.shadow.querySelector('.bank-notification-empty'), null);
    await press(button(v, '다시 시도')); assert.match(v.shadow.textContent, /모든 알림을 읽었어요/);
  } finally { await v.close(); }
});
test('읽음 성공 후 다른 계좌의 오래된 거래를 다음 페이지에서 찾아 이동하고 개수를 갱신한다', async () => {
  const account = { ...BANK_ACCOUNT, accountRef: '20000000-0000-4000-8000-000000000002', maskedAccountNumber: '****-***-**9876' };
  const note = row(1, { accountRef: account.accountRef, recordedAt: '2025-01-01T09:00:00+09:00' });
  const v = await mount({ rows: [note], accounts: [BANK_ACCOUNT, account] });
  const readAt = '2026-12-08T12:00:00+09:00';
  v.api.always('POST', `/api/wonbank/notifications/${ref(1)}/read`, () => { v.setItems([{ ...note, readAt }]); return json(200, { notificationRef: ref(1), readAt }); });
  v.api.always('GET', `/api/wonbank/accounts/${account.accountRef}/transactions?size=20`, () => json(200, { transactions: [BANK_TRANSACTIONS[1]], hasNext: true, nextCursor: 20 }));
  v.api.always('GET', `/api/wonbank/accounts/${account.accountRef}/transactions?size=20&cursor=20`, () => json(200, { transactions: [{ ...BANK_TRANSACTIONS[0], recordedAt: note.recordedAt }], hasNext: false, nextCursor: null }));
  try {
    await v.inbox(); await press(v.shadow.querySelector('.bank-notification-list > button'));
    assert.match(v.shadow.querySelector('.salary-history-receipt').textContent, /원뱅킹 입출금통장/); assert.match(v.shadow.textContent, /2025/);
    assert.ok(v.api.calls.some(call => call.url.includes(account.accountRef + '/transactions')));
    assert.doesNotMatch(v.shadow.querySelector('.salary-history-receipt').textContent, /9876|거래 참조값|30000000/);
    assert.equal(v.api.calls.filter(c => c.method === 'POST').length, 1);
    await press(button(v, '뒤로')); await press(button(v, '뒤로')); assert.ok(v.shadow.querySelector('.bank-notification-center'));
    assert.match(v.shadow.querySelector('.bank-notification-summary').textContent, /안 읽은 알림 0개/);
    await press(button(v, '알림함 닫기')); assert.equal(v.shadow.querySelector('.bank-notification-badge'), null);
    assert.deepEqual(v.api.unexpected, []);
  } finally { await v.close(); }
});
test('이미 읽은 알림은 추가 읽음 POST 없이 실제 거래내역으로 이동한다', async () => {
  const v = await mount({ rows: [row(1, { readAt: '2026-12-08T12:00:00+09:00' })] });
  try { await v.inbox(); await press(v.shadow.querySelector('.bank-notification-list > button')); assert.ok(v.shadow.querySelector('.salary-history-receipt')); assert.equal(v.api.calls.some(c => c.method === 'POST'), false); }
  finally { await v.close(); }
});
test('읽음 처리 실패는 목록과 안 읽음 상태를 보존하고 재시도할 수 있다', async () => {
  const v = await mount(); v.api.on('POST', `/api/wonbank/notifications/${ref(1)}/read`, json(503, {}));
  try { await v.inbox(); await press(v.shadow.querySelector('.bank-notification-list > button')); assert.ok(v.shadow.querySelector('[role=alert]')); assert.ok(v.shadow.querySelector('button.is-unread')); assert.equal(v.shadow.querySelector('.salary-history-receipt'), null); }
  finally { await v.close(); }
});
test('새 SSE 알림 신호는 종 개수를 갱신하고 개수 오류를 0으로 표시하지 않는다', async () => {
  const v = await mount();
  try {
    v.setItems([row(1), row(2)]); await React.act(async () => { signalBankNotifications(); await flush(20); });
    assert.equal(v.shadow.querySelector('.bank-notification-badge').textContent, '2');
    v.api.on('GET', '/api/wonbank/notifications/unread-count', json(503, {})); await React.act(async () => { signalBankNotifications(); await flush(20); });
    assert.ok(v.shadow.querySelector('.bank-notification-count-error')); assert.equal(v.shadow.querySelector('.bank-notification-badge'), null);
  } finally { await v.close(); }
});
test('읽음 요청 도중 이탈하면 중단하고 늦은 성공으로 거래내역을 열지 않는다', async () => {
  const v = await mount(); const wait = deferred(); v.api.on('POST', `/api/wonbank/notifications/${ref(1)}/read`, () => wait.promise);
  try {
    await v.inbox(); await press(v.shadow.querySelector('.bank-notification-list > button'));
    const sent = v.api.calls.find(c => c.method === 'POST'); await press(button(v, '알림함 닫기')); assert.equal(sent.signal.aborted, true);
    await React.act(async () => { wait.resolve(json(200, { notificationRef: ref(1), readAt: '2026-12-08T12:00:00+09:00' })); await flush(15); });
    assert.ok(v.shadow.querySelector('.won-reference-home')); assert.equal(v.shadow.querySelector('.salary-history-receipt'), null);
  } finally { await v.close(); }
});
test('글로벌 홈의 종도 같은 알림함으로 이동한다', async () => {
  const v = await mount({ global: true });
  try { assert.match(v.shadow.querySelector('.bank-notification-bell').getAttribute('aria-label'), /Notifications/); await v.inbox(); assert.ok(v.shadow.querySelector('[aria-label="Notification inbox"]')); }
  finally { await v.close(); }
});
