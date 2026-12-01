import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, page } from "./fixtures.mjs";
import { ATTEMPT, COLLECTION, JOB, STATION, SUCCESS_JOB } from "./weather-fixtures.mjs";
installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
const ROOT = "/api/insurance/admin/weather/collections", JOB_ROOT = "/api/insurance/admin/weather/collection-jobs";
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(); }); };
const posts = () => fx.calls.filter(call => call.method === "POST");
async function press(text) { const button = byText(container, "button", text); assert.ok(button, text); await act(async () => click(button)); await settle(); }
async function go(hash) { await act(async () => { location.hash = hash; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle(); }
async function mount() {
  history.replaceState(null, "", "/#weather"); container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
}
async function prepare(values = {}) {
  const form = $('[aria-label="기상자료 수집 요청"]'); assert.ok(form);
  for (const [name, value] of Object.entries({ stationCode: STATION.stationCode, date: JOB.observationDate, ...values })) setInput(form.querySelector(`[name=${name}]`), value);
  await act(async () => form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }))); await settle();
}
async function start() { await prepare(); await press("수집 실행"); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN))
    .always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf-test" }))
    .always("GET", "/api/insurance/weather/stations", () => json(200, [STATION]))
    .always("GET", JOB_ROOT + "?limit=20", () => json(200, page([JOB])))
    .always("GET", JOB_ROOT + `?limit=20&stationCode=${STATION.stationCode}&date=${JOB.observationDate}`, () => json(200, page([JOB])))
    .always("GET", JOB_ROOT + "/301", () => json(200, JOB))
    .always("GET", JOB_ROOT + "/301/attempts?limit=20", () => json(200, page([ATTEMPT])))
    .always("GET", "/api/insurance/admin/contracts?limit=20", () => json(200, page([])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("수집 관측소는 서버 목록을 사용하고 준비·취소만으로는 전송하지 않음", async () => {
  await mount(); assert.match($('.admin-weather-collection select').textContent, /가평 관측소/); assert.equal(posts().length, 0);
  await prepare(); assert.match($(".admin-weather-collection").textContent, /477802A001.*2026-11-30/); assert.equal(posts().length, 0);
  await press("수집 취소"); assert.ok($('[aria-label="기상자료 수집 요청"]')); assert.equal(posts().length, 0);
});

for (const isEmpty of [false, true]) test(`실행 확인 후 수집 결과 ${isEmpty ? "0건" : "144건"}를 표시하고 해당 작업 목록으로 조회 조건 갱신`, async () => {
  fx.on("POST", ROOT, json(200, isEmpty ? { ...COLLECTION, state: "EMPTY", observationCount: 0 } : COLLECTION)); await mount(); await start();
  assert.equal(posts().length, 1); const call = posts()[0]; assert.deepEqual(JSON.parse(call.init.body), { stationCode: STATION.stationCode, date: JOB.observationDate });
  assert.equal(call.init.headers["X-CSRF-TOKEN"], "csrf-test"); assert.match(call.init.headers["Idempotency-Key"], /^[0-9a-f-]{36}$/);
  assert.match($(".weather-collection-result").textContent, isEmpty ? /0건.*빈 응답/ : /144건/);
  const filters = $('[aria-label="기상 수집 조회 조건"]'); assert.equal(filters.querySelector('[name=stationCode]').value, STATION.stationCode); assert.equal(filters.querySelector('[name=date]').value, JOB.observationDate);
  assert.ok(fx.calls.some(call => call.url === JOB_ROOT + `?limit=20&stationCode=${STATION.stationCode}&date=${JOB.observationDate}`));
});

test("빠른 중복 클릭은 한 번만 전송하고 처리 중에는 대상을 바꿀 수 없음", async () => {
  const response = deferred(); fx.on("POST", ROOT, response.promise); await mount(); await prepare();
  const button = byText(container, "button", "수집 실행"); await act(async () => { click(button); click(button); }); await settle();
  assert.equal(posts().length, 1); assert.ok(!$('[aria-label="기상자료 수집 요청"]')); assert.ok(byText(container, "button", "수집 요청 처리 중…").disabled);
  response.resolve(json(200, COLLECTION)); await settle(); assert.ok($(".weather-collection-result"));
});

test("응답 유실 시 대상·키를 메뉴 이동 후에도 유지하고 같은 수집 요청으로 재전송", async () => {
  fx.on("POST", ROOT, new Error("network")); await mount(); await start(); const first = posts()[0];
  assert.ok(byText(container, "button", "같은 수집 요청 다시 보내기")); await go("#contracts"); await go("#weather");
  assert.ok(!$('[aria-label="기상자료 수집 요청"]')); assert.equal(posts().length, 1);
  fx.on("POST", ROOT, json(200, COLLECTION)); await press("같은 수집 요청 다시 보내기");
  assert.equal(posts()[1].init.headers["Idempotency-Key"], first.init.headers["Idempotency-Key"]); assert.equal(posts()[1].init.body, first.init.body);
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});

test("수집 본문 시간 초과와 잘못된 성공 응답에서도 키를 새로 만들지 않음", async () => {
  fx.on("POST", ROOT, call => stalledJson(200, call.signal)); await mount(); await start(); await act(async () => timers.fire()); await settle();
  const key = posts()[0].init.headers["Idempotency-Key"];
  fx.on("POST", ROOT, json(200, { ...COLLECTION, observationDate: "2026-11-29" })); await press("같은 수집 요청 다시 보내기");
  assert.equal(posts()[1].init.headers["Idempotency-Key"], key); assert.ok(byText(container, "button", "같은 수집 요청 다시 보내기"));
});

test("저장 장애로 RUNNING이면 동일 수집 키를 유지하고 해당 종료 이력 후에만 새 수집 허용", async () => {
  fx.on("POST", ROOT, json(503, { code: "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", jobId: 301, attemptId: 701 }));
  fx.on("GET", JOB_ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, state: "RUNNING", finishedAt: null, errorCode: null }])));
  await mount(); await start(); const key = posts()[0].init.headers["Idempotency-Key"];
  assert.ok(byText(container, "button", "같은 수집 요청 다시 보내기")); assert.ok(!$('[aria-label="기상자료 수집 요청"]'));
  fx.on("POST", ROOT, json(503, { code: "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", jobId: 301, attemptId: 701 }));
  fx.on("GET", JOB_ROOT + "/301/attempts?limit=20", json(200, page([ATTEMPT]))); await press("같은 수집 요청 다시 보내기");
  assert.equal(posts()[1].init.headers["Idempotency-Key"], key); assert.match($(".weather-collection-result").textContent, /시도 #701 종료 확인/);
  assert.ok(byText(container, "button", "수집 작업 #301 보기"));
  fx.on("POST", ROOT, new Error("network")); await start(); assert.notEqual(posts()[2].init.headers["Idempotency-Key"], key); assert.ok(!$(".weather-collection-result"));
});

test("확정 실패는 작업 상세로 연결하고 다른 대상의 실패 응답은 미확인으로 유지", async () => {
  fx.on("POST", ROOT, json(503, { code: "WEATHER_SERVICE_UNAVAILABLE", jobId: 301, attemptId: 701 })); await mount(); await start();
  assert.ok(byText(container, "button", "수집 작업 #301 보기"));
  const button = byText(container, "button", "수집 작업 #301 보기"); await act(async () => { click(button); window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
  assert.match($(".admin-weather-evidence").textContent, /수집 작업/); await go("#weather");
  fx.on("POST", ROOT, json(503, { code: "WEATHER_SERVICE_UNAVAILABLE", jobId: 301, attemptId: 701 }));
  fx.on("GET", JOB_ROOT + "/301", json(200, { ...JOB, stationCode: "OTHER" })); await start();
  assert.ok(byText(container, "button", "같은 수집 요청 다시 보내기")); assert.ok(!$(".weather-collection-result"));
});

test("잘못된 날짜·빈 관측소는 준비 단계에서 거절하고 기준정보 장애에는 새 수집을 제공하지 않음", async () => {
  await mount(); await prepare({ date: "2099-12-31" }); assert.match($(".admin-weather-collection").textContent, /과거 날짜로 선택/); assert.equal(posts().length, 0);
  await prepare({ stationCode: "" }); assert.match($(".admin-weather-collection").textContent, /대상 관측소 코드/); assert.equal(posts().length, 0);
  await go("#contracts"); fx.on("GET", "/api/insurance/weather/stations", empty(500)); await go("#weather"); assert.ok(!$('[aria-label="기상자료 수집 요청"]')); assert.ok($(".admin-weather-results"));
});

test("늦은 수집 응답은 이동한 화면의 입력·알림을 바꾸지 않음", async () => {
  const response = deferred(); response.promise.ignoreAbort = true; fx.on("POST", ROOT, response.promise); await mount(); await start();
  await go("#contracts"); setInput($('[name=name]'), "검색 작성 중"); response.resolve(json(200, COLLECTION)); await settle();
  assert.equal($('[name=name]').value, "검색 작성 중"); assert.ok(!$(".weather-collection-result"));
  await go("#weather"); assert.ok(byText(container, "button", "같은 수집 요청 다시 보내기"));
});

for (const status of [401, 403]) test(`${status} 수집 응답은 실제 자료를 지우고 접근 재확인 전 전송하지 않음`, async () => {
  fx.on("POST", ROOT, call => stalledJson(status, call.signal)); await mount(); await start();
  assert.ok($(".admin-access-error")); assert.ok(!$(".admin-weather-collection")); assert.ok(!$(".admin-weather-results"));
  await press("접근 상태 다시 확인"); assert.ok(byText(container, "button", "같은 수집 요청 다시 보내기")); assert.equal(posts().length, 1);
});

test("계정 변경 시 이전 관리자의 미확인 수집 요청을 새 관리자에게 표시하지 않음", async () => {
  fx.on("POST", ROOT, new Error("network")); await mount(); await start(); const key = posts()[0].init.headers["Idempotency-Key"];
  await go("#contracts"); fx.always("GET", "/api/insurance/auth/me", () => json(200, { ...ADMIN, id: 2 })); await go("#weather");
  assert.ok($('[aria-label="기상자료 수집 요청"]')); assert.equal(byText(container, "button", "같은 수집 요청 다시 보내기"), undefined);
  fx.on("POST", ROOT, json(200, COLLECTION)); await start(); assert.notEqual(posts()[1].init.headers["Idempotency-Key"], key);
});

test("미확인 수집과 같은 관측소·날짜의 상세에서는 별도 재시도 대신 동일 요청 확인으로 안내", async () => {
  fx.on("POST", ROOT, new Error("network")); await mount(); await start(); const key = posts()[0].init.headers["Idempotency-Key"];
  await go("#weather/301"); assert.equal(byText(container, "button", "재시도 준비"), undefined); assert.ok(byText(container, "button", "수집 요청 확인으로"));
  await act(async () => { click(byText(container, "button", "수집 요청 확인으로")); window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
  fx.on("POST", ROOT, json(200, COLLECTION)); await press("같은 수집 요청 다시 보내기"); assert.equal(posts()[1].init.headers["Idempotency-Key"], key);
});

test("성공 응답이 유실된 재시도는 같은 대상의 신규 수집을 막고 기존 키 확인으로 안내", async () => {
  await mount(); await go("#weather/301");
  fx.on("POST", JOB_ROOT + "/301/retry", new Error("lost-success-response")); await press("재시도 준비"); await press("재시도 실행");
  const key = posts()[0].init.headers["Idempotency-Key"];
  fx.always("GET", JOB_ROOT + "/301", () => json(200, SUCCESS_JOB));
  fx.always("GET", "/api/insurance/admin/weather/collections/501", () => json(200, { collection: COLLECTION, pages: [] }));
  await go("#weather"); await prepare();
  assert.equal(posts().length, 1); assert.ok(byText(container, "button", "미확인 재시도 작업 #301 확인"));
  assert.equal(byText(container, "button", "수집 실행"), undefined);
  await act(async () => { click(byText(container, "button", "미확인 재시도 작업 #301 확인")); window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
  fx.on("POST", JOB_ROOT + "/301/retry", json(200, COLLECTION)); await press("동일 요청 다시 보내기");
  assert.equal(posts().length, 2); assert.equal(posts()[1].url, JOB_ROOT + "/301/retry"); assert.equal(posts()[1].init.headers["Idempotency-Key"], key);
});

test("다른 대상에 미확인 재시도가 있어도 새 날짜의 수집은 계속 허용", async () => {
  await mount(); await go("#weather/301");
  fx.on("POST", JOB_ROOT + "/301/retry", new Error("lost-response")); await press("재시도 준비"); await press("재시도 실행"); await go("#weather");
  await prepare({ date: "2026-11-29" }); fx.on("POST", ROOT, json(200, { ...COLLECTION, observationDate: "2026-11-29" }));
  await press("수집 실행"); assert.equal(posts().length, 2); assert.equal(posts()[1].url, ROOT);
  assert.equal(JSON.parse(posts()[1].init.body).date, "2026-11-29");
});

test("첫 수집 응답 유실 뒤 인증 확인 401은 기존 키를 보존하고 동일 계정 복구 후 같은 본문으로 재전송", async () => {
  fx.on("POST", ROOT, new Error("lost-success-response")); await mount(); await start(); const first = posts()[0];
  fx.on("GET", "/api/insurance/auth/me", empty(401)); await press("같은 수집 요청 다시 보내기");
  assert.ok($(".admin-access-error")); assert.equal(posts().length, 1);
  await press("접근 상태 다시 확인"); assert.ok(byText(container, "button", "같은 수집 요청 다시 보내기"));
  fx.on("POST", ROOT, json(200, COLLECTION)); await press("같은 수집 요청 다시 보내기");
  assert.equal(posts()[1].init.headers["Idempotency-Key"], first.init.headers["Idempotency-Key"]); assert.equal(posts()[1].init.body, first.init.body);
});

test("저장 장애 후 시도 이력 403도 원래 수집 키를 보존하며 다른 계정에는 복구하지 않음", async () => {
  fx.on("POST", ROOT, json(503, { code: "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", jobId: 301, attemptId: 701 }));
  fx.on("GET", JOB_ROOT + "/301/attempts?limit=20", empty(403)); await mount(); await start(); const first = posts()[0];
  assert.ok($(".admin-access-error"));
  fx.always("GET", "/api/insurance/auth/me", () => json(200, { ...ADMIN, id: 2 })); await press("접근 상태 다시 확인");
  assert.ok($('[aria-label="기상자료 수집 요청"]')); assert.equal(byText(container, "button", "같은 수집 요청 다시 보내기"), undefined);
  await go("#contracts"); fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN)); await go("#weather");
  assert.ok(byText(container, "button", "같은 수집 요청 다시 보내기")); assert.equal(posts().length, 1);
  fx.on("POST", ROOT, json(503, { code: "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", jobId: 301, attemptId: 701 }));
  await press("같은 수집 요청 다시 보내기"); assert.equal(posts()[1].init.headers["Idempotency-Key"], first.init.headers["Idempotency-Key"]); assert.equal(posts()[1].init.body, first.init.body);
  assert.match($(".weather-collection-result").textContent, /시도 #701 종료 확인/);
});

for (const status of [401, 403]) test(`최초 수집 POST 전 인증 ${status}는 전송하지 않은 키만 정리`, async () => {
  await mount(); fx.on("GET", "/api/insurance/auth/me", empty(status)); await start();
  assert.ok($(".admin-access-error")); assert.equal(posts().length, 0);
  await press("접근 상태 다시 확인"); assert.ok($('[aria-label="기상자료 수집 요청"]')); assert.equal(byText(container, "button", "같은 수집 요청 다시 보내기"), undefined);
});

for (const submit of [false, true]) test(`수집 응답 대기 중 ${submit ? "제출한 최신 조회" : "제출 전 편집"} 조건은 결과 도착 후에도 유지`, async () => {
  const response = deferred(); fx.on("POST", ROOT, response.promise); await mount(); await start();
  const query = $('[aria-label="기상 수집 조회 조건"]');
  setInput(query.querySelector('[name=stationCode]'), "477801A001"); setInput(query.querySelector('[name=date]'), "2026-11-29");
  if (submit) {
    fx.on("GET", JOB_ROOT + "?limit=20&stationCode=477801A001&date=2026-11-29", json(200, page([{ ...JOB, id: 302, stationCode: "477801A001", observationDate: "2026-11-29" }])));
    await act(async () => query.requestSubmit()); await settle();
  }
  const before = fx.calls.filter(call => call.url.startsWith(JOB_ROOT + "?")).length;
  response.resolve(json(200, COLLECTION)); await settle();
  const current = $('[aria-label="기상 수집 조회 조건"]');
  assert.equal(current.querySelector('[name=stationCode]').value, "477801A001"); assert.equal(current.querySelector('[name=date]').value, "2026-11-29");
  assert.equal(fx.calls.filter(call => call.url.startsWith(JOB_ROOT + "?")).length, before);
  assert.match($(".admin-weather-results").textContent, submit ? /작업 #302/ : /작업 #301/); assert.match($(".weather-collection-result").textContent, /144건/);
  await press("수집 대상 목록 보기"); assert.equal($('[aria-label="기상 수집 조회 조건"] [name=stationCode]').value, STATION.stationCode);
  assert.equal($('[aria-label="기상 수집 조회 조건"] [name=date]').value, JOB.observationDate);
});
