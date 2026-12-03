import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, json, setInput, stalledBody, viteServer } from "./farm-login-support.mjs";
import { CONTRACT } from "./insurance-contract-fixtures.mjs";
import { LINKED } from "./insurance-platform-fixtures.mjs";
import { PRODUCT, DETAIL } from "./insurance-product-fixtures.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(10); }); };
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, text);
  await act(async () => click(button)); await settle();
}
async function mount() {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
  await press(".studio-links button", "WON데이 보험");
}
function loginVisible() {
  assert.ok($(".insurance-server-login"));
  assert.equal($(".insurance-contract-list"), null);
  assert.equal($(".insurance-platform-link"), null);
  assert.ok(!container.textContent.includes(`${WORKER.name}님`));
  assert.equal($('.insurance-server-login [name=password]').value, "");
}
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch();
  fx.always("GET", "/api/farm/auth/me", empty(401))
    .always("GET", "/api/insurance/auth/me", () => json(200, WORKER))
    .always("GET", "/api/insurance/auth/csrf", () => json(200, CSRF))
    .always("GET", "/api/insurance/contracts", () => json(200, [CONTRACT]))
    .always("GET", "/api/insurance/platform/link", () => json(200, LINKED))
    .always("GET", "/api/insurance/claims", () => json(200, []))
    .always("GET", "/api/insurance/products", () => json(200, [PRODUCT]))
    .always("GET", `/api/insurance/products/${PRODUCT.id}`, () => json(200, DETAIL));
});
afterEach(async () => {
  if (root) { await act(async () => root.unmount()); root = null; container.remove(); }
});

for (const path of ["/api/insurance/contracts", "/api/insurance/platform/link"]) {
  test(`MY의 ${path} 만료는 버튼 클릭 없이 로그인 화면으로 이동하고 재로그인 가능`, async () => {
    await mount(); fx.on("GET", path, empty(401));
    await press(".bottom-nav button", "MY"); loginVisible();
    const loginId = $('.insurance-server-login [name=loginId]'), password = $('.insurance-server-login [name=password]');
    setInput(loginId, "worker"); setInput(password, "sample-password");
    fx.on("POST", "/api/insurance/auth/login", empty(204));
    await act(async () => $(".insurance-server-login form").requestSubmit()); await settle();
    assert.equal($(".insurance-server-login"), null);
    assert.ok($(".insurance-home"));
    await press(".bottom-nav button", "MY"); assert.ok($(".insurance-contract-list"));
  });
  test(`${path}의 401 오류 본문이 멈춰도 즉시 로그인 화면으로 이동`, async () => {
    await mount(); fx.on("GET", path, call => stalledBody(call.signal, 401));
    await press(".bottom-nav button", "MY"); loginVisible();
  });
}
for (const status of [403, 503]) {
  test(`계약 조회 ${status}는 세션 만료로 단정하지 않고 기존 오류·재조회 유지`, async () => {
    await mount(); fx.on("GET", "/api/insurance/contracts", empty(status));
    await press(".bottom-nav button", "MY");
    assert.equal($(".insurance-server-login"), null);
    assert.ok($(".insurance-contract-list [role=alert]"));
    assert.match(container.textContent, new RegExp(`${WORKER.name}님`));
  });
}
test("홈 계약 건수에서 만료가 확인돼도 로그인 화면으로 이동", async () => {
  await mount(); await press(".bottom-nav button", "MY");
  fx.on("GET", "/api/insurance/contracts", empty(401));
  await press(".bottom-nav button", "홈"); loginVisible();
});
test("MY 계약·연동 동시 만료에도 로그인 화면으로 한 번 전환하고 조회 반복 없음", async () => {
  await mount(); fx.on("GET", "/api/insurance/contracts", empty(401)).on("GET", "/api/insurance/platform/link", empty(401));
  await press(".bottom-nav button", "MY"); loginVisible();
  const count = fx.calls.length; await settle(); assert.equal(fx.calls.length, count);
});
test("도농 화면으로 이동한 뒤 늦게 도착한 이전 보험 401은 새 화면·인증을 바꾸지 않음", async () => {
  await mount(); const reply = deferred(); reply.promise.ignoreAbort = true;
  fx.on("GET", "/api/insurance/contracts", reply.promise); await press(".bottom-nav button", "MY");
  await press(".studio-links button", agriworkName);
  const input = $('[name=loginId]'); setInput(input, "입력 중인 도농 아이디");
  reply.resolve(empty(401)); await settle();
  assert.equal($('[name=loginId]').value, "입력 중인 도농 아이디");
  await press(".studio-links button", "WON데이 보험"); await press(".bottom-nav button", "MY");
  assert.equal($(".insurance-server-login"), null); assert.ok($(".insurance-contract-list"));
});
