// FarmNotifications 고용주 화면 단위 테스트(검증자 작성, 2026-12-04). 가짜 actions로 화면만 그린다.
// 실제 훅·API·계정 변경 전체 경로는 이 파일에서 검증하지 않는다(훅·App 테스트 담당).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, flush, installDom, viteServer } from "./farm-login-support.mjs";
import { FIRST_READ_AT, SECRET, note, page } from "./farm-employer-notifications-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { default: FarmNotifications } = await vite.ssrLoadModule("/src/domains/farm/components/FarmNotifications.tsx");
let root, container, actions, opened, checks, calls, markReply;
const settle = async () => { await act(async () => { await flush(10); }); };
const $ = s => container.querySelector(s), text = () => container.textContent, btn = l => byText(container, "button", l);
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const fire = async n => { await act(async () => { window.dispatchEvent(new window.Event(n)); }); await settle(); };
function make(o = {}) {
  const data = { page: page([note(7), note(6, { readAt: FIRST_READ_AT })]), count: 1, pending: [], success: {}, ...(o.data ?? {}) };
  return { ready: true, loading: false, error: null, busy: false, status: "ALL", ...o, data,
    mark: id => { calls.push(["mark", id]); return markReply(id); }, refresh: () => calls.push(["refresh"]), setStatus: v => calls.push(["status", v]), first: () => calls.push(["first"]), next: () => calls.push(["next"]) };
}
const draw = async (o = {}) => { actions = make(o); await act(async () => root.render(h(FarmNotifications, { actions, memberId: 2002, role: "EMPLOYER", onOpen: n => opened.push(n), onCheckSession: () => checks++ }))); await settle(); };
beforeEach(() => { container = document.createElement("div"); document.body.append(container); root = createRoot(container); opened = []; checks = 0; calls = []; markReply = async () => true; });
afterEach(async () => { await act(async () => root.unmount()); container.remove(); });

test("고용주 제목·설명, 건수, 사건 종류·이름·제목·근무일·읽음 상태 표시", async () => {
  await draw(); const box = $('[aria-label="고용주 지원 알림"]'); assert.ok(box);
  assert.match(text(), /이력서 알림/); assert.match(text(), /읽지 않은 알림 1건/);
  assert.match(text(), /새 지원 접수/); assert.match(text(), /가상 지원자/); assert.match(text(), /근무일 2026-12-20/); assert.match(text(), /· 읽지 않음/); assert.match(text(), /· 읽음/);
});
test("응답에 섞여 온 연락처·이력서·사유 값은 화면에 새로 노출하지 않음", async () => {
  await draw({ data: { page: page([{ ...note(7), phone: SECRET.phone, resumeSummary: SECRET.resumeSummary, reason: SECRET.reasonDetail }]) } });
  for (const v of Object.values(SECRET)) assert.doesNotMatch(text(), new RegExp(v));
});
test("건수 미확인(null)은 0이 아니라 —, 조회 중 안내", async () => {
  await draw({ ready: false, loading: true, data: { page: null, count: null } });
  assert.match(text(), /읽지 않은 알림 —건/); assert.doesNotMatch(text(), /0건/); assert.match(text(), /로그인 상태와 알림을 확인하고 있어요/); assert.equal(container.querySelectorAll(".farm-management-applicant").length, 0);
});
test("숨김 상태(준비 안 됨·조회 중 아님·오류 없음)는 목록 없이 복귀 안내", async () => {
  await draw({ ready: false, data: { page: null, count: null } }); assert.match(text(), /창으로 돌아오면 로그인 상태와 알림을 다시 확인해요/); assert.equal(container.querySelectorAll(".farm-management-applicant").length, 0);
});
test("조회 실패: 메시지·다시 조회, 0건 안내로 바꾸지 않음", async () => {
  await draw({ ready: false, error: { message: "알림 요청을 완료하지 못했어요.", sessionChanged: false, code: null }, data: { page: null, count: null } });
  assert.match($('[role="alert"]').textContent, /알림 요청을 완료하지 못했어요/); assert.doesNotMatch(text(), /조건에 맞는 알림이 없어요/);
  await press(btn("알림 다시 조회")); assert.deepEqual(calls, [["refresh"]]);
});
test("세션 변경 오류는 로그인 상태 확인 버튼, INVALID_CURSOR는 처음부터 조회", async () => {
  await draw({ ready: false, error: { message: "로그인 계정과 역할을 확인해 주세요.", sessionChanged: true, code: null }, data: { page: null, count: null } });
  await press(btn("로그인 상태 확인")); assert.equal(checks, 1); assert.equal(btn("알림 다시 조회"), undefined);
  await draw({ ready: false, error: { message: "처음부터 알림을 다시 조회해 주세요.", sessionChanged: false, code: "INVALID_CURSOR" }, data: { page: null, count: null } });
  await press(btn("처음부터 조회")); assert.deepEqual(calls.at(-1), ["first"]);
});
test("빈 결과 안내, 필터·처음부터·다음 페이지 버튼", async () => {
  await draw({ data: { page: page([]), count: 0 } }); assert.match(text(), /조건에 맞는 알림이 없어요/); assert.equal(btn("다음 페이지"), undefined);
  await draw({ data: { page: page([note(7)], "c_2") } }); await press(btn("다음 페이지")); await press(btn("읽지 않음")); await press(btn("처음부터 새로 조회"));
  assert.deepEqual(calls, [["next"], ["status", "UNREAD"], ["first"]]);
});
test("읽지 않은 알림을 누르면 읽음 성공(true) 뒤에만 상세 열기", async () => {
  const d = deferred(); markReply = () => d.promise; await draw();
  await press(container.querySelectorAll(".farm-management-applicant")[0]); assert.deepEqual(calls, [["mark", 7]]); assert.deepEqual(opened, []);
  await act(async () => { d.resolve(true); }); await settle(); assert.equal(opened.length, 1);
  assert.deepEqual([opened[0].jobPostingId, opened[0].workDate, opened[0].applicationId, opened[0].workScheduleId], [1, "2026-12-20", 9007, 11]);
});
test("읽음 실패(false)면 이동하지 않음", async () => { markReply = async () => false; await draw(); await press(container.querySelectorAll(".farm-management-applicant")[0]); assert.deepEqual(opened, []); });
test("이미 읽은 알림은 PUT 없이 바로 상세", async () => { await draw(); await press(container.querySelectorAll(".farm-management-applicant")[1]); assert.deepEqual(calls, []); assert.equal(opened[0].notificationId, 6); });
for (const l of ["blur", "pagehide"]) test(l + " 뒤 늦은 읽음 성공은 자동 이동 막음", async () => {
  const d = deferred(); markReply = () => d.promise; await draw(); await press(container.querySelectorAll(".farm-management-applicant")[0]);
  await fire(l); await act(async () => { d.resolve(true); }); await settle(); assert.deepEqual(opened, []);
});
test("화면이 사라진 뒤 늦은 성공도 이동 없음", async () => {
  const d = deferred(); markReply = () => d.promise; await draw(); await press(container.querySelectorAll(".farm-management-applicant")[0]);
  await act(async () => root.unmount()); root = createRoot(container); await act(async () => { d.resolve(true); }); await settle(); assert.deepEqual(opened, []);
});
test("미확정 알림: 안내와 같은 알림 재확인 버튼, 재확인은 이동하지 않음", async () => {
  await draw({ data: { pending: [7] } }); assert.match(text(), /알림 7의 읽음 처리 결과가 미확정이에요/);
  await press(btn("같은 알림 읽음 결과 확인")); assert.deepEqual(calls, [["mark", 7]]); assert.deepEqual(opened, []);
});
test("진행 중(busy)에는 알림·필터·재확인 버튼 잠금", async () => {
  await draw({ busy: true, data: { pending: [7] } });
  for (const b of container.querySelectorAll(".farm-management-applicant")) assert.equal(b.disabled, true);
  assert.equal(btn("같은 알림 읽음 결과 확인").disabled, true); assert.equal(btn("전체").disabled, true); assert.equal(btn("처음부터 새로 조회").disabled, true);
});

test("전체·읽음·읽지 않음 필터와 제목 옆 새로고침 아이콘", async()=>{
  await draw();
  assert.deepEqual([...container.querySelectorAll('[aria-label="알림 분류"] button')].map(button=>button.textContent),["전체","읽음","읽지 않음"]);
  await press(btn("읽음"));assert.deepEqual(calls.at(-1),["status","READ"]);
  const refresh=container.querySelector('.farm-notifications-heading button[aria-label="처음부터 새로 조회"]');
  assert.ok(refresh);await press(refresh);assert.deepEqual(calls.at(-1),["first"]);
});
