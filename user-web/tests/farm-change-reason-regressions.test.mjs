// CHANGE-04 D-1·D-2·D-3 일반 회귀 테스트. 기존 재현 테스트 4개의 정상 동작 단언을 유지한다.
// 일반 API·훅·화면·App 검증과 함께 실행할 대상이며, 이번 수정에서는 실행하지 않았다.
// App.tsx 전체를 jsdom에서 렌더링하고 모든 fetch는 모의한다. 실제 브라우저·서버 결과가 아니다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, deferred, empty, installDom, json, setInput, viteServer } from "./farm-login-support.mjs";
import { GET_URL, PUT_URL, body, bodyOf, flow, putCalls, result, saved } from "./farm-change-reason-support.mjs";
import { EMP_DETAIL_URL, HISTORY_DETAIL, setupApp, workerDetail } from "./farm-change-reason-app-support.mjs";
import { employerDetail } from "./farm-change-reason-app-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const s = setupApp(React, createRoot, App, agriworkName);
const TEXT = "결함 재현 설명";
const b = () => body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: TEXT });

beforeEach(() => { s.install(); s.fx.always("GET", EMP_DETAIL_URL, () => json(200, employerDetail())); });
afterEach(async () => { await s.cleanup(); });
async function ready() { s.fx.on("GET", GET_URL(), json(200, result())); await s.toApplicant(); assert.ok(s.panel().textContent.includes("현재 저장된 변경 기록")); }
async function edit() {
  s.fx.on("GET", GET_URL(), json(200, result())); await s.press(s.button("사유 보완", s.panel()));
  await act(async () => { setInput(s.dialog().querySelector("textarea"), TEXT); }); await s.settle(2);
}

describe("D-1 회귀: 같은 고용주의 PUT 403에서 상세와 입력 유지", () => {
  // SecurityConfig: CSRF 거절은 본문 없는 기본 403, 역할 거절은 JSON 403(EMPLOYER_ROLE_REQUIRED). 같은 고용주 세션은 유지된다.
  test("본문 없는 PUT 403 + /me 같은 고용주 → /me로 확인하고, 지원자 상세·패널은 유지하며 다시 저장할 수 있어야 함", async () => {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), empty(403)); await s.press(s.button("사유 보완 저장", s.dialog()));
    const f = flow(s.fx); const afterPut = f.slice(f.lastIndexOf("PUT reason") + 1);
    assert.ok(afterPut.includes("me"), "PUT 403 뒤 /me로 같은 회원 여부 확인: " + afterPut.join(","));
    assert.ok(s.$(".farm-applicant-detail"), "같은 고용주 세션에서 지원자 상세가 닫히지 않아야 함: " + s.text().slice(0, 200));
    assert.ok(s.panel()?.textContent.includes("현재 저장된 변경 기록"), "패널 유지");
    assert.ok(s.dialog(), "입력창 유지");
    assert.equal(s.dialog().querySelector("textarea").value, TEXT, "작성 내용 유지");
    assert.equal(putCalls(s.fx).length, 1, "자동 재전송 없음");
    s.fx.on("GET", GET_URL(), json(200, result()));
    await s.press(s.button("최신 기록과 비교", s.dialog()));
    s.fx.on("PUT", PUT_URL(), json(200, saved(b())));
    await s.press(s.button("사유 보완 저장", s.dialog()));
    assert.equal(putCalls(s.fx).length, 2); assert.match(s.panel().textContent, /사유를 보완했어요|이 화면에서 마지막으로 저장한 결과/);
  });
});

describe("D-2 회귀: 같은 상세 재조회가 재확인 PUT을 중단하지 않음", () => {
  for (const order of ["상세 먼저 완료", "PUT 먼저 완료"]) test(order + ": 미확정 재확인 PUT 진행 중 '상세 새로 조회' → PUT 결과가 확정 반영되어야 함", async () => {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), json(500, {})); await s.press(s.button("사유 보완 저장", s.dialog()));
    await s.press(s.button("돌아가기", s.dialog()));
    assert.match(s.panel().textContent, /저장 결과가 미확정이에요/);
    const putReply = deferred(), detailReply = deferred();
    s.fx.on("PUT", PUT_URL(), putReply.promise);
    await s.press(s.button("같은 요청으로 저장 결과 확인", s.panel()));
    assert.equal(putCalls(s.fx).length, 2); assert.deepEqual(bodyOf(putCalls(s.fx)[1]), bodyOf(putCalls(s.fx)[0]));
    s.fx.on("GET", EMP_DETAIL_URL, detailReply.promise);
    await s.press(s.button("상세 새로 조회"));
    const aborted = putCalls(s.fx)[1].init.signal.aborted;
    if (order === "상세 먼저 완료") { detailReply.resolve(json(200, employerDetail())); await s.settle(); putReply.resolve(json(200, saved(b()))); }
    else { putReply.resolve(json(200, saved(b()))); await s.settle(); detailReply.resolve(json(200, employerDetail())); }
    await s.settle(30);
    assert.equal(aborted, false, "상세 로딩 전환으로 진행 중 PUT 신호가 중단되면 안 됨");
    assert.ok(!/저장 결과가 미확정이에요/.test(s.panel().textContent), "재확인 PUT 200으로 미확정 해제: " + s.panel().textContent.slice(0, 200));
    assert.match(s.panel().textContent, /사유를 보완했어요|이 화면에서 마지막으로 저장한 결과/);
  });
});

describe("D-3 회귀: 같은 회원 ID의 역할 변경 시 이전 권한의 저장 결과 숨김", () => {
  test("고용주로 저장 성공 → 같은 ID가 근로자로 확인 → 근로자 상세에 '이 화면에서 마지막으로 저장한 결과'가 보이면 안 됨", async () => {
    await ready(); await edit();
    s.fx.on("PUT", PUT_URL(), json(200, saved(b())));
    await s.press(s.button("사유 보완 저장", s.dialog()));
    assert.ok(s.panel().textContent.includes(TEXT));
    s.fx.on("GET", EMP_DETAIL_URL, json(401, {})); await s.press(s.button("상세 새로 조회"));
    s.member = { ...EMPLOYER, role: "WORKER", nationalityType: "DOMESTIC" };
    await s.press(s.button("로그인 상태 확인"));
    s.fx.always("GET", HISTORY_DETAIL(1), () => json(200, workerDetail()));
    s.fx.on("GET", GET_URL(), json(200, result()));
    await s.nav("내 근무");
    await s.press(s.$(".farm-server-application-card .farm-work-summary"));
    const text = s.panel()?.textContent ?? "";
    assert.ok(!text.includes("이 화면에서 마지막으로 저장한 결과"), "권한 변경 뒤 이전 고용주 저장 결과 미노출");
    assert.ok(!text.includes(TEXT), "이전 고용주가 저장한 설명 미노출");
  });
});
