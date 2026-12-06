import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, flush, installDom, installFetch, json, empty, viteServer } from "./support.mjs";
import { ADMIN } from "./fixtures.mjs";
import { batch, BATCH_DATE } from "./weather-batch-fixtures.mjs";
installDom(); const React = await import("react"), { createRoot } = await import("react-dom/client"); const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close()); const {useWeatherBatch}=await vite.ssrLoadModule("/src/hooks/useWeatherBatch.ts");
const {default:Picker}=await vite.ssrLoadModule("/src/components/WeatherBatchDatePicker.tsx");
function Card({adminId,onDenied,onOpenJobs}){const [date,setDate]=React.useState(BATCH_DATE),q=useWeatherBatch(date,adminId,onDenied),d=q.data;const running=d?.state==='RUNNING';return h('section',null,h(Picker,{value:date,onChange:setDate}),h('div',{className:'overview-number'},h('b',null,d?d.successRate:'—')),h('div',{className:'preview-collection-actions'},h('button',{className:'primary',disabled:!d||q.loading||q.posting||!!q.error||running||d.state==='SUCCEEDED',onClick:()=>q.start(d.state==='COMPLETED_WITH_FAILURES')},q.posting?'수집 등록 중':d?.state==='COMPLETED_WITH_FAILURES'?'실패 건 재시도':'기상자료 수집'),h('button',{onClick:()=>{const u=new URL(location.href);u.searchParams.set('weatherDate',date);history.replaceState(null,'',u);onOpenJobs();}},'작업 보기')),q.error&&h('p',{role:'alert'},q.error),q.error&&h('button',{onClick:q.reload},'수집 상태 다시 확인'));}
const ROOT = "/api/insurance/admin/weather/batches", SECOND = "2025-08-13";
let fx, root, container, denied, opened, polls, realSet, realClear;
const $ = s => document.querySelector(s);
const settle = async () => act(async () => { await flush(); });
async function press(selector, text) { const node = text ? byText(document, selector, text) : $(selector); assert.ok(node, text ?? selector); await act(async () => click(node)); await settle(); }
async function mount() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(Card, { adminId: ADMIN.id, onDenied: e => denied.push(e), onOpenJobs: () => opened++ }))); await settle(); }
async function preset(date) { if (!$('.preview-calendar')) await press('[aria-label="수집 기준 날짜 선택"]'); await press(".calendar-preset", date.replaceAll("-", ".")); }
beforeEach(() => {
  history.replaceState(null, "", "/#dashboard"); fx = installFetch(); denied = []; opened = 0; polls = new Map(); let next = 0;
  realSet = globalThis.setTimeout; realClear = globalThis.clearTimeout;
  globalThis.setTimeout = (fn, ms, ...args) => { if (ms !== 1500) return realSet(fn, ms, ...args); const id = "poll-" + ++next; polls.set(id, fn); return id; };
  globalThis.clearTimeout = id => { if (!polls.delete(id)) realClear(id); };
  fx.always("GET", ROOT + "?date=" + BATCH_DATE, () => json(200, batch())).always("GET", ROOT + "?date=" + SECOND, () => json(200, batch(SECOND)))
    .always("GET", "/api/insurance/auth/me", () => json(200, ADMIN)).always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf" }));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } globalThis.setTimeout = realSet; globalThis.clearTimeout = realClear; });
test("지정 날짜 바로가기는 달력을 유지하고 해당 월·선택 날짜를 표시", async () => {
  await mount(); await preset(SECOND); assert.ok($(".preview-calendar")); assert.match($(".calendar-navigation strong").textContent, /2025년 8월/);
  assert.equal($('[data-day="2025-08-13"]').getAttribute("aria-pressed"), "true"); assert.equal(document.activeElement, $('[data-day="2025-08-13"]'));
  await preset(BATCH_DATE); assert.match($(".calendar-navigation strong").textContent, /2025년 7월/); assert.equal($('[data-day="2025-07-17"]').getAttribute("aria-pressed"), "true");
  assert.equal(document.querySelectorAll(".calendar-day").length, 42);
  await press('[data-day="2025-07-22"]'); assert.equal($(".preview-calendar"), null); assert.match($(".station-picker-trigger").textContent, /2025.07.22/);
});
test("수집 훅은 응답0→50→100과 중복 등록·완료 후 폴링 방지를 유지", async () => {
  fx.on("POST", ROOT, json(202, batch(BATCH_DATE, 0, 0, true))); await mount(); await press("button", "기상자료 수집");
  assert.equal($(".preview-collection-actions .primary").disabled, true); assert.equal(polls.size, 1);
  async function tick(value) { fx.on("GET", ROOT + "?date=" + BATCH_DATE, json(200, value)); const [id, fn] = polls.entries().next().value; polls.delete(id); await act(async () => fn()); await settle(); }
  await tick(batch(BATCH_DATE, 23, 0, true)); assert.equal($(".overview-number b").textContent, "50");
  await tick(batch(BATCH_DATE, 46, 0, true)); assert.equal($(".overview-number b").textContent, "100"); assert.equal(polls.size, 0);
  assert.equal(fx.calls.filter(c => c.method === "POST").length, 1); assert.deepEqual(JSON.parse(fx.calls.find(c => c.method === "POST").init.body), { date: BATCH_DATE, retryFailed: false });
});
test("날짜 이동은 이전 조회를 취소하고 늦은 응답·폴링이 새 날짜에 섞이지 않음", async () => {
  const old = deferred(); old.promise.ignoreAbort = true; fx.on("GET", ROOT + "?date=" + BATCH_DATE, old.promise); await mount();
  await preset(SECOND); assert.equal(fx.calls[0].signal.aborted, true); old.resolve(json(200, batch(BATCH_DATE, 46, 0, true))); await settle();
  assert.equal($(".overview-number b").textContent, "0"); assert.match($(".station-picker-trigger").textContent, /2025.08.13/); assert.equal(polls.size, 0);
});

for (const result of [batch(), batch(BATCH_DATE, 23, 0, true), batch(BATCH_DATE, 46, 0, true)])
test(`A → B → A 재진입은 이전 등록 상태를 버리고 최신 ${result.state}를 표시`, async () => {
  const oldPost = deferred(), oldRead = deferred(); oldPost.promise.ignoreAbort = true; oldRead.promise.ignoreAbort = true;
  fx.on("POST", ROOT, oldPost.promise); await mount(); await press("button", "기상자료 수집");
  assert.match($(".preview-collection-actions .primary").textContent, /수집 등록 중/);
  fx.on("GET", ROOT + "?date=" + SECOND, oldRead.promise); await preset(SECOND);
  fx.on("GET", ROOT + "?date=" + BATCH_DATE, json(200, result)); await preset(BATCH_DATE);
  try {
    assert.equal(fx.calls.find(c => c.method === "POST").signal.aborted, true);
    assert.equal(fx.calls.find(c => c.url === ROOT + "?date=" + SECOND).signal.aborted, true);
    assert.ok(!$(".preview-collection-actions").textContent.includes("수집 등록 중"));
    assert.equal($(".overview-number b").textContent, String(result.successRate));
    assert.equal($(".preview-collection-actions .primary").disabled, result.state !== "NOT_STARTED");
    assert.equal(polls.size, result.state === "RUNNING" ? 1 : 0);
  } finally {
    oldPost.resolve(json(202, batch(BATCH_DATE, 2, 0, true))); oldRead.resolve(json(200, batch(SECOND, 46, 0, true))); await settle();
  }
  assert.equal($(".overview-number b").textContent, String(result.successRate));
  assert.ok(!$(".preview-collection-actions").textContent.includes("수집 등록 중"));
});

test("A → B → A 재진입은 이전 조회 오류도 새 범위에 재사용하지 않음", async () => {
  fx.on("GET", ROOT + "?date=" + BATCH_DATE, empty(503)); await mount(); assert.ok($("[role=alert]"));
  const old = deferred(); old.promise.ignoreAbort = true; fx.on("GET", ROOT + "?date=" + SECOND, old.promise); await preset(SECOND);
  await preset(BATCH_DATE);
  try { assert.equal($("[role=alert]"), null); assert.equal($(".preview-collection-actions .primary").disabled, false); }
  finally { old.resolve(json(200, batch(SECOND))); await settle(); }
});
test("조회 실패는0%로 가장하지 않고 재조회로 복구", async () => {
  fx.on("GET", ROOT + "?date=" + BATCH_DATE, empty(503)); await mount(); assert.equal($(".overview-number b").textContent, "—"); assert.ok($("[role=alert]"));
  await press("button", "수집 상태 다시 확인"); assert.equal($(".overview-number b").textContent, "0"); assert.equal($("[role=alert]"), null);
});
test("실패 대상만 재개하며 작업 보기는 선택한 관측일로 이동", async () => {
  fx.on("GET", ROOT + "?date=" + BATCH_DATE, json(200, batch(BATCH_DATE, 45, 1, true)));
  fx.on("POST", ROOT, json(202, batch(BATCH_DATE, 45, 0, true))); await mount(); await press("button", "실패 건 재시도");
  assert.deepEqual(JSON.parse(fx.calls.find(c => c.method === "POST").init.body), { date: BATCH_DATE, retryFailed: true });
  assert.equal($(".overview-number b").textContent, "98"); await press("button", "작업 보기"); assert.equal(opened, 1); assert.equal(new URLSearchParams(location.search).get("weatherDate"), BATCH_DATE);
});
test("권한 상실은 공통 접근 오류로 전달하며 화면 이탈 시 요청과 폴링 정리", async () => {
  fx.on("GET", ROOT + "?date=" + BATCH_DATE, empty(403)); await mount(); assert.equal(denied[0].status, 403);
  await act(async () => root.unmount()); root = null; container.remove();
  fx.on("GET", ROOT + "?date=" + BATCH_DATE, json(200, batch(BATCH_DATE, 2, 0, true))); await mount(); assert.equal(polls.size, 1);
  await act(async () => root.unmount()); root = null; assert.equal(polls.size, 0);
});
