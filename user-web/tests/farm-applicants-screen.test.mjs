// FarmApplicants.tsx·useFarmApplicants.ts(날짜별 명단·필터·페이지·상세·연락처) 화면 단위 테스트(검증자 작성, 2026-12-01).
// React/jsdom + 모의 fetch. 창 포커스(document.hasFocus)·문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다.
// 운영 코드의 포커스 검사는 그대로 실행한다. 실제 브라우저의 포커스·탭 전환·bfcache 동작은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CONTACT_URL, DETAIL_URL, LIST_URL, MASKED, PHONE, POSTING, SCHEDULE, WORK_DATE, conditions, confirmationOf, contact, contactCalls,
  detail, detailCalls, item, listCalls, page, queryOf } from "./farm-applicants-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmApplicants } = await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicants.tsx");

const ME_URL = "/api/farm/auth/me";
const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, root, container, session, focused, visibility, clipboard, checks, backs;
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(props = {}) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(FarmApplicants, { memberId: EMPLOYER.id, postingId: POSTING, scheduleId: SCHEDULE, workDate: WORK_DATE,
    onBack: () => backs++, onCheckSession: () => checks++, ...props })); });
  await settle();
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const cards = () => [...container.querySelectorAll(".farm-management-applicant")];
const filter = label => press([...container.querySelectorAll(".farm-applicant-filters button")].find(b=>b.textContent===label));
const contactButton = () => byText(container, ".farm-applicant-contact button", "전체 연락처 조회") ?? byText(container, ".farm-applicant-contact button", "연락처 확인 중");
async function windowEvent(name) { let snapshot; await act(async () => { window.dispatchEvent(new window.Event(name)); snapshot = text(); }); await settle(); return snapshot; }
async function hide() { let snapshot; visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); snapshot = text(); }); await settle(); return snapshot; }
async function pageEvent(name, persisted = true) {
  let snapshot;
  await act(async () => { const e = new window.Event(name); Object.defineProperty(e, "persisted", { value: persisted }); window.dispatchEvent(e); snapshot = text(); });
  await settle(); return snapshot;
}
async function openDetail(n = 1, body = detail(n)) {
  fx.on("GET", DETAIL_URL(100 + n), json(200, body));
  await press(cards().find(c => c.textContent.includes("가상 지원자 " + n)));
}
const listOk = (items = [item(1), item(2)], extra) => fx.always("GET", LIST_URL(), () => json(200, page(items, extra)));
// 전체 번호가 URL·저장소·로그·클립보드·tel 링크에 남지 않았는지
function assertNoLeak(phone) {
  assert.ok(!location.href.includes(phone));
  for (const store of [localStorage, sessionStorage]) for (const key of Object.keys(store)) assert.ok(!String(store.getItem(key)).includes(phone), key);
  assert.ok(!logs.lines.some(l => l.includes(phone)), "콘솔 로그");
  assert.equal(clipboard.length, 0, "클립보드");
  assert.equal(container?.querySelector?.('a[href^="tel:"]') ?? null, null, "전화 링크");
}

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([15000]); logs = captureConsole(); session = EMPLOYER; checks = 0; backs = 0;
  localStorage.clear(); sessionStorage.clear();
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  focused = true; visibility = "visible"; clipboard = [];
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => focused });
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  Object.defineProperty(navigator, "clipboard", { configurable: true, value: { writeText: v => { clipboard.push(v); return Promise.resolve(); } } });
});
afterEach(async () => {
  if (root) await unmount();
  clock.restore(); logs.restore();
  delete document.hasFocus; delete document.visibilityState; delete navigator.clipboard;
  assert.deepEqual(fx.calls.filter(c => c.method !== "GET").map(c => c.method + " " + c.url), [], "쓰기 요청 없음");
  assert.ok(!fx.calls.some(c => c.url.includes("/csrf")), "CSRF 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("목록·필터·페이지", () => {
  test("기본 지원 대기·20명 조회, 조회 중 안내 → 서버 순서대로 이름·마스킹 번호·지원일시·회차, 정원·확정·남은 자리와 이번 페이지 인원 구분", async () => {
    const reply = deferred(); fx.on("GET", LIST_URL(), reply.promise);
    await render();
    assert.match(text(), /지원자 명단을 불러오고 있어요/);
    assert.ok(!/선택한 상태의 지원자가 없어요/.test(text()));
    assert.deepEqual(queryOf(listCalls(fx)[0]), { status: "ALL", limit: "20" });
    assert.equal(byText(container, ".farm-applicant-filters button", "전체").getAttribute("aria-pressed"), "true");
    reply.resolve(json(200, page([item(2, { appliedAt: "2026-12-01T05:00:00Z" }), item(1, { appliedAt: "2026-12-01T01:00:00Z" })]))); await settle();
    assert.deepEqual(cards().map(c => c.querySelector("strong").textContent), ["가상 지원자 2", "가상 지원자 1"], "서버 순서 유지(재정렬 없음)");
    assert.ok(cards()[0].textContent.includes(MASKED(2)) && cards()[0].textContent.includes("1회차"));
    assert.ok(cards()[1].textContent.includes("지원일시: 2026. 12. 1."));
    assert.deepEqual([...container.querySelectorAll(".farm-date-applicant-counts dd")].map(x=>x.textContent),["3명","1명","2명"]);
    assert.equal(container.textContent.includes("이번 페이지"),false);
    assert.ok(!text().includes(PHONE(1)) && !text().includes(PHONE(2)), "목록에 전체 번호 없음");
  });
  test("실제 빈 명단은 빈 안내, 조회 실패는 오류·다시 조회(빈 명단·0명으로 바꾸지 않음)", async () => {
    fx.on("GET", LIST_URL(), json(500, {}));
    await render();
    assert.ok($("[role=alert]"));
    assert.ok(!/선택한 상태의 지원자가 없어요|이번 페이지 0명/.test(text()));
    fx.on("GET", LIST_URL(), json(200, page([])));
    await press(byText(container, "[role=alert] button", "다시 조회"));
    assert.match(text(), /선택한 상태의 지원자가 없어요/);
    assert.equal(container.textContent.includes("이번 페이지"),false);
  });
  test("필터 전체·선정·미선정·지원 대기와 조회 인원 변경은 각각 처음 페이지부터 조회", async () => {
    listOk([item(1)], { hasMore: true, nextCursor: "c-2" });
    fx.on("GET", LIST_URL({ cursor: "c-2" }), json(200, page([item(3)])));
    await render();
    await press(byText(container, "button", "다음 페이지"));
    for (const [label, status] of [["전체", "ALL"], ["선정", "SELECTED"], ["미선정", "NOT_SELECTED"], ["지원 대기", "PENDING"]]) {
      const target = item(4, status === "SELECTED" ? {status:"SELECTED",workStatus:"CONFIRMED",assignmentId:9} : status === "NOT_SELECTED" ? {status:"NOT_SELECTED",workStatus:"NOT_SELECTED",canViewContact:false,notSelectedReasonCode:"RECRUITMENT_CLOSED"} : {});
      fx.on("GET", LIST_URL({ status }), json(200, page([target])));
      await filter(label);
      assert.deepEqual(queryOf(listCalls(fx).at(-1)), { status, limit: "20" }, label);
      assert.deepEqual(cards().map(c=>c.querySelector("strong").textContent),["가상 지원자 4"]);
      assert.equal(container.querySelector("[role=alert]"),null);
    }
    fx.on("GET", LIST_URL({ status: "PENDING", limit: 100 }), json(200, page([item(1)])));
    await act(async () => { const s = $(".farm-query-caption select"); s.value = "100"; s.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle();
    assert.deepEqual(queryOf(listCalls(fx).at(-1)), { status: "PENDING", limit: "100" });
    assert.deepEqual(cards().map(c=>c.querySelector("strong").textContent),["가상 지원자 1"]);
    assert.equal(container.querySelector("[role=alert]"),null);
    assert.deepEqual([...$(".farm-query-caption select").options].map(o => o.value), ["20", "50", "100"]);
  });
  test("다음 페이지는 그 페이지로 이동(이전 페이지와 합치지 않음), 처음부터 새로 조회는 커서 없이", async () => {
    listOk([item(1), item(2)], { hasMore: true, nextCursor: "c-2" });
    fx.on("GET", LIST_URL({ cursor: "c-2" }), json(200, page([item(3)])));
    await render();
    await press(byText(container, "button", "다음 페이지"));
    assert.deepEqual(queryOf(listCalls(fx).at(-1)), { status: "ALL", limit: "20", cursor: "c-2" });
    assert.deepEqual(cards().map(c => c.querySelector("strong").textContent), ["가상 지원자 3"]);
    assert.equal(container.textContent.includes("이번 페이지"),false);
    assert.equal(byText(container, "button", "다음 페이지"), undefined);
    await press(byText(container, "button", "지원자 새로고침"));
    assert.deepEqual(queryOf(listCalls(fx).at(-1)), { status: "ALL", limit: "20" });
    assert.equal(cards().length, 2);
  });
  test("INVALID_CURSOR → 안내 후 다시 조회하면 처음 페이지부터", async () => {
    listOk([item(1)], { hasMore: true, nextCursor: "c-2" });
    fx.on("GET", LIST_URL({ cursor: "c-2" }), json(400, { code: "INVALID_CURSOR" }));
    await render();
    await press(byText(container, "button", "다음 페이지"));
    assert.match($("[role=alert]").textContent, /처음부터 다시 조회/);
    await press(byText(container, "[role=alert] button", "다시 조회"));
    assert.deepEqual(queryOf(listCalls(fx).at(-1)), { status: "ALL", limit: "20" });
    assert.equal(cards().length, 1);
  });
  test("이전 조건의 늦은 응답(중단 무시)은 새 필터 결과를 덮지 않음", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", LIST_URL(), late.promise);
    fx.on("GET", LIST_URL({ status: "PENDING" }), json(200, page([item(5)])));
    await render();
    await filter("지원 대기");
    late.resolve(json(200, page([item(1)]))); await settle();
    assert.deepEqual(cards().map(c => c.querySelector("strong").textContent), ["가상 지원자 5"]);
    assert.equal(listCalls(fx)[0].signal.aborted, true);
  });
  test("시간대 미확인 과거 시각은 추정 변환하지 않고 원문과 안내 표시, 미등록·형식 이상 번호는 안내만", async () => {
    listOk([item(1, { appliedAt: null, legacyAppliedAt: "2025-03-01T09:30:00", appliedTimeBasis: "LEGACY_LOCAL_UNKNOWN_ZONE" }),
      item(2, { phoneState: "NOT_REGISTERED", maskedPhone: null }), item(3, { phoneState: "INVALID_FORMAT", maskedPhone: null })]);
    await render();
    assert.ok(cards()[0].textContent.includes("2025-03-01 09:30:00 (기존 기록 · 시간대 미확인)"));
    assert.ok(cards()[1].textContent.includes("연락처 미등록"));
    assert.ok(cards()[2].textContent.includes("연락처 형식 확인 필요"));
    assert.ok(!/010-\d{4}-\d{4}|010\d{8}/.test(text()), "가상 번호로 보완하지 않음");
  });
  test("목록 세션 오류(401) → 로그인 상태 확인만 표시, 명단 없음", async () => {
    fx.on("GET", LIST_URL(), json(401, {}));
    await render();
    assert.equal(cards().length, 0);
    await press(byText(container, "button", "로그인 상태 확인"));
    assert.equal(checks, 1);
  });
  test("조회 중 응답 뒤 계정이 바뀌면 명단을 표시하지 않음", async () => {
    fx.on("GET", LIST_URL(), () => { session = { ...EMPLOYER, id: 2003 }; return json(200, page([item(1)])); });
    await render();
    assert.equal(cards().length, 0);
    assert.ok(byText(container, "button", "로그인 상태 확인"));
  });
  test("pagehide 중 늦은 목록 응답 무시, pageshow(persisted)에서 새로 조회", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", LIST_URL(), late.promise);
    await render();
    await pageEvent("pagehide");
    late.resolve(json(200, page([item(1)]))); await settle();
    assert.equal(cards().length, 0);
    fx.on("GET", LIST_URL(), json(200, page([item(2)])));
    await pageEvent("pageshow", true);
    assert.deepEqual(cards().map(c => c.querySelector("strong").textContent), ["가상 지원자 2"]);
  });
  test("중복 복귀 링크와 조회 버튼 대신 상단 새로고침 아이콘 제공", async () => { listOk(); await render(); assert.equal(container.querySelector(".farm-date-applicant-back").textContent,"‹"); assert.equal(byText(container,"button","처음부터 새로 조회"),undefined); assert.ok(container.querySelector('[aria-label="지원자 새로고침"]')); });
});

describe("상세·조건 비교", () => {
  test("선택한 지원 ID만 조회, 이름·마스킹 번호·회차·지원 번호·조건 버전·최신 조건 확인 일시 표시", async () => {
    listOk(); await render();
    await openDetail(2, detail(2, { latestTermsVersion: 2, conditionComparisonStatus: "CHANGED",
      conditionConfirmation: confirmationOf({ latestTermsConfirmed: true, acknowledgementId: 7, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-02T03:00:00Z" }) }));
    assert.deepEqual(detailCalls(fx).map(c => c.url), [DETAIL_URL(102)]);
    const article = $(".farm-applicant-detail").textContent;
    for (const part of ["가상 지원자 2", "지원 대기 · 1회차 · 지원 번호 102", "연락처: " + MASKED(2), "지원 당시 조건 버전 1 · 최신 버전 2", "조건 변경 · 최신 조건 확인됨", "최신 조건 확인일시"]) {
      assert.ok(article.includes(part), part);
    }
    assert.equal(cards().length, 0, "상세 중 목록 숨김");
  });
  test("지원 당시·최신 조건 구분, 변경 항목 표시, 비교 불가·부분 기록 안내, null 과거 값을 최신 값으로 채우지 않음", async () => {
    listOk(); await render();
    await openDetail(1, detail(1, { conditionComparisonStatus: "UNKNOWN", changedFields: ["dailyWage"], unavailableComparisonFields: ["workGroupId"], comparisonComplete: false,
      appliedConditions: conditions({ availability: "PARTIAL", dailyWage: 110000, workGroupId: null, unavailableFields: ["workGroupId"] }),
      latestConditions: conditions({ dailyWage: 130000 }) }));
    const article = $(".farm-applicant-detail").textContent;
    assert.ok(article.includes("일부 조건 비교 불가"));
    assert.ok(article.includes("확인할 수 없는 기록이 있어 조건이 모두 같다고 판단할 수 없어요"));
    assert.ok(article.includes("변경 항목: 일급"));
    assert.ok(article.includes("비교 불가: 작업군"));
    const panels = [...container.querySelectorAll(".farm-application-conditions")];
    assert.deepEqual(panels.map(p => p.querySelector("h3").textContent), ["지원 당시 조건", "최신 모집 조건"]);
    assert.ok(panels[0].textContent.includes("일부 과거 기록을 확인할 수 없어요. 최신 조건으로 보완하지 않아요."));
    assert.ok(panels[0].textContent.includes("110,000") && !panels[0].textContent.includes("130,000"));
    assert.ok(panels[1].textContent.includes("130,000"));
    assert.ok(panels[0].querySelector(".farm-condition-changed"), "변경 항목 강조");
    const groupRow = [...panels[0].querySelectorAll("div")].find(d => d.querySelector("dt")?.textContent.startsWith("작업군"));
    assert.equal(groupRow.querySelector("dd").textContent, "기록 확인 불가");
  });
  test("확정 약정·완료일자·변경 발생 시각 표시, 약정 null은 '확인 불가'로 두고 최신 값으로 채우지 않음, 미선정 사유", async () => {
    const agreed = { ...conditions({ dailyWage: null }) }; delete agreed.description; delete agreed.headcount;
    listOk([]); fx.always("GET", LIST_URL({ status: "SELECTED" }), () => json(200, page([item(1, { status: "SELECTED", workStatus: "COMPLETED", assignmentId: 9 })])));
    await render(); await filter("선정");
    await openDetail(1, detail(1, { status: "SELECTED", assignment: { assignmentId: 9, confirmedAt: "2026-12-02T01:00:00Z", completedAt: "2026-12-20T09:00:00Z",
      agreedConditions: agreed, change: { changeType: "EARLY_ENDED", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: null,
        effectiveAt: "2026-12-20T05:00:00Z", recordedAt: "2026-12-20T05:01:00Z", updatedAt: "2026-12-20T05:01:00Z" } } }));
    const article = $(".farm-applicant-detail").textContent;
    for (const part of ["확정 근무", "확정일시:", "완료일자:", "조기 종료 · 발생일시"]) assert.ok(article.includes(part), part);
    const agreedPanel = [...container.querySelectorAll(".farm-application-conditions")].find(p => p.querySelector("h3").textContent === "확정 당시 약정 조건");
    const wage = [...agreedPanel.querySelectorAll("div")].find(d => d.querySelector("dt").textContent.startsWith("일급"));
    assert.ok(!wage.querySelector("dd").textContent.includes("120,000"), "약정 일급을 최신 일급으로 채우지 않음");
    assert.ok(![...agreedPanel.querySelectorAll("dt")].some(dt => dt.textContent.startsWith("모집 인원")), "약정에 현재 정원 없음");
  });
  test("미선정 사유 코드 표시, 알 수 없는 코드는 확인 필요", async () => {
    fx.always("GET", LIST_URL({ status: "NOT_SELECTED" }), () => json(200, page([item(1, { status: "NOT_SELECTED", workStatus: "NOT_SELECTED", canViewContact: false, notSelectedReasonCode: "RECRUITMENT_CLOSED" })])));
    listOk(); await render(); await filter("미선정");
    await openDetail(1, detail(1, { status: "NOT_SELECTED", canViewContact: false, notSelectedReasonCode: "RECRUITMENT_CLOSED" }));
    assert.ok($(".farm-applicant-detail").textContent.includes("미선정 사유: 모집 마감"));
  });
  test("상세 404·실패 → 안내와 다시 조회, 다시 조회 성공 시 표시", async () => {
    listOk(); await render();
    fx.on("GET", DETAIL_URL(101), json(404, { code: "NOT_FOUND" }));
    await press(cards()[0]);
    assert.match($("[role=alert]").textContent, /찾을 수 없어요/);
    fx.on("GET", DETAIL_URL(101), json(200, detail(1)));
    await press(byText(container, "[role=alert] button", "다시 조회"));
    assert.ok($(".farm-applicant-detail"));
    assert.equal(detailCalls(fx).length, 2);
  });
  test("상세 응답에 섞인 전체 번호는 화면에 나오지 않음, 선정 등 쓰기 버튼 없음", async () => {
    listOk(); await render();
    await openDetail(1, { ...detail(1), phone: PHONE(1) });
    assert.ok(!text().includes(PHONE(1)));
    assert.ok(![...container.querySelectorAll("button")].some(b => /선정하기|선정 처리|미선정 처리|재확인 요청|지원 취소/.test(b.textContent)));
    assert.match(text(), /이 화면은 조회만 제공해요\. 조건 재확인은 근로자가 내 지원 상세에서 직접 진행해요\./);
  });
  test("'지원자 목록으로' → 상세 제거·목록 재조회", async () => {
    listOk(); await render(); await openDetail(1);
    const before = listCalls(fx).length;
    await press(byText(container, "button", "지원자 목록으로"));
    assert.equal($(".farm-applicant-detail"), null);
    assert.equal(listCalls(fx).length, before + 1);
    assert.equal(cards().length, 2);
  });
});

describe("연락처: 권한·표시·개인정보", () => {
  test("canViewContact=false면 조회 버튼·요청 없음", async () => {
    listOk([item(1, { canViewContact: false })]); await render();
    await openDetail(1, detail(1, { canViewContact: false }));
    assert.equal(contactButton(), undefined);
    assert.match($(".farm-applicant-contact").textContent, /현재 상태에서는 전체 연락처를 확인할 수 없어요/);
    assert.deepEqual(contactCalls(fx), []);
  });
  test("활성 창에서 클릭 → /me·연락처·/me 뒤 전체 번호 표시, URL·저장소·로그·클립보드·전화 링크에 남지 않음, 숨기기로 제거", async () => {
    listOk(); await render(); await openDetail(1);
    fx.on("GET", CONTACT_URL(101), json(200, contact(1)));
    const before = fx.calls.length;
    await press(contactButton());
    assert.deepEqual(fx.calls.slice(before).map(c => c.url), [ME_URL, CONTACT_URL(101), ME_URL]);
    assert.ok(text().includes(PHONE(1)));
    assertNoLeak(PHONE(1));
    await press(byText(container, "button", "연락처 숨기기"));
    assert.ok(!text().includes(PHONE(1)));
  });
  test("창 포커스가 없거나 문서가 숨김이면 클릭해도 요청하지 않고 안내", async () => {
    listOk(); await render(); await openDetail(1);
    focused = false;
    await press(contactButton());
    assert.match($(".farm-applicant-contact").textContent, /이 창으로 돌아온 뒤 연락처 조회를 다시 눌러 주세요/);
    focused = true; visibility = "hidden";
    await press(contactButton());
    assert.deepEqual(contactCalls(fx), []);
  });
  test("빠른 중복 클릭은 연락처 요청 1회", async () => {
    listOk(); await render(); await openDetail(1);
    const reply = deferred(); fx.on("GET", CONTACT_URL(101), reply.promise);
    await act(async () => { click(contactButton()); click(contactButton()); }); await settle();
    assert.equal(contactButton().disabled, true);
    reply.resolve(json(200, contact(1))); await settle();
    assert.equal(contactCalls(fx).length, 1);
  });
  test("미등록·형식 이상 번호는 안내만, 번호를 만들어 표시하지 않음", async () => {
    listOk(); await render(); await openDetail(1);
    fx.on("GET", CONTACT_URL(101), json(200, contact(1, { phone: null, phoneState: "NOT_REGISTERED" })));
    await press(contactButton());
    assert.match($(".farm-applicant-contact").textContent, /등록된 연락처가 없어요/);
    assert.ok(!/\d{10,11}/.test($(".farm-applicant-contact").textContent));
  });
  test("CONTACT_ACCESS_DENIED → 로그아웃 처리 없이 상세 재조회 안내, 누르면 상세 다시 조회", async () => {
    listOk(); await render(); await openDetail(1);
    fx.on("GET", CONTACT_URL(101), json(403, { code: "CONTACT_ACCESS_DENIED" }));
    await press(contactButton());
    assert.match($(".farm-applicant-contact [role=alert]").textContent, /상세를 새로 조회/);
    assert.equal(byText(container, "button", "로그인 상태 확인"), undefined);
    assert.equal(checks, 0);
    fx.on("GET", DETAIL_URL(101), json(200, detail(1, { status: "PENDING", canViewContact: false })));
    await press(byText(container, ".farm-applicant-contact [role=alert] button", "다시 조회"));
    assert.equal(detailCalls(fx).length, 2);
    assert.match($(".farm-applicant-contact").textContent, /현재 상태에서는 전체 연락처를 확인할 수 없어요/);
  });
  test("연락처 조회에서 세션이 바뀌면(401) 명단 전체를 로그인 확인으로 전환", async () => {
    listOk(); await render(); await openDetail(1);
    fx.on("GET", CONTACT_URL(101), json(401, {}));
    await press(contactButton());
    assert.equal($(".farm-applicant-detail"), null);
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    assert.ok(!text().includes("가상 지원자 1"));
  });
});

describe("연락처: 포커스 이탈·늦은 응답", () => {
  async function ready() { listOk(); await render(); await openDetail(1); }
  async function shown() {
    await ready();
    fx.on("GET", CONTACT_URL(101), json(200, contact(1)));
    await press(contactButton());
    assert.ok(text().includes(PHONE(1)));
  }
  test("클릭 직후 최초 /me 대기 → blur → 늦은 성공: 연락처 GET 없음, 번호 없음, 버튼 다시 사용 가능", async () => {
    await ready();
    const meLate = lateIgnoringAbort(); fx.on("GET", ME_URL, meLate.promise);
    await press(contactButton());
    focused = false; await windowEvent("blur");
    meLate.resolve(json(200, EMPLOYER)); await settle();
    assert.deepEqual(contactCalls(fx), []);
    assert.ok(!text().includes(PHONE(1)));
    assert.equal(contactButton().disabled, false);
  });
  test("연락처 GET 대기 → blur → 늦은 성공: 번호를 표시하지 않음", async () => {
    await ready();
    const late = lateIgnoringAbort(); fx.on("GET", CONTACT_URL(101), late.promise);
    await press(contactButton());
    assert.equal(contactCalls(fx).length, 1);
    focused = false; await windowEvent("blur");
    assert.equal(contactCalls(fx)[0].signal.aborted, true);
    late.resolve(json(200, contact(1))); await settle();
    assert.ok(!text().includes(PHONE(1)));
  });
  test("연락처 응답 뒤 마지막 /me 대기 → blur → 늦은 성공: 번호를 표시하지 않음", async () => {
    await ready();
    fx.on("GET", CONTACT_URL(101), json(200, contact(1)));
    let meCount = 0; const meLate = lateIgnoringAbort();
    fx.always("GET", ME_URL, () => (++meCount === 2 ? meLate.promise : json(200, session)));
    await press(contactButton());
    assert.equal(contactCalls(fx).length, 1);
    focused = false; await windowEvent("blur");
    meLate.resolve(json(200, EMPLOYER)); await settle();
    assert.ok(!text().includes(PHONE(1)));
  });
  for (const [label, leave] of [["blur", () => { focused = false; return windowEvent("blur"); }], ["visibilitychange(hidden)", () => hide()], ["pagehide", () => pageEvent("pagehide")]]) {
    test(`전체 번호 표시 후 ${label} → 이벤트 처리 즉시 번호 제거, 돌아와도 자동 재조회 없음`, async () => {
      await shown();
      const immediately = await leave();
      assert.ok(!immediately.includes(PHONE(1)), "같은 이벤트 처리 안에서 DOM 제거");
      assert.ok(!text().includes(PHONE(1)));
      const count = contactCalls(fx).length;
      focused = true; visibility = "visible";
      await windowEvent("focus");
      await pageEvent("pageshow", true);
      assert.equal(contactCalls(fx).length, count, "자동 재조회 없음");
      assert.ok(!text().includes(PHONE(1)));
    });
  }
  test("다시 보려면 활성 화면에서 명시적으로 클릭", async () => {
    await shown();
    focused = false; await windowEvent("blur");
    focused = true; await windowEvent("focus");
    fx.on("GET", CONTACT_URL(101), json(200, contact(1)));
    await press(contactButton());
    assert.ok(text().includes(PHONE(1)));
    assert.equal(contactCalls(fx).length, 2);
  });
  test("연락처 대기 중 목록으로 이동(상세 변경) → 늦은 응답이 번호를 표시하지 않음", async () => {
    await ready();
    const late = lateIgnoringAbort(); fx.on("GET", CONTACT_URL(101), late.promise);
    await press(contactButton());
    await press(byText(container, "button", "지원자 목록으로"));
    await openDetail(2);
    late.resolve(json(200, contact(1))); await settle();
    assert.ok(!text().includes(PHONE(1)));
  });
  test("연락처 대기 중 다른 날짜로 변경·회원 변경·언마운트 → 늦은 응답 무시, 경고 없음", async () => {
    await ready();
    const late = lateIgnoringAbort(); fx.on("GET", CONTACT_URL(101), late.promise);
    await press(contactButton());
    fx.always("GET", LIST_URL({ schedule: 12 }), () => json(200, page([item(1)], { workScheduleId: 12, workDate: "2026-12-21" })));
    await render({ scheduleId: 12, workDate: "2026-12-21", key: "s12" });
    late.resolve(json(200, contact(1))); await settle();
    assert.ok(!text().includes(PHONE(1)));
    assert.equal($(".farm-applicant-detail"), null, "다른 날짜에 이전 상세 없음");
    // 회원 변경
    const late2 = lateIgnoringAbort();
    await render({ key: "m1" }); await openDetail(1); fx.on("GET", CONTACT_URL(101), late2.promise);
    await press(contactButton());
    session = OTHER; listOk();
    await render({ memberId: OTHER.id, key: "m2" });
    late2.resolve(json(200, contact(1))); await settle();
    assert.ok(!text().includes(PHONE(1)));
    // 언마운트
    session = EMPLOYER;
    await render({ key: "u1" }); await openDetail(1);
    const late3 = lateIgnoringAbort(); fx.on("GET", CONTACT_URL(101), late3.promise);
    await press(contactButton());
    await unmount();
    late3.resolve(json(200, contact(1))); await flush(10);
  });
  test("이전 요청 무효화 → 새 요청 진행 중 이전 응답 도착 → 새 요청 상태 유지 → 새 응답만 표시", async () => {
    await ready();
    const first = lateIgnoringAbort(), second = deferred();
    fx.on("GET", CONTACT_URL(101), first.promise); fx.on("GET", CONTACT_URL(101), second.promise);
    await press(contactButton());
    focused = false; await windowEvent("blur");
    focused = true; await windowEvent("focus");
    await press(contactButton());
    assert.equal(contactCalls(fx).length, 2);
    first.resolve(json(200, contact(1, { phone: "01099990000" }))); await settle();
    assert.ok(!text().includes("01099990000"), "이전 응답 미표시");
    assert.equal(contactButton().disabled, true, "이전 요청의 finally가 새 요청의 진행 상태를 끄지 않음");
    second.resolve(json(200, contact(1))); await settle();
    assert.ok(text().includes(PHONE(1)));
    assert.ok(!text().includes("01099990000"));
  });
  test("pagehide 뒤 pageshow(persisted) 복원: 목록·상세는 다시 조회해도 번호는 자동 조회하지 않음", async () => {
    await shown();
    const count = contactCalls(fx).length;
    await pageEvent("pagehide");
    fx.on("GET", DETAIL_URL(101), json(200, detail(1)));
    await pageEvent("pageshow", true);
    assert.equal(contactCalls(fx).length, count);
    assert.ok(!text().includes(PHONE(1)));
  });
});


// PR #75 P2: 일반 탭 전환 뒤에도 현재 세션을 확인하기 전에는 캐시를 다시 표시하지 않는다.
describe("탭 복귀 시 지원자 자료 보호", () => {
  async function returnVisible() {
    visibility = "visible"; focused = true;
    await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); window.dispatchEvent(new window.Event("focus")); });
    await settle();
  }
  for (const surface of ["목록", "상세"]) {
    for (const change of ["로그아웃", "다른 고용주"]) {
      test(surface + " 조회 후 다른 탭에서 " + change + ": 복귀 직후·세션 확인 뒤 이전 자료 없음", async () => {
        listOk([item(1)]); await render();
        if (surface === "상세") await openDetail(1);
        assert.ok(text().includes("가상 지원자 1"));
        const immediately = await hide();
        assert.ok(!immediately.includes("가상 지원자 1") && !immediately.includes(MASKED(1)), "숨김 이벤트 안에서 개인정보 제거");
        assert.equal($(".farm-applicant-detail"), null);
        session = change === "로그아웃" ? null : OTHER;
        const gate = deferred();
        fx.always("GET", ME_URL, () => gate.promise.then(() => session ? json(200, session) : json(401, {})));
        await returnVisible();
        assert.ok(!text().includes("가상 지원자 1") && !text().includes(MASKED(1)), "현재 세션 확인 대기 중 기존 자료 없음");
        gate.resolve(); await settle();
        assert.ok(!text().includes("가상 지원자 1") && !text().includes(MASKED(1)), "다른 세션 확인 뒤에도 기존 자료 없음");
        assert.equal($(".farm-applicant-detail"), null);
        await press(byText(container, "button", "로그인 상태 확인"));
        assert.equal(checks, 1);
      });
    }
    test(surface + "에서 같은 고용주로 복귀: 새 조회가 완료된 뒤에만 자료 복구", async () => {
      listOk([item(1)]); await render();
      if (surface === "상세") await openDetail(1);
      await hide();
      const gate = deferred();
      fx.always("GET", ME_URL, () => gate.promise.then(() => json(200, EMPLOYER)));
      if (surface === "상세") fx.on("GET", DETAIL_URL(101), json(200, detail(1, { name: "새로 조회한 지원자" })));
      else fx.always("GET", LIST_URL(), () => json(200, page([item(2)])));
      const before = surface === "상세" ? detailCalls(fx).length : listCalls(fx).length;
      await returnVisible();
      assert.ok(!text().includes("가상 지원자 1"));
      assert.equal($(".farm-applicant-detail"), null, "확인 대기 중 상세 없음");
      gate.resolve(); await settle();
      assert.ok(text().includes(surface === "상세" ? "새로 조회한 지원자" : "가상 지원자 2"));
      assert.equal(surface === "상세" ? detailCalls(fx).length : listCalls(fx).length, before + 1, "visibility·focus가 겹쳐도 조회 1회");
      assert.deepEqual(contactCalls(fx), [], "전체 연락처는 자동 복구하지 않음");
    });
  }
  test("숨김 전 시작한 늦은 목록 응답은 복귀 후 새 결과를 덮지 않음", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", LIST_URL(), late.promise);
    await render(); await hide();
    fx.on("GET", LIST_URL(), json(200, page([item(2)])));
    await returnVisible();
    late.resolve(json(200, page([item(1)]))); await settle();
    assert.deepEqual(cards().map(c => c.querySelector("strong").textContent), ["가상 지원자 2"]);
    assert.equal(listCalls(fx)[0].signal.aborted, true);
  });
  test("복귀 시 세션 조회 실패에도 기존 자료를 복구하지 않고 다시 조회 경로 유지", async () => {
    listOk([item(1)]); await render(); await hide();
    fx.on("GET", ME_URL, json(500, {}));
    await returnVisible();
    assert.ok(!text().includes("가상 지원자 1") && !text().includes(MASKED(1)));
    assert.ok($("[role=alert]"));
    await press(byText(container, "[role=alert] button", "다시 조회"));
    assert.equal(cards().length, 1);
  });
});

describe("재확인 시각의 버전 구분", () => {
  test("버전 2 재확인 후 최신 버전 3: 재확인 필요와 과거 버전의 확인일시를 함께 표시", async () => {
    listOk(); await render();
    await openDetail(1, detail(1, { latestTermsVersion: 3, conditionComparisonStatus: "CHANGED",
      conditionConfirmation: confirmationOf({ latestTermsConfirmed: false, confirmedTermsVersion: 2,
        acknowledgementId: 7, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-02T03:00:00Z" }) }));
    const article = $(".farm-applicant-detail").textContent;
    assert.ok(article.includes("근로자 재확인 필요"));
    assert.ok(article.includes("최신 버전 3"));
    assert.ok(article.includes("버전 2 조건 확인일시: 2026. 12. 2."));
    assert.ok(!article.includes("최신 조건 확인일시"));
  });
});

// PR #75 P2 재검증 보완(검증자 작성, 2026-12-01). 위 회귀 테스트가 직접 다루지 않는 순서를 추가로 확인한다.
// 가시성·포커스는 테스트가 모의하고 afterEach에서 복구한다. 실제 브라우저의 탭 전환은 검증하지 않는다.
describe("PR #75 P2 재검증 보완: 탭 복귀", () => {
  async function returnVisible() {
    visibility = "visible"; focused = true;
    await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); window.dispatchEvent(new window.Event("focus")); });
    await settle();
  }
  const meCalls = () => fx.calls.filter(c => c.method === "GET" && c.url === ME_URL).length;
  test("visibilitychange·focus·pageshow(persisted)가 연이어 와도 목록 조회와 세션 확인 횟수는 첫 조회 1회분과 같음", async () => {
    listOk([item(1)]);
    const me0 = meCalls(); await render();
    const mePerRead = meCalls() - me0, list0 = listCalls(fx).length;
    assert.ok(mePerRead >= 1, "조회마다 세션 확인");
    await hide();
    const me1 = meCalls();
    await returnVisible();
    await pageEvent("pageshow", true);
    await act(async () => { window.dispatchEvent(new window.Event("focus")); }); await settle();
    assert.equal(listCalls(fx).length, list0 + 1, "목록 조회 1회");
    assert.equal(meCalls() - me1, mePerRead, "세션 확인도 조회 1회분");
    assert.ok(text().includes("가상 지원자 1"));
  });
  test("숨김 없이 focus만 오면(창 전환) 다시 조회하지 않음", async () => {
    listOk([item(1)]); await render();
    const list0 = listCalls(fx).length;
    focused = false; await windowEvent("blur");
    focused = true; await windowEvent("focus");
    assert.equal(listCalls(fx).length, list0);
    assert.ok(text().includes("가상 지원자 1"));
  });
  test("숨김 전 시작한 상세 조회의 늦은 응답(중단 무시)은 다른 고용주로 복귀한 뒤에도 표시하지 않음", async () => {
    listOk([item(1)]); await render();
    const late = lateIgnoringAbort(); fx.on("GET", DETAIL_URL(101), late.promise);
    await press(cards()[0]);
    await hide();
    session = OTHER;
    await returnVisible();
    late.resolve(json(200, detail(1, { name: "늦은 상세 지원자" }))); await settle();
    assert.ok(!text().includes("늦은 상세 지원자") && !text().includes("가상 지원자 1") && !text().includes(MASKED(1)));
    assert.equal($(".farm-applicant-detail"), null);
    assert.ok(detailCalls(fx)[0].signal.aborted, "숨김 때 상세 조회 중단");
  });
  test("복귀 조회 중 다시 숨기면 그 조회 결과를 표시하지 않고, 다음 복귀의 새 조회 뒤에만 표시", async () => {
    listOk([item(1)]); await render(); await hide();
    const gate = deferred();
    fx.always("GET", ME_URL, () => gate.promise.then(() => json(200, EMPLOYER)));
    await returnVisible();
    const again = await hide();
    assert.ok(!again.includes("가상 지원자 1"));
    gate.resolve(); await settle();
    assert.ok(!text().includes("가상 지원자 1") && !text().includes(MASKED(1)), "숨김 중 늦게 끝난 복귀 조회 미표시");
    const beforeReturn = listCalls(fx).length;
    await returnVisible();
    assert.equal(listCalls(fx).length, beforeReturn + 1, "다음 복귀에서 새 목록 조회 1회");
    assert.ok(text().includes("가상 지원자 1"));
  });
  test("복귀 후 목록 조회 자체가 실패하면 기존 자료 없이 오류·다시 조회", async () => {
    listOk([item(1)]); await render(); await hide();
    fx.always("GET", LIST_URL(), () => json(500, {}));
    await returnVisible();
    assert.ok(!text().includes("가상 지원자 1") && !text().includes(MASKED(1)));
    assert.ok(byText(container, "[role=alert] button", "다시 조회"));
  });
  test("전체 번호 표시 중 탭 숨김 → 즉시 제거, 같은 고용주 복귀 뒤 상세는 복구돼도 번호·연락처 재조회 없음", async () => {
    listOk([item(1)]); await render(); await openDetail(1);
    fx.on("GET", CONTACT_URL(101), json(200, contact(1)));
    await press(contactButton());
    assert.ok(text().includes(PHONE(1)));
    const immediately = await hide();
    assert.ok(!immediately.includes(PHONE(1)) && !immediately.includes(MASKED(1)));
    fx.on("GET", DETAIL_URL(101), json(200, detail(1)));
    await returnVisible();
    assert.ok($(".farm-applicant-detail"), "상세는 새 조회로 복구");
    assert.ok(!text().includes(PHONE(1)), "전체 번호 자동 복구 없음");
    assert.equal(contactCalls(fx).length, 1, "연락처 재조회 없음");
    assertNoLeak(PHONE(1));
  });
});

describe("PR #75 P2 재검증 보완: 확인일시 버전 표시", () => {
  test("확인 버전 미상(null)이면 '과거 조건 확인일시 (버전 미확인)', 최신으로 표시하지 않음", async () => {
    listOk(); await render();
    await openDetail(1, detail(1, { latestTermsVersion: 3, conditionComparisonStatus: "CHANGED",
      conditionConfirmation: confirmationOf({ latestTermsConfirmed: false, confirmedTermsVersion: 2,
        acknowledgementId: 7, acknowledgedTermsVersion: null, acknowledgedAt: "2026-12-02T03:00:00Z" }) }));
    const article = $(".farm-applicant-detail").textContent;
    assert.ok(article.includes("과거 조건 확인일시 (버전 미확인): 2026. 12. 2."), article);
    assert.ok(!article.includes("최신 조건 확인일시"));
    assert.ok(article.includes("근로자 재확인 필요"));
  });
  test("확인 버전 = 최신 버전이면 '최신 조건 확인일시'만 표시(버전 표기 없음)", async () => {
    listOk(); await render();
    await openDetail(1, detail(1, { latestTermsVersion: 3, conditionComparisonStatus: "CHANGED",
      conditionConfirmation: confirmationOf({ latestTermsConfirmed: true, confirmedTermsVersion: 3,
        acknowledgementId: 7, acknowledgedTermsVersion: 3, acknowledgedAt: "2026-12-02T03:00:00Z" }) }));
    const article = $(".farm-applicant-detail").textContent;
    assert.ok(article.includes("최신 조건 확인일시: 2026. 12. 2."), article);
    assert.ok(!article.includes("버전 3 조건 확인일시") && !article.includes("과거 조건 확인일시"));
  });
  test("확인일시가 없으면 확인일시 줄 자체를 표시하지 않음", async () => {
    listOk(); await render();
    await openDetail(1, detail(1, { latestTermsVersion: 3, conditionComparisonStatus: "CHANGED",
      conditionConfirmation: confirmationOf({ latestTermsConfirmed: false, confirmedTermsVersion: 2 }) }));
    const article = $(".farm-applicant-detail").textContent;
    assert.ok(!/조건 확인일시/.test(article), article);
  });
});
