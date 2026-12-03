import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";
import { LINKED, UNLINKED, INPUT } from "./insurance-platform-fixtures.mjs";
import { ELIGIBLE, OTHER_BANK, NO_ACCOUNT, UNAVAILABLE } from "./insurance-salary-reward-fixtures.mjs";

installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, timers, root, container;
const route = "/api/insurance/rewards/salary-account/checks";
const $ = selector => container.querySelector(selector);
const panel = () => $(".insurance-salary-reward");
const posts = () => fx.calls.filter(call => call.url === route && call.method === "POST");
const settle = async () => { await act(async () => { await flush(10); }); };
const csrf = () => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF));
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, `${text} 버튼`);
  await act(async () => click(button)); await settle();
}
async function mount() {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
  await press(".studio-links button", "WON데이 보험"); await press(".bottom-nav button", "MY");
}
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", () => json(200, WORKER))
    .always("GET", "/api/insurance/contracts", () => json(200, []))
    .always("GET", "/api/insurance/claims", () => json(200, []))
    .always("GET", "/api/insurance/platform/link", () => json(200, LINKED));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("MY 진입은 자동 조회·판정 이력 조회를 하지 않고 직접 확인할 때만 POST", async () => {
  await mount(); assert.ok(panel()); assert.equal(posts().length, 0);
  assert.equal(fx.calls.filter(call => call.url.includes("salary-account")).length, 0);
  assert.equal(fx.calls.filter(call => call.url.endsWith("/csrf")).length, 0);
  assert.ok(byText(panel(), "button", "리워드 대상 확인"));
  csrf().on("POST", route, json(200, ELIGIBLE)); await press(".insurance-salary-reward button", "리워드 대상 확인");
  assert.equal(panel().querySelector("h4").textContent, "리워드 대상");
  assert.match(panel().textContent, /우리은행/); assert.match(panel().textContent, /GMT\+9/); assert.match(panel().textContent, /확인 시각 기준/);
  assert.ok(!panel().textContent.includes("할인 적용")); assert.ok(!panel().textContent.includes("%")); assert.equal(posts().length, 1);
});

for (const [result, title, reason] of [[OTHER_BANK, "리워드 비대상", "KB국민은행"], [NO_ACCOUNT, "리워드 비대상", "미등록"],
  [UNAVAILABLE, "리워드 확인 불가", "농업 플랫폼에 연결하지 못했어요"],
  [{ ...UNAVAILABLE, sourceErrorCode: "SALARY_ACCOUNT_QUERY_NOT_READY" }, "리워드 확인 불가", "아직 준비되지 않았어요"]]) {
  test(`${result.reasonCode}/${result.sourceErrorCode ?? result.bankCode}: 판정과 등록 은행을 구분`, async () => {
    await mount(); csrf().on("POST", route, json(200, result)); await press(".insurance-salary-reward button", "리워드 대상 확인");
    assert.equal(panel().querySelector("h4").textContent, title); assert.ok(panel().textContent.includes(reason));
    if (result.result === "UNAVAILABLE") assert.ok(!panel().textContent.includes("비대상"));
  });
}

test("등록 은행은 같은 판정 응답을 사용하고 로컬 농업 계좌·추가 개인정보를 사용하지 않음", async () => {
  localStorage.setItem("wonday-demo-salary-accounts", JSON.stringify({ [WORKER.id]: { bankCode: "004", bankName: "국민은행" } }));
  await mount(); const saved = JSON.stringify({ ...localStorage, ...sessionStorage });
  csrf().on("POST", route, json(200, { ...ELIGIBLE, accountNumber: "private-account-number", identityNumber: "private-identity-number", discount: "10%" }));
  await press(".insurance-salary-reward button", "리워드 대상 확인");
  assert.equal(panel().querySelector("h4").textContent, "리워드 대상"); assert.match(panel().textContent, /우리은행/);
  assert.ok(!panel().textContent.includes("private-")); assert.ok(!panel().textContent.includes("10%"));
  assert.equal(JSON.stringify({ ...localStorage, ...sessionStorage }), saved);
  assert.ok(!saved.includes(posts()[0].init.headers["Idempotency-Key"]));
});

test("확인 중 중복 클릭은 한 번만 전송하고 재확인 중에는 이전 대상 결과를 지움", async () => {
  await mount(); const reply = deferred(); csrf().on("POST", route, reply.promise);
  const button = byText(panel(), "button", "리워드 대상 확인");
  await act(async () => { click(button); click(button); await flush(); }); await settle();
  assert.equal(posts().length, 1); assert.equal(button.disabled, true); assert.match(panel().textContent, /확인하고 있어요/);
  reply.resolve(json(200, ELIGIBLE)); await settle(); assert.equal(panel().querySelector("h4").textContent, "리워드 대상");
  const second = deferred(); csrf().on("POST", route, second.promise); await press(".insurance-salary-reward button", "리워드 대상 다시 확인");
  assert.equal(panel().querySelector("h4"), null); second.resolve(json(200, OTHER_BANK)); await settle();
  assert.equal(panel().querySelector("h4").textContent, "리워드 비대상");
  assert.notEqual(posts()[0].init.headers["Idempotency-Key"], posts()[1].init.headers["Idempotency-Key"]);
});

test("저장된 확인 불가 결과의 새 조회는 새 UUID로 수행", async () => {
  await mount(); csrf().on("POST", route, json(200, UNAVAILABLE)); await press(".insurance-salary-reward button", "리워드 대상 확인");
  csrf().on("POST", route, json(200, ELIGIBLE)); await press(".insurance-salary-reward button", "리워드 대상 다시 확인");
  assert.equal(panel().querySelector("h4").textContent, "리워드 대상");
  assert.notEqual(posts()[0].init.headers["Idempotency-Key"], posts()[1].init.headers["Idempotency-Key"]);
});

test("결과 미확정은 자동 재전송하지 않고 명시적 결과 재확인에 같은 UUID 사용", async () => {
  await mount(); csrf().on("POST", route, new Error("offline")); await press(".insurance-salary-reward button", "리워드 대상 확인");
  assert.ok(panel().querySelector("[role=alert]")); assert.equal(posts().length, 1); assert.equal(panel().querySelector("h4"), null);
  csrf().on("POST", route, json(200, ELIGIBLE)); await press(".insurance-salary-reward button", "요청 결과 다시 확인");
  assert.equal(panel().querySelector("h4").textContent, "리워드 대상");
  assert.equal(posts()[0].init.headers["Idempotency-Key"], posts()[1].init.headers["Idempotency-Key"]);
});

test("15초 시간 초과와 모순 응답은 비대상으로 표시하지 않고 같은 요청 결과 재확인", async () => {
  await mount(); csrf().on("POST", route, deferred().promise); await press(".insurance-salary-reward button", "리워드 대상 확인");
  await act(async () => timers.fire(15000)); await settle(); assert.ok(panel().querySelector("[role=alert]")); assert.equal(posts().length, 1);
  csrf().on("POST", route, json(200, { ...ELIGIBLE, bankCode: "004" })); await press(".insurance-salary-reward button", "요청 결과 다시 확인");
  assert.equal(panel().querySelector("h4"), null); assert.ok(panel().querySelector("[role=alert]"));
  assert.equal(posts()[0].init.headers["Idempotency-Key"], posts()[1].init.headers["Idempotency-Key"]);
});

test("CSRF 실패는 판정 POST를 보내지 않고 다시 시도할 수 있음", async () => {
  await mount(); fx.on("GET", "/api/insurance/auth/csrf", new Error("offline")); await press(".insurance-salary-reward button", "리워드 대상 확인");
  assert.ok(panel().querySelector("[role=alert]")); assert.equal(posts().length, 0);
  csrf().on("POST", route, json(200, ELIGIBLE)); await press(".insurance-salary-reward button", "리워드 대상 다시 확인");
  assert.equal(posts().length, 1); assert.equal(panel().querySelector("h4").textContent, "리워드 대상");
});

test("농업 연동 확인 중·미연동 상태에서는 대상 확인 요청을 보내지 않음", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/platform/link", reply.promise); await mount();
  assert.equal(byText(panel(), "button", "리워드 대상 확인"), undefined);
  reply.resolve(json(200, UNLINKED)); await settle(); assert.match(panel().textContent, /농업 계정을 먼저 연동/); assert.equal(posts().length, 0);
});

test("MY에서 농업 계정 연동을 마치면 대상 확인 버튼 제공", async () => {
  fx.always("GET", "/api/insurance/platform/link", () => json(200, UNLINKED)); await mount();
  const form = $(".insurance-platform-form");
  await act(async () => click(form.querySelector('[name=platformConsentAccepted]')));
  for(const input of container.querySelectorAll('.consent-choice-options input')) if(input.getAttribute('aria-label').endsWith(' 동의함')) await act(async()=>click(input));
  await press("button","동의하기");
  setInput(form.querySelector('[name=identityName]'), INPUT.identity.name); setInput(form.querySelector('[name=identityPhone]'), INPUT.identity.phone);
  setInput(form.querySelector('[name=identityNumber]'), INPUT.identity.identityNumber);
  csrf().on("POST", "/api/insurance/platform/link", json(200, LINKED));
  await act(async () => form.requestSubmit()); await settle(); assert.ok(byText(panel(), "button", "리워드 대상 확인")); assert.equal(posts().length, 0);
});

test("연결 변경 오류는 연동을 재조회하고 새로운 명시적 확인만 허용", async () => {
  await mount(); csrf().on("POST", route, json(409, { code: "PLATFORM_LINK_CHANGED" })); await press(".insurance-salary-reward button", "리워드 대상 확인");
  assert.match(panel().textContent, /연결이 변경/); assert.equal(byText(panel(), "button", "리워드 대상 다시 확인"), undefined);
  fx.on("GET", "/api/insurance/platform/link", json(200, LINKED)); await press(".insurance-salary-reward button", "농업 연동 확인");
  assert.ok(byText(panel(), "button", "리워드 대상 확인")); assert.equal(posts().length, 1);
  csrf().on("POST", route, json(200, ELIGIBLE)); await press(".insurance-salary-reward button", "리워드 대상 확인");
  assert.notEqual(posts()[0].init.headers["Idempotency-Key"], posts()[1].init.headers["Idempotency-Key"]);
});

test("연동 상태 재조회가 이전 대상 결과를 지우고 조회 중 요청도 취소", async () => {
  await mount(); const reply = deferred(); reply.promise.ignoreAbort = true; csrf().on("POST", route, reply.promise);
  await press(".insurance-salary-reward button", "리워드 대상 확인");
  fx.on("GET", "/api/insurance/platform/link", json(200, UNLINKED)); await press(".insurance-platform-link button", "연동 상태 다시 확인");
  reply.resolve(json(200, ELIGIBLE)); await settle(); assert.match(panel().textContent, /농업 계정을 먼저 연동/);
  assert.equal(panel().querySelector("h4"), null); assert.equal(posts()[0].signal.aborted, true);
});

test("리워드 확인의 401은 즉시 보험 로그인 화면으로 이동하고 대상 결과로 표시하지 않음", async () => {
  await mount(); csrf().on("POST", route, empty(401)); await press(".insurance-salary-reward button", "리워드 대상 확인");
  assert.ok($(".insurance-server-login")); assert.equal(panel(), null);
});

test("다른 앱으로 이동한 뒤 늦은 확인 응답은 새 입력을 변경하지 않음", async () => {
  await mount(); const reply = deferred(); reply.promise.ignoreAbort = true; csrf().on("POST", route, reply.promise);
  await press(".insurance-salary-reward button", "리워드 대상 확인"); await press(".studio-links button", agriworkName);
  const field = $('[name=loginId]'); setInput(field, "입력 중인 농업 아이디"); reply.resolve(json(200, ELIGIBLE)); await settle();
  assert.ok($(".farm-ui")); assert.equal(field.value, "입력 중인 농업 아이디"); assert.equal(posts()[0].signal.aborted, true);
});

test("같은 회원의 MY 재진입도 예전 대상 결과를 재사용하지 않음", async () => {
  await mount(); csrf().on("POST", route, json(200, ELIGIBLE)); await press(".insurance-salary-reward button", "리워드 대상 확인");
  await press(".bottom-nav button", "홈"); await press(".bottom-nav button", "MY");
  assert.equal(panel().querySelector("h4"), null); assert.ok(byText(panel(), "button", "리워드 대상 확인")); assert.equal(posts().length, 1);
});

test("로그아웃·다른 회원 로그인 후 이전 결과와 미확정 요청 키를 재사용하지 않음", async () => {
  await mount(); csrf().on("POST", route, new Error("offline")); await press(".insurance-salary-reward button", "리워드 대상 확인");
  csrf().on("POST", "/api/insurance/auth/logout", empty(204)); await press("button", "보험 앱 로그아웃");
  csrf().on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, id: 9091 }));
  setInput($('.insurance-server-login [name=loginId]'), "other-worker"); setInput($('.insurance-server-login [name=password]'), "sample-password");
  await act(async () => $(".insurance-server-login form").requestSubmit()); await settle();
  assert.ok($(".insurance-home")); await press(".bottom-nav button", "MY"); assert.equal(panel().querySelector("h4"), null);
  csrf().on("POST", route, json(200, OTHER_BANK)); await press(".insurance-salary-reward button", "리워드 대상 확인");
  assert.notEqual(posts()[0].init.headers["Idempotency-Key"], posts()[1].init.headers["Idempotency-Key"]);
});

for (const member of [null, { ...WORKER, role: "ADMIN" }]) {
  test(`${member ? "관리자" : "미로그인 사용자"}에게 대상 확인을 제공하지 않음`, async () => {
    fx.always("GET", "/api/insurance/auth/me", member ? () => json(200, member) : empty(401)); await mount();
    assert.equal(panel(), null); assert.equal(posts().length, 0);
  });
}
