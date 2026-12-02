// CHANGE-04 App 수준 테스트 공용 설정(검증자 작성, 2026-12-02). *.test.mjs가 아니므로 단독 실행되지 않는다.
// App.tsx 전체를 jsdom에서 렌더링한다. 모든 fetch는 모의이며 실제 서버·DB로 나가지 않는다.
// App의 여러 훅이 /me를 호출하므로 member 변수 하나로 '그 시점 서버의 /me 상태'를 모든 /me 호출에 같게 적용한다.
import assert from "node:assert/strict";
import { CSRF, EMPLOYER, WORKER, byText, click, flush, installFetch, json } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, empPosting, mineBody } from "./farm-employer-support.mjs";
import { DETAIL_URL, LIST_URL, conditions, detail, item, page } from "./farm-applicants-support.mjs";
import { DETAIL as HISTORY_DETAIL, LIST as HISTORY_LIST, SUMMARY_URL, assignmentOf, detail as historyDetail, item as historyItem, page as historyPage } from "./farm-app-history-support.mjs";
import { ASSIGNMENT, CHANGE_TIMEOUT, CSRF_URL, ME_URL } from "./farm-change-reason-support.mjs";

export const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
export const P1 = empPosting(1, { title: "[가상] 사과 수확" });
export const CHANGE = { changeType: "CANCELLED", reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: "비로 작업 불가",
  effectiveAt: "2026-12-19T09:00:00.123456+09:00", recordedAt: "2026-12-19T09:00:01.654321+09:00", updatedAt: "2026-12-19T09:00:01.654321+09:00" };
export const employerDetail = () => detail(1, { status: "SELECTED", assignment: { assignmentId: ASSIGNMENT, confirmedAt: "2026-12-02T01:00:00Z", completedAt: null,
  agreedConditions: conditions(), change: CHANGE } });
export const workerDetail = () => historyDetail(1, { applicationStatus: "SELECTED", displayStatus: "CANCELLED", assignment: assignmentOf({ assignmentId: ASSIGNMENT, change: CHANGE }) });
export const EMP_DETAIL_URL = DETAIL_URL(101);

export function setupApp(React, createRoot, App, agriworkName) {
  const { act, createElement: h } = React;
  const s = { fx: null, clock: null, root: null, container: null, member: EMPLOYER };
  s.settle = async (n = 18) => { await act(async () => { await flush(n); }); };
  s.$ = sel => s.container.querySelector(sel);
  s.text = () => s.container.textContent;
  s.press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await s.settle(); };
  s.button = (label, scope) => byText(scope ?? s.container, "button", label);
  s.panel = () => s.$('[aria-label="변경 결과 조회·사유 보완"]');
  s.dialog = () => s.$('[role=dialog][aria-label="변경 사유 보완"]');
  s.windowEvent = async name => { await act(async () => { window.dispatchEvent(new window.Event(name)); }); await s.settle(); };
  s.install = () => {
    localStorage.clear(); sessionStorage.clear();
    s.fx = installFetch(); s.clock = installApplyTimers([CHANGE_TIMEOUT, 15000, 8000]); s.member = EMPLOYER;
    s.fx.always("GET", ME_URL, () => s.member ? json(200, s.member) : json(401, {}))
      .always("GET", CSRF_URL, () => json(200, CSRF))
      .always("GET", MINE_URL, () => json(200, mineBody([P1])))
      .always("GET", LIST_URL(), () => json(200, page([item(1), item(2)])))
      .always("GET", SUMMARY_URL, () => json(200, { totalCount: 1 }))
      .always("GET", HISTORY_LIST(), () => json(200, historyPage([historyItem(1)])))
      .always("GET", "/api/farm/me/salary-account", () => json(200, { registered: false, bankCode: null, maskedAccountNumber: null, accountHolderName: null, version: 0 }));
  };
  s.cleanup = async () => {
    if (s.root) { await act(async () => { s.root.unmount(); }); s.root = null; s.container.remove(); }
    s.clock.restore();
  };
  s.mount = async () => {
    s.container = document.createElement("div"); document.body.append(s.container); s.root = createRoot(s.container);
    await act(async () => { s.root.render(h(App)); }); await s.settle();
    await s.press(byText(s.container, ".studio-links button", agriworkName));
  };
  s.nav = label => s.press(byText(s.container, ".bottom-nav button", label));
  // 고용주: 내 공고 → 공고 → 날짜 지원자 조회 → 지원자 1 상세(확정 근무의 변경 기록 포함)
  s.toApplicant = async (start = true) => {
    if (start) await s.mount();
    await s.nav("내 공고");
    await s.press([...s.container.querySelectorAll(".farm-management-farms button")][0]);
    await s.press(byText(s.container, ".farm-job-card", "[가상] 사과 수확"));
    await s.press([...s.container.querySelectorAll("button")].find(b => b.textContent === "이 날짜 지원자 조회"));
    await s.press(byText(s.container, ".farm-management-applicant", "가상 지원자 1"));
    assert.ok(s.$(".farm-applicant-detail"), "지원자 상세: " + s.text().slice(0, 200));
  };
  // 근로자: 내 근무 → 지원 1 상세
  s.toWorkerDetail = async () => {
    await s.mount(); await s.nav("내 근무");
    await s.press(s.$(".farm-server-application-card .farm-work-summary"));
    assert.ok(s.$(".farm-application-detail"), "내 지원 상세");
  };
  return s;
}
export { HISTORY_DETAIL, WORKER };
