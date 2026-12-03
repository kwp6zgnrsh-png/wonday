import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { after, afterEach, test } from "node:test";
import { click, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: Consent } = await vite.ssrLoadModule("/src/domains/insurance/components/PlatformPrivacyConsent.tsx");
const { default: Summary } = await vite.ssrLoadModule("/src/domains/insurance/components/InsuranceConsentDraftSummary.tsx");
const { platformDraftVersion, readPlatformDraft } = await vite.ssrLoadModule("/src/domains/insurance/model/platformConsentDraft.ts");
let root, box;
async function mount(component) {
  box = document.createElement("form"); document.body.append(box); root = createRoot(box);
  await act(async () => root.render(component));
}
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; box.remove(); } });

test("개정 본문과 실제 숨김 입력은 새 v3 문서 버전을 사용한다", async () => {
  assert.equal(platformDraftVersion, "farm-platform-v3-draft");
  const sections = JSON.parse(readFileSync(new URL("../src/domains/insurance/model/platformConsentSections.json", import.meta.url), "utf8"));
  assert.ok(sections.some(section => section.html.includes(platformDraftVersion)));
  assert.ok(!sections.some(section => section.html.includes("farm-platform-v2-draft")));
  await mount(h(Consent));
  assert.equal(JSON.parse(box.querySelector('[name="platformConsentDraft"]').value).version, platformDraftVersion);
});

test("이전 v2 확인값을 새 가입 동의로 제출할 수 없다", () => {
  const form = document.createElement("form");
  const input = document.createElement("input"); input.name = "platformConsentDraft"; form.append(input);
  const items = { "1-0": true, "2-0": true, "3-0": true };
  input.value = JSON.stringify({ version: "farm-platform-v2-draft", enabled: true, items });
  assert.throws(() => readPlatformDraft(form, false), /필수 확인/);
  input.value = JSON.stringify({ version: platformDraftVersion, enabled: true, items });
  assert.equal(readPlatformDraft(form, false).version, platformDraftVersion);
});

test("기존 v2 조회 기록을 v3로 바꾸어 표시하지 않는다", async () => {
  const fx = installFetch();
  fx.on("GET", "/api/insurance/member/consent-draft", json(200, { version: "farm-platform-v2-draft", enabled: true, items: { "1-0": true } }));
  await mount(h(Summary));
  await act(async () => { click(box.querySelector("button")); await flush(10); });
  assert.match(box.textContent, /farm-platform-v2-draft/);
  assert.ok(!box.textContent.includes("farm-platform-v3-draft"));
});
