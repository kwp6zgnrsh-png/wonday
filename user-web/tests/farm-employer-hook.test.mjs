// useFarmEmployerJobs.ts 수명 단위 테스트(검증자 작성, 2026-12-01). React/jsdom + 모의 fetch. 실제 서버로 요청하지 않는다.
// 실제 브라우저의 bfcache·pagehide·pageshow 동작은 검증하지 않는다(jsdom 이벤트 모의).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { MINE_URL, empPosting, mineBody, mineCalls } from "./farm-employer-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmEmployerJobs } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmEmployerJobs.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, root, container, hook, logs, session;
function Harness({ memberId, contextKey }) { hook = useFarmEmployerJobs(memberId, contextKey); return null; }
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function render(memberId = EMPLOYER.id, contextKey = "홈") {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { memberId, contextKey })); });
  await settle();
}
async function page(name, persisted = true) {
  await act(async () => { const e = new window.Event(name); Object.defineProperty(e, "persisted", { value: persisted }); window.dispatchEvent(e); });
  await settle();
}
const titles = () => hook.data?.jobPostings.map(p => p.title) ?? null;

beforeEach(() => {
  fx = installFetch(); logs = captureConsole(); session = EMPLOYER;
  fx.always("GET", ME_URL, () => json(200, session));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("PR #91: 같은 문맥의 재조회 자료 유지", () => {
  test("같은 회원·화면의 refresh 대기·500은 기존 자료를 유지하고 401은 숨김", async () => {
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(1)]))); await render();
    const original = hook.data; const reply = deferred(); fx.on("GET", MINE_URL, reply.promise);
    await act(async () => { hook.refresh(); }); await settle();
    assert.equal(hook.loading, true); assert.ok(hook.data === original);
    reply.resolve(json(500, {})); await settle();
    assert.ok(hook.error); assert.ok(hook.data === original, "일시적 실패도 이전 성공 자료 유지");
    fx.on("GET", MINE_URL, json(401, {}));
    await act(async () => { hook.refresh(); }); await settle();
    assert.equal(hook.data, null, "인증 실패에는 이전 자료를 유지하지 않음");
  });
  test("성공 자료가 있더라도 pagehide에서 즉시 제거하고 복귀 조회 전까지 숨김", async () => {
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(1)]))); await render(); assert.ok(hook.data);
    await page("pagehide"); assert.equal(hook.data, null);
    const reply = deferred(); fx.on("GET", MINE_URL, reply.promise); await page("pageshow");
    assert.equal(hook.data, null); reply.resolve(json(200, mineBody([]))); await settle();
    assert.deepEqual(hook.data.jobPostings, []);
  });
});

describe("조회 상태", () => {
  test("memberId null(근로자·로그아웃) → 요청 없음, loading false, 자료 없음", async () => {
    await render(null);
    assert.deepEqual(fx.calls, []);
    assert.equal(hook.loading, false);
    assert.equal(hook.data, null);
    assert.equal(hook.error, null);
  });
  test("조회 중 → 성공: loading과 실제 0건 구분", async () => {
    const reply = deferred(); fx.on("GET", MINE_URL, reply.promise);
    await render();
    assert.equal(hook.loading, true);
    assert.equal(hook.data, null);
    reply.resolve(json(200, mineBody([]))); await settle();
    assert.equal(hook.loading, false);
    assert.deepEqual(hook.data.jobPostings, []);
    assert.equal(hook.data.summary.postingCount, 0);
  });
  test("실패 → error, data null(0건으로 바꾸지 않음), refresh로 재조회", async () => {
    fx.on("GET", MINE_URL, json(500, {}));
    await render();
    assert.ok(hook.error);
    assert.equal(hook.data, null);
    assert.equal(hook.loading, false);
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(1)])));
    await act(async () => { hook.refresh(); }); await settle();
    assert.equal(hook.error, null);
    assert.deepEqual(titles(), ["[가상] 고용주 공고 1"]);
    assert.equal(mineCalls(fx).length, 2);
  });
});

describe("계정·화면 변경", () => {
  test("회원 변경 → 이전 고용주 자료 즉시 숨김", async () => {
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(1)])));
    await render();
    assert.deepEqual(titles(), ["[가상] 고용주 공고 1"]);
    const reply = deferred(); fx.on("GET", MINE_URL, reply.promise);
    session = OTHER;
    await render(OTHER.id);
    assert.equal(hook.data, null, "새 회원 조회 중 이전 회원 자료 미표시");
    assert.equal(hook.loading, true);
    reply.resolve(json(200, mineBody([empPosting(5)]))); await settle();
    assert.deepEqual(titles(), ["[가상] 고용주 공고 5"]);
  });
  test("이전 회원 요청의 늦은 응답(중단 무시)은 새 회원 결과를 덮지 않음", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", MINE_URL, late.promise);
    await render();
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(5)])));
    session = OTHER;
    await render(OTHER.id);
    assert.deepEqual(titles(), ["[가상] 고용주 공고 5"]);
    late.resolve(json(200, mineBody([empPosting(9)]))); await settle();
    assert.deepEqual(titles(), ["[가상] 고용주 공고 5"]);
    assert.equal(mineCalls(fx)[0].signal.aborted, true);
  });
  test("고용주 → null(로그아웃·근로자) → 자료 숨김, 추가 요청 없음", async () => {
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(1)])));
    await render();
    await render(null);
    assert.equal(hook.data, null);
    assert.equal(mineCalls(fx).length, 1);
  });
  test("contextKey 변경(화면·상세 진입) → 새 조회, 이전 자료 대신 조회 중", async () => {
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(1)])));
    await render(EMPLOYER.id, "홈");
    const reply = deferred(); fx.on("GET", MINE_URL, reply.promise);
    await render(EMPLOYER.id, "상세:1");
    assert.equal(mineCalls(fx).length, 2);
    assert.equal(hook.loading, true);
    assert.equal(hook.data, null, "상세 진입 시 이전 목록 자료로 대체하지 않음");
    reply.resolve(json(200, mineBody([]))); await settle();
    assert.deepEqual(hook.data.jobPostings, []);
  });
  test("화면 이탈(언마운트) 뒤 늦은 응답 → 상태 갱신·경고 없음", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", MINE_URL, late.promise);
    await render();
    assert.equal(mineCalls(fx)[0].signal.aborted, false);
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(mineCalls(fx)[0].signal.aborted, true);
    late.resolve(json(200, mineBody([empPosting(1)]))); await flush(10);
  });
});

describe("pagehide·pageshow", () => {
  test("pagehide → 진행 중 요청 중단, 늦은 응답 무시, 숨김 중 refresh 요청 없음", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", MINE_URL, late.promise);
    await render();
    await page("pagehide");
    assert.equal(mineCalls(fx)[0].signal.aborted, true);
    late.resolve(json(200, mineBody([empPosting(1)]))); await settle();
    assert.equal(hook.data, null);
    await act(async () => { hook.refresh(); }); await settle();
    assert.equal(mineCalls(fx).length, 1, "숨김 중 새 조회 없음");
  });
  test("pageshow(persisted) → 새 조회로 최신 자료, persisted=false는 조회 없음", async () => {
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(1)])));
    await render();
    await page("pageshow", false);
    assert.equal(mineCalls(fx).length, 1);
    await page("pagehide");
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(2)])));
    await page("pageshow", true);
    assert.equal(mineCalls(fx).length, 2);
    assert.deepEqual(titles(), ["[가상] 고용주 공고 2"]);
  });
  test("pagehide 뒤 바로 복원 → 이전 요청의 늦은 응답이 새 결과를 덮지 않음", async () => {
    const late = lateIgnoringAbort(); fx.on("GET", MINE_URL, late.promise);
    await render();
    await page("pagehide");
    fx.on("GET", MINE_URL, json(200, mineBody([empPosting(2)])));
    await page("pageshow", true);
    late.resolve(json(200, mineBody([empPosting(1)]))); await settle();
    assert.deepEqual(titles(), ["[가상] 고용주 공고 2"]);
  });
});

// 검증자 보강(PR #91 피드백 재검증, 2026-12-02): 문맥 변경·인증 오류·pagehide는 이전 자료를 숨기고, 같은 문맥의 일시 실패만 유지.
describe("PR #91 재검증 보강: 문맥과 재조회 시도 분리", () => {
  const first = async () => { fx.on("GET", MINE_URL, json(200, mineBody([empPosting(1, { title: "[가상] 이전 공고" })]))); await render(); assert.deepEqual(titles(), ["[가상] 이전 공고"]); };
  test("refresh 403 → 이전 자료 숨김", async () => {
    await first(); fx.on("GET", MINE_URL, json(403, {}));
    await act(async () => { hook.refresh(); }); await settle();
    assert.equal(hook.data, null); assert.ok(hook.error);
  });
  test("refresh 응답 200 뒤 /me가 다른 회원(세션 변경) → 이전 자료와 새 응답 모두 숨김", async () => {
    await first(); fx.on("GET", MINE_URL, json(200, mineBody([empPosting(2, { title: "[가상] 다른 회원 공고" })])));
    session = OTHER;
    await act(async () => { hook.refresh(); }); await settle();
    assert.equal(hook.data, null, "세션이 바뀌면 이전 고용주 자료 숨김"); assert.ok(hook.error);
  });
  test("refresh 500 → 같은 문맥이면 오류와 기존 자료가 함께 존재", async () => {
    await first(); fx.on("GET", MINE_URL, json(500, {}));
    await act(async () => { hook.refresh(); }); await settle();
    assert.ok(hook.error); assert.deepEqual(titles(), ["[가상] 이전 공고"]); assert.equal(hook.loading, false);
  });
  test("contextKey 변경 → 새 조회 대기 중에도 이전 화면 자료 숨김", async () => {
    await first(); const reply = deferred(); fx.on("GET", MINE_URL, reply.promise);
    await render(EMPLOYER.id, "내 공고");
    assert.equal(hook.loading, true); assert.equal(hook.data, null, "다른 화면 문맥에서는 이전 자료 미표시");
    reply.resolve(json(200, mineBody([]))); await settle(); assert.deepEqual(hook.data.jobPostings, []);
  });
  test("contextKey 변경 뒤 새 조회 500 → 이전 화면 자료로 되돌아가지 않음", async () => {
    await first(); fx.on("GET", MINE_URL, json(500, {}));
    await render(EMPLOYER.id, "내 공고");
    assert.ok(hook.error); assert.equal(hook.data, null);
  });
  test("memberId 변경 → 대기 중 이전 회원 자료 숨김, null이면 자료 없음", async () => {
    await first(); const reply = deferred(); fx.on("GET", MINE_URL, reply.promise); session = OTHER;
    await render(OTHER.id);
    assert.equal(hook.data, null, "다른 회원으로 바뀌면 이전 자료 미표시");
    reply.resolve(json(200, mineBody([]))); await settle(); assert.deepEqual(hook.data.jobPostings, []);
    await render(null); assert.equal(hook.data, null);
  });
  test("같은 문맥 refresh 대기 중 pagehide → 즉시 숨김, 늦은 응답으로 다시 나타나지 않음", async () => {
    await first(); const reply = lateIgnoringAbort(); fx.on("GET", MINE_URL, reply.promise);
    await act(async () => { hook.refresh(); }); await settle();
    assert.deepEqual(titles(), ["[가상] 이전 공고"], "대기 중에는 유지");
    await page("pagehide"); assert.equal(hook.data, null);
    reply.resolve(json(200, mineBody([empPosting(1, { title: "[가상] 늦은 응답" })]))); await settle();
    assert.equal(hook.data, null, "pagehide 뒤 늦은 응답 무시");
  });
});
