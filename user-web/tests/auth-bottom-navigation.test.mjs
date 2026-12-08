import assert from "node:assert/strict";
import { after, afterEach, test } from "node:test";
import { byText, click, empty, flush, installDom, installFetch, installTimers, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
let root, container, timers;
afterEach(async () => { if (root) await act(async () => root.unmount()); container?.remove(); timers?.restore(); });

test("도농·보험 로그인과 회원가입에서 하단 메뉴를 렌더링하지 않는다", async () => {
  localStorage.clear(); sessionStorage.clear(); timers = installTimers();
  const fx = installFetch();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", empty(401));
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => { root.render(h(App)); await flush(10); });
  const farm = byText(container, ".studio-links button", "도농인력중개플랫폼");
  assert.ok(farm);
  await act(async () => { click(farm); await flush(10); });
  assert.ok(container.querySelector(".farm-server-login"));
  assert.equal(container.querySelector(".bottom-nav"), null);
  assert.ok(!container.textContent.includes("로그인한 계정의 이용 유형에 맞는 화면으로 이동해요."));
  await act(async () => { click(byText(container, "button", "처음이신가요? 회원가입")); await flush(10); });
  assert.ok(container.querySelector(".farm-signup"));
  assert.equal(container.querySelector(".bottom-nav"), null);
  await act(async () => { click(byText(container, ".studio-links button", "WON데이 보험")); await flush(10); });
  await act(async () => { click(byText(container, ".bottom-nav button", "MY")); await flush(10); });
  assert.ok(container.querySelector(".insurance-server-login"));
  assert.equal(container.querySelector(".bottom-nav"), null);
  await act(async () => { click(byText(container, "button", "처음이신가요? 회원가입")); await flush(10); });
  assert.ok(container.querySelector(".insurance-server-signup"));
  assert.equal(container.querySelector(".bottom-nav"), null);
});
