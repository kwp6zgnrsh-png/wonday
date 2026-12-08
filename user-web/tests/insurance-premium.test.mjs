import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { installDom, installFetch, viteServer, WORKER, CSRF, json, empty, flush, click, deferred, setInput } from './farm-login-support.mjs';
installDom(); const React = await import('react'); const { createRoot } = await import('react-dom/client');
const vite = await viteServer(); after(() => vite.close());
const api = await vite.ssrLoadModule('/src/domains/insurance/api/insurancePremiumApi.ts');
const { default: Page } = await vite.ssrLoadModule('/src/domains/insurance/components/InsurancePremiumPayments.tsx');
const CONTRACT = { id: 31, productVersionId: 52, productName: '실제 가입한 농업 소득 보장', versionNo: 1, acceptedAt: '2020-01-01T00:00:00Z', coverageFrom: '2020-01-01T00:00:00Z', coverageTo: '2099-01-01T00:00:00Z', status: 'ACTIVE', termsText: '' };
const due = '2020-01-01T00:00:00Z'; const base = '/api/insurance/contracts/31/';
function fixture() {
  const fx = installFetch(); const data = { honeyBalance: 20000, owner: WORKER, contracts: [CONTRACT], bills: Array.from({ length: 12 }, (_, i) => ({ billId: i + 1, contractId: 31, installmentNumber: i + 1, amount: 11600, currency: 'KRW', dueAt: i === 0 ? due : '2090-01-01T00:00:00Z', status: 'READY', completedAt: null })), auto: { contractId: 31, enabled: false, enabledAt: null, disabledAt: null } };
  fx.always('GET', '/api/insurance/auth/me', () => json(200, data.owner));
  fx.always('GET', '/api/insurance/auth/csrf', () => json(200, CSRF));
  fx.always('GET', '/api/insurance/contracts', () => json(200, data.contracts));
  fx.always('GET', '/api/insurance/banking/honey/balance', () => json(200, { balance: data.honeyBalance }));
  fx.always('GET', base + 'premium-bills', () => json(200, data.bills));
  fx.always('GET', base + 'auto-payment', () => json(200, data.auto));
  fx.always('POST', base + 'premium-payments/1', call => { const honeyAmount = call.init.body ? JSON.parse(call.init.body).honeyAmount : 0; data.bills[0] = { ...data.bills[0], honeyAmount, cashAmount: 11600 - honeyAmount, status: 'PAID', completedAt: due }; return json(200, data.bills[0]); });
  fx.always('PUT', base + 'auto-payment', () => { data.auto = { ...data.auto, enabled: true, enabledAt: due }; return json(200, data.auto); });
  fx.always('DELETE', base + 'auto-payment', () => { data.auto = { ...data.auto, enabled: false, disabledAt: due }; return empty(204); });
  return { fx, data };
}
const writes = f => f.fx.calls.filter(c => c.method !== 'GET');
const settle = async () => React.act(async () => { await flush(12); });
async function mount() {
  const el = document.createElement('div'); document.body.append(el); const root = createRoot(el); let accountVisits = 0;
  await React.act(async () => root.render(React.createElement(Page, { memberId: WORKER.id, onSessionCheck() {}, onManageAccount() { accountVisits++; } }))); await settle();
  return { el, get visits() { return accountVisits; }, async close() { await React.act(async () => root.unmount()); el.remove(); } };
}
async function press(el, text) { const b = [...el.querySelectorAll('button')].find(b => b.textContent === text); assert.ok(b, text); await React.act(async () => click(b)); await settle(); }
async function confirm(el) { const group = el.querySelector('[aria-label="보험료 처리 확인"]'); await React.act(async () => click(group.querySelector('input[type=checkbox]'))); await press(group, group.querySelector('button.primary').textContent); }
test('보험료 조회는 실제 청구와 설정만 사용하고 쓰기 없이 끝난다', async () => {
  const f = fixture(); const result = await api.getPremiumOverview(WORKER.id, 31);
  assert.equal(result.bills[0].amount, 11600); assert.equal(result.auto.enabled, false); assert.equal(writes(f).length, 0);
});
test('직접 납부는 같은 계약·회차에 JSON Accept와 보험 CSRF를 보내고 거래 참조를 제거한다', async () => {
  const f = fixture(); const row = await api.payInsurancePremium(WORKER.id, 31, 1);
  assert.equal(row.status, 'PAID'); const c = writes(f)[0]; assert.equal(c.url, base + 'premium-payments/1');
  assert.equal(c.init.headers.Accept, 'application/json'); assert.equal(c.init.headers[CSRF.headerName], CSRF.token); assert.equal(c.init.body, undefined); assert.equal(row.transactionRef, undefined);
});
test('202 CONFIRMING은 납부 완료로 반환하지 않는다', async () => {
  const f = fixture(); f.fx.on('POST', base + 'premium-payments/1', json(202, { ...f.data.bills[0], status: 'CONFIRMING' }));
  assert.equal((await api.payInsurancePremium(WORKER.id, 31, 1)).status, 'CONFIRMING');
});
test('자동출금 설정과 해제는 저장 후 GET으로 실제 결과를 확인한다', async () => {
  const f = fixture(); assert.equal((await api.setPremiumAutomatic(WORKER.id, 31, true)).auto.enabled, true);
  assert.equal((await api.setPremiumAutomatic(WORKER.id, 31, false)).auto.enabled, false); assert.deepEqual(writes(f).map(c => c.method), ['PUT', 'DELETE']);
});
test('다른 회원으로 바뀌면 납부·자동출금 요청을 보내지 않는다', async () => {
  const f = fixture(); f.data.owner = { ...WORKER, id: 999 };
  await assert.rejects(api.payInsurancePremium(WORKER.id, 31, 1)); await assert.rejects(api.setPremiumAutomatic(WORKER.id, 31, true)); assert.equal(writes(f).length, 0);
});
test('중복 회차·다른 계약·완료 시각 없는 PAID·잘못된 자동설정은 조회 오류다', async () => {
  for (const kind of ['duplicate', 'contract', 'paid', 'false-paid', 'auto']) {
    const f = fixture(); if (kind === 'duplicate') f.data.bills[1] = f.data.bills[0];
    if (kind === 'contract') f.data.bills[0].contractId = 99;
    if (kind === 'paid') f.data.bills[0].status = 'PAID';
    if (kind === 'false-paid') { f.data.bills[0].status = 'CONFIRMING'; f.data.bills[0].completedAt = due; }
    if (kind === 'auto') f.data.auto.enabled = true;
    await assert.rejects(api.getPremiumOverview(WORKER.id, 31));
  }
});
test('오류 원문은 숨기고 계좌·예정일 오류와 불명확한 결과를 구분한다', async () => {
  const f = fixture(); f.fx.on('POST', base + 'premium-payments/1', json(409, { code: 'WONBANK_PREMIUM_ACCOUNT_REQUIRED', message: 'private-secret' }));
  await assert.rejects(api.payInsurancePremium(WORKER.id, 31, 1), e => e.accountRequired && !e.unknown && !e.message.includes('private-secret'));
  f.fx.on('POST', base + 'premium-payments/1', new Error('network secret'));
  await assert.rejects(api.payInsurancePremium(WORKER.id, 31, 1), e => e.unknown && !e.message.includes('network secret'));
  f.fx.on('POST', base + 'premium-payments/1', json(200, { ...f.data.bills[0], contractId: 99 }));
  await assert.rejects(api.payInsurancePremium(WORKER.id, 31, 1), e => e.unknown);
});
test('계약 없음은 로컬 가짜 상품으로 대체하지 않고 청구도 생성하지 않는다', async () => {
  const f = fixture(); f.data.contracts = []; localStorage.setItem('wonday-premium-samples', JSON.stringify([{ name: '든든한 하루' }]));
  const m = await mount(); try { assert.match(m.el.textContent, /가입한 보험이 없어요/); assert.ok(!m.el.textContent.includes('든든한 하루')); assert.equal(writes(f).length, 0); }
  finally { await m.close(); localStorage.clear(); }
});
test('화면은 실제 계약 상품·금액·진행률을 보여주며 예정일 전 납부를 막는다', async () => {
  const f = fixture(); f.data.bills[0] = { ...f.data.bills[0], status: 'PAID', completedAt: due }; const m = await mount();
  try { assert.match(m.el.textContent, /실제 가입한 농업 소득 보장/); assert.match(m.el.textContent, /11,600원/); assert.equal(m.el.querySelector('progress').value, 1); assert.equal(m.el.querySelector('progress').max, 12); assert.ok([...m.el.querySelectorAll('button')].filter(b => b.textContent === '예정일 전').every(b => b.disabled)); assert.equal(writes(f).length, 0); }
  finally { await m.close(); }
});
test('직접 납부는 확인 체크 후 한 번 실행하고 서버 PAID를 반영한다', async () => {
  const f = fixture(); const m = await mount(); try {
    await press(m.el, '보험료 납부하기'); const g = m.el.querySelector('[aria-label="보험료 처리 확인"]'); assert.equal(g.querySelector('.primary').disabled, true); assert.equal(writes(f).length, 0);
    await confirm(m.el); assert.equal(writes(f).length, 1); assert.equal(m.el.querySelector('progress').value, 1); assert.match(m.el.textContent, /1회차 보험료 납부가 완료/);
  } finally { await m.close(); }
});
test('확인 직전 이미 납부됐으면 추가 POST 없이 기존 성공을 반영한다', async () => {
  const f = fixture(); const m = await mount(); try { await press(m.el, '보험료 납부하기'); f.data.bills[0] = { ...f.data.bills[0], status: 'PAID', completedAt: due }; await confirm(m.el); assert.equal(writes(f).length, 0); assert.equal(m.el.querySelector('progress').value, 1); } finally { await m.close(); }
});
test('202는 확인 중으로 보이고 자동으로 재출금하지 않는다', async () => {
  const f = fixture(); f.fx.always('POST', base + 'premium-payments/1', () => { f.data.bills[0].status = 'CONFIRMING'; return json(202, f.data.bills[0]); }); const m = await mount();
  try { await press(m.el, '보험료 납부하기'); await confirm(m.el); assert.match(m.el.textContent, /결과 확인 중/); assert.equal(m.el.querySelector('progress').value, 0); assert.equal(writes(f).length, 1); await press(m.el, '납부 내역 새로고침'); assert.equal(writes(f).length, 1); } finally { await m.close(); }
});
test('통신 유실 뒤에는 결과 조회를 제공하고 자동 재전송하지 않는다', async () => {
  const f = fixture(); f.fx.on('POST', base + 'premium-payments/1', new Error('lost')); const m = await mount();
  try { await press(m.el, '보험료 납부하기'); await confirm(m.el); assert.match(m.el.textContent, /불명확/); assert.equal(writes(f).length, 1); await press(m.el, '납부 결과 다시 조회'); assert.equal(writes(f).length, 1); } finally { await m.close(); }
});
test('계좌 오류에서 계좌 관리로 이동하고 자동출금 설정은 별도 동의를 받는다', async () => {
  const f = fixture(); const m = await mount(); try { await press(m.el, '보험료 출금 계좌 관리'); assert.equal(m.visits, 1); await press(m.el, '자동출금 설정'); assert.equal(writes(f).length, 0); await confirm(m.el); assert.equal(f.data.auto.enabled, true); await press(m.el, '자동출금 해제'); await confirm(m.el); assert.equal(f.data.auto.enabled, false); } finally { await m.close(); }
});
test('만료된 계약은 자동출금을 켤 수 없어도 기존 설정을 끌 수 있다', async () => {
  const f = fixture(); f.data.contracts = [{ ...CONTRACT, status: 'EXPIRED', coverageTo: '2021-01-01T00:00:00Z' }]; const m = await mount();
  try { assert.ok([...m.el.querySelectorAll('button')].find(b => b.textContent === '자동출금 설정').disabled); } finally { await m.close(); }
});
test('진행 중 화면을 닫으면 요청을 취소하고 늦은 결과를 반영하지 않는다', async () => {
  const f = fixture(); const d = deferred(); f.fx.on('GET', base + 'premium-bills', d.promise); const m = await mount(); await m.close(); d.resolve(json(200, f.data.bills)); await settle(); assert.equal(writes(f).length, 0);
});

test('출금 성공 응답만 유실된 경우 조회로 완료를 확인하고 불명확 안내를 해제한다', async () => {
  const f = fixture(); f.fx.on('POST', base + 'premium-payments/1', () => { f.data.bills[0] = { ...f.data.bills[0], status: 'PAID', completedAt: due }; return new Error('lost'); });
  const m = await mount(); try {
    await press(m.el, '보험료 납부하기'); await confirm(m.el); assert.match(m.el.textContent, /불명확/);
    await press(m.el, '납부 결과 다시 조회'); assert.ok(!m.el.textContent.includes('불명확')); assert.match(m.el.textContent, /1회차 보험료 납부가 완료/); assert.equal(writes(f).length, 1);
  } finally { await m.close(); }
});

test('꿀머니 혼합·전액 납부는 실제 잔액을 조회하고 선택액을 전송한다', async () => {
  for (const honey of [3000, 11600]) {
    const f = fixture(); const m = await mount();
    try {
      await press(m.el, '보험료 납부하기');
      assert.match(m.el.textContent, /20,000P 보유/);
      const group = m.el.querySelector('[aria-label="보험료 처리 확인"]');
      const input = group.querySelector('input[inputmode=numeric]');
      await React.act(async () => { setInput(input, String(honey)); await flush(); });
      assert.match(group.querySelector('.insurance-premium-split').textContent, new RegExp((11600 - honey).toLocaleString('ko-KR') + '원'));
      await confirm(m.el);
      assert.deepEqual(JSON.parse(writes(f)[0].init.body), { honeyAmount: honey });
      assert.equal(f.data.bills[0].honeyAmount, honey);
    } finally { await m.close(); }
  }
});
test('잔액 초과 입력을 차단하고 잔액 조회 실패를 0P로 표시하지 않는다', async () => {
  const f = fixture(); f.data.honeyBalance = 1000; const m = await mount();
  try {
    await press(m.el, '보험료 납부하기');
    let group = m.el.querySelector('[aria-label="보험료 처리 확인"]');
    await React.act(async () => { setInput(group.querySelector('input[inputmode=numeric]'), '1001'); click(group.querySelector('input[type=checkbox]')); await flush(); });
    assert.equal(group.querySelector('button.primary').disabled, true); assert.equal(writes(f).length, 0);
    await press(group, '취소');
    f.fx.on('GET', '/api/insurance/banking/honey/balance', json(503, {}));
    await press(m.el, '보험료 납부하기'); group = m.el.querySelector('[aria-label="보험료 처리 확인"]');
    assert.match(group.textContent, /잔액 확인 필요/); assert.ok(!group.textContent.includes('0P 보유'));
    assert.equal(group.querySelector('input[inputmode=numeric]').disabled, true);
    await confirm(m.el); assert.equal(writes(f).length, 1);
  } finally { await m.close(); }
});

test('잔액 부족은 동의 교체 없이 같은 선택액으로 수동 재확인할 수 있다', async () => {
  const f = fixture(); f.data.bills[0] = { ...f.data.bills[0], status: 'CONFIRMING', honeyAmount: 3000, cashAmount: 8600, paymentErrorCode: 'WONBANK_PREMIUM_INSUFFICIENT_CASH' };
  const m = await mount();
  try {
    assert.match(m.el.textContent, /출금 계좌의 잔액이 부족/);
    await press(m.el, '충전 후 다시 확인');
    const group = m.el.querySelector('[aria-label="보험료 처리 확인"]');
    assert.equal(group.querySelector('input[inputmode=numeric]').value, '3000');
    assert.equal(group.querySelector('input[inputmode=numeric]').disabled, true);
    await confirm(m.el);
    assert.equal(writes(f).length, 1);
    assert.deepEqual(JSON.parse(writes(f)[0].init.body), { honeyAmount: 3000 });
    assert.equal(f.data.bills[0].status, 'PAID');
  } finally { await m.close(); }
});
