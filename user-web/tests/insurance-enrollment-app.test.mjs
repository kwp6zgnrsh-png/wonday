import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, html, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";
import { LINKED, UNLINKED } from "./insurance-platform-fixtures.mjs";
import { PRODUCT, DETAIL } from "./insurance-product-fixtures.mjs";
import { CONTRACT, ENROLLMENT } from "./insurance-contract-fixtures.mjs";

installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(10); }); };
const posts = () => fx.calls.filter(call => call.method === "POST" && call.url === "/api/insurance/contracts");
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
async function beforeFinalStep() {
  await press(".bottom-nav button", "상품"); await press("button", "상품 자세히 보기"); await agreeProductTerms(); await press("button", "상품 가입하기");
  await press(".insurance-platform-link button", "확인하고 다음으로");
}
async function finalStep() {
  await beforeFinalStep();
  await press(".enrollment-footer button", "확인하고 다음으로");
}
async function fill(terms = true, platform = true, viewedTerms = []) {
  const form = $(".insurance-enrollment-form"); assert.ok(form);
  setInput(form.querySelector('[name=identityName]'), ENROLLMENT.identity.name);
  setInput(form.querySelector('[name=identityPhone]'), ENROLLMENT.identity.phone);
  setInput(form.querySelector('[name=identityNumber]'), ENROLLMENT.identity.identityNumber);
  if (terms) {
    const item = form.querySelector(".weather-terms-item input");
    if (!item.checked) {
      await act(async () => click(item));
      const reader = $(".weather-terms-document .weather-terms-full-scroll");
      assert.ok(reader);
      viewedTerms.push(reader.textContent);
      await act(async () => click($(".weather-terms-confirm")));
    }
  }
  for (const [name, value] of [["platformConsentAccepted", platform]]) {
    const checkbox = form.querySelector(`[name=${name}]`); if (checkbox.checked !== value) click(checkbox);
  }
  return form;
}
async function submit(form) { form ??= await fill(); await act(async () => { form.requestSubmit(); await flush(); }); await settle(); }
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", () => json(200, WORKER))
    .always("GET", "/api/insurance/platform/link", () => json(200, LINKED))
    .always("GET", "/api/insurance/products", () => json(200, [PRODUCT]))
    .always("GET", `/api/insurance/products/${PRODUCT.id}`, () => json(200, DETAIL))
    .always("GET", "/api/insurance/contracts", () => json(200, []))
    .always("GET", "/api/insurance/claims", () => json(200, []));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("MY는 브라우저 모의 계약 대신 서버 목록을 표시하고 빈 목록·오류를 구분", async () => {
  localStorage.setItem("onday-policies-v2", JSON.stringify([{ name: "옛 모의 가입", from: "2026-01-01", to: "2099-01-01" }]));
  await mount(); assert.match($(".insurance-contract-list").textContent, /서버에 등록된 보험 계약이 없어요/);
  assert.ok($(".insurance-contract-list.card .insurance-contract-heading .insurance-contract-count"));
  assert.match($(".insurance-contract-empty [role=status]").textContent, /서버에 등록된 보험 계약이 없어요/);
  assert.ok($(".insurance-contract-heading button[aria-label='내 계약 다시 조회']"));
  await press(".insurance-my-menu button", "MY 계좌");
  assert.ok($(".insurance-bank-connection"));
  assert.ok($(".insurance-bank-connection [role=alert]"));
  assert.equal(fx.calls.some(call => call.url === "/api/insurance/member/account"), false);
  assert.equal($(".insurance-my-menu"), null);
  await act(async () => click($(".insurance-header-back"))); await settle();
  assert.ok($(".insurance-my-menu"));
  assert.ok(!$(".insurance-contract-list").textContent.includes("옛 모의 가입"));
  fx.on("GET", "/api/insurance/contracts", json(200, [CONTRACT]));
  await act(async () => click($(".insurance-contract-heading button[aria-label='내 계약 다시 조회']"))); await settle();
  assert.match($(".insurance-contract-count").textContent, /계약 1건/);
  assert.ok($(".insurance-contract-list").textContent.includes(CONTRACT.productName));
  fx.on("GET", "/api/insurance/contracts", html(200));
  await press("button", "내 계약 다시 조회");
  assert.ok($(".insurance-contract-list [role=alert]"));
  fx.on("GET", "/api/insurance/contracts", json(200, [CONTRACT])); await press("button", "내 계약 다시 조회");
  assert.match($(".insurance-contract-list").textContent, /계약 1건/);
  assert.ok($(".insurance-contract-list").textContent.includes(CONTRACT.productName));
});

test("최종 단계에서 최신 약관과 상품 버전을 다시 조회하고 실제 가입 전까지 POST하지 않음", async () => {
  await mount();
  await press(".bottom-nav button", "상품"); await press("button", "상품 자세히 보기"); await agreeProductTerms(); await press("button", "상품 가입하기");
  const latest = { ...DETAIL, product: { ...PRODUCT, productVersionId: 53, versionNo: 3 }, termsText: "새 상품 약관\n<script>unsafe()</script>" };
  fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, latest));
  await press(".insurance-platform-link button", "확인하고 다음으로"); await press(".enrollment-footer button", "확인하고 다음으로");
  await act(async () => click($(".insurance-enrollment .weather-terms-open")));
  const termsDocument = $(".weather-terms-document");
  for (const line of latest.termsText.split("\n")) assert.ok(termsDocument.textContent.includes(line));
  assert.equal(termsDocument.querySelector("script"), null); assert.equal(posts().length, 0);
  await act(async () => click(termsDocument.querySelector('[aria-label="보험 약관 닫기"]')));
  assert.equal($('[name=termsAccepted]').checked, false); assert.equal($('[name=platformConsentAccepted]').checked, false);
  assert.equal($('[name=identityNumber]').value, "");
  assert.equal(byText(container, "button", "자동 입력하고 가입하기"), undefined);
  csrf().on("POST", "/api/insurance/contracts", json(201, { ...CONTRACT, productVersionId: 53, versionNo: 3 }));
  await submit(); assert.equal(JSON.parse(posts()[0].init.body).productVersionId, 53);
});

test("최종 재조회가 단기 상품을 반환하면 연간 안내·가입 폼을 표시하지 않는다", async () => {
  await mount(); await beforeFinalStep();
  fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, {
    ...DETAIL, product: { ...PRODUCT, coveragePeriod: "P3M" }, windowRule: { coveragePeriod: "P3M" },
  }));
  await press(".enrollment-footer button", "확인하고 다음으로");
  assert.ok($(".insurance-enrollment [role=alert]"));
  assert.equal($(".insurance-enrollment-form"), null);
  assert.ok(!$(".insurance-enrollment").textContent.includes("한국 시간 기준 1년"));
  assert.equal(posts().length, 0);
});

for (const nationalityType of ["DOMESTIC", "FOREIGN"]) {
  test(`${nationalityType} 실제 가입 성공은 서버 계약과 보장 기간으로 표시하고 로컬 모의 계약을 만들지 않음`, async () => {
    fx.on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, nationalityType })); await mount(); await finalStep();
    const form = await fill(); assert.equal(form.querySelector('[name=identityNumber]').type, "password");
    assert.match($(".insurance-enrollment").textContent, /한국 시간 기준 1년/);
    assert.ok(form.textContent.includes(nationalityType === "FOREIGN" ? "외국인등록번호" : "주민등록번호"));
    const reply = deferred(); csrf().on("POST", "/api/insurance/contracts", reply.promise);
    fx.always("GET", "/api/insurance/contracts", () => json(200, [CONTRACT]));
    await submit(form); assert.equal(form.querySelector('[name=identityNumber]').value, "");
    assert.equal(form.querySelector("fieldset").disabled, true);
    reply.resolve(json(201, CONTRACT)); await settle();
    assert.ok(container.textContent.includes("보험 가입이 완료됐어요"));
    assert.match($(".insurance-contract-list").textContent, /2027.*11.*30/);
    assert.ok($(".insurance-contract-list").textContent.includes("GMT+9"));
    assert.ok(!container.textContent.includes("모의 가입이 완료"));
    assert.deepEqual(JSON.parse(posts()[0].init.body), { ...ENROLLMENT, identity: { ...ENROLLMENT.identity, nationalityType } });
    const stored = JSON.stringify({ ...localStorage, ...sessionStorage });
    for (const value of [ENROLLMENT.identity.identityNumber, ENROLLMENT.identity.phone, CSRF.token]) assert.ok(!stored.includes(value));
    assert.equal(localStorage.getItem("onday-policies-v2"), null);
    await press(".bottom-nav button", "홈");
    assert.equal($(".home-insurance-counts button strong").textContent, "1건");
    await act(async () => root.unmount()); root = null; container.remove(); await mount();
    assert.ok($(".insurance-contract-list").textContent.includes(CONTRACT.productName));
    assert.equal(posts().length, 1, "새로고침은 가입 재전송이 아님");
  });
}

test("약관이나 농업 정보 동의가 빠지면 CSRF·계약 생성 요청을 보내지 않음", async () => {
  await mount(); await finalStep();
  for (const [terms, platform] of [[false, true], [true, false]]) {
    const form = await fill(terms, platform);
    await act(async () => form.dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true }))); await settle();
    assert.match($(".insurance-enrollment [role=alert]").textContent, /약관 동의/);
  }
  assert.equal(posts().length, 0); assert.equal(fx.calls.filter(call => call.url.endsWith("/csrf")).length, 0);
});

test("동시 제출은 하나만 전송하고 확정된 입력 오류는 재입력·재동의 후 재시도", async () => {
  await mount(); await finalStep(); const form = await fill(); const reply = deferred();
  csrf().on("POST", "/api/insurance/contracts", reply.promise);
  await act(async () => {
    form.dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true }));
    form.dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); await flush();
  }); await settle(); assert.equal(posts().length, 1);
  reply.resolve(json(404, { code: "WORKER_IDENTITY_NOT_MATCHED", message: ENROLLMENT.identity.identityNumber })); await settle();
  assert.ok($(".insurance-enrollment-form")); assert.equal(form.querySelector('[name=identityNumber]').value, "");
  assert.equal(form.querySelector('[name=termsAccepted]').checked, false); assert.equal(form.querySelector('[name=platformConsentAccepted]').checked, false);
  assert.ok(!$(".insurance-enrollment").textContent.includes(ENROLLMENT.identity.identityNumber));
  csrf().on("POST", "/api/insurance/contracts", json(201, CONTRACT)); await submit();
  assert.equal(posts().length, 2); assert.ok(container.textContent.includes("보험 가입이 완료됐어요"));
});

test("409는 가입 완료로 오인하지 않고 내 계약 조회로 연결하며 자동 재가입하지 않음", async () => {
  await mount(); await finalStep();
  csrf().on("POST", "/api/insurance/contracts", empty(409)); fx.on("GET", "/api/insurance/contracts", json(200, [CONTRACT]));
  await submit(); assert.equal($(".insurance-enrollment-form"), null);
  assert.match($(".insurance-enrollment [role=alert]").textContent, /이미 가입한 상품/);
  assert.ok($(".insurance-enrollment .insurance-contract-list").textContent.includes(CONTRACT.productName));
  assert.ok(!container.textContent.includes("보험 가입이 완료됐어요")); assert.equal(posts().length, 1);
});

test("응답 시간 초과는 미확정으로 처리하고 내 계약을 조회하며 자동 POST 재시도를 막음", async () => {
  await mount(); await finalStep(); csrf().on("POST", "/api/insurance/contracts", deferred().promise);
  fx.on("GET", "/api/insurance/contracts", json(200, [CONTRACT])); await submit();
  await act(async () => timers.fire(15000)); await settle();
  assert.equal($(".insurance-enrollment-form"), null);
  assert.match($(".insurance-enrollment [role=alert]").textContent, /가입 결과를 확인하지/);
  assert.ok($(".insurance-enrollment .insurance-contract-list")); assert.equal(posts().length, 1);
  await press(".insurance-enrollment .insurance-contract-list button", "내 계약 다시 조회"); assert.equal(posts().length, 1);
});

test("세션 만료는 계약 생성 완료로 바꾸지 않고 자동으로 로그인 화면으로 이동", async () => {
  await mount(); await finalStep(); csrf().on("POST", "/api/insurance/contracts", empty(401)); await submit();
  assert.ok($(".insurance-server-login")); assert.equal($(".insurance-enrollment-form"), null);
});

for (const status of [404, 503]) {
  const productError = status === 404 ? /현재 판매 중인 상품이 아니거나/ : /상품을 불러오지 못했어요/;
  test(`최종 단계 상품 ${status} 뒤 늦게 온 연동 401도 추가 클릭 없이 MY 로그인으로 이동`, async () => {
    await mount(); await beforeFinalStep(); const reply = deferred();
    fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, empty(status))
      .on("GET", "/api/insurance/platform/link", reply.promise);
    await press(".enrollment-footer button", "확인하고 다음으로");
    assert.match($(".insurance-enrollment [role=alert]").textContent, productError);
    const linkCall = fx.calls.findLast(call => call.url === "/api/insurance/platform/link");
    assert.equal(linkCall.signal.aborted, false, "상품 오류만으로 진행 중인 연동 확인을 취소하지 않음");
    reply.resolve(empty(401)); await settle();
    assert.ok($(".insurance-server-login")); assert.equal($(".insurance-enrollment"), null);
    assert.ok(!container.textContent.includes(`${WORKER.name}님`)); assert.equal(posts().length, 0);
    csrf().on("POST", "/api/insurance/auth/login", empty(204));
    setInput($('.insurance-server-login [name=loginId]'), "worker");
    setInput($('.insurance-server-login [name=password]'), "sample-password");
    await act(async () => $(".insurance-server-login form").requestSubmit()); await settle();
    assert.ok($(".insurance-home"), "재로그인 후 홈 화면으로 이동");
  });

  test(`최종 단계 상품 ${status} 뒤 연동 200이면 상품 오류·재조회 안내를 유지`, async () => {
    await mount(); await beforeFinalStep(); const reply = deferred();
    fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, empty(status))
      .on("GET", "/api/insurance/platform/link", reply.promise);
    await press(".enrollment-footer button", "확인하고 다음으로");
    assert.match($(".insurance-enrollment [role=alert]").textContent, productError);
    const linkCall = fx.calls.findLast(call => call.url === "/api/insurance/platform/link");
    assert.equal(linkCall.signal.aborted, false);
    reply.resolve(json(200, LINKED)); await settle();
    assert.equal($(".insurance-server-login"), null); assert.equal($(".insurance-enrollment-form"), null);
    assert.match($(".insurance-enrollment [role=alert]").textContent, productError);
    assert.ok(byText(container, "button", "가입 정보 다시 조회"));
    const start = fx.calls.length;
    await press(".insurance-enrollment button", "가입 정보 다시 조회");
    assert.ok($(".insurance-enrollment-form")); assert.equal(posts().length, 0);
    assert.deepEqual(fx.calls.slice(start).map(call => call.url).sort(),
      [`/api/insurance/products/${PRODUCT.id}`, "/api/insurance/platform/link"].sort());
  });
}

for (const productFailed of [false, true]) {
  test(`최종 단계 ${productFailed ? "상품 실패 뒤 연동 대기" : "두 조회 대기"} 중 화면 이탈은 조회를 취소하고 늦은 401을 무시`, async () => {
    await mount(); await beforeFinalStep(); const productReply = deferred(), linkReply = deferred();
    productReply.promise.ignoreAbort = true; linkReply.promise.ignoreAbort = true;
    fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, productFailed ? empty(503) : productReply.promise)
      .on("GET", "/api/insurance/platform/link", linkReply.promise);
    await press(".enrollment-footer button", "확인하고 다음으로");
    const productCall = fx.calls.findLast(call => call.url === `/api/insurance/products/${PRODUCT.id}`);
    const linkCall = fx.calls.findLast(call => call.url === "/api/insurance/platform/link");
    assert.equal(linkCall.signal.aborted, false);
    if (!productFailed) assert.equal(productCall.signal.aborted, false);
    await press(".studio-links button", agriworkName);
    const field = $('[name=loginId]'); setInput(field, "입력 중인 농업 아이디");
    if (!productFailed) assert.equal(productCall.signal.aborted, true);
    assert.equal(linkCall.signal.aborted, true);
    productReply.resolve(json(200, DETAIL)); linkReply.resolve(empty(401)); await settle();
    assert.equal(field.value, "입력 중인 농업 아이디"); assert.ok($(".farm-ui"));
    await press(".studio-links button", "WON데이 보험"); await press(".bottom-nav button", "MY");
    assert.equal($(".insurance-server-login"), null); assert.ok($(".insurance-contract-list"));
  });
}

test("최종 진입 때 연동이 철회되었거나 약관이 없으면 가입을 차단", async () => {
  await mount(); await press(".bottom-nav button", "상품"); await press("button", "상품 자세히 보기"); await agreeProductTerms(); await press("button", "상품 가입하기");
  await press(".insurance-platform-link button", "확인하고 다음으로");
  fx.on("GET", "/api/insurance/platform/link", json(200, UNLINKED)); await press(".enrollment-footer button", "확인하고 다음으로");
  assert.equal($(".insurance-enrollment-form"), null); assert.equal(posts().length, 0);
  await press("button", "농업 계정 연동 다시 확인"); await press(".insurance-platform-link button", "확인하고 다음으로");
  fx.on("GET", `/api/insurance/products/${PRODUCT.id}`, json(200, { ...DETAIL, termsText: "" }));
  await press(".enrollment-footer button", "확인하고 다음으로"); assert.equal($(".insurance-enrollment-form"), null);
  assert.match($(".insurance-enrollment [role=alert]").textContent, /약관이 등록되지/);
});

test("늦은 가입 응답은 다른 앱의 입력을 지우거나 MY로 강제 이동시키지 않음", async () => {
  await mount(); await finalStep(); const reply = deferred(); reply.promise.ignoreAbort = true;
  csrf().on("POST", "/api/insurance/contracts", reply.promise); await submit();
  await press(".studio-links button", agriworkName); const field = $('input[name=loginId]'); setInput(field, "입력 중인 농업 아이디");
  reply.resolve(json(201, CONTRACT)); await settle();
  assert.ok($(".farm-ui")); assert.equal(field.value, "입력 중인 농업 아이디"); assert.equal(posts()[0].signal.aborted, true);
  assert.ok(!container.textContent.includes("보험 가입이 완료됐어요"));
});

test("다른 보험 회원 로그인 때 이전 회원의 계약 목록과 로컬 모의 계약을 홈에 재사용하지 않음", async () => {
  localStorage.setItem("onday-policies-v2", JSON.stringify([{ name: "이전 회원 모의 계약", from: "2026-01-01", to: "2099-01-01" }]));
  fx.always("GET", "/api/insurance/contracts", () => json(200, [CONTRACT])); await mount();
  assert.match($(".insurance-contract-list").textContent, /계약 1건/);
  await press(".bottom-nav button", "홈"); assert.equal($(".home-insurance-counts button strong").textContent, "1건");
  await press(".bottom-nav button", "MY");
  csrf().on("POST", "/api/insurance/auth/logout", empty(204)); await press("button", "보험 앱 로그아웃");
  fx.always("GET", "/api/insurance/contracts", () => json(200, []));
  csrf().on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, id: 9091 }));
  setInput($('.insurance-server-login [name=loginId]'), "other-worker"); setInput($('.insurance-server-login [name=password]'), "sample-password");
  await act(async () => $(".insurance-server-login form").requestSubmit()); await settle();
  assert.ok($(".insurance-home")); await press(".bottom-nav button", "MY");
  assert.match($(".insurance-contract-list").textContent, /서버에 등록된 보험 계약이 없어요/);
  assert.ok(!$(".insurance-contract-list").textContent.includes(CONTRACT.productName));
  await press(".bottom-nav button", "홈"); assert.equal($(".home-insurance-counts button strong").textContent, "0건");
});

test("동의 버전 충돌은 최신 상태를 조회하고 체크 해제 후 새 버전에 직접 동의해야 가입 가능", async () => {
  await mount(); await finalStep();
  csrf().on("POST", "/api/insurance/contracts", json(409, { code: "CONSENT_VERSION_MISMATCH" }));
  await submit();
  assert.equal(JSON.parse(posts()[0].init.body).consentVersion, "farm-platform-v1");
  assert.equal($(".insurance-enrollment-form"), null); assert.equal(posts().length, 1);
  assert.match($(".insurance-enrollment [role=alert]").textContent, /동의 버전이 변경/);
  const reload = deferred(); fx.on("GET", "/api/insurance/platform/link", reload.promise);
  await press("button", "동의 정보 다시 확인");
  assert.equal($(".insurance-enrollment-form"), null); assert.equal(posts().length, 1);
  reload.resolve(json(200, { ...LINKED, requiredConsentVersion: "farm-platform-v2", consentRequired: true })); await settle();
  assert.ok(!$(".insurance-enrollment").textContent.includes("farm-platform-v2"), "내부 동의 버전은 화면에 노출하지 않으며 아래 POST 검증으로 최신 버전을 확인한다");
  for (const field of ["termsAccepted", "platformConsentAccepted"]) assert.equal($(`[name=${field}]`).checked, false);
  assert.equal($('[name=identityNumber]').value, "");
  const form = await fill(true, false);
  await act(async () => form.dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true }))); await settle();
  assert.equal(posts().length, 1, "체크하지 않으면 재전송 금지");
  csrf().on("POST", "/api/insurance/contracts", json(201, CONTRACT)); await submit();
  assert.equal(posts().length, 2); assert.equal(JSON.parse(posts()[1].init.body).consentVersion, "farm-platform-v2");
  assert.ok(container.textContent.includes("보험 가입이 완료됐어요"));
});

test("새 브라우저의 홈은 서버 계약 건수를 표시하고 로컬 모의 가입 수를 무시", async () => {
  localStorage.setItem("onday-policies-v2", JSON.stringify(Array.from({ length: 3 }, () => ({ name: "옛 모의 계약" }))));
  fx.always("GET", "/api/insurance/contracts", () => json(200, [CONTRACT])); await mount();
  await press(".bottom-nav button", "홈"); assert.equal($(".home-insurance-counts button strong").textContent, "1건");
  await press(".home-insurance-counts button", "가입한 보험");
  assert.match($(".insurance-contract-list").textContent, /계약 1건/);
});

test("홈은 계약 조회 중·실패를 0건과 구분하고 화면 재진입 시 다시 조회", async () => {
  await mount(); const reply = deferred(); fx.on("GET", "/api/insurance/contracts", reply.promise);
  await press(".bottom-nav button", "홈");
  assert.match($(".home-insurance-counts button strong").textContent, /조회 중/);
  reply.resolve(empty(500)); await settle();
  assert.match($(".home-insurance-counts button [role=alert]").textContent, /조회 실패/);
  await press(".bottom-nav button", "MY"); await press(".bottom-nav button", "홈");
  assert.equal($(".home-insurance-counts button strong").textContent, "0건");
});

test("이전 회원의 늦은 홈 조회 결과는 로그아웃·다른 회원 로그인 후 건수를 덮어쓰지 않음", async () => {
  await mount(); const reply = deferred(); reply.promise.ignoreAbort = true;
  fx.on("GET", "/api/insurance/contracts", reply.promise); await press(".bottom-nav button", "홈");
  await press(".bottom-nav button", "MY");
  csrf().on("POST", "/api/insurance/auth/logout", empty(204)); await press("button", "보험 앱 로그아웃");
  csrf().on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, id: 9091 }));
  setInput($('.insurance-server-login [name=loginId]'), "other-worker"); setInput($('.insurance-server-login [name=password]'), "sample-password");
  await act(async () => $(".insurance-server-login form").requestSubmit()); await settle();
  await press(".bottom-nav button", "홈"); reply.resolve(json(200, [CONTRACT])); await settle();
  assert.equal($(".home-insurance-counts button strong").textContent, "0건");
});

async function agreeProductTerms() {
  await act(async () => click($(".insurance-product-detail .weather-terms-item input")));
  assert.ok($(".weather-terms-document"));
  await act(async () => click($(".weather-terms-confirm")));
}

test("확정 상품은 등록 SQL과 같은 약관으로 결제 없이 가입 시각부터 보장하며 미제공 청구 경로를 안내한다", async () => {
  const config = JSON.parse(readFileSync(new URL("../../insurance-api/docs/annual-customer-terms.json", import.meta.url), "utf8"));
  const pricing = JSON.parse(readFileSync(new URL("../../insurance-api/docs/annual-project-product.json", import.meta.url), "utf8"));
  const terms = config.termsText;
  const detail = { ...DETAIL, termsText: terms, product: { ...PRODUCT, premiumTerms: pricing.premium }, payoutRules: pricing.payouts };
  fx.always("GET", `/api/insurance/products/${PRODUCT.id}`, () => json(200, detail));
  await mount(); await finalStep();
  assert.match($(".insurance-enrollment").textContent, /최초 보험료 수령을 기다리지 않고 가입 완료 시각부터/);
  assert.match($(".insurance-enrollment").textContent, /자동 접수·승인은 실제 보험금 입금 완료와 구분/);
  const viewedTerms = [];
  const form = await fill(true, true, viewedTerms);
  const consentText = viewedTerms.join("\n");
  for (const text of ["플랫폼 취소 기록이 없거나", "고용주가 확인을 거절", "문자·전자우편·배정 내역", "동등한 대체 자료를 심사", "앱의 자동 접수·서류 보완 범위"]) {
    assert.ok(consentText.includes(text), `가입 동의 본문: ${text}`);
  }
  assert.equal(form.querySelector('[name="termsAccepted"]').checked, true);
  assert.equal($(".weather-terms-document"), null);
  csrf().on("POST", "/api/insurance/contracts", json(201, { ...CONTRACT, termsText: terms, coverageFrom: CONTRACT.acceptedAt }));
  await submit(form);
  assert.equal(posts().length, 1); assert.equal(JSON.parse(posts()[0].init.body).termsAccepted, true);
  assert.equal(fx.calls.some(call => /payment|transfer/.test(call.url)), false);
});
