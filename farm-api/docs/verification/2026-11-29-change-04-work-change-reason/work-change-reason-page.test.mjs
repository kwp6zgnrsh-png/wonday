// farm-work-change-reason.html(로그인 메뉴 1건은 farm-login.html)의 인라인 스크립트 원문을 node:vm에서 실행한다 (node 내장 node:test).
// document·window·fetch는 가짜이고, 상태를 가진 가짜 서버가 CHANGE-04 응답을 흉내 낸다. 가짜 계정은 스크립트 실행(초기 /me) 전에 정한다.
// 실제 브라우저·Spring 서버·세션·CSRF 검증·Security 체인·DB는 없다. 가짜 서버의 판단은 실제 API 검증이 아니다.
// 실행 (farm-api 폴더): node --test docs/verification/2026-11-29-change-04-work-change-reason/work-change-reason-page.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import vm from 'node:vm';

const here = path.dirname(fileURLToPath(import.meta.url));
const resource = name => readFileSync(path.resolve(here, '../../../src/main/resources/demo/' + name), 'utf8');
const HTML = resource('farm-work-change-reason.html');
const SCRIPT = HTML.match(/<script>([\s\S]*?)<\/script>/)[1];
const LOGIN = resource('farm-login.html');
const EMPLOYER = { id: 10, name: '가상 고용주', role: 'EMPLOYER' };
const OTHER = { id: 11, name: '다른 가상 고용주', role: 'EMPLOYER' };
const WORKER = { id: 123, name: '가상 근로자', role: 'WORKER' };
const P = 4301;
const FIRST = '[CHANGE-04 시연] 최초 기상 사유';
const settle = async () => { for (let i = 0; i < 80; i++) await new Promise(r => setImmediate(r)); };
const plain = value => JSON.parse(JSON.stringify(value));

function makeDom(forbidden) {
  class El {
    constructor(tag, id = '') { Object.assign(this, { tagName: tag, id, children: [], textContent: '', disabled: false, hidden: false,
      checked: false, dataset: {}, listeners: {}, _value: '', parent: null, type: '' }); }
    addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
    fire(type) { (this.listeners[type] ?? []).forEach(fn => fn({ preventDefault() {} })); }
    replaceChildren(...items) { this.children = []; this.append(...items); }
    append(...items) { for (const item of items) { item.parent = this; this.children.push(item); } }
    prepend(item) { item.parent = this; this.children.unshift(item); }
    remove() { if (this.parent) this.parent.children = this.parent.children.filter(x => x !== this); }
    get lastElementChild() { return this.children.at(-1); }
    get value() { return this._value; }
    set value(v) { this._value = String(v); }
    focus() {}
    querySelector() { return new El('el'); } // farm-login.html의 form.querySelector('[type=submit]')용
    get allText() { return [this.textContent, this._value, ...this.children.map(c => c.allText)].join(' '); }
  }
  for (const name of ['innerHTML', 'outerHTML']) {
    Object.defineProperty(El.prototype, name, { get() { forbidden.push(name); return ''; }, set() { forbidden.push(name); } });
  }
  El.prototype.insertAdjacentHTML = function () { forbidden.push('insertAdjacentHTML'); };
  return { El };
}
const trap = (forbidden, name) => new Proxy({}, { get(_, prop) { forbidden.push(name + '.' + String(prop)); return () => {}; } });

function fakeServer() {
  const s = { account: EMPLOYER, prepared: 0, csrfIssued: 0, lastToken: null, clock: 0,
    changes: {
      7001: { changeId: 9001, changeType: 'CANCELLED', reasonCode: 'WEATHER', weatherReasonCode: 'RAIN', reasonDetail: FIRST,
        effectiveAt: '2026-11-28T09:00:00.123456+09:00', recordedAt: '2026-11-28T09:00:00.123456+09:00',
        updatedAt: '2026-11-28T09:00:00.123456+09:00', sourceVersion: '1' },
      7002: { changeId: 9002, changeType: 'EARLY_ENDED', reasonCode: 'WEATHER', weatherReasonCode: 'RAIN', reasonDetail: FIRST,
        effectiveAt: '2026-11-26T14:00:00+09:00', recordedAt: '2026-11-25T09:00:00.000001+09:00',
        updatedAt: '2026-11-25T09:00:00.000001+09:00', sourceVersion: '1' } },
    agreed: { 7001: '2026-11-30', 7002: '2026-11-26', 7003: '2026-12-01' } };
  const result = id => ({ assignmentId: id, agreedTimeZone: 'GMT+9', agreedStartAt: s.agreed[id] + 'T09:00:00+09:00',
    agreedEndAt: s.agreed[id] + 'T17:00:00+09:00', agreedBreakStartAt: s.agreed[id] + 'T12:00:00+09:00',
    agreedBreakEndAt: s.agreed[id] + 'T13:00:00+09:00', ...s.changes[id] });
  const error = (status, code, message) => ({ status, body: { code, message } });
  const norm = v => (v ?? '').trim() || null;
  s.result = result;
  s.puts = [];
  s.handle = (url, options) => {
    const method = options.method || 'GET';
    if (url === '/api/auth/me') return s.account ? { status: 200, body: s.account } : { status: 401 };
    if (url === '/api/auth/csrf') {
      s.lastToken = 'csrf-SECRET-' + (++s.csrfIssued);
      return { status: 200, body: { headerName: 'X-CSRF-TOKEN', parameterName: '_csrf', token: s.lastToken } };
    }
    const csrfOk = options.headers?.['X-CSRF-TOKEN'] === s.lastToken;
    if (url === '/demo/api/work-change-reason/fixtures' && method === 'POST') {
      if (!csrfOk) return { status: 403 };
      s.prepared++;
      return { status: s.prepared === 1 ? 201 : 200, body: { created: s.prepared === 1, jobPostingId: P, workerId: WORKER.id, cases: [
        { scenario: 'CANCELLED', label: '취소 기록 · 사유 보완·동일 내용·409', assignmentId: 7001, workScheduleId: 301, workStatus: 'CANCELLED' },
        { scenario: 'EARLY_ENDED', label: '과거 조기 종료 · 기한 없이 사유 보완', assignmentId: 7002, workScheduleId: 302, workStatus: 'EARLY_ENDED' },
        { scenario: 'NO_CHANGE', label: '변경 기록 없음 · 조회 404', assignmentId: 7003, workScheduleId: 303, workStatus: 'CONFIRMED' }] } };
    }
    let m = url.match(/^\/api\/work-assignments\/(\d+)\/change$/);
    if (m && method === 'GET') {
      const id = Number(m[1]);
      if (!s.agreed[id]) return error(404, 'WORK_ASSIGNMENT_NOT_FOUND', '확정 근무를 찾을 수 없습니다.');
      if (!s.changes[id]) return error(404, 'WORK_CHANGE_NOT_FOUND', '근무 변경 기록을 찾을 수 없습니다.');
      return { status: 200, body: result(id) };
    }
    m = url.match(/^\/api\/work-assignments\/(\d+)\/change\/reason$/);
    if (m && method === 'PUT') {
      if (!csrfOk || options.headers['Content-Type'] !== 'application/json') return { status: 403 };
      if (s.account?.role !== 'EMPLOYER') return error(403, 'EMPLOYER_ROLE_REQUIRED', '고용주 계정만 본인 공고의 변경 사유를 보완할 수 있습니다.');
      const id = Number(m[1]), body = JSON.parse(options.body), c = s.changes[id];
      s.puts.push({ id, body });
      if (typeof body.expectedSourceVersion !== 'string' || !['WEATHER', 'FARM_CIRCUMSTANCES', 'OTHER'].includes(body.reasonCode)
        || (body.reasonCode === 'WEATHER') !== (body.weatherReasonCode != null && body.weatherReasonCode !== '')
        || (body.weatherReasonCode != null && !['RAIN', 'WIND', 'HEAT', 'OTHER'].includes(body.weatherReasonCode)))
        return error(400, 'INVALID_REQUEST', '양수인 근무 ID·문자열 변경 버전과 올바른 사유를 입력해 주세요.');
      if (!c) return error(404, 'WORK_CHANGE_NOT_FOUND', '근무 변경 기록을 찾을 수 없습니다.');
      if (body.expectedSourceVersion !== c.sourceVersion)
        return error(409, 'WORK_CHANGE_VERSION_CONFLICT', '변경 기록이 수정되었습니다. 최신 내용을 확인한 뒤 다시 요청해 주세요.');
      const detail = norm(body.reasonDetail), weather = body.weatherReasonCode ?? null;
      if (c.reasonCode === body.reasonCode && c.weatherReasonCode === weather && norm(c.reasonDetail) === detail) return { status: 200, body: result(id) };
      s.clock++;
      Object.assign(c, { reasonCode: body.reasonCode, weatherReasonCode: weather, reasonDetail: detail,
        updatedAt: '2026-11-29T00:3' + s.clock + ':00.00000' + s.clock + '+09:00', sourceVersion: String(Number(c.sourceVersion) + 1) });
      return { status: 200, body: result(id) };
    }
    throw new Error('unexpected ' + method + ' ' + url);
  };
  return s;
}

function harness(script, server, initialHidden = {}) {
  const forbidden = [];
  const { El } = makeDom(forbidden);
  const els = {};
  const get = id => (els[id] ??= new El('el', id));
  const calls = [], overrides = [], held = [], windowListeners = {};
  const respond = spec => ({ ok: spec.status >= 200 && spec.status < 300, status: spec.status,
    json: async () => { if (spec.body === undefined) throw new SyntaxError('no json'); return JSON.parse(JSON.stringify(spec.body)); } });
  const all = () => { const out = []; const walk = el => { out.push(el); el.children.forEach(walk); }; Object.values(els).forEach(walk); return out; };
  const context = {
    document: { getElementById: get, querySelector: sel => get(sel.replace(/^#/, '')), createElement: tag => new El(tag),
      querySelectorAll: sel => {
        const attr = /^\[data-([a-z-]+)\]$/.exec(sel);
        if (!attr) throw new Error('unsupported selector ' + sel);
        const key = attr[1].replace(/-([a-z])/g, (_, c) => c.toUpperCase());
        return [...new Set(all())].filter(el => el.dataset[key] !== undefined);
      },
      write: () => forbidden.push('document.write'), get cookie() { forbidden.push('document.cookie'); return ''; } },
    window: { addEventListener(type, fn) { (windowListeners[type] ??= []).push(fn); }, location: { search: '' } },
    AbortController, URLSearchParams,
    console: trap(forbidden, 'console'), localStorage: trap(forbidden, 'localStorage'), sessionStorage: trap(forbidden, 'sessionStorage'),
    indexedDB: trap(forbidden, 'indexedDB'),
    fetch: (url, options = {}) => {
      const call = { url, options: plain({ ...options, signal: undefined }), signal: options.signal };
      calls.push(call);
      const index = overrides.findIndex(o => o.match(url, options));
      let spec;
      if (index >= 0) { spec = overrides[index].reply; overrides.splice(index, 1); } else spec = server.handle(url, options);
      if (spec === 'hold') return new Promise((resolve, reject) => held.push({ resolve: s => resolve(respond(s ?? server.handle(url, options))), reject, url }));
      return spec instanceof Error ? Promise.reject(spec) : Promise.resolve(respond(spec));
    }
  };
  for (const [id, value] of Object.entries(initialHidden)) get(id).hidden = value;
  vm.createContext(context);
  vm.runInContext(script, context);
  return { els, get, calls, overrides, held, forbidden, windowListeners };
}

// 가짜 계정은 스크립트 실행 전에 정한다(초기 /me 호출 순서 오류 방지).
function page(account = EMPLOYER) {
  const server = fakeServer();
  server.account = account;
  const h = harness(SCRIPT, server);
  const p = {
    ...h, server, el: h.get,
    once(match, reply) { h.overrides.push({ match: typeof match === 'string' ? (url => url === match) : match, reply }); },
    hide: async () => { h.windowListeners.pagehide.forEach(fn => fn()); await settle(); },
    click: async id => { h.get(id).fire('click'); await settle(); },
    input: async (id, value) => { h.get(id).value = value; h.get(id).fire('input'); await settle(); },
    change: async (id, value) => { h.get(id).value = value; h.get(id).fire('change'); await settle(); },
    check: async (id, value) => { h.get(id).checked = value; h.get(id).fire('change'); await settle(); },
    row: id => h.get('cases').children.find(r => r.children[1]?.textContent.includes('근무 ' + id)),
    choose: async id => { p.row(id).children[3].children[0].fire('click'); await settle(); },
    urls: () => h.calls.map(c => (c.options.method || 'GET') + ' ' + c.url),
    puts: () => h.calls.filter(c => c.options.method === 'PUT'),
    text: id => h.get(id).textContent,
    allText: () => Object.values(h.els).map(e => e.allText).join('\n')
  };
  return p;
}
async function shown(account = EMPLOYER) { const p = page(account); await settle(); return p; }
async function loaded(id = 7001) { const p = await shown(); await p.click('prepare'); await p.choose(id); return p; }
const lastPut = p => JSON.parse(p.puts().at(-1).options.body);
const writeButtons = ['save', 'same', 'stale', 'editor'];

test('진입: /me 1회만, 고용주는 준비·조회 활성, 편집·저장·이전 버전 버튼 비활성, 금지 API 없음', async () => {
  const p = await shown();
  assert.deepEqual(p.urls(), ['GET /api/auth/me']);
  assert.equal(p.el('prepare').disabled, false);
  assert.equal(p.el('load').disabled, false);
  for (const id of writeButtons) assert.equal(p.el(id).disabled, true, id);
  assert.match(p.text('account'), /가상 고용주 · 고용주 · 회원 ID 10/);
  assert.deepEqual(p.forbidden, []);
});

test('비로그인: 401 안내, 준비·조회·저장 불가', async () => {
  const p = await shown(null);
  assert.match(p.text('notice'), /로그인 화면에서 농업 계정으로 로그인해 주세요/);
  for (const id of ['prepare', 'load', 'assignment-id', ...writeButtons]) assert.equal(p.el(id).disabled, true, id);
  await p.click('prepare');
  assert.equal(p.calls.filter(c => c.url !== '/api/auth/me').length, 0);
});

test('근로자: 준비·수정 불가, 본인 근무 ID 조회는 정식 GET 200, 쓰기 클릭해도 CSRF·PUT 없음', async () => {
  const p = await shown(WORKER);
  assert.equal(p.el('prepare').disabled, true);
  await p.click('prepare');
  assert.equal(p.calls.filter(c => c.url === '/api/auth/csrf').length, 0);
  await p.input('assignment-id', '7001');
  await p.click('load');
  assert.ok(p.urls().includes('GET /api/work-assignments/7001/change'));
  assert.match(p.text('summary'), /변경 버전: 1/);
  for (const id of writeButtons) assert.equal(p.el(id).disabled, true, id);
  for (const id of ['save', 'same', 'stale']) await p.click(id);
  assert.equal(p.puts().length, 0);
  assert.equal(p.calls.filter(c => c.url === '/api/auth/csrf').length, 0);
});

test('시연 준비: CSRF 발급 → /me 재확인 → POST(헤더 토큰), 201 새 공고 / 200 재사용, 세 사례 표', async () => {
  const p = await shown();
  await p.click('prepare');
  const seq = p.urls();
  const post = seq.indexOf('POST /demo/api/work-change-reason/fixtures');
  assert.ok(post > 0);
  assert.equal(seq[post - 2], 'GET /api/auth/csrf');
  assert.equal(seq[post - 1], 'GET /api/auth/me');
  const call = p.calls.find(c => c.url === '/demo/api/work-change-reason/fixtures');
  assert.equal(call.options.headers['X-CSRF-TOKEN'], p.server.lastToken);
  assert.equal(call.options.credentials, 'same-origin');
  assert.equal(call.options.cache, 'no-store');
  assert.match(p.text('fixture-status'), /HTTP 201 · 새 공고 생성 · 공고 ID 4301 · 근로자 ID 123/);
  assert.equal(p.el('cases').children.length, 3);
  assert.match(p.row(7003).children[2].textContent, /정상 확정 · 변경 없음/);
  await p.click('prepare');
  assert.match(p.text('fixture-status'), /HTTP 200 · 기존 공고 재사용/);
  assert.equal(p.el('cases').children.length, 3);
});

test('사례 선택 → 정식 GET 호출, 요약·버전 자동 입력, 보존 표 5항목 유지', async () => {
  const p = await loaded(7001);
  assert.ok(p.urls().includes('GET /api/work-assignments/7001/change'));
  assert.equal(p.el('assignment-id').value, '7001');
  assert.equal(p.el('version').value, '1');
  assert.equal(p.el('reason').value, 'WEATHER');
  assert.equal(p.el('weather').value, 'RAIN');
  assert.equal(p.el('detail').value, FIRST);
  assert.match(p.text('summary'), /변경 ID: 9001\n변경 유형: 시작 전 취소\n약정 시간대: GMT\+9/);
  assert.match(p.text('summary'), /휴게 시작: 2026-11-30T12:00:00\+09:00/);
  const rows = p.el('preservation').children;
  assert.equal(rows.length, 5);
  assert.deepEqual(rows.map(r => r.children[0].textContent), ['확정 근무 ID', '변경 ID', '변경 유형', '발생 시각', '최초 기록 시각']);
  assert.ok(rows.every(r => r.children[3].textContent === '유지' && r.dataset.error === 'false'));
  for (const id of ['save', 'same', 'editor']) assert.equal(p.el(id).disabled, false, id);
  assert.equal(p.el('stale').disabled, true, '실제 변경 전 이전 버전 버튼 비활성');
});

test('실제 수정: 최신 버전 자동 전송·CSRF 헤더·JSON, 200 후 버전 2·화면 갱신·보존 표 유지, 이전 버전 버튼 활성', async () => {
  const p = await loaded(7001);
  await p.change('weather', 'WIND');
  await p.input('detail', FIRST + ' · 강풍 확인');
  await p.click('save');
  const put = p.puts().at(-1);
  assert.equal(put.url, '/api/work-assignments/7001/change/reason');
  assert.equal(put.options.headers['X-CSRF-TOKEN'], p.server.lastToken);
  assert.equal(put.options.headers['Content-Type'], 'application/json');
  assert.deepEqual(JSON.parse(put.options.body), { expectedSourceVersion: '1', reasonCode: 'WEATHER', weatherReasonCode: 'WIND',
    reasonDetail: FIRST + ' · 강풍 확인' });
  const seq = p.urls(), at = seq.lastIndexOf('PUT /api/work-assignments/7001/change/reason');
  assert.deepEqual(seq.slice(at - 3, at + 2), ['GET /api/auth/me', 'GET /api/auth/csrf', 'GET /api/auth/me',
    'PUT /api/work-assignments/7001/change/reason', 'GET /api/auth/me']);
  assert.equal(p.el('version').value, '2');
  assert.match(p.text('summary'), /기상 세부 사유: 강풍/);
  assert.match(p.text('summary'), /변경 버전: 2/);
  assert.ok(p.el('preservation').children.every(r => r.children[3].textContent === '유지'));
  assert.equal(p.el('stale').disabled, false);
  assert.match(p.text('stale-note'), /보관한 이전 버전: 1 \/ 현재 조회 버전: 2/);
  assert.match(p.text('notice'), /^HTTP 200/);
});

test('같은 내용 버튼: 편집 중 값 대신 최신 서버 결과 전송, 200에서 버전·수정 시각 유지 확인, 이전 버전 버튼은 여전히 비활성', async () => {
  const p = await loaded(7001);
  await p.change('reason', 'OTHER');
  await p.input('detail', '편집 중이지만 저장하지 않은 값');
  await p.click('same');
  assert.deepEqual(lastPut(p), { expectedSourceVersion: '1', reasonCode: 'WEATHER', weatherReasonCode: 'RAIN', reasonDetail: FIRST });
  assert.equal(p.el('version').value, '1');
  assert.equal(p.server.changes[7001].sourceVersion, '1');
  assert.match(p.text('same-check'), /같은 내용 200 확인: 버전·최종 수정 시각·최초 값 모두 유지됨/);
  assert.equal(p.el('stale').disabled, true);
});

test('같은 내용 200인데 서버가 버전·수정 시각을 바꾸면 변경 감지 안내', async () => {
  const p = await loaded(7001);
  p.once(url => url.endsWith('/change/reason'), { status: 200, body: { ...p.server.result(7001), sourceVersion: '2',
    updatedAt: '2026-11-29T09:00:00+09:00' } });
  await p.click('same');
  assert.match(p.text('same-check'), /같은 내용 응답에서 변경 감지/);
  assert.equal(p.el('notice').dataset.error, 'true');
});

test('이전 버전 버튼: 보관한 옛 expectedSourceVersion·본문 그대로 전송 → 409, 자동 재저장 없음, 최신 조회 전 저장 잠금', async () => {
  const p = await loaded(7001);
  await p.change('weather', 'WIND');
  await p.input('detail', '강풍 보완');
  await p.click('save');
  const first = lastPut(p);
  await p.click('stale');
  assert.deepEqual(lastPut(p), first);
  assert.equal(lastPut(p).expectedSourceVersion, '1');
  assert.equal(p.puts().length, 2);
  assert.match(p.text('notice'), /HTTP 409 · WORK_CHANGE_VERSION_CONFLICT · 최신 변경 결과 조회 후 다시 저장해 주세요/);
  await settle();
  assert.equal(p.puts().length, 2, '자동 재전송 없음');
  for (const id of writeButtons) assert.equal(p.el(id).disabled, true, id);
  for (const id of ['save', 'same', 'stale']) await p.click(id);
  assert.equal(p.puts().length, 2);
  await p.click('load');
  assert.equal(p.el('version').value, '2');
  assert.equal(p.el('save').disabled, false);
  await p.click('same');
  assert.equal(lastPut(p).expectedSourceVersion, '2');
  assert.equal(p.server.changes[7001].sourceVersion, '2');
});

test('409 뒤 최신 조회 실패(500·통신 오류)면 저장 계속 차단', async () => {
  for (const failure of [{ status: 500, body: { code: 'INTERNAL_SERVER_ERROR', message: '서버 내부 오류가 발생했습니다.' } }, new TypeError('network')]) {
    const p = await loaded(7001);
    p.once(url => url.endsWith('/change/reason'), { status: 409, body: { code: 'WORK_CHANGE_VERSION_CONFLICT', message: '충돌' } });
    await p.click('save');
    p.once(url => url.endsWith('/change') , failure);
    await p.click('load');
    for (const id of writeButtons) assert.equal(p.el(id).disabled, true, id);
    const count = p.puts().length;
    await p.click('save');
    assert.equal(p.puts().length, count);
  }
});

test('설명 생략 체크: 본문에서 reasonDetail 키 제거, 응답 null 표시', async () => {
  const p = await loaded(7001);
  await p.check('omit-detail', true);
  assert.equal(p.el('detail').disabled, true);
  await p.click('save');
  const body = lastPut(p);
  assert.equal(Object.hasOwn(body, 'reasonDetail'), false);
  assert.deepEqual(body, { expectedSourceVersion: '1', reasonCode: 'WEATHER', weatherReasonCode: 'RAIN' });
  assert.match(p.text('summary'), /설명: 없음 \(null\)/);
  assert.equal(p.el('omit-detail').checked, false);
});

test('비기상 사유: weatherReasonCode null 전송, 기상 선택 비활성', async () => {
  const p = await loaded(7001);
  await p.change('reason', 'FARM_CIRCUMSTANCES');
  assert.equal(p.el('weather').disabled, true);
  await p.click('save');
  assert.equal(lastPut(p).weatherReasonCode, null);
  assert.equal(lastPut(p).reasonCode, 'FARM_CIRCUMSTANCES');
});

test('과거 조기 종료 사례: 조회·보완 200, 실제 종료 시각(발생 시각) 보존', async () => {
  const p = await loaded(7002);
  assert.match(p.text('summary'), /변경 유형: 조기 종료/);
  await p.input('detail', '과거 조기 종료 설명 보완');
  await p.click('save');
  assert.match(p.text('summary'), /발생 시각: 2026-11-26T14:00:00\+09:00/);
  assert.match(p.text('summary'), /변경 버전: 2/);
  const effective = p.el('preservation').children.find(r => r.children[0].textContent === '발생 시각');
  assert.equal(effective.children[3].textContent, '유지');
});

test('보존 표: 응답의 발생 시각·유형이 바뀌면 변경 감지 표시와 오류 안내', async () => {
  const p = await loaded(7001);
  p.once(url => url.endsWith('/change/reason'), { status: 200, body: { ...p.server.result(7001), sourceVersion: '2',
    effectiveAt: '2026-11-28T10:00:00+09:00', changeType: 'EARLY_ENDED', reasonDetail: 'x' } });
  await p.input('detail', 'x');
  await p.click('save');
  const rows = p.el('preservation').children;
  assert.equal(rows.find(r => r.children[0].textContent === '발생 시각').children[3].textContent, '변경 감지');
  assert.equal(rows.find(r => r.children[0].textContent === '변경 유형').dataset.error, 'true');
  assert.match(p.text('notice'), /변경 ID·유형·최초 시각 변경을 감지했습니다/);
});

test('변경 없음 사례: 404 WORK_CHANGE_NOT_FOUND 안내, 저장 불가, PUT 없음', async () => {
  const p = await loaded(7003);
  assert.match(p.text('notice'), /HTTP 404 · WORK_CHANGE_NOT_FOUND/);
  assert.match(p.text('summary'), /조회 가능한 변경 기록이 없습니다/);
  assert.equal(p.el('version').value, '');
  for (const id of writeButtons) assert.equal(p.el(id).disabled, true, id);
  await p.click('save');
  assert.equal(p.puts().length, 0);
});

test('400은 편집 유지(재저장 가능), 500은 최신 조회 요구, 잘못된 ID 입력은 요청 없이 안내', async () => {
  const p = await loaded(7001);
  await p.change('weather', '');
  await p.click('save');
  assert.match(p.text('notice'), /HTTP 400 · INVALID_REQUEST/);
  assert.equal(p.el('save').disabled, false);
  p.once(url => url.endsWith('/change/reason'), { status: 500, body: { code: 'INTERNAL_SERVER_ERROR', message: '서버 내부 오류가 발생했습니다.' } });
  await p.change('weather', 'HEAT');
  await p.click('save');
  assert.match(p.text('notice'), /HTTP 500 · INTERNAL_SERVER_ERROR/);
  assert.equal(p.el('save').disabled, true);
  const before = p.calls.length;
  for (const bad of ['0', '01', 'abc', '-1', '1.5']) {
    await p.input('assignment-id', bad);
    await p.click('load');
    assert.match(p.text('notice'), /양수인 확정 근무 ID를 입력해 주세요/);
  }
  assert.equal(p.calls.length, before);
});

test('저장 통신 오류: 결과 불확실 안내, 자동 재전송 없음, 최신 조회 전 저장 차단', async () => {
  const p = await loaded(7001);
  p.once(url => url.endsWith('/change/reason'), new TypeError('network down'));
  await p.input('detail', '통신 오류 시험');
  await p.click('save');
  assert.match(p.text('notice'), /처리 결과를 확정할 수 없습니다\. 자동 재전송하지 않습니다/);
  await settle();
  assert.equal(p.puts().length, 1);
  assert.equal(p.el('save').disabled, true);
  assert.equal(p.el('same').disabled, true);
});

test('CSRF 실패(403·토큰 누락)면 PUT·준비 POST 중단', async () => {
  const p = await loaded(7001);
  const before = p.puts().length;
  p.once('/api/auth/csrf', { status: 403 });
  await p.click('save');
  assert.match(p.text('notice'), /CSRF 토큰을 받을 수 없습니다/);
  p.once('/api/auth/csrf', { status: 200, body: { headerName: 'X-CSRF-TOKEN', token: '' } });
  await p.click('same');
  assert.equal(p.puts().length, before);
  const q = await shown();
  q.once('/api/auth/csrf', { status: 200, body: { token: 'x' } });
  await q.click('prepare');
  assert.equal(q.calls.filter(c => c.url === '/demo/api/work-change-reason/fixtures').length, 0);
});

test('CSRF 발급 후 계정이 바뀌면 PUT 없이 이전 계정 사례·표시 정리', async () => {
  const p = await loaded(7001);
  p.once(url => { if (url === '/api/auth/csrf') p.server.account = OTHER; return false; }, null);
  await p.input('detail', '계정 전환 중 저장 시도');
  await p.click('save');
  assert.equal(p.puts().length, 0);
  assert.match(p.text('notice'), /계정이 변경되어 이전 계정의 사례와 응답을 지웠습니다/);
  assert.equal(p.el('cases').children.length, 0);
  assert.equal(p.text('summary'), '조회 전입니다.');
  assert.equal(p.el('version').value, '');
  assert.equal(p.el('preservation').children.length, 0);
});

test('조회 응답 대기 중 페이지 이탈·계정 변경: 늦게 도착한 응답을 화면에 반영하지 않음', async () => {
  const p = await shown();
  await p.click('prepare');
  p.once(url => url.endsWith('/change'), 'hold');
  p.row(7001).children[3].children[0].fire('click');
  await settle();
  assert.equal(p.held.length, 1);
  await p.hide();
  assert.match(p.text('notice'), /화면을 벗어나 진행 중인 요청과 표시 정보를 정리했습니다/);
  assert.equal(p.el('cases').children.length, 0);
  assert.equal(p.el('history').children.length, 0);
  p.held[0].resolve();
  await settle();
  assert.equal(p.text('summary'), '조회 전입니다.');
  assert.equal(p.el('version').value, '');
  const signal = p.calls.find(c => c.url.endsWith('/change')).signal;
  assert.equal(signal.aborted, true);
});

test('표시는 textContent: 서버 설명의 HTML은 문자 그대로, CSRF 토큰·쿠키·웹 저장소 비노출', async () => {
  const p = await shown();
  await p.click('prepare');
  p.server.changes[7001].reasonDetail = '<img src=x onerror=alert(1)>';
  await p.choose(7001);
  assert.match(p.text('summary'), /설명: <img src=x onerror=alert\(1\)>/);
  await p.input('detail', '보완');
  await p.click('save');
  assert.ok(p.server.csrfIssued >= 2);
  assert.doesNotMatch(p.allText(), /csrf-SECRET/);
  assert.doesNotMatch(p.text('request'), /X-CSRF-TOKEN|csrf-SECRET/);
  assert.deepEqual(p.forbidden, []);
  assert.ok(p.calls.every(c => c.options.credentials === 'same-origin' && c.options.redirect === 'error'));
});

test('로그인 메뉴(farm-login.html 실행): 사유 보완 링크는 고용주·근로자 표시, 취소·조기 종료 링크는 고용주만', async () => {
  const script = LOGIN.match(/<script>([\s\S]*?)<\/script>/)[1];
  for (const id of ['change-reason-link', 'cancellation-link', 'early-end-link']) assert.ok(LOGIN.includes('id="' + id + '" hidden>'), id);
  for (const [account, reason, others] of [[EMPLOYER, false, false], [WORKER, false, true], [null, true, true]]) {
    const server = { handle: url => {
      if (url === '/api/auth/me') return account ? { status: 200, body: { ...account, nationalityType: null } } : { status: 401 };
      throw new Error('unexpected ' + url);
    } };
    const h = harness(script, server, { 'change-reason-link': true, 'cancellation-link': true, 'early-end-link': true });
    await settle();
    assert.equal(h.get('change-reason-link').hidden, reason, 'change-reason ' + account?.role);
    assert.equal(h.get('cancellation-link').hidden, others, 'cancellation ' + account?.role);
    assert.equal(h.get('early-end-link').hidden, others, 'early-end ' + account?.role);
  }
});

// ── D-1 재검증 추가 사례 (2026-11-29 D1_RECHECK). 위 22개 테스트는 변경하지 않았다. ──
const FIXTURE = '/demo/api/work-change-reason/fixtures';
const caseOf = (scenario, id) => ({ scenario, label: scenario + ' 사례', assignmentId: id, workScheduleId: id - 6700, workStatus: 'CONFIRMED' });
const fixtureReply = (cases, status = 200) => ({ status, body: { created: status === 201, jobPostingId: P, workerId: WORKER.id, cases } });
const fixturePosts = p => p.calls.filter(c => c.url === FIXTURE).length;

test('D-1: 정상 세 사례는 응답 순서가 달라도 3행 표시·준비 성공 안내', async () => {
  const p = await shown();
  p.once(FIXTURE, fixtureReply([caseOf('NO_CHANGE', 7003), caseOf('CANCELLED', 7001), caseOf('EARLY_ENDED', 7002)], 201));
  await p.click('prepare');
  assert.equal(p.el('cases').children.length, 3);
  assert.deepEqual(p.el('cases').children.map(r => r.children[3].children[0].dataset.case), ['NO_CHANGE', 'CANCELLED', 'EARLY_ENDED']);
  assert.match(p.text('fixture-status'), /^HTTP 201 · 새 공고 생성/);
  assert.equal(p.el('notice').dataset.error, 'false');
});

test('D-1: 중복·누락 3건·2건·빈 목록·알 수 없는 scenario·4건은 거절, 이전 사례 표 제거, 성공 안내 없음, 자동 재요청 없음', async () => {
  const bad = {
    '중복+누락 3건': [caseOf('CANCELLED', 7001), caseOf('CANCELLED', 7004), caseOf('NO_CHANGE', 7003)],
    '2건': [caseOf('CANCELLED', 7001), caseOf('NO_CHANGE', 7003)],
    '빈 목록': [],
    '알 수 없는 scenario': [caseOf('CANCELLED', 7001), caseOf('EARLY_ENDED', 7002), caseOf('COMPLETED', 7003)],
    '4건(중복 추가)': [caseOf('CANCELLED', 7001), caseOf('EARLY_ENDED', 7002), caseOf('NO_CHANGE', 7003), caseOf('NO_CHANGE', 7005)]
  };
  for (const [name, cases] of Object.entries(bad)) {
    const p = await shown();
    await p.click('prepare');
    assert.equal(p.el('cases').children.length, 3, name + ': 사전 정상 표');
    p.once(FIXTURE, fixtureReply(cases));
    await p.click('prepare');
    assert.equal(p.el('cases').children.length, 0, name + ': 이전 표 제거');
    assert.match(p.text('fixture-status'), /누락·중복되었거나 올바르지 않습니다\. 준비 성공으로 처리하지 않습니다/, name);
    assert.doesNotMatch(p.text('fixture-status'), /새 공고 생성|기존 공고 재사용/, name);
    assert.equal(p.el('notice').dataset.error, 'true', name);
    await settle();
    assert.equal(fixturePosts(p), 2, name + ': 자동 재요청 없음');
    assert.equal(p.el('prepare').disabled, false, name + ': 수동 재준비 가능');
    assert.equal(p.allText().includes('이 사례 조회'), false, name + ': 사례 버튼 없음');
  }
});

test('D-1: 준비 통신 오류 뒤 자동 재요청 없음, 다시 누르면 1회만 재전송', async () => {
  const p = await shown();
  p.once(FIXTURE, new TypeError('network down'));
  await p.click('prepare');
  await settle();
  assert.equal(fixturePosts(p), 1);
  assert.match(p.text('notice'), /자동 재전송하지 않습니다/);
  assert.equal(p.el('cases').children.length, 0);
  await p.click('prepare');
  assert.equal(fixturePosts(p), 2);
  assert.equal(p.el('cases').children.length, 3);
});

test('D-1: 잘못된 준비 응답 뒤에도 정상 재준비 → 조회·보완 흐름 유지', async () => {
  const p = await shown();
  p.once(FIXTURE, fixtureReply([caseOf('CANCELLED', 7001), caseOf('CANCELLED', 7004), caseOf('NO_CHANGE', 7003)]));
  await p.click('prepare');
  assert.equal(p.el('cases').children.length, 0);
  await p.click('prepare');
  await p.choose(7001);
  assert.equal(p.el('version').value, '1');
  await p.input('detail', '재준비 뒤 보완');
  await p.click('save');
  assert.equal(p.el('version').value, '2');
  assert.equal(lastPut(p).expectedSourceVersion, '1');
});
