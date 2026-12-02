// FarmRecruitmentClosePanel.tsx(날짜별 모집 마감 버튼·확인창·결과·미확정·세션 차단) 화면 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 문서 가시성(visibilityState)은 테스트가 명시적으로 모의하고 매 테스트 뒤 복구한다.
// 실제 브라우저의 포커스·탭 전환·bfcache, 실제 서버·DB·Security 체인은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CLOSE_TIMEOUT, CLOSE_URL, CSRF_URL, HASH2, ME_URL, POSTING, PREVIEW_URL, SCHEDULE, SCHEDULE2, UUID_V4, WORK_DATE2,
  bodyOf, closeCalls, confirmed, flow, keyOf, pending, previewBody, previewCalls, receiptBody } from "./farm-recruitment-close-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmRecruitmentClosePanel } = await vite.ssrLoadModule("/src/FarmRecruitmentClosePanel.tsx");
const { useFarmRecruitmentClose } = await vite.ssrLoadModule("/src/useFarmRecruitmentClose.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, root, container, session, visibility, checks, changed, statuses, generation;
// App처럼 요청 기록 훅은 패널 바깥에 둔다. 날짜 두 개(11, 12)의 패널을 함께 그린다. generation을 바꾸면 패널만 다시 만든다(상세 재진입 흉내).
function Harness({ memberId, statuses, generation }) {
  const actions = useFarmRecruitmentClose(memberId);
  if (memberId === null) return null;
  return h("div", null, [SCHEDULE, SCHEDULE2].map(s => h("div", { key: s + ":" + generation, "data-schedule": s },
    h(FarmRecruitmentClosePanel, { memberId, postingId: POSTING, scheduleId: s, title: "[가상] 사과 수확", status: statuses[s], actions,
      onChanged: () => changed++, onCheckSession: () => checks++ }))));
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, statuses: { ...statuses }, generation })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const panel = (s = SCHEDULE) => container.querySelector(`[data-schedule="${s}"]`);
const text = (s = SCHEDULE) => panel(s)?.textContent ?? "";
const dialog = () => container.querySelector('[role=dialog][aria-label="모집 마감 확인"]');
const button = (label, s = SCHEDULE) => panel(s) && byText(panel(s), "button", label);
const confirmButton = () => dialog() && [...dialog().querySelectorAll("button.primary")][0];
const openDialog = async (label = "모집 마감", s = SCHEDULE) => { await press(button(label, s)); assert.ok(dialog(), "확인창: " + text(s)); };
async function closeNow(s = SCHEDULE) { await openDialog("모집 마감", s); await press(confirmButton()); }
async function hide() { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); }
async function returnVisible() { visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); window.dispatchEvent(new window.Event("focus")); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 30 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
const previewOk = (body = previewBody(), s = SCHEDULE) => fx.on("GET", PREVIEW_URL(POSTING, s), json(200, body));

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CLOSE_TIMEOUT, 15000]); logs = captureConsole();
  session = EMPLOYER; checks = 0; changed = 0; generation = 0; visibility = "visible"; statuses = { [SCHEDULE]: "OPEN", [SCHEDULE2]: "OPEN" };
  localStorage.clear(); sessionStorage.clear();
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 요청 키·명단 없음");
  assert.equal(location.href, "http://localhost:5173/", "URL 변경 없음");
});

describe("사전 조회와 명시적 동의", () => {
  test("'모집 마감' → /me·preview·/me 뒤 확인창(확정 2명 유지·대기 1명 미선정·제목·근무일), 확인창만으로는 CSRF·POST 없음", async () => {
    await render();
    assert.ok(text().includes("확정 근무를 유지하고 현재 회차의 지원 대기자만 미선정"));
    previewOk();
    await openDialog();
    assert.deepEqual(flow(fx), ["me", "preview", "me"]);
    const d = dialog().textContent;
    assert.match(d, /이 날짜의 모집을 마감할까요\?/);
    assert.match(d, /\[가상\] 사과 수확 · 2026-12-20/);
    assert.match(d, /확정 근무 2명은 유지해요/);
    assert.match(d, /지원 대기 1명을 미선정으로 처리해요/);
    assert.match(d, /정원 미달·지원자 0명·근무 시작 이후에도 마감할 수 있어요/);
    assert.equal(closeCalls(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL));
  });

  for (const [name, closeIt] of [
    ["돌아가기", async () => press(byText(dialog(), "button", "돌아가기"))],
    ["배경 클릭", async () => press(container.querySelector(".modal-shade"))],
    ["Escape", async () => { await act(async () => { byText(dialog(), "button", "돌아가기").dispatchEvent(new window.KeyboardEvent("keydown", { key: "Escape", bubbles: true })); }); await settle(); }],
  ]) {
    test(name + " → 확인창 닫힘, POST·CSRF 없음", async () => {
      await render(); previewOk(); await openDialog();
      await closeIt();
      assert.equal(dialog(), null);
      assert.equal(closeCalls(fx).length, 0); assert.ok(!fx.calls.some(c => c.url === CSRF_URL));
    });
  }

  test("확인창 내부 클릭은 닫지 않음", async () => {
    await render(); previewOk(); await openDialog();
    await press(dialog().querySelector("h3"));
    assert.ok(dialog());
  });

  test("'모집 마감 확정' → /me·CSRF·/me·POST·/me, UUID v4 키, 본문은 명단 확인값만 → 결과 표시·onChanged 1회", async () => {
    await render(); previewOk();
    await openDialog();
    const mark = fx.calls.length;
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await press(confirmButton());
    assert.deepEqual(flow({ calls: fx.calls.slice(mark) }), ["me", "csrf", "me", "POST", "me"]);
    assert.match(keyOf(closeCalls(fx)[0]), UUID_V4);
    assert.deepEqual(bodyOf(closeCalls(fx)[0]), { expectedTargetsVersion: previewBody().targetsVersion });
    assert.equal(dialog(), null);
    assert.match(text(), /요청 당시 모집 마감 결과/);
    assert.match(text(), /마감 이력 9001/);
    assert.match(text(), /확정 근무 유지 2명 · 이번 요청의 미선정 처리 1명/);
    assert.match(text(), /현재 모집 상태는 날짜 제목의 상태를 확인해 주세요/);
    assert.equal(changed, 1, "성공 후 상세·집계 재조회 1회");
    assert.ok(button("같은 요청으로 마감 결과 확인"));
  });

  test("확정 버튼 두 번 클릭(같은 틱) → POST 1회", async () => {
    await render(); previewOk(); await openDialog();
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    const confirm = confirmButton();
    await act(async () => { click(confirm); click(confirm); });
    await settle();
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal(closeCalls(fx).length, 1); assert.equal(changed, 1);
  });

  test("0명(EMPTY) 마감: 확인창 확정 0명·대기 0명 → 미선정 0명 결과", async () => {
    await render(); previewOk(previewBody({ items: [] }));
    await openDialog();
    assert.match(dialog().textContent, /확정 근무 0명은 유지해요/); assert.match(dialog().textContent, /지원 대기 0명을 미선정으로 처리해요/);
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ confirmedCount: 0, notSelectedCount: 0 })));
    await press(confirmButton());
    assert.match(text(), /확정 근무 유지 0명 · 이번 요청의 미선정 처리 0명/);
  });

  test("PAUSED·정원 미달(확정 1명·대기 0명)도 마감 가능, 브라우저 시각으로 막지 않음", async () => {
    statuses[SCHEDULE] = "PAUSED";
    const realNow = Date.now; Date.now = () => new Date("2030-01-01T00:00:00Z").getTime();
    try {
      await render(); previewOk(previewBody({ recruitmentStatus: "PAUSED", items: [confirmed(1)] }));
      await openDialog();
      fx.on("POST", CLOSE_URL(), json(200, receiptBody({ confirmedCount: 1, notSelectedCount: 0 })));
      await press(confirmButton());
      assert.match(text(), /확정 근무 유지 1명/);
    } finally { Date.now = realNow; }
  });

  test("CLOSED: '마감 상태 확인' → 기존 상태 확인창 → '기존 마감 결과 확인' → 이력 없음(null 쌍) 표시", async () => {
    statuses[SCHEDULE] = "CLOSED";
    await render();
    assert.equal(button("모집 마감"), undefined);
    previewOk(previewBody({ recruitmentStatus: "CLOSED", items: [confirmed(1), confirmed(2)] }));
    await openDialog("마감 상태 확인");
    assert.match(dialog().textContent, /기존 마감 상태를 확인할까요\?/);
    assert.match(dialog().textContent, /새 미선정 처리나 마감 이력을 만들지 않아요/);
    assert.equal(confirmButton().textContent, "기존 마감 결과 확인");
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ closureId: null, closedAt: null, notSelectedCount: 0 })));
    await press(confirmButton());
    assert.match(text(), /마감 이력 없음 · 마감일시 기존 기록 없음/);
    assert.match(text(), /이번 요청의 미선정 처리 0명/);
    assert.equal(button("마감 상태 확인"), undefined, "CLOSED 성공 뒤 새 확인 버튼 없음");
  });

  test("REMOVED: 새 마감 버튼 비활성·안내, 눌러도 요청 없음", async () => {
    statuses[SCHEDULE] = "REMOVED";
    await render();
    const b = button("모집 마감");
    assert.equal(b.disabled, true);
    assert.match(text(), /모집 취소된 날짜는 새로 마감할 수 없어요/);
    await press(b);
    assert.equal(previewCalls(fx).length, 0); assert.equal(dialog(), null);
  });

  test("REMOVED로 바뀐 뒤에도 보관된 요청의 같은 키 재확인은 가능(최초 결과)", async () => {
    await render(); previewOk(); fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeNow();
    statuses[SCHEDULE] = "REMOVED"; await render();
    assert.equal(button("모집 마감"), undefined);
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await press(button("같은 요청으로 마감 결과 확인"));
    assert.equal(keyOf(closeCalls(fx)[1]), keyOf(closeCalls(fx)[0]));
    assert.match(text(), /마감 이력 9001/);
  });

  test("preview 응답 이상 → 오류·'최신 모집 현황 조회', 확인창 없음", async () => {
    await render(); previewOk(previewBody({ pendingCount: 5 }));
    await press(button("모집 마감"));
    assert.equal(dialog(), null);
    assert.match(text(), /모집 명단 응답을 확인할 수 없어요/);
    await press(button("최신 모집 현황 조회"));
    assert.equal(changed, 1);
  });
});

describe("명단 변경 409", () => {
  for (const code of ["TARGETS_CHANGED", "WORK_STATE_CONFLICT", "IDEMPOTENCY_KEY_CONFLICT"]) {
    test(code + " → 안내·'최신 명단으로 다시 준비', 자동 POST 없음 → 새 preview·새 확인창·새 키로만 다음 POST", async () => {
      await render(); previewOk();
      fx.on("POST", CLOSE_URL(), json(409, { code }));
      await closeNow();
      assert.match(text(), /HTTP 409/);
      assert.ok(!/요청이 거절됐어요/.test(text()), "서버 코드별 안내");
      assert.equal(dialog(), null);
      await settle(30); assert.equal(closeCalls(fx).length, 1, "자동 POST 없음");
      previewOk(previewBody({ targetsVersion: HASH2, items: [confirmed(1), confirmed(2), pending(3), pending(4)] }));
      await openDialog("최신 명단으로 다시 준비");
      assert.match(dialog().textContent, /지원 대기 2명/, "최신 명단 표시");
      assert.equal(closeCalls(fx).length, 1, "새 확인창만으로 POST 없음");
      fx.on("POST", CLOSE_URL(), json(200, receiptBody({ notSelectedCount: 2 })));
      await press(confirmButton());
      const [first, second] = closeCalls(fx);
      assert.notEqual(keyOf(second), keyOf(first), "새 키");
      assert.deepEqual(bodyOf(second), { expectedTargetsVersion: HASH2 }, "새 명단 확인값(이전 값 임의 교체 아님)");
      assert.match(text(), /이번 요청의 미선정 처리 2명/);
    });
  }

  test("RECRUITMENT_CANCELLED 409 → 모집 취소 안내", async () => {
    await render(); previewOk();
    fx.on("POST", CLOSE_URL(), json(409, { code: "RECRUITMENT_CANCELLED" }));
    await closeNow();
    assert.match(text(), /모집 취소된 날짜는 새로 마감할 수 없어요/);
  });
});

describe("결과 미확정", () => {
  test("POST 503 → 미확정 안내·'같은 요청으로 마감 결과 확인'만, 새 마감 버튼 없음 → 같은 키·본문 재확인 200 → 결과", async () => {
    await render(); previewOk();
    fx.on("POST", CLOSE_URL(), json(503, {}));
    await closeNow();
    assert.match(text(), /마감 여부가 아직 확정되지 않았어요/);
    assert.equal(button("모집 마감"), undefined); assert.equal(button("최신 명단으로 다시 준비"), undefined);
    assert.equal(changed, 0);
    fx.on("POST", CLOSE_URL(), json(409, { code: "TARGETS_CHANGED" }));
    await press(button("같은 요청으로 마감 결과 확인"));
    assert.match(text(), /마감 여부가 아직 확정되지 않았어요/, "재확인 409가 선행 미확정을 지우지 않음");
    assert.equal(button("모집 마감"), undefined);
    fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await press(button("같은 요청으로 마감 결과 확인"));
    const calls = closeCalls(fx);
    assert.equal(new Set(calls.map(keyOf)).size, 1); assert.equal(new Set(calls.map(c => c.init.body)).size, 1);
    assert.match(text(), /마감 이력 9001/); assert.equal(changed, 1);
    assert.ok(!/마감 여부가 아직 확정되지 않았어요/.test(text()));
  });

  test("이전 성공 뒤 재개(OPEN) → 새 마감 503: 이전 결과는 '요청 당시'로 유지, 현재 요청은 미확정으로 구분", async () => {
    await render(); previewOk(); fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeNow();
    // 재개 후 새 명단(대기 0명)으로 새 마감 시도
    assert.ok(button("모집 마감"), "OPEN이면 성공 뒤에도 새 마감 가능");
    previewOk(previewBody({ targetsVersion: HASH2, items: [confirmed(1), confirmed(2)] }));
    fx.on("POST", CLOSE_URL(), json(503, {}));
    await closeNow();
    assert.match(text(), /마감 여부가 아직 확정되지 않았어요/);
    assert.match(text(), /요청 당시 모집 마감 결과/); assert.match(text(), /마감 이력 9001/);
    assert.notEqual(keyOf(closeCalls(fx)[1]), keyOf(closeCalls(fx)[0]));
    // 재확인은 새 요청의 키로
    fx.on("POST", CLOSE_URL(), json(200, receiptBody({ closureId: 9002, notSelectedCount: 0 })));
    await press(button("같은 요청으로 마감 결과 확인"));
    assert.equal(keyOf(closeCalls(fx)[2]), keyOf(closeCalls(fx)[1]));
    assert.match(text(), /마감 이력 9002/);
  });
});

describe("이탈·계정 변경", () => {
  test("preview 조회 중 탭 숨김 → 늦은 preview 응답이 확인창을 열지 않음", async () => {
    await render();
    const late = lateIgnoringAbort(); fx.on("GET", PREVIEW_URL(), late.promise);
    await press(button("모집 마감"));
    await hide();
    late.resolve(json(200, previewBody())); await settle(20);
    await returnVisible();
    assert.equal(dialog(), null); assert.equal(closeCalls(fx).length, 0);
  });

  test("확인창 열린 채 blur → 확인창 닫힘, POST 없음, 복귀 후 자동 POST 없음", async () => {
    await render(); previewOk(); await openDialog();
    await act(async () => { window.dispatchEvent(new window.Event("blur")); }); await settle();
    assert.equal(dialog(), null);
    await returnVisible();
    assert.equal(dialog(), null); assert.equal(closeCalls(fx).length, 0);
  });

  test("POST 전송 뒤 pagehide → 미확정(롤백으로 보지 않음), 복귀 시 같은 요청 재확인만", async () => {
    await render(); previewOk();
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    await openDialog(); await act(async () => { click(confirmButton()); });
    await waitFor(() => closeCalls(fx).length === 1);
    await act(async () => { window.dispatchEvent(new window.Event("pagehide")); }); await settle();
    await act(async () => { window.dispatchEvent(new window.Event("pageshow")); }); await settle();
    assert.match(text(), /마감 여부가 아직 확정되지 않았어요/);
    assert.ok(button("같은 요청으로 마감 결과 확인")); assert.equal(button("모집 마감"), undefined);
  });

  test("한 날짜 POST 진행 중 다른 날짜의 마감 버튼 비활성(여러 날짜 동시 쓰기 방지)", async () => {
    await render(); previewOk();
    const reply = deferred(); fx.on("POST", CLOSE_URL(), reply.promise);
    await openDialog(); await act(async () => { click(confirmButton()); });
    await waitFor(() => closeCalls(fx).length === 1);
    assert.equal(button("모집 마감", SCHEDULE2).disabled, true);
    await press(button("모집 마감", SCHEDULE2));
    assert.equal(previewCalls(fx).length, 1, "다른 날짜 preview 없음");
    reply.resolve(json(200, receiptBody())); await settle();
    assert.equal(button("모집 마감", SCHEDULE2).disabled, false);
  });

  test("preview 401 → 패널이 로그인 확인 안내로 바뀜, '로그인 상태 확인'은 onCheckSession만 호출", async () => {
    await render();
    fx.on("GET", PREVIEW_URL(), json(401, {}));
    await press(button("모집 마감"));
    assert.match(text(), /로그인 상태를 확인한 뒤 마감을 진행해 주세요/);
    await press(button("로그인 상태 확인"));
    assert.equal(checks, 1); assert.equal(closeCalls(fx).length, 0);
  });

  test("최초 POST 401 → 결과·확인창 숨김 → 같은 고용주 복귀 뒤 '최신 명단으로 다시 준비'(자동 POST 없음)", async () => {
    await render(); previewOk();
    fx.on("POST", CLOSE_URL(), json(401, {}));
    await closeNow();
    assert.match(text(), /로그인 상태를 확인한 뒤 마감을 진행해 주세요/);
    await returnVisible();
    assert.ok(button("최신 명단으로 다시 준비"));
    assert.ok(!/마감 여부가 아직 확정되지 않았어요/.test(text()));
    assert.equal(closeCalls(fx).length, 1);
  });

  test("성공 뒤 다른 고용주로 복귀 → 이전 결과·마감 번호 미노출, 로그아웃(회원 없음)은 빈 화면", async () => {
    await render(); previewOk(); fx.on("POST", CLOSE_URL(), json(200, receiptBody()));
    await closeNow();
    await act(async () => { window.dispatchEvent(new window.Event("blur")); }); await settle();
    session = OTHER; await returnVisible();
    assert.ok(!text().includes("9001")); assert.ok(!text().includes("요청 당시 모집 마감 결과"));
    // App이 다른 회원으로 바뀐 경우
    await render(OTHER.id);
    assert.ok(!container.textContent.includes("9001"));
    await render(null);
    assert.equal(container.textContent, "");
    session = EMPLOYER; generation++; await render(EMPLOYER.id);
    assert.match(text(), /마감 이력 9001/, "같은 회원 복귀 시 자기 기록");
    assert.equal(closeCalls(fx).length, 1, "재진입만으로 POST 없음");
  });

  test("상세 이탈(패널 언마운트) 중 전처리 → POST 없음, 재진입은 같은 요청을 다시 보내지 않음", async () => {
    await render(); previewOk();
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    await openDialog(); await act(async () => { click(confirmButton()); }); await settle(4);
    generation++; await render();
    csrf.resolve(json(200, CSRF)); await settle(20);
    assert.equal(closeCalls(fx).length, 0);
    assert.ok(button("최신 명단으로 다시 준비"), "전처리 중단은 명확한 미전송");
    assert.ok(!/마감 여부가 아직 확정되지 않았어요/.test(text()));
  });
});
