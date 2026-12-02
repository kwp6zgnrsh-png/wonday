// useFarmApplicationHistory.ts 단위 테스트: 목록·과거 회차 페이지, 상세, 전체 건수 훅.
// jsdom + 모의 fetch. 실제 농업 서버·브라우저는 사용하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { WORKER, deferred, flush, installDom, installFetch, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { BASE, DETAIL, HISTORY, LIST, SUMMARY_URL, detail, history, item, page } from "./farm-app-history-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmApplicationCount, useFarmApplicationDetail, useFarmApplicationPage } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmApplicationHistory.ts");

const B = { ...WORKER, id: 1002, name: "가상 근로자 B" };
const Q = (extra = {}) => ({ kind: "list", status: "ALL", from: null, to: null, limit: 20, ...extra });
let fx, root, container, hook, logs, session;
function PageHarness({ memberId, query }) { hook = useFarmApplicationPage(memberId, query); return null; }
function DetailHarness({ memberId, id }) { hook = useFarmApplicationDetail(memberId, id); return null; }
function CountHarness({ memberId, location }) { hook = useFarmApplicationCount(memberId, location); return null; }
const settle = async (n = 12) => { await act(async () => { await flush(n); }); };
async function render(element) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(element); });
  await settle();
}
const mountPage = (memberId = WORKER.id, query = Q()) => render(h(PageHarness, { memberId, query }));
async function run(fn) { await act(async () => { await fn(); }); await settle(); }
const apiUrls = () => fx.calls.filter(c => c.url.startsWith(BASE)).map(c => c.url);
const ids = () => hook.items.map(x => x.applicationId);

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); logs = captureConsole(); session = WORKER;
  fx.always("GET", ME_URL, () => json(200, session));
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("목록 첫 조회와 조건 변경", () => {
  test("memberId null → 요청 없음·로딩 아님·빈 목록", async () => {
    await mountPage(null);
    assert.deepEqual(apiUrls(), []);
    assert.equal(hook.loading, false);
    assert.deepEqual(hook.items, []);
  });

  test("첫 조회: 로딩 → 항목·hasMore 반영", async () => {
    const reply = deferred();
    fx.on("GET", LIST(), reply.promise);
    await mountPage();
    assert.equal(hook.loading, true);
    assert.deepEqual(hook.items, []);
    reply.resolve(json(200, page([item(2), item(1)], "c1"))); await settle();
    assert.equal(hook.loading, false);
    assert.deepEqual(ids(), [2, 1]);
    assert.equal(hook.hasMore, true);
  });

  for (const [label, next, url] of [["상태", Q({ status: "COMPLETED" }), LIST({ status: "COMPLETED" })],
    ["기간", Q({ from: "2026-12-01", to: "2026-12-07" }), LIST({ from: "2026-12-01", to: "2026-12-07" })],
    ["개수", Q({ limit: 50 }), LIST({ limit: 50 })]]) {
    test(label + " 변경 → 커서 없이 새 첫 페이지, 이전 목록·다음 커서 미노출", async () => {
      fx.on("GET", LIST(), json(200, page([item(1)], "c1")));
      const reply = deferred();
      fx.on("GET", url, reply.promise);
      await mountPage();
      await mountPage(WORKER.id, next);
      assert.equal(apiUrls().at(-1), url);
      assert.ok(!apiUrls().at(-1).includes("cursor"));
      assert.deepEqual(hook.items, [], "이전 조건 목록 미노출");
      assert.equal(hook.hasMore, false);
      assert.equal(hook.loading, true);
      reply.resolve(json(200, page([item(9, label === "상태" ? { displayStatus: "COMPLETED", assignmentId: 1, completedAt: "2026-12-10T17:00:00+09:00" } : {},
        label === "상태" ? { source: "AGREED" } : label === "기간" ? { workDate: "2026-12-03" } : {})]))); await settle();
      assert.deepEqual(ids(), [9]);
    });
  }

  test("조건 변경 전 이전 조건의 늦은 응답은 새 목록을 덮어쓰지 않음", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", LIST(), late.promise).on("GET", LIST({ status: "PENDING" }), json(200, page([item(5)])));
    await mountPage();
    await mountPage(WORKER.id, Q({ status: "PENDING" }));
    late.resolve(json(200, page([item(1)]))); await settle();
    assert.deepEqual(ids(), [5]);
  });

  test("새로고침 → 같은 조건 재조회", async () => {
    fx.on("GET", LIST(), json(200, page([item(1)]))).on("GET", LIST(), json(200, page([item(2), item(1)])));
    await mountPage();
    await run(() => hook.refresh());
    assert.deepEqual(apiUrls(), [LIST(), LIST()]);
    assert.deepEqual(ids(), [2, 1]);
  });
});

describe("다음 페이지", () => {
  test("다음 페이지: 서버 커서로 요청, 이어 붙이고 중복 지원 ID는 한 번만", async () => {
    fx.on("GET", LIST(), json(200, page([item(3), item(2)], "c1")))
      .on("GET", LIST({ cursor: "c1" }), json(200, page([item(2, { title: "갱신된 2" }), item(1)])));
    await mountPage();
    await run(() => hook.loadMore());
    assert.equal(apiUrls()[1], LIST({ cursor: "c1" }));
    assert.deepEqual(ids(), [3, 2, 1]);
    assert.equal(hook.items[1].title, "갱신된 2");
    assert.equal(hook.hasMore, false);
  });

  test("다음 페이지 중복 호출 → 요청 1회", async () => {
    const reply = deferred();
    fx.on("GET", LIST(), json(200, page([item(2)], "c1"))).on("GET", LIST({ cursor: "c1" }), reply.promise);
    await mountPage();
    await act(async () => { void hook.loadMore(); void hook.loadMore(); await flush(4); });
    assert.equal(hook.loadingMore, true);
    reply.resolve(json(200, page([item(1)]))); await settle();
    assert.equal(apiUrls().filter(u => u.includes("cursor")).length, 1);
    assert.deepEqual(ids(), [2, 1]);
  });

  test("다음 페이지 실패 → 기존 목록 유지·moreError, 같은 커서로 재시도 성공", async () => {
    fx.on("GET", LIST(), json(200, page([item(2)], "c1")))
      .on("GET", LIST({ cursor: "c1" }), json(503, {})).on("GET", LIST({ cursor: "c1" }), json(200, page([item(1)])));
    await mountPage();
    await run(() => hook.loadMore());
    assert.deepEqual(ids(), [2]);
    assert.equal(hook.moreError.status, 503);
    assert.equal(hook.error, null);
    assert.equal(hook.hasMore, true);
    await run(() => hook.loadMore());
    assert.deepEqual(ids(), [2, 1]);
    assert.equal(hook.moreError, null);
  });

  test("같은 커서가 반복되는 비정상 응답 → 붙이지 않고 오류, 무한 반복 없음", async () => {
    fx.on("GET", LIST(), json(200, page([item(2)], "c1"))).on("GET", LIST({ cursor: "c1" }), json(200, page([item(1)], "c1")));
    await mountPage();
    await run(() => hook.loadMore());
    assert.deepEqual(ids(), [2]);
    assert.match(hook.moreError.message, /페이지 위치/);
  });

  test("다음 페이지에서 세션 오류(401) → 이전 회원 목록 숨김·error", async () => {
    fx.on("GET", LIST(), json(200, page([item(2)], "c1"))).on("GET", LIST({ cursor: "c1" }), json(401, {}));
    await mountPage();
    await run(() => hook.loadMore());
    assert.deepEqual(hook.items, []);
    assert.equal(hook.error.status, 401);
    assert.equal(hook.hasMore, false);
  });

  test("다음 페이지 대기 중 조건 변경 → 늦은 다음 페이지 응답 무시", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", LIST(), json(200, page([item(2)], "c1"))).on("GET", LIST({ cursor: "c1" }), late.promise)
      .on("GET", LIST({ status: "PENDING" }), json(200, page([item(7)])));
    await mountPage();
    await act(async () => { void hook.loadMore(); await flush(4); });
    await mountPage(WORKER.id, Q({ status: "PENDING" }));
    late.resolve(json(200, page([item(1)]))); await settle();
    assert.deepEqual(ids(), [7]);
  });
});

describe("계정·종료·세션", () => {
  test("첫 조회 세션 오류 → 빈 목록·401", async () => {
    fx.on("GET", LIST(), json(403, {}));
    await mountPage();
    assert.deepEqual(hook.items, []);
    assert.equal(hook.error.status, 403);
  });

  test("계정 변경 → 이전 회원 목록 즉시 미노출, 이전 회원의 늦은 응답 무시", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", LIST(), json(200, page([item(1)]))).on("GET", LIST(), late.promise).on("GET", LIST(), json(200, page([item(8)])));
    await mountPage();
    await run(() => hook.refresh());
    session = B;
    await mountPage(B.id);
    assert.equal(hook.items.some(x => x.applicationId === 1), false);
    late.resolve(json(200, page([item(1)]))); await settle();
    assert.deepEqual(ids(), [8]);
  });

  test("로그아웃(memberId null) → 이전 목록 미노출", async () => {
    fx.on("GET", LIST(), json(200, page([item(1)])));
    await mountPage();
    await mountPage(null);
    assert.deepEqual(hook.items, []);
    assert.equal(hook.loading, false);
  });

  test("화면 종료(언마운트) → 요청 중단, 늦은 응답에도 경고 없음", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", LIST(), late.promise);
    await mountPage();
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(fx.calls.find(c => c.url === LIST()).signal.aborted, true);
    late.resolve(json(200, page([item(1)]))); await flush(12);
  });
});

describe("과거 회차·상세 훅", () => {
  test("과거 회차: currentApplicationId·다음 페이지가 목록과 독립", async () => {
    fx.on("GET", HISTORY(7), json(200, history([item(3, { current: false })], 7, "h1")))
      .on("GET", HISTORY(7, "h1"), json(200, history([item(2, { current: false })], 7)));
    await mountPage(WORKER.id, { kind: "history", applicationId: 7 });
    assert.equal(hook.currentApplicationId, 7);
    await run(() => hook.loadMore());
    assert.deepEqual(ids(), [3, 2]);
    assert.ok(!apiUrls().some(u => u.includes("status=")), "목록 요청 없음");
  });

  test("과거 회차 오류는 그 훅의 error로만 표시", async () => {
    fx.on("GET", HISTORY(7), json(404, { code: "APPLICATION_NOT_FOUND" }));
    await mountPage(WORKER.id, { kind: "history", applicationId: 7 });
    assert.equal(hook.error.status, 404);
    assert.deepEqual(hook.items, []);
  });

  test("상세: 로딩 → 데이터, 오류 → error, refresh 재조회", async () => {
    fx.on("GET", DETAIL(7), json(503, {})).on("GET", DETAIL(7), json(200, detail(7)));
    await render(h(DetailHarness, { memberId: WORKER.id, id: 7 }));
    assert.equal(hook.error.status, 503);
    assert.equal(hook.data, null);
    await run(() => hook.refresh());
    assert.equal(hook.data.applicationId, 7);
    assert.equal(hook.error, null);
  });

  test("상세: 다른 지원으로 바꾸면 이전 상세 미노출, 이전 요청의 늦은 응답 무시", async () => {
    const late = lateIgnoringAbort(), next = deferred();
    fx.on("GET", DETAIL(7), late.promise).on("GET", DETAIL(8), next.promise);
    await render(h(DetailHarness, { memberId: WORKER.id, id: 7 }));
    await render(h(DetailHarness, { memberId: WORKER.id, id: 8 }));
    assert.equal(hook.loading, true);
    late.resolve(json(200, detail(7))); await settle();
    assert.equal(hook.data, null);
    next.resolve(json(200, detail(8))); await settle();
    assert.equal(hook.data.applicationId, 8);
  });
});

describe("전체 건수 훅", () => {
  test("memberId null → 요청 없음·count null·로딩 아님", async () => {
    await render(h(CountHarness, { memberId: null, location: "홈" }));
    assert.deepEqual(apiUrls(), []);
    assert.deepEqual([hook.count, hook.loading, hook.error], [null, false, null]);
  });

  test("조회 중(count null·loading) → 실제 0건(count 0)과 구분", async () => {
    const reply = deferred();
    fx.on("GET", SUMMARY_URL, reply.promise);
    await render(h(CountHarness, { memberId: WORKER.id, location: "홈" }));
    assert.deepEqual([hook.count, hook.loading], [null, true]);
    reply.resolve(json(200, { totalCount: 0 })); await settle();
    assert.deepEqual([hook.count, hook.loading, hook.error], [0, false, null]);
  });

  test("실패 → count null·error(0으로 바꾸지 않음), refresh로 재조회", async () => {
    fx.on("GET", SUMMARY_URL, json(503, {})).on("GET", SUMMARY_URL, json(200, { totalCount: 5 }));
    await render(h(CountHarness, { memberId: WORKER.id, location: "홈" }));
    assert.equal(hook.count, null);
    assert.equal(hook.error.status, 503);
    await run(() => hook.refresh());
    assert.equal(hook.count, 5);
  });

  test("위치 변경(홈→MY) 시 다시 조회, 이전 회원의 늦은 건수 무시", async () => {
    const late = lateIgnoringAbort();
    fx.on("GET", SUMMARY_URL, json(200, { totalCount: 2 })).on("GET", SUMMARY_URL, late.promise).on("GET", SUMMARY_URL, json(200, { totalCount: 9 }));
    await render(h(CountHarness, { memberId: WORKER.id, location: "홈" }));
    await render(h(CountHarness, { memberId: WORKER.id, location: "MY" }));
    assert.equal(apiUrls().length, 2);
    assert.equal(hook.count, null, "새 위치 조회 중 이전 건수 미노출");
    session = B;
    await render(h(CountHarness, { memberId: B.id, location: "MY" }));
    late.resolve(json(200, { totalCount: 2 })); await settle();
    assert.equal(hook.count, 9);
  });
});
