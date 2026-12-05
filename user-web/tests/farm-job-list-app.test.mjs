// App.tsx 전체를 jsdom에서 렌더링해 근로자 홈·일자리의 실제 공고 API 연결만 확인한다.
// 모든 fetch는 모의 함수이며 실제 농업·보험·날씨 서버로 나가지 않는다(공고·인증 외 경로는 599로 응답하고 기록만 한다).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, WORKER, byText, click, flush, installDom, installFetch, installTimers, json, viteServer } from "./farm-login-support.mjs";
import { DETAIL_URL, LIST_URL, ME_URL, detail, jobCalls, page, posting, range } from "./farm-job-support.mjs";
import { CSRF } from "./farm-login-support.mjs";
import { APPLY_URL, CSRF_URL, bodyOf, headerOf, postCalls, receiptFor } from "./farm-apply-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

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
  // 갱신(2026-12-03 서버 검색): 일자리 화면은 검색 선택지를 조회한다.
  fx.always("GET", "/api/farm/job-search/options", () => json(200, { crops: [], districts: [] }));
  // 2026-12-01 APP-04: 근로자 홈·MY는 전체 지원 건수(summary)를 조회한다. 모의하지 않으면 599 오류의 '다시 조회' 버튼이
  // 공고 목록 오류 단언과 섞일 수 있어 정상 0건으로 응답한다. 공고 목록 단언(jobCalls)은 /api/farm/job-postings만 센다.
  fx.always("GET", "/api/farm/me/applications/summary", () => json(200, { totalCount: 0 }));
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
    assert.ok(!text().includes("현재 조회한 공고 기준으로 표시해요"));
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

  test("일자리 탭: 같은 조회 결과, '조회한 공고 N건', 서버 검색 안내·메뉴 모두 활성", async () => {
    fx.on("GET", LIST_URL(), json(200, page([posting(1)])));
    await mount(); await openFarm(); await nav("일자리");
    assert.match(container.querySelector(".farm-list-toolbar").textContent, /조회한 공고 1건/);
    // 갱신(2026-12-04 맞춤 일자리 연결): 맞춤 일자리도 열렸다. 맞춤 동작은 farm-preferences-app에서 본다.
    assert.deepEqual([...container.querySelectorAll(".farm-browse-modes button")].map(b => [b.textContent, b.disabled]), [["일자리 상세검색", false], ["맞춤 일자리", false], ["지역별 일자리", false]]);
    assert.doesNotMatch(text(), /서버에서 검색해요\. 맞춤 일자리는 저장한 지역·품목·작업군으로 검색해요/);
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

  // 2026-12-01 farm-employer-jobs 갱신: 고용주 홈·내 공고는 본인 공고 API(GET /api/farm/job-postings/mine)를 조회한다
  // (user-web/docs/farm-employer-jobs-api.md). 이전 기대: /api/farm/job-postings로 시작하는 요청 0건.
  // 바꾼 기대: 근로자 전용 목록·상세 요청은 여전히 0건, 고용주 요청은 /mine GET만 허용. 보호 목적(근로자 API 미호출)은 유지.
  test("고용주에게는 근로자 전용 목록 API를 요청하지 않음", async () => {
    const MINE = "/api/farm/job-postings/mine";
    member = EMPLOYER;
    fx.always("GET", MINE, () => json(200, { jobPostings: [], summary: { postingCount: 0, recruitingPostingCount: 0, applicantCount: 0, pendingCount: 0 }, asOf: "2026-12-01T00:00:00Z" }));
    await mount(); await openFarm(); await nav("내 공고");
    assert.deepEqual(jobCalls(fx).filter(c => c.url !== MINE), [], "근로자 전용 목록·상세 요청 없음");
    assert.ok(jobCalls(fx).length >= 1 && jobCalls(fx).every(c => c.url === MINE && c.init.method === "GET"), "고용주는 본인 공고 GET만");
  });
});

describe("상세 연결", () => {
  // 2026-11-30 APP-02: 조회 전용 시절의 "온라인 지원은 준비 중" 기대를 실제 접수 계약으로 갱신(user-web/docs/farm-apply-api.md).
  // 날짜 선택만으로 접수되지 않음·모의 근무 내역 미저장 단언은 유지하고, 지원 버튼을 눌렀을 때의 POST·결과·목록 재조회를 추가 확인한다.
  test("카드 클릭 → 상세 API 새로 요청, 날짜 선택만으로는 POST·접수 완료 없음, 지원 버튼 → POST 201·접수 결과·목록 재조회·완료 안내, 모의 근무 내역 미저장", async () => {
    fx.on("GET", LIST_URL(), json(200, page([posting(1)]))).on("GET", DETAIL_URL(1), json(200, detail(1, { title: "[가상] 상세 제목" })))
      .always("GET", DETAIL_URL(1), () => json(200, detail(1, { title: "[가상] 상세 제목" })))
      .on("GET", LIST_URL(), json(200, page([posting(1)])))
      .always("GET", CSRF_URL, () => json(200, CSRF))
      .on("POST", APPLY_URL(1), receiptFor(1));
    await mount(); await openFarm();
    const worksBefore = localStorage.getItem("onday-works-v2");
    await press(container.querySelector(".farm-home-job-row"));
    assert.deepEqual(jobCalls(fx).map(c => c.url), [LIST_URL(), DETAIL_URL(1)]);
    assert.ok(text().includes("[가상] 상세 제목"), "목록 객체가 아닌 상세 응답 표시");
    const rows = [...container.querySelectorAll(".farm-server-date")];
    assert.equal(rows.length, 2);
    await press(rows[0]);
    assert.match(text(), /1개 날짜 선택/);
    assert.ok(!/지원 완료|지원했어요|접수 완료/.test(text()));
    assert.deepEqual(nonAuthWrites(), [], "날짜 선택만으로 POST 없음");
    await press(container.querySelector(".farm-server-apply button"));
    assert.deepEqual(nonAuthWrites(), ["POST " + APPLY_URL(1)]);
    assert.deepEqual(bodyOf(postCalls(fx)[0]), { schedules: [{ workScheduleId: 11, termsVersion: 1 }] });
    assert.match(container.querySelector(".farm-application-receipt").textContent, /지원 접수 완료.*지원 번호 9001 · 1회차/s);
    assert.match(container.querySelector(".toast").textContent, /지원 접수를 완료했어요/);
    assert.equal(jobCalls(fx).filter(c => c.url === LIST_URL()).length, 2, "접수 후 목록 재조회");
    assert.equal(jobCalls(fx).filter(c => c.url === DETAIL_URL(1)).length, 2, "접수 후 상세 재조회");
    assert.equal(localStorage.getItem("onday-works-v2"), worksBefore, "모의 applyToJob 저장 없음");
  });

  test("접수 후 목록·상세 재조회가 실패해도 접수 성공 결과 유지, 재확인 200 → '최초 접수 결과를 확인했어요'", async () => {
    fx.on("GET", LIST_URL(), json(200, page([posting(1)]))).on("GET", DETAIL_URL(1), json(200, detail(1)))
      .on("GET", LIST_URL(), json(500, {})).on("GET", DETAIL_URL(1), json(500, {}))
      .always("GET", CSRF_URL, () => json(200, CSRF))
      .on("POST", APPLY_URL(1), receiptFor(1)).on("POST", APPLY_URL(1), receiptFor(1, 200));
    await mount(); await openFarm();
    await press(container.querySelector(".farm-home-job-row"));
    await press(container.querySelector(".farm-server-date"));
    await press(container.querySelector(".farm-server-apply button"));
    assert.match(container.querySelector(".farm-application-receipt").textContent, /지원 접수 완료/);
    assert.ok(container.querySelector(".farm-auth-error"), "상세 재조회 실패 안내");
    fx.always("GET", DETAIL_URL(1), () => json(200, detail(1)));
    await press(byText(container, ".farm-application-receipt button", "접수 결과 다시 확인"));
    assert.match(container.querySelector(".farm-application-receipt").textContent, /기존 접수 결과 확인/);
    assert.match(container.querySelector(".toast").textContent, /최초 접수 결과를 확인했어요/);
    assert.equal(headerOf(postCalls(fx)[1], "Idempotency-Key"), headerOf(postCalls(fx)[0], "Idempotency-Key"));
  });
});

// 2026-12-03 서버 찜 연결: 찜은 브라우저 저장소가 아니라 서버 회원 상태를 쓴다(farm-favorites-api.md).
// 이전 기대: 회원별 브라우저 키에 저장. 바꾼 기대: 서버 상태만 표시·서버에만 쓰기, 기존 두 저장소는 읽거나 바꾸지 않음.
// "기존 시연 찜·다른 회원 찜과 섞지 않음" 검증 목적은 그대로 유지한다.
describe("실제 공고 찜", () => {
  const FAV = "/api/farm/me/favorites", AT = "2026-12-03T01:00:00Z";
  let server;
  const favState = id => { const v = server[member.id]?.[id] ?? 0; return { jobPostingId: id, available: true, favorite: v % 2 === 1, version: v, favoritedAt: v ? AT : null, updatedAt: v ? AT : null }; };
  function favoriteServer(ids) {
    server = {};
    fx.always("GET", FAV + "/summary", () => json(200, { totalCount: ids.filter(id => favState(id).favorite).length }))
      .always("GET", FAV + "/status?postingIds=" + ids.join(","), () => json(200, { items: ids.map(favState) }))
      .always("GET", CSRF_URL, () => json(200, CSRF))
      .always("PUT", FAV + "/1", () => { (server[member.id] ??= {})[1] = 1; return json(200, favState(1)); });
  }
  const favs = () => [...container.querySelectorAll(".farm-home-job-item .farm-list-favorite")];
  test("서버 회원 상태에만 저장, 기존 시연 공고 찜(onday-farm-favorites)·다른 회원 찜과 섞지 않음", async () => {
    const legacy = JSON.stringify([1, 2]), old = JSON.stringify({ 1001: [2], 1002: [2] });
    localStorage.setItem("onday-farm-favorites", legacy);
    localStorage.setItem(FAVORITES_KEY, old);
    favoriteServer([1, 2]); server[1002] = { 2: 1 };
    fx.on("GET", LIST_URL(), json(200, page([posting(1), posting(2)])));
    await mount(); await openFarm(); await settle();
    assert.deepEqual(favs().map(b => b.getAttribute("aria-pressed")), ["false", "false"], "기존 키·다른 회원 찜 미적용");
    assert.deepEqual(nonAuthWrites(), [], "브라우저 찜 자동 이관 없음");
    await press(favs()[0]); await settle(40);
    assert.deepEqual(nonAuthWrites(), ["PUT " + FAV + "/1"]);
    assert.deepEqual(server, { 1001: { 1: 1 }, 1002: { 2: 1 } });
    assert.equal(localStorage.getItem(FAVORITES_KEY), old, "이전 브라우저 찜 변경 없음");
    assert.equal(localStorage.getItem("onday-farm-favorites"), legacy, "기존 시연 찜 저장소 변경 없음");
    assert.deepEqual(favs().map(b => b.getAttribute("aria-pressed")), ["true", "false"]);
  });

  test("다른 근로자로 재접속하면 앞 회원의 찜을 표시하지 않음", async () => {
    localStorage.setItem(FAVORITES_KEY, JSON.stringify({ 1001: [1], 1002: [1] }));
    member = { ...WORKER, id: 1002, name: "가상 근로자 B" };
    favoriteServer([1]); server[1001] = { 1: 1 };
    fx.on("GET", LIST_URL(), json(200, page([posting(1)])));
    await mount(); await openFarm(); await settle();
    assert.equal(container.querySelector(".farm-home-job-item .farm-list-favorite").getAttribute("aria-pressed"), "false");
  });
});


test("홈 새로고침 아이콘은 보기 방식 옆에 표시되고 목록을 다시 조회한다", async () => {
  fx.on("GET", LIST_URL(), json(200, page([])));
  await mount(); await openFarm();
  const toolbar = container.querySelector(".farm-home-list-toolbar");
  const refresh = toolbar.querySelector('button[aria-label="목록 새로고침"]');
  assert.ok(refresh && refresh.querySelector("svg"));
  assert.ok(!byText(container, ".farm-query-pages button", "목록 새로고침"));
  fx.on("GET", LIST_URL(), json(200, page([posting(1)])));
  await press(refresh);
  assert.match(toolbar.querySelector(".farm-home-results").textContent, /1건/);
  assert.equal(jobCalls(fx).length, 2);
});
