// useFarmJobQuery.ts의 목록 조회 상태·페이지와 FarmPostingQueryState.tsx 표시 단위 테스트.
// jsdom + 모의 fetch. 실제 서버·브라우저는 사용하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, lateIgnoringAbort, stalledBody, viteServer } from "./farm-login-support.mjs";
import { LIST_URL, ME_URL, jobCalls, meAlways, nonGet, page, posting, range } from "./farm-job-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { useFarmPostingList } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmJobQuery.ts");
const { FarmPostingQueryNotice, FarmPostingQueryPages } = await vite.ssrLoadModule("/src/domains/farm/components/FarmPostingQueryState.tsx");

let fx, clock, root, container, latest, sessionChecks, logs;
function Harness({ memberId }) {
  const query = useFarmPostingList(memberId);
  latest = query;
  return h("div", null,
    h(FarmPostingQueryNotice, { query, onCheckSession: () => { sessionChecks++; } }),
    h("ul", null, query.items.map(item => h("li", { key: item.jobPostingId, "data-id": item.jobPostingId }, item.title))),
    h(FarmPostingQueryPages, { query }));
}
const settle = async (n = 10) => { await act(async () => { await flush(n); }); };
async function mount(memberId = WORKER.id) {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(Harness, { memberId })); });
  await settle();
}
async function rerender(memberId) { await act(async () => { root.render(h(Harness, { memberId })); }); await settle(); }
const ids = () => [...container.querySelectorAll("li")].map(li => Number(li.dataset.id));
const button = text => byText(container, "button", text);
const press = async text => { await act(async () => { click(button(text)); }); await settle(); };
const listCalls = () => jobCalls(fx).map(c => c.url);

beforeEach(() => { localStorage.clear(); fx = installFetch(); clock = installTimers(); sessionChecks = 0; logs = captureConsole(); });
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore(); logs.restore();
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("첫 페이지", () => {
  test("memberId null(비로그인·고용주·인증 처리 중) → idle, 요청 없음", async () => {
    await mount(null);
    assert.equal(latest.status, "idle");
    assert.equal(fx.calls.length, 0);
  });

  test("로딩 → 성공: 로딩 안내 후 서버 공고 표시, page=0&size=20", async () => {
    const reply = deferred();
    meAlways(fx).on("GET", LIST_URL(), reply.promise);
    await mount();
    assert.equal(latest.status, "loading");
    assert.match(container.textContent, /모집 공고를 불러오고 있어요/);
    reply.resolve(json(200, page([posting(1), posting(2)])));
    await settle();
    assert.equal(latest.status, "success");
    assert.deepEqual(ids(), [1, 2]);
    assert.deepEqual(listCalls(), [LIST_URL()]);
    assert.deepEqual(nonGet(fx), []);
  });

  test("빈 목록 → success·0건, 오류 안내·시연 공고 대체 없음, '모두 확인' 문구도 없음", async () => {
    meAlways(fx).on("GET", LIST_URL(), json(200, page([])));
    await mount();
    assert.equal(latest.status, "success");
    assert.deepEqual(ids(), []);
    assert.equal(container.querySelector("[role=alert]"), null);
    assert.ok(!container.textContent.includes("모두 확인"));
  });

  test("서버 오류 → error·빈 목록·'다시 조회', 누르면 page=0 재요청", async () => {
    meAlways(fx).on("GET", LIST_URL(), json(500, {})).on("GET", LIST_URL(), json(200, page([posting(5)])));
    await mount();
    assert.equal(latest.status, "error");
    assert.deepEqual(ids(), []);
    assert.match(container.querySelector("[role=alert]").textContent, /불러오지 못했어요/);
    await press("다시 조회");
    assert.deepEqual(listCalls(), [LIST_URL(), LIST_URL()]);
    assert.deepEqual(ids(), [5]);
    assert.equal(sessionChecks, 0);
  });

  test("인증 오류(401) → '로그인 상태 다시 확인'은 세션 확인 콜백만 호출(재조회 없음)", async () => {
    meAlways(fx).on("GET", LIST_URL(), empty(401));
    await mount();
    assert.equal(latest.status, "error");
    await press("로그인 상태 다시 확인");
    assert.equal(sessionChecks, 1);
    assert.equal(listCalls().length, 1);
  });
});

describe("다음 페이지", () => {
  test("직전 성공 페이지 + 1 요청, 결과를 이어 붙이고 페이지 간 중복 ID는 한 번만(순서 유지·최신 값)", async () => {
    meAlways(fx).on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true })))
      .on("GET", LIST_URL(1), json(200, page([posting(20, { title: "갱신된 20" }), ...range(21, 25)], { page: 1, hasNext: false })));
    await mount();
    await press("다음 공고 불러오기");
    assert.deepEqual(listCalls(), [LIST_URL(0), LIST_URL(1)]);
    assert.deepEqual(ids(), Array.from({ length: 25 }, (_, i) => i + 1));
    assert.equal(byText(container, "li", "갱신된 20")?.dataset.id, "20");
    assert.equal(latest.hasNext, false);
    assert.match(container.textContent, /현재 모집 공고를 모두 확인했어요/);
    assert.equal(button("다음 공고 불러오기"), undefined);
  });

  test("중복 클릭: 진행 중에는 같은 페이지를 다시 요청하지 않음, 버튼 비활성", async () => {
    const reply = deferred();
    meAlways(fx).on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true }))).on("GET", LIST_URL(1), reply.promise);
    await mount();
    await act(async () => { void latest.loadMore(); void latest.loadMore(); });
    await settle();
    await act(async () => { void latest.loadMore(); });
    assert.equal(button("다음 공고 조회 중").disabled, true);
    assert.equal(button("목록 새로고침").disabled, true);
    assert.deepEqual(listCalls(), [LIST_URL(0), LIST_URL(1)]);
    reply.resolve(json(200, page([posting(21)], { page: 1 })));
    await settle();
    assert.equal(ids().length, 21);
  });

  test("다음 페이지 실패 → 기존 목록 유지·안내, 재시도는 같은 page=1(건너뛰지 않음)", async () => {
    meAlways(fx).on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true })))
      .on("GET", LIST_URL(1), json(503, {})).on("GET", LIST_URL(1), json(200, page([posting(21)], { page: 1, hasNext: true })))
      .on("GET", LIST_URL(2), json(200, page([posting(22)], { page: 2 })));
    await mount();
    await press("다음 공고 불러오기");
    assert.equal(latest.status, "success");
    assert.equal(ids().length, 20);
    assert.match(container.querySelector("[role=alert]").textContent, /이미 조회한 공고는 유지돼요/);
    await press("다음 공고 다시 조회");
    await press("다음 공고 불러오기");
    assert.deepEqual(listCalls(), [LIST_URL(0), LIST_URL(1), LIST_URL(1), LIST_URL(2)]);
    assert.deepEqual(ids().slice(-2), [21, 22]);
    assert.equal(container.querySelector("[role=alert]"), null);
  });

  test("다음 페이지 응답 형식 오류도 기존 목록 유지", async () => {
    meAlways(fx).on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true })))
      .on("GET", LIST_URL(1), json(200, page([posting(21)], { page: 0 })));
    await mount();
    await press("다음 공고 불러오기");
    assert.equal(ids().length, 20);
    assert.ok(latest.moreError);
  });

  for (const [label, me2] of [["401(세션 만료)", "401"], ["다른 회원으로 변경", "other"]]) {
    test(`다음 페이지 인증·계정 오류(${label}) → 기존 목록도 비우고 error`, async () => {
      fx.on("GET", ME_URL, json(200, WORKER)).on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true }))).on("GET", ME_URL, json(200, WORKER));
      if (me2 === "401") fx.on("GET", ME_URL, json(200, WORKER)).on("GET", LIST_URL(1), empty(401));
      else fx.on("GET", ME_URL, json(200, WORKER)).on("GET", LIST_URL(1), json(200, page([posting(21)], { page: 1 }))).on("GET", ME_URL, json(200, { ...WORKER, id: 1002 }));
      await mount();
      assert.equal(ids().length, 20);
      await press("다음 공고 불러오기");
      assert.equal(latest.status, "error");
      assert.deepEqual(ids(), []);
      assert.ok(button("로그인 상태 다시 확인"));
      assert.equal(button("다음 공고 불러오기"), undefined);
    });
  }

  test("hasNext=false → loadMore는 요청하지 않음", async () => {
    meAlways(fx).on("GET", LIST_URL(0), json(200, page(range(1, 3))));
    await mount();
    await act(async () => { await latest.loadMore(); });
    assert.deepEqual(listCalls(), [LIST_URL(0)]);
  });

  test("첫 페이지 오류 상태에서는 loadMore 요청 없음", async () => {
    meAlways(fx).on("GET", LIST_URL(0), json(500, {}));
    await mount();
    await act(async () => { await latest.loadMore(); });
    assert.deepEqual(listCalls(), [LIST_URL(0)]);
  });
});

describe("새로고침·계정 전환·종료와 늦은 응답", () => {
  test("목록 새로고침 → page=0부터 다시, 추가 페이지 결과는 버림", async () => {
    meAlways(fx).on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true })))
      .on("GET", LIST_URL(1), json(200, page([posting(21)], { page: 1 })))
      .on("GET", LIST_URL(0), json(200, page([posting(99)])));
    await mount();
    await press("다음 공고 불러오기");
    assert.equal(ids().length, 21);
    await press("목록 새로고침");
    assert.deepEqual(listCalls(), [LIST_URL(0), LIST_URL(1), LIST_URL(0)]);
    assert.deepEqual(ids(), [99]);
  });

  test("새로고침 후 이전 첫 페이지 응답이 늦게 와도(중단 무시) 표시하지 않음", async () => {
    const old = lateIgnoringAbort();
    meAlways(fx).on("GET", LIST_URL(0), old.promise).on("GET", LIST_URL(0), json(200, page([posting(2)])));
    await mount();
    await act(async () => { latest.refresh(); });
    await settle();
    assert.deepEqual(ids(), [2]);
    assert.equal(jobCalls(fx)[0].signal.aborted, true, "이전 요청 중단");
    old.resolve(json(200, page([posting(1)])));
    await settle();
    assert.deepEqual(ids(), [2]);
  });

  test("다음 페이지 대기 중 새로고침 → 다음 페이지 요청 중단, 늦은 결과 미반영", async () => {
    const more = lateIgnoringAbort();
    meAlways(fx).on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true })))
      .on("GET", LIST_URL(1), more.promise).on("GET", LIST_URL(0), json(200, page([posting(50)])));
    await mount();
    await act(async () => { void latest.loadMore(); });
    await settle();
    await act(async () => { latest.refresh(); });
    await settle();
    assert.equal(jobCalls(fx)[1].signal.aborted, true);
    more.resolve(json(200, page([posting(21)], { page: 1 })));
    await settle();
    assert.deepEqual(ids(), [50]);
  });

  test("응답 본문 대기 중 새로고침 → 이전 본문 미반영", async () => {
    meAlways(fx).on("GET", LIST_URL(0), call => stalledBody(call.signal)).on("GET", LIST_URL(0), json(200, page([posting(3)])));
    await mount();
    await act(async () => { latest.refresh(); });
    await settle();
    assert.deepEqual(ids(), [3]);
    assert.equal(latest.status, "success");
  });

  test("계정 전환(근로자 A→B): A 요청 중단, A의 늦은 응답 미표시, B로 새 요청", async () => {
    const lateA = lateIgnoringAbort();
    const B = { ...WORKER, id: 1002, name: "가상 근로자 B" };
    let member = WORKER;
    fx.always("GET", ME_URL, () => json(200, member));
    fx.on("GET", LIST_URL(0), lateA.promise).on("GET", LIST_URL(0), json(200, page([posting(2, { title: "B의 공고" })])));
    await mount(WORKER.id);
    member = B;
    await rerender(B.id);
    assert.equal(jobCalls(fx)[0].signal.aborted, true);
    assert.deepEqual(ids(), [2]);
    lateA.resolve(json(200, page([posting(1, { title: "A의 공고" })])));
    await settle();
    assert.deepEqual(ids(), [2]);
    assert.ok(!container.textContent.includes("A의 공고"));
  });

  test("성공 후 계정 전환 → 이전 계정 목록을 즉시 숨기고 로딩", async () => {
    const replyB = deferred();
    let member = WORKER;
    fx.always("GET", ME_URL, () => json(200, member));
    fx.on("GET", LIST_URL(0), json(200, page([posting(1)]))).on("GET", LIST_URL(0), replyB.promise);
    await mount(WORKER.id);
    assert.deepEqual(ids(), [1]);
    member = { ...WORKER, id: 1002 };
    await rerender(1002);
    assert.deepEqual(ids(), []);
    assert.equal(latest.status, "loading");
  });

  test("로그아웃(memberId → null): 대기 요청 중단, 목록 비움·idle, 늦은 응답 미표시", async () => {
    const late = lateIgnoringAbort();
    meAlways(fx).on("GET", LIST_URL(0), json(200, page([posting(1)])));
    await mount();
    assert.deepEqual(ids(), [1]);
    fx.on("GET", LIST_URL(0), late.promise);
    await act(async () => { latest.refresh(); });
    await rerender(null);
    assert.equal(latest.status, "idle");
    assert.deepEqual(ids(), []);
    late.resolve(json(200, page([posting(9)])));
    await settle();
    assert.deepEqual(ids(), []);
  });

  test("화면 종료(unmount) 중 대기 요청 → 신호 중단, 늦은 응답으로 경고 없음", async () => {
    const late = lateIgnoringAbort();
    meAlways(fx).on("GET", LIST_URL(0), late.promise);
    await mount();
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(jobCalls(fx)[0].signal.aborted, true);
    late.resolve(json(200, page([posting(1)])));
    await flush(10);
  });
});

describe("표시 문구", () => {
  test("조회 개수는 '조회한' 개수: 페이지 영역에 전체 서버 공고 수 표시 없음, hasNext면 '다음 공고 불러오기'", async () => {
    meAlways(fx).on("GET", LIST_URL(0), json(200, page(range(1, 20), { hasNext: true })));
    await mount();
    const pages = container.querySelector(".farm-query-pages").textContent;
    assert.ok(!/전체|총\s*\d+/.test(pages), pages);
    assert.ok(button("다음 공고 불러오기"));
    assert.ok(!pages.includes("모두 확인"));
  });
});
