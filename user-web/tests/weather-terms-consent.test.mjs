import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { after, afterEach, test } from "node:test";
import { click, installDom, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: Terms } = await vite.ssrLoadModule("/src/domains/insurance/components/WeatherTermsConsent.tsx");
const { weatherTermsPages } = await vite.ssrLoadModule("/src/domains/insurance/model/weatherTermsPages.ts");
const { default: Viewer } = await vite.ssrLoadModule("/src/domains/insurance/components/InsuranceTermsViewer.tsx");
let root, container;
afterEach(async () => { if (root) await act(async () => root.unmount()); container?.remove(); });

test("상단 클릭은 안내만 표시하며 모든 페이지에 개별 동의한 뒤에만 완료된다", async () => {
  let accepted = false;
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(Terms, { serverTerms: "서버 약관 <script>unsafe()</script>\n제1장 보장 내용\n보장 안내\n제2장 지급 기준\n지급 안내", onAccepted: value => { accepted = value; } })));
  const summary = () => container.querySelector('[name="termsAccepted"]');
  assert.equal(summary().checked, false);
  assert.ok(container.textContent.includes("서버 약관 <script>unsafe()</script>"));
  assert.equal(container.querySelector("script"), null);
  await act(async () => click(summary()));
  assert.equal(summary().checked, false);
  assert.ok(container.querySelector('[role="status"]').textContent.includes("각 항목에 동의"));
  await act(async () => click(container.querySelector(".privacy-consent-pager button:last-child")));
  assert.match(container.querySelector('.privacy-consent-pager span').textContent, /1 \/ 3/);
  assert.ok(container.querySelector('[role="alert"]'));
  let pages = 0;
  do {
    assert.equal(container.querySelectorAll(".privacy-consent-sections article").length, 1);
    await act(async () => click(container.querySelector(".weather-terms-item input")));
    pages++;
    const next = container.querySelector(".privacy-consent-pager button:last-child");
    if (next.disabled) break;
    assert.equal(accepted, false);
    await act(async () => click(next));
  } while (pages < 20);
  assert.equal(pages, 3);
  assert.equal(accepted, true); assert.equal(summary().checked, true);
  await act(async () => click(container.querySelector(".privacy-consent-pager button:first-child")));
  assert.equal(container.querySelector(".weather-terms-item input").checked, true);
  await act(async () => click(container.querySelector(".weather-terms-item input")));
  assert.equal(accepted, false); assert.equal(summary().checked, false);
});

test("긴 서버 약관도 내용을 누락하지 않고 페이지로 분리한다", () => {
  const terms = "제1장 보장 내용\n" + "모든 약관 본문을 유지합니다. ".repeat(500);
  const pages = weatherTermsPages(terms);
  assert.ok(pages.length > 1);
  assert.equal(pages.map(page => page.text).join(""), terms);
  assert.ok(pages.every(page => page.text.length <= 1800));
});

test("고객 약관은 내부 용어 없이 핵심 안내부터 7개 장별 페이지로 표시한다", () => {
  const sections = JSON.parse(readFileSync(new URL("../src/domains/insurance/model/weatherTermsSections.json", import.meta.url), "utf8"));
  const terms = sections.map(section => section.title + "\n" + section.html
    .replace(/<\/(?:p|li|tr|h[1-6])>/gi, "\n").replace(/<[^>]+>/g, " ")
    .replace(/&nbsp;/g, " ").replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">")).join("\n\n");
  const pages = weatherTermsPages(terms);
  assert.equal(pages[0].title, "먼저 읽는 핵심 안내");
  assert.equal(pages.length, sections.length);
  assert.equal(pages.length, 7);
  assert.ok(!pages.some(page => page.title.includes("문서 안내") || page.html.includes("문서의 지위")));
  assert.ok(pages.some(page => page.title === "제2장 보험금의 지급"));
  assert.ok(pages.some(page => page.html.includes("139,000원")));
  assert.ok(pages.some(page => page.html.includes("23,906,400원")));
  assert.ok(pages.some(page => page.html.includes("주말")));
  assert.ok(pages.some(page => page.html.includes("1년")));
  assert.ok(!sections.some(page => /보험기간.{0,12}(?:90일|3개월)/.test(page.html)));
  assert.ok(!sections.some(page => /별표|Step\s*\d|프로젝트|초안|ECOD|manifest|확정 필요|팀 협의/i.test(page.title + page.html)));
  assert.ok(pages[2].html.includes("61.1 이상~66.4 미만") && pages[2].html.includes("98.7 이상~100"));
});

test("개정 전 서버 약관은 새 본문으로 대체하거나 내부 표현을 임의로 숨기지 않는다", () => {
  const old = JSON.parse(readFileSync(new URL("../../insurance-api/docs/annual-project-product.json", import.meta.url), "utf8")).termsText;
  const pages = weatherTermsPages(old);
  assert.equal(pages.map(page => page.text ?? "").join(""), old);
  assert.ok(pages.some(page => page.text?.includes("프로젝트 확정 기준")));
});

test("상품 상세에서도 하나의 약관 페이지만 보이며 좌우 버튼으로 이동한다", async () => {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(Viewer, { terms: "제1장 보장\n첫 페이지 내용\n제2장 지급\n둘째 페이지 내용" })));
  assert.ok(container.textContent.includes("첫 페이지 내용"));
  assert.ok(!container.textContent.includes("둘째 페이지 내용"));
  await act(async () => click(container.querySelector(".privacy-consent-pager button:last-child")));
  assert.ok(container.textContent.includes("첫 페이지 내용"));
  assert.ok(!container.textContent.includes("둘째 페이지 내용"));
  assert.ok(container.querySelector('[role="alert"]'));
  const checkbox = () => container.querySelector('.weather-terms-item input[type="checkbox"]');
  assert.equal(checkbox().checked, false);
  await act(async () => click(checkbox()));
  assert.equal(checkbox().checked, true);
  await act(async () => click(container.querySelector(".privacy-consent-pager button:last-child")));
  assert.ok(container.textContent.includes("둘째 페이지 내용"));
  assert.ok(!container.textContent.includes("첫 페이지 내용"));
  assert.equal(checkbox().checked, false);
  await act(async () => click(container.querySelector(".privacy-consent-pager button:first-child")));
  assert.ok(container.textContent.includes("첫 페이지 내용"));
  assert.equal(checkbox().checked, true);
});
