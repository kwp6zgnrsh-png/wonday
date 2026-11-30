// farm-recruitment-close.html(로그인 메뉴 1건은 farm-login.html)의 인라인 스크립트 원문을 node:vm에서 실행한다 (node 내장 node:test).
// document·window·fetch·crypto는 가짜이고, 상태를 가진 가짜 서버가 WORK-05 응답을 흉내 낸다. 가짜 계정은 스크립트 실행(초기 /me) 전에 정한다.
// 실제 브라우저·Spring 서버·세션·CSRF 검증·Security 체인·DB는 없다. 가짜 서버의 판단은 실제 API 검증이 아니다.
// 가짜 DOM의 fire()는 disabled 버튼도 실행하므로, 비활성 상태 확인과 별도로 "눌러도 요청이 나가지 않음"을 확인한다.
// 실행 (farm-api 폴더): node --test docs/verification/2026-11-30-work-05-recruitment-close/recruitment-close-page.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { createHash } from 'node:crypto';
import path from 'node:path';
import vm from 'node:vm';

const here = path.dirname(fileURLToPath(import.meta.url));
const resource = name => readFileSync(path.resolve(here, '../../../src/main/resources/demo/' + name), 'utf8');
const SCRIPT = resource('farm-recruitment-close.html').match(/<script>([\s\S]*?)<\/script>/)[1];
const LOGIN = resource('farm-login.html');
const EMPLOYER = { id: 10, name: '가상 고용주', role: 'EMPLOYER' };
const OTHER = { id: 11, name: '다른 가상 고용주', role: 'EMPLOYER' };
const WORKER = { id: 123, name: '가상 근로자', role: 'WORKER' };
const P = 4601;
const UUID4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const settle = async () => { for (let i = 0; i < 80; i++) await new Promise(r => setImmediate(r)); };
const plain = value => JSON.parse(JSON.stringify(value));
const TYPES = ['NORMAL', 'TARGET_CHANGED', 'EMPTY', 'ALL_CANCELLED', 'STARTED'];
const reverseKeys = value => Array.isArray(value) ? value.map(reverseKeys)
  : value && typeof value === 'object' ? Object.fromEntries(Object.keys(value).reverse().map(k => [k, reverseKeys(value[k])])) : value;

function makeDom(forbidden) {
  class El {
    constructor(tag, id = '') { Object.assign(this, { tagName: tag, id, children: [], textContent: '', disabled: false, hidden: false,
      dataset: {}, listeners: {}, _value: '', parent: null, className: '' }); }
    addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
    fire(type) { (this.listeners[type] ?? []).forEach(fn => fn({ preventDefault() {} })); }
    replaceChildren(...items) { this.children = []; this.append(...items); }
    append(...items) { for (const item of items) { item.parent = this; this.children.push(item); } }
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
  const s = { account: EMPLOYER, csrfIssued: 0, lastToken: null, receipts: {}, closures: [], closureSeq: 900, prepared: 0, clock: 0 };
  const item = (applicationId, workerId, applicationStatus, assignmentId, workStatus) =>
    ({ applicationId, workerId, applicationRound: 1, applicationStatus, notSelectedReasonCode: null, closureId: null, assignmentId, workStatus });
  s.days = {
    501: { status: 'OPEN', closureId: null, items: [item(8001, 11, 'SELECTED', 7001, 'CONFIRMED'), item(8002, 12, 'SELECTED', 7002, 'CONFIRMED'),
      item(8003, 13, 'SELECTED', 7003, 'CANCELLED'), item(8004, 14, 'PENDING', null, 'PENDING')] },
    502: { status: 'OPEN', closureId: null, items: [item(8011, 11, 'SELECTED', 7011, 'CONFIRMED'), item(8012, 12, 'PENDING', null, 'PENDING')] },
    503: { status: 'OPEN', closureId: null, items: [] },
    504: { status: 'OPEN', closureId: null, items: [item(8031, 11, 'SELECTED', 7031, 'CANCELLED'), item(8032, 12, 'SELECTED', 7032, 'CANCELLED')] },
    505: { status: 'OPEN', closureId: null, items: [item(8041, 11, 'SELECTED', 7041, 'CONFIRMED')] }
  };
  const dates = { 501: '2026-12-02', 502: '2026-12-03', 503: '2026-12-04', 504: '2026-12-05', 505: '2026-11-29' };
  s.version = id => sha({ id, status: s.days[id].status, closureId: s.days[id].closureId, items: s.days[id].items });
  s.cases = () => TYPES.map((scenario, i) => ({ scenario, label: scenario + ' 시연 사례', workScheduleId: 501 + i, workDate: dates[501 + i], recruitmentStatus: 'OPEN' }));
  const error = (status, code, message) => ({ status, body: { code, message } });
  const confirmed = id => s.days[id].items.filter(x => x.assignmentId !== null && x.workStatus !== 'CANCELLED').length;
  const pending = id => s.days[id].items.filter(x => x.workStatus === 'PENDING').length;
  const view = x => ({ applicationId: x.applicationId, workerId: x.workerId, applicationRound: x.applicationRound,
    applicationStatus: x.applicationStatus, assignmentId: x.assignmentId, workStatus: x.workStatus });
  s.handle = (url, options) => {
    const method = options.method || 'GET';
    if (url === '/api/auth/me') return s.account ? { status: 200, body: s.account } : { status: 401, body: { code: 'UNAUTHORIZED' } };
    if (url === '/api/auth/csrf') {
      s.lastToken = 'csrf-SECRET-' + (++s.csrfIssued);
      return { status: 200, body: { headerName: 'X-CSRF-TOKEN', parameterName: '_csrf', token: s.lastToken } };
    }
    const csrfOk = options.headers?.['X-CSRF-TOKEN'] === s.lastToken;
    if (url === '/demo/api/recruitment-close/fixtures' && method === 'POST') {
      if (!csrfOk) return { status: 403, body: { code: 'CSRF' } };
      s.prepared++;
      return { status: 201, body: { created: true, jobPostingId: P, cases: s.cases() } };
    }
    let m = url.match(/^\/demo\/api\/recruitment-close\/fixtures\/(\d+)\/schedules\/(\d+)\/(pending|selection)$/);
    if (m && method === 'POST') {
      if (!csrfOk) return { status: 403, body: { code: 'CSRF' } };
      const id = Number(m[2]);
      if (id !== 502) return error(404, 'DEMO_FIXTURE_NOT_FOUND', '본인의 명단 변경용 시연 일정만 사용할 수 있습니다.');
      if (m[3] === 'pending') {
        s.days[502].items.push(item(8099, 99, 'PENDING', null, 'PENDING'));
        return { status: 200, body: { changed: true, jobPostingId: P, workScheduleId: 502, applicationId: 8099, status: 'PENDING', assignmentId: null } };
      }
      Object.assign(s.days[502].items[1], { applicationStatus: 'SELECTED', assignmentId: 7012, workStatus: 'CONFIRMED' });
      return { status: 200, body: { changed: true, jobPostingId: P, workScheduleId: 502, applicationId: 8012, status: 'SELECTED', assignmentId: 7012 } };
    }
    m = url.match(/^\/demo\/api\/recruitment-close\/postings\/(\d+)\/schedules\/(\d+)\/history$/);
    if (m && method === 'GET') {
      const id = Number(m[2]), day = s.days[id];
      if (Number(m[1]) !== P || !day) return error(404, 'WORK_SCHEDULE_NOT_FOUND', '본인 공고의 일정을 찾을 수 없습니다.');
      return { status: 200, body: { jobPostingId: P, workScheduleId: id, recruitmentStatus: day.status,
        currentClosureId: day.status === 'CLOSED' ? day.closureId : null,
        items: s.closures.filter(c => c.scheduleId === id).map(({ scheduleId, ...rest }) => plain(rest)),
        applications: day.items.map(x => plain(x)) } };
    }
    m = url.match(/^\/api\/job-postings\/(\d+)\/schedules\/(\d+)\/recruitment-close(\/preview)?$/);
    if (m) {
      const id = Number(m[2]), day = s.days[id];
      if (Number(m[1]) !== P || !day) return error(404, 'WORK_SCHEDULE_NOT_FOUND', '본인 공고의 일정을 찾을 수 없습니다.');
      if (m[3] && method === 'GET') {
        return { status: 200, body: { jobPostingId: P, workScheduleId: id, workDate: dates[id], recruitmentStatus: day.status,
          targetsVersion: s.version(id), confirmedCount: confirmed(id), pendingCount: pending(id), items: day.items.map(view) } };
      }
      if (!m[3] && method === 'POST') {
        if (!csrfOk || options.headers['Content-Type'] !== 'application/json') return { status: 403, body: { code: 'CSRF' } };
        const key = options.headers['Idempotency-Key'];
        if (typeof key !== 'string' || !UUID4.test(key)) return error(400, 'INVALID_REQUEST', '요청 키 오류');
        const body = JSON.parse(options.body);
        const fp = sha({ id, body });
        const receipt = s.receipts[key];
        if (receipt) return receipt.fp === fp ? { status: 200, body: plain(receipt.response) }
          : error(409, 'IDEMPOTENCY_KEY_CONFLICT', '성공한 요청 키에 다른 내용을 보낼 수 없습니다.');
        if (body.expectedTargetsVersion !== s.version(id)) return error(409, 'TARGETS_CHANGED', '지원자 명단이 변경되었습니다.');
        let notSelected = 0;
        if (day.status !== 'CLOSED') {
          const closureId = ++s.closureSeq;
          const closedAt = '2026-11-30T10:00:0' + (s.clock++) + '.123456+09:00';
          for (const x of day.items) if (x.workStatus === 'PENDING') {
            Object.assign(x, { applicationStatus: 'NOT_SELECTED', workStatus: 'NOT_SELECTED', notSelectedReasonCode: 'RECRUITMENT_CLOSED', closureId });
            notSelected++;
          }
          s.closures.push({ closureId, employerId: s.account.id, previousStatus: day.status, closedAt, confirmedCount: confirmed(id), notSelectedCount: notSelected, scheduleId: id });
          day.status = 'CLOSED'; day.closureId = closureId;
        }
        const current = s.closures.find(c => c.closureId === day.closureId);
        const response = { jobPostingId: P, workScheduleId: id, recruitmentStatus: 'CLOSED', closureId: current?.closureId ?? null,
          closedAt: current?.closedAt ?? null, confirmedCount: confirmed(id), notSelectedCount: notSelected };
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
  const fakeCrypto = crypto !== undefined ? crypto : { randomUUID: () => {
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
  if (crypto === null) delete context.crypto;
  for (const [id, values] of Object.entries(initial)) Object.assign(get(id), values);
  vm.createContext(context);
  vm.runInContext(script, context);
  return { els, get, calls, overrides, held, forbidden, windowListeners };
}

const isClose = (url, options = {}) => options.method === 'POST' && /\/recruitment-close$/.test(url);
const isHistory = url => /\/history$/.test(url);
function page(account = EMPLOYER, options = {}) {
  const server = fakeServer();
  server.account = account;
  const h = harness(SCRIPT, server, { ...options, initial: { 'mutation-area': { hidden: true } } });
  const p = {
    ...h, server, el: h.get,
    once(match, reply) { h.overrides.push({ match: typeof match === 'string' ? (url => url === match) : match, reply }); },
    hide: async () => { h.windowListeners.pagehide.forEach(fn => fn()); await settle(); },
    click: async id => { h.get(id).fire('click'); await settle(); },
    row: scenario => h.get('cases').children.find(r => r.children[0]?.textContent.startsWith(scenario + ' ')),
    choose: async scenario => { p.row(scenario).children[2].children[0].fire('click'); await settle(); },
    urls: () => h.calls.map(c => (c.options.method || 'GET') + ' ' + c.url),
    closes: () => h.calls.filter(c => isClose(c.url, c.options)),
    histories: () => h.calls.filter(c => isHistory(c.url)),
    text: id => h.get(id).textContent,
    rows: id => h.get(id).children.map(r => r.children.map(c => c.textContent)),
    allText: () => Object.values(h.els).map(e => e.allText).join('\n')
  };
  return p;
}
async function shown(account = EMPLOYER, options) { const p = page(account, options); await settle(); return p; }
async function prepared(scenario = 'NORMAL', options) { const p = await shown(EMPLOYER, options); await p.click('prepare'); if (scenario) await p.choose(scenario); return p; }
const lastClose = p => p.closes().at(-1);
const route = id => '/api/job-postings/' + P + '/schedules/' + id + '/recruitment-close';
const actionIds = ['refresh', 'history-refresh', 'close', 'replay', 'retry', 'add-pending', 'add-selection'];

test('진입: 고용주 /me 확인 후 준비만 활성, 나머지 비활성, 금지 API 없음', async () => {
  const p = await shown();
  assert.deepEqual(p.urls(), ['GET /api/auth/me']);
  assert.equal(p.el('prepare').disabled, false);
  for (const id of actionIds) assert.equal(p.el(id).disabled, true, id);
  assert.match(p.text('account'), /고용주 가상 고용주 · 회원 ID 10/);
  assert.deepEqual(p.forbidden, []);
});

test('익명(401)·근로자: 준비·마감 불가, 안내, 눌러도 CSRF·POST 없음', async () => {
  for (const account of [null, WORKER]) {
    const p = await shown(account);
    assert.match(p.text('notice'), /고용주 로그인 세션이 필요합니다/);
    assert.match(p.text('account'), /고용주로 로그인한 뒤/);
    for (const id of ['prepare', ...actionIds]) assert.equal(p.el(id).disabled, true, id);
    await p.click('prepare'); await p.click('close');
    assert.equal(p.calls.filter(c => c.url !== '/api/auth/me').length, 0, String(account?.role));
  }
});

test('준비: CSRF → /me → POST(토큰 헤더), 다섯 사례·서버 라벨·근무일 표시, 준비 POST 1회', async () => {
  const p = await shown();
  await p.click('prepare');
  const seq = p.urls(), at = seq.indexOf('POST /demo/api/recruitment-close/fixtures');
  assert.deepEqual(seq.slice(at - 2, at + 2), ['GET /api/auth/csrf', 'GET /api/auth/me', 'POST /demo/api/recruitment-close/fixtures', 'GET /api/auth/me']);
  const post = p.calls[at];
  assert.equal(post.options.headers['X-CSRF-TOKEN'], p.server.lastToken);
  assert.equal(post.options.credentials, 'same-origin');
  assert.equal(post.options.cache, 'no-store');
  assert.deepEqual(p.el('cases').children.map(r => r.children[0].textContent.split(' ')[0]), TYPES);
  assert.equal(p.rows('cases')[0][1], '2026-12-02 · #501');
  assert.match(p.text('notice'), /HTTP 201 · 새 시연 세트 준비 완료/);
  assert.equal(p.server.prepared, 1);
  assert.equal(p.closes().length, 0, '준비가 마감을 자동 실행하지 않음');
});

test('준비 응답 검증: 누락·중복·알 수 없는 사례·잘못된 ID·빈 라벨·날짜·상태 → 거절, 이전 정상 표도 비움, 자동 재준비 없음', async () => {
  const bad = [
    s => s.cases().slice(0, 4),
    s => [...s.cases(), { ...s.cases()[0], workScheduleId: 599 }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[0], workScheduleId: 599 }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[4], scenario: 'REOPENED' }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[4], workScheduleId: 0 }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[4], label: '  ' }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[4], workDate: '2026/11/29' }],
    s => [...s.cases().slice(0, 4), { ...s.cases()[4], recruitmentStatus: 'UNKNOWN' }],
    s => [...s.cases().slice(0, 4), null]];
  for (const make of bad) {
    const p = await prepared('NORMAL');
    assert.equal(p.el('cases').children.length, 5);
    p.once('/demo/api/recruitment-close/fixtures', { status: 201, body: { created: true, jobPostingId: P, cases: make(p.server) } });
    await p.click('prepare');
    assert.equal(p.el('cases').children.length, 0);
    assert.equal(p.el('roster').children.length, 0);
    assert.equal(p.el('targets').value, '');
    assert.match(p.text('notice'), /시연 사례가 누락·중복되었거나 올바르지 않습니다\. 자동으로 다시 준비하지 않습니다/);
    assert.equal(p.el('close').disabled, true);
    await settle();
    assert.equal(p.calls.filter(c => c.url === '/demo/api/recruitment-close/fixtures').length, 2);
  }
});

test('날짜 선택: 사전 조회·저장 이력 GET, 확정·대기 인원·상태·확인값·명단 표시, 이력 0건, 마감 버튼만 활성', async () => {
  const p = await prepared('NORMAL');
  assert.ok(p.urls().includes('GET ' + route(501) + '/preview'));
  assert.ok(p.urls().includes('GET /demo/api/recruitment-close/postings/' + P + '/schedules/501/history'));
  assert.equal(p.text('counts'), '유지할 확정 근무 2명 · 미선정 처리할 현재 대기 1명');
  assert.match(p.text('selected'), /공고 #4601 · 일정 #501 · 2026-12-02 · 모집 중/);
  assert.equal(p.el('targets').value, p.server.version(501));
  assert.deepEqual(p.rows('roster').map(r => r[3]), ['7001 · 정상 확정', '7002 · 정상 확정', '7003 · 취소', '없음 · 지원 대기']);
  assert.match(p.text('history-note'), /HTTP 200 · 저장된 마감 이력 0건 · 현재 일반 마감 ID 없음 · 모집 상태 모집 중/);
  assert.match(p.text('preservation'), /아직 이 화면에서 받은 일반 마감 성공 이력이 없습니다/);
  assert.equal(p.el('close').disabled, false);
  assert.equal(p.el('replay').disabled, true);
  assert.equal(p.el('retry').disabled, true);
  assert.equal(p.el('mutation-area').hidden, true);
  assert.equal(p.el('add-pending').disabled, true);
});

test('마감 200: 정식 WORK-05 경로·CSRF 토큰·UUID v4 키·JSON 본문(확인값만), 응답·이력 ID·시각·미선정 표시, 이력 자동 재조회', async () => {
  const p = await prepared('NORMAL');
  const version = p.el('targets').value;
  const historyBefore = p.histories().length;
  await p.click('close');
  const post = lastClose(p);
  assert.equal(post.url, route(501));
  assert.equal(post.options.method, 'POST');
  assert.equal(post.options.headers['X-CSRF-TOKEN'], p.server.lastToken);
  assert.match(post.options.headers['Idempotency-Key'], UUID4);
  assert.equal(post.options.headers['Content-Type'], 'application/json');
  assert.deepEqual(JSON.parse(post.options.body), { expectedTargetsVersion: version });
  assert.equal(p.el('request-key').value, post.options.headers['Idempotency-Key']);
  assert.equal(p.text('post-status'), 'HTTP 200 · 유지한 확정 2명 · 이번 미선정 1명 · 마감 이력 #901');
  assert.equal(p.el('post-status').dataset.error, 'false');
  assert.match(p.text('result'), /"closedAt": "2026-11-30T10:00:00\.123456\+09:00"/);
  assert.equal(p.histories().length, historyBefore + 1);
  assert.deepEqual(p.rows('history'), [['901', '2026-11-30T10:00:00.123456+09:00', '10', '모집 중', '2명 · 1명']]);
  const pendingRow = p.rows('applications').find(r => r[0].startsWith('8004'));
  assert.deepEqual(pendingRow, ['8004 · 1회차', '미선정', '모집 마감', '901', '없음 · 미선정']);
  assert.deepEqual(p.rows('applications').filter(r => /^800[123]/.test(r[0])).map(r => r[4]), ['7001 · 정상 확정', '7002 · 정상 확정', '7003 · 취소']);
  assert.match(p.text('history-note'), /이력 1건 · 현재 일반 마감 ID 901 · 모집 상태 마감/);
  assert.match(p.text('preservation'), /최초 마감 ID·시각 유지/);
  assert.match(p.text('preservation'), /기존 확정 근무 ID·상태 유지/);
  assert.equal(p.el('close').disabled, true, '성공 후 최신 조회 전 새 마감 차단');
  assert.equal(p.el('replay').disabled, false);
  assert.equal(p.el('retry').disabled, true);
});

test('동일 재요청: 최초 키·본문·이전 확인값 그대로, 최신 조회 후에도 본문 불변, 200 최초 결과와 동일, 이력 1건 보존', async () => {
  const p = await prepared('NORMAL');
  await p.click('close');
  const first = lastClose(p);
  await p.click('refresh');
  assert.notEqual(p.el('targets').value, JSON.parse(first.options.body).expectedTargetsVersion);
  assert.equal(p.text('counts'), '유지할 확정 근무 2명 · 미선정 처리할 현재 대기 0명');
  await p.click('replay');
  const again = lastClose(p);
  assert.equal(p.closes().length, 2);
  assert.equal(again.options.headers['Idempotency-Key'], first.options.headers['Idempotency-Key']);
  assert.equal(again.options.body, first.options.body);
  assert.notEqual(again.options.headers['X-CSRF-TOKEN'], first.options.headers['X-CSRF-TOKEN'], 'CSRF 토큰은 매번 새로 조회');
  assert.match(p.text('post-status'), /이번 미선정 1명 · 마감 이력 #901 · 최초 결과와 동일/);
  assert.match(p.text('notice'), /동일 요청 200 · 최초 성공 응답을 그대로 반환했습니다/);
  assert.equal(p.el('notice').dataset.error, 'false');
  assert.equal(p.rows('history').length, 1);
  assert.match(p.text('preservation'), /최초 마감 후 이력 건수·내용 유지/);
  assert.equal(p.server.closures.length, 1);
});

test('응답 비교는 JSON 필드 순서에 의존하지 않음: 같은 값·역순 키는 동일, 값이 다르면 다름 경고', async () => {
  const p = await prepared('NORMAL');
  await p.click('close');
  p.once(isClose, (url, options) => { const r = p.server.handle(url, options); return { status: r.status, body: reverseKeys(r.body) }; });
  await p.click('replay');
  assert.match(p.text('post-status'), /최초 결과와 동일/);
  p.once(isClose, (url, options) => { const r = p.server.handle(url, options); return { status: 200, body: { ...r.body, confirmedCount: 3 } }; });
  await p.click('replay');
  assert.match(p.text('post-status'), /최초 결과와 다름 — 확인 필요/);
  assert.equal(p.el('notice').dataset.error, 'true');
});

test('이미 CLOSED에 새 요청: 최신 조회 후 새 키, 200·미선정 0명·기존 이력 ID 유지, 이력 건수 유지', async () => {
  const p = await prepared('NORMAL');
  await p.click('close');
  const firstKey = lastClose(p).options.headers['Idempotency-Key'];
  await p.click('refresh');
  assert.equal(p.el('close').disabled, false);
  await p.click('close');
  const second = lastClose(p);
  assert.notEqual(second.options.headers['Idempotency-Key'], firstKey);
  assert.match(second.options.headers['Idempotency-Key'], UUID4);
  assert.deepEqual(JSON.parse(second.options.body), { expectedTargetsVersion: p.el('targets').value });
  assert.equal(p.text('post-status'), 'HTTP 200 · 유지한 확정 2명 · 이번 미선정 0명 · 마감 이력 #901');
  assert.equal(p.rows('history').length, 1);
  assert.match(p.text('preservation'), /최초 마감 ID·시각 유지/);
  assert.equal(p.server.closures.length, 1);
  // 이후 동일 재요청은 마지막 성공(두 번째) 요청의 키를 사용한다
  await p.click('replay');
  assert.equal(lastClose(p).options.headers['Idempotency-Key'], second.options.headers['Idempotency-Key']);
});

test('명단 변경 409(대기자 추가): 이전 확인값 유지 → 409 TARGETS_CHANGED, 최신 조회 전 새 마감 차단, 조회 후 새 키 200', async () => {
  const p = await prepared('TARGET_CHANGED');
  assert.equal(p.el('mutation-area').hidden, false);
  assert.equal(p.el('add-pending').disabled, false);
  const old = p.el('targets').value;
  await p.click('add-pending');
  const mutation = p.calls.find(c => c.url.endsWith('/schedules/502/pending'));
  assert.equal(mutation.options.headers['X-CSRF-TOKEN'], p.server.lastToken);
  assert.match(p.text('mutation-note'), /명단을 변경했습니다\. 이전 확인값을 유지했습니다/);
  assert.equal(p.el('targets').value, old);
  await p.click('close');
  const rejected = lastClose(p);
  assert.deepEqual(JSON.parse(rejected.options.body), { expectedTargetsVersion: old });
  assert.match(p.text('post-status'), /HTTP 409 · TARGETS_CHANGED/);
  assert.equal(p.el('post-status').dataset.error, 'true');
  assert.match(p.text('notice'), /최신 명단을 다시 확인한 뒤 새 요청을 보내세요/);
  assert.equal(p.el('close').disabled, true);
  assert.equal(p.el('replay').disabled, true, '성공 이력이 없으므로 재요청 없음');
  assert.equal(p.server.closures.length, 0);
  await p.click('close');
  assert.equal(p.closes().length, 1, '최신 조회 전에는 눌러도 새 POST 없음');
  await p.click('refresh');
  await p.click('close');
  const accepted = lastClose(p);
  assert.notEqual(accepted.options.headers['Idempotency-Key'], rejected.options.headers['Idempotency-Key']);
  assert.notEqual(JSON.parse(accepted.options.body).expectedTargetsVersion, old);
  assert.equal(p.text('post-status'), 'HTTP 200 · 유지한 확정 1명 · 이번 미선정 2명 · 마감 이력 #901');
});

test('명단 변경 409(새 선정): 선정 보조 후 이전 확인값으로 409, 마감 이력 없음', async () => {
  const p = await prepared('TARGET_CHANGED');
  await p.click('add-selection');
  assert.ok(p.calls.some(c => c.url.endsWith('/schedules/502/selection') && c.options.method === 'POST'));
  await p.click('close');
  assert.match(p.text('post-status'), /HTTP 409 · TARGETS_CHANGED/);
  assert.equal(p.server.closures.length, 0);
});

test('명단 변경 보조 버튼은 명단 변경 사례·OPEN·최신 조회 상태에서만 활성', async () => {
  const p = await prepared('NORMAL');
  assert.equal(p.el('add-pending').disabled, true);
  assert.equal(p.el('add-selection').disabled, true);
  await p.choose('TARGET_CHANGED');
  assert.equal(p.el('add-selection').disabled, false);
  await p.click('refresh');
  await p.click('close');
  assert.equal(p.el('add-pending').disabled, true, '마감 후(stale) 비활성');
  await p.click('refresh');
  assert.equal(p.el('add-pending').disabled, true, 'CLOSED 상태 비활성');
});

test('이력 GET 실패: 마감 POST 성공·응답 유지, 결과 불명 아님, 직전 정상 이력 표 보존, 별도 안내', async () => {
  const p = await prepared('NORMAL');
  await p.click('close');
  assert.equal(p.rows('history').length, 1);
  const beforeRows = p.rows('history'), beforeApps = p.rows('applications');
  p.once(isHistory, { status: 503, body: { code: 'SERVICE_UNAVAILABLE', message: '일시 장애' } });
  await p.click('replay');
  assert.match(p.text('post-status'), /^HTTP 200 · .*최초 결과와 동일/);
  assert.match(p.text('notice'), /동일 요청 200/);
  assert.match(p.text('history-note'), /이력 조회 실패 · HTTP 503 · SERVICE_UNAVAILABLE .*이미 받은 마감 결과는 유지합니다\. 표는 직전 조회 결과입니다/);
  assert.equal(p.el('history-note').dataset.error, 'true');
  assert.deepEqual(p.rows('history'), beforeRows);
  assert.deepEqual(p.rows('applications'), beforeApps);
  assert.equal(p.el('retry').disabled, true);
  assert.equal(p.el('replay').disabled, false);
  // 첫 마감 직후 이력 GET이 통신 오류여도 성공은 유지
  const q = await prepared('EMPTY');
  q.once(isHistory, new TypeError('network'));
  await q.click('close');
  assert.equal(q.text('post-status'), 'HTTP 200 · 유지한 확정 0명 · 이번 미선정 0명 · 마감 이력 #901');
  assert.match(q.text('history-note'), /이력 조회 실패/);
  assert.equal(q.el('retry').disabled, true);
  assert.equal(q.el('replay').disabled, false);
});

test('이력 다시 조회: 성공 시 갱신, 형식 오류·통신 오류 시 직전 표 보존', async () => {
  const p = await prepared('NORMAL');
  await p.click('close');
  const rows = p.rows('history');
  p.once(isHistory, (url, options) => { const r = p.server.handle(url, options); return { status: 200, body: { ...r.body, items: [...r.body.items, r.body.items[0]] } }; });
  await p.click('history-refresh');
  assert.match(p.text('history-note'), /저장 이력 응답 형식을 확인해 주세요/);
  assert.deepEqual(p.rows('history'), rows);
  p.once(isHistory, new TypeError('network'));
  await p.click('history-refresh');
  assert.match(p.text('history-note'), /이력 조회 실패/);
  assert.deepEqual(p.rows('history'), rows);
  await p.click('history-refresh');
  assert.equal(p.el('history-note').dataset.error, 'false');
  assert.equal(p.closes().length, 1, '이력 조회는 마감 POST를 보내지 않음');
});

test('POST 결과 불명(통신 오류): 같은 키·본문 보관, 재전송만 활성, 자동 POST 재시도 없음, 재전송으로 200', async () => {
  const p = await prepared('NORMAL');
  p.once(isClose, new TypeError('network down'));
  await p.click('close');
  const lost = lastClose(p);
  assert.match(p.text('notice'), /「응답 불명 요청 그대로 재전송」으로 같은 요청의 결과를 확인해 주세요/);
  assert.equal(p.el('retry').disabled, false);
  for (const id of ['close', 'replay', 'prepare', 'refresh', 'history-refresh']) assert.equal(p.el(id).disabled, true, id);
  assert.ok(p.el('cases').children.every(r => r.children[2].children[0].disabled));
  await settle(); await settle();
  assert.equal(p.closes().length, 1, '자동 재시도 없음');
  await p.click('retry');
  const resent = lastClose(p);
  assert.equal(resent.options.headers['Idempotency-Key'], lost.options.headers['Idempotency-Key']);
  assert.equal(resent.options.body, lost.options.body);
  assert.equal(p.text('post-status'), 'HTTP 200 · 유지한 확정 2명 · 이번 미선정 1명 · 마감 이력 #901');
  assert.equal(p.el('retry').disabled, true);
  assert.equal(p.el('replay').disabled, false);
});

test('POST 결과 불명(읽을 수 없는 응답·예상과 다른 200 형식)도 보관·재전송 대상', async () => {
  const p = await prepared('NORMAL');
  p.once(isClose, { status: 200, raw: '<html>proxy</html>' });
  await p.click('close');
  assert.equal(p.el('retry').disabled, false);
  assert.match(p.text('notice'), /JSON 응답을 읽지 못했습니다/);
  const q = await prepared('NORMAL');
  q.once(isClose, { status: 200, body: { jobPostingId: P, workScheduleId: 501, recruitmentStatus: 'CLOSED', closureId: null, closedAt: null, confirmedCount: 2, notSelectedCount: 1 } });
  await q.click('close');
  assert.match(q.text('notice'), /성공 응답 형식이 예상과 다릅니다/);
  assert.equal(q.el('retry').disabled, false);
  assert.equal(q.el('replay').disabled, true);
});

test('POST 전 CSRF 실패는 결과 불명과 구분: POST 없음, 재전송 비활성, 같은 명단으로 다시 마감 가능', async () => {
  const p = await prepared('NORMAL');
  p.once('/api/auth/csrf', { status: 500, body: {} });
  await p.click('close');
  assert.equal(p.closes().length, 0);
  assert.equal(p.text('notice'), 'CSRF 토큰을 받지 못했습니다. 로그인 상태를 확인해 주세요.');
  assert.equal(p.el('retry').disabled, true);
  assert.equal(p.el('close').disabled, false);
  p.once('/api/auth/csrf', { status: 200, body: { headerName: 'X-CSRF-TOKEN', token: '' } });
  await p.click('close');
  assert.equal(p.closes().length, 0);
  await p.click('close');
  assert.equal(p.closes().length, 1);
  assert.match(p.text('post-status'), /HTTP 200/);
});

test('결과 불명 재전송 중 CSRF 실패: 보관 요청 유지·재전송 계속 가능', async () => {
  const p = await prepared('NORMAL');
  p.once(isClose, new TypeError('network'));
  await p.click('close');
  const lost = lastClose(p);
  p.once('/api/auth/csrf', new TypeError('csrf network'));
  await p.click('retry');
  assert.equal(p.closes().length, 1);
  assert.equal(p.el('retry').disabled, false);
  assert.match(p.text('notice'), /응답 불명 요청 그대로 재전송/);
  await p.click('retry');
  assert.equal(lastClose(p).options.headers['Idempotency-Key'], lost.options.headers['Idempotency-Key']);
});

test('중복 클릭 차단: 응답 대기 중 마감·재요청·준비 비활성, 다시 눌러도 POST 1회', async () => {
  const p = await prepared('NORMAL');
  p.once(isClose, 'hold');
  p.el('close').fire('click'); await settle();
  assert.equal(p.closes().length, 1);
  for (const id of ['close', 'replay', 'prepare', 'refresh', 'retry']) assert.equal(p.el(id).disabled, true, id);
  p.el('close').fire('click'); await settle();
  p.el('prepare').fire('click'); await settle();
  assert.equal(p.closes().length, 1);
  assert.equal(p.calls.filter(c => c.url === '/demo/api/recruitment-close/fixtures').length, 1);
  p.held[0].resolve(); await settle();
  assert.match(p.text('post-status'), /HTTP 200/);
});

test('페이지 종료: 늦은 마감 응답·늦은 명단 응답을 반영하지 않음, 명단·키·응답 비움, 모두 비활성', async () => {
  const p = await prepared('NORMAL');
  p.once(isClose, 'hold');
  p.el('close').fire('click'); await settle();
  await p.hide();
  assert.equal(p.el('targets').value, '');
  assert.equal(p.el('request-key').value, '');
  assert.equal(p.el('cases').children.length, 0);
  p.held[0].resolve(); await settle();
  assert.equal(p.text('post-status'), '아직 마감을 요청하지 않았습니다.');
  assert.equal(p.text('result'), '결과 없음');
  assert.equal(p.el('history').children.length, 0);
  for (const id of ['prepare', ...actionIds]) assert.equal(p.el(id).disabled, true, id);
  const q = await prepared(null);
  q.once(url => url.endsWith('/preview'), 'hold');
  await q.choose('NORMAL');
  await q.hide();
  q.held[0].resolve(); await settle();
  assert.equal(q.el('roster').children.length, 0);
  assert.equal(q.el('targets').value, '');
  assert.equal(q.histories().length, 0);
});

test('계정 변경: 다른 고용주로 바뀌면 명단·키·응답·사례 비움, 이후 요청 차단', async () => {
  const p = await prepared('NORMAL');
  await p.click('close');
  p.server.account = OTHER;
  await p.click('refresh');
  assert.match(p.text('notice'), /계정이 변경되었습니다/);
  assert.equal(p.el('cases').children.length, 0);
  assert.equal(p.el('request-key').value, '');
  assert.equal(p.el('targets').value, '');
  assert.equal(p.text('result'), '결과 없음');
  for (const id of ['prepare', ...actionIds]) assert.equal(p.el(id).disabled, true, id);
  const before = p.closes().length;
  await p.click('replay');
  assert.equal(p.closes().length, before);
  // POST 응답 직후 계정이 바뀐 경우: 결과를 표시하지 않음
  const q = await prepared('NORMAL');
  q.once(isClose, (url, options) => { const r = q.server.handle(url, options); q.server.account = OTHER; return r; });
  await q.click('close');
  assert.equal(q.text('post-status'), '아직 마감을 요청하지 않았습니다.');
  assert.equal(q.el('retry').disabled, true);
});

test('다른 날짜 선택: 최초 응답 비교 기준·키·재요청 비움(저장 이력은 서버에 남음)', async () => {
  const p = await prepared('NORMAL');
  await p.click('close');
  await p.choose('EMPTY');
  assert.equal(p.el('request-key').value, '');
  assert.equal(p.el('replay').disabled, true);
  assert.equal(p.text('result'), '결과 없음');
  await p.choose('NORMAL');
  assert.equal(p.rows('history').length, 1);
  assert.match(p.text('preservation'), /아직 이 화면에서 받은 일반 마감 성공 이력이 없습니다/);
});

test('UUID v4: randomUUID 없으면 getRandomValues로 v4 생성, crypto 없으면 POST 없이 안내', async () => {
  const bytes = { getRandomValues: arr => { for (let i = 0; i < arr.length; i++) arr[i] = (i * 37 + 11) & 255; return arr; } };
  const p = await prepared('NORMAL', { crypto: bytes });
  await p.click('close');
  assert.match(lastClose(p).options.headers['Idempotency-Key'], UUID4);
  const q = await prepared('NORMAL', { crypto: null });
  await q.click('close');
  assert.equal(q.closes().length, 0);
  assert.match(q.text('notice'), /요청 키를 만들 수 없습니다/);
});

test('textContent 출력·저장소/로그 미사용·CSRF 토큰 비노출', async () => {
  const p = await shown();
  p.once('/demo/api/recruitment-close/fixtures', (url, options) => {
    const r = p.server.handle(url, options);
    r.body.cases[0].label = 'NORMAL <img src=x onerror=alert(1)>';
    return r;
  });
  await p.click('prepare');
  await p.choose('NORMAL');
  await p.click('close');
  await p.click('replay');
  assert.equal(p.rows('cases')[0][0], 'NORMAL <img src=x onerror=alert(1)>');
  assert.deepEqual(p.forbidden, []);
  assert.ok(p.server.csrfIssued >= 3);
  assert.ok(!p.allText().includes('csrf-SECRET'), 'CSRF 토큰이 화면에 없음');
  assert.ok(!p.allText().includes('X-CSRF-TOKEN'));
});

test('로그인 메뉴: 모집 마감 링크 기본 숨김·고용주만 표시, display:block 선택자 포함(순서 무관)', async () => {
  const script = LOGIN.match(/<script>([\s\S]*?)<\/script>/)[1];
  assert.ok(LOGIN.includes('<a href="/demo/recruitment-close" id="recruitment-close-link" hidden>'));
  const style = LOGIN.match(/<style\b[^>]*>([\s\S]*?)<\/style>/)[1];
  const selectors = [...style.matchAll(/([^{}]+)\{([^{}]*)\}/g)].filter(m => /(?:^|;)\s*display\s*:\s*block\s*(?:;|$)/.test(m[2]))
    .flatMap(m => m[1].split(',').map(s => s.trim()));
  assert.ok(selectors.includes('#recruitment-close-link'));
  assert.ok(selectors.includes('#cancel-all-link'));
  for (const [account, hidden] of [[EMPLOYER, false], [WORKER, true], [null, true]]) {
    const server = { handle: url => {
      if (url === '/api/auth/me') return account ? { status: 200, body: { ...account, nationalityType: null } } : { status: 401 };
      throw new Error('unexpected ' + url);
    } };
    const h = harness(script, server, { initial: { 'recruitment-close-link': { hidden: true }, 'cancel-all-link': { hidden: true } } });
    await settle();
    assert.equal(h.get('recruitment-close-link').hidden, hidden, String(account?.role));
    assert.equal(h.get('cancel-all-link').hidden, hidden, 'cancel-all ' + String(account?.role));
  }
});
