import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";
import { PRODUCT, DETAIL } from "./insurance-product-fixtures.mjs";
import { UNLINKED } from "./insurance-platform-fixtures.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/agriworkBrand.ts");
let fx, timers, root, container;
const settle = async () => { await act(async () => { await flush(10); }); };
const $ = selector => container.querySelector(selector);
async function navigate(tab) {
  await act(async () => click(byText(container, ".bottom-nav button", tab))); await settle();
}
async function requestClaim() {
  await navigate("보험금 청구");
  await act(async () => click(byText(container, "button.primary", "보험금 청구"))); await settle();
  assert.ok($(".insurance-server-login"));
}
async function requestEnrollment() {
  await navigate("상품");
  await act(async () => click(byText(container, "button", "상품 자세히 보기"))); await settle();
  await act(async () => click(byText(container, "button", "상품 가입하기"))); await settle();
  assert.ok($(".insurance-server-login"));
}
async function refreshSession() {
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER));
  await act(async () => click(byText(container, "button", "로그인 상태 다시 확인"))); await settle();
}
async function beginLogout() {
  const reply = deferred();
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/logout", reply.promise);
  await act(async () => click(byText(container, "button", "보험 앱 로그아웃"))); await settle();
  return reply;
}
async function mount() {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
  await act(async () => click(byText(container, ".studio-links button", "WON데이 보험"))); await settle();
  await act(async () => click(byText(container, ".bottom-nav button", "MY"))); await settle();
}
async function unmount() { await act(async () => root.unmount()); root = null; container.remove(); }
async function submitLogin() {
  setInput($(".insurance-server-login input[name=loginId]"), "worker");
  setInput($(".insurance-server-login input[name=password]"), "sample-password");
  await act(async () => { $(".insurance-server-login form").requestSubmit(); await flush(); }); await settle();
}
const loginReplies = member => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF))
  .on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, member));
beforeEach(() => {
  localStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", empty(401));
  fx.always("GET", "/api/insurance/products", () => json(200, [PRODUCT]))
    .always("GET", `/api/insurance/products/${PRODUCT.id}`, () => json(200, DETAIL));
  fx.always("GET", "/api/insurance/platform/link", () => json(200, UNLINKED));
  fx.always("GET", "/api/insurance/contracts", () => json(200, []));
  fx.always("GET", "/api/insurance/claims", () => json(200, []));
});
afterEach(async () => { if (root) await unmount(); timers.restore(); });

test("기존 로컬 로그인 플래그로 인증하지 않고 자격 증명을 자동 입력하지 않음", async () => {
  localStorage.setItem("onday-ins-login", "true");
  localStorage.setItem("wonday-demo-account", JSON.stringify("haru.demo"));
  await mount();
  assert.ok($(".insurance-server-login"));
  assert.equal($("input[name=loginId]").value, "");
  assert.equal($("input[name=password]").value, "");
});

test("실패한 로그인은 MY를 열지 않고 비밀번호를 비움", async () => {
  await mount();
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/login", empty(401));
  await submitLogin();
  assert.ok($(".insurance-server-login"));
  assert.match($("[role=alert]").textContent, /아이디와 비밀번호/);
  assert.equal($("input[name=password]").value, "");
  assert.equal(localStorage.getItem("onday-ins-login"), null);
});

test("서버 이름으로 로그인하고 재마운트 시 /me로 복원, 인증정보를 저장소에 쓰지 않음", async () => {
  await mount(); loginReplies(WORKER); await submitLogin();
  assert.equal($(".insurance-server-login"), null);
  assert.ok(container.textContent.includes(WORKER.name));
  assert.equal(localStorage.getItem("onday-ins-login"), null);
  assert.equal(localStorage.getItem("wonday-demo-account"), null);
  assert.equal(localStorage.getItem("wonday-display-names"), null);
  await unmount(); fx.on("GET", "/api/insurance/auth/me", json(200, WORKER)); await mount();
  assert.equal($(".insurance-server-login"), null);
  assert.ok(container.textContent.includes(WORKER.name));
});

test("로그아웃 처리 중 중복 요청 차단, 실패 시 로그인 유지, 성공 후 로그인 화면", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER)); await mount();
  const reply = deferred();
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/logout", reply.promise);
  const button = byText(container, "button", "보험 앱 로그아웃");
  await act(async () => { click(button); click(button); await flush(); });
  assert.equal(button.disabled, true);
  reply.resolve(empty(500)); await settle();
  assert.equal($(".insurance-server-login"), null);
  assert.match($("[role=alert]").textContent, /일시적으로/);
  assert.equal(fx.calls.filter(c => c.url.endsWith("/logout")).length, 1);
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/logout", empty(204));
  await act(async () => click(byText(container, "button", "보험 앱 로그아웃"))); await settle();
  assert.ok($(".insurance-server-login"));
});

test("회원가입은 국적을 서버에 보내며 성공 후 로그인은 별도로 요구", async () => {
  await mount();
  await act(async () => click(byText(container, ".insurance-server-login button", "회원가입"))); await settle();
  const form = $(".insurance-server-signup");
  setInput(form.querySelector('[name=name]'), "가입자");
  setInput(form.querySelector('[name=loginId]'), "signup-worker");
  setInput(form.querySelector('[name=password]'), "sample-password");
  form.querySelector('select').value = "FOREIGN";
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/signup", json(201, WORKER));
  await act(async () => form.requestSubmit()); await settle();
  assert.equal($(".insurance-server-signup"), null);
  assert.ok($(".insurance-server-login"));
  assert.equal(JSON.parse(fx.calls.find(c => c.url.endsWith("/signup")).init.body).nationalityType, "FOREIGN");
  assert.equal(fx.calls.filter(c => c.url.endsWith("/login")).length, 0);
});

test("관리자 계정은 고객용 MY로 진입하지 않고 안내와 로그아웃 제공", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, role: "ADMIN" })); await mount();
  assert.ok($(".insurance-server-login"));
  assert.ok(byText(container, "button", "관리자 계정 로그아웃"));
  assert.match($("[role=alert]").textContent, /근로자 계정/);
});

test("서버 세션 확인 실패는 재확인으로 복구", async () => {
  fx.on("GET", "/api/insurance/auth/me", empty(500)); await mount();
  assert.ok($(".insurance-server-login"));
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER));
  await act(async () => click(byText(container, "button", "로그인 상태 다시 확인"))); await settle();
  assert.equal($(".insurance-server-login"), null);
});

test("로그인 처리 중 중복 제출을 차단하고 다른 앱 이동 후 늦은 응답이 화면을 바꾸지 않음", async () => {
  await mount();
  const reply = deferred();
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/login", reply.promise)
    .on("GET", "/api/insurance/auth/me", json(200, WORKER));
  await submitLogin();
  assert.equal($(".insurance-server-login button[type=submit], .insurance-server-login button.primary").disabled, true);
  await act(async () => $(".insurance-server-login form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })));
  await act(async () => click(byText(container, ".studio-links button", "도농인력중개플랫폼")));
  reply.resolve(empty(204)); await settle();
  assert.equal(fx.calls.filter(c => c.url.endsWith("/insurance/auth/login")).length, 1);
  assert.ok($(".farm-ui"));
});

test("중복 아이디 가입은 완료하지 않고 안내·입력값 유지·비밀번호 비움", async () => {
  await mount();
  await act(async () => click(byText(container, ".insurance-server-login button", "회원가입"))); await settle();
  const form = $(".insurance-server-signup");
  setInput(form.querySelector('[name=name]'), "가입자");
  setInput(form.querySelector('[name=loginId]'), "duplicate-worker");
  setInput(form.querySelector('[name=password]'), "sample-password");
  fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/signup", json(409, {}));
  await act(async () => form.requestSubmit()); await settle();
  assert.ok($(".insurance-server-signup"));
  assert.equal(form.querySelector('[name=loginId]').value, "duplicate-worker");
  assert.equal(form.querySelector('[name=password]').value, "");
  assert.match(form.querySelector('[role=alert]').textContent, /이미 사용/);
});

test("/me 실패 후 청구 로그인에서 재확인 성공하면 수동 접수를 한 번 재개", async () => {
  fx.on("GET", "/api/insurance/auth/me", empty(500)); await mount(); await requestClaim();
  await refreshSession();
  assert.ok($('[role=dialog][aria-label="수동 접수"]'));
  await act(async () => click($(".sheet-close"))); await settle();
  assert.equal($("[role=dialog]"), null, "닫은 접수를 다시 열지 않음");
  assert.ok(byText(container, "button.primary", "보험금 청구"), "청구 안내가 복구됨");
});

test("지연된 최초 세션 복원이 청구 로그인에서 성공해도 수동 접수를 재개", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise);
  await mount(); await requestClaim();
  reply.resolve(json(200, WORKER)); await settle();
  assert.ok($('[role=dialog][aria-label="수동 접수"]'));
});

test("청구 로그인에서 연 가입창의 세션 재확인도 가입창을 닫고 청구를 재개", async () => {
  fx.on("GET", "/api/insurance/auth/me", empty(500)); await mount(); await requestClaim();
  await act(async () => click(byText(container, ".insurance-server-login button", "회원가입"))); await settle();
  assert.ok($(".insurance-server-signup"));
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER));
  await act(async () => click(byText($("[role=dialog]"), "button", "로그인 상태 다시 확인"))); await settle();
  assert.equal($(".insurance-server-signup"), null);
  assert.ok($('[role=dialog][aria-label="수동 접수"]'));
});

for (const mode of ["재확인", "최초 복원"]) {
  test(`${mode} 성공 시 대기 중인 상품 가입을 MY 대신 개인정보 동의부터 재개`, async () => {
    const reply = deferred();
    fx.on("GET", "/api/insurance/auth/me", mode === "재확인" ? empty(500) : reply.promise);
    await mount(); await requestEnrollment();
    if (mode === "재확인") await refreshSession();
    else { reply.resolve(json(200, WORKER)); await settle(); }
    assert.equal($(".insurance-server-login"), null);
    assert.ok(container.textContent.includes("개인정보 동의"));
    assert.equal(byText(container, "button", "보험 앱 로그아웃"), undefined);
  });
}

test("명시적 로그인 성공도 청구를 한 번 재개하고 닫으면 안내를 유지", async () => {
  await mount(); await requestClaim(); loginReplies(WORKER); await submitLogin();
  assert.ok($('[role=dialog][aria-label="수동 접수"]'));
  await act(async () => click($(".sheet-close"))); await settle();
  assert.equal($("[role=dialog]"), null);
  assert.ok(byText(container, "button.primary", "보험금 청구"));
});

test("명시적 로그인 성공도 대기 중 상품 가입을 개인정보 동의부터 재개", async () => {
  await mount(); await requestEnrollment(); loginReplies(WORKER); await submitLogin();
  assert.equal($(".insurance-server-login"), null);
  assert.ok(container.textContent.includes("개인정보 동의"));
  assert.equal(byText(container, "button", "보험 앱 로그아웃"), undefined);
});

for (const action of [requestClaim, requestEnrollment]) {
  test(`대기 동작 ${action.name}에서 다른 메뉴로 이동하면 늦은 복원으로 재개하지 않음`, async () => {
    const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise);
    await mount(); await action(); await navigate("홈");
    reply.resolve(json(200, WORKER)); await settle();
    assert.equal($("[role=dialog]"), null);
    assert.equal($(".bottom-nav button.active")?.textContent.trim(), "홈");
  });
}

test("청구 대기 중 다른 앱으로 이동하면 최초 복원 성공도 화면을 바꾸지 않음", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise);
  await mount(); await requestClaim();
  await act(async () => click(byText(container, ".studio-links button", agriworkName))); await settle();
  reply.resolve(json(200, WORKER)); await settle();
  assert.ok($(".farm-ui")); assert.equal($("[role=dialog]"), null);
  await act(async () => click(byText(container, ".studio-links button", "WON데이 보험"))); await settle();
  assert.equal($("[role=dialog]"), null, "다시 들어와도 취소된 청구를 열지 않음");
});

test("늦은 보험 로그아웃은 농업 취소 모달과 미제출 사유를 유지하고 보험 세션만 종료", async () => {
  const date = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(new Date(Date.now() + 86400000));
  const job = { id: 1, title: "테스트 수확", place: "경기 이천시 장호원읍", start: "08:00", end: "17:00", rest: "12:00–13:00", wage: 120000 };
  localStorage.setItem("onday-works-v2", JSON.stringify([{ id: "cancel-test", job, date, worker: "김하루", status: "근무 확정" }]));
  fx.on("GET", "/api/farm/auth/me", json(200, WORKER)).on("GET", "/api/insurance/auth/me", json(200, WORKER));
  await mount(); const reply = await beginLogout();
  await act(async () => click(byText(container, ".studio-links button", agriworkName))); await settle();
  await navigate("내 근무");
  await act(async () => click(byText(container, "button", "예정 근무"))); await settle();
  await act(async () => click($(".farm-cancel-action"))); await settle();
  const dialog = $('[role=dialog][aria-label="취소 확인"]'); assert.ok(dialog);
  setInput(dialog.querySelector("textarea[name=reason]"), "작성 중인 취소 사유");
  reply.resolve(empty(204)); await settle();
  assert.equal($("[role=dialog]"), dialog);
  assert.equal(dialog.querySelector("textarea[name=reason]").value, "작성 중인 취소 사유");
  assert.ok(!container.textContent.includes("로그아웃했어요."));
  await act(async () => click(byText(container, ".studio-links button", "WON데이 보험"))); await navigate("MY");
  assert.ok($(".insurance-server-login"), "보험 인증 상태는 종료됨");
});

test("로그아웃 요청 뒤 보험의 다른 화면에 연 모달도 늦은 응답으로 닫지 않음", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER)); await mount(); const reply = await beginLogout();
  await navigate("상품");
  await act(async () => click(byText(container, "button", "상품 자세히 보기"))); await settle();
  const dialog = $('[role=dialog][aria-label="상품 상세"]'); assert.ok(dialog);
  reply.resolve(empty(204)); await settle();
  assert.equal($("[role=dialog]"), dialog);
  assert.ok(!container.textContent.includes("로그아웃했어요."));
});

test("보험 MY를 떠났다가 돌아와도 이전 로그아웃 완료 알림을 표시하지 않음", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, WORKER)); await mount(); const reply = await beginLogout();
  await navigate("홈"); await navigate("MY");
  reply.resolve(empty(204)); await settle();
  assert.ok($(".insurance-server-login"));
  assert.ok(!container.textContent.includes("로그아웃했어요."));
});
