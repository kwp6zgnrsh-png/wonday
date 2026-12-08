import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, installFetch, flush, click, viteServer, json, WORKER, EMPLOYER, deferred } from './farm-login-support.mjs';
import { installApplyTimers } from './farm-apply-support.mjs';
installDom(); const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const { getFarmSalaryPayment } = await vite.ssrLoadModule('/src/domains/farm/api/farmSalaryPaymentApi.ts');
const { default: Panel } = await vite.ssrLoadModule('/src/domains/farm/components/FarmSalaryPaymentPanel.tsx');
const url = '/api/farm/work-assignments/701/salary-payment';
const payment = (status = 'READY', extra = {}) => ({ paymentId: 1, workAssignmentId: 701, amount: 120000, currency: 'KRW', status,
  workCompletedAt: '2026-12-08T17:00:00+09:00', requestedAt: status === 'READY' ? null : '2026-12-08T17:00:01+09:00',
  paidAt: status === 'PAID' ? '2026-12-08T17:00:02+09:00' : null, ...extra });
function fixture(member = WORKER) { const fx = installFetch(); fx.always('GET', '/api/farm/auth/me', () => json(200, member)); return fx; }
const settle = async () => React.act(async () => { await flush(25); });
async function mount(member = WORKER) {
  const host = document.createElement('div'); document.body.append(host); const root = createRoot(host);
  await React.act(async () => { root.render(React.createElement(Panel, { memberId: member.id, role: member.role, assignmentId: 701, onCheckSession() {} })); await flush(25); });
  return { host, async close() { await React.act(async () => root.unmount()); host.remove(); } };
}
for (const member of [WORKER, EMPLOYER]) test(member.role + ': 본인 근무의 실제 지급 금액·완료 시각을 GET으로 조회한다', async () => {
  const fx = fixture(member); fx.on('GET', url, json(200, { ...payment('PAID'), transactionRef: 'never-display' }));
  const result = await getFarmSalaryPayment(member.id, member.role, 701);
  assert.equal(result.amount, 120000); assert.equal(result.status, 'PAID'); assert.equal('transactionRef' in result, false);
  assert.equal(fx.calls.every(c => c.method === 'GET'), true);
});
test('다른 근무·허위 완료·잘못된 금액과 상태·변경된 회원은 성공으로 표시하지 않는다', async () => {
  for (const extra of [{ workAssignmentId: 702 }, { amount: 0 }, { currency: 'USD' }, { status: 'FAILED' }, { status: 'PAID', paidAt: null }, { workCompletedAt: '2026-12-08T17:00:00' }]) {
    const fx = fixture(); fx.on('GET', url, json(200, payment('READY', extra)));
    await assert.rejects(getFarmSalaryPayment(WORKER.id, 'WORKER', 701));
  }
  const fx = fixture(EMPLOYER); fx.on('GET', url, json(200, payment('PAID')));
  await assert.rejects(getFarmSalaryPayment(WORKER.id, 'WORKER', 701), e => e.status === 401);
});
test('READY → CONFIRMING → PAID를 조회로 갱신하고 완료 후 자동 조회를 멈춘다', async () => {
  const fx = fixture(); const clock = installApplyTimers([10000, 15000]); let status = 'READY';
  fx.always('GET', url, () => json(200, payment(status))); const view = await mount();
  try {
    assert.match(view.host.textContent, /지급 준비 중/); assert.match(view.host.textContent, /120,000원/);
    status = 'CONFIRMING'; await React.act(async () => { clock.fire(10000); await flush(25); }); assert.match(view.host.textContent, /지급 결과 확인 중/);
    status = 'PAID'; await React.act(async () => { clock.fire(10000); await flush(25); }); assert.match(view.host.textContent, /지급 완료/);
    assert.equal(clock.delays().includes(10000), false); assert.equal(fx.calls.every(c => c.method === 'GET'), true);
    assert.doesNotMatch(view.host.textContent, /701|transactionRef/);
  } finally { await view.close(); clock.restore(); }
});
test('404는 지급 완료로 취급하지 않으며 명시적 재조회로 복구한다', async () => {
  const fx = fixture(); fx.on('GET', url, json(404, {})); fx.always('GET', url, () => json(200, payment('PAID'))); const view = await mount();
  try {
    assert.match(view.host.querySelector('[role=alert]').textContent, /아직 조회 가능한 급여 지급 내역이 없어요/);
    await React.act(async () => { click([...view.host.querySelectorAll('button')].find(b => b.textContent === '다시 조회')); await flush(25); });
    assert.match(view.host.textContent, /120,000원/); assert.equal(fx.calls.some(c => c.method === 'POST'), false);
  } finally { await view.close(); }
});
test('화면을 떠나면 급여 자료와 진행 요청을 가리고 포커스 복귀 시 재조회한다', async () => {
  const fx = fixture(); fx.always('GET', url, () => json(200, payment('PAID'))); const view = await mount();
  try {
    assert.match(view.host.textContent, /120,000원/);
    await React.act(async () => { window.dispatchEvent(new window.Event('blur')); await flush(); }); assert.doesNotMatch(view.host.textContent, /120,000원/);
    const wait = deferred(); fx.on('GET', url, wait.promise);
    await React.act(async () => { window.dispatchEvent(new window.Event('focus')); await flush(); });
    const pending = fx.calls.filter(c => c.url === url).at(-1);
    await React.act(async () => { window.dispatchEvent(new window.Event('pagehide')); await flush(); }); assert.equal(pending.signal.aborted, true);
    wait.resolve(json(200, payment('PAID'))); await settle(); assert.doesNotMatch(view.host.textContent, /120,000원/);
    await React.act(async () => { window.dispatchEvent(new window.Event('focus')); await flush(25); }); assert.match(view.host.textContent, /120,000원/);
  } finally { await view.close(); }
});
