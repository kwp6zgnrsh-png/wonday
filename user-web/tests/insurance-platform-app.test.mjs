import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, html, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";
import { INPUT, LINKED, UNLINKED } from "./insurance-platform-fixtures.mjs";
import { PRODUCT, DETAIL } from "./insurance-product-fixtures.mjs";

installDom();
const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(10); }); };
const posts = () => fx.calls.filter(call => call.method === "POST" && call.url.endsWith("/platform/link"));
const csrf = () => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF));
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, text);
  await act(async () => click(button)); await settle();
}
async function mount() {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
  await press(".studio-links button", "WON데이 보험"); await press(".bottom-nav button", "MY");
}
async function enrollment() {
  await press(".bottom-nav button", "상품"); await press("button", "상품 자세히 보기");
  for (let page=0; page<20; page++) {
    const box = $(".insurance-product-detail .weather-terms-item input"); assert.ok(box);
    if (!box.checked) await act(async () => click(box));
    const next = $(".insurance-product-detail .privacy-consent-pager button:last-child"); if (next.disabled) break;
    await act(async () => click(next));
  }
  await press("button", "상품 가입하기");
}
async function fill(consent = true, expectedDocument = UNLINKED.consentDocument) {
  const form = $(".insurance-platform-form"); assert.ok(form);
  if (!form.querySelector('[name=platformConsentAccepted]').checked) {
    await act(async () => click(form.querySelector('[name=platformConsentAccepted]')));
    const area = $(".consent-document-scroll");
    assert.equal($(".consent-document-viewer header small").textContent, expectedDocument.version);
    assert.equal($(".consent-document-paper").textContent, expectedDocument.text);
    assert.ok($(".consent-document-paper").textContent.includes("확정"));
    assert.ok(!$(".consent-document-paper").textContent.includes("farm-platform-v3-draft"));
    Object.defineProperties(area, { clientHeight: { value: 400 }, scrollHeight: { value: 1200 } });
    await act(async () => { area.scrollTop = 800; area.dispatchEvent(new Event("scroll")); });
    await press("button", "동의하고 돌아가기");
  }
  setInput(form.querySelector('[name=identityName]'), INPUT.identity.name);
  setInput(form.querySelector('[name=identityPhone]'), INPUT.identity.phone);
  setInput(form.querySelector('[name=identityNumber]'), INPUT.identity.identityNumber);
  const checkbox = form.querySelector('[name=platformConsentAccepted]'); if (checkbox.checked !== consent) await act(async () => click(checkbox));
  return form;
}
async function submit(form) { form ??= await fill(); await act(async () => { form.requestSubmit(); await flush(); }); await settle(); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", () => json(200, WORKER))
    .always("GET", "/api/insurance/platform/link", () => json(200, UNLINKED))
    .always("GET", "/api/insurance/contracts", () => json(200, []))
    .always("GET", "/api/insurance/claims", () => json(200, []))
    .always("GET", "/api/insurance/products", () => json(200, [PRODUCT]))
    .always("GET", `/api/insurance/products/${PRODUCT.id}`, () => json(200, DETAIL));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("약관을 끝까지 스크롤해야 동의 체크와 연동 제출이 가능함", async () => {
  await mount();
  const checkbox = $('[name="platformConsentAccepted"]');
  const submitButton = $('.insurance-platform-form button[type="submit"]');
  assert.equal(checkbox.checked, false);
  assert.equal(submitButton.disabled, true);
  await act(async () => click(checkbox));
  await press('button[aria-label="동의서 닫기"]', "×");
  assert.match($('[role="alertdialog"]').textContent, /끝까지 아래로 스크롤해야 동의/);
  await press("button", "계속 읽기");
  const area = $(".consent-document-scroll");
  Object.defineProperties(area, { clientHeight: { value: 400 }, scrollHeight: { value: 1200 } });
  await act(async () => { area.scrollTop = 200; area.dispatchEvent(new Event("scroll")); });
  assert.equal(checkbox.checked, false);
  await act(async () => { area.scrollTop = 800; area.dispatchEvent(new Event("scroll")); });
  await press("button", "동의하고 돌아가기");
  assert.equal(checkbox.disabled, false);
  assert.equal(checkbox.checked, true);
  assert.equal(submitButton.disabled, false);
  assert.equal(posts().length, 0);
});

test("보험 하위 화면의 상단 뒤로가기는 이전 화면으로 돌아가고 홈에서는 숨김", async () => {
  await mount();
  assert.ok($(".insurance-header-back"));
  await press("button", "보험료 납입하기");
  await press(".insurance-header-back", "뒤로");
  assert.ok($(".insurance-settings"));
  await press(".insurance-header-back", "뒤로");
  assert.equal($(".insurance-header-back"), null);
  assert.ok($(".insurance-home"));
});

test("MY 연동 약관은 가입 화면과 같은 전체 문서로 열리고 닫아도 입력값을 유지함", async () => {
  await mount();
  const form = await fill();
  const checkbox = form.querySelector('[name=platformConsentAccepted]');
  await act(async () => click(checkbox));
  await act(async () => click(checkbox));
  const viewer = $(".phone > .consent-document-viewer");
  assert.ok(viewer);
  assert.equal(viewer.getAttribute("role"), "dialog");
  assert.equal(viewer.querySelectorAll(".consent-document-paper article").length, 1);
  assert.ok(viewer.textContent.includes("farm-platform-v1"));
  assert.ok(viewer.textContent.includes("v1 확정 본문"));
  await press('button[aria-label="동의서 닫기"]', "×");
  await press("button", "동의하지 않고 돌아가기");
  assert.equal($(".consent-document-viewer"), null);
  assert.equal(form.querySelector('[name=identityPhone]').value, INPUT.identity.phone);
  assert.equal(posts().length, 0);
});

test("기존 브라우저 연동 플래그가 있어도 GET 완료 전이나 미연동 응답을 연동 완료로 처리하지 않음", async () => {
  localStorage.setItem("onday-linked", "true");
  localStorage.setItem("wonday-demo-connections", JSON.stringify({ [`insurance:${WORKER.id}`]: "linked", "haru.demo": "linked" }));
  const reply = deferred(); fx.on("GET", "/api/insurance/platform/link", reply.promise); await mount();
  assert.match($(".insurance-platform-link").textContent, /상태를 확인하고/);
  assert.equal($(".insurance-platform-form"), null);
  reply.resolve(json(200, UNLINKED)); await settle();
  assert.ok($(".insurance-platform-form"));
  assert.ok(!$(".insurance-platform-link").textContent.includes("연동을 완료했어요"));
  assert.equal(posts().length, 0);
});

test("현재 동의까지 확인된 기존 연동은 GMT+9 동의 시각을 표시하고 본인정보를 다시 요구하지 않음", async () => {
  fx.on("GET", "/api/insurance/platform/link", json(200, LINKED)); await mount();
  assert.match($(".insurance-platform-link").textContent, /연동을 완료했어요/);
  assert.match($(".insurance-platform-link").textContent, /GMT\+9/);
  assert.equal($(".insurance-platform-form"), null); assert.equal(posts().length, 0);
});

for (const nationalityType of ["DOMESTIC", "FOREIGN"]) {
  test(`${nationalityType} 본인정보·서버 동의 버전을 POST하고 성공 상태를 표시, 식별번호·인증정보 저장 없음`, async () => {
    fx.on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, nationalityType })); await mount();
    assert.ok($(".insurance-platform-form").textContent.includes(nationalityType === "FOREIGN" ? "외국인등록번호" : "주민등록번호"));
    const form = await fill(); assert.equal(form.querySelector('[name=identityNumber]').type, "password");
    const reply = deferred(); csrf().on("POST", "/api/insurance/platform/link", reply.promise);
    await submit(form);
    assert.equal(form.querySelector('[name=identityNumber]').value, "");
    assert.equal(form.querySelector("fieldset").disabled, true);
    reply.resolve(json(200, LINKED)); await settle();
    assert.match($(".insurance-platform-link").textContent, /연동을 완료했어요/);
    assert.equal($(".insurance-platform-form"), null);
    assert.deepEqual(JSON.parse(posts()[0].init.body), { ...INPUT, identity: { ...INPUT.identity, nationalityType } });
    assert.equal(posts()[0].init.headers[CSRF.headerName], CSRF.token);
    const stored = JSON.stringify({ ...localStorage, ...sessionStorage });
    for (const value of [INPUT.identity.identityNumber, INPUT.identity.phone, CSRF.token]) assert.ok(!stored.includes(value));
    assert.equal(localStorage.getItem("wonday-demo-connections"), null);
  });
}

test("동의 없이 제출하거나 형식이 틀리면 CSRF·원격 본인 확인 요청을 보내지 않음", async () => {
  await mount(); const form = await fill(false);
  await act(async () => form.dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true }))); await settle();
  assert.match($(".insurance-platform-link [role=alert]").textContent, /동의 여부/);
  assert.equal(posts().length, 0); assert.equal(fx.calls.filter(call => call.url.endsWith("/csrf")).length, 0);
  await fill(); setInput(form.querySelector('[name=identityNumber]'), "123"); await submit(form);
  assert.equal(posts().length, 0); assert.equal(fx.calls.filter(call => call.url.endsWith("/csrf")).length, 0);
});

test("제출 중 중복 동작을 막고 본인정보 불일치 후 재입력·재동의로 재시도", async () => {
  await mount(); const form = await fill(); const reply = deferred();
  csrf().on("POST", "/api/insurance/platform/link", reply.promise);
  await act(async () => {
    form.dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true }));
    form.dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); await flush();
  }); await settle(); assert.equal(posts().length, 1);
  reply.resolve(json(404, { code: "WORKER_IDENTITY_NOT_MATCHED", message: INPUT.identity.identityNumber })); await settle();
  assert.match($(".insurance-platform-link [role=alert]").textContent, /일치하는 농업 근로자 계정/);
  assert.ok(!$(".insurance-platform-link").textContent.includes(INPUT.identity.identityNumber));
  assert.equal(form.querySelector('[name=identityNumber]').value, "");
  assert.equal(form.querySelector('[name=platformConsentAccepted]').checked, false);
  csrf().on("POST", "/api/insurance/platform/link", json(200, LINKED)); await submit();
  assert.match($(".insurance-platform-link").textContent, /연동을 완료했어요/);
});

test("동의 버전 충돌은 과거 버전 재제출을 차단하고 새 GET 후 명시적 재동의", async () => {
  await mount(); csrf().on("POST", "/api/insurance/platform/link", json(409, { code: "CONSENT_VERSION_MISMATCH" })); await submit();
  const oldForm = $(".insurance-platform-form"); assert.equal(oldForm.querySelector("fieldset").disabled, true);
  await act(async () => oldForm.dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true }))); await settle();
  assert.equal(posts().length, 1);
  fx.on("GET", "/api/insurance/platform/link", json(200, { ...UNLINKED, requiredConsentVersion: "farm-platform-v2", consentDocument: { version: "farm-platform-v2", status: "FINAL", title: "확정 동의 v2", text: "변경된 v2 확정 약관 본문" } }));
  await press("button", "연동 상태 다시 확인");
  assert.equal($(".insurance-platform-form [name=platformConsentAccepted]").checked, false);
  assert.equal($(".insurance-platform-form button[type=submit]").disabled, true);
  assert.equal(posts().length, 1, "GET만으로 자동 재제출하지 않음");
  csrf().on("POST", "/api/insurance/platform/link", json(200, { ...LINKED, requiredConsentVersion: "farm-platform-v2", consentVersion: "farm-platform-v2" }));
  await submit(await fill(true, { version: "farm-platform-v2", text: "변경된 v2 확정 약관 본문" }));
  assert.equal(JSON.parse(posts()[1].init.body).consentVersion, "farm-platform-v2");
});

test("기존 연결도 현재 동의 버전이 다르면 본인 확인·재동의가 필요", async () => {
  fx.on("GET", "/api/insurance/platform/link", json(200, { ...LINKED, requiredConsentVersion: "v2", consentRequired: true }));
  await mount(); assert.match($(".insurance-platform-link").textContent, /재동의가 필요/);
  assert.ok($(".insurance-platform-form")); assert.equal(posts().length, 0);
});

for (const consentDocument of [undefined, { version: "farm-platform-v1", status: "FINAL", title: "이전 문서", text: "이전 본문" }, { version: "unpublished-v2", status: "DRAFT", title: "초안", text: "미확정 본문" }]) test(`확정 본문 누락·불일치·초안을 차단: ${consentDocument?.status ?? "missing"}/${consentDocument?.version ?? "missing"}`, async () => {
  fx.on("GET", "/api/insurance/platform/link", json(200, { ...UNLINKED, requiredConsentVersion: "unpublished-v2", consentDocument }));
  await mount();
  assert.match($(".insurance-platform-link").textContent, /일치하는 확정 약관을 준비 중/);
  assert.equal($("[name=platformConsentAccepted]").disabled, true);
  const form = $(".insurance-platform-form");
  await act(async () => form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true })));
  assert.equal(posts().length, 0);
  assert.equal($(".consent-document-viewer"), null);
});

test("외국인 서비스 미준비·연결 충돌은 완료로 넘기지 않고 고정 안내", async () => {
  await mount();
  for (const [status, code, message] of [[503, "FOREIGN_VERIFICATION_NOT_READY", /아직 준비되지/], [409, "PLATFORM_LINK_CONFLICT", /다른 보험 계정/]]) {
    csrf().on("POST", "/api/insurance/platform/link", json(status, { code, message: INPUT.identity.identityNumber })); await submit();
    assert.match($(".insurance-platform-link [role=alert]").textContent, message); assert.ok($(".insurance-platform-form"));
  }
});

test("GET 장애·잘못된 응답은 미연동 성공으로 오인하지 않고 재조회", async () => {
  fx.on("GET", "/api/insurance/platform/link", html(200)); await mount();
  assert.ok($(".insurance-platform-link [role=alert]")); assert.equal($(".insurance-platform-form"), null);
  await press("button", "연동 상태 다시 확인"); assert.ok($(".insurance-platform-form"));
});

test("POST 응답 시간 초과 뒤에는 상태 재조회로 이미 저장된 연결을 확인할 수 있음", async () => {
  await mount(); csrf().on("POST", "/api/insurance/platform/link", deferred().promise); await submit();
  await act(async () => timers.fire(15000)); await settle();
  assert.ok($(".insurance-platform-link [role=alert]"));
  fx.on("GET", "/api/insurance/platform/link", json(200, LINKED)); await press("button", "연동 상태 다시 확인");
  assert.match($(".insurance-platform-link").textContent, /연동을 완료했어요/); assert.equal(posts().length, 1);
});

test("가입 첫 단계는 자동 동의를 차단하고 실제 연동 성공 후에만 본인 확인 완료로 이동", async () => {
  await mount(); await enrollment();
  assert.equal(byText(container, "button", "자동 입력하고 가입하기"), undefined);
  assert.ok($(".insurance-platform-form")); assert.equal($(".enrollment-footer"), null);
  csrf().on("POST", "/api/insurance/platform/link", json(200, LINKED)); await submit();
  assert.ok(container.textContent.includes("농업 본인 확인과 연동을 완료했어요"));
  assert.equal($(".insurance-platform-form"), null);
  assert.equal($(".enrollment-footer button").disabled, false);
  await press(".enrollment-footer button", "확인하고 다음으로");
  assert.ok(container.textContent.includes("상품 약관·보험 가입"));
  assert.equal(fx.calls.filter(call => call.method === "POST" && !["/api/insurance/platform/link"].includes(call.url)).length, 0);
});

test("이미 연동된 회원의 가입 단계는 GET 확인과 명시적 확인만으로 진행하고 본인 정보를 재전송하지 않음", async () => {
  fx.always("GET", "/api/insurance/platform/link", () => json(200, LINKED)); await mount(); await enrollment();
  assert.equal($(".insurance-platform-form"), null);
  await press(".insurance-platform-link button", "확인하고 다음으로");
  assert.ok($(".enrollment-footer")); assert.equal(posts().length, 0);
});

test("연동 제출 중 세션 만료는 추가 확인 없이 보험 로그인 화면으로 돌아감", async () => {
  await mount(); await enrollment();
  csrf().on("POST", "/api/insurance/platform/link", empty(401)); await submit();
  assert.ok($(".insurance-server-login")); assert.equal($(".insurance-platform-form"), null); assert.equal($(".enrollment-footer"), null);
});

test("늦은 본인 확인 성공은 다른 앱의 입력을 지우거나 가입 화면을 재개하지 않음", async () => {
  await mount(); await enrollment(); const reply = deferred(); reply.promise.ignoreAbort = true;
  csrf().on("POST", "/api/insurance/platform/link", reply.promise); await submit();
  await press(".studio-links button", agriworkName);
  const field = $('input[name=loginId]'); setInput(field, "작성 중인 농업 아이디");
  reply.resolve(json(200, LINKED)); await settle();
  assert.ok($(".farm-ui")); assert.equal(field.value, "작성 중인 농업 아이디"); assert.equal($(".enrollment-header"), null);
  assert.equal(posts()[0].signal.aborted, true);
});

test("늦은 POST는 같은 보험 앱의 새 MY 상태 조회 결과도 덮지 않음", async () => {
  await mount(); await enrollment(); const reply = deferred(); reply.promise.ignoreAbort = true;
  csrf().on("POST", "/api/insurance/platform/link", reply.promise); await submit();
  await press(".enrollment-header button.back", "이전"); await press(".bottom-nav button", "MY");
  reply.resolve(json(200, LINKED)); await settle();
  assert.ok($(".insurance-platform-form")); assert.equal($(".enrollment-header"), null);
});

for (const role of ["ADMIN", "anonymous"]) {
  test(`${role} 상태에서는 근로자 연동 API를 호출하지 않음`, async () => {
    fx.on("GET", "/api/insurance/auth/me", role === "anonymous" ? empty(401) : json(200, { ...WORKER, role })); await mount();
    assert.ok($(".insurance-server-login"));
    assert.equal(fx.calls.filter(call => call.url.endsWith("/platform/link")).length, 0);
  });
}

test("로그아웃·다른 회원 로그인 이후 이전 회원의 연동 상태를 재사용하지 않음", async () => {
  fx.on("GET", "/api/insurance/platform/link", json(200, LINKED)); await mount();
  csrf().on("POST", "/api/insurance/auth/logout", empty(204)); await press("button", "보험 앱 로그아웃");
  const next = { ...WORKER, id: 9090, name: "새 근로자" };
  csrf().on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, next));
  setInput($('.insurance-server-login [name=loginId]'), "another-worker");
  setInput($('.insurance-server-login [name=password]'), "sample-password");
  await act(async () => $(".insurance-server-login form").requestSubmit()); await settle();
  assert.ok($(".insurance-platform-form"));
  assert.ok(!$(".insurance-platform-link").textContent.includes("연동을 완료했어요"));
  assert.equal($('.insurance-platform-form [name=identityName]').value, next.name);
});

test("기존 국적 미지정 회원은 명시적으로 내외국인을 선택하고 해당 번호 라벨로 확인", async () => {
  fx.on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, nationalityType: null })); await mount();
  const select = $('select[name=nationalityType]'); select.value = "FOREIGN";
  await act(async () => select.dispatchEvent(new window.Event("change", { bubbles: true }))); await settle();
  assert.match($(".insurance-platform-form").textContent, /외국인등록번호/);
  csrf().on("POST", "/api/insurance/platform/link", json(200, LINKED)); await submit();
  assert.equal(JSON.parse(posts()[0].init.body).identity.nationalityType, "FOREIGN");
});

test("본인 확인 중 앱을 언마운트하면 요청 중단·타이머 정리, 늦은 완료를 무시", async () => {
  await mount(); const reply = deferred(); reply.promise.ignoreAbort = true;
  csrf().on("POST", "/api/insurance/platform/link", reply.promise); await submit();
  await act(async () => root.unmount()); root = null; container.remove();
  reply.resolve(json(200, LINKED)); await settle();
  assert.equal(posts()[0].signal.aborted, true); assert.equal(timers.timers.size, 0);
  assert.equal(localStorage.getItem("wonday-demo-connections"), null);
});
