// App.tsx 전체를 jsdom에서 렌더링해 내 근무·MY 지원 상세 → 조건 재확인 연결과 App 수명의 요청 기록을 확인한다(검증자 작성, 2026-12-01).
// 모든 fetch는 모의 함수이며 실제 농업·보험 서버로 나가지 않는다. 모의하지 않은 요청은 599로 응답하고 unexpected로 기록한다.
// 실제 브라우저·Security 체인·서버 ConditionConfirmationApi는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { LIST_URL, detail as postingDetail, page as postingPage, posting } from "./farm-job-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { DETAIL, LIST, SUMMARY_URL, confirmation, item, page } from "./farm-app-history-support.mjs";
import { CONFIRM_TIMEOUT, CONFIRM_URL, CSRF_URL, ME_URL, POSTING_URL, confirmCalls, confirmedDetail, needDetail, postingFor, reconfirmBody } from "./farm-condition-confirmation-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const OTHER = { ...WORKER, id: 1002, name: "다른 가상 근로자" };
// 이 기능과 무관한 App 배경 요청(날씨·보험 인증 상태). 모의 fetch가 599로 막아 외부로 나가지 않으며, 이 목록 밖 요청은 실패로 본다.
const BACKGROUND = [/^GET https:\/\/api\.open-meteo\.com\//, /^GET \/api\/insurance\/auth\/me$/];
let fx, clock, root, container, member;
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const nav = label => press(byText(container, ".bottom-nav button", label));
const openFarm = () => press(byText(container, ".studio-links button", agriworkName));
const panel = () => $('[aria-label="근로자 조건 재확인"]');
const panelText = () => panel()?.textContent ?? "";
const panelButton = label => panel() && byText(panel(), "button", label);
const dialog = () => $('[role=dialog][aria-label="근무 조건 재확인"]');
const listCalls = () => fx.calls.filter(c => c.url === LIST()).length;
const detailOk = body => fx.always("GET", DETAIL(1), () => json(200, body));
async function toDetail(tab = "내 근무") {
  if (tab === "내 근무") await nav("내 근무");
  else { await nav("MY"); await press(byText(container, ".farm-profile-metrics button", "지원한 일자리")); }
  await press(byText(container, ".farm-server-application-card", "[가상] 사과 수확 1").querySelector(".farm-work-summary"));
  assert.ok($(".farm-application-detail"), "상세: " + text().slice(0, 300));
}
async function openDialog() { await press(panelButton("최신 조건 재확인")); assert.ok(dialog(), "확인창: " + panelText()); }
const pressConfirm = () => press(byText(dialog(), "button", "이 조건을 확인했어요"));
async function confirmNow() { await openDialog(); await pressConfirm(); }
async function checkSession() { await press(byText(container, "button", "로그인 상태 확인")); await settle(); }

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([CONFIRM_TIMEOUT, 15000, 8000]); member = WORKER;
  fx.always("GET", ME_URL, () => member ? json(200, member) : json(401, {}))
    .always("GET", LIST_URL(), () => json(200, postingPage([posting(1)])))
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", "/api/farm/me/salary-account", () => json(200, { registered: false, bankCode: null, maskedAccountNumber: null, accountHolderName: null, version: 0 }))
    // 2026-12-03 서버 찜 연결: 근로자 화면이 찜 건수·상태를 조회한다(farm-favorites-api.md). 모의 응답만 추가하고 기존 기대는 유지한다.
    .always("GET", "/api/farm/me/favorites/summary", () => json(200, { totalCount: 0 }))
    .always("GET", "/api/farm/me/favorites/status?postingIds=1", () => json(200, { items: [1].map(id => ({ jobPostingId: id, available: true, favorite: false, version: 0, favoritedAt: null, updatedAt: null })) }))
    .always("GET", "/api/farm/me/resume", () => json(200, { registered: false, summary: "", experience: "", vehicleOwnership: null, version: 0, updatedAt: null }))
    .always("GET", SUMMARY_URL, () => json(200, { totalCount: 2 }))
    .always("GET", LIST(), () => json(200, page([item(1, { latestTermsVersion: 2, conditionComparisonStatus: "CHANGED", conditionConfirmation: confirmation({ latestTermsConfirmed: false }) }), item(2)])))
    .always("GET", POSTING_URL(), () => json(200, postingFor(1)));
  detailOk(needDetail(1));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore();
  assert.deepEqual(fx.unexpected.filter(u => !BACKGROUND.some(p => p.test(u))), [], "허용한 배경 요청 외에 모의하지 않은 요청 없음");
  assert.equal(localStorage.getItem("onday-works-v2"), null, "브라우저 모의 근무 기록에 쓰지 않음");
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) assert.ok(!/condition|confirm|재확인/i.test(store.key(i) + store.getItem(store.key(i))), "저장소에 재확인 기록 없음");
});

describe("진입·재확인", () => {
  for (const tab of ["내 근무", "MY"]) {
    test(tab + " → 지원 상세 → 공고 조회 → 확인창 → 명시적 확정 POST(버전 2), 상세 유지·목록 재조회", async () => {
      await mount(); await openFarm();
      await toDetail(tab);
      assert.match(panelText(), /재확인은 선정이나 자리 확보를 의미하지 않아요/);
      const lists = listCalls();
      fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
      detailOk(confirmedDetail());
      await confirmNow();
      assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body)), [{ termsVersion: 2 }]);
      assert.ok($(".farm-application-detail"), "상세 위치 유지");
      assert.ok(listCalls() > lists, "목록 재조회");
      assert.match(text(), /조건 변경 · 최신 조건 재확인 완료/);
      assert.match(panelText(), /요청 버전 2 확인 결과/);
    });
  }
  test("상세 열기·확인창 열기만으로는 POST 없음", async () => {
    await mount(); await openFarm(); await toDetail();
    await press(panelButton("최신 조건 재확인"));
    assert.ok(dialog());
    assert.deepEqual(confirmCalls(fx), []);
  });
  test("고용주는 재확인 기록 훅이 비활성(지원 내역·재확인 요청 없음)", async () => {
    member = EMPLOYER;
    fx.always("GET", "/api/farm/job-postings/mine", () => json(200, { items: [], nextCursor: null, hasMore: false }));
    await mount(); await openFarm();
    assert.equal(fx.calls.filter(c => c.url.startsWith("/api/farm/me/applications")).length, 0);
    assert.deepEqual(confirmCalls(fx), []);
  });
});

describe("App 수명의 요청 기록·재인증", () => {
  test("POST 500 → 미확정, 다른 탭 갔다가 다시 와도(App 수명 동안) 최초 버전 결과 확인 유지", async () => {
    await mount(); await openFarm(); await toDetail();
    fx.on("POST", CONFIRM_URL(), json(500, {}));
    await confirmNow();
    assert.ok(panelButton("최초 버전으로 재확인 결과 확인"));
    await nav("홈"); await toDetail();
    assert.ok(panelButton("최초 버전으로 재확인 결과 확인"), "화면 이동 뒤에도 미확정 기록 유지");
    detailOk(needDetail(1, { latestTermsVersion: 3 }));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await press(panelButton("최초 버전으로 재확인 결과 확인"));
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 2]);
  });
  test("POST 200 뒤 마지막 /me 401 → 로그인 상태 확인(같은 회원) → 상세 재진입이 다시 차단되지 않고 최초 버전으로 결과 확인", async () => {
    await mount(); await openFarm(); await toDetail();
    await openDialog(); // 공고 재조회의 /me가 아래 대기열을 소비하지 않도록 확인창을 먼저 연다.
    fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(200, WORKER)); fx.on("GET", ME_URL, json(401, {}));
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await pressConfirm();
    assert.ok(byText(container, "button", "로그인 상태 확인"), "세션 확인 안내");
    assert.equal($(".farm-application-detail"), null);
    await checkSession();
    await toDetail();
    assert.match(panelText(), /로그인 상태를 확인한 뒤 다시 진행해 주세요/);
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    detailOk(confirmedDetail());
    await press(panelButton("최초 버전으로 재확인 결과 확인"));
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 2]);
    assert.match(panelText(), /요청 버전 2 확인 결과/);
  });
  test("전송 전 /me 401 → 로그인 상태 확인 → 재진입 → 결과 확인 버튼 없이 새 확인창을 거쳐 첫 POST", async () => {
    await mount(); await openFarm(); await toDetail();
    await openDialog();
    fx.on("GET", ME_URL, json(401, {}));
    await pressConfirm();
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    await checkSession();
    await toDetail();
    assert.match(panelText(), /요청은 전송되지 않았어요/);
    assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined);
    assert.deepEqual(confirmCalls(fx), []);
    await press(panelButton("최신 조건으로 다시 확인"));
    assert.ok(dialog(), "새 확인창");
    assert.deepEqual(confirmCalls(fx), [], "확정 전 POST 없음");
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    await press(byText(dialog(), "button", "이 조건을 확인했어요"));
    assert.equal(confirmCalls(fx).length, 1);
  });
  test("다른 근로자로 세션이 바뀌면 이전 회원의 미확정 안내를 보이지 않음", async () => {
    await mount(); await openFarm(); await toDetail();
    fx.on("POST", CONFIRM_URL(), json(500, {}));
    await confirmNow();
    member = OTHER;
    fx.on("GET", ME_URL, json(401, {}));
    await press(panelButton("최초 버전으로 재확인 결과 확인"));
    await checkSession();
    await toDetail();
    assert.ok(!/결과를 확인하지 못했어요|최초 버전으로|로그인 상태를 확인한 뒤/.test(panelText()), panelText());
    assert.ok(panelButton("최신 조건 재확인"));
    assert.equal(confirmCalls(fx).length, 1);
  });
});

describe("POST 거절 후 App 재인증·최신 동의", () => {
  for (const status of [401, 403]) {
    test("POST " + status + " 후 로그인 확인은 자동 재전송하지 않고 최신 확인창에서 버전 3 동의", async () => {
      await mount(); await openFarm(); await toDetail(); await openDialog();
      fx.on("POST", CONFIRM_URL(), json(status, {})); await pressConfirm();
      assert.equal($(".farm-application-detail"), null);
      detailOk(needDetail(1, { latestTermsVersion: 3 }));
      fx.always("GET", POSTING_URL(), () => json(200, postingFor(1, { termsVersion: 3 })));
      await checkSession(); await toDetail();
      assert.equal(confirmCalls(fx).length, 1);
      assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined);
      await press(panelButton("최신 조건으로 다시 확인"));
      assert.ok(dialog()); assert.match(dialog().textContent, /조건 버전 3/);
      assert.equal(confirmCalls(fx).length, 1);
      fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody(1, {}, { confirmedTermsVersion: 3, acknowledgedTermsVersion: 3 })));
      await pressConfirm();
      assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 3]);
      assert.ok($(".farm-application-detail"));
    });
  }
});

// PR #85 재검증 보완(검증자 추가, 2026-12-02): App 수명 동안 이전 성공(버전 2)과 새 요청(버전 3) 실패를 분리해 유지.
describe("PR #85 재검증 보완(검증자)", () => {
  test("버전 2 성공 → 다른 탭 갔다가 버전 3 상세에서 WORK_STATE_CONFLICT → 확인 완료 버전 2 유지·현재 요청 버전 3 표시, 자동 재전송 없음", async () => {
    await mount(); await openFarm(); await toDetail();
    fx.on("POST", CONFIRM_URL(), json(200, reconfirmBody()));
    detailOk(confirmedDetail());
    await confirmNow();
    await nav("홈");
    detailOk(needDetail(1, { latestTermsVersion: 3 }));
    fx.always("GET", POSTING_URL(), () => json(200, postingFor(1, { termsVersion: 3 })));
    await toDetail();
    assert.match(panelText(), /확인 완료 버전 2/);
    await openDialog();
    fx.on("POST", CONFIRM_URL(), json(409, { code: "WORK_STATE_CONFLICT" }));
    await pressConfirm();
    assert.match(panelText(), /확인 완료 버전 2/); assert.match(panelText(), /현재 요청 버전 3/);
    assert.equal(panelButton("최초 버전으로 재확인 결과 확인"), undefined);
    assert.deepEqual(confirmCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [2, 3]);
  });
});
