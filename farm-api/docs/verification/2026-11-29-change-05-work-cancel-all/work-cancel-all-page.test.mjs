// farm-work-cancel-all.html(로그인 메뉴 1건은 farm-login.html)의 인라인 스크립트 원문을 node:vm에서 실행한다 (node 내장 node:test).
// document·window·fetch·crypto는 가짜이고, 상태를 가진 가짜 서버가 CHANGE-05 응답을 흉내 낸다. 가짜 계정은 스크립트 실행(초기 /me) 전에 정한다.
// 실제 브라우저·Spring 서버·세션·CSRF 검증·Security 체인·DB는 없다. 가짜 서버의 판단은 실제 API 검증이 아니다.
// 실행 (farm-api 폴더): node --test docs/verification/2026-11-29-change-05-work-cancel-all/work-cancel-all-page.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { createHash, randomBytes } from 'node:crypto';
import path from 'node:path';
import vm from 'node:vm';

const here = path.dirname(fileURLToPath(import.meta.url));
const resource = name => readFileSync(path.resolve(here, '../../../src/main/resources/demo/' + name), 'utf8');
const SCRIPT = resource('farm-work-cancel-all.html').match(/<script>([\s\S]*?)<\/script>/)[1];
const LOGIN = resource('farm-login.html');
const EMPLOYER = { id: 10, name: '가상 고용주', role: 'EMPLOYER' };
const OTHER = { id: 11, name: '다른 가상 고용주', role: 'EMPLOYER' };
const WORKER = { id: 123, name: '가상 근로자', role: 'WORKER' };
const P = 4501;
const UUID4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const settle = async () => { for (let i = 0; i < 80; i++) await new Promise(r => setImmediate(r)); };
const plain = value => JSON.parse(JSON.stringify(value));
const TYPES = ['NORMAL', 'TARGET_CHANGED', 'EMPTY', 'ALL_CANCELLED', 'STARTED'];
const AT = '2026-11-29T12:04:05.123456+09:00';

function makeDom(forbidden) {
  class El {
    constructor(tag, id = '') { Object.assign(this, { tagName: tag, id, children: [], textContent: '', disabled: false, hidden: false,
      dataset: {}, listeners: {}, _value: '', parent: null, className: '' }); }
    addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
    fire(type) { (this.listeners[type] ?? []).forEach(fn => fn({ preventDefault() {} })); }
    replaceChildren(...items) { this.children = []; this.append(...items); }
    append(...items) { for (const item of items) { item.parent = this; this.children.push(item); } }
    prepend(item) { item.parent = this; this.children.unshift(item); }
    remove() { if (this.parent) this.parent.children = this.parent.children.filter(x => x !== this); }
    get value() { return this._value; }
    set value(v) { this._value = String(v); }
    querySelector() { return new El('el'); }
    focus() {}
    get allText() { return [this.textContent, this._value, ...this.children.map(c => c.allText)].join(' '); }
  }
  for (const name of ['innerHTML', 'outerHTML']) {
    Object.defineProperty(El.prototype, name, { get() { forbidden.push(name); return ''; }, set() { forbidden.push(name); } });
  }
  El.prototype.insertAdjacentHTML = function () { forbidden.push('insertAdjacentHTML'); };
  return { El };
}
const trap = (forbidden, name) => new Proxy({}, { get(_, prop) { forbidden.push(name + '.' + String(prop)); return () => {}; } });
const sha = value => createHash('sha256').update(JSON.stringify(value)).digest('hex');

function fakeServer() {
  const s = { account: EMPLOYER, csrfIssued: 0, lastToken: null, receipts: {}, changeSeq: 9100, posts: [], prepared: 0 };
  const roster = () => ({
    501: { status: 'OPEN', items: [
      { applicationId: 8001, workerId: 11, applicationRound: 1, applicationStatus: 'SELECTED', assignmentId: 7001, workStatus: 'CONFIRMED' },
      { applicationId: 8002, workerId: 12, applicationRound: 1, applicationStatus: 'SELECTED', assignmentId: 7002, workStatus: 'CONFIRMED' },
      { applicationId: 8003, workerId: 13, applicationRound: 1, applicationStatus: 'SELECTED', assignmentId: 7003, workStatus: 'CANCELLED' },
      { applicationId: 8004, workerId: 14, applicationRound: 1, applicationStatus: 'PENDING', assignmentId: null, workStatus: 'PENDING' }] },
    502: { status: 'OPEN', items: [
      { applicationId: 8011, workerId: 11, applicationRound: 1, applicationStatus: 'SELECTED', assignmentId: 7011, workStatus: 'CONFIRMED' },
      { applicationId: 8012, workerId: 12, applicationRound: 1, applicationStatus: 'PENDING', assignmentId: null, workStatus: 'PENDING' }] },
    503: { status: 'OPEN', items: [] },
    504: { status: 'OPEN', items: [
      { applicationId: 8031, workerId: 11, applicationRound: 1, applicationStatus: 'SELECTED', assignmentId: 7031, workStatus: 'CANCELLED' },
      { applicationId: 8032, workerId: 12, applicationRound: 1, applicationStatus: 'SELECTED', assignmentId: 7032, workStatus: 'CANCELLED' }] },
    505: { status: 'OPEN', items: [
      { applicationId: 8041, workerId: 11, applicationRound: 1, applicationStatus: 'SELECTED', assignmentId: 7041, workStatus: 'CONFIRMED' }] }
  });
  s.days = roster();
  const dates = { 501: '2026-11-30', 502: '2026-12-01', 503: '2026-12-02', 504: '2026-12-03', 505: '2026-11-28' };
  s.version = id => sha({ id, ...s.days[id] });
  s.cases = () => TYPES.map((scenario, i) => ({ scenario, label: scenario + ' 시연 사례', workScheduleId: 501 + i, workDate: dates[501 + i], recruitmentStatus: 'OPEN' }));
  const error = (status, code, message) => ({ status, body: { code, message } });
  const count = (id, state) => s.days[id].items.filter(x => x.workStatus === state).length;
  s.handle = (url, options) => {
    const method = options.method || 'GET';
    if (url === '/api/auth/me') return s.account ? { status: 200, body: s.account } : { status: 401, body: { code: 'UNAUTHORIZED' } };
    if (url === '/api/auth/csrf') {
      s.lastToken = 'csrf-SECRET-' + (++s.csrfIssued);
      return { status: 200, body: { headerName: 'X-CSRF-TOKEN', parameterName: '_csrf', token: s.lastToken } };
    }
    const csrfOk = options.headers?.['X-CSRF-TOKEN'] === s.lastToken;
    if (url === '/demo/api/work-cancel-all/fixtures' && method === 'POST') {
      if (!csrfOk) return { status: 403, body: { code: 'CSRF' } };
      s.prepared++;
      return { status: 201, body: { created: true, jobPostingId: P, cases: s.cases() } };
    }
    let m = url.match(/^\/demo\/api\/work-cancel-all\/fixtures\/(\d+)\/schedules\/(\d+)\/(pending|selection)$/);
    if (m && method === 'POST') {
      if (!csrfOk) return { status: 403, body: { code: 'CSRF' } };
      const id = Number(m[2]);
      if (id !== 502) return error(404, 'DEMO_FIXTURE_NOT_FOUND', '본인의 명단 변경용 시연 일정만 사용할 수 있습니다.');
      const exists = s.days[502].items.find(x => x.workerId === 99);
      if (m[3] === 'pending') {
        if (!exists) s.days[502].items.push({ applicationId: 8099, workerId: 99, applicationRound: 1, applicationStatus: 'PENDING', assignmentId: null, workStatus: 'PENDING' });
        return { status: 200, body: { changed: !exists, jobPostingId: P, workScheduleId: 502, applicationId: 8099, status: 'PENDING', assignmentId: null } };
      }
      const item = exists ?? (s.days[502].items.push({ applicationId: 8099, workerId: 99, applicationRound: 1 }), s.days[502].items.at(-1));
      const changed = item.applicationStatus !== 'SELECTED';
      Object.assign(item, { applicationStatus: 'SELECTED', assignmentId: 7099, workStatus: 'CONFIRMED' });
      return { status: 200, body: { changed, jobPostingId: P, workScheduleId: 502, applicationId: 8099, status: 'SELECTED', assignmentId: 7099 } };
    }
    m = url.match(/^\/api\/job-postings\/(\d+)\/schedules\/(\d+)\/work-cancellations(\/preview)?$/);
    if (m) {
      const id = Number(m[2]), day = s.days[id];
      if (Number(m[1]) !== P || !day) return error(404, 'WORK_SCHEDULE_NOT_FOUND', '본인 공고의 일정을 찾을 수 없습니다.');
      if (m[3] && method === 'GET') {
        return { status: 200, body: { jobPostingId: P, workScheduleId: id, workDate: dates[id], recruitmentStatus: day.status, targetsVersion: s.version(id),
          confirmedCount: count(id, 'CONFIRMED'), alreadyCancelledCount: count(id, 'CANCELLED'), pendingCount: count(id, 'PENDING'), items: plain(day.items) } };
      }
      if (!m[3] && method === 'POST') {
        if (!csrfOk || options.headers['Content-Type'] !== 'application/json') return { status: 403, body: { code: 'CSRF' } };
        const key = options.headers['Idempotency-Key'];
        if (typeof key !== 'string' || !UUID4.test(key)) return error(400, 'INVALID_REQUEST', '요청 키 오류');
        const body = JSON.parse(options.body);
        s.posts.push({ id, key, body });
        const fp = sha({ id, body });
        const receipt = s.receipts[key];
        if (receipt) return receipt.fp === fp ? { status: 200, body: plain(receipt.response) }
          : error(409, 'IDEMPOTENCY_KEY_CONFLICT', '성공한 요청 키에 다른 내용을 보낼 수 없습니다.');
        if (!['WEATHER', 'FARM_CIRCUMSTANCES', 'OTHER'].includes(body.reasonCode) || (body.reasonCode === 'WEATHER') !== (body.weatherReasonCode != null))
          return error(400, 'INVALID_REQUEST', '사유 오류');
        if (body.expectedTargetsVersion !== s.version(id)) return error(409, 'WORK_CANCELLATION_TARGETS_CHANGED', '명단이 변경되었습니다.');
        if (id === 505 && count(id, 'CONFIRMED') > 0) return error(409, 'WORK_ALREADY_STARTED', '시작한 근무가 있어 날짜 전체를 시작 전 취소할 수 없습니다.');
        const already = count(id, 'CANCELLED');
        const items = [];
        let notSelected = 0;
        for (const item of day.items) {
          if (item.workStatus === 'CONFIRMED') {
            item.workStatus = 'CANCELLED';
            items.push({ assignmentId: item.assignmentId, changeId: ++s.changeSeq, changeType: 'CANCELLED', sourceVersion: '1', effectiveAt: AT, recordedAt: AT, updatedAt: AT });
          } else if (item.workStatus === 'PENDING') { item.workStatus = 'NOT_SELECTED'; item.applicationStatus = 'NOT_SELECTED'; notSelected++; }
        }
        day.status = 'CLOSED';
        const response = { jobPostingId: P, workScheduleId: id, recruitmentStatus: 'CLOSED', newlyCancelledCount: items.length,
          alreadyCancelledCount: already, notSelectedCount: notSelected, items };
        s.receipts[key] = { fp, response };
        return { status: 200, body: plain(response) };
      }
    }
    throw new Error('unexpected ' + method + ' ' + url);
  };
  return s;
}

function harness(script, server, { crypto, initial = {} } = {}) {
  const forbidden = [];
  const { El } = makeDom(forbidden);
  const els = {};
  const get = id => (els[id] ??= new El('el', id));
  const calls = [], overrides = [], held = [], windowListeners = {};
  const respond = spec => ({ ok: spec.status >= 200 && spec.status < 300, status: spec.status,
    text: async () => spec.raw !== undefined ? spec.raw : spec.body === undefined ? '' : JSON.stringify(spec.body),
    json: async () => { if (spec.body === undefined) throw new SyntaxError('no json'); return plain(spec.body); } });
  let uuidCount = 0;
  const fakeCrypto = crypto ?? { randomUUID: () => {
    uuidCount++; const hex = uuidCount.toString(16).padStart(12, '0');
    return '00000000-0000-4000-8000-' + hex; } };
  const context = {
    document: { getElementById: get, querySelector: sel => get(sel.replace(/^#/, '')), createElement: tag => new El(tag),
      write: () => forbidden.push('document.write'), get cookie() { forbidden.push('document.cookie'); return ''; } },
    window: { addEventListener(type, fn) { (windowListeners[type] ??= []).push(fn); }, location: { search: '' } },
    AbortController, Uint8Array, crypto: fakeCrypto,
    console: trap(forbidden, 'console'), localStorage: trap(forbidden, 'localStorage'), sessionStorage: trap(forbidden, 'sessionStorage'),
    indexedDB: trap(forbidden, 'indexedDB'),
    fetch: (url, options = {}) => {
      const call = { url, options: plain({ ...options, signal: undefined }), signal: options.signal };
      calls.push(call);
      const index = overrides.findIndex(o => o.match(url, options));
      let spec;
      if (index >= 0) { spec = overrides[index].reply; overrides.splice(index, 1); } else spec = server.handle(url, options);
      if (typeof spec === 'function') spec = spec(url, options);
      if (spec === 'hold') return new Promise((resolve, reject) => held.push({ resolve: s => resolve(respond(s ?? server.handle(url, options))), reject, url }));
      return spec instanceof Error ? Promise.reject(spec) : Promise.resolve(respond(spec));
    }
  };
  for (const [id, values] of Object.entries(initial)) Object.assign(get(id), values);
  vm.createContext(context);
  vm.runInContext(script, context);
  return { els, get, calls, overrides, held, forbidden, windowListeners };
}

// 가짜 계정은 스크립트 실행 전에 정한다(초기 /me 호출 순서 오류 방지). select 기본값은 HTML의 첫 option과 같게 둔다.
function page(account = EMPLOYER, options = {}) {
  const server = fakeServer();
  server.account = account;
  const h = harness(SCRIPT, server, { ...options, initial: { reason: { value: 'WEATHER' }, weather: { value: 'RAIN' }, 'mutation-area': { hidden: true } } });
  const p = {
    ...h, server, el: h.get,
    once(match, reply) { h.overrides.push({ match: typeof match === 'string' ? (url => url === match) : match, reply }); },
    hide: async () => { h.windowListeners.pagehide.forEach(fn => fn()); await settle(); },
    click: async id => { h.get(id).fire('click'); await settle(); },
    input: async (id, value) => { h.get(id).value = value; h.get(id).fire('input'); await settle(); },
    change: async (id, value) => { h.get(id).value = value; h.get(id).fire('change'); await settle(); },
    row: scenario => h.get('cases').children.find(r => r.children[0]?.textContent.startsWith(scenario + ' ')),
    choose: async scenario => { p.row(scenario).children[2].children[0].fire('click'); await settle(); },
    urls: () => h.calls.map(c => (c.options.method || 'GET') + ' ' + c.url),
    cancels: () => h.calls.filter(c => c.options.method === 'POST' && /\/work-cancellations$/.test(c.url)),
    text: id => h.get(id).textContent,
    allText: () => Object.values(h.els).map(e => e.allText).join('\n')
  };
  return p;
}
async function shown(account = EMPLOYER, options) { const p = page(account, options); await settle(); return p; }
async function prepared(scenario = 'NORMAL') { const p = await shown(); await p.click('prepare'); if (scenario) await p.choose(scenario); return p; }
const lastCancel = p => p.cancels().at(-1);
const writeIds = ['cancel', 'replay', 'retry', 'refresh', 'add-pending', 'add-selection', 'reason', 'weather', 'detail'];

test('진입: 고용주 /me 확인 후 준비만 활성, 나머지 비활성, 금지 API 없음', async () => {
  const p = await shown();
  assert.deepEqual(p.urls(), ['GET /api/auth/me']);
  assert.equal(p.el('prepare').disabled, false);
  for (const id of writeIds) assert.equal(p.el(id).disabled, true, id);
  assert.match(p.text('account'), /고용주 가상 고용주 · 회원 ID 10/);
  assert.deepEqual(p.forbidden, []);
});

test('익명(401)·근로자: 준비·취소 불가, 안내, 클릭해도 CSRF·POST 없음', async () => {
  for (const account of [null, WORKER]) {
    const p = await shown(account);
    assert.match(p.text('notice'), /고용주 로그인 세션이 필요합니다/);
    assert.match(p.text('account'), /고용주로 로그인한 뒤/);
    for (const id of ['prepare', ...writeIds]) assert.equal(p.el(id).disabled, true, id);
    await p.click('prepare'); await p.click('cancel');
    assert.equal(p.calls.filter(c => c.url !== '/api/auth/me').length, 0);
  }
});

test('준비: CSRF → /me → POST(토큰 헤더), 다섯 사례 표, 준비 POST 1회', async () => {
  const p = await shown();
  await p.click('prepare');
  const seq = p.urls(), at = seq.indexOf('POST /demo/api/work-cancel-all/fixtures');
  assert.deepEqual(seq.slice(at - 2, at + 2), ['GET /api/auth/csrf', 'GET /api/auth/me', 'POST /demo/api/work-cancel-all/fixtures', 'GET /api/auth/me']);
  const post = p.calls[at];
  assert.equal(post.options.headers['X-CSRF-TOKEN'], p.server.lastToken);
  assert.equal(post.options.credentials, 'same-origin');
  assert.equal(p.el('cases').children.length, 5);
  assert.deepEqual(p.el('cases').children.map(r => r.children[0].textContent.split(' ')[0]), TYPES);
  assert.match(p.text('notice'), /HTTP 201 · 새 시연 세트 준비 완료/);
  assert.equal(p.server.prepared, 1);
});

test('준비 응답 검증: 4건·6건·중복·알 수 없는 사례·잘못된 일정 ID는 거절, 사례 표 미반영·자동 재준비 없음', async () => {
  const bad = [
    s => s.cases().slice(0, 4),
    s => [...s.cases(), { ...s.cases()[0], workScheduleId: 599 }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[0], workScheduleId: 599 }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[4], scenario: 'COMPLETED' }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[4], workScheduleId: 0 }]];
  for (const make of bad) {
    const p = await shown();
    p.once('/demo/api/work-cancel-all/fixtures', { status: 201, body: { created: true, jobPostingId: P, cases: make(p.server) } });
    await p.click('prepare');
    assert.equal(p.el('cases').children.length, 0);
    assert.match(p.text('notice'), /시연 사례 응답이 올바르지 않습니다\. 자동으로 다시 준비하지 않습니다/);
    await settle();
    assert.equal(p.calls.filter(c => c.url === '/demo/api/work-cancel-all/fixtures').length, 1);
  }
});

test('날짜 선택 → 사전 조회 표시: 인원·상태·확인값·명단, 기본 사례에는 명단 변경 버튼 숨김', async () => {
  const p = await prepared('NORMAL');
  assert.ok(p.urls().includes('GET /api/job-postings/4501/schedules/501/work-cancellations/preview'));
  assert.equal(p.text('counts'), '정상 확정 2명 · 기존 취소 1명 · 지원 대기 1명');
  assert.equal(p.el('targets').value, p.server.version(501));
  assert.match(p.text('selected'), /공고 #4501 · 일정 #501 · 2026-11-30 · 모집 중/);
  assert.equal(p.el('roster').children.length, 4);
  assert.equal(p.el('roster').children[3].children[3].textContent, '없음 · 지원 대기');
  assert.equal(p.el('mutation-area').hidden, true);
  assert.equal(p.el('cancel').disabled, false);
  assert.equal(p.el('replay').disabled, true);
  const q = await prepared('TARGET_CHANGED');
  assert.equal(q.el('mutation-area').hidden, false);
  assert.equal(q.el('add-pending').disabled, false);
});

test('전체 취소: CSRF 자동 조회·토큰 헤더·UUID v4 키·조회 확인값 그대로 전송, 200 집계 표시', async () => {
  const p = await prepared('NORMAL');
  const shownVersion = p.el('targets').value;
  await p.input('detail', '  강수로 전체 취소  ');
  await p.click('cancel');
  const call = lastCancel(p);
  assert.equal(call.url, '/api/job-postings/4501/schedules/501/work-cancellations');
  assert.equal(call.options.headers['X-CSRF-TOKEN'], p.server.lastToken);
  assert.equal(call.options.headers['Content-Type'], 'application/json');
  assert.match(call.options.headers['Idempotency-Key'], UUID4);
  assert.deepEqual(JSON.parse(call.options.body), { expectedTargetsVersion: shownVersion,
    reasonCode: 'WEATHER', weatherReasonCode: 'RAIN', reasonDetail: '강수로 전체 취소' });
  const seq = p.urls(), at = seq.lastIndexOf('POST ' + call.url);
  assert.deepEqual(seq.slice(at - 3, at + 2), ['GET /api/auth/me', 'GET /api/auth/csrf', 'GET /api/auth/me', 'POST ' + call.url, 'GET /api/auth/me']);
  assert.equal(p.text('post-status'), 'HTTP 200 · 새 취소 2명 · 기존 취소 1명 · 미선정 1명');
  assert.match(p.text('result'), /"newlyCancelledCount": 2/);
  assert.equal(p.el('request-key').value, call.options.headers['Idempotency-Key']);
  assert.equal(p.el('replay').disabled, false);
  assert.equal(p.el('cancel').disabled, true, '성공 뒤 최신 명단 확인 전 새 취소 잠금');
  assert.match(p.text('notice'), /전체 취소 200/);
});

test('동일 재요청: 최초 키·본문·확인값 그대로, 최신 명단 조회·사유 변경이 재요청 본문을 바꾸지 않음, 최초 결과와 동일 안내', async () => {
  const p = await prepared('NORMAL');
  await p.click('cancel');
  const first = lastCancel(p);
  await p.click('refresh');
  assert.equal(p.text('counts'), '정상 확정 0명 · 기존 취소 3명 · 지원 대기 0명');
  assert.notEqual(p.el('targets').value, JSON.parse(first.options.body).expectedTargetsVersion);
  await p.change('reason', 'OTHER');
  await p.input('detail', '바뀐 설명');
  await p.click('replay');
  const again = lastCancel(p);
  assert.equal(again.options.headers['Idempotency-Key'], first.options.headers['Idempotency-Key']);
  assert.equal(again.options.body, first.options.body);
  assert.match(p.text('post-status'), /HTTP 200 · 새 취소 2명 · 기존 취소 1명 · 미선정 1명 · 최초 결과와 동일/);
  assert.match(p.text('notice'), /동일 요청 200 · 최초 성공 결과가 유지됩니다/);
  assert.equal(p.el('notice').dataset.error, 'false');
});

test('재요청 응답 비교는 JSON 필드 순서와 무관, 내용이 다르면 확인 필요 안내', async () => {
  const p = await prepared('NORMAL');
  await p.click('cancel');
  const stored = JSON.parse(p.text('result'));
  const reordered = Object.fromEntries(Object.entries(stored).reverse());
  reordered.items = stored.items.map(item => Object.fromEntries(Object.entries(item).reverse()));
  p.once(url => /work-cancellations$/.test(url), { status: 200, raw: JSON.stringify(reordered) });
  await p.click('replay');
  assert.match(p.text('post-status'), /최초 결과와 동일/);
  p.once(url => /work-cancellations$/.test(url), { status: 200, body: { ...stored, newlyCancelledCount: 3 } });
  await p.click('replay');
  assert.match(p.text('post-status'), /최초 결과와 다름 — 확인 필요/);
  assert.equal(p.el('notice').dataset.error, 'true');
});

test('새 요청은 새 키: 최신 명단 확인 뒤 다시 취소하면 다른 UUID와 최신 확인값', async () => {
  const p = await prepared('NORMAL');
  await p.click('cancel');
  const first = lastCancel(p);
  await p.click('refresh');
  await p.click('cancel');
  const second = lastCancel(p);
  assert.notEqual(second.options.headers['Idempotency-Key'], first.options.headers['Idempotency-Key']);
  assert.match(second.options.headers['Idempotency-Key'], UUID4);
  assert.equal(JSON.parse(second.options.body).expectedTargetsVersion, p.server.version(501));
});

test('명단 변경 409: 대기자 추가 후 이전 확인값 유지 → 409, 최신 명단 확인 전 취소 잠금, 확인 후 새 키로 200', async () => {
  const p = await prepared('TARGET_CHANGED');
  const before = p.el('targets').value;
  await p.click('add-pending');
  assert.match(p.text('mutation-note'), /명단을 변경했습니다\. 이전 확인값을 그대로 두었습니다/);
  assert.equal(p.el('targets').value, before);
  assert.ok(!p.urls().slice(-3).some(u => u.includes('/preview')));
  await p.click('cancel');
  const stale = lastCancel(p);
  assert.equal(JSON.parse(stale.options.body).expectedTargetsVersion, before);
  assert.match(p.text('notice'), /HTTP 409 · WORK_CANCELLATION_TARGETS_CHANGED/);
  assert.match(p.text('notice'), /최신 명단을 다시 확인한 뒤 새 요청을 보내세요/);
  assert.equal(p.el('cancel').disabled, true);
  assert.equal(p.el('retry').disabled, true, '409는 결과 불명 아님');
  await p.click('cancel');
  assert.equal(p.cancels().length, 1);
  await p.click('refresh');
  assert.equal(p.text('counts'), '정상 확정 1명 · 기존 취소 0명 · 지원 대기 2명');
  await p.click('cancel');
  const fresh = lastCancel(p);
  assert.notEqual(fresh.options.headers['Idempotency-Key'], stale.options.headers['Idempotency-Key']);
  assert.match(p.text('post-status'), /^HTTP 200 · 새 취소 1명 · 기존 취소 0명 · 미선정 2명/);
});

test('새 선정 뒤에도 이전 확인값 유지 → 409, 반복 클릭은 이미 적용 안내', async () => {
  const p = await prepared('TARGET_CHANGED');
  const before = p.el('targets').value;
  await p.click('add-selection');
  assert.equal(p.el('targets').value, before);
  await p.click('add-selection');
  assert.match(p.text('mutation-note'), /이미 같은 변경이 적용된 상태입니다/);
  await p.click('cancel');
  assert.match(p.text('notice'), /409 · WORK_CANCELLATION_TARGETS_CHANGED/);
});

test('보조 조회 실패(500·통신 오류)는 이미 받은 전체 취소 성공 결과를 지우지 않음, 동일 재요청 가능', async () => {
  for (const failure of [{ status: 500, body: { code: 'INTERNAL_SERVER_ERROR', message: '서버 내부 오류' } }, new TypeError('network')]) {
    const p = await prepared('NORMAL');
    await p.click('cancel');
    const status = p.text('post-status'), result = p.text('result');
    p.once(url => url.endsWith('/preview'), failure);
    await p.click('refresh');
    assert.equal(p.text('post-status'), status);
    assert.equal(p.text('result'), result);
    assert.equal(p.el('replay').disabled, false);
    assert.equal(p.el('retry').disabled, true);
  }
});

test('POST 통신 오류: 결과 불명 요청 보관, 새 취소·준비·재요청 잠금, 같은 키·본문 재전송 제공', async () => {
  const p = await prepared('NORMAL');
  p.once(url => /work-cancellations$/.test(url), new TypeError('network down'));
  await p.click('cancel');
  const first = lastCancel(p);
  assert.match(p.text('notice'), /결과를 확정하지 못했습니다|응답 불명 요청 그대로 재전송/);
  assert.equal(p.el('retry').disabled, false);
  for (const id of ['cancel', 'prepare', 'replay', 'refresh']) assert.equal(p.el(id).disabled, true, id);
  await p.click('cancel');
  assert.equal(p.cancels().length, 1, '결과 불명 중 다른 새 취소 차단');
  await p.click('retry');
  const retry = lastCancel(p);
  assert.equal(retry.options.headers['Idempotency-Key'], first.options.headers['Idempotency-Key']);
  assert.equal(retry.options.body, first.options.body);
  assert.match(p.text('post-status'), /^HTTP 200 · 새 취소 2명/);
  assert.equal(p.el('retry').disabled, true);
  assert.equal(p.el('replay').disabled, false);
});

test('해석 불가 응답(비JSON·성공 형식 오류)도 결과 불명으로 보관, 자동 재전송 없음', async () => {
  for (const reply of [{ status: 200, raw: '<html>gateway</html>' }, { status: 200, body: { jobPostingId: P, workScheduleId: 501, recruitmentStatus: 'OPEN', items: [] } },
      { status: 502, raw: 'Bad Gateway' }]) {
    const p = await prepared('NORMAL');
    p.once(url => /work-cancellations$/.test(url), reply);
    await p.click('cancel');
    await settle();
    assert.equal(p.cancels().length, 1);
    assert.equal(p.el('retry').disabled, false);
    assert.equal(p.el('cancel').disabled, true);
  }
});

test('CSRF 조회 실패: POST를 보내지 않았으므로 결과 불명 아님(재전송 버튼 비활성), 안내', async () => {
  for (const reply of [{ status: 403, body: { code: 'FORBIDDEN' } }, { status: 200, body: { headerName: 'X-CSRF-TOKEN', token: '' } }, new TypeError('offline')]) {
    const p = await prepared('NORMAL');
    p.once('/api/auth/csrf', reply);
    await p.click('cancel');
    assert.equal(p.cancels().length, 0);
    assert.equal(p.el('retry').disabled, true);
    assert.doesNotMatch(p.text('notice'), /응답 불명 요청 그대로 재전송/);
    assert.equal(p.el('cancel').disabled, false);
  }
});

test('중복 클릭 차단: 응답 대기 중 두 번째 클릭은 POST 없음', async () => {
  const p = await prepared('NORMAL');
  p.once(url => /work-cancellations$/.test(url), 'hold');
  p.el('cancel').fire('click');
  await settle();
  p.el('cancel').fire('click'); p.el('replay').fire('click'); p.el('prepare').fire('click');
  await settle();
  assert.equal(p.cancels().length, 1);
  assert.equal(p.held.length, 1);
  p.held[0].resolve();
  await settle();
  assert.match(p.text('post-status'), /^HTTP 200/);
});

test('페이지 종료: 대기 중 응답이 늦게 와도 반영하지 않고 명단·결과·키 정리, 요청 중단 신호', async () => {
  const p = await prepared('NORMAL');
  p.once(url => /work-cancellations$/.test(url), 'hold');
  p.el('cancel').fire('click');
  await settle();
  await p.hide();
  assert.equal(p.el('cases').children.length, 0);
  assert.equal(p.el('roster').children.length, 0);
  assert.equal(p.el('request-key').value, '');
  p.held[0].resolve();
  await settle();
  assert.equal(p.text('result'), '결과 없음');
  assert.equal(p.text('post-status'), '아직 전체 취소를 요청하지 않았습니다.');
  assert.equal(p.el('retry').disabled, true);
  for (const id of ['prepare', ...writeIds]) assert.equal(p.el(id).disabled, true, id);
  assert.equal(lastCancel(p).signal.aborted, true);
});

test('계정 전환: 다른 고용주로 바뀌면 사례·명단·결과 정리, 취소 POST 없음', async () => {
  const p = await prepared('NORMAL');
  p.once('/api/auth/csrf', () => { p.server.account = OTHER; return { status: 200, body: { headerName: 'X-CSRF-TOKEN', token: 'csrf-SECRET-x' } }; });
  await p.click('cancel');
  assert.equal(p.cancels().length, 0);
  assert.match(p.text('notice'), /계정이 변경되었습니다/);
  assert.equal(p.el('cases').children.length, 0);
  assert.equal(p.el('roster').children.length, 0);
  assert.equal(p.el('targets').value, '');
  assert.equal(p.el('retry').disabled, true);
});

test('계정 전환(근로자 세션) 후 요청 시 결과·명단 정리', async () => {
  const p = await prepared('NORMAL');
  await p.click('cancel');
  p.server.account = WORKER;
  await p.click('refresh');
  assert.equal(p.text('result'), '결과 없음');
  assert.equal(p.el('cases').children.length, 0);
  assert.match(p.text('account'), /고용주로 로그인한 뒤/);
});

test('시작 사례 409·400 처리: 409는 최신 확인 요구, 400은 확인값 유지(재요청 가능)', async () => {
  const p = await prepared('STARTED');
  await p.click('cancel');
  assert.match(p.text('notice'), /HTTP 409 · WORK_ALREADY_STARTED/);
  assert.equal(p.el('cancel').disabled, true);
  const q = await prepared('EMPTY');
  q.once(url => /work-cancellations$/.test(url), { status: 400, body: { code: 'INVALID_REQUEST', message: '형식 오류' } });
  await q.click('cancel');
  assert.match(q.text('notice'), /HTTP 400 · INVALID_REQUEST/);
  assert.equal(q.el('cancel').disabled, false);
  assert.equal(q.el('retry').disabled, true);
});

test('기상 외 사유: weatherReasonCode null, 설명 공백은 null, 500자 초과는 요청 전 차단', async () => {
  const p = await prepared('EMPTY');
  await p.change('reason', 'FARM_CIRCUMSTANCES');
  assert.equal(p.el('weather').disabled, true);
  await p.input('detail', '   ');
  await p.click('cancel');
  assert.deepEqual(JSON.parse(lastCancel(p).options.body).weatherReasonCode, null);
  assert.equal(JSON.parse(lastCancel(p).options.body).reasonDetail, null);
  const q = await prepared('EMPTY');
  await q.input('detail', '가'.repeat(501));
  await q.click('cancel');
  assert.equal(q.cancels().length, 0);
  assert.match(q.text('notice'), /최대 500자/);
  await q.input('detail', ' ' + '\u{1F327}'.repeat(500) + ' ');
  assert.match(q.text('length'), /^500자/);
  await q.click('cancel');
  assert.equal(q.cancels().length, 1);
});

test('표시는 textContent: 서버 라벨의 HTML은 문자 그대로, CSRF 토큰 비노출, 웹 저장소·로그·쿠키 미사용', async () => {
  const p = await shown();
  const cases = p.server.cases().map((c, i) => i === 0 ? { ...c, label: 'NORMAL <img src=x onerror=alert(1)>' } : c);
  p.once('/demo/api/work-cancel-all/fixtures', { status: 201, body: { created: true, jobPostingId: P, cases } });
  await p.click('prepare');
  assert.equal(p.row('NORMAL').children[0].textContent, 'NORMAL <img src=x onerror=alert(1)>');
  await p.choose('NORMAL');
  await p.click('cancel');
  assert.ok(p.server.csrfIssued >= 2);
  assert.doesNotMatch(p.allText(), /csrf-SECRET/);
  assert.deepEqual(p.forbidden, []);
  assert.ok(p.calls.every(c => c.options.credentials === 'same-origin' && c.options.cache === 'no-store'));
});

test('UUID 생성: randomUUID가 없으면 getRandomValues로 v4 형식, 둘 다 없으면 요청 전 오류', async () => {
  const p = await shown(EMPLOYER, { crypto: { getRandomValues: arr => { arr.set(randomBytes(arr.length)); return arr; } } });
  await p.click('prepare'); await p.choose('EMPTY');
  await p.click('cancel');
  assert.match(lastCancel(p).options.headers['Idempotency-Key'], UUID4);
  const q = await shown(EMPLOYER, { crypto: {} });
  await q.click('prepare'); await q.choose('EMPTY');
  await q.click('cancel');
  assert.equal(q.cancels().length, 0);
  assert.match(q.text('notice'), /요청 키를 만들 수 없습니다/);
});

test('로그인 메뉴(farm-login.html 실행): 전체 취소 링크 기본 숨김·고용주만 표시, CSS display:block 선택자 포함(순서 무관)', async () => {
  const script = LOGIN.match(/<script>([\s\S]*?)<\/script>/)[1];
  assert.ok(LOGIN.includes('<a href="/demo/work-cancel-all" id="cancel-all-link" hidden>'));
  const style = LOGIN.match(/<style\b[^>]*>([\s\S]*?)<\/style>/)[1];
  const selectors = [...style.matchAll(/([^{}]+)\{([^{}]*)\}/g)].filter(m => /(?:^|;)\s*display\s*:\s*block\s*(?:;|$)/.test(m[2]))
    .flatMap(m => m[1].split(',').map(s => s.trim()));
  assert.ok(selectors.includes('#cancel-all-link'));
  for (const [account, hidden] of [[EMPLOYER, false], [WORKER, true], [null, true]]) {
    const server = { handle: url => {
      if (url === '/api/auth/me') return account ? { status: 200, body: { ...account, nationalityType: null } } : { status: 401 };
      throw new Error('unexpected ' + url);
    } };
    const h = harness(script, server, { initial: { 'cancel-all-link': { hidden: true } } });
    await settle();
    assert.equal(h.get('cancel-all-link').hidden, hidden, String(account?.role));
  }
});
