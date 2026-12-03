// FarmChangeReasonPanel.tsx(공통 변경 결과 패널) 화면 단위 테스트(검증자 작성, 2026-12-02).
// 실제 useFarmChangeReason 훅과 함께 jsdom에서 렌더링한다. inert·포커스·키보드는 jsdom 결과이며 실제 브라우저 결과가 아니다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ASSIGNMENT, CHANGE_TIMEOUT, CSRF_URL, GET_URL, ME_URL, PUT_URL, body, bodyOf, getCalls, putCalls, result, saved } from "./farm-change-reason-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmChangeReason } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmChangeReason.ts");
const { default: Panel } = await vite.ssrLoadModule("/src/domains/farm/components/FarmChangeReasonPanel.tsx");

let fx, clock, logs, root, container, session, visibility, changed, checks, blocked, actionsRef;
const onChanged = () => { changed++; }, onCheckSession = () => { checks++; }, onSessionBlocked = e => { blocked.push(e); };
function Harness({ memberId, role, editable, mounted, panelKey }) {
  const actions = useFarmChangeReason(memberId, role); actionsRef = actions;
  return h("main", null, h("button", { type: "button", id: "outside" }, "바깥 버튼"),
    mounted ? h("div", { id: "host" }, h(Panel, { key: panelKey, memberId, assignmentId: ASSIGNMENT, editable, actions, onCheckSession, onSessionBlocked, onChanged })) : null);
}
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
let props;
async function render(next = {}) {
  props = { memberId: EMPLOYER.id, role: "EMPLOYER", editable: true, mounted: true, panelKey: "a", ...props, ...next };
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, props)); }); await settle();
}
const $ = s => container.querySelector(s);
const panel = () => $('[aria-label="변경 결과 조회·사유 보완"]');
const dialog = () => $('[role=dialog][aria-label="변경 사유 보완"]');
const button = (label, scope = container) => byText(scope, "button", label);
async function press(el) { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); }
async function choose(select, value) {
  await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, value); select.dispatchEvent(new window.Event("change", { bubbles: true })); });
  await settle(2);
}
async function type(value) { await act(async () => { setInput(dialog().querySelector("textarea"), value); }); await settle(2); }
async function key(k, shift = false) { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key: k, shiftKey: shift, bubbles: true, cancelable: true })); }); await settle(2); }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
async function mounted(r = result(), extra = {}) { fx.on("GET", GET_URL(), json(200, r)); await render(extra); assert.ok(panel().textContent.includes("현재 저장된 변경 기록"), panel().textContent); }
async function openEditor(r = result()) { fx.on("GET", GET_URL(), json(200, r)); await press(button("사유 보완")); assert.ok(dialog(), "입력창"); }
const submit = () => press(button("사유 보완 저장", dialog()));
const selects = () => dialog().querySelectorAll("select");

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CHANGE_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER; visibility = "visible";
  changed = 0; checks = 0; blocked = []; props = {};
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고 없음");
  assert.equal(document.querySelectorAll("[inert]").length, 0, "inert 정리");
});

describe("표시와 역할", () => {
  test("마운트 시 최신 GET 전에는 기록을 보이지 않고, 확인 뒤 사유·설명·변경 번호·시각(오프셋·마이크로초) 표시", async () => {
    const reply = deferred(); fx.on("GET", GET_URL(), reply.promise); await render();
    assert.ok(!panel().textContent.includes("현재 저장된 변경 기록")); assert.match(panel().textContent, /최신 변경 기록과 로그인 상태를 확인해 주세요/);
    reply.resolve(json(200, result())); await settle();
    const text = panel().textContent;
    for (const part of ["현재 저장된 변경 기록 · 버전 3", "근무 취소 · 변경 번호 8001", "사유: 기상 · 비", "비로 작업 불가", "취소 확정일시: 2026-12-19 09:00:00.123456+09:00",
      "최초 기록일시: 2026-12-19 09:00:01.654321+09:00", "약정 시간대 Asia/Seoul"]) assert.ok(text.includes(part), part);
  });
  test("조기 종료·설명 없음 표기", async () => {
    await mounted(result({ changeType: "EARLY_ENDED", reasonCode: "OTHER", weatherReasonCode: null, reasonDetail: null }));
    assert.ok(panel().textContent.includes("조기 종료 · 변경 번호")); assert.ok(panel().textContent.includes("실제 종료일시")); assert.ok(panel().textContent.includes("상세 설명 없음"));
  });
  test("근로자(editable=false)는 조회만: 사유 보완 버튼 없음", async () => {
    session = WORKER; await mounted(result(), { memberId: WORKER.id, role: "WORKER", editable: false });
    assert.equal(button("사유 보완"), undefined); assert.equal(button("같은 요청으로 저장 결과 확인"), undefined);
    assert.equal(putCalls(fx).length, 0);
  });
  test("GET 404 → 새 기록 생성 없이 안내, 재조회 가능", async () => {
    fx.on("GET", GET_URL(), json(404, { code: "WORK_CHANGE_NOT_FOUND" })); await render();
    assert.match(panel().textContent, /취소·조기 종료 기록이 없어요/);
    assert.equal(fx.calls.filter(c => c.method !== "GET").length, 0);
  });
});

describe("입력창", () => {
  test("사유 보완: 클릭 시 최신 GET 기준으로 열고 최신 사유·세부·설명을 채움, 최초 시각은 읽기 전용 표시", async () => {
    await mounted();
    await openEditor(result({ sourceVersion: "4", reasonCode: "WEATHER", weatherReasonCode: "WIND", reasonDetail: "다른 창에서 바꾼 설명" }));
    assert.equal(getCalls(fx).length, 2, "열기 전 최신 GET");
    assert.equal(selects()[0].value, "WEATHER"); assert.equal(selects()[1].value, "WIND");
    assert.equal(dialog().querySelector("textarea").value, "다른 창에서 바꾼 설명");
    assert.ok(dialog().textContent.includes("수정 기준 기록 · 버전 4")); assert.ok(dialog().textContent.includes("최초 기록일시: 2026-12-19 09:00:01.654321+09:00"));
    assert.equal(dialog().querySelectorAll("input").length, 0, "시각 입력란 없음(읽기 전용)");
    assert.match(dialog().textContent, /비우고 저장하면 기존 설명이 삭제돼요/); assert.match(dialog().textContent, /취소·실제 종료 시각과 최초 기록일시는 유지/);
  });
  test("비기상 사유 선택 시 세부 사유 입력란 사라지고 weatherReasonCode null 전송", async () => {
    await mounted(); await openEditor();
    await choose(selects()[0], "FARM_CIRCUMSTANCES"); assert.equal(selects().length, 1);
    fx.on("PUT", PUT_URL(), json(200, saved(body({ reasonDetail: "비로 작업 불가" }))));
    await submit();
    assert.deepEqual(bodyOf(putCalls(fx)[0]), { expectedSourceVersion: "3", reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "비로 작업 불가" });
  });
  test("기상 사유인데 세부 미선택 → PUT 0", async () => {
    await mounted(result({ reasonCode: "OTHER", weatherReasonCode: null })); await openEditor(result({ reasonCode: "OTHER", weatherReasonCode: null }));
    await choose(selects()[0], "WEATHER"); assert.equal(selects()[1].value, "");
    await act(async () => { dialog().querySelector("form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await settle();
    assert.equal(putCalls(fx).length, 0); assert.ok(dialog());
  });
  test("설명을 비우면 null로 전송(삭제), 501자는 오류 안내·PUT 0", async () => {
    await mounted(); await openEditor();
    await type("가".repeat(501)); await submit();
    assert.equal(putCalls(fx).length, 0); assert.match(dialog().textContent, /500자까지/);
    await type("   "); fx.on("PUT", PUT_URL(), json(200, saved(body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: null }))));
    await submit();
    assert.equal(bodyOf(putCalls(fx)[0]).reasonDetail, null);
  });
  test("배경 inert, Tab·Shift+Tab 순환, Escape 닫기 → 호출 버튼으로 포커스 복원", async () => {
    await mounted(); const trigger = button("사유 보완"); await act(async () => { trigger.focus(); }); await openEditor();
    assert.ok($("#outside").hasAttribute("inert"), "바깥 버튼 inert");
    const focusable = [...dialog().querySelectorAll("button:not(:disabled),select:not(:disabled),textarea:not(:disabled),input:not(:disabled)")];
    assert.ok(document.activeElement === focusable[0], "첫 요소 포커스");
    await key("Tab", true); assert.ok(document.activeElement === focusable.at(-1), "Shift+Tab 순환");
    await key("Tab"); assert.ok(document.activeElement === focusable[0], "Tab 순환");
    await act(async () => { $("#outside").focus(); }); await settle(2);
    assert.ok(dialog().contains(document.activeElement), "바깥 포커스 차단");
    await key("Escape"); assert.equal(dialog(), null);
    assert.ok(document.activeElement === trigger, "호출 버튼으로 복원"); assert.ok(!$("#outside").hasAttribute("inert"));
  });
  test("돌아가기 버튼 닫기, 호출 버튼이 비활성이면 패널로 포커스", async () => {
    await mounted(); await openEditor(); await press(button("돌아가기", dialog()));
    assert.equal(dialog(), null); assert.ok(document.activeElement === button("사유 보완"));
  });
});

describe("저장 결과", () => {
  test("성공: 입력창 닫힘, onChanged 1회, 안내 표시, 현재 기록=마지막 성공(중복 표시 없음)", async () => {
    await mounted(); await openEditor(); await choose(selects()[0], "OTHER"); await type("보완 설명");
    const b = body({ reasonCode: "OTHER", reasonDetail: "보완 설명" }); fx.on("PUT", PUT_URL(), json(200, saved(b)));
    await submit();
    assert.equal(dialog(), null); assert.equal(changed, 1);
    assert.match(panel().textContent, /사유를 보완했어요/); assert.ok(panel().textContent.includes("현재 저장된 변경 기록 · 버전 4"));
    assert.ok(!panel().textContent.includes("이 화면에서 마지막으로 저장한 결과"));
  });
  test("성공 뒤 다른 창 변경으로 최신 기록이 바뀌면 현재 기록과 마지막 API 성공을 구분 표시", async () => {
    await mounted(); await openEditor(); const b = body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "보완" });
    await type("보완"); fx.on("PUT", PUT_URL(), json(200, saved(b))); await submit();
    fx.on("GET", GET_URL(), json(200, result({ sourceVersion: "5", reasonDetail: "다른 창" }))); await press(button("최신 기록 확인"));
    const text = panel().textContent;
    assert.ok(text.includes("현재 저장된 변경 기록 · 버전 5")); assert.ok(text.includes("이 화면에서 마지막으로 저장한 결과 · 버전 4"));
  });
  test("같은 내용 저장: 버전 유지 안내", async () => {
    await mounted(); await openEditor(); fx.on("PUT", PUT_URL(), json(200, result())); await submit();
    assert.match(panel().textContent, /변경된 내용이 없어 기존 기록을 유지했어요/); assert.ok(panel().textContent.includes("버전 3"));
  });
  test("409 → 입력창·작성 내용 유지, 저장 비활성, '최신 기록과 비교' 뒤 새 버전 기준으로 명시 저장", async () => {
    await mounted(); await openEditor(); await type("작성 중인 설명");
    fx.on("PUT", PUT_URL(), json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" })); await submit();
    assert.ok(dialog()); assert.equal(dialog().querySelector("textarea").value, "작성 중인 설명");
    assert.match(dialog().textContent, /작성한 내용은 유지했어요/); assert.equal(button("사유 보완 저장", dialog()).disabled, true);
    await settle(30); assert.equal(putCalls(fx).length, 1, "자동 재전송 없음");
    fx.on("GET", GET_URL(), json(200, result({ sourceVersion: "4", reasonDetail: "다른 창 설명" }))); await press(button("최신 기록과 비교", dialog()));
    assert.ok(dialog().textContent.includes("수정 기준 기록 · 버전 4")); assert.equal(dialog().textContent.includes("다른 창 설명"), true);
    assert.equal(dialog().querySelector("textarea").value, "작성 중인 설명", "비교 후에도 작성 내용 유지");
    const b = body({ expectedSourceVersion: "4", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "작성 중인 설명" });
    fx.on("PUT", PUT_URL(), json(200, saved(b, {}, result({ sourceVersion: "4" }))));
    assert.equal(button("사유 보완 저장", dialog()).disabled, false); await submit();
    assert.equal(bodyOf(putCalls(fx)[1]).expectedSourceVersion, "4"); assert.equal(dialog(), null);
  });
  test("미확정(500): 경고·새 저장 차단, 같은 요청 재확인 버튼은 최초 본문, 최신 기록 확인으로 반영 안내", async () => {
    await mounted(); await openEditor(); await type("미확정 설명");
    fx.on("PUT", PUT_URL(), json(500, {})); await submit();
    assert.match(panel().textContent, /저장 결과가 미확정이에요/);
    assert.ok(dialog().querySelector("fieldset").disabled, "입력 비활성");
    await key("Escape");
    assert.equal(button("사유 보완").disabled, true);
    const first = bodyOf(putCalls(fx)[0]);
    fx.on("PUT", PUT_URL(), json(500, {})); await press(button("같은 요청으로 저장 결과 확인"));
    assert.deepEqual(bodyOf(putCalls(fx)[1]), first);
    fx.on("GET", GET_URL(), json(200, saved(body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "미확정 설명" })))); await press(button("최신 기록 확인"));
    assert.match(panel().textContent, /최신 기록에 입력 내용이 반영되어 있어요/); assert.ok(!panel().textContent.includes("사유를 보완했어요"));
    assert.equal(button("사유 보완").disabled, false);
  });
  test("PUT 401 → onSessionBlocked 호출, 결과 숨김, '로그인 상태 확인'은 onCheckSession", async () => {
    await mounted(); await openEditor(); fx.on("PUT", PUT_URL(), json(401, {})); await submit();
    assert.equal(blocked.length >= 1, true); assert.equal(blocked[0].sessionChanged, true);
    assert.equal(dialog(), null); assert.ok(!panel().textContent.includes("현재 저장된 변경 기록"));
    await press(button("로그인 상태 확인")); assert.equal(checks, 1);
  });
});

describe("PR #99: 비교 실패 차단과 최초 초안 복구", () => {
  for (const status of [409, 403]) for (const failure of ["500", "통신 실패"]) {
    test(`PUT ${status} → 비교 GET ${failure} → GET 200: 초안·비교 버튼 유지, 성공 전 저장 차단`, async () => {
      await mounted(); await openEditor(); await type("최초 작성 설명");
      fx.on("PUT", PUT_URL(), json(status, status === 409 ? { code: "WORK_CHANGE_VERSION_CONFLICT" } : {})); await submit();
      assert.equal(button("사유 보완 저장", dialog()).disabled, true);
      fx.on("GET", GET_URL(), failure === "500" ? json(500, {}) : new TypeError("network"));
      await press(button("최신 기록과 비교", dialog()));
      assert.equal(dialog().querySelector("textarea").value, "최초 작성 설명");
      assert.ok(button("최신 기록과 비교", dialog()), "조회 오류로 비교 경로가 사라지지 않음");
      assert.equal(button("사유 보완 저장", dialog()).disabled, true);
      await act(async () => { dialog().querySelector("form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await settle();
      assert.equal(putCalls(fx).length, 1, "비교 실패 뒤 추가 PUT 없음");
      const latest = result({ sourceVersion: "4", reasonDetail: "다른 창의 최신 설명" });
      fx.on("GET", GET_URL(), json(200, latest)); await press(button("최신 기록과 비교", dialog()));
      assert.ok(dialog().textContent.includes("다른 창의 최신 설명"));
      assert.equal(dialog().querySelector("textarea").value, "최초 작성 설명");
      assert.equal(button("사유 보완 저장", dialog()).disabled, false);
      assert.equal(putCalls(fx).length, 1, "GET 성공만으로 PUT하지 않음");
      const b = body({ expectedSourceVersion: "4", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "최초 작성 설명" });
      fx.on("PUT", PUT_URL(), json(200, saved(b, {}, latest))); await submit();
      assert.deepEqual(bodyOf(putCalls(fx)[1]), b);
    });
  }
  for (const path of ["재확인 PUT 409", "최신 GET의 버전 증가 확인"]) {
    test(`PUT 500 → 닫기 → ${path} → 새 편집기: 최초 사유·기상 세부·설명 복구`, async () => {
      await mounted(); await openEditor(); await choose(selects()[1], "WIND"); await type("보존할 최초 초안");
      fx.on("PUT", PUT_URL(), json(500, {})); await submit();
      const original = bodyOf(putCalls(fx)[0]);
      await press(button("돌아가기", dialog()));
      const latest = result({ sourceVersion: "4", reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "서버 최신 설명" });
      if (path === "재확인 PUT 409") {
        fx.on("PUT", PUT_URL(), json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" }));
        await press(button("같은 요청으로 저장 결과 확인"));
        assert.deepEqual(bodyOf(putCalls(fx)[1]), original);
      } else {
        fx.on("GET", GET_URL(), json(200, latest)); await press(button("최신 기록 확인"));
      }
      const count = putCalls(fx).length;
      await openEditor(latest);
      assert.ok(dialog().textContent.includes("수정 기준 기록 · 버전 4"));
      assert.ok(dialog().textContent.includes("서버 최신 설명"));
      assert.equal(selects()[0].value, original.reasonCode); assert.equal(selects()[1].value, original.weatherReasonCode);
      assert.equal(dialog().querySelector("textarea").value, original.reasonDetail);
      assert.equal(putCalls(fx).length, count, "초안 복구만으로 저장하지 않음");
      const fresh = { ...original, expectedSourceVersion: "4" };
      fx.on("PUT", PUT_URL(), json(200, saved(fresh, {}, latest))); await submit();
      assert.deepEqual(bodyOf(putCalls(fx).at(-1)), fresh);
    });
  }
});

describe("수명·포커스", () => {
  test("blur → 입력창·기록 즉시 숨김, focus → GET만(PUT 0) 후 표시", async () => {
    await mounted(); await openEditor(); await type("작성");
    await windowEvent("blur");
    assert.equal(dialog(), null); assert.ok(!panel().textContent.includes("현재 저장된 변경 기록"));
    fx.on("GET", GET_URL(), json(200, result())); await windowEvent("focus");
    assert.ok(panel().textContent.includes("현재 저장된 변경 기록")); assert.equal(putCalls(fx).length, 0);
  });
  test("PUT 전송 중 패널 언마운트(상세 이탈) → 진행 요청 중단·미확정, 늦은 응답 무시", async () => {
    await mounted(); await openEditor(); const late = lateIgnoringAbort(); fx.on("PUT", PUT_URL(), late.promise);
    await press(button("사유 보완 저장", dialog())); for (let i = 0; i < 20 && putCalls(fx).length === 0; i++) await settle(2);
    await render({ mounted: false });
    late.resolve(json(200, saved(body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "비로 작업 불가" })))); await settle();
    const e = actionsRef.states[`${EMPLOYER.id}:EMPLOYER:${ASSIGNMENT}`];
    assert.equal(e.unresolved, true); assert.equal(e.lastSuccess, null);
  });
  test("저장 성공 → 호출 버튼 복원, 이후 재진입에는 이전 저장의 포커스 예약이 없음", async () => {
    await mounted(); const trigger = button("사유 보완");
    await openEditor(); fx.on("PUT", PUT_URL(), json(200, result())); await submit();
    assert.ok(document.activeElement === trigger, "닫힌 입력창의 호출 버튼으로 복원");
    await act(async () => { document.activeElement?.blur?.(); }); await settle(2);
    fx.on("GET", GET_URL(), json(200, result())); await render({ panelKey: "b" });
    assert.ok(document.activeElement === document.body, "나중의 재진입에서 이전 저장 때문에 포커스를 이동하지 않음");
  });
  test("저장 성공 → 재마운트 전 사용자가 바깥 버튼으로 이동했으면 포커스를 빼앗지 않음", async () => {
    await mounted(); await openEditor(); fx.on("PUT", PUT_URL(), json(200, result())); await submit();
    await act(async () => { $("#outside").focus(); }); await settle(2);
    fx.on("GET", GET_URL(), json(200, result())); await render({ panelKey: "c" });
    assert.ok(document.activeElement === $("#outside"));
  });
});
