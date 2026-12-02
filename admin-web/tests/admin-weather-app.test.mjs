import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, page } from "./fixtures.mjs";
import { ATTEMPT, COLLECTION, JOB, STATION, SUCCESS_ATTEMPT, SUCCESS_JOB } from "./weather-fixtures.mjs";
installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
const ROOT = "/api/insurance/admin/weather/collection-jobs";
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(); }); };
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, `${text} 버튼`);
  await act(async () => { const previous = location.hash; click(button); if (location.hash !== previous) window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
}
async function go(hash) { await act(async () => { location.hash = hash; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle(); }
async function mount(hash = "#weather") {
  history.replaceState(null, "", "/" + hash); container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
}
async function filter(values) {
  const form = $('[aria-label="기상 수집 조회 조건"]'); for (const [key, value] of Object.entries(values)) setInput(form.querySelector(`[name=${key}]`), value);
  await act(async () => form.requestSubmit()); await settle();
}
const posts = () => fx.calls.filter(call => call.method === "POST");
async function beginRetry() { await press("button", "재시도 준비"); await press("button", "재시도 실행"); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN))
    .always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf-test" }))
    .always("GET", "/api/insurance/weather/stations", () => json(200, [STATION]))
    .always("GET", ROOT + "?limit=20", () => json(200, page([JOB])))
    .always("GET", ROOT + "/301", () => json(200, JOB))
    .always("GET", ROOT + "/301/attempts?limit=20", () => json(200, page([ATTEMPT])))
    .always("GET", "/api/insurance/admin/weather/collections/501", () => json(200, { collection: COLLECTION, pages: ["private-provider-xml"] }))
    .always("GET", "/api/insurance/admin/contracts?limit=20", () => json(200, page([])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });
test("운영 관리는 관리자 세션을 확인하고 실제 목록·관측소 이름을 표시하며 자동 수집하지 않음", async () => {
  await mount(); assert.match($(".admin-weather-results").textContent, /작업 #301/); assert.match($(".admin-weather-results").textContent, /가평 관측소/);
  assert.equal(fx.calls[0].url, "/api/insurance/auth/me"); assert.equal($('[name=password]'), null); assert.equal(posts().length, 0); assert.ok(!$("#main-content").textContent.includes("예시"));
});
test("권한 확인 전에는 작업을 조회하지 않으며 재확인 후 실제 목록 표시", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise); await mount(); assert.equal(fx.calls.length, 1);
  reply.resolve(empty(403)); await settle(); assert.ok($(".admin-access-error")); await press("button", "접근 상태 다시 확인"); assert.ok($(".admin-weather-results"));
});
test("시스템 배치 이력은 관리자 수동 요청과 구분해 표시", async () => {
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, systemRequest: true }])));
  await mount("#weather/301");
  assert.match($(".admin-weather-attempts").textContent, /자동 수집/);
  assert.match($(".admin-weather-attempts").textContent, /시스템 배치/);
  assert.equal(posts().length, 0);
});
test("수집 상태·관측소·관측일은 서버 필터로 전달하고 상세에서 복귀 시 조건 유지", async () => {
  const url = ROOT + "?limit=20&state=FAILED&stationCode=477802A001&date=2026-11-30";
  fx.always("GET", url, () => json(200, page([JOB]))); await mount(); await filter({ state: "FAILED", stationCode: STATION.stationCode, date: JOB.observationDate });
  await press("button", "작업 #301"); await press("button", "목록으로"); assert.equal($('[name=stationCode]').value, STATION.stationCode); assert.equal($('[name=date]').value, JOB.observationDate);
  const before = fx.calls.length; await filter({ stationCode: "../" }); assert.equal(fx.calls.length, before); assert.match($("#main-content").textContent, /표시 개수를 확인/);
});
test("목록 더보기 실패·동일 커서 재시도와 정상 빈 결과 구분", async () => {
  fx.on("GET", ROOT + "?limit=20", json(200, page([JOB], true))).on("GET", ROOT + "?limit=20&beforeId=301", empty(500));
  await mount(); await press("button", "작업 더 불러오기"); assert.match($(".admin-weather-results").textContent, /작업 #301/);
  fx.on("GET", ROOT + "?limit=20&beforeId=301", json(200, page([{ ...JOB, id: 300 }]))); await press("button", "작업 다음 페이지 다시 조회"); assert.match($(".admin-weather-results").textContent, /작업 #300/);
  fx.on("GET", ROOT + "?limit=20", json(200, page([]))); await press("button", "목록 새로고침"); assert.match($(".admin-weather-results").textContent, /조건에 맞는 수집 작업이 없어요/);
});
test("상세는 시도 이력과 독립적으로 실패·복구하며 저장 원본 XML을 화면에 보관하지 않음", async () => {
  fx.on("GET", ROOT + "/301", empty(500)); await mount("#weather/301"); assert.ok($(".admin-query-error")); assert.match($(".admin-weather-attempts").textContent, /1차/);
  fx.on("GET", ROOT + "/301", json(200, SUCCESS_JOB)); await press(".admin-query-error button", "다시 조회"); assert.match($(".admin-weather-original").textContent, /144건/);
  assert.ok(!$("#main-content").textContent.includes("private-provider-xml")); assert.equal(byText(container, "button", "재시도 준비"), undefined);
});
test("시도 이력 더보기는 작업별 커서를 보존하고 실패 후 같은 페이지 조회", async () => {
  fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([{ ...ATTEMPT, id: 702, attemptNumber: 2 }], true)));
  await mount("#weather/301"); fx.on("GET", ROOT + "/301/attempts?limit=20&beforeId=702", empty(500)); await press("button", "시도 더 불러오기");
  fx.on("GET", ROOT + "/301/attempts?limit=20&beforeId=702", json(200, page([ATTEMPT]))); await press("button", "시도 다음 페이지 다시 조회");
  assert.match($(".admin-weather-attempts").textContent, /1차/); assert.equal(fx.calls.filter(call => call.url.endsWith("beforeId=702")).length, 2);
});
test("재시도 준비·취소는 전송하지 않으며 실행 확인 시 CSRF·UUID로 한 번만 전송", async () => {
  await mount("#weather/301"); await press("button", "재시도 준비"); assert.equal(posts().length, 0); await press("button", "취소"); assert.equal(posts().length, 0);
  await press("button", "재시도 준비"); const reply = deferred(); fx.on("POST", ROOT + "/301/retry", reply.promise);
  const button = byText(container, "button", "재시도 실행"); await act(async () => { click(button); click(button); }); await settle(); assert.equal(posts().length, 1);
  const call = posts()[0]; assert.equal(call.init.headers["X-CSRF-TOKEN"], "csrf-test"); assert.match(call.init.headers["Idempotency-Key"], /^[0-9a-f-]{36}$/);
  fx.on("GET", ROOT + "/301", json(200, SUCCESS_JOB)); fx.on("GET", ROOT + "/301/attempts?limit=20", json(200, page([SUCCESS_ATTEMPT, ATTEMPT])));
  reply.resolve(json(200, COLLECTION)); await settle(); assert.match($(".admin-weather-evidence").textContent, /원본 수집 성공/); assert.match($(".admin-weather-attempts").textContent, /2차/);
});
test("응답 유실 뒤에는 자동 재시도하지 않고 같은 요청 키로만 다시 전송", async () => {
  fx.on("POST", ROOT + "/301/retry", new Error("network")); await mount("#weather/301"); await beginRetry();
  assert.equal(posts().length, 1); assert.match($(".admin-weather-retry").textContent, /최종 결과를 확인/);
  const key = posts()[0].init.headers["Idempotency-Key"];
  fx.on("POST", ROOT + "/301/retry", json(200, COLLECTION)); fx.on("GET", ROOT + "/301", json(200, SUCCESS_JOB));
  await press("button", "동일 요청 다시 보내기"); assert.equal(posts().length, 2); assert.equal(posts()[1].init.headers["Idempotency-Key"], key);
});
test("결과 미확인 키는 다른 메뉴를 다녀와도 유지하고 본문 시간 초과에도 새 키를 만들지 않음", async () => {
  fx.on("POST", ROOT + "/301/retry", call => stalledJson(200, call.signal)); await mount("#weather/301"); await beginRetry();
  await act(async () => timers.fire()); await settle(); const key = posts()[0].init.headers["Idempotency-Key"];
  await go("#contracts"); await go("#weather/301"); assert.ok(byText(container, "button", "동일 요청 다시 보내기")); assert.equal(posts().length, 1);
  fx.on("POST", ROOT + "/301/retry", json(200, COLLECTION)); fx.on("GET", ROOT + "/301", json(200, SUCCESS_JOB));
  await press("button", "동일 요청 다시 보내기"); assert.equal(posts()[1].init.headers["Idempotency-Key"], key);
});
test("종료된 실패 영수증 뒤 새 재시도는 새 확인과 새 요청 키를 사용", async () => {
  fx.on("POST", ROOT + "/301/retry", json(503, { code: "WEATHER_SERVICE_UNAVAILABLE", jobId: 301, attemptId: 701 }));
  await mount("#weather/301"); await beginRetry(); const first = posts()[0].init.headers["Idempotency-Key"];
  assert.ok(byText(container, "button", "재시도 준비")); assert.equal(byText(container, "button", "동일 요청 다시 보내기"), undefined);
  fx.on("POST", ROOT + "/301/retry", json(200, COLLECTION)); fx.on("GET", ROOT + "/301", json(200, SUCCESS_JOB)); await beginRetry(); assert.notEqual(posts()[1].init.headers["Idempotency-Key"], first);
});

test("실패 이력 저장 장애 뒤 진행 중인 시도는 같은 키를 유지하고 종료 확인 후에만 새 시도 허용", async () => {
  const running = { ...JOB, state: "RUNNING", attemptCount: 2, leaseExpiresAt: "2026-12-01T09:15:00+09:00", retryable: true, lastErrorCode: null };
  const attempt = { ...ATTEMPT, id: 702, attemptNumber: 2, triggerType: "RETRY", state: "RUNNING", finishedAt: null, errorCode: null };
  const storageError = { code: "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", jobId: 301, attemptId: 702 };
  await mount("#weather/301");
  fx.always("GET", ROOT + "/301", () => json(200, running));
  fx.always("GET", ROOT + "/301/attempts?limit=20", () => json(200, page([attempt, ATTEMPT])));
  fx.on("POST", ROOT + "/301/retry", json(503, storageError)); await beginRetry();
  const key = posts()[0].init.headers["Idempotency-Key"];
  assert.ok(byText(container, "button", "동일 요청 다시 보내기")); assert.equal(byText(container, "button", "재시도 준비"), undefined);
  await go("#contracts"); await go("#weather/301");
  fx.on("POST", ROOT + "/301/retry", json(409, { code: "WEATHER_COLLECTION_IN_PROGRESS", jobId: 301, attemptId: 702 }));
  await press("button", "동일 요청 다시 보내기"); assert.equal(posts()[1].init.headers["Idempotency-Key"], key);
  assert.equal(byText(container, "button", "재시도 준비"), undefined);
  const finished = { ...attempt, state: "FAILED", finishedAt: JOB.updatedAt, errorCode: storageError.code };
  fx.always("GET", ROOT + "/301/attempts?limit=20", () => json(200, page([finished, ATTEMPT])));
  fx.always("GET", ROOT + "/301", () => json(200, { ...JOB, attemptCount: 2, lastErrorCode: storageError.code }));
  fx.on("POST", ROOT + "/301/retry", json(503, storageError));
  await press("button", "동일 요청 다시 보내기"); assert.equal(posts()[2].init.headers["Idempotency-Key"], key);
  assert.ok(byText(container, "button", "재시도 준비")); assert.equal(byText(container, "button", "동일 요청 다시 보내기"), undefined);
  fx.on("POST", ROOT + "/301/retry", new Error("network")); await beginRetry(); assert.notEqual(posts()[3].init.headers["Idempotency-Key"], key);
});

test("새 재시도 진행 중과 시간 초과 뒤에는 이전 시도의 결과 안내를 표시하지 않음", async () => {
  fx.on("POST", ROOT + "/301/retry", json(503, { code: "WEATHER_SERVICE_UNAVAILABLE", jobId: 301, attemptId: 701 }));
  await mount("#weather/301"); await beginRetry(); assert.match($(".live-weather-workspace > .review-selection-right > .notice-blue").textContent, /기상 제공 서버에 연결하지 못했어요/);
  const response = deferred(); let signal;
  fx.on("POST", ROOT + "/301/retry", call => { signal = call.signal; return response.promise; }); await beginRetry();
  assert.ok(!$(".live-weather-workspace > .review-selection-right > .notice-blue"), "새 요청을 시작하면 이전 결과 안내를 지워야 함");
  response.resolve(stalledJson(200, signal)); await settle(); await act(async () => timers.fire()); await settle();
  assert.ok(!$(".live-weather-workspace > .review-selection-right > .notice-blue"), "결과 미확인 상태에도 이전 결과 안내를 표시하면 안 됨"); assert.ok(byText(container, "button", "동일 요청 다시 보내기"));
});

for (const status of [500, 403]) test(`저장 실패 뒤 종료 이력 조회 ${status}는 키 해제·접근 오류 규칙 유지`, async () => {
  await mount("#weather/301");
  fx.on("POST", ROOT + "/301/retry", json(503, { code: "WEATHER_COLLECTION_STORAGE_UNAVAILABLE", jobId: 301, attemptId: 702 }));
  fx.on("GET", ROOT + "/301/attempts?limit=20", empty(status)); await beginRetry();
  if (status === 403) {
    assert.ok($(".admin-access-error")); assert.ok(!$(".admin-weather-evidence"));
  } else {
    assert.ok(byText(container, "button", "동일 요청 다시 보내기")); assert.equal(byText(container, "button", "재시도 준비"), undefined);
    const key = posts()[0].init.headers["Idempotency-Key"];
    fx.on("POST", ROOT + "/301/retry", new Error("network")); await press("button", "동일 요청 다시 보내기");
    assert.equal(posts()[1].init.headers["Idempotency-Key"], key);
  }
});
test("자기 요청이 진행 중이면 같은 키를 유지하고 다른 실행에 막혔으면 상태를 새로 조회", async () => {
  fx.on("POST", ROOT + "/301/retry", json(409, { code: "WEATHER_COLLECTION_IN_PROGRESS", jobId: 301, attemptId: 701 })); await mount("#weather/301"); await beginRetry();
  assert.ok(byText(container, "button", "동일 요청 다시 보내기"));
  fx.on("POST", ROOT + "/301/retry", json(409, { code: "WEATHER_COLLECTION_IN_PROGRESS", jobId: 301 }));
  fx.on("GET", ROOT + "/301", json(200, { ...JOB, state: "RUNNING", leaseExpiresAt: "2026-12-01T11:00:00+09:00", retryable: false, lastErrorCode: null }));
  await press("button", "동일 요청 다시 보내기"); assert.equal(byText(container, "button", "재시도 준비"), undefined); assert.equal(byText(container, "button", "동일 요청 다시 보내기"), undefined);
});
test("정상 실행 중은 재시도 버튼이 없고 만료 실행은 서버 retryable에 따라 복구", async () => {
  const running = { ...JOB, state: "RUNNING", leaseExpiresAt: "2026-12-01T11:00:00+09:00", retryable: false, lastErrorCode: null };
  fx.on("GET", ROOT + "/301", json(200, running)); await mount("#weather/301"); assert.equal(byText(container, "button", "재시도 준비"), undefined); assert.equal(posts().length, 0);
  fx.on("GET", ROOT + "/301", json(200, { ...running, retryable: true })); await press("button", "상세 새로고침"); assert.match($(".admin-weather-retry").textContent, /실행 기한이 만료/); assert.ok(byText(container, "button", "재시도 준비"));
});
test("늦은 재시도 응답은 다른 메뉴의 입력과 화면을 변경하지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("POST", ROOT + "/301/retry", reply.promise); await mount("#weather/301"); await beginRetry();
  await go("#contracts"); setInput($('[name=name]'), "작성 중 입력"); reply.resolve(json(200, COLLECTION)); await settle();
  assert.equal($('[name=name]').value, "작성 중 입력"); assert.ok($(".admin-contract-results")); assert.equal($(".admin-weather-evidence"), null);
});
for (const status of [401, 403]) test(`${status} 재시도 권한 오류는 자료를 제거하고 새 접근 확인 전 다시 실행하지 않음`, async () => {
  fx.on("POST", ROOT + "/301/retry", call => stalledJson(status, call.signal)); await mount("#weather/301"); await beginRetry(); assert.ok($(".admin-access-error")); assert.equal($(".admin-weather-evidence"), null);
  await press("button", "접근 상태 다시 확인"); assert.ok(byText(container, "button", "동일 요청 다시 보내기")); assert.equal(posts().length, 1);
});

test("미확인 재시도 뒤 사전 인증 401도 기존 대상·키를 보존하고 같은 관리자 복구 후 재사용", async () => {
  fx.on("POST", ROOT + "/301/retry", new Error("lost-response")); await mount("#weather/301"); await beginRetry();
  const key = posts()[0].init.headers["Idempotency-Key"];
  fx.on("GET", "/api/insurance/auth/me", empty(401)); await press("button", "동일 요청 다시 보내기"); assert.ok($(".admin-access-error")); assert.equal(posts().length, 1);
  await press("button", "접근 상태 다시 확인"); fx.on("POST", ROOT + "/301/retry", json(200, COLLECTION)); await press("button", "동일 요청 다시 보내기");
  assert.equal(posts()[1].init.headers["Idempotency-Key"], key);
});
test("목록·이력 권한 상실은 기존 상세도 제거하고 안전한 접근 오류 표시", async () => {
  const reply = deferred(); let signal; fx.on("GET", ROOT + "/301/attempts?limit=20", call => { signal = call.signal; return reply.promise; });
  await mount("#weather/301"); assert.ok($(".admin-weather-evidence")); reply.resolve(stalledJson(403, signal)); await settle(); assert.ok($(".admin-access-error")); assert.equal($(".admin-weather-evidence"), null);
});
test("기준정보 화면은 서버 관측소를 검색하고 수정·동기화·수집을 요청하지 않음", async () => {
  await mount(); await press("button", "관측소 기준정보 보기"); assert.equal(location.hash, "#stations"); assert.match($(".admin-weather-stations").textContent, /가평 관측소/);
  await act(async () => setInput($(".live-station-search input"), "없는 곳")); await settle(); assert.match($(".admin-weather-stations").textContent, /조건에 맞는 관측소가 없어요/); assert.equal(posts().length, 0);
});
test("기준정보 장애는 작업 이력을 막지 않고 별도로 재조회", async () => {
  fx.on("GET", "/api/insurance/weather/stations", empty(500)); await mount(); assert.match($(".admin-weather-results").textContent, /477802A001/); assert.ok($(".admin-query-error"));
  await press(".admin-query-error button", "다시 조회"); assert.match($(".admin-weather-results").textContent, /가평 관측소/);
});
test("잘못된 작업 URL·없는 작업은 예시 데이터로 대체하지 않음", async () => {
  await mount("#weather/abc"); assert.match($("#main-content").textContent, /수집 작업 번호를 확인/); assert.ok(fx.calls.every(call => !call.url.startsWith(ROOT)));
  fx.on("GET", ROOT + "/999", json(404, { code: "WEATHER_COLLECTION_JOB_NOT_FOUND" })); fx.on("GET", ROOT + "/999/attempts?limit=20", json(404, { code: "WEATHER_COLLECTION_JOB_NOT_FOUND" }));
  await go("#weather/999"); assert.match($("#main-content").textContent, /수집 작업을 찾을 수 없어요/); assert.equal($(".admin-weather-evidence"), null);
});
test("명시적 시안은 실제 요청 없이 유지하고 실제 조회 자료·요청 키를 저장소에 남기지 않음", async () => {
  await mount("?preview=1#weather/305"); assert.equal(fx.calls.length, 0); assert.match($("#main-content").textContent, /수집 작업 정보/);
  assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
});

test("실제 실패 재시도의 미확인 요청 키와 서버 응답을 브라우저 저장소에 쓰지 않음", async () => {
  localStorage.setItem("old-preview", "unchanged");
  fx.on("POST", ROOT + "/301/retry", new Error("network")); await mount("#weather/301"); await beginRetry();
  assert.ok(byText(container, "button", "동일 요청 다시 보내기"));
  assert.equal(localStorage.length, 1); assert.equal(localStorage.getItem("old-preview"), "unchanged"); assert.equal(sessionStorage.length, 0);
});
