// App.tsx 전체를 jsdom에서 렌더링해 근로자 홈·일자리의 실제 공고 API 연결만 확인한다.
// 모든 fetch는 모의 함수이며 실제 농업·보험·날씨 서버로 나가지 않는다(공고·인증 외 경로는 599로 응답하고 기록만 한다).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, WORKER, byText, click, flush, installDom, installFetch, installTimers, json, viteServer } from "./farm-login-support.mjs";
import { DETAIL_URL, LIST_URL, ME_URL, detail, jobCalls, page, posting, range } from "./farm-job-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/agriworkBrand.ts");

// 기존 브라우저 시연 공고 제목(App.tsx의 초기 모의 공고). 실제 조회 모드에서 대체 표시되면 안 된다.
const LOCAL_TITLES = ["햇살 아래, 사과 수확 함께해요", "싱그러운 딸기 농장의 하루", "우리 밭에 새싹을 심는 일"];
const FAVORITES_KEY = "wonday-server-farm-favorites-v1";

let fx, clock, root, container, member;
const settle = async (n = 12) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
async function openFarm() { await press(byText(container, ".studio-links button", agriworkName)); }
const nav = text => press(byText(container, ".bottom-nav button", text));
const text = () => container.textContent;
const nonAuthWrites = () => fx.calls.filter(c => c.method !== "GET").map(c => c.method + " " + c.url);

beforeEach(() => {
  localStorage.clear(); fx = installFetch(); clock = installTimers(); member = WORKER;
  fx.always("GET", ME_URL, () => json(200, member));
});
afterEach(async () => { if (root) await unmount(); clock.restore(); });

describe("근로자 홈·일자리에 실제 공고 전달", () => {
  test("근로자 홈: GET 목록 1회, 서버 공고 제목·'상세에서 확인' 표시, 기존 시연 공고로 대체하지 않음, 쓰기·CSRF 없음", async () => {
    fx.on("GET", LIST_URL(), json(200, page([posting(1), posting(2, { title: "[가상] 두 번째" })])));
    await mount(); await openFarm();
    assert.deepEqual(jobCalls(fx).map(c => c.url), [LIST_URL()]);
    assert.ok(text().includes("[가상] 공고 1") && text().includes("[가상] 두 번째"));
    for (const title of LOCAL_TITLES) assert.ok(!text().includes(title), "시연 공고 미표시: " + title);
    assert.match(container.querySelector(".farm-home-results").textContent, /조회한 모집 공고 2건/);
    assert.match(text(), /현재 조회한 공고 기준으로 표시해요/);
    assert.ok([...container.querySelectorAll(".farm-home-job-facts")].some(f => f.textContent.includes("상세에서 확인")));
    assert.deepEqual(nonAuthWrites(), []);
    assert.ok(!fx.calls.some(c => c.url.includes("/csrf")));
  });

  test("목록 서버 오류 → 오류·'다시 조회' 안내, 시연 공고로 대체하지 않음", async () => {
    fx.on("GET", LIST_URL(), json(500, {}));
    await mount(); await openFarm();
    assert.ok(byText(container, "[role=alert] button", "다시 조회"));
    for (const title of LOCAL_TITLES) assert.ok(!text().includes(title), title);
    assert.ok(!container.querySelector(".farm-home-job-item"));
  });

  test("빈 목록 → 서버 0건 표시, 시연 공고 대체 없음", async () => {
    fx.on("GET", LIST_URL(), json(200, page([])));
    await mount(); await openFarm();
    assert.match(container.querySelector(".farm-home-results").textContent, /조회한 모집 공고 0건/);
    for (const title of LOCAL_TITLES) assert.ok(!text().includes(title), title);
  });

  test("일자리 탭: 같은 조회 결과, '조회한 공고 N건', 검색 메뉴 비활성·준비 안내", async () => {
    fx.on("GET", LIST_URL(), json(200, page([posting(1)])));
    await mount(); await openFarm(); await nav("일자리");
    assert.match(container.querySelector(".farm-list-toolbar").textContent, /조회한 공고 1건/);
    assert.ok([...container.querySelectorAll(".farm-browse-modes button")].every(b => b.disabled));
    assert.match(text(), /상세검색과 맞춤·지역별 검색은 준비 중이에요/);
    assert.equal(jobCalls(fx).length, 1, "탭 이동으로 재요청하지 않음");
  });

  test("다음 페이지: 홈의 '다음 공고 불러오기' → page=1 요청, 결과를 이어서 표시", async () => {
    fx.on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true })))
      .on("GET", LIST_URL(1), json(200, page([posting(21, { title: "[가상] 다음 페이지 공고" })], { page: 1 })));
    await mount(); await openFarm();
    await press(byText(container, ".farm-query-pages button", "다음 공고 불러오기"));
    assert.deepEqual(jobCalls(fx).map(c => c.url), [LIST_URL(0), LIST_URL(1)]);
    assert.ok(text().includes("[가상] 다음 페이지 공고"));
    assert.match(container.querySelector(".farm-home-results").textContent, /조회한 모집 공고 21건/);
  });

  test("고용주에게는 근로자 전용 목록 API를 요청하지 않음", async () => {
    member = EMPLOYER;
    await mount(); await openFarm(); await nav("내 공고");
    assert.deepEqual(jobCalls(fx), []);
  });
});

describe("상세 연결", () => {
  test("카드 클릭 → 상세 API를 새로 요청, 날짜별 일정 표시, 날짜 선택이 모의 근무 내역 저장·지원 완료가 되지 않음", async () => {
    fx.on("GET", LIST_URL(), json(200, page([posting(1)]))).on("GET", DETAIL_URL(1), json(200, detail(1, { title: "[가상] 상세 제목" })));
    await mount(); await openFarm();
    const worksBefore = localStorage.getItem("onday-works-v2");
    await press(container.querySelector(".farm-home-job-row"));
    assert.deepEqual(jobCalls(fx).map(c => c.url), [LIST_URL(), DETAIL_URL(1)]);
    assert.ok(text().includes("[가상] 상세 제목"), "목록 객체가 아닌 상세 응답 표시");
    const rows = [...container.querySelectorAll(".farm-server-date")];
    assert.equal(rows.length, 2);
    await press(rows[0]);
    assert.match(text(), /1개 날짜 선택/);
    assert.match(text(), /온라인 지원은 준비 중이에요/);
    assert.ok(!/지원 완료|지원했어요|접수 완료/.test(text()));
    assert.equal(localStorage.getItem("onday-works-v2"), worksBefore, "모의 applyToJob 저장 없음");
    assert.deepEqual(nonAuthWrites(), []);
  });
});

describe("실제 공고 찜", () => {
  test("회원별 키에 저장, 기존 시연 공고 찜(onday-farm-favorites)·다른 회원 찜과 섞지 않음", async () => {
    localStorage.setItem("onday-farm-favorites", JSON.stringify([1, 2]));
    localStorage.setItem(FAVORITES_KEY, JSON.stringify({ 1002: [2] }));
    fx.on("GET", LIST_URL(), json(200, page([posting(1), posting(2)])));
    await mount(); await openFarm();
    const favs = () => [...container.querySelectorAll(".farm-home-job-item .farm-list-favorite")];
    assert.deepEqual(favs().map(b => b.getAttribute("aria-pressed")), ["false", "false"], "기존 키·다른 회원 찜 미적용");
    await press(favs()[0]);
    assert.deepEqual(JSON.parse(localStorage.getItem(FAVORITES_KEY)), { 1001: [1], 1002: [2] });
    assert.equal(localStorage.getItem("onday-farm-favorites"), JSON.stringify([1, 2]), "기존 시연 찜 저장소 변경 없음");
    assert.deepEqual(favs().map(b => b.getAttribute("aria-pressed")), ["true", "false"]);
  });

  test("다른 근로자로 재접속하면 앞 회원의 찜을 표시하지 않음", async () => {
    localStorage.setItem(FAVORITES_KEY, JSON.stringify({ 1001: [1] }));
    member = { ...WORKER, id: 1002, name: "가상 근로자 B" };
    fx.on("GET", LIST_URL(), json(200, page([posting(1)])));
    await mount(); await openFarm();
    assert.equal(container.querySelector(".farm-home-job-item .farm-list-favorite").getAttribute("aria-pressed"), "false");
  });
});
