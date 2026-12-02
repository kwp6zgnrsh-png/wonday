// App.tsx 전체를 jsdom에서 렌더링해 내 공고 → 공고 상세 → 날짜별 모집 현황 → 날짜 전체 작업 취소 연결을 확인한다(검증자 작성, 2026-12-02).
// 모든 fetch는 모의 함수이며 실제 서버·DB로 나가지 않는다(모의하지 않은 경로는 599로 기록만 한다). 실제 브라우저·Security 체인은 검증하지 않는다.
// App에는 모집 마감·전체 취소·인증 등 여러 훅이 창 focus 때 각각 /me를 확인한다. 그래서 이 파일은 일회성 /me 응답(fx.on)이 아니라
// meMode 변수로 '그 시점 서버의 /me 상태'를 모든 호출에 같게 적용한다(어느 훅이 먼저 소비하는지에 결과가 좌우되지 않게).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, empSchedule, mineBody, mineCalls } from "./farm-employer-support.mjs";
import { CANCEL_TIMEOUT, CANCEL_URL, CSRF_URL, HASH, HASH2, ME_URL, PREVIEW_URL, SCHEDULE, SCHEDULE2, bodyOf, cancelCalls, flow, keyOf,
  previewBody, previewCalls, receiptBody } from "./farm-work-cancel-all-support.mjs";
import * as close from "./farm-recruitment-close-support.mjs";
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
const P1 = (status = "OPEN", pendingCount = 1, confirmedCount = 2) => empPosting(1, { title: "[가상] 사과 수확", schedules: [
  empSchedule(SCHEDULE, "2026-12-20", { applicantCount: 4, pendingCount, confirmedCount, status, recruiting: status === "OPEN" }),
  empSchedule(SCHEDULE2, "2026-12-21")] });
let fx, clock, root, container, member, mine, meMode, meGate;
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
const cancelPanel = (date) => section(date)?.querySelector('[aria-label="날짜 전체 작업 취소"]');
const dialog = () => $('[role=dialog][aria-label="날짜 전체 작업 취소 확인"]');
const TRIGGER = "이 날짜 작업 전체 취소";
const cancelButton = (label = TRIGGER, date) => cancelPanel(date) && byText(cancelPanel(date), "button", label);
const closeButton = (label = "모집 마감", date) => section(date) && byText(section(date).querySelector('[aria-label="날짜별 모집 마감"]'), "button", label);
async function toDetail(start = true) {
  if (start) { await mount(); await press(byText(container, ".studio-links button", agriworkName)); }
  await nav("내 공고");
  await press([...container.querySelectorAll(".farm-management-farms button")][0]);
  await press(byText(container, ".farm-job-card", "[가상] 사과 수확"));
  assert.ok(section(), "날짜별 모집 현황: " + text().slice(0, 300));
}
async function choose(select, value) {
  await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, value); select.dispatchEvent(new window.Event("change", { bubbles: true })); });
  await settle(2);
}
async function cancelNow(label = TRIGGER) {
  await press(cancelButton(label)); assert.ok(dialog(), "확인창: " + (cancelPanel()?.textContent ?? "").slice(0, 200));
  await choose(dialog().querySelectorAll("select")[0], "FARM_CIRCUMSTANCES");
  await act(async () => { setInput(dialog().querySelector("textarea"), "농장 사정으로 취소"); }); await settle(2);
  await press(dialog().querySelector("button.primary"));
}
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
const meCalls = () => fx.calls.filter(c => c.url === ME_URL);

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installApplyTimers([CANCEL_TIMEOUT, 15000]); member = EMPLOYER; mine = () => mineBody([P1()]); meMode = "member"; meGate = null;
  fx.always("GET", ME_URL, () => {
    if (meMode === "pending") { meGate ??= deferred(); return meGate.promise.then(meReply); }
    return meReply();
  }).always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", MINE_URL, () => typeof mine === "function" ? json(200, mine()) : mine);
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore();
  assert.deepEqual(fx.unexpected.filter(u => u.includes("/work-cancellations") || u.includes("/recruitment-close") || u.includes("/api/farm/auth/")), [], "전체 취소·마감·농업 인증 경로는 모두 모의");
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) {
    const value = store.getItem(store.key(i)) ?? "";
    assert.ok(!/[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}/i.test(value) && !value.includes(HASH) && !value.includes(HASH2) && !value.includes(CSRF.token) && !value.includes("농장 사정으로 취소"),
      "브라우저 저장소에 요청 키·명단 확인값·토큰·사유 없음: " + store.key(i));
  }
  assert.ok(!/work-cancellations|[0-9a-f]{8}-[0-9a-f]{4}-4/i.test(location.href), "URL에 요청 키 없음");
});
// focus 확인 대기를 모든 /me 호출에 적용하고, 끝낼 때 같은 응답으로 모두 푼다.
async function focusPending() { meMode = "pending"; meGate = null; await windowEvent("focus"); }
// 호출마다 새 Response를 만든다(본문은 한 번만 읽을 수 있음).
function meReply() { return meMode === 500 || meMode === 403 ? json(meMode, {}) : member ? json(200, member) : json(401, {}); }
async function releaseMe(next) { const gate = meGate; meMode = next; gate?.resolve(); await settle(); }

describe("PR #91: 명시적 로그인 확인 복구", () => {
  for (const status of [401, 403]) for (const who of ["같은 고용주", "다른 고용주", "확인 실패"]) {
    test("성공 재확인 " + status + " → 로그인 확인 버튼만으로 " + who + " 확인, 추가 POST 없음", async () => {
      await toDetail();
      fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
      fx.on("POST", CANCEL_URL(), () => { mine = () => mineBody([P1("CLOSED", 0, 0)]); return json(200, receiptBody()); });
      await cancelNow();
      assert.match(cancelPanel().textContent, /새 취소 2명 · 기존 취소 1명 유지 · 미선정 처리 1명/);
      fx.on("POST", CANCEL_URL(), json(status, {}));
      await press(cancelButton("같은 요청으로 전체 취소 결과 확인"));
      assert.equal(cancelPanel(), undefined, "인증 거절 뒤 결과 숨김");
      member = who === "다른 고용주" ? OTHER : EMPLOYER;
      if (who === "확인 실패") meMode = 500;
      await press(byText(container, "button", "로그인 상태 확인"));
      if (who === "같은 고용주") {
        if (!section()) await toDetail(false);
        assert.match(cancelPanel().textContent, /새 취소 2명 · 기존 취소 1명 유지 · 미선정 처리 1명/);
        assert.ok(cancelPanel().querySelector("details"), "개별 취소 기록도 복구");
      } else {
        assert.ok(!text().includes("새 취소 2명"), "다른 회원·검증 실패에서 이전 결과 미노출");
      }
      assert.equal(cancelCalls(fx).length, 2, "로그인 확인·화면 복구만으로 POST 없음");
      assert.equal(keyOf(cancelCalls(fx)[0]), keyOf(cancelCalls(fx)[1]));
    });
  }
});

describe("PR #91: 성공 후 재조회 포커스", () => {
  for (const moved of [false, true]) test("공고 재조회 대기·완료 중 " + (moved ? "사용자가 옮긴 포커스 유지" : "같은 날짜 포커스 유지"), async () => {
    await toDetail();
    const original = cancelPanel();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    const post = deferred(); fx.on("POST", CANCEL_URL(), post.promise);
    await cancelNow();
    for (let n = 0; n < 20 && cancelCalls(fx).length === 0; n++) await settle(2);
    assert.equal(cancelCalls(fx).length, 1);
    assert.ok(original.contains(document.activeElement), "확인창을 닫은 뒤 같은 날짜에 포커스");
    const target = moved ? byText(section("2026-12-21"), "button", "이 날짜 지원자 조회") : document.activeElement;
    if (moved) await act(async () => { target.focus(); });
    const refresh = deferred(); mine = refresh.promise;
    post.resolve(json(200, receiptBody())); await settle();
    assert.ok(cancelPanel() === original, "재조회 대기 중 같은 패널 DOM");
    assert.ok(document.activeElement === target, "대기 중 포커스 유지");
    refresh.resolve(json(200, mineBody([P1("CLOSED", 0, 0)]))); await settle();
    assert.ok(cancelPanel() === original, "응답 후에도 패널을 다시 만들지 않음");
    assert.ok(target.isConnected && document.activeElement === target, "완료 뒤 사용자 포커스를 빼앗지 않음");
    assert.ok(cancelButton("같은 요청으로 전체 취소 결과 확인"));
    assert.match(cancelPanel().textContent, /새 취소 2명/);
    assert.equal(cancelCalls(fx).length, 1);
  });
});

describe("상세 연결", () => {
  test("날짜마다 '이 날짜 지원자 조회'·'모집 마감' 아래 '이 날짜 작업 전체 취소', 진입만으로 preview·CSRF·POST 없음", async () => {
    await toDetail();
    for (const date of ["2026-12-20", "2026-12-21"]) {
      assert.ok(byText(section(date), "button", "이 날짜 지원자 조회")); assert.ok(closeButton("모집 마감", date)); assert.ok(cancelButton(TRIGGER, date));
      const panels = [...section(date).querySelectorAll("section")].map(s => s.getAttribute("aria-label"));
      assert.ok(panels.indexOf("날짜별 모집 마감") < panels.indexOf("날짜 전체 작업 취소"), "모집 마감 아래 배치");
    }
    assert.equal(previewCalls(fx).length, 0); assert.equal(cancelCalls(fx).length, 0); assert.equal(fx.calls.filter(c => c.url === CSRF_URL).length, 0);
  });

  test("명시적 확정 → POST 1회 → 같은 공고·날짜 재조회(상태 '마감'·확정 0) + 요청 당시 결과 유지", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    const before = mineCalls(fx).length;
    fx.on("POST", CANCEL_URL(), () => { mine = () => mineBody([P1("CLOSED", 0, 0)]); return json(200, receiptBody()); });
    await cancelNow();
    assert.equal(cancelCalls(fx).length, 1);
    assert.deepEqual(bodyOf(cancelCalls(fx)[0]), { expectedTargetsVersion: HASH, reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "농장 사정으로 취소" });
    assert.ok(mineCalls(fx).length > before, "성공 후 재조회");
    assert.equal(section().querySelector(".badge").textContent, "마감");
    assert.match(cancelPanel().textContent, /새 취소 2명 · 기존 취소 1명 유지 · 미선정 처리 1명/);
    assert.ok(!cancelPanel("2026-12-21").textContent.includes("새 취소"), "다른 날짜에는 결과 없음");
    assert.ok(cancelButton("같은 요청으로 전체 취소 결과 확인"));
    assert.equal(cancelButton(TRIGGER), undefined, "CLOSED·성공 뒤 새 버튼 없음");
  });

  // 같은 회원·화면의 재조회는 기존 날짜와 성공 결과를 유지한다. 인증·문맥 변경에는 적용하지 않는다.
  test("성공 뒤 보조 재조회(내 공고) 500 → 날짜·결과 유지와 오류 안내, 다시 조회 성공 뒤에도 POST 추가 없음", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CANCEL_URL(), () => { mine = json(500, {}); return json(200, receiptBody()); });
    await cancelNow();
    assert.equal(cancelCalls(fx).length, 1);
    assert.ok(section(), "일시적 재조회 실패에도 날짜 유지");
    assert.match(cancelPanel().textContent, /새 취소 2명 · 기존 취소 1명 유지 · 미선정 처리 1명/);
    const retry = byText(container, ".farm-employer-query button", "다시 조회");
    assert.ok(retry, "조회 오류 안내·다시 조회: " + text().slice(0, 300));
    mine = () => mineBody([P1("CLOSED", 0, 0)]);
    await press(retry);
    assert.ok(section(), "다시 조회 뒤 날짜 목록");
    assert.match(cancelPanel().textContent, /새 취소 2명 · 기존 취소 1명 유지 · 미선정 처리 1명/, "보관된 취소 결과 유지");
    assert.equal(cancelCalls(fx).length, 1);
  });
});

describe("공고 상세의 공유 busy·준비 잠금(FarmEmployerPostingDetail 연결)", () => {
  test("모집 마감 POST 진행 중 모든 날짜의 전체 취소 버튼 비활성, 전체 취소 POST 진행 중 모집 마감 버튼 비활성", async () => {
    await toDetail();
    fx.on("GET", close.PREVIEW_URL(), json(200, close.previewBody()));
    const closing = deferred(); fx.on("POST", close.CLOSE_URL(), closing.promise);
    await press(closeButton());
    await act(async () => { click($('[role=dialog][aria-label="모집 마감 확인"] button.primary')); });
    for (let i = 0; i < 20 && close.closeCalls(fx).length === 0; i++) await settle(2);
    for (const date of ["2026-12-20", "2026-12-21"]) assert.equal(cancelButton(TRIGGER, date).disabled, true, "모집 마감 중 전체 취소 비활성 " + date);
    closing.resolve(json(200, close.receiptBody())); await settle();
    assert.equal(cancelButton(TRIGGER, "2026-12-21").disabled, false);
    fx.on("GET", PREVIEW_URL(1, SCHEDULE2), json(200, previewBody({ workScheduleId: SCHEDULE2, workDate: "2026-12-21" })));
    const cancelling = deferred(); fx.on("POST", CANCEL_URL(1, SCHEDULE2), cancelling.promise);
    await press(cancelButton(TRIGGER, "2026-12-21"));
    await choose(dialog().querySelectorAll("select")[0], "OTHER");
    await act(async () => { click(dialog().querySelector("button.primary")); });
    for (let i = 0; i < 20 && cancelCalls(fx).length === 0; i++) await settle(2);
    assert.equal(closeButton("모집 마감", "2026-12-21").disabled, true, "전체 취소 중 모집 마감 비활성");
    cancelling.resolve(json(200, receiptBody({ workScheduleId: SCHEDULE2 }))); await settle();
  });
  test("모집 마감 확인창이 열린 동안 전체 취소는 preview 없음(공유 잠금)", async () => {
    await toDetail();
    fx.on("GET", close.PREVIEW_URL(), json(200, close.previewBody()));
    await press(closeButton());
    await press(cancelButton(TRIGGER, "2026-12-21"));
    assert.equal(previewCalls(fx).length, 0); assert.equal(dialog(), null);
  });
});

describe("결과 미확정·409의 App 수준 보존", () => {
  test("POST 503 → 미확정, 내 공고로 나갔다 다시 들어와도 미확정·같은 요청 확인만 → 같은 키 재확인 200", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CANCEL_URL(), json(503, {}));
    await cancelNow();
    assert.match(cancelPanel().textContent, /전체 취소 여부가 아직 확정되지 않았어요/);
    await toDetail(false);
    assert.match(cancelPanel().textContent, /전체 취소 여부가 아직 확정되지 않았어요/, "App 메모리 기록 유지");
    assert.equal(cancelButton(TRIGGER), undefined);
    assert.equal(cancelCalls(fx).length, 1, "재진입만으로 POST 없음");
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await press(cancelButton("같은 요청으로 전체 취소 결과 확인"));
    assert.equal(keyOf(cancelCalls(fx)[1]), keyOf(cancelCalls(fx)[0])); assert.equal(cancelCalls(fx)[1].init.body, cancelCalls(fx)[0].init.body);
    assert.match(cancelPanel().textContent, /새 취소 2명/);
  });

  test("WORK_CANCELLATION_TARGETS_CHANGED 409 → 새 preview·새 확인창·새 키", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CANCEL_URL(), json(409, { code: "WORK_CANCELLATION_TARGETS_CHANGED" }));
    await cancelNow();
    assert.match(cancelPanel().textContent, /명단이 변경됐어요/);
    fx.on("GET", PREVIEW_URL(), json(200, previewBody({ targetsVersion: HASH2 })));
    fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
    await cancelNow("최신 명단으로 전체 취소 다시 준비");
    assert.notEqual(keyOf(cancelCalls(fx)[1]), keyOf(cancelCalls(fx)[0]));
    assert.equal(bodyOf(cancelCalls(fx)[1]).expectedTargetsVersion, HASH2);
  });
});

describe("focus 확인: 모든 훅의 /me에 같은 서버 상태 적용", () => {
  test("focus 한 번에 /me가 여러 번(훅별) 호출되고 preview·POST는 없음", async () => {
    await toDetail();
    const mark = fx.calls.length;
    await windowEvent("focus");
    const after = flow({ calls: fx.calls.slice(mark) });
    assert.ok(after.length >= 2 && after.every(x => x === "me"), "훅별 본인 확인만: " + after.join(","));
  });

  test("focus /me 대기 → 모집 마감·전체 취소 패널 모두 차단, 공고·날짜·'이 날짜 지원자 조회' 유지 → 200 뒤 복구", async () => {
    await toDetail();
    await focusPending();
    assert.ok(section(), "공고·날짜 유지");
    assert.ok(byText(section(), "button", "이 날짜 지원자 조회"));
    assert.equal(closeButton(), undefined, "모집 마감 차단"); assert.equal(cancelButton(), undefined, "전체 취소 차단");
    assert.match(cancelPanel().textContent, /로그인 상태를 확인한 뒤 전체 취소를 진행해 주세요/);
    await releaseMe("member");
    assert.ok(closeButton()); assert.ok(cancelButton());
  });

  test("focus /me 500(일시 오류) → 두 패널만 차단, 지원자 조회 진입 가능, 미확정 기록은 다음 200 뒤 그대로", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CANCEL_URL(), json(503, {}));
    await cancelNow();
    meMode = 500; await windowEvent("focus");
    assert.ok(section()); assert.equal(cancelButton("같은 요청으로 전체 취소 결과 확인"), undefined); assert.equal(closeButton(), undefined);
    assert.ok(!cancelPanel().textContent.includes("아직 확정되지 않았어요"), "차단 중 기록 숨김");
    meMode = "member"; await windowEvent("focus");
    assert.match(cancelPanel().textContent, /전체 취소 여부가 아직 확정되지 않았어요/);
    assert.equal(cancelButton(TRIGGER), undefined); assert.equal(cancelCalls(fx).length, 1, "복구만으로 POST 없음");
    fx.always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])));
    meMode = 500; await windowEvent("focus");
    assert.equal(cancelButton("같은 요청으로 전체 취소 결과 확인"), undefined, "다시 일시 오류로 차단");
    meMode = "member"; // 지원자 목록 자체의 본인 확인은 성공하는 상황(포커스 확인만 일시 실패)
    await press(byText(section(), "button", "이 날짜 지원자 조회"));
    assert.ok($(".farm-management-applicant"), "일시 오류 중에도 지원자 조회 진입");
  });

  for (const result of [403, "other", "logout"]) {
    test("성공 뒤 focus에서 " + result + " 확인 → 상세 전체 숨김·이전 결과 미노출, 같은 고용주 확인 뒤에만 복구", async () => {
      await toDetail();
      fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
      fx.on("POST", CANCEL_URL(), json(200, receiptBody()));
      await cancelNow();
      assert.match(cancelPanel().textContent, /새 취소 2명/);
      await windowEvent("blur");
      if (result === 403) meMode = 403; else member = result === "other" ? OTHER : null;
      await windowEvent("focus");
      assert.equal(section(), null); assert.equal($(".farm-employer-job-detail"), null);
      assert.ok(!text().includes("새 취소 2명") && !text().includes("변경 8001"), "이전 전체 취소 결과 미노출");
      assert.ok(byText(container, "button", "로그인 상태 확인"));
      meMode = 500; member = EMPLOYER; await windowEvent("focus");
      assert.ok(!text().includes("새 취소 2명"), "일시 오류로 확인된 변경을 해제하지 않음");
      meMode = "member"; await windowEvent("focus");
      if (!section()) await press(byText(container, "button", "로그인 상태 확인"));
      if (!section()) await toDetail(false);
      assert.match(cancelPanel().textContent, /새 취소 2명/, "같은 고용주 확인 뒤 자기 기록 복구");
      assert.equal(cancelCalls(fx).length, 1, "복구만으로 POST 없음");
    });
  }

  test("전체 취소 POST 401 → 공고 상세 전체 숨김(전체 취소 훅의 세션 변경도 상세를 가림), 같은 고용주 확인 뒤 '다시 준비'(자동 POST 없음)", async () => {
    await toDetail();
    fx.on("GET", PREVIEW_URL(), json(200, previewBody()));
    fx.on("POST", CANCEL_URL(), json(401, {}));
    await cancelNow();
    assert.equal(section(), null); assert.equal($(".farm-employer-job-detail"), null);
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    await windowEvent("focus");
    if (!section()) await press(byText(container, "button", "로그인 상태 확인"));
    if (!section()) await toDetail(false);
    assert.ok(cancelButton("최신 명단으로 전체 취소 다시 준비"), "같은 고용주 확인 뒤 새 준비 경로: " + (cancelPanel()?.textContent ?? "").slice(0, 200));
    assert.equal(cancelCalls(fx).length, 1);
  });

  test("preview 조회 중 pagehide → 확인창 없음, pageshow 뒤 /me 확인만(자동 preview·POST 없음)", async () => {
    await toDetail();
    const reply = deferred(); fx.on("GET", PREVIEW_URL(), reply.promise);
    await act(async () => { click(cancelButton()); }); await settle(4);
    await windowEvent("pagehide");
    reply.resolve(json(200, previewBody())); await settle(20);
    const mark = fx.calls.length;
    await windowEvent("pageshow");
    assert.equal(dialog(), null);
    assert.ok(flow({ calls: fx.calls.slice(mark) }).every(x => x === "me"), "복귀 시 본인 확인만");
    assert.equal(cancelCalls(fx).length, 0); assert.equal(previewCalls(fx).length, 1);
  });
});

describe("기존 지원자 선정 경로 영향", () => {
  async function toApplicantDetail() {
    fx.always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
      .always("GET", DETAIL_URL(101), () => json(200, detail(1)));
    Object.defineProperty(document, "hasFocus", { configurable: true, value: () => true });
    await toDetail();
    await press(byText(section(), "button", "이 날짜 지원자 조회"));
    await press(byText(container, ".farm-management-applicant", "가상 지원자 1"));
    assert.ok($(".farm-applicant-detail"), "지원자 상세");
  }
  for (const status of ["member", 500]) {
    test("선정 POST 진행 중 모든 /me focus 확인 대기·" + (status === "member" ? 200 : 500) + " → 선정 요청 유지·지원자 상세 동일 DOM, 전체 취소 요청 없음", async () => {
      try {
        await toApplicantDetail();
        const original = $(".farm-applicant-detail");
        const selection = deferred(); fx.on("POST", SELECT_URL(), selection.promise);
        await press(byText(container, ".farm-applicant-selection button", "이 근로자 선정"));
        await act(async () => { click(byText($('[role=dialog]'), "button", "선정 확정")); });
        for (let i = 0; i < 20 && selectCalls(fx).length === 0; i++) await settle(2);
        assert.equal(selectCalls(fx).length, 1);
        await focusPending();
        assert.equal($(".farm-applicant-detail"), original, "확인 대기 중 같은 상세");
        assert.equal(selectCalls(fx)[0].signal.aborted, false);
        await releaseMe(status);
        assert.equal($(".farm-applicant-detail"), original, "확인 결과 뒤에도 같은 상세");
        assert.equal(selectCalls(fx)[0].signal.aborted, false);
        meMode = "member";
        selection.resolve(json(201, selectionReceipt())); await settle();
        assert.match($('[aria-label="지원자 선정"]')?.textContent ?? "", /선정을 완료했어요/);
        assert.equal(cancelCalls(fx).length, 0); assert.equal(previewCalls(fx).length, 0);
      } finally { delete document.hasFocus; }
    });
  }
  test("선정 상세에서 focus로 다른 고용주 확인 → 지원자 정보 숨김, 같은 고용주 뒤 복구", async () => {
    try {
      await toApplicantDetail();
      await windowEvent("blur"); member = OTHER; await windowEvent("focus");
      assert.equal($(".farm-applicant-detail"), null); assert.ok(!text().includes("가상 지원자 1"));
      member = EMPLOYER; await windowEvent("focus");
      assert.ok($(".farm-management-applicant"), "같은 고용주 확인 뒤 지원자 조회 복구");
    } finally { delete document.hasFocus; }
  });
});
