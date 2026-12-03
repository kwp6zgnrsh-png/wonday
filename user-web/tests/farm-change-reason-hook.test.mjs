// useFarmChangeReason.ts(회원·근무별 변경 결과 조회·사유 보완 상태) 단위 테스트(검증자 작성, 2026-12-02).
// React/jsdom + 모의 fetch. 문서 가시성은 테스트가 모의하고 매 테스트 뒤 복구한다. 실제 브라우저의 탭 전환·bfcache는 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ASSIGNMENT, CHANGE_TIMEOUT, CSRF_URL, GET_URL, ME_URL, PUT_URL, body, bodyOf, getCalls, putCalls, result, saved } from "./farm-change-reason-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmChangeReason, changeReasonKey } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmChangeReason.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, root, container, hook, session, visibility;
function Harness({ memberId, role }) { hook = useFarmChangeReason(memberId, role); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id, role = "EMPLOYER") {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, role })); });
  await settle();
}
const KEY = (m = EMPLOYER.id, role = "EMPLOYER") => changeReasonKey(m, ASSIGNMENT, role);
const entry = (m, role) => hook.states[KEY(m, role)];
async function load(reply) { if (reply !== undefined) fx.on("GET", GET_URL(), reply); let p; await act(async () => { p = hook.load(ASSIGNMENT); }); await settle(); return p; }
// 진행 중 저장 약속을 배열로 감싸 돌려준다(await가 약속 완료를 기다리지 않도록).
async function begin(b, retry = false) { let p; await act(async () => { p = hook.save(ASSIGNMENT, b, retry); }); return [p]; }
async function attempt(b, retry = false) { const [p] = await begin(b, retry); await settle(); return await p; }
async function save(reply, b = body(), retry = false) { if (reply !== undefined) fx.on("PUT", PUT_URL(), reply); return attempt(b, retry); }
async function windowEvent(name) { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await settle(); }
const waitFor = async cond => { for (let i = 0; i < 40 && !cond(); i++) await settle(2); assert.ok(cond(), "조건 대기"); };
async function ready(r = result()) { await render(); assert.equal((await load(json(200, r))).sourceVersion, r.sourceVersion); }
async function unresolvedBy500(b = body()) { await ready(); assert.equal(await save(json(500, {}), b), null); assert.equal(entry().unresolved, true); return b; }

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CHANGE_TIMEOUT, 15000]); logs = captureConsole(); session = EMPLOYER; visibility = "visible";
  localStorage.clear(); sessionStorage.clear();
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => visibility });
  fx.always("GET", ME_URL, () => typeof session === "function" ? session() : session ? json(200, session) : json(401, {}));
  fx.always("GET", CSRF_URL, () => json(200, CSRF));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore(); delete document.visibilityState;
  assert.deepEqual(fx.unexpected, [], "모의하지 않은 요청 없음");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고 없음");
  for (const store of [localStorage, sessionStorage]) assert.equal(store.length, 0, "브라우저 저장소에 기록 없음");
});

describe("조회와 정상 저장", () => {
  test("조회 성공 → current 표시, 진행 중 중복 조회는 무시", async () => {
    await render(); const reply = deferred(); fx.on("GET", GET_URL(), reply.promise);
    let first; await act(async () => { first = hook.load(ASSIGNMENT); }); await settle();
    assert.equal(entry().loading, true);
    assert.equal(await (async () => { let p; await act(async () => { p = hook.load(ASSIGNMENT); }); return p; })(), null);
    reply.resolve(json(200, result())); await settle(); await first;
    assert.equal(entry().current.sourceVersion, "3"); assert.equal(entry().loading, false); assert.equal(getCalls(fx).length, 1);
  });
  test("실제 변경 200: 버전 3→4, 사유 교체, 마지막 성공 보관, 발생·최초 기록·약정 유지 안내", async () => {
    await ready(); const value = await save(json(200, saved()));
    assert.equal(value.sourceVersion, "4"); assert.equal(entry().current.sourceVersion, "4"); assert.equal(entry().lastSuccess.sourceVersion, "4");
    assert.equal(entry().current.reasonCode, "FARM_CIRCUMSTANCES"); assert.equal(entry().current.recordedAt, result().recordedAt);
    assert.match(entry().notice, /사유를 보완했어요. 발생일시와 최초 기록일시는 유지했어요/); assert.equal(entry().unresolved, false);
  });
  test("현재 버전의 같은 내용 200: 버전·수정 시각 유지 안내", async () => {
    const same = body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "비로 작업 불가" });
    await ready(); const value = await save(json(200, result()), same);
    assert.equal(value.sourceVersion, "3"); assert.equal(entry().current.updatedAt, result().updatedAt);
    assert.match(entry().notice, /변경된 내용이 없어 기존 기록을 유지했어요/);
  });
  test("같은 내용인데 응답의 버전 증가·수정 시각 변경 → 성공 처리하지 않고 미확정", async () => {
    const same = body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "비로 작업 불가" });
    await ready(); assert.equal(await save(json(200, result({ sourceVersion: "4" })), same), null);
    assert.equal(entry().unresolved, true); assert.equal(entry().lastSuccess, null);
    await load(json(200, result())); // 같은 내용·같은 버전: 반영된 상태로 확인
    assert.equal(await save(json(200, result({ updatedAt: "2026-12-21T00:00:00+09:00" })), same), null);
    assert.equal(entry().unresolved, true);
  });
  test("실제 변경인데 버전이 +2 → 성공 처리하지 않음(미확정)", async () => {
    await ready(); assert.equal(await save(json(200, saved(body(), { sourceVersion: "5" }))), null);
    assert.equal(entry().unresolved, true); assert.equal(entry().lastSuccess, null);
  });
  const changedFacts = { "변경 번호": { changeId: 8002 }, "변경 유형": { changeType: "EARLY_ENDED" }, "발생 시각": { effectiveAt: "2026-12-19T09:00:00.123457+09:00" },
    "최초 기록 시각": { recordedAt: "2026-12-19T09:00:01.654322+09:00" }, "약정 시작": { agreedStartAt: "2026-12-20T09:00:00+09:00" },
    "약정 휴게 제거": { agreedBreakStartAt: null, agreedBreakEndAt: null }, "약정 시간대": { agreedTimeZone: "UTC" } };
  for (const [name, extra] of Object.entries(changedFacts)) test("성공 응답이 보존 대상(" + name + ")을 바꾸면 성공 처리하지 않음", async () => {
    await ready(); assert.equal(await save(json(200, saved(body(), extra))), null);
    assert.equal(entry().lastSuccess, null); assert.equal(entry().unresolved, true); assert.equal(entry().error.outcomeUnknown, true);
  });
  test("보존 대상의 오프셋 표기만 다른 응답은 같은 순간으로 성공", async () => {
    await ready(); const value = await save(json(200, saved(body(), { recordedAt: "2026-12-19T00:00:01.654321Z", effectiveAt: "2026-12-19T00:00:00.123456Z" })));
    assert.equal(value.sourceVersion, "4");
  });
  test("기한이 지난 과거 취소·조기 종료 기록도 단말 기한 판단 없이 보완 요청", async () => {
    const old = result({ changeType: "EARLY_ENDED", effectiveAt: "2020-01-01T10:00:00+09:00", recordedAt: "2020-01-01T10:00:01+09:00", updatedAt: "2020-01-01T10:00:01+09:00",
      agreedStartAt: "2020-01-01T08:00:00+09:00", agreedEndAt: "2020-01-01T17:00:00+09:00", agreedBreakStartAt: null, agreedBreakEndAt: null });
    await ready(old); assert.equal((await save(json(200, saved(body(), {}, old)))).sourceVersion, "4");
    assert.equal(putCalls(fx).length, 1);
  });
  test("근로자 역할·로그아웃은 저장 불가(PUT 0), 근로자는 조회 가능", async () => {
    session = WORKER; await render(WORKER.id, "WORKER"); await load(json(200, result()));
    assert.equal(entry(WORKER.id, "WORKER").current.changeId, 8001);
    assert.equal(await attempt(body()), null);
    await render(null, null); assert.deepEqual(hook.states, {});
    assert.equal(putCalls(fx).length, 0);
  });
  test("신규 저장은 직전 조회한 현재 버전만(다른 버전 본문은 PUT 0), 조회 전에는 저장 불가", async () => {
    await render(); assert.equal(await attempt(body()), null, "조회 전");
    await load(json(200, result()));
    assert.equal(await attempt(body({ expectedSourceVersion: "2" })), null);
    assert.equal(putCalls(fx).length, 0);
  });
});

describe("PR #99: 비교 필요 상태와 복구 초안", () => {
  for (const status of [409, 403]) {
    test(`PUT ${status} → GET 실패는 비교 필요·초안을 유지하고 훅 직접 저장도 차단`, async () => {
      await ready(); const original = body({ reasonDetail: "최초 초안" });
      await save(json(status, status === 409 ? { code: "WORK_CHANGE_VERSION_CONFLICT" } : {}), original);
      assert.equal(entry().needsComparison, true); assert.deepEqual(entry().draft, original);
      await load(json(500, {}));
      assert.equal(entry().needsComparison, true); assert.deepEqual(entry().draft, original);
      assert.equal(await attempt(original), null); assert.equal(putCalls(fx).length, 1);
      await load(json(200, result({ sourceVersion: "4", reasonDetail: "최신 기록" })));
      assert.equal(entry().needsComparison, false); assert.deepEqual(entry().draft, original);
      assert.equal(putCalls(fx).length, 1);
    });
  }
  test("이전 성공 → 새 요청 미확정 → 재확인 충돌 → 비교 실패·성공에서도 이전 성공과 초안 보존", async () => {
    await ready(); await save(json(200, saved())); await load(json(200, saved()));
    const original = body({ expectedSourceVersion: "4", reasonDetail: "두 번째 초안" });
    await save(json(500, {}), original); assert.equal(entry().unresolved, true);
    await save(json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" }), original, true);
    assert.equal(entry().unresolved, false); assert.equal(entry().needsComparison, true);
    await load(json(500, {}));
    assert.equal(entry().lastSuccess.sourceVersion, "4"); assert.deepEqual(entry().draft, original);
    await load(json(200, result({ sourceVersion: "5", reasonDetail: "다른 변경" })));
    assert.equal(entry().needsComparison, false); assert.equal(entry().lastSuccess.sourceVersion, "4"); assert.deepEqual(entry().draft, original);
    assert.equal(putCalls(fx).length, 3);
  });
  test("초안은 숨김·다른 회원·역할 변경 중 노출하지 않고 같은 범위의 최신 조회 뒤에만 복구", async () => {
    await ready(); const original = body({ reasonDetail: "고용주 보관 초안" }); await save(json(500, {}), original);
    await windowEvent("blur"); assert.equal(entry().draft, null); assert.equal(hook.draftFor(KEY()), null);
    session = { ...EMPLOYER, role: "WORKER" }; await render(EMPLOYER.id, "WORKER");
    assert.equal(hook.states[KEY()], undefined); assert.equal(hook.draftFor(KEY()), null);
    await load(json(200, result())); assert.equal(entry(EMPLOYER.id, "WORKER").draft, null);
    session = OTHER; await render(OTHER.id); assert.equal(hook.states[KEY()], undefined); assert.equal(hook.draftFor(KEY()), null);
    session = EMPLOYER; await render(); await load(json(200, result()));
    assert.deepEqual(entry().draft, original); assert.equal(entry().unresolved, true);
    assert.equal(putCalls(fx).length, 1);
  });
});

describe("버전 충돌·404", () => {
  for (const code of ["WORK_CHANGE_VERSION_CONFLICT", "WORK_STATE_CONFLICT"]) test("409 " + code + " → 자동 재전송·덮어쓰기 없음, 작성 내용(request) 유지, 최신 조회 뒤 새 버전으로만 저장", async () => {
    await ready(); const draft = body({ reasonDetail: "작성 중인 설명" });
    assert.equal(await save(json(409, { code }), draft), null);
    assert.equal(entry().error.code, code); assert.equal(entry().unresolved, false); assert.equal(entry().request.reasonDetail, "작성 중인 설명");
    await settle(30); assert.equal(putCalls(fx).length, 1, "자동 재전송 없음");
    await load(json(200, result({ sourceVersion: "4", reasonDetail: "다른 창 수정" })));
    assert.equal(await attempt({ ...draft }), null, "옛 버전 3 본문은 거절");
    const fresh = body({ expectedSourceVersion: "4", reasonDetail: "작성 중인 설명" });
    assert.equal((await save(json(200, saved(fresh, {}, result({ sourceVersion: "4" }))), fresh)).sourceVersion, "5");
    assert.equal(bodyOf(putCalls(fx)[1]).expectedSourceVersion, "4");
  });
  test("오래된 버전의 같은 내용도 서버 409를 그대로 충돌로 표시(성공으로 바꾸지 않음)", async () => {
    const same = body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "비로 작업 불가" });
    await ready(); assert.equal(await save(json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" }), same), null);
    assert.equal(entry().lastSuccess, null); assert.equal(entry().error.status, 409);
  });
  test("PUT 404 → 기록을 새로 만들지 않음(추가 요청 없음), 이후 조회 404면 current 없음", async () => {
    await ready(); assert.equal(await save(json(404, { code: "WORK_CHANGE_NOT_FOUND" })), null);
    assert.equal(entry().error.status, 404); assert.equal(putCalls(fx).length, 1);
    assert.ok(!fx.calls.some(c => c.method === "POST"));
    await load(json(404, { code: "WORK_CHANGE_NOT_FOUND" }));
    assert.equal(entry().current, null);
  });
});

describe("결과 미확정", () => {
  test("전송 전 실패(CSRF 500)는 미확정 아님, 전송 후 5xx는 미확정", async () => {
    await ready(); fx.on("GET", CSRF_URL, json(500, {}));
    assert.equal(await save(undefined), null); assert.equal(entry().unresolved, false); assert.equal(putCalls(fx).length, 0);
    assert.equal(await save(json(503, {})), null); assert.equal(entry().unresolved, true);
  });
  test("미확정 동안 다른 내용의 신규 저장 차단(PUT 증가 없음)", async () => {
    await unresolvedBy500();
    assert.equal(await attempt(body({ reasonDetail: "다른 내용" })), null);
    assert.equal(putCalls(fx).length, 1);
  });
  test("최신 조회 내용이 제출과 같으면 '반영되어 있어요' 안내(성공 단정·마지막 성공 기록 없음), 미확정 해제", async () => {
    const b = await unresolvedBy500();
    await load(json(200, saved(b)));
    assert.equal(entry().unresolved, false); assert.match(entry().notice, /최신 기록에 입력 내용이 반영되어 있어요/);
    assert.ok(!/사유를 보완했어요/.test(entry().notice)); assert.equal(entry().lastSuccess, null, "특정 요청 성공으로 기록하지 않음");
  });
  test("같은 내용 제출이 미확정 → 버전 그대로 같은 내용 조회 → 반영 안내와 함께 미확정 해제(버전 이동 없이도)", async () => {
    const same = body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "비로 작업 불가" });
    await unresolvedBy500(same);
    await load(json(200, result()));
    assert.equal(entry().unresolved, false); assert.match(entry().notice, /최신 기록에 입력 내용이 반영되어 있어요/);
    assert.equal(entry().lastSuccess, null);
  });
  test("버전이 증가했고 내용이 다르면 최신 확인 안내 뒤 새 저장 허용", async () => {
    await unresolvedBy500();
    await load(json(200, result({ sourceVersion: "4", reasonDetail: "다른 창 내용" })));
    assert.equal(entry().unresolved, false); assert.match(entry().notice, /최신 기록이 변경됐어요/);
    const next = body({ expectedSourceVersion: "4", reasonDetail: "새 내용" });
    assert.equal((await save(json(200, saved(next, {}, result({ sourceVersion: "4" }))), next)).sourceVersion, "5");
  });
  test("버전이 그대로이고 내용이 다르면 지연 PUT 가능성으로 미확정 유지", async () => {
    await unresolvedBy500();
    await load(json(200, result()));
    assert.equal(entry().unresolved, true); assert.equal(await attempt(body({ reasonDetail: "다른 내용" })), null);
  });
  test("명시적 같은 요청 재확인: 최신 조회 뒤에도 최초 버전·본문 그대로", async () => {
    const b = await unresolvedBy500();
    await load(json(200, result()));
    assert.equal((await save(json(200, saved(b)), body({ reasonDetail: "무시될 입력" }), true)).sourceVersion, "4");
    const [first, second] = putCalls(fx);
    assert.deepEqual(bodyOf(second), bodyOf(first)); assert.equal(entry().unresolved, false);
  });
  for (const [name, setup] of [["/me 401", () => { session = null; }], ["CSRF 500", () => fx.on("GET", CSRF_URL, json(500, {}))]]) test("재확인의 " + name + " 전처리 실패는 이전 미확정을 해제하지 않음(PUT 0)", async () => {
    await unresolvedBy500(); setup();
    assert.equal(await save(undefined, body(), true), null);
    assert.equal(entry().unresolved, true); assert.equal(putCalls(fx).length, 1);
  });
  test("재확인 PUT 409 버전 충돌은 구버전 저장 불가 확인 → 미확정 해제, 상태 충돌은 유지", async () => {
    await unresolvedBy500();
    assert.equal(await save(json(409, { code: "WORK_STATE_CONFLICT" }), body(), true), null); assert.equal(entry().unresolved, true);
    assert.equal(await save(json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" }), body(), true), null); assert.equal(entry().unresolved, false);
  });
  test("재확인 PUT 401은 미확정 유지", async () => {
    await unresolvedBy500();
    assert.equal(await save(json(401, {}), body(), true), null); assert.equal(entry().unresolved, true);
  });
  test("미확정이 아닐 때 재확인 호출은 무시", async () => {
    await ready(); assert.equal(await attempt(body(), true), null); assert.equal(putCalls(fx).length, 0);
  });
  test("focus·pageshow·visibilitychange 복귀만으로 PUT 없음(미확정 유지)", async () => {
    await unresolvedBy500();
    await windowEvent("blur"); await windowEvent("focus"); await windowEvent("pageshow");
    visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle();
    visibility = "visible"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(30);
    assert.equal(putCalls(fx).length, 1); assert.equal(getCalls(fx).length, 1, "훅 자체는 복귀 시 GET도 하지 않음(패널이 담당)");
  });
});

describe("이전 성공 보존", () => {
  async function savedTwice() {
    await ready(); await save(json(200, saved()));
    await load(json(200, saved()));
    return body({ expectedSourceVersion: "4", reasonDetail: "두 번째 설명" });
  }
  test("버전 4 성공 → 새 저장 409 → 마지막 성공(버전 4) 유지", async () => {
    const next = await savedTwice();
    assert.equal(await save(json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" }), next), null);
    assert.equal(entry().lastSuccess.sourceVersion, "4"); assert.equal(entry().lastSuccess.reasonDetail, "농장 사정으로 중단");
  });
  for (const s of [401, 403]) test("버전 4 성공 → 새 저장 " + s + " → 숨김, 같은 회원 새 조회 뒤 마지막 성공 복구", async () => {
    const next = await savedTwice();
    assert.equal(await save(json(s, s === 403 ? { code: "EMPLOYER_ROLE_REQUIRED" } : {}), next), null);
    assert.equal(entry().blocked, true); assert.equal(entry().lastSuccess, null, "차단 중 숨김"); assert.equal(entry().current, null);
    await load(json(200, saved()));
    assert.equal(entry().blocked, false); assert.equal(entry().lastSuccess.sourceVersion, "4");
  });
  test("버전 4 성공 → 새 저장 전송 중 pagehide → 미확정, 늦은 응답 무시, 같은 회원 조회 뒤 이전 성공 유지", async () => {
    const next = await savedTwice(); const late = lateIgnoringAbort(); fx.on("PUT", PUT_URL(), late.promise);
    const [p] = await begin(next); await waitFor(() => putCalls(fx).length === 2);
    await windowEvent("pagehide");
    assert.equal(entry().blocked, true); assert.equal(entry().unresolved, true);
    late.resolve(json(200, saved(next, {}, saved()))); await settle(); assert.equal(await p, null);
    await load(json(200, saved()));
    assert.equal(entry().lastSuccess.sourceVersion, "4", "늦은 응답(버전 5)을 성공으로 기록하지 않음"); assert.equal(entry().unresolved, true);
  });
  test("성공 후 조회 실패(500)에도 마지막 성공·현재 기록 유지", async () => {
    await ready(); await save(json(200, saved()));
    await load(json(500, {}));
    assert.equal(entry().lastSuccess.sourceVersion, "4"); assert.equal(entry().current.sourceVersion, "4"); assert.equal(entry().error.status, 500);
  });
});

describe("인증·정보 숨김·수명", () => {
  test("blur·pagehide·숨김 → 결과·입력 숨김(blocked), 같은 회원 새 조회 성공 뒤에만 복구", async () => {
    for (const hideBy of ["blur", "pagehide", "visibility"]) {
      if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
      await ready(); await save(json(200, saved()));
      if (hideBy === "visibility") { visibility = "hidden"; await act(async () => { document.dispatchEvent(new window.Event("visibilitychange")); }); await settle(); visibility = "visible"; }
      else await windowEvent(hideBy);
      assert.equal(entry().blocked, true, hideBy); assert.equal(entry().current, null); assert.equal(entry().lastSuccess, null); assert.equal(entry().request, null);
      await windowEvent("focus"); assert.equal(entry().blocked, true, "복귀 이벤트만으로 복구하지 않음");
      session = OTHER; await load(undefined); // 요청 전 /me가 다른 회원이면 GET 없이 끝난다
      assert.equal(entry().blocked, true, "다른 회원 /me 확인으로는 복구하지 않음");
      session = EMPLOYER; await load(json(200, saved()));
      assert.equal(entry().blocked, false); assert.equal(entry().lastSuccess.sourceVersion, "4", hideBy);
    }
  });
  test("숨김 중에는 저장 불가(PUT 0)", async () => {
    await ready(); await windowEvent("blur");
    assert.equal(await attempt(body()), null); assert.equal(putCalls(fx).length, 0);
  });
  test("전처리(CSRF 대기) 중 pagehide → 언마운트 없이 CSRF가 늦게 성공해도 PUT 0, 미확정 아님", async () => {
    await ready(); const csrf = lateIgnoringAbort(); fx.on("GET", CSRF_URL, csrf.promise);
    const [p] = await begin(body()); await waitFor(() => fx.calls.some(c => c.url === CSRF_URL));
    await windowEvent("pagehide");
    csrf.resolve(json(200, CSRF)); await settle(30); assert.equal(await p, null);
    assert.equal(putCalls(fx).length, 0); assert.equal(entry().unresolved, false);
  });
  test("PUT 전송 뒤 blur → 미확정 보존·늦은 응답 무시, 복귀는 GET만", async () => {
    await ready(); const late = lateIgnoringAbort(); fx.on("PUT", PUT_URL(), late.promise);
    const [p] = await begin(body()); await waitFor(() => putCalls(fx).length === 1);
    await windowEvent("blur");
    late.resolve(json(200, saved())); await settle(); assert.equal(await p, null);
    assert.equal(entry().lastSuccess, null);
    await load(json(200, result()));
    assert.equal(entry().unresolved, true, "같은 버전·다른 내용이면 미확정 유지"); assert.equal(putCalls(fx).length, 1);
  });
  test("다른 회원으로 바뀌면 이전 회원 항목 미노출·진행 요청 중단", async () => {
    await ready(); await save(json(200, saved()));
    session = OTHER; await render(OTHER.id);
    assert.deepEqual(hook.states, {});
    await render(null, null); assert.deepEqual(hook.states, {});
  });
  test("관찰: 숨김 이벤트 없이 회원 ID가 바뀌었다 돌아오면 훅 항목 표시 여부 기록", async () => {
    await ready(); await save(json(200, saved()));
    await render(null, null); session = EMPLOYER; await render(EMPLOYER.id);
    process.stdout.write("CR-OBSERVE hook member-return visibleWithoutGet=" + !!entry()?.lastSuccess + String.fromCharCode(10));
    assert.equal(getCalls(fx).length, 1);
  });
  test("GET 403(역할 거절)은 차단, 다른 회원 /me로 끝난 조회도 차단", async () => {
    await ready(); await load(json(403, { code: "FARM_ROLE_REQUIRED" }));
    assert.equal(entry().blocked, true);
    session = OTHER; await load(undefined); assert.equal(entry().blocked, true);
  });
  test("D-1: 선행 미확정 → 기본 PUT 403·같은 고용주 → 최초 요청·미확정 유지", async () => {
    await ready(); await save(json(500, {}));
    const original = entry().request;
    await save(json(403, {}), body(), true);
    assert.equal(entry().blocked, false); assert.equal(entry().unresolved, true);
    assert.deepEqual(entry().request, original); assert.equal(entry().error.sessionChanged, false);
    await settle(20); assert.equal(putCalls(fx).length, 2);
    await save(json(200, saved(original)), original, true);
    assert.equal(entry().unresolved, false); assert.equal(entry().lastSuccess.sourceVersion, "4");
    assert.equal(putCalls(fx)[2].init.body, putCalls(fx)[0].init.body);
  });
  test("D-1: 이전 성공 → 새 저장의 기본 403·같은 고용주 → 이전 성공 보존", async () => {
    await ready(); await save(json(200, saved())); await load(json(200, saved()));
    const next = body({ expectedSourceVersion: "4", reasonDetail: "두 번째 설명" });
    await save(json(403, {}), next);
    assert.equal(entry().blocked, false); assert.equal(entry().lastSuccess.sourceVersion, "4");
    assert.equal(entry().unresolved, false); assert.equal(entry().request.expectedSourceVersion, "4");
  });
  test("D-3: 같은 ID의 역할별로 현재 조회·성공·요청을 분리하고 원래 역할의 이력 보존", async () => {
    await ready(); await save(json(200, saved()));
    const employerKey = KEY();
    session = { ...EMPLOYER, role: "WORKER" }; await render(EMPLOYER.id, "WORKER");
    assert.equal(hook.states[employerKey], undefined);
    await load(json(200, result()));
    const worker = entry(EMPLOYER.id, "WORKER");
    assert.equal(worker.current.sourceVersion, "3"); assert.equal(worker.lastSuccess, null); assert.equal(worker.request, null);
    session = EMPLOYER; await render(); await load(json(200, saved()));
    assert.equal(entry().lastSuccess.sourceVersion, "4");
    assert.equal(hook.states[KEY(EMPLOYER.id, "WORKER")], undefined);
  });
  test("block(key, error) → 진행 중 저장 중단·숨김", async () => {
    await ready(); const late = lateIgnoringAbort(); fx.on("PUT", PUT_URL(), late.promise);
    const [p] = await begin(body()); await waitFor(() => putCalls(fx).length === 1);
    await act(async () => { hook.block(KEY(), new (await vite.ssrLoadModule("/src/domains/farm/api/farmChangeReasonApi.ts")).FarmChangeReasonError("x", 401, null, false, true)); }); await settle();
    late.resolve(json(200, saved())); await settle(); assert.equal(await p, null);
    assert.equal(entry().blocked, true); assert.equal(entry().unresolved, true);
  });
});
