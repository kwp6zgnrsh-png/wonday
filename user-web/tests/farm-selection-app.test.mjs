// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 근무일 → 지원자 상세 → 선정 연결을 확인한다(검증자 작성, 2026-12-01).
// 모든 fetch는 모의 함수이며 실제 서버·DB로 나가지 않는다(모의하지 않은 경로는 599로 기록하고 실패 처리). 실제 브라우저·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, mineBody, mineCalls } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, MASKED, detail, detailCalls, item, listCalls, page } from "./farm-applicants-support.mjs";
import { CSRF_URL, ME_URL, SELECT_TIMEOUT, SELECT_URL, receiptBody, selectCalls } from "./farm-selection-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
const P1 = empPosting(1, { title: "[가상] 사과 수확" }), P2 = empPosting(2, { title: "[가상] 배 선별" });
let fx, clock, root, container, member, focused;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const nav = text => press(byText(container, ".bottom-nav button", text));
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const selectionText = () => $('[aria-label="지원자 선정"]')?.textContent ?? "";
const scheduleButtons = () => [...container.querySelectorAll("button")].filter(b => b.textContent === "이 날짜 지원자 조회");
async function toApplicant(start = true) {
  if (start) { await mount(); await press(byText(container, ".studio-links button", agriworkName)); }
  await nav("내 공고");
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  await press(scheduleButtons()[0]);
  await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
  assert.ok($(".farm-applicant-detail"), "지원자 상세 없음. 선정 세션 오류 문구 표시=" + text().includes("로그인 계정이 변경됐거나 만료됐어요") + ", 로그인 상태 확인 버튼=" + !!byText(container, "button", "로그인 상태 확인"));
}
async function select() {
  await press(byText(container, ".farm-applicant-selection button", "이 근로자 선정"));
  await press(byText($('[role=dialog]'), "button", "선정 확정"));
}
// 상세 조회 401로 세션 확인 안내를 띄운 뒤 '로그인 상태 확인'(farmAuth.refresh) → 지정한 회원으로 확인
async function recheckSessionAs(next) {
  fx.on("GET", DETAIL_URL(101), json(401, {}));
  await press(byText(container, ".farm-applicant-detail-host button", "상세 새로 조회"));
  member = next;
  await press(byText(container, "button", "로그인 상태 확인"));
}

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installApplyTimers([SELECT_TIMEOUT, 15000]); member = EMPLOYER; focused = true;
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => focused });
  fx.always("GET", ME_URL, () => member ? json(200, member) : json(401, {}))
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", MINE_URL, () => json(200, mineBody([P1, P2])))
    .always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
    .always("GET", DETAIL_URL(101), () => json(200, detail(1)));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); delete document.hasFocus;
  // 이번 기능과 무관한 App 배경 요청(날씨 위젯·보험 인증 확인·근로자 요약)은 모의 fetch가 599로 막아 실제 네트워크로 나가지 않는다.
  // 그 밖의 모의하지 않은 요청(특히 농업 지원자·선정 경로)은 실패로 본다.
  const background = /^GET (https:\/\/api\.open-meteo\.com\/v1\/forecast\?|\/api\/insurance\/auth\/me$|\/api\/farm\/me\/applications\/summary$)/;
  const unexpected = fx.unexpected.filter(x => !background.test(x));
  assert.deepEqual(unexpected, [], "모의하지 않은 요청 없음: " + unexpected.join(", "));
  const others = fx.calls.filter(c => c.method !== "GET" && !c.url.endsWith("/selection"));
  assert.deepEqual(others.map(c => c.method + " " + c.url), [], "선정 외 쓰기 요청 없음");
  for (const store of [localStorage, sessionStorage]) for (const key of Object.keys(store)) assert.ok(!/selection|assignment|7001/i.test(key + store.getItem(key)), "저장소에 선정 기록 없음: " + key);
});

describe("진입·선정", () => {
  test("내 공고 → 공고 → 근무일 → 지원자 상세 → 확인창 → 선정 확정: POST 1회, 상세 유지, 명단·내 공고 집계 재조회", async () => {
    await toApplicant();
    const [mine, lists, details] = [mineCalls(fx).length, listCalls(fx).length, detailCalls(fx).length];
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    await select();
    assert.equal(selectCalls(fx).length, 1);
    assert.equal(selectCalls(fx)[0].url, "/api/farm/job-postings/1/schedules/11/applications/101/selection");
    assert.match(selectionText(), /선정을 완료했어요/);
    assert.ok($(".farm-applicant-detail"), "상세 위치 유지");
    assert.ok(mineCalls(fx).length > mine, "내 공고(집계) 재조회");
    assert.ok(listCalls(fx).length > lists, "명단·정원 재조회");
    assert.ok(detailCalls(fx).length > details, "상세 재조회");
  });
  test("근로자 로그인에서는 선정 요청·선정 화면 없음", async () => {
    fx.always("GET", "/api/farm/me/favorites/summary", () => json(200, { totalCount: 0 }));
    member = { ...EMPLOYER, id: 1001, role: "WORKER", name: "가상 근로자" };
    fx.always("GET", "/api/farm/job-postings?page=0&size=20", () => json(200, { jobPostings: [], page: 0, size: 20, hasNext: false }));
    await mount(); await press(byText(container, ".studio-links button", agriworkName));
    assert.equal($('[aria-label="지원자 선정"]'), null);
    assert.deepEqual(selectCalls(fx), []);
  });
});

describe("재인증·계정 변경", () => {
  test("미확정 뒤 같은 고용주로 로그인 상태 확인 → 다시 들어가도 같은 건 '선정 결과 다시 확인' 유지, 재확인은 같은 지원 ID", async () => {
    await toApplicant();
    fx.on("POST", SELECT_URL(), json(503, {}));
    await select();
    assert.match(selectionText(), /선정 결과를 확인하지 못했어요/);
    await recheckSessionAs(EMPLOYER);
    await toApplicant(false);
    assert.ok(byText(container, ".farm-applicant-selection button", "선정 결과 다시 확인"), "재인증 뒤 미확정 유지");
    assert.equal(byText(container, ".farm-applicant-selection button", "이 근로자 선정"), undefined);
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    await press(byText(container, ".farm-applicant-selection button", "선정 결과 다시 확인"));
    assert.deepEqual(selectCalls(fx).map(c => [c.url, JSON.parse(c.init.body).termsVersion]), [[SELECT_URL(), 1], [SELECT_URL(), 1]]);
    assert.match(selectionText(), /기존 확정 결과를 확인했어요/);
  });
  test("미확정 뒤 다른 고용주로 바뀌면 이전 고용주의 선정 안내·결과를 보이지 않음", async () => {
    await toApplicant();
    fx.on("POST", SELECT_URL(), json(503, {}));
    await select();
    await recheckSessionAs(OTHER);
    assert.ok(!text().includes("가상 지원자 1") && !text().includes(MASKED(1)));
    await toApplicant(false);
    assert.ok(!/선정 결과를 확인하지 못했어요|선정 결과 다시 확인/.test(selectionText()), "다른 고용주에게 이전 미확정 비노출");
    assert.ok(byText(container, ".farm-applicant-selection button", "이 근로자 선정"));
    assert.equal(selectCalls(fx).length, 1);
  });
  // FIX_REQUEST F01(App 경로): 선정 전처리에서 세션이 확인되지 않아 sessionBlocked가 기록되면,
  // 같은 고용주로 '로그인 상태 확인'을 마친 뒤 같은 지원자 상세에 다시 들어가도 명단 전체가 다시 로그인 확인 화면이 된다.
  test("선정 중 세션 확인 실패 → 같은 고용주로 로그인 상태 확인 → 같은 지원자 상세에 다시 들어갈 수 있음", async () => {
    await toApplicant();
    fx.on("GET", ME_URL, json(401, {}));
    await select();
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    await press(byText(container, "button", "로그인 상태 확인"));
    await toApplicant(false);
    assert.ok($(".farm-applicant-detail"), "재인증 후 상세 재진입");
    assert.match(selectionText(), /선정 요청은 전송되지 않았어요/);
    assert.equal(selectCalls(fx).length, 0);
    await press(byText(container, '[aria-label="지원자 선정"] button', "최신 조건으로 다시 선정"));
    assert.ok($('[role=dialog]'), "다시 확인창을 거침");
    assert.equal(selectCalls(fx).length, 0, "확정 전 POST 없음");
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    await press(byText($('[role=dialog]'), "button", "선정 확정"));
    assert.equal(selectCalls(fx).length, 1);
    assert.match(selectionText(), /선정을 완료했어요/);
  });
});


describe("R-1 App 회귀",()=>{
 test("선정 POST 403 → 로그인 상태 확인 → 최신 확인창 → 명시적 확정 후에만 새 POST",async()=>{
   await toApplicant();fx.on("POST",SELECT_URL(),json(403,{}));await select();
   await press(byText(container,"button","로그인 상태 확인"));await toApplicant(false);
   assert.equal(byText(container,'[aria-label="지원자 선정"] button',"선정 결과 다시 확인"),undefined);
   await press(byText(container,'[aria-label="지원자 선정"] button',"최신 조건으로 다시 선정"));
   assert.ok($('[role=dialog]'));assert.equal(selectCalls(fx).length,1);
   fx.on("POST",SELECT_URL(),json(201,receiptBody()));
   await press(byText($('[role=dialog]'),"button","선정 확정"));
   assert.equal(selectCalls(fx).length,2);assert.match(selectionText(),/선정을 완료했어요/);
 });
});
