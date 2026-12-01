import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";

installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(); }); };
const dataCalls = () => fx.calls.filter(call => call.url.startsWith("/api/insurance/admin/claims"));
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, `${text} 버튼`);
  await act(async () => { const previous = location.hash; click(button); if (location.hash !== previous) window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
}
async function go(hash) { await act(async () => { location.hash = hash; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle(); }
async function mount(hash = "") {
  history.replaceState(null, "", "/" + hash);
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
}
const ME = "/api/insurance/auth/me", CLAIMS = "/api/insurance/admin/claims";
const csrf = () => fx.on("GET", "/api/insurance/auth/csrf", json(200, { headerName: "X-CSRF-TOKEN", token: "test-csrf" }));
const submit = async form => { await act(async () => form.requestSubmit()); await settle(); };
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", ME, () => json(200, ADMIN))
    .always("GET", CLAIMS, () => json(200, page([CLAIM])))
    .always("GET", CLAIMS + "/101", () => json(200, DETAIL))
    .always("GET", CLAIMS + "/101/history", () => json(200, page([HISTORY])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("기존 관리자 세션 확인 후 실제 접수 목록과 고객·상품·상태 표시", async () => {
  await mount();
  const rows = $(".live-claims tbody"); assert.ok(rows);
  for (const text of ["#101", CLAIM.memberName, CLAIM.productName, "심사 중"]) assert.ok(rows.textContent.includes(text), text);
  assert.deepEqual(fx.calls.map(c => c.url), [ME, CLAIMS]);
  assert.equal($('[name=password]'), null); assert.ok(!$("#main-content").textContent.includes("합성 데이터 시연"));
});

test("세션 확인 중에는 접수 API를 호출하지 않음", async () => {
  const reply = deferred(); fx.on("GET", ME, reply.promise); await mount();
  assert.match($("#main-content").textContent, /로그인 상태 확인 중/); assert.equal(dataCalls().length, 0);
  reply.resolve(json(200, ADMIN)); await settle(); assert.ok($(".live-claims tbody"));
});

for (const response of [empty(401), empty(403), json(200, { ...ADMIN, role: "WORKER" })]) {
  test(`미인증·권한 없음(${response.status})은 로그인 표시, 자동 접속·시연·자료 조회 없음`, async () => {
    fx.on("GET", ME, response); await mount();
    assert.ok($(".admin-login-layout")); assert.ok($('[name=password]')); assert.equal(dataCalls().length, 0);
    assert.deepEqual(fx.calls.map(c => [c.method, c.url]), [["GET", ME]]);
    assert.ok(!$("#main-content").textContent.includes(CLAIM.memberName));
  });
}

test("로그인 성공은 입력한 계정으로 요청 후 세션을 재확인하고 목록 조회", async () => {
  fx.on("GET", ME, empty(401)); await mount();
  csrf().on("POST", "/api/insurance/auth/login", empty(204));
  setInput($('[name=loginId]'), "admin-id"); setInput($('[name=password]'), "admin-password");
  await submit($(".admin-login-form"));
  const call = fx.calls.find(c => c.method === "POST");
  assert.equal(call.url, "/api/insurance/auth/login");
  assert.equal(call.init.body.get("loginId"), "admin-id"); assert.equal(call.init.body.get("password"), "admin-password");
  assert.ok($(".live-claims tbody")); assert.equal(fx.calls.filter(c => c.url === ME).length, 2);
});

test("로그인 실패 시 로그인 폼 유지, 목록 조회 없음", async () => {
  fx.on("GET", ME, empty(401)); await mount(); csrf().on("POST", "/api/insurance/auth/login", empty(401));
  setInput($('[name=loginId]'), "admin-id"); setInput($('[name=password]'), "wrong-password");
  await submit($(".admin-login-form")); assert.match($("[role=alert]").textContent, /아이디와 비밀번호/); assert.equal(dataCalls().length, 0);
});

test("목록 접수 링크는 해당 서버 상세를 열고 반려 처리 폼 표시", async () => {
  await mount(); await press(".live-claims button", "#101"); assert.equal(location.hash, "#claims/101");
  for (const text of [CLAIM.memberName, CLAIM.productName, DETAIL.work.agreedWorkLocation, DETAIL.intakeSource.reasonDetail])
    assert.ok($(".live-claim-facts").textContent.includes(text), text);
  assert.ok($(".live-claim-form")); assert.ok(fx.calls.every(c => c.method === "GET"));
  await press("button", "목록으로"); assert.equal(location.hash, "#claims"); assert.ok($(".live-claims tbody"));
});

test("다음 페이지와 첫 페이지는 서버 커서로 조회하고 해당 페이지 행 표시", async () => {
  fx.on("GET", CLAIMS, json(200, page([CLAIM], true))); await mount();
  fx.on("GET", CLAIMS + "?beforeId=101", json(200, page([{ ...CLAIM, id: 100, memberName: "다음 고객" }])));
  await press("button", "다음 페이지"); assert.match($("tbody").textContent, /다음 고객/); assert.ok(!$("tbody").textContent.includes(CLAIM.memberName));
  assert.equal(dataCalls().at(-1).url, CLAIMS + "?beforeId=101");
  await press("button", "첫 페이지"); assert.equal(dataCalls().at(-1).url, CLAIMS); assert.match($("tbody").textContent, /테스트 근로자/);
});

test("목록 장애는 오류를 표시하고 명시적인 다시 조회로 복구", async () => {
  fx.on("GET", CLAIMS, empty(500)); await mount(); assert.match($(".live-claims [role=alert]").textContent, /불러오지 못/);
  assert.equal(dataCalls().length, 1); await press("button", "다시 조회"); assert.ok($("tbody")); assert.equal(dataCalls().length, 2);
});

test("빈 목록은 접수 없음으로 표시하고 예시 행을 만들지 않음", async () => {
  fx.on("GET", CLAIMS, json(200, page([]))); await mount();
  assert.match($(".live-claims").textContent, /보험 접수 내역이 없어요/); assert.equal($("tbody"), null);
});

test("상세 404는 찾을 수 없음으로 표시하고 가짜 상세를 만들지 않음", async () => {
  fx.on("GET", CLAIMS + "/101", empty(404)); await mount("#claims/101");
  assert.match($("[role=alert]").textContent, /찾을 수 없어요/); assert.equal($(".live-claim-facts"), null);
});

test("접수 A의 늦은 응답은 접수 B 상세를 덮어쓰지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", CLAIMS + "/101", reply.promise);
  await mount("#claims/101");
  fx.on("GET", CLAIMS + "/102", json(200, { ...DETAIL, claim: { ...CLAIM, id: 102, memberName: "새 접수 고객" } }));
  await go("#claims/102"); reply.resolve(json(200, DETAIL)); await settle();
  assert.match($(".live-claim-facts").textContent, /새 접수 고객/); assert.ok(!$(".live-claim-facts").textContent.includes(CLAIM.memberName));
  assert.ok(dataCalls().find(c => c.url.endsWith("/101")).signal.aborted);
});

test("반려는 CSRF와 입력 사유를 전송하고 서버 재조회 결과·처리 이력을 표시", async () => {
  await mount("#claims/101"); csrf().on("POST", CLAIMS + "/101/reject", empty(204))
    .on("GET", CLAIMS + "/101", json(200, { ...DETAIL, claim: { ...CLAIM, status: "REJECTED" } }))
    .on("GET", CLAIMS + "/101/history", json(200, page([{ ...HISTORY, action: "REJECT", reason: "약정 근거 불충분" }])));
  setInput($('[name=reason]'), "약정 근거 불충분"); await submit($(".live-claim-form"));
  const call = fx.calls.find(c => c.method === "POST"); assert.equal(call.url, CLAIMS + "/101/reject");
  assert.equal(new Headers(call.init.headers).get("X-CSRF-TOKEN"), "test-csrf"); assert.deepEqual(JSON.parse(call.init.body), { reason: "약정 근거 불충분" });
  assert.match($(".live-claim-facts").textContent, /약정 근거 불충분/); assert.equal($(".live-claim-form"), null);
  assert.match($(".live-claims").textContent, /반려를 저장했습니다/);
});

test("반려 충돌은 오류로 표시하고 성공 안내를 만들지 않음", async () => {
  await mount("#claims/101"); csrf().on("POST", CLAIMS + "/101/reject", empty(409));
  setInput($('[name=reason]'), "사유 확인"); await submit($(".live-claim-form"));
  assert.match($("[role=alert]").textContent, /이미 처리된 접수/); assert.ok(!$(".live-claims").textContent.includes("반려를 저장했습니다"));
});

for (const status of [401, 403]) {
  test(`${status} 목록 페이지 조회 거부는 오류 본문을 기다리지 않고 자료 제거·로그인 표시`, async () => {
    fx.on("GET", CLAIMS, json(200, page([CLAIM], true))); await mount();
    fx.on("GET", CLAIMS + "?beforeId=101", c => stalledJson(status, c.signal)); await press("button", "다음 페이지");
    assert.ok($('[name=password]')); assert.equal($(".live-claims"), null); assert.ok(!container.textContent.includes(CLAIM.memberName));
  });
  test(`${status} 반려 요청 거부는 상세·처리 폼을 제거하고 로그인 표시`, async () => {
    await mount("#claims/101"); csrf().on("POST", CLAIMS + "/101/reject", empty(status));
    setInput($('[name=reason]'), "사유 확인"); await submit($(".live-claim-form"));
    assert.ok($('[name=password]')); assert.equal($(".live-claim-facts"), null); assert.equal($(".live-claim-form"), null);
  });
}

test("로그아웃 성공 시 자료를 제거하고 로그인 화면 표시", async () => {
  await mount(); csrf().on("POST", "/api/insurance/auth/logout", empty(204)); await press("button", "로그아웃");
  assert.ok($('[name=password]')); assert.equal($(".live-claims"), null); assert.ok(!container.textContent.includes(CLAIM.memberName));
});

test("메뉴 이동은 접수 요청을 취소하고 복귀 시 새로 조회", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", CLAIMS, reply.promise); await mount();
  await press("nav button", "운영 관리"); reply.resolve(json(200, page([CLAIM]))); await settle();
  assert.equal($(".live-claims"), null); assert.ok(dataCalls()[0].signal.aborted);
  await press("nav button", "보상 심사"); assert.ok($("tbody"));
});

test("시연 지급 화면의 접수 링크는 운영 목록으로 이동하고 예시 ID는 조회하지 않음", async () => {
  await mount("#payments/104"); assert.equal(dataCalls().length, 0); await press("button", "심사 근거 보기");
  assert.equal(location.hash, "#claims"); assert.ok($("tbody")); assert.deepEqual(dataCalls().map(c => c.url), [CLAIMS]);
});

test("실제 자료와 인증 정보는 브라우저 저장소에 기록하지 않음", async () => {
  localStorage.setItem("admin-cases", "old-demo-record"); const before = JSON.stringify({ ...localStorage, ...sessionStorage });
  await mount("#claims/101"); assert.equal(JSON.stringify({ ...localStorage, ...sessionStorage }), before);
  assert.ok(!container.textContent.includes("old-demo-record"));
});

test("반려 이력이 없는 접수는 서버 상태를 표시하고 사유를 생성하지 않음", async () => {
  fx.on("GET", CLAIMS + "/101", json(200, { ...DETAIL, claim: { ...CLAIM, status: "REJECTED" } }))
    .on("GET", CLAIMS + "/101/history", json(200, page([])));
  await mount("#claims/101"); assert.match($(".live-claim-facts").textContent, /반려 사유기록 없음/);
  assert.equal($(".live-claim-form"), null); assert.ok(fx.calls.every(c => c.method === "GET"));
});

test("로그아웃 실패는 완료로 표시하지 않고 현재 자료와 오류를 유지", async () => {
  await mount(); csrf().on("POST", "/api/insurance/auth/logout", empty(500)); await press("button", "로그아웃");
  assert.match($(".live-claims [role=alert]").textContent, /로그아웃하지 못/);
  assert.match($("tbody").textContent, /테스트 근로자/); assert.equal($('[name=password]'), null);
});

test("반려 응답 대기 중에는 처리 버튼을 잠그고 성공을 미리 표시하지 않음", async () => {
  await mount("#claims/101"); const reply = deferred(); csrf().on("POST", CLAIMS + "/101/reject", reply.promise);
  setInput($('[name=reason]'), "근거 확인"); await submit($(".live-claim-form"));
  assert.ok($(".live-claim-form button").disabled); assert.ok(!$(".live-claims").textContent.includes("반려를 저장했습니다"));
  assert.equal(fx.calls.filter(c => c.method === "POST").length, 1);
  reply.resolve(empty(409)); await settle(); assert.ok(!$(".live-claim-form button").disabled);
});
