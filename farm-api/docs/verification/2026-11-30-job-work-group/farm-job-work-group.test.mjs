// farm-job-work-group.html의 인라인 스크립트 원문을 node:vm에서 실행한다 (node 내장 node:test).
// document·Option·fetch·Date는 가짜이고, 상태를 가진 가짜 서버가 작업군 API 응답을 흉내 낸다.
// 실제 브라우저·Spring 서버·세션 쿠키·CSRF 검증·Security 체인·DB는 없다. 가짜 서버의 판단은 실제 API 검증이 아니다.
// 가짜 DOM의 fire()는 disabled 버튼도 실행하므로, 비활성 상태 확인과 별도로 "눌러도 쓰기 요청이 나가지 않음"을 확인한다.
// 실행 (farm-api 폴더): node --test docs/verification/2026-11-30-job-work-group/farm-job-work-group.test.mjs
import { test, describe } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import vm from 'node:vm';

const here = path.dirname(fileURLToPath(import.meta.url));
const resource = name => readFileSync(path.resolve(here, '../../../src/main/resources/demo/' + name), 'utf8');
const HTML = resource('farm-job-work-group.html');
const SCRIPT = HTML.match(/<script>([\s\S]*?)<\/script>/)[1];
const GROUPS = ['OPEN_FIELD_HARVEST', 'OPEN_FIELD_TRANSPLANTING', 'OPEN_FIELD_PESTICIDE_SPRAYING',
  'FACILITY_HARVEST', 'FACILITY_TRANSPLANTING', 'FACILITY_PESTICIDE_SPRAYING'];
const EMPLOYER = { id: 10, name: '가상 고용주', role: 'EMPLOYER' };
const WORKER = { id: 123, name: '가상 근로자', role: 'WORKER' };
const settle = async () => { for (let i = 0; i < 80; i++) await new Promise(r => setImmediate(r)); };
const RealDate = Date;

class El {
  constructor(tag, id = '') {
    Object.assign(this, { tagName: tag, id, children: [], textContent: '', disabled: false, dataset: {}, listeners: {}, _value: '' });
  }
  addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
  fire(type) { (this.listeners[type] ?? []).forEach(fn => fn({ preventDefault() {} })); }
  replaceChildren(...items) { this.children = []; this.append(...items); }
  append(...items) { this.children.push(...items); }
  get value() { return this._value; }
  set value(v) { this._value = String(v); }
  get allText() { return [this.textContent, this._value, ...this.children.map(c => c.allText)].join(' '); }
}

// 페이지 HTML의 id 요소를 만들고, HTML에 disabled 속성이 있으면 초기 비활성으로 둔다.
function elements() {
  const map = {};
  for (const [, tag, attrs] of HTML.matchAll(/<(\w+)([^>]*\sid="[^"]+"[^>]*)>/g)) {
    const id = attrs.match(/\sid="([^"]+)"/)[1];
    const el = new El(tag, id);
    el.disabled = /\sdisabled(\s|>|$)/.test(attrs + '>');
    map[id] = el;
  }
  return map;
}
function optionsOf(id) {
  const select = HTML.match(new RegExp('<select id="' + id + '"[^>]*>([\\s\\S]*?)</select>'))[1];
  return [...select.matchAll(/<option value="([^"]*)">/g)].map(m => m[1]);
}

// 상태를 가진 가짜 서버. headerName·token·응답 코드를 시나리오별로 바꿀 수 있다.
function fakeServer() {
  const s = { account: EMPLOYER, csrf: 'ok', tokens: 0, lastToken: null, postings: [], nextId: 901, failPost: null, confirmed: false };
  s.csrfReply = () => {
    s.lastToken = 'csrf-SECRET-' + (++s.tokens);
    if (s.csrf === 'ok') return { status: 200, body: { headerName: 'X-CSRF-TOKEN', parameterName: '_csrf', token: s.lastToken } };
    if (s.csrf === 'forbidden') return { status: 403, body: { code: 'FORBIDDEN' } };
    if (s.csrf === 'noName') return { status: 200, body: { token: s.lastToken } };
    if (s.csrf === 'badName') return { status: 200, body: { headerName: 'X CSRF', token: s.lastToken } };
    if (s.csrf === 'noToken') return { status: 200, body: { headerName: 'X-CSRF-TOKEN', token: '' } };
    if (s.csrf === 'html') return { status: 200, text: '<!doctype html><title>login</title>' };
  };
  s.handle = (url, options) => {
    const method = options.method || 'GET';
    if (url === '/api/auth/me') return s.account ? { status: 200, body: s.account } : { status: 401, body: { code: 'UNAUTHORIZED' } };
    if (url === '/api/auth/csrf') return s.csrfReply();
    if (options.headers?.['X-CSRF-TOKEN'] !== undefined && options.headers['X-CSRF-TOKEN'] !== s.lastToken) return { status: 403, body: { code: 'CSRF' } };
    if (url === '/api/job-postings' && method === 'POST') {
      if (s.failPost) return s.failPost;
      const body = JSON.parse(options.body);
      const id = s.nextId++;
      s.postings.unshift({ jobPostingId: id, title: body.title, workGroupId: body.workGroupId, cropCode: body.cropCode,
        schedules: body.schedules.map((d, i) => ({ workScheduleId: id * 10 + i + 1, workDate: d.workDate, status: 'OPEN', termsVersion: 1 })) });
      return { status: 201, body: { jobPostingId: id, employerId: EMPLOYER.id, headcount: body.headcount, schedules: [] } };
    }
    if (url === '/api/job-postings/mine') return { status: 200, body: { jobPostings: JSON.parse(JSON.stringify(s.postings)) } };
    const put = url.match(/^\/api\/job-postings\/(\d+)\/work-group$/);
    if (put && method === 'PUT') {
      const posting = s.postings.find(p => p.jobPostingId === Number(put[1]));
      const body = JSON.parse(options.body);
      const expected = new Map(body.expectedSchedules.map(x => [x.workScheduleId, x.termsVersion]));
      if (expected.size !== posting.schedules.length || posting.schedules.some(d => expected.get(d.workScheduleId) !== d.termsVersion)) {
        return { status: 409, body: { code: 'SCHEDULE_VERSION_CONFLICT', message: '일정 또는 조건이 변경되었습니다.', field: null } };
      }
      if (posting.workGroupId === body.workGroupId) {
        return { status: 200, body: { jobPostingId: posting.jobPostingId, workGroupId: posting.workGroupId, changed: false,
          schedules: posting.schedules.map(d => ({ workScheduleId: d.workScheduleId, termsVersion: d.termsVersion, changed: false })) } };
      }
      if (s.confirmed) return { status: 409, body: { code: 'JOB_POSTING_ALREADY_CONFIRMED', message: '확정 근무가 남아 있습니다.', field: null } };
      posting.workGroupId = body.workGroupId;
      for (const d of posting.schedules) if (d.status !== 'REMOVED') d.termsVersion++;
      return { status: 200, body: { jobPostingId: posting.jobPostingId, workGroupId: posting.workGroupId, changed: true,
        schedules: posting.schedules.map(d => ({ workScheduleId: d.workScheduleId, termsVersion: d.termsVersion, changed: d.status !== 'REMOVED' })) } };
    }
    return { status: 599, body: { code: 'NOT_MOCKED' } };
  };
  return s;
}

// dateInstants: 인자 없는 new Date() 호출마다 차례로 돌려줄 시각(마지막 값 반복).
async function page({ server = fakeServer(), dateInstants = ['2026-11-30T03:00:00Z'] } = {}) {
  const els = elements();
  const calls = [];
  const cookieReads = [];
  const holds = [];
  let i = 0;
  class FakeDate extends RealDate {
    constructor(...args) { if (args.length) super(...args); else super(dateInstants[Math.min(i++, dateInstants.length - 1)]); }
    static now() { return new FakeDate().getTime(); }
  }
  const fetch = async (url, options = {}) => {
    calls.push({ url, method: options.method || 'GET', headers: { ...options.headers }, body: options.body,
      credentials: options.credentials, cache: options.cache });
    if (server.hold && url === server.hold) await new Promise(resolve => holds.push(resolve));
    const reply = server.handle(url, options);
    const text = reply.text ?? (reply.body === undefined ? '' : JSON.stringify(reply.body));
    return { status: reply.status, ok: reply.status >= 200 && reply.status < 300, text: async () => text };
  };
  const document = { getElementById: id => els[id] ?? null };
  Object.defineProperty(document, 'cookie', { get() { cookieReads.push('cookie'); return 'JSESSIONID=SESSION-SECRET'; } });
  const context = vm.createContext({ document, fetch, Date: FakeDate, JSON, Error, String, Number, Promise, console,
    Option: function (text, value) { const el = new El('option'); el.textContent = text; el.value = value; return el; } });
  vm.runInContext(SCRIPT, context);
  await settle();
  const writes = () => calls.filter(c => c.method !== 'GET');
  const shown = () => Object.values(els).map(e => e.allText).join(' ');
  return { els, calls, writes, shown, server, cookieReads, holds,
    click: async id => { els[id].fire('click'); await settle(); },
    pick: async (id, value) => { els[id].value = value; els[id].fire('change'); await settle(); } };
}
const writeButtons = ['prepare', 'load', 'posting', 'save'];
const prepared = async (group = 'OPEN_FIELD_HARVEST', options) => {
  const p = await page(options);
  p.els.initial.value = group;
  await p.click('prepare');
  return p;
};

describe('계정·버튼 상태', () => {
  test('HTML 초기 상태: 고용주 확인 전 쓰기 버튼·공고 선택 비활성', () => {
    const els = elements();
    for (const id of writeButtons) assert.equal(els[id].disabled, true, id);
  });

  for (const [name, account] of [['미로그인', null], ['근로자', WORKER]]) {
    test(`${name}: 계정 확인 뒤에도 쓰기 버튼 비활성, 눌러도 POST·PUT·CSRF 요청 없음`, async () => {
      const server = fakeServer();
      server.account = account;
      const p = await page({ server });
      for (const id of writeButtons) assert.equal(p.els[id].disabled, true, id);
      assert.equal(p.els.account.textContent, '고용주 로그인이 필요합니다.');
      p.els.initial.value = 'OPEN_FIELD_HARVEST';
      await p.click('prepare');
      await p.click('load');
      await p.click('save');
      assert.deepEqual(p.writes(), []);
      assert.ok(!p.calls.some(c => c.url === '/api/auth/csrf' || c.url === '/api/job-postings/mine'));
    });
  }

  test('고용주: 준비·조회 버튼 활성, 공고 선택 전 수정 버튼 비활성', async () => {
    const p = await page();
    assert.equal(p.els.prepare.disabled, false);
    assert.equal(p.els.load.disabled, false);
    assert.equal(p.els.save.disabled, true);
    assert.match(p.els.account.textContent, /가상 고용주 · 고용주 · 회원 ID 10/);
  });

  test('여섯 작업군을 등록·수정 선택지로 제공(빈 선택 + 6개)', () => {
    assert.deepEqual(optionsOf('initial'), ['', ...GROUPS]);
    assert.deepEqual(optionsOf('group'), ['', ...GROUPS]);
  });
});

describe('시연 공고 준비', () => {
  test('작업군 미선택이면 안내만 하고 CSRF·POST 없음', async () => {
    const p = await page();
    await p.click('prepare');
    assert.match(p.els.status.textContent, /등록할 작업군을 선택해 주세요/);
    assert.deepEqual(p.writes(), []);
  });

  test('선택 작업군·일정 2개·CSRF 헤더로 POST, 201 뒤 내 공고 재조회·새 공고 선택·저장값 표시', async () => {
    const p = await prepared('FACILITY_TRANSPLANTING');
    assert.deepEqual(p.calls.map(c => c.method + ' ' + c.url), ['GET /api/auth/me', 'GET /api/auth/me', 'GET /api/auth/csrf',
      'POST /api/job-postings', 'GET /api/job-postings/mine']);
    const post = p.writes()[0];
    const body = JSON.parse(post.body);
    assert.equal(body.workGroupId, 'FACILITY_TRANSPLANTING');
    assert.equal(body.schedules.length, 2);
    assert.equal(post.headers['X-CSRF-TOKEN'], p.server.lastToken);
    assert.equal(post.headers['Content-Type'], 'application/json');
    assert.equal(post.credentials, 'same-origin');
    assert.equal(post.cache, 'no-store');
    assert.equal(p.els.posting.value, '901');
    assert.equal(JSON.parse(p.els.detail.textContent).workGroupId, 'FACILITY_TRANSPLANTING');
    assert.equal(p.els.group.value, 'FACILITY_TRANSPLANTING');
    assert.match(p.els.status.textContent, /^HTTP 201 · \/api\/job-postings$/);
    assert.equal(p.els.save.disabled, false);
  });

  test('한 번의 준비는 같은 기준 시각으로 두 날짜 계산(서울 자정 직전 기준 → +7·+8일, 다음 호출이 자정 이후여도 유지)', async () => {
    // 첫 new Date() = 기준 시각(서울 2026-11-30 23:59:59.999), 이후 호출은 서울 2026-12-01 00:00 이후.
    const p = await prepared('OPEN_FIELD_HARVEST', { dateInstants: ['2026-11-30T14:59:59.999Z', '2026-11-30T15:00:00.001Z'] });
    const body = JSON.parse(p.writes()[0].body);
    assert.deepEqual(body.schedules.map(s => s.workDate), ['2026-12-07', '2026-12-08']);
    for (const s of body.schedules) {
      assert.ok(s.plannedStartAt.startsWith(s.workDate + 'T'));
      assert.ok(s.breakEndAt.startsWith(s.workDate + 'T'));
    }
  });

  test('POST 실패(500)는 결과만 표시하고 자동 재전송·재조회 없음', async () => {
    const server = fakeServer();
    server.failPost = { status: 500, body: { code: 'INTERNAL_SERVER_ERROR', message: '서버 오류' } };
    const p = await prepared('OPEN_FIELD_HARVEST', { server });
    assert.equal(p.writes().length, 1);
    assert.ok(!p.calls.some(c => c.url === '/api/job-postings/mine'));
    assert.match(p.els.status.textContent, /^HTTP 500/);
    assert.equal(p.els.status.dataset.error, 'true');
  });

  test('처리 중에는 버튼이 잠기고 다시 눌러도 POST는 1회', async () => {
    const server = fakeServer();
    server.hold = '/api/job-postings';
    const p = await page({ server });
    p.els.initial.value = 'OPEN_FIELD_HARVEST';
    p.els.prepare.fire('click');
    await settle();
    for (const id of writeButtons) assert.equal(p.els[id].disabled, true, id);
    p.els.prepare.fire('click');
    await settle();
    assert.equal(p.holds.length, 1);
    p.holds[0]();
    await settle();
    assert.equal(p.writes().length, 1);
    assert.equal(p.els.prepare.disabled, false);
  });
});

describe('작업군 수정', () => {
  test('조회 당시 전체 일정 ID·버전(모집 취소 일정 포함)으로 PUT, 성공 뒤 최신 값 재조회', async () => {
    const p = await prepared('OPEN_FIELD_HARVEST');
    p.server.postings[0].schedules[1].status = 'REMOVED';
    await p.click('load');
    await p.pick('group', 'FACILITY_HARVEST');
    const before = p.calls.length;
    await p.click('save');
    const sequence = p.calls.slice(before).map(c => c.method + ' ' + c.url);
    assert.deepEqual(sequence, ['GET /api/auth/me', 'GET /api/auth/csrf', 'PUT /api/job-postings/901/work-group', 'GET /api/job-postings/mine']);
    const put = p.writes().at(-1);
    assert.deepEqual(JSON.parse(put.body), { workGroupId: 'FACILITY_HARVEST',
      expectedSchedules: [{ workScheduleId: 9011, termsVersion: 1 }, { workScheduleId: 9012, termsVersion: 1 }] });
    assert.equal(put.headers['X-CSRF-TOKEN'], p.server.lastToken);
    const detail = JSON.parse(p.els.detail.textContent);
    assert.equal(detail.workGroupId, 'FACILITY_HARVEST');
    assert.deepEqual(detail.schedules.map(s => s.termsVersion), [2, 1]);
    assert.equal(JSON.parse(p.els.result.textContent).changed, true);
    assert.match(p.els.status.textContent, /^HTTP 200 · \/api\/job-postings\/901\/work-group$/);
  });

  test('같은 작업군 재저장: 200 changed=false 표시, 버전 유지', async () => {
    const p = await prepared('OPEN_FIELD_HARVEST');
    await p.click('save');
    assert.equal(JSON.parse(p.els.result.textContent).changed, false);
    assert.deepEqual(JSON.parse(p.els.detail.textContent).schedules.map(s => s.termsVersion), [1, 1]);
  });

  test('다른 창에서 먼저 변경(오래된 조회 버전): 쓰기 직전 버전을 몰래 최신화하지 않고 409 표시·최신 조회 안내, 자동 재전송 없음', async () => {
    const p = await prepared('OPEN_FIELD_HARVEST');
    // 다른 창의 저장을 서버 상태로 흉내 낸다.
    p.server.postings[0].workGroupId = 'FACILITY_HARVEST';
    p.server.postings[0].schedules.forEach(s => s.termsVersion++);
    await p.pick('group', 'OPEN_FIELD_TRANSPLANTING');
    const before = p.calls.length;
    await p.click('save');
    assert.deepEqual(p.calls.slice(before).map(c => c.method + ' ' + c.url),
      ['GET /api/auth/me', 'GET /api/auth/csrf', 'PUT /api/job-postings/901/work-group'], '쓰기 전 공고 재조회 없음, 재전송 없음');
    assert.deepEqual(JSON.parse(p.writes().at(-1).body).expectedSchedules.map(s => s.termsVersion), [1, 1]);
    assert.match(p.els.status.textContent, /^HTTP 409/);
    assert.equal(p.els.status.dataset.error, 'true');
    assert.equal(JSON.parse(p.els.result.textContent).code, 'SCHEDULE_VERSION_CONFLICT');
    assert.match(p.els.detail.textContent, /충돌 발생: 내 공고 · 최신 버전 조회 버튼을 누른 뒤 다시 확인하세요/);

    await p.click('load');
    await p.pick('group', 'OPEN_FIELD_TRANSPLANTING');
    await p.click('save');
    assert.deepEqual(JSON.parse(p.writes().at(-1).body).expectedSchedules.map(s => s.termsVersion), [2, 2]);
    assert.match(p.els.status.textContent, /^HTTP 200/);
  });

  test('확정 근무가 있는 공고의 변경 409도 표시만 하고 재전송 없음', async () => {
    const p = await prepared('OPEN_FIELD_HARVEST');
    p.server.confirmed = true;
    await p.pick('group', 'FACILITY_HARVEST');
    const before = p.writes().length;
    await p.click('save');
    assert.equal(p.writes().length, before + 1);
    assert.equal(JSON.parse(p.els.result.textContent).code, 'JOB_POSTING_ALREADY_CONFIRMED');
  });
});

describe('CSRF·비밀값', () => {
  for (const mode of ['forbidden', 'noName', 'badName', 'noToken', 'html']) {
    test(`CSRF 응답 이상(${mode}): 쓰기 요청 없음, 다시 로그인 안내, 버튼 잠금 해제`, async () => {
      const server = fakeServer();
      server.csrf = mode;
      const p = await prepared('OPEN_FIELD_HARVEST', { server });
      assert.deepEqual(p.writes(), []);
      assert.match(p.els.status.textContent, /CSRF 토큰을 확인할 수 없습니다. 다시 로그인하세요/);
      assert.equal(p.els.status.dataset.error, 'true');
      assert.equal(p.els.prepare.disabled, false);
    });
  }

  test('세션 쿠키·CSRF 토큰·헤더 이름을 화면에 출력하지 않고 document.cookie를 읽지 않음', async () => {
    const p = await prepared('OPEN_FIELD_HARVEST');
    await p.pick('group', 'FACILITY_HARVEST');
    await p.click('save');
    const text = p.shown();
    assert.ok(p.server.tokens >= 2);
    for (let n = 1; n <= p.server.tokens; n++) assert.ok(!text.includes('csrf-SECRET-' + n), 'token ' + n);
    assert.ok(!text.includes('X-CSRF-TOKEN'));
    assert.ok(!text.includes('SESSION-SECRET'));
    assert.deepEqual(p.cookieReads, []);
  });
});

describe('기존 demo 화면의 작업군 (소스 문자열 확인)', () => {
  test('좌표 등록 demo: 필수 작업군 선택(여섯 값)과 요청 필드 workGroupId', () => {
    const html = resource('farm-job-location.html');
    const select = html.match(/<select id="work-group">([\s\S]*?)<\/select>/)[1];
    assert.deepEqual([...select.matchAll(/<option value="([^"]*)">/g)].map(m => m[1]), ['', ...GROUPS]);
    assert.match(html, /workGroupId: \$\('work-group'\)\.value/);
  });

  test('조건 비교 화면 3곳(내 지원·지원자·선정)에 작업군 항목', () => {
    for (const name of ['farm-my-applications.html', 'farm-work-applicants.html', 'farm-work-selection.html']) {
      assert.match(resource(name), /\['workGroupId','작업군'\]/, name);
    }
  });

  test('로그인 demo 메뉴에 작업군 화면 링크', () => {
    assert.match(resource('farm-login.html'), /href="\/demo\/job-work-group"/);
  });
});
