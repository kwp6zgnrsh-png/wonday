// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 날짜별 모집 현황 → 모집 마감 연결을 확인한다(검증자 작성, 2026-12-02).
// 모든 fetch는 모의 함수이며 실제 서버·DB로 나가지 않는다(모의하지 않은 경로는 599로 기록만 한다). 실제 브라우저·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, flush, installDom, installFetch, json, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody, mineCalls } from "./farm-employer-support.mjs";
import { CLOSE_TIMEOUT, CLOSE_URL, CSRF_URL, HASH2, ME_URL, PREVIEW_URL, SCHEDULE, SCHEDULE2, bodyOf, closeCalls, flow, keyOf,
  previewBody, previewCalls, receiptBody } from "./farm-recruitment-close-support.mjs";
import { DETAIL_URL, LIST_URL, detail, item, page } from "./farm-applicants-support.mjs";
import { SELECT_URL, receiptBody as selectionReceipt, selectCalls } from "./farm-selection-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
// 공고 1: 일정 11(2026-12-20, 확정 2·대기 1)과 12(2026-12-21)
const P1 = (status = "OPEN") => empPosting(1, { title: "[가상] 사과 수확", schedules: [
  empSchedule(SCHEDULE, "2026-12-20", { applicantCount: 3, pendingCount: status === "CLOSED" ? 0 : 1, confirmedCount: 2, status, recruiting: status === "OPEN" }),
  empSchedule(SCHEDULE2, "2026-12-21")] });
let fx, clock, root, container, member, mine;
const settle = async (n = 18) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const nav = text => press(byText(container, ".bottom-nav button", text));
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const section = (date = "2026-12-20") => $(`[aria-label="${date} 모집 현황"]`);
const dialog = () => $('[role=dialog][aria-label="모집 마감 확인"]');
const closeButton = (label = "모집 마감", date) => section(date) && byText(section(date), "button", label);
async function toDetail(start = true) {
  if (start) { await mount(); await press(byText(container, ".studio-links button", agriworkName)); }
  await nav("내 공고");
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  assert.ok(section(), "날짜별 모집 현황: " + text().slice(0, 300));
}
async function closeNow(label = "모집 마감") {
  await press(closeButton(label)); assert.ok(dialog(), "확인창");
  await press([...dialog().querySelectorAll("button.primary")][0]);
}
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installApplyTimers([CLOSE_TIMEOUT, 15000]); member = EMPLOYER; mine = () => mineBody([P1()]);
  fx.always("GET", ME_URL, () => member ? json(200, member) : json(401, {}))
    .always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", MINE_URL, () => json(200, mine()));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore();
  // App 배경 요청(날씨 위젯·보험 인증 확인 등)은 모의 fetch가 599로 막아 실제 네트워크로 나가지 않는다. 마감 경로만 정확히 모의했는지 본다.
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/recruitment-close") || u.includes("/api/farm/auth/")), [], "마감·농업 인증 경로는 모두 모의");
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) {
    const value = store.getItem(store.key(i)) ?? "";
    assert.ok(!/[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}/i.test(value) && !value.includes(HASH2) && !value.includes(previewBody().targetsVersion) && !value.includes(CSRF.token),
      "브라우저 저장소에 요청 키·명단 확인값·토큰 없음: " + store.key(i));
  }
  assert.ok(!/recruitment|[0-9a-f]{8}-[0-9a-f]{4}-4/i.test(location.href), "URL에 요청 키 없음");
});

describe("상세 연결", () => {
  test("공고 상세의 날짜마다 '이 날짜 지원자 조회'와 '모집 마감', 진입만으로 preview·POST 없음", async () => {
    await toDetail();
    for (const date of ["2026-12-20", "2026-12-21"]) {
      assert.ok(byText(section(date), "button", "이 날짜 지원자 조회"));
      assert.ok(closeButton("모집 마감", date));
    }
    assert.equal(previewCalls(fx).length, 0); assert.equal(closeCalls(fx).length, 0);
  });

  test("명시적 확정 → POST 1회 → 내 공고 재조회로 날짜 상태 '마감'·대기 0, 요청 결과 표시", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    await press(closeButton()); assert.ok(dialog());
    assert.equal(closeCalls(fx).length, 0);
    const before = mineCalls(fx).length;
    fx.on("POST", CLOSE_URL(), () => { mine = () => mineBody([P1("CLOSED")]); return json(200, receiptBody()); });
    await press([...dialog().querySelectorAll("button.primary")][0]);
    assert.equal(closeCalls(fx).length, 1);
    assert.ok(mineCalls(fx).length > before, "성공 후 공고·날짜·집계 재조회");
    assert.equal(section().querySelector(".badge").textContent, "마감");
    assert.match(section().textContent, /지원 대기0명/);
    assert.match(section().textContent, /마감 이력 9001/);
    assert.match(section().textContent, /이번 요청의 미선정 처리 1명/);
    assert.equal(closeButton("마감 상태 확인"), undefined, "같은 날짜 새 마감 버튼 없음");
    assert.ok(closeButton("같은 요청으로 마감 결과 확인"));
    assert.ok(!section("2026-12-21").textContent.includes("9001"), "다른 날짜에는 결과 없음");
  });

  test("'이 날짜 지원자 조회'(기존 경로)는 마감 요청 없이 그대로 동작", async () => {
    await toDetail();
    fx.always("GET", "/api/farm/job-postings/1/schedules/11/applications?page=0&size=20", () => json(200, { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0, hasNext: false }));
    await press(byText(section(), "button", "이 날짜 지원자 조회"));
    assert.equal(section(), null, "지원자 화면으로 전환");
    assert.equal(previewCalls(fx).length, 0); assert.equal(closeCalls(fx).length, 0);
  });
});

describe("결과 미확정·409의 App 수준 보존", () => {
  test("POST 503 → 미확정, 내 공고로 나갔다 다시 들어와도 미확정·같은 요청 확인만(자동 POST 없음) → 같은 키 재확인 200", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CLOSE_URL(), json(503, {}));
    await closeNow();
    assert.match(section().textContent, /마감 여부가 아직 확정되지 않았어요/);
    await toDetail(false);
    assert.match(section().textContent, /마감 여부가 아직 확정되지 않았어요/, "App 메모리 기록 유지");
    assert.equal(closeButton(), undefined);
    assert.equal(closeCalls(fx).length, 1, "재진입만으로 POST 없음");
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await press(closeButton("같은 요청으로 마감 결과 확인"));
    assert.equal(keyOf(closeCalls(fx)[1]), keyOf(closeCalls(fx)[0]));
    assert.deepEqual(bodyOf(closeCalls(fx)[1]), bodyOf(closeCalls(fx)[0]));
    assert.match(section().textContent, /마감 이력 9001/);
  });

  test("TARGETS_CHANGED 409 → 새 preview·새 확인창·새 키", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CLOSE_URL(), json(409, { code: "TARGETS_CHANGED" }));
    await closeNow();
    assert.match(section().textContent, /명단이 변경됐어요/);
    fx.on("GET", PREVIEW_URL(), json(200, previewBody({ targetsVersion: HASH2 })));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeNow("최신 명단으로 다시 준비");
    assert.notEqual(keyOf(closeCalls(fx)[1]), keyOf(closeCalls(fx)[0]));
    assert.deepEqual(bodyOf(closeCalls(fx)[1]), { expectedTargetsVersion: HASH2 });
  });
});

describe("계정 변경·이탈", () => {
  test("최초 POST 401 → 공고 상세·명단 숨김, 로그인 확인 안내 → '로그인 상태 확인'(같은 고용주) 뒤 '최신 명단으로 다시 준비', 자동 POST 없음", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CLOSE_URL(), json(401, {}));
    await closeNow();
    assert.equal(section(), null, "날짜별 모집 현황 숨김");
    assert.equal($(".farm-employer-job-detail"), null, "공고 상세 숨김");
    assert.ok(!text().includes("경기도 이천시 가상 농장 1"), "공고 상세 정보(근무지) 숨김");
    const check = byText(container, "button", "로그인 상태 확인");
    assert.ok(check, "로그인 상태 확인 버튼");
    await press(check);
    assert.ok(section(), "같은 고용주 확인 뒤 같은 상세 복귀: " + text().slice(0, 200));
    assert.ok(closeButton("최신 명단으로 다시 준비"), "같은 고용주 재확인 뒤 새 준비 경로: " + section()?.textContent);
    assert.ok(!/마감 여부가 아직 확정되지 않았어요/.test(section().textContent), "명확한 401은 미확정 아님");
    assert.equal(closeCalls(fx).length, 1, "재인증만으로 POST 없음");
    fx.on("GET", PREVIEW_URL(), json(200, previewBody({ targetsVersion: HASH2 })));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeNow("최신 명단으로 다시 준비");
    assert.notEqual(keyOf(closeCalls(fx)[1]), keyOf(closeCalls(fx)[0]), "최신 명단 새 키");
  });

  test("성공 뒤 다른 고용주로 바뀌면 이전 결과·마감 번호 미노출, 원래 고용주 복귀 시 자기 기록", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeNow();
    assert.match(section().textContent, /마감 이력 9001/);
    await windowEvent("blur"); member = OTHER; await windowEvent("focus");
    assert.ok(!text().includes("마감 이력 9001"));
    assert.equal(section(), null);
    await press(byText(container, "button", "로그인 상태 확인"));
    assert.ok(!text().includes("마감 이력 9001"), "다른 고용주에게 이전 결과 없음");
    // 모의 서버가 다른 고용주에게도 같은 공고를 주더라도(가상) 이전 고용주의 요청 기록은 연결되지 않는다.
    if (!section()) await toDetail(false);
    assert.ok(!section().textContent.includes("9001"));
    assert.ok(closeButton("모집 마감"), "다른 고용주는 새 마감 버튼만");
    assert.equal(closeButton("같은 요청으로 마감 결과 확인"), undefined);
    await windowEvent("blur"); member = EMPLOYER; await windowEvent("focus");
    await press(byText(container, "button", "로그인 상태 확인"));
    if (!section()) await toDetail(false);
    assert.match(section().textContent, /마감 이력 9001/, "원래 고용주 복귀 시 자기 기록");
    assert.equal(closeCalls(fx).length, 1, "계정 전환·재진입만으로 POST 없음");
  });

  test("preview 조회 중 pagehide → 확인창 없음, pageshow 뒤 /me 확인만(자동 preview·POST 없음)", async () => {
    await toDetail();
    let release; fx.on("GET", PREVIEW_URL(), new Promise(r => { release = r; }));
    await act(async () => { click(closeButton()); }); await settle(4);
    await windowEvent("pagehide");
    release(json(200, previewBody())); await settle(20);
    const mark = fx.calls.length;
    await windowEvent("pageshow");
    assert.equal(dialog(), null);
    assert.ok(flow({ calls: fx.calls.slice(mark) }).every(x => x === "me"), "복귀 시 본인 확인만");
    assert.equal(closeCalls(fx).length, 0);
  });
});

// D-1 회귀(2026-12-02): 모집 마감의 일시적인 포커스 확인은 기존 선정 요청·지원자 위치에 영향을 주지 않는다.
// 기존 재현 2건의 단언은 유지하고, 실제 계정 변경만 상세 전체를 가리는 경계를 추가한다.
describe("기존 지원자 선정 경로 영향: D-1 회귀", () => {
  async function toApplicantDetail() {
    fx.always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
      .always("GET", DETAIL_URL(101), () => json(200, detail(1)));
    Object.defineProperty(document, "hasFocus", { configurable: true, value: () => true });
    await toDetail();
    await press(byText(section(), "button", "이 날짜 지원자 조회"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.ok($(".farm-applicant-detail"), "지원자 상세");
  }

  test("선정 POST 진행 중 창 blur(다른 창 클릭)만으로 선정 요청이 중단되지 않고 지원자 상세가 유지됨", async () => {
    try {
      await toApplicantDetail();
      let release; fx.on("POST", SELECT_URL(), new Promise(r => { release = r; }));
      await press(byText(container, ".farm-applicant-selection button", "이 근로자 선정"));
      await act(async () => { click(byText($('[role=dialog]'), "button", "선정 확정")); });
      for (let i = 0; i < 20 && selectCalls(fx).length === 0; i++) await settle(2);
      assert.equal(selectCalls(fx).length, 1, "선정 POST 전송");
      await windowEvent("blur");
      assert.equal(selectCalls(fx)[0].signal.aborted, false, "창 blur만으로 이미 보낸 선정 요청을 중단하지 않음");
      assert.ok($(".farm-applicant-detail"), "창 blur 중에도 지원자 상세 유지");
      await windowEvent("focus");
      assert.equal(selectCalls(fx)[0].signal.aborted, false, "focus의 본인 확인도 기존 선정 요청을 중단하지 않음");
      assert.ok($(".farm-applicant-detail"), "focus 확인 뒤 지원자 상세 유지");
      release(json(201, selectionReceipt())); await settle();
      assert.match($('[aria-label="지원자 선정"]')?.textContent ?? "", /선정을 완료했어요/, "선정 결과 표시");
    } finally { delete document.hasFocus; }
  });

  test("요청이 없을 때 창 blur→focus 뒤에도 보던 지원자 상세 위치가 유지됨", async () => {
    try {
      await toApplicantDetail();
      const original = $(".farm-applicant-detail");
      await windowEvent("blur");
      await windowEvent("focus");
      assert.ok($(".farm-applicant-detail"), "blur·focus 뒤 지원자 상세 유지: " + text().slice(0, 200));
      assert.equal($(".farm-applicant-detail"), original, "같은 상세 DOM을 유지하고 새로 만들지 않음");
    } finally { delete document.hasFocus; }
  });

  for (const status of [200, 500]) {
    test("blur 없는 focus 확인 대기·응답 " + status + "도 기존 선정 요청·상세를 유지", async () => {
      try {
        await toApplicantDetail();
        const original = $(".farm-applicant-detail");
        let releaseSelection; fx.on("POST", SELECT_URL(), new Promise(resolve => { releaseSelection = resolve; }));
        await press(byText(container, ".farm-applicant-selection button", "이 근로자 선정"));
        await act(async () => { click(byText($('[role=dialog]'), "button", "선정 확정")); });
        for (let i = 0; i < 20 && selectCalls(fx).length === 0; i++) await settle(2);
        assert.equal(selectCalls(fx).length, 1);
        let releaseSession; fx.on("GET", ME_URL, new Promise(resolve => { releaseSession = resolve; }));
        await windowEvent("focus");
        assert.equal($(".farm-applicant-detail"), original, "세션 확인 대기 중 동일 상세 유지");
        assert.equal(selectCalls(fx)[0].signal.aborted, false);
        releaseSession(json(status, status === 200 ? EMPLOYER : {})); await settle();
        assert.equal($(".farm-applicant-detail"), original, "성공 또는 일시적 조회 실패로 상세를 언마운트하지 않음");
        assert.equal(selectCalls(fx)[0].signal.aborted, false);
        releaseSelection(json(201, selectionReceipt())); await settle();
        assert.match($('[aria-label="지원자 선정"]')?.textContent ?? "", /선정을 완료했어요/);
        assert.equal(closeCalls(fx).length, 0, "포커스 확인은 모집 마감을 요청하지 않음");
      } finally { delete document.hasFocus; }
    });
  }
  for (const account of ["다른 고용주", "로그아웃"]) {
    test("선정 상세에서 포커스 복귀 후 " + account + " 감지 시 이전 자료 숨김", async () => {
      try {
        await toApplicantDetail();
        await windowEvent("blur");
        member = account === "다른 고용주" ? OTHER : null;
        await windowEvent("focus");
        assert.equal($(".farm-applicant-detail"), null);
        assert.equal($(".farm-employer-job-detail"), null);
        assert.ok(!text().includes("가상 지원자 1"), "이전 지원자 정보 없음");
        assert.ok(byText(container, "button", "로그인 상태 확인"));
        assert.equal(selectCalls(fx).length, 0);
        assert.equal(closeCalls(fx).length, 0);
        await windowEvent("blur");
        assert.equal($(".farm-applicant-detail"), null, "다음 blur에서도 확인된 계정 변경 차단 유지");
        let releaseSession; fx.on("GET", ME_URL, new Promise(resolve => { releaseSession = resolve; }));
        await windowEvent("focus");
        assert.equal($(".farm-applicant-detail"), null, "재확인 대기 중 이전 상세 숨김 유지");
        releaseSession(json(500, {})); await settle();
        assert.equal($(".farm-applicant-detail"), null, "일시적 오류로 확인된 계정 변경을 해제하지 않음");
        member = EMPLOYER;
        await windowEvent("focus");
        assert.ok($(".farm-management-applicant"), "동일 고용주 확인 뒤 선택한 날짜의 지원자 조회 복구");
        assert.equal(selectCalls(fx).length, 0, "복구만으로 선정하지 않음");
      } finally { delete document.hasFocus; }
    });
  }

});

// D-1 재검증 보완(검증자 추가, 2026-12-02): 포커스 복귀 /me가 401이 아닌 403(FarmAuthError)으로 거절된 경우도 확인된 세션 변경으로 보고
// 이전 지원자 정보를 숨기며, 이후 일시적 500으로 해제되지 않고 같은 고용주 확인 뒤에만 복구된다.
describe("D-1 재검증 보완: 포커스 복귀 /me 403", () => {
  test("선정 상세에서 포커스 복귀 /me 403 → 이전 지원자 정보 숨김, 이후 500에도 유지, 같은 고용주 200 뒤 복구·자동 POST 없음", async () => {
    fx.always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
      .always("GET", DETAIL_URL(101), () => json(200, detail(1)));
    Object.defineProperty(document, "hasFocus", { configurable: true, value: () => true });
    try {
      await toDetail();
      await press(byText(section(), "button", "이 날짜 지원자 조회"));
      await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
      assert.ok($(".farm-applicant-detail"));
      await windowEvent("blur");
      fx.on("GET", ME_URL, json(403, {}));
      await windowEvent("focus");
      assert.equal($(".farm-applicant-detail"), null, "/me 403 확인 뒤 지원자 상세 숨김");
      assert.ok(!text().includes("가상 지원자 1"), "이전 지원자 정보 없음");
      assert.ok(byText(container, "button", "로그인 상태 확인"));
      fx.on("GET", ME_URL, json(500, {}));
      await windowEvent("focus");
      assert.ok(!text().includes("가상 지원자 1"), "일시적 500으로 403 확인 결과를 해제하지 않음");
      await windowEvent("focus");
      assert.ok($(".farm-management-applicant"), "같은 고용주 200 확인 뒤 지원자 조회 복구");
      assert.equal(selectCalls(fx).length, 0); assert.equal(closeCalls(fx).length, 0);
    } finally { delete document.hasFocus; }
  });

  test("날짜 목록에서 포커스 복귀 /me 500(일시적) → 마감 패널만 잠시 가리고, 다음 같은 고용주 확인 뒤 미확정 기록 그대로 복구", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CLOSE_URL(), json(503, {}));
    await closeNow();
    assert.match(section().textContent, /마감 여부가 아직 확정되지 않았어요/);
    fx.on("GET", ME_URL, json(500, {}));
    await windowEvent("focus");
    assert.ok(section(), "일시적 마감 확인 실패에도 날짜별 모집 현황 유지");
    assert.ok(byText(section(), "button", "이 날짜 지원자 조회"), "지원자 조회 진입 유지");
    assert.equal(closeButton(), undefined, "마감 작업만 차단");
    await windowEvent("focus");
    assert.match(section().textContent, /마감 여부가 아직 확정되지 않았어요/, "미확정 기록 유지");
    assert.equal(closeButton(), undefined, "새 마감 버튼 없음");
    assert.equal(closeCalls(fx).length, 1, "복구만으로 POST 없음");
  });
});

describe("PR 리뷰: 마감 확인 차단 범위", () => {
  for (const result of [500, 401, 403, "other"]) {
    test("날짜 목록의 focus 확인 대기와 응답 " + result + "에서 지원자 진입·정보 숨김", async () => {
      await toDetail();
      let release;
      fx.on("GET", ME_URL, new Promise(resolve => { release = resolve; }));
      await windowEvent("focus");
      assert.ok(section(), "확인 대기 중 공고·날짜 유지");
      assert.ok(byText(section(), "button", "이 날짜 지원자 조회"));
      assert.equal(closeButton(), undefined, "마감만 차단");
      release(json(result === "other" ? 200 : result, result === "other" ? OTHER : {}));
      await settle();
      if (result === 500) {
        assert.ok(section(), "일시 오류에도 날짜 유지");
        assert.equal(closeButton(), undefined);
        fx.always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])));
        await press(byText(section(), "button", "이 날짜 지원자 조회"));
        assert.ok($(".farm-management-applicant"), "기존 지원자 조회 진입 가능");
      } else {
        assert.equal(section(), null, "확인된 인증·회원 변경은 전체 숨김");
        assert.equal($(".farm-employer-job-detail"), null);
        assert.ok(byText(container, "button", "로그인 상태 확인"));
      }
      assert.equal(closeCalls(fx).length, 0);
      assert.equal(selectCalls(fx).length, 0);
    });
  }
});
