// useFarmJobCreation.ts(등록 훅: 중복 제출·결과 미확정·계정 변경·화면 이탈·pagehide/pageshow) 단위 테스트(검증자 작성, 2026-12-01).
// React/jsdom + 모의 fetch. 실제 서버·브라우저 bfcache는 사용하지 않는다(jsdom 이벤트 모의).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, deferred, empty, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { CREATE_TIMEOUT, CREATE_URL, CSRF_URL, DRAFT, ME_URL, OPTIONS_TIMEOUT, created, createCalls, csrfOk, posts } from "./farm-job-create-support.mjs";

import { MINE_URL, empPosting, empSchedule, mineBody } from "./farm-employer-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmJobCreation } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmJobCreation.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, logs, root, container, hook, session;
function Harness({ memberId, active }) { hook = useFarmJobCreation(memberId, active); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id, active = true) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, active })); });
  await settle();
}
// hook.submit의 Promise를 배열로 감싸 반환한다(async 함수가 Promise를 그대로 반환하면 완료까지 기다리게 되어 지연 응답 테스트가 멈춘다).
async function start() { let result; await act(async () => { result = hook.submit(DRAFT); }); return [result]; }
async function submitAndWait() { const [result] = await start(); return await result; }
async function page(name, persisted = true) {
  await act(async () => { const e = new window.Event(name); Object.defineProperty(e, "persisted", { value: persisted }); window.dispatchEvent(e); });
  await settle();
}
const ready = () => { csrfOk(fx); };

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([CREATE_TIMEOUT, OPTIONS_TIMEOUT]); logs = captureConsole(); session = EMPLOYER;
  fx.always("GET", ME_URL, () => json(200, session));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("제출·결과", () => {
  test("성공: editing → submitting → success, 결과 보관, POST 1회", async () => {
    ready(); const reply = deferred(); fx.on("POST", CREATE_URL, reply.promise);
    await render();
    assert.equal(hook.phase, "editing");
    const [done] = await start(); await settle();
    assert.equal(hook.phase, "submitting");
    reply.resolve(created()(createCalls(fx)[0])); await settle();
    assert.equal(await done, true);
    assert.equal(hook.phase, "success");
    assert.equal(hook.result.jobPostingId, 501);
    assert.equal(hook.error, null);
    assert.equal(posts(fx).length, 1);
  });
  test("같은 틱의 중복 submit·제출 중 재호출은 무시(POST 1회)", async () => {
    ready(); const reply = deferred(); fx.on("POST", CREATE_URL, reply.promise);
    await render();
    let first, second, third;
    await act(async () => { first = hook.submit(DRAFT); second = hook.submit(DRAFT); });
    assert.equal(await second, false);
    await settle();
    [third] = await start();
    assert.equal(await third, false);
    reply.resolve(created()(createCalls(fx)[0])); await settle();
    assert.equal(await first, true);
    assert.equal(posts(fx).length, 1);
    assert.equal(createCalls(fx).length, 1);
  });
  test("비활성 화면·회원 없음에서는 submit 무시(요청 없음)", async () => {
    await render(EMPLOYER.id, false);
    assert.equal(await submitAndWait(), false);
    await render(null, true);
    assert.equal(await submitAndWait(), false);
    assert.deepEqual(fx.calls, []);
  });
  test("성공 후 reset → 새 양식(editing), 다시 등록 가능", async () => {
    ready(); fx.on("POST", CREATE_URL, created()); await render();
    await start(); await settle();
    assert.equal(hook.phase, "success");
    assert.equal(await submitAndWait(), false, "성공 화면에서 재제출 없음");
    await act(async () => { hook.reset(); });
    assert.equal(hook.phase, "editing");
    assert.equal(hook.result, null);
    ready(); fx.on("POST", CREATE_URL, created({ jobPostingId: 502 }));
    await start(); await settle();
    assert.equal(hook.result.jobPostingId, 502);
    assert.equal(posts(fx).length, 2);
  });
});

describe("실패 구분", () => {
  test("전처리 실패(CSRF 500) → editing 유지·오류 표시, POST 없음, 다시 제출 가능", async () => {
    fx.on("GET", CSRF_URL, json(500, {})); await render();
    await start(); await settle();
    assert.equal(hook.phase, "editing");
    assert.match(hook.error.message, /입력 내용은 유지/);
    assert.deepEqual(posts(fx), []);
    ready(); fx.on("POST", CREATE_URL, created());
    await start(); await settle();
    assert.equal(hook.phase, "success");
  });
  test("서버 거절(400·409·422) → editing, 재제출 가능", async () => {
    for (const status of [400, 409, 422]) {
      fx = installFetch(); fx.always("GET", ME_URL, () => json(200, session));
      ready(); fx.on("POST", CREATE_URL, json(status, {}));
      await render();
      await start(); await settle();
      assert.equal(hook.phase, "editing", String(status));
      assert.equal(hook.error.status, status);
      await act(async () => { root.unmount(); }); root = null; container.remove();
    }
  });
  test("결과 미확정(500) → unknown, 재제출·reset으로 해제되지 않음, 자동 재전송 없음", async () => {
    ready(); fx.on("POST", CREATE_URL, json(500, {})); await render();
    await start(); await settle();
    assert.equal(hook.phase, "unknown");
    assert.equal(hook.error.outcomeUnknown, true);
    assert.equal(await submitAndWait(), false);
    await act(async () => { hook.reset(); });
    assert.equal(hook.phase, "unknown");
    await flush(20);
    assert.equal(posts(fx).length, 1);
  });
  test("401·403 거절 → blocked(로그인 확인), 재제출 없음", async () => {
    ready(); fx.on("POST", CREATE_URL, json(401, {})); await render();
    await start(); await settle();
    assert.equal(hook.phase, "blocked");
    assert.equal(hook.error.sessionChanged, true);
    assert.equal(await submitAndWait(), false);
    assert.equal(posts(fx).length, 1);
  });
});

describe("화면 이동·계정 변경", () => {
  test("전처리 중 탭 이동(active=false) → 중단, POST 없음, editing+중단 안내, 늦은 CSRF 성공도 무시", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", CSRF_URL, late.promise); await render();
    await start(); await settle();
    await render(EMPLOYER.id, false);
    assert.equal(hook.phase, "editing");
    assert.match(hook.error.message, /전처리가 중단/);
    late.resolve(json(200, { headerName: "X-CSRF-TOKEN", token: "late" })); await settle();
    assert.deepEqual(posts(fx), []);
  });
  test("전송 후 탭 이동 → unknown(이미 전송됐을 수 있음), 늦은 201도 성공으로 바꾸지 않음, 돌아와도 unknown 유지", async () => {
    ready(); const late = lateIgnoringAbort(); fx.on("POST", CREATE_URL, late.promise); await render();
    await start(); await settle();
    assert.equal(posts(fx).length, 1);
    await render(EMPLOYER.id, false);
    assert.equal(hook.phase, "unknown");
    assert.match(hook.error.message, /이미 전송됐을 수 있어요/);
    assert.doesNotMatch(hook.error.message, /취소됐/);
    late.resolve(created()(createCalls(fx)[0])); await settle();
    assert.equal(hook.phase, "unknown");
    await render(EMPLOYER.id, true);
    assert.equal(hook.phase, "unknown", "화면 이동만으로 해제되지 않음");
    assert.equal(await submitAndWait(), false);
    assert.equal(posts(fx).length, 1);
  });
  test("등록 중 다른 계정으로 바뀌면 새 계정에 이전 진행·결과·오류를 보이지 않고, 이전 요청의 늦은 응답도 무시", async () => {
    ready(); const late = lateIgnoringAbort(); fx.on("POST", CREATE_URL, late.promise); await render();
    await start(); await settle();
    session = OTHER;
    await render(OTHER.id);
    assert.deepEqual([hook.phase, hook.result, hook.error], ["editing", null, null]);
    late.resolve(created()(createCalls(fx)[0])); await settle();
    assert.deepEqual([hook.phase, hook.result], ["editing", null]);
  });
  test("성공 결과는 계정 변경·로그아웃(null) 뒤 표시되지 않음", async () => {
    ready(); fx.on("POST", CREATE_URL, created()); await render();
    await start(); await settle();
    assert.equal(hook.phase, "success");
    await render(null);
    assert.equal(hook.result, null);
    session = OTHER; await render(OTHER.id);
    assert.deepEqual([hook.phase, hook.result], ["editing", null]);
  });
  test("등록 중 언마운트 → 요청 중단, 늦은 응답에 경고 없음", async () => {
    ready(); const late = lateIgnoringAbort(); fx.on("POST", CREATE_URL, late.promise); await render();
    await start(); await settle();
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(createCalls(fx)[0].signal.aborted, true);
    late.resolve(created()(createCalls(fx)[0])); await flush(10);
  });
});

describe("pagehide·pageshow", () => {
  test("전처리 중 pagehide → POST 없음, 숨김 중 submit 무시, pageshow(persisted) → 로그인 재확인 요구(blocked)", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", CSRF_URL, late.promise); await render();
    await start(); await settle();
    await page("pagehide");
    late.resolve(json(200, { headerName: "X-CSRF-TOKEN", token: "late" })); await settle();
    assert.deepEqual(posts(fx), []);
    assert.equal(await submitAndWait(), false, "숨김 중 제출 없음");
    await page("pageshow", true);
    assert.equal(hook.phase, "blocked");
    assert.equal(hook.error.sessionChanged, true);
    assert.equal(await submitAndWait(), false);
    assert.deepEqual(posts(fx), []);
  });
  test("성공 화면을 bfcache 복원하면 이전 성공 결과를 바로 노출하지 않고 로그인 재확인", async () => {
    ready(); fx.on("POST", CREATE_URL, created()); await render();
    await start(); await settle();
    await page("pagehide"); await page("pageshow", true);
    assert.equal(hook.phase, "blocked");
    assert.equal(hook.result, null);
  });
  test("전송 후 pagehide → unknown, pageshow(persisted)에도 unknown 유지(내 공고 확인 안내), 재전송 없음", async () => {
    ready(); const late = lateIgnoringAbort(); fx.on("POST", CREATE_URL, late.promise); await render();
    await start(); await settle();
    await page("pagehide");
    assert.equal(hook.phase, "unknown");
    await page("pageshow", true);
    assert.equal(hook.phase, "unknown");
    late.resolve(created()(createCalls(fx)[0])); await settle();
    assert.equal(hook.phase, "unknown");
    assert.equal(posts(fx).length, 1);
  });
  test("pageshow(persisted=false)는 상태를 바꾸지 않음", async () => {
    await render();
    await page("pageshow", false);
    assert.equal(hook.phase, "editing");
    assert.equal(hook.error, null);
  });
});


describe("F01 회귀: 회원별 결과 미확정 보존", () => {
  test("201 후 세션 만료·일시 null·동일 회원 복원에도 unknown과 재제출 차단 유지", async () => {
    ready(); fx.on("POST", CREATE_URL, created());
    let lost = false;
    fx.always("GET", ME_URL, () => {
      if (createCalls(fx).length && !lost) { lost = true; return empty(401); }
      return json(200, session);
    });
    await render(); await start(); await settle();
    assert.equal(hook.phase, "unknown");
    assert.equal(hook.error.sessionChanged, true);
    assert.match(hook.error.message, /다시 등록하지 말고 내 공고에서 먼저 확인/);
    await render(null); assert.equal(hook.result, null); assert.equal(hook.error, null);
    await render(EMPLOYER.id); assert.equal(hook.phase, "unknown");
    assert.equal(await submitAndWait(), false);
    await act(async () => { hook.reset(); });
    assert.equal(hook.phase, "unknown"); assert.equal(posts(fx).length, 1);
  });
  test("다른 회원에게 이전 미확정 안내·결과를 노출하지 않고 원래 회원 복원 시에만 차단", async () => {
    ready(); fx.on("POST", CREATE_URL, json(500, {}));
    await render(); await start(); await settle();
    assert.equal(hook.phase, "unknown");
    session = OTHER; await render(OTHER.id);
    assert.equal(hook.phase, "editing"); assert.equal(hook.error, null); assert.equal(hook.result, null);
    session = EMPLOYER; await render(EMPLOYER.id);
    assert.equal(hook.phase, "unknown"); assert.equal(await submitAndWait(), false);
    assert.equal(posts(fx).length, 1);
  });
});


describe("PR #76: 요청별 등록 결과 확인 후 새 공고 작성", () => {
  async function unknown() {
    ready(); fx.on("POST", CREATE_URL, () => { throw new TypeError("응답 유실"); });
    await render(); await submitAndWait(); await settle();
    assert.equal(hook.phase, "unknown");
    return hook.recoveryRequestId;
  }
  function saved(overrides = {}) {
    return empPosting(501, { /* 갱신(2026-12-01): 새 요청으로 저장된 공고는 workTypeCode null. 이전 픽스처는 기본값 "0003"(DRAFT가 "0058"로 덮음)이었다. */ ...DRAFT, workTypeCode: null, workTypeName: null, ...overrides, schedules: DRAFT.schedules.map((row,i)=>empSchedule(9001+i,row.workDate,{...row,remainingSlots:DRAFT.headcount})) });
  }
  async function confirm(id, requestId) {
    let result; await act(async()=>{result=hook.confirmRecovered(id,requestId);}); await settle(); return await result;
  }
  test("실제 저장된 결과를 명시적으로 확인하면 해당 요청만 해제하고 별개의 공고를 새 POST로 등록", async () => {
    const requestId=await unknown();
    await render(EMPLOYER.id,false); await render();
    assert.equal(hook.phase,"unknown","목록 이동만으로 해제하지 않음");
    fx.on("GET",MINE_URL,json(200,mineBody([saved()])));
    assert.equal(await confirm(501,requestId),true);
    assert.equal(hook.phase,"editing");
    assert.equal(posts(fx).length,1,"최초 POST를 다시 보내지 않음");
    ready(); fx.on("POST",CREATE_URL,created({jobPostingId:502}));
    let result; await act(async()=>{result=hook.submit({...DRAFT,title:"별개의 새 공고"});}); await settle();
    assert.equal(await result,true);
    assert.equal(posts(fx).length,2);
    assert.equal(JSON.parse(posts(fx)[1].init.body).title,"별개의 새 공고");
    assert.equal(hook.result.jobPostingId,502);
  });
  test("다른 요청 번호·다른 공고 내용은 미확정 차단을 해제하지 않음", async () => {
    const requestId=await unknown();
    assert.equal(await confirm(501,requestId+1),false);
    fx.on("GET",MINE_URL,json(200,mineBody([saved({title:"관계없는 공고"})])));
    assert.equal(await confirm(501,requestId),false);
    assert.equal(hook.phase,"unknown"); assert.ok(hook.recoveryError.includes("일치하지"));
    assert.equal(posts(fx).length,1);
  });
  test("조회 실패·다른 계정에서 확인 실패: 원래 회원의 미확정 요청 유지", async () => {
    const requestId=await unknown();
    fx.on("GET",MINE_URL,json(500,{}));
    assert.equal(await confirm(501,requestId),false);
    assert.equal(hook.phase,"unknown");
    session=OTHER; await render(OTHER.id);
    assert.equal(await confirm(501,requestId),false);
    session=EMPLOYER; await render();
    assert.equal(hook.phase,"unknown"); assert.equal(hook.recoveryRequestId,requestId);
    assert.equal(posts(fx).length,1);
  });
  test("확인 조회 대기 중 pagehide: 늦은 성공으로 해제하지 않음", async () => {
    const requestId=await unknown(),late=lateIgnoringAbort();
    fx.on("GET",MINE_URL,late.promise);
    let done; await act(async()=>{done=hook.confirmRecovered(501,requestId);}); await settle();
    await page("pagehide");
    late.resolve(json(200,mineBody([saved()]))); await settle();
    assert.equal(await done,false); assert.equal(hook.phase,"unknown");
    assert.equal(posts(fx).length,1);
  });
});

// PR #76 재검증 보완(검증자 작성, 2026-12-01). 모의 fetch만 사용하며 실제 서버·DB로 나가지 않는다.
describe("PR #76 재검증 보완: 복구 차단 유지 조건", () => {
  async function unknown() {
    ready(); fx.on("POST", CREATE_URL, () => { throw new TypeError("응답 유실"); });
    await render(); await submitAndWait(); await settle();
    assert.equal(hook.phase, "unknown");
    return hook.recoveryRequestId;
  }
  const schedulesOf = (rows, edit = x => x) => rows.map((row, i) => empSchedule(9001 + i, row.workDate, edit({ ...row, remainingSlots: DRAFT.headcount })));
  const saved = (overrides = {}, edit) => empPosting(501, { /* 갱신(2026-12-01): 새 요청으로 저장된 공고는 workTypeCode null. 이전 픽스처는 기본값 "0003"(DRAFT가 "0058"로 덮음)이었다. */ ...DRAFT, workTypeCode: null, workTypeName: null, ...overrides, schedules: schedulesOf(DRAFT.schedules, edit) });
  async function confirm(id, requestId) { let result; await act(async () => { result = hook.confirmRecovered(id, requestId); }); await settle(); return await result; }
  const meCount = () => fx.calls.filter(c => c.url === ME_URL).length;
  test("목록에 없는 공고 번호를 입력하면 해제하지 않고 안내", async () => {
    const requestId = await unknown();
    fx.always("GET", MINE_URL, () => json(200, mineBody([saved()])));
    assert.equal(await confirm(999, requestId), false);
    assert.equal(hook.phase, "unknown"); assert.match(hook.recoveryError, /일치하지/);
    assert.equal(hook.recoveryRequestId, requestId);
  });
  test("근무 시각 하나·근무일 수가 다르면 해제하지 않음", async () => {
    const requestId = await unknown();
    fx.on("GET", MINE_URL, json(200, mineBody([saved({}, row => ({ ...row, plannedStartAt: row.plannedStartAt.replace(/T\d\d/, "T05") }))])));
    assert.equal(await confirm(501, requestId), false);
    const fewer = empPosting(501, { /* 갱신(2026-12-01): 새 요청으로 저장된 공고는 workTypeCode null. 이전 픽스처는 기본값 "0003"(DRAFT가 "0058"로 덮음)이었다. */ ...DRAFT, workTypeCode: null, workTypeName: null, schedules: schedulesOf(DRAFT.schedules.slice(0, 1)) });
    fx.on("GET", MINE_URL, json(200, mineBody([fewer])));
    assert.equal(await confirm(501, requestId), false);
    assert.equal(hook.phase, "unknown");
  });
  test("복구 조회 중 세션이 다른 고용주로 바뀌면(조회 뒤 /me) 해제하지 않음, 요청 전후 세션 확인", async () => {
    const requestId = await unknown();
    const me0 = meCount();
    fx.always("GET", MINE_URL, () => { session = OTHER; return json(200, mineBody([saved()])); });
    assert.equal(await confirm(501, requestId), false);
    assert.ok(meCount() - me0 >= 2, "목록 조회 전후 /me");
    session = EMPLOYER;
    assert.equal(hook.phase, "unknown"); assert.equal(hook.recoveryRequestId, requestId);
  });
  test("복구는 GET만 보냄(POST·CSRF 재전송 없음), 확인 중 두 번째 확인은 무시", async () => {
    const requestId = await unknown();
    const before = fx.calls.length;
    const reply = deferred(); fx.on("GET", MINE_URL, reply.promise);
    let first; await act(async () => { first = hook.confirmRecovered(501, requestId); }); await settle();
    assert.equal(hook.recovering, true);
    assert.equal(await confirm(501, requestId), false, "진행 중 중복 확인 무시");
    reply.resolve(json(200, mineBody([saved()]))); await settle();
    assert.equal(await first, true);
    const during = fx.calls.slice(before);
    assert.deepEqual(during.filter(c => c.method !== "GET").map(c => c.method + " " + c.url), []);
    assert.equal(during.filter(c => c.url === MINE_URL).length, 1);
    assert.ok(!during.some(c => c.url === CSRF_URL));
    assert.equal(hook.phase, "editing"); assert.equal(hook.result, null); assert.equal(hook.error, null);
  });
  test("해제는 그 요청만: 다음 요청이 다시 미확정이면 이전 요청 번호로는 해제 불가", async () => {
    const first = await unknown();
    fx.on("GET", MINE_URL, json(200, mineBody([saved()])));
    assert.equal(await confirm(501, first), true);
    ready(); fx.on("POST", CREATE_URL, () => { throw new TypeError("다시 응답 유실"); });
    let result; await act(async () => { result = hook.submit({ ...DRAFT, title: "두 번째 공고" }); }); await settle(); await result;
    assert.equal(hook.phase, "unknown");
    const second = hook.recoveryRequestId;
    assert.notEqual(second, first);
    fx.on("GET", MINE_URL, json(200, mineBody([saved()])));
    assert.equal(await confirm(501, first), false, "이전 요청 번호");
    fx.on("GET", MINE_URL, json(200, mineBody([saved()])));
    assert.equal(await confirm(501, second), false, "첫 공고 내용은 두 번째 요청과 불일치");
    assert.equal(hook.phase, "unknown");
    assert.equal(posts(fx).length, 2);
  });
});

// 작업군 단일 선택 보완(검증자 추가, 2026-12-01): 미확정 복구가 작업형태 없음까지 최초 요청과 대조하는지.
describe("작업군 단일 선택 보완(검증자)", () => {
  async function unknown() {
    ready(); fx.on("POST", CREATE_URL, () => { throw new TypeError("응답 유실"); });
    await render(); await submitAndWait(); await settle();
    assert.equal(hook.phase, "unknown");
    return hook.recoveryRequestId;
  }
  const saved = (extra = {}) => empPosting(501, { ...DRAFT, workTypeCode: null, workTypeName: null, ...extra,
    schedules: DRAFT.schedules.map((row, i) => empSchedule(9001 + i, row.workDate, { ...row, remainingSlots: DRAFT.headcount })) });
  async function confirm(id, requestId) {
    let result; await act(async () => { result = hook.confirmRecovered(id, requestId); }); await settle(); return await result;
  }
  test("다른 필드가 모두 같아도 이전 작업형태가 있는 공고로는 새 요청의 차단을 풀지 않음, 작업형태 없는 같은 공고로만 해제", async () => {
    const requestId = await unknown();
    assert.ok(!("workTypeCode" in JSON.parse(posts(fx)[0].init.body)), "최초 요청에 작업형태 없음");
    for (const legacy of [{ workTypeCode: "0003", workTypeName: "가상 작업" }, { workTypeCode: "0058", workTypeName: "수확" }]) {
      fx.on("GET", MINE_URL, json(200, mineBody([saved(legacy)])));
      assert.equal(await confirm(501, requestId), false, legacy.workTypeCode);
      assert.equal(hook.phase, "unknown");
    }
    fx.on("GET", MINE_URL, json(200, mineBody([saved({ workGroupId: "FACILITY_HARVEST" })])));
    assert.equal(await confirm(501, requestId), false, "작업군이 다르면 해제하지 않음");
    fx.on("GET", MINE_URL, json(200, mineBody([saved()])));
    assert.equal(await confirm(501, requestId), true);
    assert.equal(hook.phase, "editing");
    assert.equal(posts(fx).length, 1, "최초 POST 재전송 없음");
  });
});
