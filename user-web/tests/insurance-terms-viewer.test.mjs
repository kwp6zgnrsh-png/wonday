import fs from "node:fs";
import ts from "typescript";
import assert from "node:assert/strict";
import { test } from "node:test";
import { JSDOM } from "jsdom";

// Load the component without starting a Vite server; keep the real terms parser.
const encode = source => "data:text/javascript;base64," + Buffer.from(source).toString("base64");
const options = { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022, jsx: ts.JsxEmit.ReactJSX };
const modelDir = new URL("../src/domains/insurance/model/", import.meta.url);
let model = fs.readFileSync(new URL("weatherTermsPages.ts", modelDir), "utf8");
for (const [name, file] of [["sections", "weatherTermsSections.json"], ["initialSections", "weatherTermsInitialSections.json"]]) {
  model = model.replace(new RegExp('import ' + name + ' from "[^";]+";'), "const " + name + " = " + fs.readFileSync(new URL(file, modelDir), "utf8") + ";");
}
let viewer = ts.transpileModule(fs.readFileSync(new URL("../src/domains/insurance/components/InsuranceTermsViewer.tsx", import.meta.url), "utf8"), { compilerOptions: options }).outputText;
for (const module of ["react", "react-dom", "react/jsx-runtime"]) viewer = viewer.replaceAll(JSON.stringify(module), JSON.stringify(import.meta.resolve(module)));
viewer = viewer.replace('"../model/weatherTermsPages"', JSON.stringify(encode(ts.transpileModule(model, { compilerOptions: options }).outputText)));

test("약관을 휴대폰 전체 화면으로 열고 닫기·확대·동의·해제를 처리한다", async () => {
  const dom = new JSDOM('<main class="phone"><div id="root"></div></main>', { url: "http://localhost/" });
  const names = ["window", "document", "HTMLElement", "Element", "Event", "MouseEvent", "KeyboardEvent"];
  const previous = Object.fromEntries(names.map(name => [name, globalThis[name]]));
  for (const name of names) globalThis[name] = dom.window[name];
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  const React = await import("react");
  const { createRoot } = await import("react-dom/client");
  const { default: Viewer } = await import(encode(viewer));
  const changes = [];
  const root = createRoot(document.getElementById("root"));
  try {
    await React.act(async () => root.render(React.createElement(Viewer, { terms: "제1장 안내\n  본문\n제2장 보장\n  전체 약관\n  보험계약자  회사와 계약을 체결한 사람", name: "termsAccepted", onAccepted: value => changes.push(value) })));
    const checkbox = document.querySelector("input");
    assert.equal(document.querySelector('[role="dialog"]'), null);
    await React.act(async () => checkbox.click());
    const dialog = document.querySelector('[role="dialog"]');
    assert.equal(dialog.parentElement, document.querySelector(".phone"));
    assert.equal(dialog.getAttribute("aria-modal"), "true");
    assert.equal(document.getElementById("root").contains(dialog), false);
    assert.equal(document.getElementById("root").inert, true);
    assert.equal(dialog.querySelectorAll("article").length, 2);
    assert.deepEqual(changes, []);
    assert.equal(dialog.querySelector(".terms-definition strong").textContent, "보험계약자");
    assert.equal(dialog.querySelector(".terms-definition span").textContent, "회사와 계약을 체결한 사람");
    for (const paragraph of dialog.querySelectorAll(".terms-plain-content p")) assert.equal(paragraph.textContent.trimStart(), paragraph.textContent);
    await React.act(async () => dialog.querySelector('[aria-label="약관 확대"]').click());
    assert.equal(dialog.querySelector("output").textContent, "110%");
    await React.act(async () => dialog.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true })));
    assert.equal(document.querySelector('[role="dialog"]'), null);
    assert.equal(checkbox.checked, false);
    assert.equal(!!document.getElementById("root").inert, false);
    await React.act(async () => checkbox.click());
    await React.act(async () => document.querySelector(".weather-terms-confirm").click());
    assert.equal(checkbox.checked, true);
    assert.deepEqual(changes, [true]);
    assert.equal(document.querySelector('[role="dialog"]'), null);
    await React.act(async () => checkbox.click());
    assert.deepEqual(changes, [true, false]);
  } finally {
    await React.act(async () => root.unmount());
    dom.window.close();
    for (const name of names) globalThis[name] = previous[name];
  }
});