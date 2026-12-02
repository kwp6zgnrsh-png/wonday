import assert from "node:assert/strict";
import { after, test } from "node:test";
import { byText, click, empty, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");

test("보험 홈에서 전체화면 보장 설명안을 열고 기준표·보험료 예시를 스크롤해 확인한다", async () => {
  localStorage.clear(); sessionStorage.clear();
  const fx = installFetch();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", empty(401));
  fx.always("GET", "/api/insurance/claims", json(200, []));
  const container = document.createElement("div"); document.body.append(container);
  const root = createRoot(container);
  const press = async button => { assert.ok(button); await React.act(async () => { click(button); await flush(10); }); };
  try {
    await React.act(async () => { root.render(React.createElement(App)); await flush(10); });
    await press(byText(container, ".studio-links button", "WON데이 보험"));
    const trigger = byText(container, "button.home-claim-guide", "작업 전 취소, 어떻게 보상받나요?");
    trigger.focus();
    await press(trigger.querySelector(".home-claim-guide-title"));
    let viewer = container.querySelector('.coverage-guide-viewer[role="dialog"]');
    assert.ok(viewer);
    assert.equal(viewer.parentElement, container.querySelector(".phone"));
    assert.equal(container.querySelector(".modal-shade"), null);
    assert.ok(viewer.querySelector('.consent-document-scroll[tabindex="0"]'));
    assert.equal(document.activeElement, viewer);
    assert.equal(container.querySelector(".phone > .screen").inert, true);
    const text = viewer.textContent;
    for (const value of ["농작업 기상취소 보장 가입 설명안", "42,690원", "85,380원", "128,070원", "두 보험금을 합산하지 않습니다", "판정을 보류합니다", "약 9.5%", "50% 가정", "가입 전 확인할 내용", "확정한 판매 요율이 아닙니다"]) assert.ok(text.includes(value), value);
    const table = caption => [...viewer.querySelectorAll("table")].find(element => element.caption.textContent === caption);
    const r1 = table("R1 작업군별 지급 기준");
    assert.equal(r1.tBodies[0].rows.length, 6);
    assert.match(r1.tBodies[0].rows[0].textContent, /61\.1점 이상 66\.4점 미만/);
    assert.match(r1.tBodies[0].rows[0].textContent, /73\.0점 이상/);
    assert.match(table("R2 지급 기준").tBodies[0].rows[2].textContent, /93\.3점 이상 98\.7점 미만60%85,380원/);
    const three = table("3개월 계약 보험료 예시");
    const six = table("6개월 계약 보험료 예시");
    assert.equal(three.tBodies[0].rows.length, 12);
    assert.equal(six.tBodies[0].rows.length, 12);
    assert.match(three.tBodies[0].rows[6].textContent, /90,000원81,000원/);
    assert.match(six.tBodies[0].rows[3].textContent, /97,000원88,000원/);
    assert.match(table("1년 계약 보험료 예시").textContent, /99,000원90,000원/);
    await press(viewer.querySelector('[aria-label="문서 확대"]'));
    assert.equal(viewer.querySelector("output").textContent, "110%");
    assert.equal(viewer.querySelector(".coverage-guide-paper").style.fontSize, "15.4px");
    await React.act(async () => { viewer.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true })); await flush(); });
    assert.equal(container.querySelector(".coverage-guide-viewer"), null);
    assert.equal(document.activeElement, trigger);
    assert.equal(Boolean(container.querySelector(".phone > .screen").inert), false);
    await press(trigger);
    viewer = container.querySelector(".coverage-guide-viewer");
    assert.equal(viewer.querySelector("output").textContent, "100%");
    await press(byText(viewer, "footer button", "확인하고 돌아가기"));
    assert.equal(container.querySelector(".coverage-guide-viewer"), null);
    assert.equal(fx.calls.filter(call => call.method !== "GET").length, 0);
  } finally {
    await React.act(async () => root.unmount()); container.remove();
  }
});
