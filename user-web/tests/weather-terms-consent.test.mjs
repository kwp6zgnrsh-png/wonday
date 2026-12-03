import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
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
const initialSections = JSON.parse(readFileSync(new URL("../src/domains/insurance/model/weatherTermsInitialSections.json", import.meta.url), "utf8"));
const initialTerms = initialSections.map(section => section.title + "\n" + section.html
  .replace(/<\/(?:p|li|tr|h[1-6])>/gi, "\n").replace(/<[^>]+>/g, " ")
  .replace(/&nbsp;/g, " ").replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">")).join("\n\n");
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
  const terms = JSON.parse(readFileSync(new URL("../../insurance-api/docs/annual-customer-terms.json", import.meta.url), "utf8")).termsText;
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

test("현재 판매 약관 원문을 보존한 채 7개 서식 페이지를 제공한다", () => {
  assert.equal(createHash("sha256").update(initialTerms).digest("hex"), "012833bac2d57612eee91edd510e07fac631863c42e40a9aca7cf84014c37edb");
  const pages = weatherTermsPages(initialTerms);
  assert.equal(pages.length, 7);
  const text = pages.map(page => page.title + " " + page.html.replace(/<[^>]+>/g, " ")).join(" ");
  assert.equal(text.replace(/\s+/g, " ").trim(), initialTerms.replace(/\s+/g, " ").trim());
  assert.ok(!text.includes("동등한 대체 자료를 심사"), "현재 판매 본문에 없는 개정 조항을 삽입하지 않음");
});

test("지급 경계가 달라진 서버 약관은 기존 표로 바꾸지 않는다", () => {
  const changed = initialTerms.replaceAll("73.0", "74.0");
  const pages = weatherTermsPages(changed);
  assert.equal(pages.map(page => page.text).join(""), changed);
  assert.ok(pages.every(page => !page.html));
});

test("최초 판매 약관의 지급 행 사이 줄바꿈 하나만 달라도 원문을 보존한다", () => {
  const changed = initialTerms.replace(/(0원[ \t]*)\n(?=[ \t]*1단계)/, "$1 ");
  assert.equal(changed.length, initialTerms.length);
  assert.equal([...changed].filter((character, index) => character !== initialTerms[index]).length, 1);
  const pages = weatherTermsPages(changed);
  assert.ok(pages.every(page => !page.html));
  assert.equal(pages.map(page => page.text).join(""), changed);
});

for (const [name, Component, props] of [
  ["상품 상세", Viewer, { terms: initialTerms }],
  ["가입 동의", Terms, { serverTerms: initialTerms, onAccepted: () => {} }],
]) {
  test(`${name}에서 현재 판매 약관의 지급 경계·지급률·보험금을 표로 표시한다`, async () => {
    container = document.createElement("div"); document.body.append(container); root = createRoot(container);
    await act(async () => root.render(h(Component, props)));
    for (let page = 0; page < 2; page++) {
      await act(async () => click(container.querySelector(".weather-terms-item input")));
      await act(async () => click(container.querySelector(".privacy-consent-pager button:last-child")));
    }
    assert.equal(container.querySelector("h4").textContent, "제2장 보험금의 지급");
    const table = container.querySelector(".weather-terms-table-wrap table");
    assert.ok(table, "지급 기준을 실제 HTML table로 표시");
    assert.deepEqual([...table.querySelectorAll("th")].map(cell => cell.textContent), ["단계", "R1", "R2", "지급률", "일별 보험금"]);
    assert.deepEqual([...table.querySelectorAll("tbody tr")].map(row => [...row.cells].map(cell => cell.textContent)), [
      ["기준 미달", "61.1 미만", "88.0 미만", "0%", "0원"],
      ["1단계", "61.1 이상~66.4 미만", "88.0 이상~93.3 미만", "20%", "28,460원"],
      ["2단계", "66.4 이상~73.0 미만", "93.3 이상~98.7 미만", "40%", "56,920원"],
      ["3단계", "73.0 이상~100", "98.7 이상~100", "70%", "99,610원"],
    ]);
    assert.equal(table.parentElement.getAttribute("role"), "region");
    assert.equal(table.parentElement.tabIndex, 0);
    assert.match(table.parentElement.getAttribute("aria-label"), /좌우로 스크롤/);
  });
}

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
