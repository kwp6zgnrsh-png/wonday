// App.tsx 전체를 jsdom에서 렌더링해 고용주 홈·내 공고·상세·MY의 실제 내 공고 API 연결을 확인한다(검증자 작성, 2026-12-01).
// 모든 fetch는 모의 함수다. 모의하지 않은 경로(날씨 등)는 599로 응답하고 기록만 하며 실제 서버로 나가지 않는다.
// 실제 브라우저 렌더링·Security 체인·MySQL 집계는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, installTimers, json, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody, mineCalls } from "./farm-employer-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

// 기존 브라우저 시연 공고 제목. 실제 고용주 조회에서 대체 표시되면 안 된다.
const LOCAL_TITLES = ["햇살 아래, 사과 수확 함께해요", "싱그러운 딸기 농장의 하루", "우리 밭에 새싹을 심는 일"];
const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, root, container, member, reply;
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const openFarm = () => press(byText(container, ".studio-links button", agriworkName));
const nav = text => press(byText(container, ".bottom-nav button", text));
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const stats = () => Object.fromEntries([...container.querySelectorAll(".farm-home-employer-stats button")]
  .map(b => [b.querySelector("span").textContent, b.querySelector("strong").textContent]));
const writes = () => fx.calls.filter(c => c.method !== "GET").map(c => c.method + " " + c.url);
async function pageEvent(name, persisted) {
  await act(async () => { const e = new window.Event(name); Object.defineProperty(e, "persisted", { value: persisted }); window.dispatchEvent(e); });
  await settle();
}

// 공고 1: 두 날짜에 같은 사람 포함(날짜 2+1, 공고 2명), 시작 전 모집 중
// 공고 2: 날짜 2명 중 1명은 공고 1과 같은 사람 → 고용주 전체 지원자 3명(공고 합 4가 아님), 모집 중 날짜 없음
const P1 = empPosting(1, { title: "[가상] 사과 수확", schedules: [
  empSchedule(11, "2026-12-20", { applicantCount: 2, pendingCount: 1, confirmedCount: 1 }),
  empSchedule(12, "2026-12-21", { applicantCount: 1, pendingCount: 1, plannedStartAt: "2026-12-21T22:00:00", plannedEndAt: "2026-12-22T06:00:00", breakStartAt: null, breakEndAt: null })],
  applicantCount: 2, pendingCount: 1 });
const P2 = empPosting(2, { title: "[가상] 배 선별", schedules: [
  empSchedule(21, "2026-12-15", { applicantCount: 2, pendingCount: 1, status: "PAUSED", recruiting: false })],
  applicantCount: 2, pendingCount: 1, recruiting: false });
const BODY = () => mineBody([P1, P2], { applicantCount: 3, pendingCount: 1 });

beforeEach(() => {
  localStorage.clear(); fx = installFetch(); clock = installTimers(); member = EMPLOYER; reply = () => json(200, BODY());
  fx.always("GET", ME_URL, () => json(200, member)).always("GET", MINE_URL, () => reply());
});
afterEach(async () => { if (root) await unmount(); clock.restore(); });

describe("고용주 홈 집계·목록", () => {
  test("홈 집계는 서버 요약(지원자 3명, 공고 합 4명 아님), 카드는 공고별 서버 인원, 시연 공고 미표시, 조회만", async () => {
    await mount(); await openFarm();
    assert.deepEqual(stats(), { "등록 공고": "2건", "모집 중": "1건" });
    assert.ok(text().includes("[가상] 사과 수확") && text().includes("[가상] 배 선별"));
    for (const title of LOCAL_TITLES) assert.ok(!text().includes(title), "시연 공고 미표시: " + title);
    const facts = [...container.querySelectorAll(".farm-home-job-facts")].map(f => f.textContent);
    assert.ok(facts.includes("지원 현황지원자 2명 · 지원 대기 1명"));
    assert.doesNotMatch(text(), /조회 기준: /);
    assert.deepEqual(writes(), []);
    assert.ok(!fx.calls.some(c => c.url.includes("/csrf")));
    assert.ok(!fx.calls.some(c => c.url.startsWith("/api/farm/job-postings?")), "근로자 목록 API 미호출");
  });

  test("조회 중: 집계 '—', 결과 '—건', 0건·빈 목록 안내 없음", async () => {
    const pending = deferred(); reply = () => pending.promise;
    await mount(); await openFarm();
    assert.deepEqual(stats(), { "등록 공고": "—건", "모집 중": "—건" });
    assert.match($(".farm-home-results").textContent, /—건/);
    assert.match(text(), /내 공고와 모집 현황을 불러오고 있어요/);
    assert.ok(!text().includes("조건에 맞는 등록 공고가 없어요"));
    pending.resolve(json(200, BODY())); await settle();
  });

  test("조회 실패: 오류·다시 조회, 0건으로 바꾸지 않음 → 다시 조회 성공 시 표시", async () => {
    reply = () => json(500, {});
    await mount(); await openFarm();
    assert.ok($(".farm-auth-error[role=alert]"));
    assert.equal(stats()["등록 공고"], "—건");
    assert.ok(!text().includes("조건에 맞는 등록 공고가 없어요"));
    assert.ok(!/등록 공고\s*0건/.test($(".farm-home-results").textContent));
    reply = () => json(200, BODY());
    await press(byText(container, ".farm-auth-error button", "다시 조회"));
    assert.equal(stats()["모집 중"], "1건");
  });

  test("실제 0건: 집계 0과 빈 목록 안내", async () => {
    reply = () => json(200, mineBody([]));
    await mount(); await openFarm();
    assert.deepEqual(stats(), { "등록 공고": "0건", "모집 중": "0건" });
    assert.match($(".farm-home-results").textContent, /0건/);
    assert.match(text(), /조건에 맞는 등록 공고가 없어요/);
  });

  test("모집 중 필터는 서버 recruiting만 사용(브라우저 시계로 재계산하지 않음)", async () => {
    // 과거 날짜지만 서버가 모집 중이라고 한 공고는 남기고, 먼 미래 OPEN이지만 서버가 아니라고 한 공고는 뺀다.
    const past = empPosting(3, { title: "[가상] 서버 모집 중", schedules: [empSchedule(31, "2020-01-02")] });
    const future = empPosting(4, { title: "[가상] 서버 모집 아님", schedules: [empSchedule(41, "2099-01-02", { recruiting: false })], recruiting: false });
    reply = () => json(200, mineBody([past, future]));
    await mount(); await openFarm();
    await press(byText(container, ".farm-home-job-tabs button", "모집 중"));
    const titles = [...container.querySelectorAll(".farm-home-job-title strong")].map(x => x.textContent);
    assert.deepEqual(titles, ["[가상] 서버 모집 중"]);
    await press(byText(container, ".farm-home-job-tabs button", "전체 공고"));
    assert.equal(container.querySelectorAll(".farm-home-job-title strong").length, 2, "전체 공고에서는 모집 아닌 공고도 유지");
  });

  test("다음 내역: 6건 중 4건 표시 → 다음 내역 불러오기로 6건, 추가 요청 없음", async () => {
    reply = () => json(200, mineBody([1, 2, 3, 4, 5, 6].map(n => empPosting(n))));
    await mount(); await openFarm();
    assert.equal(container.querySelectorAll(".farm-home-job-row").length, 4);
    const before = mineCalls(fx).length;
    await press(byText(container, ".farm-home-job-rows button", "다음 내역 불러오기"));
    assert.equal(container.querySelectorAll(".farm-home-job-row").length, 6);
    assert.equal(mineCalls(fx).length, before);
  });

  test("캘린더형: 전체 공고는 등록된 근무일 달력", async () => {
    await mount(); await openFarm();
    await press(byText(container, ".farm-home-job-controls button", "캘린더형"));
    assert.ok($("[aria-label='등록된 근무일 달력']"));
  });
});

describe("내 공고·MY", () => {
  // 2026-12-01 farm-applicants(WORK-01) 갱신(검증자): 지원 현황 메뉴가 날짜별 지원자 조회 진입으로 연결됐다(user-web/docs/farm-applicants-api.md).
  // 이전 기대: 지원 현황 버튼 비활성·"준비 중". 바꾼 기대: 버튼 활성·"날짜 선택", 누르면 공고 선택 목록만 표시하고
  // 여러 날짜를 합친 모의 명단·모의 상태 필터·지원자 조회 요청은 없음. 유지한 보호 단언: 지도·농장 선택, 서버 인원·모집 상태, 0건 표시 안 함, 쓰기 없음.
  test("내 공고: 지역 지도·농장 선택 유지, 농장 카드는 서버 인원·모집 상태, 지원 현황은 날짜 선택 진입(0건·모의 명단 표시 안 함)", async () => {
    await mount(); await openFarm(); await nav("내 공고");
    const farms = () => [...container.querySelectorAll(".farm-management-farms button")];
    assert.deepEqual(farms().map(b => b.textContent.replace(/^\d/, "")), ["경기 이천시 가상 농장 1등록 공고 1건 · 모집 중 1건", "경기 이천시 가상 농장 2등록 공고 1건 · 모집 중 0건"]);
    await press(farms()[0]);
    let cards = [...container.querySelectorAll(".farm-job-card")].map(c => c.textContent);
    assert.ok(cards.some(c => c.includes("[가상] 사과 수확") && c.includes("지원자 2명 · 지원 대기 1명") && c.includes("2일 모집")), JSON.stringify(cards));
    const status = byText(container, ".farm-management-menu button", "지원 현황");
    assert.ok(status);
    assert.equal(status.disabled, false);
    assert.match(status.textContent, /날짜 선택/);
    assert.ok(!/0건/.test(status.textContent));
    await press(status);
    assert.deepEqual([...container.querySelectorAll(".farm-schedule-posting strong")].map(s => s.textContent), ["[가상] 사과 수확"]);
    assert.equal($(".farm-schedule-farm-day"), null, "여러 날짜를 합친 모의 명단 없음");
    assert.equal($(".farm-management-status"), null, "모의 지원 상태 필터 없음");
    assert.ok(!fx.calls.some(c => /\/applications/.test(c.url)), "공고·날짜 선택 전 지원자 조회 없음");
    await press(byText(container, ".farm-management-menu button", "등록 공고"));
    await press(farms()[1]);
    cards = [...container.querySelectorAll(".farm-job-card")].map(c => c.textContent);
    assert.ok(cards.some(c => c.includes("[가상] 배 선별") && c.includes("모집 중인 날짜 없음")), JSON.stringify(cards));
    assert.deepEqual(writes(), []);
  });

  test("MY 집계: 등록 공고·모집 중·지원 대기는 서버 요약", async () => {
    await mount(); await openFarm(); await nav("MY");
    const metrics = [...container.querySelectorAll(".farm-profile-metrics button")].map(b => b.textContent);
    assert.deepEqual(metrics, ["2건등록 공고", "1건모집 중", "3명지원자", "1명지원 대기"]);
  });

  test("MY 조회 실패 → 집계 '—', 0건으로 표시하지 않음", async () => {
    reply = () => json(503, {});
    await mount(); await openFarm(); await nav("MY");
    const metrics = [...container.querySelectorAll(".farm-profile-metrics button")].map(b => b.textContent);
    assert.deepEqual(metrics, ["—건등록 공고", "—건모집 중", "—명지원자", "—명지원 대기"]);
  });
});

describe("상세", () => {
  test("카드 → 상세 진입 시 재조회, 날짜별 서버 인원·다음 날 근무 시각·휴게 없음 표시", async () => {
    await mount(); await openFarm();
    const before = mineCalls(fx).length;
    await press([...container.querySelectorAll(".farm-home-job-row")].find(b => b.textContent.includes("[가상] 사과 수확")));
    assert.equal(mineCalls(fx).length, before + 1, "상세 진입 재조회");
    const rows = [...container.querySelectorAll(".farm-employer-schedule")].map(s => s.textContent);
    assert.equal(rows.length, 2);
    assert.ok(rows[0].includes("지원자2명") && rows[0].includes("지원 대기1명") && rows[0].includes("확정 인원1명") && rows[0].includes("남은 정원2명"));
    assert.ok(rows[1].includes("22:00–다음 날 06:00"), rows[1]);
    assert.ok(rows[1].includes("무급 휴게 없음"));
    assert.deepEqual([...container.querySelectorAll(".farm-posting-stats dd")].map(el=>el.textContent), ["2명", "1명"]);
    assert.deepEqual(writes(), []);
  });

  test("상세 재조회 중에는 이전 카드 자료를 상세로 표시하지 않고, 없어진 공고는 목록 확인 안내", async () => {
    await mount(); await openFarm();
    const pending = deferred(); reply = () => pending.promise;
    await press([...container.querySelectorAll(".farm-home-job-row")].find(b => b.textContent.includes("[가상] 사과 수확")));
    assert.ok($(".farm-employer-job-detail"));
    assert.equal(container.querySelectorAll(".farm-employer-schedule").length, 0);
    assert.ok(!$(".farm-employer-job-detail").textContent.includes("[가상] 사과 수확"), "조회 중 이전 카드 자료 미표시");
    pending.resolve(json(200, mineBody([P2]))); await settle();
    assert.match($(".farm-employer-job-detail").textContent, /이 공고를 찾을 수 없어요/);
    assert.ok(!$(".farm-employer-job-detail").textContent.includes("[가상] 사과 수확"));
  });

  test("시작 시각 null 날짜는 '시각 확인 필요', 모집 중 아님", async () => {
    const legacy = empPosting(5, { title: "[가상] 시각 미정", schedules: [empSchedule(51, "2026-12-20", { plannedStartAt: null, plannedEndAt: null, recruiting: false })], recruiting: false });
    reply = () => json(200, mineBody([legacy]));
    await mount(); await openFarm();
    await press($(".farm-home-job-row"));
    const row = $(".farm-employer-schedule").textContent;
    assert.ok(row.includes("시각 확인 필요"));
    assert.ok(!row.includes("모집 중"));
  });
});

describe("F01 회귀: 기존 공고 시간대 표시", () => {
  test("null 시간대 공고와 정상 공고를 함께 표시하고 상세에 확인 필요 안내", async () => {
    const legacy = empPosting(5, { title: "[가상] 시간대 미확인", timeZone: null,
      schedules: [empSchedule(51, "2026-12-20", { recruiting: false })], recruiting: false });
    reply = () => json(200, mineBody([P1, legacy]));
    await mount(); await openFarm();
    assert.ok(text().includes("[가상] 사과 수확"));
    assert.ok(text().includes("[가상] 시간대 미확인"));
    const target = [...container.querySelectorAll(".farm-home-job-row")].find(b => b.textContent.includes("[가상] 시간대 미확인"));
    await press(target);
    const row = $(".farm-employer-schedule").textContent;
    assert.ok(row.includes("시간대 확인 필요"), row);
    assert.ok(!row.includes("(null)") && !row.includes("()"), row);
    assert.ok(!row.includes("모집 중"), row);
    assert.deepEqual(writes(), []);
  });
});

describe("계정·수명·쓰기 차단", () => {
  test("근로자로 재접속 → /mine 요청 없음, 이전 고용주 공고·집계 미표시", async () => {
    await mount(); await openFarm();
    const before = mineCalls(fx).length;
    await unmount();
    member = WORKER;
    fx.always("GET", "/api/farm/me/applications/summary", () => json(200, { totalCount: 0 }));
    await mount(); await openFarm();
    assert.equal(mineCalls(fx).length, before);
    assert.ok(!text().includes("[가상] 사과 수확"));
    assert.equal($(".farm-home-employer-stats"), null);
  });

  test("다른 고용주로 재접속 → 그 회원 응답만 표시", async () => {
    await mount(); await openFarm(); await unmount();
    member = OTHER; reply = () => json(200, mineBody([empPosting(7, { title: "[가상] 다른 고용주 공고" })]));
    await mount(); await openFarm();
    assert.ok(text().includes("[가상] 다른 고용주 공고"));
    assert.ok(!text().includes("[가상] 사과 수확"));
  });

  test("pagehide 뒤 늦은 응답 무시, pageshow(persisted)에서 재조회", async () => {
    await mount(); await openFarm();
    const count = mineCalls(fx).length;
    await pageEvent("pagehide", true);
    reply = () => json(200, mineBody([empPosting(8, { title: "[가상] 복원 후 공고" })]));
    await pageEvent("pageshow", true);
    assert.equal(mineCalls(fx).length, count + 1);
    assert.ok(text().includes("[가상] 복원 후 공고"));
  });

  // 2026-12-01 farm-job-create 갱신(검증자): 공고 등록이 실제 POST /api/farm/job-postings로 연결됐다
  // (user-web/docs/farm-job-create-api.md). 이전 기대: 어떤 제출이든 "아직 저장되지 않았어요" 안내, POST 없음.
  // 바꾼 기대: 서버 선택지(GET options)를 모의하고, 빈 양식 제출은 앱 검증에서 막혀 입력 오류 안내·POST 없음.
  // 선택지 조회 실패(모의 없음 599) 상태에서는 양식이 잠겨 제출해도 요청 없음. 정상 등록은 farm-job-create-app.test.mjs에서 확인.
  // 유지한 보호 단언: 쓰기 요청 없음, localStorage 변경 없음(브라우저 공고 저장 없음), 가짜 등록 성공 표시 없음.
  test("공고 등록: 잘못된 입력·선택지 조회 실패는 저장 성공으로 표시하지 않음, POST·브라우저 공고 저장 없음", async () => {
    const OPTIONS_URL = "/api/farm/job-postings/options";
    const snapshot = () => JSON.stringify(Object.fromEntries(Object.keys(localStorage).map(k => [k, localStorage.getItem(k)])));
    const createForm = () => [...container.querySelectorAll("form")].find(f => f.querySelector("input[name=title]"));
    const rawSubmit = async () => { await act(async () => { createForm().dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await settle(); };
    // 1) 선택지 조회 실패(모의하지 않은 GET options → 599): 양식 잠김, 제출해도 요청 없음
    await mount(); await openFarm(); await nav("공고 등록");
    const stored = snapshot();
    assert.ok(createForm());
    assert.equal(createForm().querySelector("fieldset").disabled, true);
    await rawSubmit();
    assert.deepEqual(writes(), []);
    await unmount();
    // 2) 선택지 정상: 빈 양식 제출은 앱 검증 안내, POST 없음
    fx.always("GET", OPTIONS_URL, () => json(200, { crops: [{ code: "FT01010100010100", name: "사과(가상 코드)" }], workTypes: [{ code: "0058", name: "수확" }] }));
    await mount(); await openFarm(); await nav("공고 등록");
    assert.equal(createForm().querySelector("fieldset").disabled, false);
    await rawSubmit();
    assert.match(text(), /공고 제목은 200자 이내로, 작업 내용은 필수로 입력해 주세요/);
    assert.deepEqual(writes(), []);
    assert.equal(snapshot(), stored);
    assert.ok(!/공고를 등록했어요|등록 완료/.test(text()));
  });
});
