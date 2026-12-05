// 진단 프로브(검증자 작성, 2026-12-04): tests/farm-job-screens.test.mjs의 준비 코드(3~41행)를 import 경로만 바꿔 복사했다. 아래 프로브만 새로 작성했다. 모든 fetch는 모의다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, lateIgnoringAbort, viteServer } from "../../../../../tests/farm-login-support.mjs";
import { DETAIL_URL, detail, detailSchedule, jobCalls, meAlways, nonGet, posting, recruitingSchedule } from "../../../../../tests/farm-job-support.mjs";
import { CSRF } from "../../../../../tests/farm-login-support.mjs";
import { APPLY_URL, CSRF_URL, SERVER_SECRET_MESSAGE, UUID_V4, bodyOf, headerOf, postCalls, receiptFor } from "../../../../../tests/farm-apply-support.mjs";
import { storageDump } from "../../../../../tests/farm-signup-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const P = await vite.ssrLoadModule("/src/domains/farm/model/farmJobPresentation.ts");
const { default: FarmPostingDetail } = await vite.ssrLoadModule("/src/domains/farm/components/FarmPostingDetail.tsx");
const { FarmFavoriteContext } = await vite.ssrLoadModule("/src/domains/farm/model/farmFavoriteContext.ts");
const { default: FarmCursorList } = await vite.ssrLoadModule("/src/domains/farm/components/FarmCursorList.tsx");
const { FarmJobCard, FarmJobList } = await vite.ssrLoadModule("/src/domains/farm/components/FarmDiscovery.tsx");
const { default: FarmHomeJobs } = await vite.ssrLoadModule("/src/domains/farm/components/FarmHomeJobs.tsx");
const { emptyFarmFilters, emptyFarmSearchFilters } = await vite.ssrLoadModule("/src/domains/farm/model/farmSearch.ts");

let fx, clock, root, container;
const settle = async (n = 10) => { await act(async () => { await flush(n); }); };
async function render(element) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(element); });
  await settle();
}
const button = text => byText(container, "button", text);
const press = async el => { await act(async () => { click(el); }); await settle(); };
const dateRows = () => [...container.querySelectorAll(".farm-server-date")];

beforeEach(() => { localStorage.clear(); fx = installFetch(); clock = installTimers(); });
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  clock.restore();
});

const gets = () => fx.calls.filter(c => c.url === DETAIL_URL(7)).length;
const fire = async (name, target = window) => { await act(async () => { target.dispatchEvent(new window.Event(name)); }); await settle(); };
// 날씨(open-meteo) 요청은 이 파일의 기존 모의가 599로 기록만 하는 공고 외 요청이라 제외한다.
afterEach(() => { assert.deepEqual(fx.unexpected.filter(u => !u.includes("api.open-meteo.com")), [], "공고 외 날씨를 제외한 예상 밖 요청 없음"); });

test("[Q1] 복귀 조회가 끝난 뒤 다음 복귀는 다시 한 번만 조회 (잠금 해제 확인)", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)));
  await render(h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {} }));
  assert.equal(gets(), 1);
  await fire("blur"); await fire("focus"); assert.equal(gets(), 2, "첫 복귀 조회");
  await fire("blur"); await fire("focus"); assert.equal(gets(), 3, "조회 완료 뒤 다음 복귀도 조회");
  await act(async () => { window.dispatchEvent(new window.Event("focus")); window.dispatchEvent(new window.Event("pageshow")); }); await settle();
  assert.equal(gets(), 4, "연속 focus·pageshow 한 묶음은 1회만 추가");
  assert.deepEqual(nonGet(fx), []);
});

test("[Q2] 복귀 조회 실패(500) 뒤: 상세 데이터가 비워져 다음 복귀는 자동 조회하지 않음(기존 !posting 조건), 오류 안내 표시", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)));
  await render(h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {} }));
  fx.on("GET", DETAIL_URL(7), json(500, {}));
  await fire("blur"); await fire("focus"); assert.equal(gets(), 2);
  assert.ok(container.querySelector(".farm-auth-error"), "조회 오류 안내");
  assert.equal(dateRows().length, 0, "오류 뒤 공고 일정 영역 없음");
  await fire("blur"); await fire("focus"); assert.equal(gets(), 2, "자동 재조회 없음(관찰)");
  assert.deepEqual(nonGet(fx), []);
});

test("[Q4] 복귀 상세 조회 대기 중 공개 공고 내용(일정 행·제목)이 화면에 남는지", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)));
  await render(h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {} }));
  const rowsBefore = dateRows().length, textBefore = container.textContent.includes(detail(7).title);
  const gate = deferred(); fx.on("GET", DETAIL_URL(7), () => gate.promise);
  await fire("blur"); const rowsAway = dateRows().length;
  await fire("focus");
  const rowsLoading = dateRows().length, titleLoading = container.textContent.includes(detail(7).title);
  console.log("PROBE-Q4", JSON.stringify({ rowsBefore, textBefore, rowsAway, rowsLoading, titleLoading, loadingNotice: container.textContent.includes("공고 상세를 불러오고 있어요") }));
  gate.resolve(json(200, detail(7))); await settle();
  assert.ok(rowsBefore > 0); assert.equal(rowsAway, rowsBefore, "이탈 중 유지");
});

test("[Q3] 미확정 상태(찜 Context 없음)의 반복 복귀: 상세 GET·POST 추가 없음, 확인 버튼 유지", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)))
    .always("GET", CSRF_URL, () => json(200, CSRF)).on("POST", APPLY_URL(7), json(500, {}));
  await render(h(FarmPostingDetail, { memberId: WORKER.id, postingId: 7, onCheckSession: () => {} }));
  await press(dateRows()[0]); await press(container.querySelector(".farm-server-apply button"));
  assert.ok(button("같은 요청으로 접수 확인")); const g = gets(), p = postCalls(fx).length;
  for (let i = 0; i < 3; i++) { await fire("blur"); assert.equal(button("같은 요청으로 접수 확인"), undefined, "이탈 중 숨김"); await fire("focus"); }
  await fire("pageshow"); await fire("visibilitychange", document);
  assert.equal(gets(), g); assert.equal(postCalls(fx).length, p);
  assert.ok(button("같은 요청으로 접수 확인"), "복귀 뒤 확인 버튼 다시 표시");
});
