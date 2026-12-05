// 진단 프로브(검증자 작성, 2026-12-05): tests/farm-job-screens.test.mjs의 준비 코드를 import 경로만 바꿔 복사했다(d1-recheck 프로브와 같은 머리말). 아래 R1~R3만 새로 작성했다. 모든 fetch는 모의다.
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
const fire = async (name, target = window) => { await act(async () => { target.dispatchEvent(new window.Event(name)); }); await settle(); };
const T7 = detail(7).title;
// 날씨(open-meteo) 요청은 이 파일의 기존 모의가 599로 기록만 하는 공고 외 요청이라 제외한다.
afterEach(() => { assert.deepEqual(fx.unexpected.filter(u => !u.includes("api.open-meteo.com")), [], "공고 외 날씨를 제외한 예상 밖 요청 없음"); });
const screen = (memberId, postingId) => h(FarmPostingDetail, { memberId, postingId, onCheckSession: () => {} });
const submit = () => container.querySelector(".farm-server-apply button");

test("[R1] 같은 회원·공고 복귀 조회 성공 시 보관 상세가 최신 상세로 교체되고 조작 복구", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)));
  await render(screen(WORKER.id, 7)); await press(dateRows()[0]);
  const gate = deferred(); fx.on("GET", DETAIL_URL(7), () => gate.promise);
  await fire("blur"); await fire("focus");
  assert.ok(container.textContent.includes(T7), "대기 중 이전 제목 유지");
  assert.equal(dateRows().length, 2); assert.ok(dateRows().every(r => r.disabled)); assert.ok(submit()); assert.equal(submit().disabled, true);
  gate.resolve(json(200, detail(7, { title: "갱신된 공고 제목" }))); await settle();
  assert.ok(container.textContent.includes("갱신된 공고 제목"), "최신 제목 표시");
  assert.ok(!container.textContent.includes(T7), "이전 제목 제거");
  assert.ok(dateRows().some(r => !r.disabled), "일정 선택 복구"); assert.equal(submit().disabled, false, "선택 유지 시 지원 버튼 복구");
  assert.deepEqual(nonGet(fx), []);
});

test("[R2] 7 → 8(대기) → 7(대기): 다른 범위를 거쳐 돌아오면 첫 7 상세를 재사용하지 않음", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)));
  await render(screen(WORKER.id, 7)); assert.equal(dateRows().length, 2);
  const g8 = deferred(); fx.on("GET", DETAIL_URL(8), () => g8.promise);
  await render(screen(WORKER.id, 8));
  assert.equal(dateRows().length, 0); assert.ok(!container.textContent.includes(T7), "8 대기 중 7 비표시");
  const g7 = deferred(); fx.on("GET", DETAIL_URL(7), () => g7.promise);
  await render(screen(WORKER.id, 7));
  assert.equal(dateRows().length, 0, "7로 돌아온 대기 중 일정 없음"); assert.ok(!container.textContent.includes(T7), "7로 돌아온 대기 중 이전 7 제목 없음");
  g8.resolve(json(200, detail(8, { title: "늦은 8 응답" }))); await settle();
  assert.ok(!container.textContent.includes("늦은 8 응답"), "중단된 8 응답 무시");
  g7.resolve(json(200, detail(7, { title: "새로 받은 7" }))); await settle();
  assert.ok(container.textContent.includes("새로 받은 7")); assert.equal(dateRows().length, 2);
  assert.deepEqual(nonGet(fx), []);
});

test("[R3] 복귀 조회 500 뒤 보관 상세 비표시, '공고 다시 조회' 대기 중에도 이전 상세 미복원", async () => {
  meAlways(fx).always("GET", DETAIL_URL(7), () => json(200, detail(7)));
  await render(screen(WORKER.id, 7));
  const g1 = deferred(); fx.on("GET", DETAIL_URL(7), () => g1.promise);
  await fire("blur"); await fire("focus");
  assert.ok(container.textContent.includes(T7));
  g1.resolve(json(500, {})); await settle();
  assert.equal(dateRows().length, 0, "실패 완료 뒤 일정 없음"); assert.ok(!container.textContent.includes(T7), "실패 완료 뒤 제목 없음");
  assert.ok(button("공고 다시 조회"));
  const g2 = deferred(); fx.on("GET", DETAIL_URL(7), () => g2.promise);
  await press(button("공고 다시 조회"));
  assert.equal(dateRows().length, 0, "재조회 대기 중 이전 상세 미복원"); assert.ok(!container.textContent.includes(T7));
  g2.resolve(json(200, detail(7))); await settle();
  assert.equal(dateRows().length, 2); assert.deepEqual(nonGet(fx), []);
});
