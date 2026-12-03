import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: ServerClaims } = await vite.ssrLoadModule("/src/domains/insurance/components/ServerClaims.tsx");
const { useInsuranceAuth } = await vite.ssrLoadModule("/src/domains/insurance/hooks/useInsuranceAuth.ts");
const ME = "/api/insurance/auth/me", CLAIMS = "/api/insurance/claims";
const A = { ...WORKER, id: 1001, name: "회원 A" }, B = { ...WORKER, id: 2002, name: "회원 B" };
const claim = { id: 701, productName: "회원 A의 보장", status: "REJECTED", updatedAt: "2026-12-01T01:00:00Z" };
let fx, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(10); }); };
function Harness() {
  const auth = useInsuranceAuth();
  return h(React.Fragment, null,
    h("output", { "data-session": true }, `${auth.status}:${auth.member?.id ?? ""}`),
    h("button", { onClick: () => { void auth.logout(); } }, "앱 로그아웃"),
    h(ServerClaims, { auth, selectedId: 701 }));
}
async function mount() {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(Harness))); await settle();
}
async function press(text) {
  const button = byText(container, "button", text); assert.ok(button, `${text} 버튼`);
  await act(async () => click(button)); await settle();
}
async function draft() {
  await press("재검토 요청");
  await act(async () => setInput($("textarea"), "회원 A의 작성 중인 재검토 문구")); await settle();
  await press("필요 서류 등록");
  const input = $('input[type=file]');
  Object.defineProperty(input, "files", { configurable: true, value: [new window.File(["evidence"], "회원A-증빙.pdf", { type: "application/pdf" })] });
  await act(async () => input.dispatchEvent(new window.Event("change", { bubbles: true }))); await settle();
  assert.match(container.textContent, /회원A-증빙.pdf/); assert.match($("textarea").value, /회원 A의 작성/);
}
function cleared() {
  assert.equal($('[aria-label="재검토 요청"]'), null);
  assert.equal($('input[type=file]'), null); assert.equal($("textarea"), null);
  for (const text of ["회원 A의 보장", "회원 A의 반려 근거", "회원A-증빙.pdf", "접수 #701"])
    assert.ok(!container.textContent.includes(text), text);
}
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch();
  fx.always("GET", ME, () => json(200, A))
    .always("GET", CLAIMS, () => json(200, [claim]))
    .always("GET", CLAIMS + "/701", () => json(200, { rejectionReason: "회원 A의 반려 근거" }));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } });

for (const status of [401, 403]) {
  test(`재검토 작성 중 목록 ${status}은 앱 인증·자료·문구·첨부를 제거하고 B 로그인 후 복원하지 않음`, async () => {
    await mount(); await draft(); fx.on("GET", CLAIMS, empty(status)); await press("새로고침");
    cleared(); assert.equal($("[data-session]").textContent, "anonymous:"); assert.ok($('[name=password]'));
    fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/login", empty(204))
      .on("GET", ME, json(200, B)).on("GET", CLAIMS, json(200, [{ ...claim, productName: "회원 B의 보장" }]))
      .on("GET", CLAIMS + "/701", json(200, { rejectionReason: "회원 B의 근거" }));
    setInput($('[name=loginId]'), "member-b"); setInput($('[name=password]'), "member-b-password");
    await act(async () => $("form").requestSubmit()); await settle();
    assert.equal($("[data-session]").textContent, "authenticated:2002");
    assert.match(container.textContent, /회원 B의 보장/); assert.equal($('[aria-label="재검토 요청"]'), null);
    await press("재검토 요청"); assert.equal($("textarea").value, "");
    assert.ok(!container.textContent.includes("회원A-증빙.pdf")); assert.ok(!container.textContent.includes("회원 A의 반려 근거"));
    assert.equal(localStorage.length, 0); assert.equal(sessionStorage.length, 0);
  });
  test(`반려 상세 ${status}도 앱의 인증을 종료하고 예전 상세·입력을 제거`, async () => {
    await mount(); await draft(); fx.on("GET", CLAIMS + "/701", empty(status)); await press("새로고침");
    cleared(); assert.equal($("[data-session]").textContent, "anonymous:");
  });
}

test("세션 재확인 응답을 기다리는 동안 즉시 정보를 숨기고 401 뒤에도 다시 표시하지 않음", async () => {
  await mount(); await draft(); const reply = deferred(); fx.on("GET", ME, reply.promise);
  await press("새로고침"); cleared(); assert.equal($("[data-session]").textContent, "checking:");
  reply.resolve(empty(401)); await settle(); cleared(); assert.ok($('[name=password]'));
});

test("탭 복귀에서 회원 ID가 B로 바뀌면 A의 재검토·첨부를 폐기하고 B 목록만 조회", async () => {
  await mount(); await draft(); fx.on("GET", ME, json(200, B)).on("GET", CLAIMS, json(200, []));
  await act(async () => window.dispatchEvent(new window.Event("focus"))); await settle();
  cleared(); assert.equal($("[data-session]").textContent, "authenticated:2002"); assert.match(container.textContent, /접수된 청구가 없어요/);
});

test("앱 로그아웃은 열려 있는 재검토 영역과 첨부도 제거", async () => {
  await mount(); await draft(); fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF))
    .on("POST", "/api/insurance/auth/logout", empty(204)); await press("앱 로그아웃");
  cleared(); assert.equal($("[data-session]").textContent, "anonymous:");
});

test("A의 늦은 반려 상세 응답은 B의 목록이나 인증 상태를 되돌리지 않음", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", CLAIMS + "/701", reply.promise);
  await mount(); fx.on("GET", ME, json(200, B)).on("GET", CLAIMS, json(200, [])); await press("새로고침");
  reply.resolve(json(200, { rejectionReason: "회원 A의 반려 근거" })); await settle();
  cleared(); assert.equal($("[data-session]").textContent, "authenticated:2002");
  assert.ok(fx.calls.find(c => c.url === CLAIMS + "/701").signal.aborted);
});
