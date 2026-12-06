import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, flush, installDom, installFetch, json, empty, viteServer } from "./support.mjs";
import { ADMIN } from "./fixtures.mjs";
import { batch } from "./weather-batch-fixtures.mjs";
import { cancellationResult, partialResult, CANCELLATION_DATE as DATE } from "./cancellation-batch-fixtures.mjs";
installDom(); const React = await import("react"), { createRoot } = await import("react-dom/client"); const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close()); const {useCancellationBatch}=await vite.ssrLoadModule("/src/hooks/useCancellationBatch.ts");
const {default:Picker}=await vite.ssrLoadModule("/src/components/WeatherBatchDatePicker.tsx");
const {IntakeResultDetails}=await vite.ssrLoadModule("/src/components/DayCollection.tsx");
function Card({adminId,onDenied}){const [date,setDate]=React.useState(DATE),q=useCancellationBatch(date,adminId,onDenied),r=q.result;return h('section',null,h(Picker,{value:date,onChange:setDate}),h('div',{className:'overview-number'},h('b',null,100)),h('div',{className:'preview-action-buttons'},h('button',{className:'preview-intake-button',disabled:q.phase==='running',onClick:q.run},'취소 수집·접수')),h('div',{className:'preview-intake-status','data-state':r?.state==='PARTIAL'?'partial':q.phase,role:q.error?'alert':'status'},q.error??(q.phase==='running'?'선택한 날짜의 취소 기록 확인 중':r?`${r.outcomes.RECEIVED?'취소 '+r.outcomes.RECEIVED+'건 접수 처리':r.state==='PARTIAL'?'접수 처리 0건':'추가 접수 없음'} · ${r.state==='PARTIAL'?'일부 미완료':'처리 완료'}`:'선택한 날짜의 취소 기록을 확인하고 접수합니다.'),h(IntakeResultDetails,{result:r})));}
const ROOT = "/api/insurance/admin/claims/intake-batches", SECOND = "2025-08-13"; let fx, root, container, denied;
const $ = s => document.querySelector(s), settle = async () => act(async () => { await flush(); });
async function press(selector, text) { const node = text ? byText(document, selector, text) : $(selector); assert.ok(node, text ?? selector); await act(async () => click(node)); await settle(); }
async function mount() { container = document.createElement("div"); document.body.append(container); root = createRoot(container); await act(async () => root.render(h(Card, { adminId: ADMIN.id, onDenied: e => denied.push(e), onOpenJobs() {} }))); await settle(); }
async function preset(date) { if (!$('.preview-calendar')) await press('[aria-label="수집 기준 날짜 선택"]'); await press(".calendar-preset", date.replaceAll("-", ".")); }
beforeEach(() => {
  history.replaceState(null, "", "/#dashboard"); fx = installFetch(); denied = [];
  fx.always("GET", "/api/insurance/admin/weather/batches?date=" + DATE, () => json(200, batch()))
    .always("GET", "/api/insurance/admin/weather/batches?date=" + SECOND, () => json(200, batch(SECOND)))
    .always("GET", "/api/insurance/auth/me", () => json(200, ADMIN)).always("GET", "/api/insurance/auth/csrf", () => json(200, { headerName: "X-CSRF-TOKEN", token: "csrf" }));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } });
test("취소 수집 훅은 진입 시 자동 실행하지 않음", async () => {
  await mount(); assert.equal($(".preview-action-buttons").children.length, 1);
  assert.equal(fx.calls.filter(c => c.method === "POST").length, 0); assert.match($(".preview-intake-status").textContent, /선택한 날짜/);
});
test("버튼은 선택한 날짜를 전송하고 실제 응답의 접수 처리만 표시하며 기상 퍼센티지는 유지", async () => {
  fx.on("GET", "/api/insurance/admin/weather/batches?date=" + DATE, json(200, batch(DATE, 46, 0, true)));
  fx.on("POST", ROOT, json(200, { ...cancellationResult(), collection: { ...cancellationResult().collection, savedEvents: 99 } })); await mount();
  await press("button", "취소 수집·접수"); assert.match($(".preview-intake-status").textContent, /취소 2건 접수 처리 · 처리 완료/);
  assert.ok(!$(".preview-intake-status").textContent.includes("99")); assert.ok(!$(".preview-intake-status").textContent.includes("생성"));
  assert.equal($(".overview-number b").textContent, "100"); assert.deepEqual(JSON.parse(fx.calls.find(c => c.method === "POST").init.body), { date: DATE });
});
test("처리 중 중복 클릭을 막고 날짜 이동 후 늦은 응답을 버림", async () => {
  const late = deferred(); late.promise.ignoreAbort = true; fx.on("POST", ROOT, late.promise); await mount(); await press("button", "취소 수집·접수");
  assert.equal($(".preview-intake-button").disabled, true); await press(".preview-intake-button"); assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
  await preset(SECOND); assert.equal(fx.calls.find(c => c.method === "POST").signal.aborted, true);
  late.resolve(json(200, cancellationResult())); await settle(); assert.match($(".preview-intake-status").textContent, /선택한 날짜/);
  assert.equal($(".preview-intake-button").disabled, false);
});
test("A→B→A로 돌아와도 이전 처리 중 상태는 남지 않고 자동 재실행하지 않음", async () => {
  const late = deferred(); late.promise.ignoreAbort = true; fx.on("POST", ROOT, late.promise); await mount(); await press("button", "취소 수집·접수");
  await preset(SECOND); await preset(DATE); assert.equal($(".preview-intake-button").disabled, false); assert.match($(".preview-intake-status").textContent, /선택한 날짜/);
  late.resolve(json(200, cancellationResult())); await settle(); assert.ok(!$(".preview-intake-status").textContent.includes("처리 완료"));
  assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
});
test("부분 결과와 재시도 대기를 완료로 표시하지 않고 반복 실행은 사용자 버튼으로만 수행", async () => {
  fx.on("POST", ROOT, json(200, partialResult())); await mount(); await press("button", "취소 수집·접수");
  assert.match($(".preview-intake-status").textContent, /일부 미완료/); assert.match($(".preview-intake-status").textContent, /재시도 대기 1건/);
  assert.ok(!$(".preview-intake-status").textContent.includes("처리 완료")); assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
  fx.on("POST", ROOT, json(200, cancellationResult(DATE, 0))); await press("button", "취소 수집·접수"); assert.match($(".preview-intake-status").textContent, /추가 접수 없음 · 처리 완료/);
});

for (const kind of ["ready-events", "remaining-link"]) test(`재시도 대기와 ${kind}가 함께 있으면 즉시 실행과 대기 건의 시각을 구분`, async () => {
  const result = partialResult();
  if (kind === "ready-events") result.remainingEvents = 2;
  else { result.collection.completedLinks = 0; result.collection.remainingLinkIds = [1]; }
  fx.on("POST", ROOT, json(200, result)); await mount(); await press("button", "취소 수집·접수");
  const text = $(".preview-intake-status").textContent;
  assert.match(text, /지금 다시 실행/); assert.match(text, /재시도 대기 건은/); assert.match(text, /이후/);
  assert.equal($(".preview-intake-button").disabled, false);
});

test("대기 이벤트만 남으면 대기 건에 한정해서 다음 시각을 안내", async () => {
  fx.on("POST", ROOT, json(200, partialResult())); await mount(); await press("button", "취소 수집·접수");
  const text = $(".preview-intake-status").textContent;
  assert.match(text, /재시도 대기 건은/); assert.ok(!text.includes("지금 다시 실행"));
});
test("수집 연동 실패도 일부 미완료로 남고 오류 코드를 사용자 문구로 표시", async () => {
  const result = cancellationResult(); result.state = "PARTIAL"; result.collection.completedLinks = 0; result.collection.failures = [{ linkId: 1, code: "WORK_COLLECTION_FAILED" }];
  fx.on("POST", ROOT, json(200, result)); await mount(); await press("button", "취소 수집·접수");
  assert.match($(".preview-intake-status").textContent, /미완료 연동 1건/); assert.ok(!$(".preview-intake-status").textContent.includes("WORK_COLLECTION_FAILED"));
});
test("응답 유실을 미접수로 단정하지 않고 자동 재전송하지 않음", async () => {
  fx.on("POST", ROOT, new Error("response-lost")); await mount(); await press("button", "취소 수집·접수");
  assert.match($(".preview-intake-status[role=alert]").textContent, /이미 접수됐을 수/); assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
  await preset(SECOND); assert.equal($(".preview-intake-status[role=alert]"), null);
});
test("권한 오류는 공통 접근 재확인으로 전달하고 이탈하면 요청 취소", async () => {
  fx.on("POST", ROOT, empty(403)); await mount(); await press("button", "취소 수집·접수"); assert.equal(denied[0].status, 403);
  await act(async () => root.unmount()); root = null; container.remove();
  const late = deferred(); fx.on("POST", ROOT, late.promise); await mount(); await press("button", "취소 수집·접수"); const call = fx.calls.filter(c => c.method === "POST").at(-1);
  await act(async () => root.unmount()); root = null; assert.equal(call.signal.aborted, true); late.resolve(json(200, cancellationResult())); await settle();
});
