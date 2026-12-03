// CHANGE-04 D-1·D-2·D-3 수정 재검증 보강(검증자 작성, 2026-12-02). App.tsx 전체를 jsdom에서 렌더링하고 fetch는 모의한다.
// App의 모든 /me 호출에는 s.member 하나로 같은 서버 상태를 적용한다. 실제 브라우저·서버·Security 체인 결과가 아니다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, deferred, empty, installDom, json, lateIgnoringAbort, setInput, viteServer } from "./farm-login-support.mjs";
import { MASKED } from "./farm-applicants-support.mjs";
import { GET_URL, ME_URL, PUT_URL, body, bodyOf, putCalls, result, saved } from "./farm-change-reason-support.mjs";
import { EMP_DETAIL_URL, HISTORY_DETAIL, OTHER, employerDetail, setupApp, workerDetail } from "./farm-change-reason-app-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const s = setupApp(React, createRoot, App, agriworkName);
const TEXT = "재검증 작성 설명", NEXT = "두 번째 작성 설명";
const b = (extra = {}) => body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: TEXT, ...extra });
const SAME_EMPLOYER_403 = /보안 확인 또는 요청 권한 검사에서 저장이 거절됐어요/;

beforeEach(() => { s.install(); s.fx.always("GET", EMP_DETAIL_URL, () => json(200, employerDetail())); });
afterEach(async () => {
  await s.cleanup();
  assert.deepEqual(s.fx.unexpected.filter(u => u.includes("/work-assignments/") || u.includes("/api/farm/auth/") || u.includes("/applications")), [], "관련 경로 모두 모의");
});
async function ready() { s.fx.on("GET", GET_URL(), json(200, result())); await s.toApplicant(); assert.ok(s.panel().textContent.includes("현재 저장된 변경 기록")); }
async function edit(text = TEXT, r = result()) {
  s.fx.on("GET", GET_URL(), json(200, r)); await s.press(s.button("사유 보완", s.panel()));
  assert.ok(s.dialog(), "입력창");
  await act(async () => { setInput(s.dialog().querySelector("textarea"), text); }); await s.settle(2);
}
const saveButton = () => s.button("사유 보완 저장", s.dialog());
const personal = () => s.text().includes("가상 지원자 1") || s.text().includes(MASKED(1));
async function savedV4() {
  await ready(); await edit();
  s.fx.on("PUT", PUT_URL(), json(200, saved(b()))); await s.press(saveButton());
  assert.ok(s.panel().textContent.includes("현재 저장된 변경 기록 · 버전 4"));
}

describe("D-1: PUT 403 분류(App)", () => {
  test("역할 거절 JSON 403(EMPLOYER_ROLE_REQUIRED) + /me 같은 고용주 → 지원자 상세·이전 결과·작성 본문 숨김, 자동 PUT 없음", async () => {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), json(403, { code: "EMPLOYER_ROLE_REQUIRED" })); await s.press(saveButton());
    assert.equal(s.$(".farm-applicant-detail"), null); assert.equal(s.panel(), null);
    assert.ok(!s.text().includes(TEXT) && !s.text().includes("비로 작업 불가") && !personal());
    await s.settle(30); assert.equal(putCalls(s.fx).length, 1);
  });
  for (const [name, who] of [["다른 고용주", OTHER], ["로그아웃", null], ["같은 ID 근로자 역할", { ...EMPLOYER, role: "WORKER", nationalityType: "DOMESTIC" }]]) {
    test("본문 없는 PUT 403 + /me " + name + " → 이전 결과·본문·개인정보 숨김, 자동 PUT 없음", async () => {
      await ready(); await edit();
      s.fx.on("PUT", PUT_URL(), () => { s.member = who; return empty(403); }); await s.press(saveButton());
      assert.equal(s.panel(), null); assert.ok(!s.text().includes(TEXT) && !s.text().includes("비로 작업 불가") && !personal());
      await s.settle(30); assert.equal(putCalls(s.fx).length, 1);
    });
  }
  test("본문 없는 PUT 403 + 후속 /me 500 → 계정 변경 단정 없음: 상세·입력창·작성 내용 유지, 자동 PUT 없음", async () => {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), () => { s.fx.on("GET", ME_URL, json(500, {})); return empty(403); }); await s.press(saveButton());
    assert.ok(s.$(".farm-applicant-detail")); assert.ok(personal()); assert.ok(s.dialog(), "입력창 유지");
    assert.equal(s.dialog().querySelector("textarea").value, TEXT); assert.match(s.dialog().textContent, /현재 로그인 상태를 확인하지 못했어요/);
    await s.settle(30); assert.equal(putCalls(s.fx).length, 1);
  });
  test("같은 고용주 403 뒤 저장 버튼은 최신 비교 전 비활성, 비교 뒤 새 CSRF로 같은 작성 내용 저장", async () => {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), empty(403)); await s.press(saveButton());
    assert.match(s.dialog().textContent, SAME_EMPLOYER_403); assert.equal(saveButton().disabled, true, "최신 비교 전 저장 불가");
    const csrfBefore = s.fx.calls.filter(c => c.url.endsWith("/csrf")).length;
    s.fx.on("GET", GET_URL(), json(200, result())); await s.press(s.button("최신 기록과 비교", s.dialog()));
    s.fx.on("PUT", PUT_URL(), json(200, saved(b()))); await s.press(saveButton());
    assert.ok(s.fx.calls.filter(c => c.url.endsWith("/csrf")).length > csrfBefore, "새 CSRF 조회");
    assert.deepEqual(bodyOf(putCalls(s.fx)[1]), bodyOf(putCalls(s.fx)[0]), "작성 내용 그대로 명시 저장");
    assert.match(s.panel().textContent, /사유를 보완했어요/);
  });
  test("선행 미확정 → 재확인 403·같은 고용주 → 미확정·최초 버전·본문 유지, 명시적 재확인 성공", async () => {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), json(500, {})); await s.press(saveButton()); await s.press(s.button("돌아가기", s.dialog()));
    assert.match(s.panel().textContent, /저장 결과가 미확정이에요/);
    s.fx.on("PUT", PUT_URL(), empty(403)); await s.press(s.button("같은 요청으로 저장 결과 확인", s.panel()));
    assert.ok(s.$(".farm-applicant-detail")); assert.match(s.panel().textContent, /저장 결과가 미확정이에요/);
    assert.ok(s.button("같은 요청으로 저장 결과 확인", s.panel())); assert.equal(s.button("사유 보완", s.panel()).disabled, true);
    await s.settle(30); assert.equal(putCalls(s.fx).length, 2);
    s.fx.on("PUT", PUT_URL(), json(200, saved(b()))); await s.press(s.button("같은 요청으로 저장 결과 확인", s.panel()));
    const calls = putCalls(s.fx); assert.equal(calls.length, 3);
    assert.deepEqual(bodyOf(calls[1]), bodyOf(calls[0])); assert.deepEqual(bodyOf(calls[2]), bodyOf(calls[0]));
    assert.equal(bodyOf(calls[2]).expectedSourceVersion, "3");
    assert.ok(!/저장 결과가 미확정이에요/.test(s.panel().textContent)); assert.ok(s.panel().textContent.includes("버전 4"));
  });
});

describe("이전 성공 보존", () => {
  async function newDraft() { await edit(NEXT, saved(b())); }
  test("버전 4 성공 → 새 저장 409 → 최신 조회 뒤에도 이전 성공(버전 4) 별도 표시", async () => {
    await savedV4(); await newDraft();
    s.fx.on("PUT", PUT_URL(), json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" })); await s.press(saveButton());
    await s.press(s.button("돌아가기", s.dialog()));
    s.fx.on("GET", GET_URL(), json(200, result({ sourceVersion: "5", reasonDetail: "다른 창" }))); await s.press(s.button("최신 기록 확인", s.panel()));
    assert.ok(s.panel().textContent.includes("이 화면에서 마지막으로 저장한 결과 · 버전 4")); assert.ok(s.panel().textContent.includes(TEXT));
  });
  test("버전 4 성공 → 새 저장 403(같은 고용주) → 이전 성공 유지·화면 차단 없음", async () => {
    await savedV4(); await newDraft();
    s.fx.on("PUT", PUT_URL(), empty(403)); await s.press(saveButton());
    await s.press(s.button("돌아가기", s.dialog()));
    s.fx.on("GET", GET_URL(), json(200, saved(b()))); await s.press(s.button("최신 기록 확인", s.panel()));
    assert.ok(s.panel().textContent.includes("이 화면에서 마지막으로 저장한 결과 · 버전 4"));
  });
  test("버전 4 성공 → 새 저장 403(다른 고용주) → 차단 중 이전 성공·두 번째 작성 내용 숨김", async () => {
    await savedV4(); await newDraft();
    s.fx.on("PUT", PUT_URL(), () => { s.member = OTHER; return empty(403); }); await s.press(saveButton());
    assert.ok(!s.text().includes(TEXT) && !s.text().includes(NEXT));
  });
  test("버전 4 성공 → 새 저장 전송 중 상세 이탈 → 중단·늦은 응답 무시, 다시 들어오면 GET 뒤 이전 성공과 미확정 표시", async () => {
    await savedV4(); await newDraft();
    const late = lateIgnoringAbort(); s.fx.on("PUT", PUT_URL(), late.promise);
    await s.press(saveButton()); assert.equal(putCalls(s.fx).length, 2);
    await s.press(s.button("지원자 목록으로"));
    assert.equal(putCalls(s.fx)[1].init.signal.aborted, true, "실제 이탈은 중단");
    late.resolve(json(200, saved(b({ expectedSourceVersion: "4", reasonDetail: NEXT }), {}, saved(b())))); await s.settle();
    s.fx.on("GET", GET_URL(), json(200, saved(b())));
    await s.press([...s.container.querySelectorAll(".farm-management-applicant")].find(x => x.textContent.includes("가상 지원자 1")));
    assert.match(s.panel().textContent, /저장 결과가 미확정이에요/);
    assert.ok(s.panel().textContent.includes("이 화면에서 마지막으로 저장한 결과 · 버전 4"));
    assert.ok(!s.panel().textContent.includes("버전 5"), "늦은 응답을 성공으로 기록하지 않음");
  });
});

describe("D-2: 상세 재조회와 요청 수명(App)", () => {
  test("상세 재조회 대기 중 이전 개인정보 숨김, 같은 패널 DOM 유지, 완료 뒤 표시", async () => {
    await ready(); const original = s.panel(); assert.ok(personal());
    const get = deferred(); s.fx.on("GET", EMP_DETAIL_URL, get.promise);
    await s.press(s.button("상세 새로 조회"));
    assert.ok(!personal(), "조회 중 이름·마스킹 번호 숨김"); assert.equal(s.$(".farm-selection-controls"), null);
    assert.equal(s.$(".farm-applicant-detail"), null, "조회 중 실제 상세 영역 없음");
    assert.ok(s.$(".farm-applicant-detail-host"), "요청 수명용 바깥 컨테이너 유지");
    assert.ok(s.panel() === original, "같은 패널 DOM");
    get.resolve(json(200, employerDetail())); await s.settle();
    assert.ok(personal()); assert.ok(s.panel() === original);
  });
  test("상세 재조회 일시 500 → 개인정보 숨김, 패널·현재 기록 유지", async () => {
    await ready(); const original = s.panel();
    s.fx.on("GET", EMP_DETAIL_URL, json(500, {})); await s.press(s.button("상세 새로 조회"));
    assert.ok(!personal()); assert.equal(s.$(".farm-applicant-detail"), null, "조회 오류 중 실제 상세 영역 없음");
    assert.ok(s.panel() === original); assert.ok(s.panel().textContent.includes("현재 저장된 변경 기록"));
  });
  test("PUT 대기 중 상세 재조회가 401(세션 변경) → 패널 내림·PUT 중단·늦은 응답 미표시", async () => {
    await ready(); await edit();
    const late = lateIgnoringAbort(); s.fx.on("PUT", PUT_URL(), late.promise);
    await s.press(saveButton()); assert.equal(putCalls(s.fx).length, 1);
    s.fx.on("GET", EMP_DETAIL_URL, json(401, {}));
    await act(async () => { s.dialog() && s.button("돌아가기", s.dialog()).click(); }); await s.settle();
    await s.press(s.button("상세 새로 조회"));
    assert.equal(s.panel(), null); assert.equal(putCalls(s.fx)[0].init.signal.aborted, true);
    late.resolve(json(200, saved(b()))); await s.settle();
    assert.ok(!s.text().includes(TEXT));
  });
});

describe("D-3: 역할 변경과 복귀(App)", () => {
  test("고용주 성공 → 같은 ID 근로자: 근로자 GET 현재 기록만, 이전 성공·입력·안내 없음 → 고용주 복귀: 새 GET 전 숨김, 뒤 이전 성공 복구", async () => {
    await savedV4();
    s.fx.on("GET", EMP_DETAIL_URL, json(401, {})); await s.press(s.button("상세 새로 조회"));
    s.member = { ...EMPLOYER, role: "WORKER", nationalityType: "DOMESTIC" }; await s.press(s.button("로그인 상태 확인"));
    s.fx.always("GET", HISTORY_DETAIL(1), () => json(200, workerDetail()));
    s.fx.on("GET", GET_URL(), json(200, result()));
    await s.nav("내 근무"); await s.press(s.$(".farm-server-application-card .farm-work-summary"));
    const worker = s.panel().textContent;
    assert.ok(worker.includes("현재 저장된 변경 기록 · 버전 3"), "근로자 GET 현재 기록");
    for (const hidden of [TEXT, "이 화면에서 마지막으로 저장한 결과", "사유를 보완했어요", "저장 결과가 미확정"]) assert.ok(!worker.includes(hidden), "근로자 화면 미노출: " + hidden);
    assert.equal(s.button("사유 보완", s.panel()), undefined);
    // 고용주로 복귀
    s.fx.on("GET", GET_URL(), json(401, {})); await s.press(s.button("최신 기록 확인", s.panel()));
    s.member = EMPLOYER; const check = s.button("로그인 상태 확인"); assert.ok(check); await s.press(check);
    s.fx.always("GET", EMP_DETAIL_URL, () => json(200, employerDetail()));
    const reply = deferred(); s.fx.on("GET", GET_URL(), reply.promise);
    await s.toApplicant(false);
    assert.ok(!s.text().includes(TEXT), "새 GET 전 이전 고용주 성공 숨김");
    reply.resolve(json(200, saved(b()))); await s.settle();
    assert.ok(s.panel().textContent.includes(TEXT), "같은 회원·역할 새 GET 뒤 복구");
    assert.ok(s.panel().textContent.includes("버전 4"));
  });
});

// R-1·R-2·T-1 수정 재검증 보강(검증자, 2026-12-02): 바깥 컨테이너 분리 뒤 요청 수명·정보 숨김과 호출 버튼 포커스 복원을 App에서 확인한다.
// 요소 부재는 DOM 객체 비교 대신 불리언으로 단언한다(실패 시 차이 계산 메모리 오류 방지, 기대값 동일). 포커스는 jsdom document.activeElement 기준이다.
describe("R-1·T-1 재검증 보강(App)", () => {
  const noDetail = label => {
    assert.ok(s.$(".farm-applicant-detail") === null, label + ": 실제 상세 영역 없음");
    assert.ok(s.$(".farm-applicant-detail-controls") === null, label + ": 조작 영역 없음");
    assert.ok(s.$(".farm-selection-controls") === null, label + ": 선정 영역 없음");
    assert.ok(!personal(), label + ": 이름·마스킹 번호 없음");
    assert.ok(!s.text().includes("확정 당시 약정 조건"), label + ": 약정 없음");
  };
  const keydown = async key => { await act(async () => { document.activeElement.dispatchEvent(new window.KeyboardEvent("keydown", { key, bubbles: true, cancelable: true })); }); await s.settle(); };
  const where = () => document.activeElement === document.body ? "body" : (document.activeElement?.outerHTML ?? "null").slice(0, 80);
  async function unresolved() {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), json(500, {})); await s.press(saveButton());
    assert.match(s.panel().textContent, /저장 결과가 미확정이에요/);
  }
  test("저장 성공 → 상세 재조회 대기 중에도 같은 호출 버튼 포커스, 실제 상세·개인정보·약정·선정 숨김 → 완료 뒤 같은 버튼 유지", async () => {
    await ready(); const trigger = s.button("사유 보완", s.panel()), original = s.panel(), host = s.$(".farm-applicant-detail-host");
    await edit();
    const get = deferred(); s.fx.on("GET", EMP_DETAIL_URL, get.promise);
    s.fx.on("PUT", PUT_URL(), json(200, saved(b()))); await s.press(saveButton());
    assert.ok(s.dialog() === null, "입력창 닫힘");
    noDetail("성공 뒤 재조회 대기");
    assert.ok(s.panel() === original && s.$(".farm-applicant-detail-host") === host, "패널·바깥 컨테이너 같은 DOM");
    assert.ok(document.activeElement === trigger, "대기 중 호출 버튼 포커스: " + where());
    get.resolve(json(200, employerDetail())); await s.settle();
    assert.ok(s.$(".farm-applicant-detail") && personal(), "재조회 완료 뒤 상세 복구");
    assert.ok(s.button("사유 보완", s.panel()) === trigger && document.activeElement === trigger, "완료 뒤 같은 호출 버튼 포커스: " + where());
    assert.equal(putCalls(s.fx).length, 1);
  });
  test("PUT 대기 중 Escape(호출 버튼 비활성) → 현재 패널로 복원, 늦은 성공 뒤에도 포커스를 옮기지 않음", async () => {
    await ready(); await edit();
    const put = deferred(); s.fx.on("PUT", PUT_URL(), put.promise);
    await act(async () => { saveButton().click(); }); for (let i = 0; i < 30 && putCalls(s.fx).length === 0; i++) await s.settle(2);
    assert.equal(putCalls(s.fx).length, 1);
    assert.equal(s.button("사유 보완", s.panel()).disabled, true, "저장 중 호출 버튼 비활성");
    await keydown("Escape");
    assert.ok(s.dialog() === null, "Escape로 닫힘");
    assert.ok(document.activeElement === s.panel(), "비활성 호출 버튼 대신 패널로 복원: " + where());
    assert.equal(putCalls(s.fx)[0].init.signal.aborted, false, "닫기만으로 요청 중단 없음");
    put.resolve(json(200, saved(b()))); await s.settle(30);
    assert.ok(s.panel().textContent.includes("버전 4"));
    assert.ok(document.activeElement === s.panel(), "늦은 성공이 포커스를 옮기지 않음: " + where());
  });
  test("미확정으로 입력창을 '돌아가기'로 닫음(호출 버튼 비활성) → 현재 패널로 복원", async () => {
    await unresolved();
    assert.equal(s.button("사유 보완", s.panel()).disabled, true);
    await s.press(s.button("돌아가기", s.dialog()));
    assert.ok(document.activeElement === s.panel(), "패널로 복원: " + where());
  });
  test("저장 성공 → 사용자가 body로 포커스를 옮긴 뒤 목록·재진입 → 이전 저장 때문에 패널·호출 버튼으로 이동하지 않음", async () => {
    await ready(); await edit(); s.fx.on("PUT", PUT_URL(), json(200, saved(b()))); await s.press(saveButton());
    await act(async () => { document.activeElement?.blur?.(); }); await s.settle(2);
    assert.ok(document.activeElement === document.body);
    await s.press(s.button("지원자 목록으로"));
    s.fx.on("GET", GET_URL(), json(200, saved(b())));
    await act(async () => { document.activeElement?.blur?.(); });
    await s.press([...s.container.querySelectorAll(".farm-management-applicant")].find(x => x.textContent.includes("가상 지원자 1")));
    await s.settle(30);
    assert.ok(s.panel() && s.panel().textContent.includes("버전 4"), "재진입 뒤 GET 확인");
    assert.ok(!s.panel().contains(document.activeElement) && document.activeElement !== s.panel(), "재진입에서 포커스 이동 없음: " + where());
  });
  for (const order of ["GET 먼저", "PUT 먼저"]) {
    test("미확정 → 같은 요청 재확인 PUT 대기 + 상세 재조회 대기(" + order + " 완료) → 요청·패널 유지, 조회 중 실제 상세 없음, 결과 반영", async () => {
      await unresolved(); await s.press(s.button("돌아가기", s.dialog()));
      const original = s.panel(), put = deferred(), get = deferred();
      s.fx.on("PUT", PUT_URL(), put.promise);
      await act(async () => { s.button("같은 요청으로 저장 결과 확인", s.panel()).click(); }); for (let i = 0; i < 30 && putCalls(s.fx).length < 2; i++) await s.settle(2);
      assert.equal(putCalls(s.fx).length, 2); assert.deepEqual(bodyOf(putCalls(s.fx)[1]), bodyOf(putCalls(s.fx)[0]), "같은 본문");
      s.fx.on("GET", EMP_DETAIL_URL, get.promise); await s.press(s.button("상세 새로 조회"));
      noDetail("재확인 중 상세 재조회 대기"); assert.ok(s.panel() === original);
      if (order === "GET 먼저") { get.resolve(json(200, employerDetail())); await s.settle(); assert.ok(personal()); assert.equal(putCalls(s.fx)[1].init.signal.aborted, false); }
      put.resolve(json(200, saved(b()))); await s.settle();
      if (order === "PUT 먼저") { assert.equal(putCalls(s.fx)[1].init.signal.aborted, false); get.resolve(json(200, employerDetail())); await s.settle(); }
      assert.ok(s.panel() === original, "같은 패널"); assert.ok(!/저장 결과가 미확정이에요/.test(s.panel().textContent));
      assert.ok(s.panel().textContent.includes("버전 4"), "재확인 결과 반영"); assert.ok(s.$(".farm-applicant-detail") && personal());
      assert.equal(putCalls(s.fx).length, 2, "자동 PUT 없음");
    });
  }
  test("상세 재조회 대기 중 focus 복귀(같은 고용주) → 자동 PUT 없음, 실제 상세는 새 조회 뒤에만 표시", async () => {
    await unresolved(); await s.press(s.button("돌아가기", s.dialog()));
    const get = deferred(); s.fx.on("GET", EMP_DETAIL_URL, get.promise); await s.press(s.button("상세 새로 조회"));
    s.fx.always("GET", GET_URL(), () => json(200, result())); // 복귀 시 변경 기록 GET(읽기)만 허용
    await s.windowEvent("blur"); await s.windowEvent("focus"); await s.settle(30);
    noDetail("복귀 뒤 재조회 대기"); assert.equal(putCalls(s.fx).length, 1, "복귀만으로 PUT 없음");
    get.resolve(json(200, employerDetail())); await s.settle(30);
    assert.ok(s.$(".farm-applicant-detail") && personal()); assert.equal(putCalls(s.fx).length, 1);
  });
});

// PR #99 P2 재검증 보강(검증자, 2026-12-02): 비교 필요 상태의 저장 차단과 미확정 최초 초안 복구를 App 전체 흐름에서 확인한다.
// 포커스·submit 이벤트는 jsdom 결과이며 모든 HTTP는 모의 응답이다.
describe("PR #99 P2 재검증 보강(App)", () => {
  const textarea = () => s.dialog()?.querySelector("textarea");
  const submitForm = async () => { await act(async () => { s.dialog().querySelector("form").dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await s.settle(); };
  async function openWith(r) { s.fx.on("GET", GET_URL(), json(200, r)); await s.press(s.button("사유 보완", s.panel())); assert.ok(s.dialog(), "입력창"); }
  for (const [status, reply] of [[409, () => json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" })], [403, () => empty(403)]]) {
    test("PUT " + status + "(같은 고용주) → 비교 GET 통신 실패 → 500 → 200: 작성 내용·비교 버튼 유지, 성공 전 저장·submit 차단, 자동 PUT 없음, 명시적 저장은 최신 버전", async () => {
      await ready(); const trigger = s.button("사유 보완", s.panel()); await edit();
      s.fx.on("PUT", PUT_URL(), reply()); await s.press(saveButton());
      assert.ok(s.$(".farm-applicant-detail"), "같은 고용주라 상세 유지");
      for (const fail of [new TypeError("network"), json(500, {})]) {
        s.fx.on("GET", GET_URL(), fail); await s.press(s.button("최신 기록과 비교", s.dialog()));
        assert.equal(textarea().value, TEXT, "작성 내용 유지"); assert.ok(s.button("최신 기록과 비교", s.dialog()), "비교 버튼 유지");
        assert.equal(saveButton().disabled, true, "최신 GET 성공 전 저장 비활성");
        await submitForm(); assert.equal(putCalls(s.fx).length, 1, "직접 submit도 PUT 없음");
      }
      const latest = result({ sourceVersion: "4", reasonDetail: "다른 창 최신 설명" });
      s.fx.on("GET", GET_URL(), json(200, latest)); await s.press(s.button("최신 기록과 비교", s.dialog()));
      assert.ok(s.dialog().textContent.includes("다른 창 최신 설명"), "최신 기록 비교 표시"); assert.equal(textarea().value, TEXT);
      await s.settle(30); assert.equal(putCalls(s.fx).length, 1, "GET 성공만으로 자동 저장 없음");
      assert.equal(saveButton().disabled, false);
      s.fx.on("PUT", PUT_URL(), json(200, saved(b({ expectedSourceVersion: "4" }), {}, latest))); await s.press(saveButton());
      assert.equal(bodyOf(putCalls(s.fx)[1]).expectedSourceVersion, "4", "최신 버전으로 저장"); assert.equal(bodyOf(putCalls(s.fx)[1]).reasonDetail, TEXT);
      assert.ok(document.activeElement === trigger, "저장 성공 뒤 호출 버튼 포커스 복원");
    });
  }
  test("이전 성공(v4) → 새 저장 미확정 500 → 닫기 → 같은 요청 재확인 409 → GET v6(다른 내용): 이전 성공·최초 초안·최신 기록 함께 확인, 명시적 저장만 v6", async () => {
    await savedV4(); await edit(NEXT, saved(b()));
    s.fx.on("PUT", PUT_URL(), json(500, {})); await s.press(saveButton());
    const first = bodyOf(putCalls(s.fx)[1]); assert.equal(first.expectedSourceVersion, "4");
    await s.press(s.button("돌아가기", s.dialog()));
    s.fx.on("PUT", PUT_URL(), json(409, { code: "WORK_CHANGE_VERSION_CONFLICT" })); await s.press(s.button("같은 요청으로 저장 결과 확인", s.panel()));
    assert.deepEqual(bodyOf(putCalls(s.fx)[2]), first, "재확인은 원래 버전·본문");
    const latest = result({ sourceVersion: "6", reasonCode: "FARM_CIRCUMSTANCES", weatherReasonCode: null, reasonDetail: "다른 창 v6" });
    s.fx.on("GET", GET_URL(), json(200, latest)); await s.press(s.button("최신 기록 확인", s.panel()));
    assert.ok(s.panel().textContent.includes("이 화면에서 마지막으로 저장한 결과 · 버전 4"), "이전 성공 보존");
    await s.settle(30); const count = putCalls(s.fx).length; assert.equal(count, 3, "자동 PUT 없음");
    await openWith(latest);
    assert.ok(s.dialog().textContent.includes("다른 창 v6"), "최신 기록 비교 기준"); assert.equal(textarea().value, NEXT, "최초 초안 복구");
    assert.equal(s.dialog().querySelectorAll("select")[0].value, first.reasonCode); assert.equal(s.dialog().querySelectorAll("select")[1]?.value ?? null, first.weatherReasonCode);
    assert.equal(putCalls(s.fx).length, count, "복구만으로 저장 없음");
    s.fx.on("PUT", PUT_URL(), json(200, saved({ ...first, expectedSourceVersion: "6" }, {}, latest))); await s.press(saveButton());
    assert.deepEqual(bodyOf(putCalls(s.fx)[3]), { ...first, expectedSourceVersion: "6" }, "명시적 저장은 최신 버전과 최초 본문");
  });
  test("미확정 500 → 최신 GET이 먼저 버전 증가 감지(v4 다른 내용) → 재확인 버튼 없음·자동 PUT 없음 → 편집기에 최초 초안, 명시적 저장만 v4", async () => {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), json(500, {})); await s.press(saveButton()); const first = bodyOf(putCalls(s.fx)[0]);
    await s.press(s.button("돌아가기", s.dialog()));
    const latest = result({ sourceVersion: "4", reasonDetail: "다른 창 v4" });
    s.fx.on("GET", GET_URL(), json(200, latest)); await s.press(s.button("최신 기록 확인", s.panel()));
    assert.ok(!/저장 결과가 미확정이에요/.test(s.panel().textContent)); assert.equal(s.button("같은 요청으로 저장 결과 확인", s.panel()), undefined);
    await s.settle(30); assert.equal(putCalls(s.fx).length, 1);
    await openWith(latest); assert.equal(textarea().value, TEXT, "최초 초안 복구"); assert.ok(s.dialog().textContent.includes("다른 창 v4"));
    s.fx.on("PUT", PUT_URL(), json(200, saved({ ...first, expectedSourceVersion: "4" }, {}, latest))); await s.press(saveButton());
    assert.deepEqual(bodyOf(putCalls(s.fx)[1]), { ...first, expectedSourceVersion: "4" });
  });
  async function unresolvedDraft() {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), json(500, {})); await s.press(saveButton()); await s.press(s.button("돌아가기", s.dialog()));
    assert.match(s.panel().textContent, /저장 결과가 미확정이에요/);
  }
  test("미확정 초안 → 상세 401 → 로그인 확인 결과 다른 고용주: 초안·이전 자료 미노출, 재인증만으로 PUT·POST 없음", async () => {
    await unresolvedDraft();
    s.fx.on("GET", EMP_DETAIL_URL, json(401, {})); await s.press(s.button("상세 새로 조회"));
    assert.ok(!s.text().includes(TEXT) && !personal(), "인증 차단 중 숨김");
    s.member = OTHER; await s.press(s.button("로그인 상태 확인")); await s.settle(30);
    assert.ok(!s.text().includes(TEXT) && !personal(), "다른 고용주에게 초안·개인정보 미노출"); assert.equal(s.panel(), null);
    assert.equal(putCalls(s.fx).length, 1); assert.ok(!s.fx.calls.some(c => c.init?.method === "POST"));
  });
  test("미확정 초안 → 같은 ID 근로자 → 원래 고용주: 근로자 화면 초안 미노출, 복귀·재인증만으로 PUT 없음, 새 GET 뒤 편집기 경로에서만 초안 복구", async () => {
    await unresolvedDraft();
    s.fx.on("GET", EMP_DETAIL_URL, json(401, {})); await s.press(s.button("상세 새로 조회"));
    s.member = { ...EMPLOYER, role: "WORKER", nationalityType: "DOMESTIC" }; await s.press(s.button("로그인 상태 확인"));
    s.fx.always("GET", HISTORY_DETAIL(1), () => json(200, workerDetail()));
    s.fx.on("GET", GET_URL(), json(200, result()));
    await s.nav("내 근무"); await s.press(s.$(".farm-server-application-card .farm-work-summary"));
    const worker = s.panel().textContent;
    assert.ok(worker.includes("현재 저장된 변경 기록 · 버전 3")); assert.ok(!s.text().includes(TEXT), "같은 ID 근로자에게 고용주 초안 미노출");
    assert.ok(!/저장 결과가 미확정이에요/.test(worker)); assert.equal(s.button("사유 보완", s.panel()), undefined);
    s.fx.on("GET", GET_URL(), json(401, {})); await s.press(s.button("최신 기록 확인", s.panel()));
    s.member = EMPLOYER; await s.press(s.button("로그인 상태 확인"));
    s.fx.always("GET", EMP_DETAIL_URL, () => json(200, employerDetail()));
    const reply = deferred(); s.fx.on("GET", GET_URL(), reply.promise);
    await s.toApplicant(false);
    assert.ok(!s.text().includes(TEXT), "새 GET 전 초안 미노출");
    reply.resolve(json(200, result())); await s.settle(30);
    assert.ok(!s.text().includes(TEXT), "편집기를 열기 전 패널에는 초안 본문 미표시");
    assert.equal(putCalls(s.fx).length, 1, "역할 전환·복귀·재인증만으로 PUT 없음"); assert.ok(!s.fx.calls.some(c => c.init?.method === "POST"));
    assert.match(s.panel().textContent, /저장 결과가 미확정이에요/, "같은 회원·역할에 미확정 이력 복구");
    // 미확정이 남아 있으면 새 편집기 대신 최신 확인 경로를 쓴다. 최신 GET이 버전 증가(v4)를 확인하면 편집기에 최초 초안이 복구된다.
    const latest = result({ sourceVersion: "4", reasonDetail: "다른 창 v4" });
    s.fx.on("GET", GET_URL(), json(200, latest)); await s.press(s.button("최신 기록 확인", s.panel()));
    s.fx.on("GET", GET_URL(), json(200, latest)); await s.press(s.button("사유 보완", s.panel()));
    assert.equal(s.dialog().querySelector("textarea").value, TEXT, "같은 회원·역할 새 GET 뒤 편집기에서 초안 복구");
    assert.equal(putCalls(s.fx).length, 1);
  });
});
