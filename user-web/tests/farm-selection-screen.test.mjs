// FarmApplicants.tsx 지원자 상세 + FarmApplicantSelection.tsx(선정 확인창·결과·미확정·세션 차단) 화면 단위 테스트(검증자 작성, 2026-12-01).
// React/jsdom + 모의 fetch. 창 포커스(document.hasFocus)·문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다.
// 실제 브라우저의 포커스·탭 전환·bfcache, 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CONTACT_URL, DETAIL_URL, LIST_URL, MASKED, PHONE, POSTING, SCHEDULE, WORK_DATE, conditions, confirmationOf, contact, contactCalls,
  detail, detailCalls, item, listCalls, page } from "./farm-applicants-support.mjs";
import { CSRF_URL, ME_URL, SELECT_TIMEOUT, SELECT_URL, flow, receiptBody, selectCalls } from "./farm-selection-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmApplicants } = await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicants.tsx");
const { useFarmSelection } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmSelection.ts");

let fx, clock, logs, root, container, session, focused, visibility, checks, changed, generation;
// App처럼 선정 기록 훅은 FarmApplicants 바깥(수명이 더 긴 곳)에 둔다. generation을 바꾸면 FarmApplicants만 다시 만든다(App의 재인증 후 재생성 흉내).
function Harness({ memberId, generation }) {
  const actions = useFarmSelection(memberId);
  return memberId === null ? null : h(FarmApplicants, { key: generation, memberId, postingId: POSTING, scheduleId: SCHEDULE, workDate: WORK_DATE,
    onBack: () => {}, onCheckSession: () => checks++, selectionActions: actions, onSelectionChanged: () => changed++ });
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, generation })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const cards = () => [...container.querySelectorAll(".farm-management-applicant")];
const dialog = () => $('[role=dialog][aria-label="근로자 선정 확인"]');
const selectButton = () => byText(container, ".farm-applicant-selection button", "이 근로자 선정");
const confirmButton = () => dialog() && byText(dialog(), "button", "선정 확정");
const selectionText = () => $('[aria-label="지원자 선정"]')?.textContent ?? "";
// 선정 확정 클릭 이후의 /me·CSRF·POST 순서만(목록·상세 조회의 /me는 제외)
const flowSince = mark => flow({ calls: fx.calls.slice(mark) });
const listOk = (items = [item(1), item(2)], extra) => fx.always("GET", LIST_URL(), () => json(200, page(items, extra)));
const detailOk = (n = 1, body = detail(n)) => fx.always("GET", DETAIL_URL(100 + n), () => json(200, body));
async function openDetail(n = 1) { await press(cards().find(c => c.textContent.includes("가상 지원자 " + n))); assert.ok($(".farm-applicant-detail"), "상세 표시: " + text().slice(0, 300)); }
async function ready(n = 1, body, listExtra) { listOk(undefined, listExtra); detailOk(n, body); await render(); await openDetail(n); }
async function openDialog() { await press(selectButton()); assert.ok(dialog(), "확인창"); }
async function hide() { let snapshot; visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); snapshot = text(); }); await settle(); return snapshot; }
async function returnVisible() {
  visibility = "visible"; focused = true;
  await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); window.dispatchEvent(new window.Event("focus")); });
  await settle();
}
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
const contactButton = () => byText(container, ".farm-applicant-contact button", "전체 연락처 조회");

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([SELECT_TIMEOUT, 15000]); logs = captureConsole();
  session = EMPLOYER; checks = 0; changed = 0; generation = 0; focused = true; visibility = "visible";
  localStorage.clear(); sessionStorage.clear();
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
  Object.defineProperty(document, "hasFocus", { configurable: true, value: () => focused });
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.hasFocus; delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 선정 기록 없음");
});

describe("확인창과 명시적 확정", () => {
  test("상세 → '이 근로자 선정' → 확인창에 이름·근무일·시간·일급·조건 버전, 확인창만으로는 요청 없음", async () => {
    await ready();
    assert.equal(selectButton().disabled, false);
    await openDialog();
    const d = dialog().textContent;
    for (const part of ["가상 지원자 1", WORK_DATE, "2026. 12. 20.", "오전 8:00", "오후 5:00", "일급 120,000원", "조건 버전 1"]) assert.ok(d.includes(part), part + " / " + d);
    assert.ok(!d.includes(PHONE(1)) && !d.includes(MASKED(1)), "확인창에 연락처 없음");
    assert.deepEqual(selectCalls(fx), []);
    assert.deepEqual(fx.calls.filter(c => c.url === CSRF_URL), [], "확인창 열기만으로 CSRF·/me 요청 없음");
  });
  test("돌아가기·바깥 클릭·Escape는 요청 없이 닫힘", async () => {
    await ready();
    await openDialog(); await press(byText(dialog(), "button", "돌아가기")); assert.equal(dialog(), null);
    await openDialog(); await press($(".modal-shade")); assert.equal(dialog(), null);
    await openDialog();
    await act(async () => { dialog().dispatchEvent(new window.KeyboardEvent("keydown", { key: "Escape", bubbles: true })); }); await settle();
    assert.equal(dialog(), null);
    assert.deepEqual(selectCalls(fx), []);
  });
  test("선정 확정 → /me·CSRF·/me·POST·/me 한 번, 신규 결과 안내, 상세 위치 유지, 상세·목록 재조회와 공고 집계 갱신 알림", async () => {
    await ready();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    const [details, lists] = [detailCalls(fx).length, listCalls(fx).length];
    await openDialog();
    const mark = fx.calls.length;
    await press(confirmButton());
    const seq = flowSince(mark);
    assert.deepEqual(seq.slice(0, 5), ["me", "csrf", "me", "POST", "me"], "선정 요청 순서(이후 /me는 성공 뒤 상세·목록 재조회의 세션 확인)");
    assert.deepEqual([seq.filter(x => x === "csrf").length, seq.filter(x => x === "POST").length], [1, 1]);
    assert.deepEqual(JSON.parse(selectCalls(fx)[0].init.body), { termsVersion: 1 });
    assert.match(selectionText(), /선정을 완료했어요/);
    assert.match(selectionText(), /확정 번호 7001 · 처리 당시 상태 근무 확정/);
    assert.match(selectionText(), /약정 버전 1/);
    assert.ok($(".farm-applicant-detail"), "상세 유지");
    assert.equal(detailCalls(fx).length, details + 1, "상세 재조회");
    assert.equal(listCalls(fx).length, lists + 1, "목록·정원 재조회");
    assert.equal(changed, 1, "공고 집계 갱신 알림");
    assert.equal(dialog(), null);
  });
  test("선정 확정 버튼 두 번 연속 클릭 → POST 1회", async () => {
    await ready();
    const reply = deferred(); fx.on("POST", SELECT_URL(), reply.promise);
    await openDialog();
    const button = confirmButton();
    await act(async () => { click(button); click(button); });
    await waitFor(() => selectCalls(fx).length === 1);
    assert.match(selectionText(), /로그인·선정 결과를 확인하고 있어요/);
    reply.resolve(json(201, receiptBody())); await settle();
    assert.equal(selectCalls(fx).length, 1);
  });
  test("확인창이 열린 뒤 상세가 새 조건 버전으로 바뀌면 이전 버전으로 확정하지 않음", async () => {
    await ready();
    await openDialog();
    detailOk(1, detail(1, { latestTermsVersion: 2, conditionConfirmation: confirmationOf({ confirmedTermsVersion: 2 }), latestConditions: conditions({ termsVersion: 2 }) }));
    await press(byText(container, ".farm-applicant-detail-host button", "상세 새로 조회"));
    // 상세를 다시 조회하는 동안 선정 영역이 내려가 이전 버전의 확인창도 사라진다. 새 상세에서는 새 버전으로 다시 확인창을 열어야 한다.
    assert.equal(dialog(), null, "이전 버전 확인창 제거");
    assert.deepEqual(selectCalls(fx), []);
    await openDialog();
    assert.match(dialog().textContent, /조건 버전 2/);
    fx.on("POST", SELECT_URL(), json(201, receiptBody(1, { agreedTermsVersion: 2 })));
    await press(confirmButton());
    assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body)), [{ termsVersion: 2 }]);
  });
});

describe("화면의 선정 가능 조건(최종 판단은 서버)", () => {
  const cases = [
    ["근로자 최신 조건 미확인", detail(1, { conditionConfirmation: confirmationOf({ latestTermsConfirmed: false }) }), undefined, /최신 조건을 재확인한 뒤/],
    ["모집 마감", detail(1), { recruitmentStatus: "CLOSED" }, /모집 중·일시중단인 날짜에서만/],
    ["정원 충족", detail(1), { remainingSlots: 0, confirmedCount: 3 }, /정원이 찼어요/],
    ["근무 시작 이후", detail(1, { latestConditions: conditions({ plannedStartAt: "2026-01-01T08:00:00+09:00", plannedEndAt: "2026-01-01T17:00:00+09:00" }) }), undefined, /시작 전까지만 선정/],
    ["미선정 지원자", detail(1, { status: "NOT_SELECTED", canViewContact: false, notSelectedReasonCode: "CAPACITY_FULL" }), undefined, /지원 대기자만/],
    ["작업군 누락", detail(1, { latestConditions: conditions({ workGroupId: null }) }), undefined, /공고 조건을 먼저 보완/],
  ];
  for (const [name, body, listExtra, reason] of cases) {
    test(name + " → '이 근로자 선정' 비활성·사유 안내, 요청 없음", async () => {
      await ready(1, body, listExtra);
      assert.equal(selectButton().disabled, true);
      assert.match(selectionText(), reason);
      await act(async () => { click(selectButton()); }); await settle();
      assert.equal(dialog(), null); assert.deepEqual(selectCalls(fx), []);
    });
  }
  test("일시중단(PAUSED) 날짜는 선정 가능", async () => {
    await ready(1, detail(1), { recruitmentStatus: "PAUSED" });
    assert.equal(selectButton().disabled, false);
  });
});

describe("기존 확정·취소·조기 종료", () => {
  const assignment = (extra = {}) => ({ assignmentId: 7001, confirmedAt: "2026-12-01T00:00:00Z", completedAt: null,
    agreedConditions: conditions(), change: null, ...extra });
  test("이미 선정된 지원자 → '기존 확정 결과 확인'(확인창 없이 같은 건 조회), 200 기존 결과 안내·상세 유지", async () => {
    await ready(1, detail(1, { status: "SELECTED", assignment: assignment() }));
    assert.equal(selectButton(), undefined, "새 선정 버튼 없음");
    fx.on("POST", SELECT_URL(), json(200, receiptBody(1, { agreedTermsVersion: null, confirmedAt: null, agreedWorkGroupId: null })));
    await press(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"));
    assert.match(selectionText(), /기존 확정 결과를 확인했어요/);
    assert.match(selectionText(), /확정일시: 기록 확인 불가 · 약정 버전 기록 확인 불가/, "null을 추정값으로 채우지 않음");
    assert.ok($(".farm-applicant-detail"));
  });
  test("조기 종료·완료 결과를 처리 당시 상태로 구분", async () => {
    await ready(1, detail(1, { status: "SELECTED", assignment: assignment() }));
    fx.on("POST", SELECT_URL(), json(200, receiptBody(1, { workStatus: "EARLY_ENDED" })));
    await press(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"));
    assert.match(selectionText(), /처리 당시 상태 조기 종료/);
    fx.on("POST", SELECT_URL(), json(200, receiptBody(1, { workStatus: "COMPLETED", completedAt: "2026-12-20T08:00:00Z" })));
    await press(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"));
    assert.match(selectionText(), /처리 당시 상태 완료/); assert.match(selectionText(), /완료일자: 2026\. 12\. 20\./);
  });
  test("취소된 확정 근무 → 재선정 버튼 없이 안내, 요청 없음", async () => {
    await ready(1, detail(1, { status: "SELECTED", assignment: assignment({ change: { changeType: "CANCELLED", reasonCode: "EMPLOYER_CANCELLED", weatherReasonCode: null, reasonDetail: null,
      effectiveAt: "2026-12-05T00:00:00Z", recordedAt: "2026-12-05T00:00:00Z", updatedAt: "2026-12-05T00:00:00Z" } }) }));
    assert.match(selectionText(), /취소된 확정 근무는 다시 선정할 수 없어요/);
    assert.equal([...container.querySelectorAll(".farm-applicant-selection button")].length, 0);
    assert.deepEqual(selectCalls(fx), []);
  });
});

describe("409 거절·미확정", () => {
  for (const [code, message] of [["TERMS_VERSION_CONFLICT", /근무 조건이 변경/], ["CONDITION_RECONFIRMATION_REQUIRED", /최신 조건을 재확인/],
    ["SELECTION_NOT_ALLOWED", /마감되거나 모집 취소/], ["WORK_ALREADY_STARTED", /근무 시작 전까지만/], ["CAPACITY_FULL", /정원이 찼어요/]]) {
    test("409 " + code + " → 안내·'최신 상세·명단 다시 확인', 자동 재선정 없음", async () => {
      await ready();
      fx.on("POST", SELECT_URL(), json(409, { code }));
      await openDialog(); await press(confirmButton());
      assert.match(selectionText(), message); assert.match(selectionText(), /HTTP 409/);
      const lists = listCalls(fx).length;
      await press(byText(container, ".farm-applicant-selection button", "최신 상세·명단 다시 확인"));
      assert.equal(selectCalls(fx).length, 1, "재선정하지 않음");
      assert.ok(listCalls(fx).length > lists, "최신 명단 재조회");
      assert.ok(selectButton(), "다시 확인 뒤 일반 선정 버튼으로 복귀(사용자가 다시 확인창을 거쳐야 함)");
    });
  }
  test("전송 후 500 → '선정 결과 다시 확인'만 제공, 새 선정 버튼 없음, 재확인은 최초 버전으로", async () => {
    await ready();
    fx.on("POST", SELECT_URL(), json(500, {}));
    await openDialog(); await press(confirmButton());
    assert.match(selectionText(), /선정 결과를 확인하지 못했어요/);
    assert.equal(selectButton(), undefined);
    detailOk(1, detail(1, { latestTermsVersion: 2, latestConditions: conditions({ termsVersion: 2 }), conditionConfirmation: confirmationOf({ confirmedTermsVersion: 2 }) }));
    await press(byText(container, ".farm-applicant-detail-host button", "상세 새로 조회"));
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    await press(byText(container, ".farm-applicant-selection button", "선정 결과 다시 확인"));
    assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [1, 1]);
    assert.match(selectionText(), /기존 확정 결과를 확인했어요/);
  });
});

describe("요청 전·후 이탈", () => {
  test("전처리(/me) 대기 중 '지원자 목록으로' → POST 없음, 재진입하면 일반 선정 버튼", async () => {
    await ready();
    const me = deferred(); fx.on("GET", ME_URL, me.promise);
    await openDialog(); await press(confirmButton());
    await press(byText(container, "button", "지원자 목록으로"));
    me.resolve(json(200, EMPLOYER)); await settle();
    assert.deepEqual(selectCalls(fx), []);
    await openDetail(1);
    assert.ok(!/선정 결과 다시 확인/.test(selectionText()), "미확정 아님");
  });
  test("POST 대기 중 상세 이탈 → 늦은 201 무시, 재진입하면 같은 건 '선정 결과 다시 확인' → 200", async () => {
    await ready();
    const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), late.promise);
    await openDialog(); await press(confirmButton());
    await waitFor(() => selectCalls(fx).length === 1);
    await press(byText(container, "button", "지원자 목록으로"));
    late.resolve(json(201, receiptBody())); await settle();
    assert.ok(!text().includes("선정을 완료했어요"));
    await openDetail(1);
    assert.match(selectionText(), /선정 요청이 전송됐을 수 있어요/);
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    await press(byText(container, ".farm-applicant-selection button", "선정 결과 다시 확인"));
    assert.equal(selectCalls(fx).length, 2);
    assert.equal(selectCalls(fx)[1].url, SELECT_URL());
    assert.match(selectionText(), /기존 확정 결과를 확인했어요/);
  });
  test("확인창이 열린 채 탭 숨김 → 확인창 닫힘·요청 없음", async () => {
    await ready();
    await openDialog();
    await hide();
    assert.equal(dialog(), null);
    await returnVisible();
    assert.deepEqual(selectCalls(fx), []);
  });
  test("POST 대기 중 탭 숨김 → 상세·결과 즉시 제거, 늦은 201 무시, 복귀 뒤 같은 건 재확인", async () => {
    await ready();
    const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), late.promise);
    await openDialog(); await press(confirmButton());
    await waitFor(() => selectCalls(fx).length === 1);
    const snapshot = await hide();
    assert.ok(!snapshot.includes("가상 지원자 1") && !snapshot.includes(MASKED(1)), "숨김 이벤트 안에서 개인정보 제거");
    late.resolve(json(201, receiptBody())); await settle();
    await returnVisible();
    assert.ok($(".farm-applicant-detail"), "복귀 뒤 새 조회로 상세");
    assert.match(selectionText(), /선정 요청이 전송됐을 수 있어요/);
    assert.ok(byText(container, ".farm-applicant-selection button", "선정 결과 다시 확인"));
  });
  test("pagehide(POST 대기 중) → 미확정 보존, pageshow(persisted) 뒤 재확인 가능", async () => {
    await ready();
    const late = lateIgnoringAbort(); fx.on("POST", SELECT_URL(), late.promise);
    await openDialog(); await press(confirmButton());
    await waitFor(() => selectCalls(fx).length === 1);
    await act(async () => { window.dispatchEvent(new window.Event("pagehide")); }); await settle();
    late.resolve(json(201, receiptBody())); await settle();
    await act(async () => { const e = new window.Event("pageshow"); Object.defineProperty(e, "persisted", { value: true }); window.dispatchEvent(e); }); await settle();
    assert.ok(byText(container, ".farm-applicant-selection button", "선정 결과 다시 확인"));
  });
});

describe("세션·계정", () => {
  test("선정 전처리에서 세션 변경 → 지원자 명단 전체를 로그인 확인으로 전환, 이전 상세 비노출", async () => {
    await ready();
    fx.on("GET", ME_URL, json(401, {}));
    await openDialog(); await press(confirmButton());
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    assert.ok(!text().includes("가상 지원자 1") && !text().includes(MASKED(1)));
    assert.deepEqual(selectCalls(fx), []);
  });
  test("다른 고용주로 바뀌면 이전 고용주의 선정 결과·미확정 안내를 보이지 않음", async () => {
    await ready();
    fx.on("POST", SELECT_URL(), json(500, {}));
    await openDialog(); await press(confirmButton());
    assert.match(selectionText(), /선정 결과를 확인하지 못했어요/);
    await render(null);
    session = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" }; generation++;
    await render(2003); await openDetail(1);
    assert.ok(!/선정 결과|전송됐을 수/.test(selectionText()));
    assert.ok(selectButton(), "다른 고용주에게는 일반 화면");
  });
  test("같은 회원 재인증(회원 null 경유) 뒤 재진입해도 미확정 기록 유지·재확인 가능", async () => {
    await ready();
    fx.on("POST", SELECT_URL(), json(503, {}));
    await openDialog(); await press(confirmButton());
    await render(null); generation++; await render(EMPLOYER.id);
    await openDetail(1);
    assert.ok(byText(container, ".farm-applicant-selection button", "선정 결과 다시 확인"));
  });
});

// FIX_REQUEST F01 재현: 세션 차단(sessionBlocked) 기록이 남은 지원 건은 같은 회원으로 재인증한 뒤 상세에 다시 들어가면,
// FarmApplicantSelection이 마운트 즉시 onSessionBlocked를 다시 호출해 명단 전체가 로그인 확인 화면으로 바뀐다.
// 기존에는 재확인 버튼에 도달하지 못했다. F01 수정 후 일반 회귀 테스트로 유지한다.
describe("F01 회귀: 재인증 후 선정 복구", () => {
  async function reenter() {
    await render(null); generation++; await render(EMPLOYER.id);
    const before = detailCalls(fx).length;
    await press(cards().find(c => c.textContent.includes("가상 지원자 1")));
    assert.equal(detailCalls(fx).length, before + 1, "재진입 상세 조회 요청");
  }
  test("201 뒤 마지막 /me 실패(미확정+세션 차단) → 같은 회원 재인증·재진입 뒤 '같은 지원 건의 선정 결과 다시 확인'을 누를 수 있음", async () => {
    await ready();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(401, {}));
    await openDialog(); await press(confirmButton());
    assert.ok(byText(container, "button", "로그인 상태 확인"), "세션 확인 안내");
    // App의 '로그인 상태 확인' → 같은 회원 확인 → 화면 재생성
    await reenter();
    // 세션 차단 화면은 className 없이 aria-label="지원자 선정" 구역으로 그려진다.
    const retry = byText(container, '[aria-label="지원자 선정"] button', "같은 지원 건의 선정 결과 다시 확인");
    assert.ok(retry, "재진입 후 같은 건 재확인 버튼이 보여야 함. 상세=" + !!$(".farm-applicant-detail") + ", 선정 세션 오류 문구 표시=" + text().includes("로그인 계정이 변경됐거나 만료됐어요"));
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    await press(retry);
    assert.match(selectionText(), /기존 확정 결과를 확인했어요/);
  });
  test("전송 전 /me 401(세션 차단) → 같은 회원 재인증·재진입 뒤 상세와 선정 영역이 보임(명단 전체가 다시 차단되지 않음)", async () => {
    await ready();
    fx.on("GET", ME_URL, json(401, {}));
    await openDialog(); await press(confirmButton());
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    detailOk(1, detail(1, { latestTermsVersion: 2, conditionComparisonStatus: "CHANGED", latestConditions: conditions({ termsVersion: 2 }),
      conditionConfirmation: confirmationOf({ source: "RECONFIRMATION", confirmedTermsVersion: 2, acknowledgementId: 5, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-01T10:00:00Z" }) }));
    await reenter();
    assert.ok($(".farm-applicant-detail"), "상세 표시: " + text().slice(0, 200));
    assert.match(selectionText(), /선정 요청은 전송되지 않았어요/);
    assert.equal(byText(container, '[aria-label="지원자 선정"] button', "선정 결과 다시 확인"), undefined, "미전송 건을 결과 확인으로 전송하지 않음");
    assert.deepEqual(selectCalls(fx), []);
    await press(byText(container, '[aria-label="지원자 선정"] button', "최신 조건으로 다시 선정"));
    assert.ok(dialog()); assert.ok(dialog().textContent.includes("조건 버전 2"));
    assert.deepEqual(selectCalls(fx), [], "새 확인창을 열기만 하면 POST 없음");
    fx.on("POST", SELECT_URL(), json(201, receiptBody(1, { agreedTermsVersion: 2 })));
    await press(confirmButton());
    assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body)), [{ termsVersion: 2 }], "최신 버전으로 명시적 첫 선정");
    assert.match(selectionText(), /선정을 완료했어요/);
  });
});

describe("PR #75 탭 복귀·전체 연락처 보호 유지", () => {
  test("선정 완료 화면에서 탭 숨김 → 이름·마스킹 번호·확정 결과 즉시 제거, 같은 고용주 복귀 뒤 새 조회로만 복구", async () => {
    await ready();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    await openDialog(); await press(confirmButton());
    const gate = deferred();
    const snapshot = await hide();
    assert.ok(!snapshot.includes("가상 지원자 1") && !snapshot.includes(MASKED(1)) && !snapshot.includes("확정 번호 7001"));
    fx.always("GET", ME_URL, () => gate.promise.then(() => json(200, EMPLOYER)));
    await returnVisible();
    assert.ok(!text().includes("가상 지원자 1"), "세션 확인 대기 중 비노출");
    gate.resolve(); await settle();
    assert.ok($(".farm-applicant-detail"));
  });
  test("전체 번호 표시 중 선정 확인창을 열어도 번호를 확인창에 넣지 않고, 탭 숨김 시 번호 제거·자동 재조회 없음", async () => {
    await ready();
    fx.on("GET", CONTACT_URL(101), json(200, contact(1)));
    await press(contactButton());
    assert.ok(text().includes(PHONE(1)));
    await openDialog();
    assert.ok(!dialog().textContent.includes(PHONE(1)));
    const snapshot = await hide();
    assert.ok(!snapshot.includes(PHONE(1)));
    await returnVisible();
    assert.ok(!text().includes(PHONE(1)));
    assert.equal(contactCalls(fx).length, 1, "연락처 자동 재조회 없음");
    assert.deepEqual(selectCalls(fx), []);
  });
  test("숨김 없이 blur만 → 열린 확인창으로 선정 요청이 나가지 않고, 전체 번호는 제거", async () => {
    await ready();
    fx.on("GET", CONTACT_URL(101), json(200, contact(1)));
    await press(contactButton());
    await openDialog();
    focused = false; await act(async () => { window.dispatchEvent(new window.Event("blur")); }); await settle();
    assert.ok(!text().includes(PHONE(1)));
    assert.deepEqual(selectCalls(fx), []);
  });
});

// F01 재검증 보완(검증자 추가, 2026-12-01): 재진입 뒤 버전 변경·새 세션 오류·확인창 취소 경계.
describe("F01 재검증 보완(검증자)", () => {
  async function reenter() {
    await render(null); generation++; await render(EMPLOYER.id);
    await press(cards().find(c => c.textContent.includes("가상 지원자 1")));
  }
  const v2 = () => detail(1, { latestTermsVersion: 2, conditionComparisonStatus: "CHANGED", latestConditions: conditions({ termsVersion: 2 }),
    conditionConfirmation: confirmationOf({ source: "RECONFIRMATION", confirmedTermsVersion: 2, acknowledgementId: 5, acknowledgedTermsVersion: 2, acknowledgedAt: "2026-12-01T10:00:00Z" }) });
  test("전송된 미확정 건은 재진입한 상세가 버전 2여도 새 선정 버튼 없이 같은 지원 ID·최초 버전 1로만 재확인", async () => {
    await ready();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(401, {}));
    await openDialog(); await press(confirmButton());
    detailOk(1, v2());
    await reenter();
    assert.match(selectionText(), /같은 지원 건으로 결과를 확인해 주세요/);
    assert.equal(byText(container, '[aria-label="지원자 선정"] button', "최신 조건으로 다시 선정"), undefined, "전송 이력 건은 새 선정 불가");
    fx.on("POST", SELECT_URL(), json(200, receiptBody()));
    await press(byText(container, '[aria-label="지원자 선정"] button', "같은 지원 건의 선정 결과 다시 확인"));
    assert.deepEqual(selectCalls(fx).map(c => [c.url, JSON.parse(c.init.body).termsVersion]), [[SELECT_URL(), 1], [SELECT_URL(), 1]]);
    assert.match(selectionText(), /기존 확정 결과를 확인했어요/);
  });
  test("복구 후 재확인에서 새로 세션 오류가 나면 명단 전체를 다시 차단하고 지원자 정보를 숨기며, 다시 재진입해도 재확인 경로 유지", async () => {
    await ready();
    fx.on("POST", SELECT_URL(), json(201, receiptBody()));
    fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(200, EMPLOYER)); fx.on("GET", ME_URL, json(401, {}));
    await openDialog(); await press(confirmButton());
    await reenter();
    fx.on("GET", ME_URL, json(401, {}));
    await press(byText(container, '[aria-label="지원자 선정"] button', "같은 지원 건의 선정 결과 다시 확인"));
    assert.ok(byText(container, "button", "로그인 상태 확인"), "다시 로그인 확인");
    assert.ok(!$(".farm-applicant-detail"), "상세 비노출");
    assert.ok(!text().includes("가상 지원자 1") && !text().includes(MASKED(1)), "지원자 이름·번호 비노출");
    assert.equal(selectCalls(fx).length, 1, "재확인 POST 미전송");
    await reenter();
    assert.ok(byText(container, '[aria-label="지원자 선정"] button', "같은 지원 건의 선정 결과 다시 확인"), "미확정 재확인 경로 유지");
  });
  test("미전송 건: 새 확인창에서 확정했는데 다시 전송 전 세션 실패면 명단 전체 재차단, POST 없음, 재진입 뒤에도 '최신 조건으로 다시 선정'만 제공", async () => {
    await ready();
    fx.on("GET", ME_URL, json(401, {}));
    await openDialog(); await press(confirmButton());
    await reenter();
    await press(byText(container, '[aria-label="지원자 선정"] button', "최신 조건으로 다시 선정"));
    assert.ok(dialog());
    fx.on("GET", ME_URL, json(401, {}));
    await press(confirmButton());
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    assert.ok(!$(".farm-applicant-detail") && !text().includes("가상 지원자 1") && !text().includes(MASKED(1)));
    assert.deepEqual(selectCalls(fx), []);
    await reenter();
    assert.match(selectionText(), /선정 요청은 전송되지 않았어요/);
    assert.ok(byText(container, '[aria-label="지원자 선정"] button', "최신 조건으로 다시 선정"));
    assert.equal(byText(container, '[aria-label="지원자 선정"] button', "같은 지원 건의 선정 결과 다시 확인"), undefined);
  });
  test("미전송 건: '최신 조건으로 다시 선정'은 /me·CSRF·POST 없이 확인창만 열고, 돌아가기로 닫으면 요청 없이 일반 선정 화면", async () => {
    await ready();
    fx.on("GET", ME_URL, json(401, {}));
    await openDialog(); await press(confirmButton());
    await reenter();
    const mark = fx.calls.length;
    await press(byText(container, '[aria-label="지원자 선정"] button', "최신 조건으로 다시 선정"));
    assert.ok(dialog());
    assert.deepEqual(flowSince(mark), [], "버튼은 요청하지 않음");
    await press(byText(dialog(), "button", "돌아가기"));
    assert.equal(dialog(), null);
    assert.ok(selectButton(), "일반 선정 버튼");
    assert.deepEqual(selectCalls(fx), []);
    assert.equal(checks, 0, "로그인 확인 재요구 없음");
  });
});


describe("R-1 회귀: POST 거절 뒤 재인증·최신 조건 확인",()=>{
 for(const status of [401,403]){
  test("POST "+status+" 뒤 같은 회원 재진입은 결과 확인 대신 최신 확인창을 거쳐 버전 2 선정",async()=>{
    await ready();fx.on("POST",SELECT_URL(),json(status,{}));
    await openDialog();await press(confirmButton());
    assert.ok(byText(container,"button","로그인 상태 확인"));
    detailOk(1,detail(1,{latestTermsVersion:2,conditionComparisonStatus:"CHANGED",latestConditions:conditions({termsVersion:2}),
      conditionConfirmation:confirmationOf({source:"RECONFIRMATION",confirmedTermsVersion:2,acknowledgementId:5,acknowledgedTermsVersion:2,acknowledgedAt:"2026-12-01T10:00:00Z"})}));
    await render(null);generation++;await render(EMPLOYER.id);await openDetail(1);
    assert.match(selectionText(),/인증·권한 검사에서 거절/);
    assert.equal(byText(container,'[aria-label="지원자 선정"] button',"선정 결과 다시 확인"),undefined);
    const before=fx.calls.length;
    await press(byText(container,'[aria-label="지원자 선정"] button',"최신 조건으로 다시 선정"));
    assert.ok(dialog());assert.ok(dialog().textContent.includes("조건 버전 2"));
    assert.equal(fx.calls.length,before,"최신 확인창을 열기만 하면 요청 없음");
    await press(byText(dialog(),"button","돌아가기"));
    assert.equal(selectCalls(fx).length,1,"취소하면 최초 거절 요청 외 POST 없음");
    await openDialog();
    fx.on("POST",SELECT_URL(),json(201,receiptBody(1,{agreedTermsVersion:2})));
    await press(confirmButton());
    assert.deepEqual(selectCalls(fx).map(c=>JSON.parse(c.init.body)),[{termsVersion:1},{termsVersion:2}]);
    assert.match(selectionText(),/선정을 완료했어요/);
  });
 }
});


// R1-D1 재검증 보완(검증자 추가, 2026-12-01): 화면에서 이전 성공을 '새 선정 필요'로 안내하지 않고 결과 재확인 경로를 유지하는지.
describe("R1-D1 재검증 보완: 성공 뒤 재확인 POST 인증 거절 화면", () => {
  const assignment = { assignmentId: 7001, confirmedAt: "2026-12-01T00:00:00Z", completedAt: null, agreedConditions: conditions(), change: null };
  for (const status of [401, 403]) {
    test("성공 결과 확인 뒤 재확인 POST " + status + " → 결과 숨김·명단 차단, 재진입은 결과 재확인 경로만, 최초 버전으로 확인 성공 시 표시 복구", async () => {
      await ready(1, detail(1, { status: "SELECTED", assignment }));
      fx.on("POST", SELECT_URL(), json(200, receiptBody()));
      await press(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"));
      assert.match(selectionText(), /기존 확정 결과를 확인했어요/, "전제: 성공 결과 표시");
      fx.on("POST", SELECT_URL(), json(status, {}));
      await press(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"));
      assert.ok(byText(container, "button", "로그인 상태 확인"), "명단 전체 세션 차단");
      assert.ok(!text().includes("기존 확정 결과를 확인했어요"), "세션 차단 중 이전 receipt 미노출");
      assert.equal($(".farm-applicant-detail"), null, "지원자 정보 숨김");
      await render(null);
      assert.equal(text(), "", "로그아웃 상태에서 이전 회원 결과 없음");
      detailOk(1, detail(1, { status: "SELECTED", assignment, latestTermsVersion: 2, latestConditions: conditions({ termsVersion: 2 }) }));
      generation++; await render(EMPLOYER.id); await openDetail(1);
      const shown = selectionText();
      assert.ok(!/인증·권한 검사에서 거절|최신 조건의 확인창|최신 조건으로 다시 선정/.test(shown), "이전 성공을 새 선정 필요로 안내하지 않음: " + shown);
      assert.ok(!shown.includes("기존 확정 결과를 확인했어요"), "재진입만으로 결과를 다시 노출하지 않음");
      assert.equal(selectCalls(fx).length, 2, "재진입만으로 POST 없음");
      const recheck = byText(container, '[aria-label="지원자 선정"] button', "같은 지원 건의 선정 결과 다시 확인");
      assert.ok(recheck, "결과 재확인 경로 유지: " + shown);
      fx.on("POST", SELECT_URL(), json(200, receiptBody()));
      await press(recheck);
      assert.match(selectionText(), /기존 확정 결과를 확인했어요/, "같은 회원 결과 재확인 성공 후 표시 복구");
      assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), [1, 1, 1], "최신 props 버전(2)이 아니라 최초 요청 버전");
      assert.ok($(".farm-applicant-detail"));
    });
  }
});

// PR #84 회귀: 사전 200 이력 없이 SELECTED 상세에서 첫 결과 확인이 실패하는 경로.
describe("PR #84: 기존 확정 첫 확인 실패 후 결과 확인 버튼 복구", () => {
  const assignment = { assignmentId: 7001, confirmedAt: "2026-12-01T00:00:00Z", completedAt: null, agreedConditions: conditions(), change: null };
  for (const status of [401, 403]) {
    for (const stage of ["POST", "첫 세션", "마지막 전처리 세션"]) {
      test(stage + " " + status + " 뒤 같은 고용주 재진입은 확인 버튼을 복구하고 명시적 200 뒤 결과 표시", async () => {
        await ready(1, detail(1, { status: "SELECTED", assignment }));
        assert.equal(selectCalls(fx).length, 0, "메모리에 이전 확인 응답이 없는 상태");
        assert.ok(!selectionText().includes("기존 확정 결과를 확인했어요"));
        if (stage === "POST") fx.on("POST", SELECT_URL(), json(status, {}));
        else {
          if (stage === "마지막 전처리 세션") fx.on("GET", ME_URL, json(200, EMPLOYER));
          fx.on("GET", ME_URL, json(status, {}));
        }
        await press(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"));
        const sent = stage === "POST" ? 1 : 0;
        assert.equal(selectCalls(fx).length, sent);
        assert.equal($(".farm-applicant-detail"), null, "인증 실패 직후 지원자 정보 숨김");
        assert.ok(byText(container, "button", "로그인 상태 확인"));
        await render(null);
        assert.equal(text(), "", "로그아웃 중 이전 회원 자료 없음");
        detailOk(1, detail(1, { status: "SELECTED", assignment, latestTermsVersion: 2, latestConditions: conditions({ termsVersion: 2 }) }));
        generation++; await render(EMPLOYER.id); await openDetail(1);
        assert.equal(selectCalls(fx).length, sent, "재인증·상세 재진입은 POST하지 않음");
        assert.ok(!dialog(), "신규 선정 확인창 없음");
        assert.ok(!byText(container, '[aria-label="지원자 선정"] button', "최신 조건으로 다시 선정"));
        assert.ok(!selectionText().includes("최신 조건의 확인창"));
        const recheck = byText(container, '[aria-label="지원자 선정"] button', "같은 지원 건의 선정 결과 다시 확인");
        assert.ok(recheck && !recheck.disabled, "기존 확정 결과 확인 버튼 활성화");
        fx.on("POST", SELECT_URL(), json(200, receiptBody()));
        await press(recheck);
        assert.match(selectionText(), /기존 확정 결과를 확인했어요/);
        assert.match(selectionText(), /확정 번호 7001/);
        assert.ok($(".farm-applicant-detail"));
        assert.deepEqual(selectCalls(fx).map(c => JSON.parse(c.init.body).termsVersion), Array(sent + 1).fill(1));
      });
    }
  }
});


// PR #84 재검증 보완(검증자 추가, 2026-12-01): 기존 확정 첫 확인 실패 뒤 다른 회원 진입·약정 취소 반영.
describe("PR #84 재검증 보완: 다른 회원·취소된 약정", () => {
  const assignment = (extra = {}) => ({ assignmentId: 7001, confirmedAt: "2026-12-01T00:00:00Z", completedAt: null, agreedConditions: conditions(), change: null, ...extra });
  const OTHER_EMPLOYER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
  test("첫 확인 POST 403 뒤 다른 고용주로 진입하면 이전 회원의 차단 안내·결과가 없고 POST도 없음", async () => {
    await ready(1, detail(1, { status: "SELECTED", assignment: assignment() }));
    fx.on("POST", SELECT_URL(), json(403, {}));
    await press(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"));
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    await render(null);
    session = OTHER_EMPLOYER; generation++; await render(OTHER_EMPLOYER.id); await openDetail(1);
    const shown = selectionText();
    assert.ok(!/로그인 상태를 확인한 뒤|기존 확정 결과를 확인했어요|확정 번호/.test(shown), shown);
    assert.ok(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"), "새 회원은 자기 확인 버튼만");
    assert.equal(selectCalls(fx).length, 1, "진입만으로 POST 없음");
  });
  test("첫 확인 실패 뒤 재진입한 최신 상세가 취소된 약정이면 결과 확인·재선정 버튼 없이 안내, POST 없음", async () => {
    await ready(1, detail(1, { status: "SELECTED", assignment: assignment() }));
    fx.on("GET", ME_URL, json(401, {}));
    await press(byText(container, ".farm-applicant-selection button", "기존 확정 결과 확인"));
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    detailOk(1, detail(1, { status: "SELECTED", assignment: assignment({ change: { changeType: "CANCELLED", reasonCode: "EMPLOYER_CANCELLED", weatherReasonCode: null, reasonDetail: null,
      effectiveAt: "2026-12-05T00:00:00Z", recordedAt: "2026-12-05T00:00:00Z", updatedAt: "2026-12-05T00:00:00Z" } }) }));
    await render(null); generation++; await render(EMPLOYER.id); await openDetail(1);
    assert.match(selectionText(), /취소된 확정 근무는 다시 선정할 수 없어요/);
    assert.equal(byText(container, '[aria-label="지원자 선정"] button', "같은 지원 건의 선정 결과 다시 확인"), undefined);
    assert.equal(byText(container, '[aria-label="지원자 선정"] button', "최신 조건으로 다시 선정"), undefined);
    assert.deepEqual(selectCalls(fx), []);
  });
});
