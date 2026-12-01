// farm-api/src/main/resources/demo/farm-job-list.html의 인라인 스크립트 원문을 node:vm에서 실행한다 (node 내장 node:test).
// document·fetch·Date·crypto.randomUUID는 가짜이고, 상태를 가진 가짜 서버가 /api/auth/me·/api/auth/csrf·POST /api/job-postings를 흉내 낸다.
// 실제 브라우저·Spring 서버·세션 쿠키·CSRF 검증·Security 체인·DB는 없다. 실제 서버로 준비 요청을 보내지 않는다.
// 가짜 DOM의 fire()는 disabled 버튼도 실행하므로, 비활성 확인과 별도로 "눌러도 쓰기 요청이 나가지 않음"을 확인한다.
// 실행 (user-web 폴더): node --test docs/verification/2026-11-30-farm-job-list/farm-job-list-demo-page.test.mjs
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";
import vm from "node:vm";

const here = path.dirname(fileURLToPath(import.meta.url));
const HTML = readFileSync(path.resolve(here, "../../../../farm-api/src/main/resources/demo/farm-job-list.html"), "utf8");
const SCRIPT = HTML.match(/<script>([\s\S]*?)<\/script>/)[1];
const EMPLOYER = { id: 10, name: "가상 고용주", role: "EMPLOYER" };
const OTHER_EMPLOYER = { id: 11, name: "다른 가상 고용주", role: "EMPLOYER" };
const WORKER = { id: 123, name: "가상 근로자", role: "WORKER" };
const GROUPS = ["OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
  "FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"];
const settle = async () => { for (let i = 0; i < 120; i++) await new Promise(r => setImmediate(r)); };
const RealDate = Date;

class El {
  constructor(tag, id) { Object.assign(this, { tagName: tag, id, textContent: "", disabled: false, dataset: {}, listeners: {} }); }
  addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
  fire(type) { (this.listeners[type] ?? []).forEach(fn => fn({ preventDefault() {} })); }
}
function elements() {
  const map = {};
  for (const [, tag, attrs] of HTML.matchAll(/<(\w+)([^>]*\sid="[^"]+"[^>]*)>/g)) {
    const id = attrs.match(/\sid="([^"]+)"/)[1];
    const el = new El(tag, id);
    el.disabled = /\sdisabled(\s|>|$)/.test(attrs + ">");
    el.textContent = HTML.match(new RegExp(`id="${id}"[^>]*>([^<]*)<`))?.[1] ?? "";
    map[id] = el;
  }
  return map;
}

// 상태를 가진 가짜 서버
function fakeServer() {
  const s = { account: EMPLOYER, csrf: "ok", tokens: 0, lastToken: null, created: [], nextId: 501, failAt: null, switchAfter: null, switchTo: null, hold: false, holds: [] };
  s.csrfReply = () => {
    s.lastToken = "csrf-SECRET-" + (++s.tokens);
    const variants = {
      ok: { status: 200, body: { headerName: "X-CSRF-TOKEN", parameterName: "_csrf", token: s.lastToken } },
      xsrf: { status: 200, body: { headerName: "x-xsrf-token", token: s.lastToken } },
      forbidden: { status: 403, body: { code: "FORBIDDEN" } },
      noName: { status: 200, body: { token: s.lastToken } },
      cookieName: { status: 200, body: { headerName: "Cookie", token: s.lastToken } },
      authName: { status: 200, body: { headerName: "Authorization", token: s.lastToken } },
      spaceName: { status: 200, body: { headerName: "X CSRF", token: s.lastToken } },
      emptyToken: { status: 200, body: { headerName: "X-CSRF-TOKEN", token: "" } },
      numberToken: { status: 200, body: { headerName: "X-CSRF-TOKEN", token: 12345 } },
      html: { status: 200, text: "<!doctype html><title>login</title>" },
    };
    return variants[s.csrf];
  };
  s.handle = (url, options) => {
    const method = options.method || "GET";
    if (url === "/api/auth/me" && method === "GET") return s.account ? { status: 200, body: s.account } : { status: 401, body: { code: "UNAUTHORIZED" } };
    if (url === "/api/auth/csrf" && method === "GET") return s.csrfReply();
    if (url === "/api/job-postings" && method === "POST") {
      const header = Object.entries(options.headers ?? {}).find(([k]) => /^x-(csrf|xsrf)-token$/i.test(k))?.[1];
      if (header !== s.lastToken) return { status: 403, body: { code: "CSRF" } };
      if (s.failAt === s.created.length + 1) return { status: 500, body: { message: "가상 서버 오류" } };
      const body = JSON.parse(options.body);
      const id = s.nextId++;
      s.created.push({ id, body });
      if (s.switchAfter === s.created.length) s.account = s.switchTo;
      return { status: 201, body: { jobPostingId: id, employerId: EMPLOYER.id, headcount: body.headcount,
        schedules: body.schedules.map((d, i) => ({ workScheduleId: id * 10 + i + 1, workDate: d.workDate })) } };
    }
    return { status: 599, body: { code: "NOT_MOCKED" } };
  };
  return s;
}

// dateInstants: 인자 없는 new Date() 호출마다 차례로 돌려줄 시각(마지막 값 반복)
async function page({ server = fakeServer(), dateInstants = ["2026-11-30T03:00:00Z"] } = {}) {
  const els = elements();
  const calls = [];
  const logs = [];
  const cookieReads = [];
  let dateCalls = 0;
  class FakeDate extends RealDate {
    constructor(...args) { if (args.length) super(...args); else super(dateInstants[Math.min(dateCalls++, dateInstants.length - 1)]); }
    static now() { return new FakeDate().getTime(); }
  }
  const fetch = async (url, options = {}) => {
    calls.push({ url, method: options.method || "GET", headers: { ...options.headers }, body: options.body,
      credentials: options.credentials, cache: options.cache });
    if (server.hold && url === "/api/job-postings") await new Promise(resolve => server.holds.push(resolve));
    const reply = server.handle(url, options);
    const text = reply.text ?? (reply.body === undefined ? "" : JSON.stringify(reply.body));
    return { status: reply.status, ok: reply.status >= 200 && reply.status < 300, json: async () => JSON.parse(text) };
  };
  const document = { getElementById: id => els[id] ?? null };
  Object.defineProperty(document, "cookie", { get() { cookieReads.push("cookie"); return "JSESSIONID=SESSION-SECRET"; } });
  const consoleFake = Object.fromEntries(["log", "info", "warn", "error", "debug"].map(m => [m, (...a) => logs.push(a.map(String).join(" "))]));
  const context = vm.createContext({ document, fetch, Date: FakeDate, JSON, Error, String, Number, Promise, Intl, console: consoleFake,
    crypto: { randomUUID: () => "abcdef12-3456-4789-8abc-def012345678" } });
  vm.runInContext(SCRIPT, context);
  await settle();
  return {
    els, calls, logs, cookieReads, server, dateCalls: () => dateCalls,
    posts: () => calls.filter(c => c.method === "POST"),
    writes: () => calls.filter(c => c.method !== "GET"),
    shown: () => Object.values(els).map(e => e.textContent).join(" "),
    click: async id => { els[id].fire("click"); await settle(); },
  };
}
const bodies = p => p.posts().map(c => JSON.parse(c.body));

describe("계정·버튼 상태", () => {
  test("HTML 초기 상태: 고용주 확인 전 두 준비 버튼 비활성", () => {
    const els = elements();
    assert.equal(els.small.disabled, true);
    assert.equal(els.pages.disabled, true);
  });

  for (const [name, account] of [["미로그인", null], ["근로자", WORKER]]) {
    test(`${name}: 확인 뒤에도 비활성, 눌러도 CSRF·POST 요청 없음`, async () => {
      const server = fakeServer(); server.account = account;
      const p = await page({ server });
      assert.equal(p.els.small.disabled, true);
      assert.equal(p.els.pages.disabled, true);
      assert.match(p.els.account.textContent, /고용주로 로그인해 주세요/);
      await p.click("small"); await p.click("pages");
      assert.deepEqual(p.writes(), []);
      assert.ok(!p.calls.some(c => c.url === "/api/auth/csrf"));
      assert.equal(p.els.small.disabled, true);
    });
  }

  test("/me 응답의 id가 정수가 아니면 고용주로 인정하지 않음", async () => {
    const server = fakeServer(); server.account = { ...EMPLOYER, id: "10" };
    const p = await page({ server });
    assert.equal(p.els.small.disabled, true);
  });

  test("고용주: 확인 후 활성, 이름·역할·회원 ID 표시, 초기 확인은 GET /api/auth/me만(same-origin·no-store)", async () => {
    const p = await page();
    assert.equal(p.els.small.disabled, false);
    assert.equal(p.els.pages.disabled, false);
    assert.equal(p.els.account.textContent, "가상 고용주 · 고용주 · 회원 ID 10");
    assert.deepEqual(p.calls.map(c => c.method + " " + c.url), ["GET /api/auth/me"]);
    assert.deepEqual([p.calls[0].credentials, p.calls[0].cache], ["same-origin", "no-store"]);
  });
});

describe("기본 3개·다음 페이지 25개 준비", () => {
  test("'기본 시연 공고 3개 준비' → CSRF 1회, 정상 POST /api/job-postings 3개(세션·CSRF 헤더), 각 등록 전 /me 확인", async () => {
    const p = await page();
    await p.click("small");
    assert.equal(p.posts().length, 3);
    assert.deepEqual(p.writes().map(c => c.method + " " + c.url), Array(3).fill("POST /api/job-postings"));
    assert.equal(p.calls.filter(c => c.url === "/api/auth/csrf").length, 1);
    assert.equal(p.calls.filter(c => c.url === "/api/auth/me").length, 1 + 1 + 3, "초기 1 + 준비 시작 1 + 등록마다 1");
    for (const call of p.posts()) {
      assert.equal(call.credentials, "same-origin");
      assert.equal(call.cache, "no-store");
      assert.equal(call.headers["Content-Type"], "application/json");
      assert.equal(call.headers["X-CSRF-TOKEN"], "csrf-SECRET-1");
    }
    const order = p.calls.map(c => c.method + " " + c.url);
    assert.ok(order.indexOf("GET /api/auth/csrf") < order.indexOf("POST /api/job-postings"));
    assert.match(p.els.status.textContent, /시연 공고 3개 준비 완료/);
    assert.equal(p.els.status.dataset.error, "false");
    assert.equal(p.els.small.disabled, false, "완료 후 다시 활성");
  });

  test("요청 본문: 필수 작목·작업 코드·작업군·주소·좌표·정원·일급·시간대, 7일 뒤 09~17(12~13 휴게)·9일 뒤 10~15(휴게 없음)", async () => {
    const p = await page();
    await p.click("small");
    const list = bodies(p);
    list.forEach((body, i) => {
      assert.deepEqual(Object.keys(body).sort(), ["cropCode", "dailyWage", "description", "headcount", "latitude", "longitude", "schedules",
        "timeZone", "title", "workGroupId", "workLocation", "workTypeCode"]);
      assert.equal(body.cropCode, "FC03030100030103");
      assert.equal(body.workTypeCode, "0003");
      assert.ok(GROUPS.includes(body.workGroupId));
      assert.ok(body.workLocation.trim().length > 0);
      assert.ok(Number.isFinite(body.latitude) && Math.abs(body.latitude) <= 90);
      assert.ok(Number.isFinite(body.longitude) && Math.abs(body.longitude) <= 180);
      assert.ok(Number.isSafeInteger(body.headcount) && body.headcount > 0);
      assert.equal(body.dailyWage, 120000 + i * 1000);
      assert.equal(body.timeZone, "GMT+9");
      assert.equal(body.title, `[공고조회 시연 abcdef12] 0${i + 1}`);
      assert.match(body.description, /실제 모집이 아닌/);
      assert.deepEqual(body.schedules, [
        { workDate: "2026-12-07", plannedStartAt: "2026-12-07T09:00:00", plannedEndAt: "2026-12-07T17:00:00", breakStartAt: "2026-12-07T12:00:00", breakEndAt: "2026-12-07T13:00:00" },
        { workDate: "2026-12-09", plannedStartAt: "2026-12-09T10:00:00", plannedEndAt: "2026-12-09T15:00:00", breakStartAt: null, breakEndAt: null },
      ]);
    });
  });

  test("'다음 페이지 확인용 공고 25개 준비' → 25개, 제목 번호 01~25, 결과에 ID·제목, 진행 개수 표시", async () => {
    const p = await page();
    await p.click("pages");
    assert.equal(p.posts().length, 25);
    assert.deepEqual(bodies(p).map(b => b.title.slice(-2)), Array.from({ length: 25 }, (_, i) => String(i + 1).padStart(2, "0")));
    const shown = JSON.parse(p.els.result.textContent);
    assert.equal(shown.length, 25);
    assert.deepEqual(shown.map(x => x.jobPostingId), Array.from({ length: 25 }, (_, i) => 501 + i));
    assert.equal(shown[0].title, "[공고조회 시연 abcdef12] 01");
    assert.match(p.els.status.textContent, /시연 공고 25개 준비 완료/);
  });

  test("진행 중: 버튼 비활성, 중복 클릭으로 추가 준비 없음, 진행 개수 'n / 3개 생성 완료'", async () => {
    const server = fakeServer(); server.hold = true;
    const p = await page({ server });
    p.els.small.fire("click"); await settle();
    assert.equal(p.els.small.disabled, true);
    assert.equal(p.els.pages.disabled, true);
    p.els.small.fire("click"); p.els.pages.fire("click"); await settle();
    assert.equal(p.posts().length, 1);
    assert.equal(p.calls.filter(c => c.url === "/api/auth/csrf").length, 1);
    server.holds.shift()(); await settle();
    assert.equal(p.els.status.textContent, "1 / 3개 생성 완료");
    server.hold = false; while (server.holds.length) { server.holds.shift()(); await settle(); }
    await settle();
    assert.equal(p.posts().length, 3);
    assert.equal(server.created.length, 3);
  });
});

describe("기준 날짜", () => {
  test("서울 날짜 기준: UTC 11-30 15:30(서울 12-01 00:30)이면 12-08·12-10", async () => {
    const p = await page({ dateInstants: ["2026-11-30T15:30:00Z"] });
    await p.click("small");
    assert.deepEqual(bodies(p).map(b => b.schedules.map(s => s.workDate)), Array(3).fill(["2026-12-08", "2026-12-10"]));
  });

  test("자정 경계: 시작 시각(서울 23:59:59) 한 번만 확정, 이후 시각이 다음 날이 되어도 25개 모두 같은 날짜", async () => {
    const p = await page({ dateInstants: ["2026-11-30T14:59:59.500Z", "2026-11-30T15:00:01Z"] });
    const before = p.dateCalls();
    await p.click("pages");
    const dates = new Set(bodies(p).map(b => b.schedules.map(s => s.workDate).join(",")));
    assert.deepEqual([...dates], ["2026-12-07,2026-12-09"]);
    assert.equal(p.dateCalls() - before, 1, "준비 요청 중 현재 시각을 한 번만 읽음");
  });

  test("월말·연말 경계 계산: 서울 12-27 → 2027-01-03·2027-01-05", async () => {
    const p = await page({ dateInstants: ["2026-12-27T01:00:00Z"] });
    await p.click("small");
    assert.deepEqual(bodies(p)[0].schedules.map(s => s.workDate), ["2027-01-03", "2027-01-05"]);
  });
});

describe("CSRF 응답 거절", () => {
  for (const variant of ["forbidden", "noName", "cookieName", "authName", "spaceName", "emptyToken", "numberToken", "html"]) {
    test(`${variant} → 등록 요청 없음, 오류 표시, 생성 0개`, async () => {
      const server = fakeServer(); server.csrf = variant;
      const p = await page({ server });
      await p.click("small");
      assert.deepEqual(p.posts(), []);
      assert.match(p.els.status.textContent, /CSRF 토큰을 확인할 수 없습니다\. · 현재까지 생성 0개/);
      assert.equal(p.els.status.dataset.error, "true");
      assert.equal(p.els.small.disabled, false);
    });
  }
  test("소문자 x-xsrf-token 헤더 이름은 허용(그 이름으로 전송)", async () => {
    const server = fakeServer(); server.csrf = "xsrf";
    const p = await page({ server });
    await p.click("small");
    assert.equal(p.posts().length, 3);
    assert.equal(p.posts()[0].headers["x-xsrf-token"], "csrf-SECRET-1");
  });
});

describe("부분 실패·계정 변경", () => {
  test("3번째 등록 실패(500) → 자동 재시도 없음, 확인된 생성 2개 안내, 롤백 표시 없음, 결과에 2개", async () => {
    const server = fakeServer(); server.failAt = 3;
    const p = await page({ server });
    await p.click("small");
    assert.equal(p.posts().length, 3, "실패한 요청을 다시 보내지 않음");
    assert.equal(server.created.length, 2);
    assert.equal(p.els.status.textContent, "HTTP 500 · 가상 서버 오류 · 현재까지 생성 2개");
    assert.equal(p.els.status.dataset.error, "true");
    assert.ok(!/롤백|취소되었|삭제되었|되돌/.test(p.shown()));
    assert.deepEqual(JSON.parse(p.els.result.textContent).map(x => x.jobPostingId), [501, 502]);
    assert.equal(p.els.small.disabled, false);
  });

  test("첫 등록 실패(500) → 생성 0개, 추가 요청 없음", async () => {
    const server = fakeServer(); server.failAt = 1;
    const p = await page({ server });
    await p.click("pages");
    assert.equal(p.posts().length, 1);
    assert.match(p.els.status.textContent, /현재까지 생성 0개/);
  });

  for (const [label, to, pattern] of [
    ["다른 고용주", OTHER_EMPLOYER, /로그인 계정이 바뀌었습니다/],
    ["근로자", WORKER, /고용주 로그인을 다시 확인해 주세요/],
    ["로그아웃", null, /고용주 로그인을 다시 확인해 주세요/],
  ]) {
    test(`1개 등록 후 계정이 ${label}(으)로 바뀜 → 다음 등록 중단, 생성 1개 안내`, async () => {
      const server = fakeServer(); server.switchAfter = 1; server.switchTo = to;
      const p = await page({ server });
      await p.click("pages");
      assert.equal(p.posts().length, 1);
      assert.match(p.els.status.textContent, pattern);
      assert.match(p.els.status.textContent, /현재까지 생성 1개/);
    });
  }

  test("두 번째 준비 실행에서 계정이 바뀌면 이전 고용주로 계속하지 않음", async () => {
    const server = fakeServer();
    const p = await page({ server });
    await p.click("small");
    server.account = OTHER_EMPLOYER;
    await p.click("small");
    assert.equal(p.posts().length, 3);
    assert.match(p.els.status.textContent, /로그인 계정이 바뀌었습니다/);
  });
});

describe("범위·민감정보", () => {
  test("쓰기 요청은 POST /api/job-postings뿐(수정·삭제·초기화·fixture·기존 공고·지원·약정 경로 없음)", async () => {
    const p = await page();
    await p.click("small"); await p.click("pages");
    assert.deepEqual([...new Set(p.writes().map(c => c.method + " " + c.url))], ["POST /api/job-postings"]);
    assert.deepEqual([...new Set(p.calls.map(c => c.url))].sort(), ["/api/auth/csrf", "/api/auth/me", "/api/job-postings"]);
    const paths = new Set([...SCRIPT.matchAll(/'(\/[^']*)'/g)].map(m => m[1]));
    assert.deepEqual([...paths].sort(), ["/api/auth/csrf", "/api/auth/me", "/api/job-postings"], "스크립트의 요청 경로 문자열");
    assert.ok(!/method:'(PUT|PATCH|DELETE)'/.test(SCRIPT), "다른 쓰기 메서드 없음");
  });

  test("CSRF 토큰·세션 쿠키를 화면·console에 표시하지 않고 document.cookie를 읽지 않음", async () => {
    const p = await page();
    await p.click("small");
    const server = fakeServer(); server.failAt = 2;
    const q = await page({ server });
    await q.click("small");
    for (const view of [p, q]) {
      assert.ok(!view.shown().includes("csrf-SECRET"), "토큰 미표시");
      assert.ok(!view.shown().includes("SESSION-SECRET"));
      assert.deepEqual(view.logs, []);
      assert.deepEqual(view.cookieReads, []);
    }
    assert.ok(!/password|비밀번호/i.test(SCRIPT));
  });
});


describe("시연 생성 응답 검증", () => {
  for (const [label, body] of [["본문 없음", null], ["ID 누락", {}], ["문자열 ID", { jobPostingId: "501" }],
    ["0", { jobPostingId: 0 }], ["음수", { jobPostingId: -1 }], ["소수", { jobPostingId: 1.5 }],
    ["안전 정수 초과", { jobPostingId: Number.MAX_SAFE_INTEGER + 1 }]]) {
    test(label + " → 성공 집계 제외·목록 확인 안내·추가 생성 중단", async () => {
      const server = fakeServer(), handle = server.handle;
      server.handle = (url, options) => url === "/api/job-postings" ? { status: 201, body } : handle(url, options);
      const p = await page({ server }); await p.click("small");
      assert.equal(p.posts().length, 1);
      assert.equal(p.els.status.dataset.error, "true");
      assert.match(p.els.status.textContent, /기존 공고 목록을 먼저 확인/);
      assert.match(p.els.status.textContent, /현재까지 생성 0개/);
      assert.ok(!p.els.status.textContent.includes("준비 완료"));
    });
  }
  test("앞의 유효한 생성은 보존하고 잘못된 다음 응답은 집계하지 않음", async () => {
    const server = fakeServer(), handle = server.handle;
    server.handle = (url, options) => url === "/api/job-postings" && server.created.length === 1
      ? { status: 201, body: {} } : handle(url, options);
    const p = await page({ server }); await p.click("small");
    assert.equal(p.posts().length, 2);
    assert.match(p.els.status.textContent, /현재까지 생성 1개/);
    assert.deepEqual(JSON.parse(p.els.result.textContent).map(row => row.jobPostingId), [501]);
    assert.equal(server.created.length, 1);
  });
});


// 검증자 추가(2026-12-01 ux-recheck): 201 이외 성공 상태는 유효한 ID가 있어도 집계하지 않는다.
describe("검증자 추가: 생성 응답 상태 코드", () => {
  for (const status of [200, 202]) {
    test("HTTP " + status + " + 유효한 ID → 성공 집계 제외·추가 생성 중단", async () => {
      const server = fakeServer(), handle = server.handle;
      server.handle = (url, options) => {
        const reply = handle(url, options);
        return url === "/api/job-postings" && reply.status === 201 ? { ...reply, status } : reply;
      };
      const p = await page({ server }); await p.click("small");
      assert.equal(p.posts().length, 1);
      assert.equal(p.els.status.dataset.error, "true");
      assert.match(p.els.status.textContent, /기존 공고 목록을 먼저 확인/);
      assert.match(p.els.status.textContent, /현재까지 생성 0개/);
      assert.ok(!p.els.result.textContent.includes("501"));
      assert.equal(p.els.small.disabled, false, "실패 후 버튼 잠금 해제");
    });
  }
});
