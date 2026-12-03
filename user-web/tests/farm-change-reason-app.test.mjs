// CHANGE-04 App 연결 단위 테스트(검증자 작성, 2026-12-02): 고용주 지원자 상세·근로자 내 지원 상세의 변경 결과 패널.
// App.tsx 전체를 jsdom에서 렌더링하고 모든 fetch는 모의한다. 실제 브라우저·서버·DB 결과가 아니다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, deferred, installDom, json, lateIgnoringAbort, setInput, viteServer } from "./farm-login-support.mjs";
import { ASSIGNMENT, GET_URL, PUT_URL, body, bodyOf, flow, getCalls, putCalls, result, saved } from "./farm-change-reason-support.mjs";
import { EMP_DETAIL_URL, HISTORY_DETAIL, OTHER, WORKER, employerDetail, setupApp, workerDetail } from "./farm-change-reason-app-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const s = setupApp(React, createRoot, App, agriworkName);
const SAVED_TEXT = "검증자 보완 설명";
const savedBody = () => body({ reasonCode: "WEATHER", weatherReasonCode: "RAIN", reasonDetail: SAVED_TEXT });
const detailCalls = () => s.fx.calls.filter(c => c.url === EMP_DETAIL_URL).length;

beforeEach(() => { s.install(); s.fx.always("GET", EMP_DETAIL_URL, () => json(200, employerDetail())); });
afterEach(async () => {
  await s.cleanup();
  assert.deepEqual(s.fx.unexpected.filter(u => u.includes("/work-assignments/") || u.includes("/api/farm/auth/") || u.includes("/applications")), [], "관련 경로 모두 모의");
  for (const store of [localStorage, sessionStorage]) for (let i = 0; i < store.length; i++) assert.ok(!(store.getItem(store.key(i)) ?? "").includes(SAVED_TEXT), "저장소에 본문 없음");
});
async function openEditor(r = result()) { s.fx.on("GET", GET_URL(), json(200, r)); await s.press(s.button("사유 보완", s.panel())); assert.ok(s.dialog(), "입력창"); }
async function typeDetail(v) { await act(async () => { setInput(s.dialog().querySelector("textarea"), v); }); await s.settle(2); }
async function employerReady() { s.fx.on("GET", GET_URL(), json(200, result())); await s.toApplicant(); assert.ok(s.panel()?.textContent.includes("현재 저장된 변경 기록"), "패널: " + s.text().slice(0, 300)); }
async function saveOnce() {
  await openEditor(); await typeDetail(SAVED_TEXT);
  s.fx.on("PUT", PUT_URL(), json(200, saved(savedBody())));
  s.fx.always("GET", GET_URL(), () => json(200, saved(savedBody())));
  await s.press(s.button("사유 보완 저장", s.dialog()));
}

describe("고용주 지원자 상세 연결", () => {
  test("확정 근무 변경 기록이 있으면 패널 표시(전용 GET), 사유 보완 가능, 조회만으로 CSRF·PUT 없음", async () => {
    await employerReady();
    const f = flow(s.fx), at = f.indexOf("GET change");
    assert.deepEqual([f[at - 1], f[at], f[at + 1]], ["me", "GET change", "me"], "GET 전후 /me 확인");
    assert.ok(s.button("사유 보완", s.panel()));
    assert.ok(!s.fx.calls.some(c => c.url.endsWith("/csrf")));
  });
  test("저장 성공 → 지원자 상세·목록 재조회, 같은 패널의 결과·안내 유지, 호출 버튼 포커스 복원", async () => {
    await employerReady(); const before = detailCalls(), original = s.panel(), trigger = s.button("사유 보완", s.panel());
    await saveOnce();
    assert.ok(detailCalls() > before, "상세 재조회");
    process.stdout.write("CR-OBSERVE app after-save-refetch panel=" + JSON.stringify(s.panel().textContent.slice(0, 400)) + String.fromCharCode(10));
    assert.ok(s.panel().textContent.includes("현재 저장된 변경 기록 · 버전 4"));
    assert.ok(s.panel() === original, "상세 갱신 중에도 같은 패널 유지");
    assert.match(s.panel().textContent, /사유를 보완했어요/, "성공 안내 유지");
    assert.ok(document.activeElement === trigger, "재조회 완료 뒤 호출 버튼 포커스: " + document.activeElement?.outerHTML?.slice(0, 80));
    assert.equal(putCalls(s.fx).length, 1);
    // 패널 재마운트 대신 사용자의 명시적 최신 조회로 별도 성공 이력 보존을 검증한다.
    await s.press(s.button("최신 기록 확인", s.panel()));
    assert.ok(s.panel().textContent.includes("이 화면에서 마지막으로 저장한 결과 · 버전 4"), "최신 조회 뒤에도 마지막 API 성공 결과를 별도 표시");
  });
  test("저장 성공 뒤 상세 재조회 500 → 다시 조회 성공 시 마지막 성공 결과 유지(새 PUT 없음)", async () => {
    await employerReady(); await openEditor(); await typeDetail(SAVED_TEXT);
    s.fx.on("GET", EMP_DETAIL_URL, json(500, {}));
    s.fx.on("PUT", PUT_URL(), json(200, saved(savedBody())));
    await s.press(s.button("사유 보완 저장", s.dialog()));
    assert.ok(s.button("다시 조회"), "상세 재조회 실패 안내");
    s.fx.on("GET", GET_URL(), json(200, result({ sourceVersion: "5", reasonDetail: "다른 창 수정" })));
    await s.press(s.button("다시 조회"));
    await s.press(s.button("최신 기록 확인", s.panel()));
    assert.ok(s.panel().textContent.includes("이 화면에서 마지막으로 저장한 결과 · 버전 4"));
    assert.ok(s.panel().textContent.includes(SAVED_TEXT)); assert.ok(s.panel().textContent.includes("현재 저장된 변경 기록 · 버전 5"));
    assert.equal(putCalls(s.fx).length, 1);
  });
  test("저장 성공 뒤 상세 재조회가 늦을 때 사용자가 다른 버튼으로 옮긴 포커스는 빼앗지 않음", async () => {
    await employerReady(); await openEditor(); await typeDetail(SAVED_TEXT);
    const detailReply = deferred(); s.fx.on("GET", EMP_DETAIL_URL, detailReply.promise);
    s.fx.on("PUT", PUT_URL(), json(200, saved(savedBody())));
    s.fx.always("GET", GET_URL(), () => json(200, saved(savedBody())));
    await s.press(s.button("사유 보완 저장", s.dialog()));
    const elsewhere = s.button("지원자 목록으로"); await act(async () => { elsewhere.focus(); });
    detailReply.resolve(json(200, employerDetail())); await s.settle(30);
    assert.ok(s.panel().textContent.includes("버전 4"));
    assert.ok(document.activeElement === elsewhere, "사용자 포커스 유지");
  });
  test("PUT 전송 중 지원자 목록으로 이탈 → 진행 요청 중단·미확정, 늦은 응답 무시, 다시 들어오면 GET으로만 확인", async () => {
    await employerReady(); await openEditor(); await typeDetail(SAVED_TEXT);
    const late = lateIgnoringAbort(); s.fx.on("PUT", PUT_URL(), late.promise);
    await s.press(s.button("사유 보완 저장", s.dialog()));
    assert.equal(putCalls(s.fx).length, 1);
    await s.press(s.button("지원자 목록으로"));
    late.resolve(json(200, saved(savedBody()))); await s.settle();
    s.fx.on("GET", GET_URL(), json(200, result()));
    await s.press([...s.container.querySelectorAll(".farm-management-applicant")].find(b => b.textContent.includes("가상 지원자 1")));
    assert.match(s.panel().textContent, /저장 결과가 미확정이에요/);
    assert.ok(!s.panel().textContent.includes("사유를 보완했어요")); assert.equal(putCalls(s.fx).length, 1, "복귀만으로 PUT 없음");
  });
  test("PUT 401 → 지원자 화면 숨김, '로그인 상태 확인'이 다른 고용주면 이전 기록·입력 미노출", async () => {
    await employerReady(); await openEditor(); await typeDetail(SAVED_TEXT);
    s.fx.on("PUT", PUT_URL(), json(401, {})); await s.press(s.button("사유 보완 저장", s.dialog()));
    assert.ok(!s.text().includes("비로 작업 불가") && !s.text().includes(SAVED_TEXT), "숨김");
    s.member = OTHER; await s.press(s.button("로그인 상태 확인"));
    assert.ok(!s.text().includes("비로 작업 불가") && !s.text().includes(SAVED_TEXT), "다른 회원에게 미노출");
    assert.equal(s.panel(), null); assert.equal(putCalls(s.fx).length, 1);
  });
  test("성공 뒤 로그아웃(401)·같은 회원 재확인: 새 GET이 끝나기 전에는 이전 결과를 표시하지 않음", async () => {
    await employerReady(); await saveOnce();
    s.fx.on("GET", EMP_DETAIL_URL, json(401, {})); await s.press(s.button("상세 새로 조회"));
    assert.ok(!s.text().includes(SAVED_TEXT));
    await s.press(s.button("로그인 상태 확인"));
    const reply = deferred(); s.fx.on("GET", GET_URL(), reply.promise);
    if (!s.$(".farm-applicant-detail")) await s.toApplicant(false);
    assert.ok(!s.text().includes(SAVED_TEXT), "새 GET 전 이전 결과 미표시");
    reply.resolve(json(200, saved(savedBody()))); await s.settle();
    assert.ok(s.panel().textContent.includes(SAVED_TEXT), "같은 회원 새 GET 뒤 표시");
  });
  test("blur → 패널 기록·입력창 숨김, focus → GET만(PUT 0)", async () => {
    await employerReady(); await openEditor(); await typeDetail(SAVED_TEXT);
    await s.windowEvent("blur");
    assert.equal(s.dialog(), null); assert.ok(!s.text().includes(SAVED_TEXT)); assert.ok(!s.panel()?.textContent.includes("비로 작업 불가"));
    s.fx.on("GET", GET_URL(), json(200, result())); await s.windowEvent("focus");
    assert.equal(putCalls(s.fx).length, 0);
  });
  test("pagehide 뒤 pageshow 복귀: 지원자 상세·변경 기록 GET만, PUT 없음", async () => {
    await employerReady(); await openEditor(); await typeDetail(SAVED_TEXT);
    const e = new window.Event("pagehide"); Object.defineProperty(e, "persisted", { value: true });
    await act(async () => { window.dispatchEvent(e); }); await s.settle();
    assert.ok(!s.text().includes("비로 작업 불가"));
    s.fx.on("GET", GET_URL(), json(200, result()));
    const p = new window.Event("pageshow"); Object.defineProperty(p, "persisted", { value: true });
    await act(async () => { window.dispatchEvent(p); }); await s.settle(30);
    assert.equal(putCalls(s.fx).length, 0);
  });
});

describe("근로자 내 지원 상세 연결", () => {
  beforeEach(() => { s.fx.always("GET", HISTORY_DETAIL(1), () => json(200, workerDetail())); });
  test("근로자: 패널 조회만(사유 보완·재확인 버튼 없음), 역할 WORKER로 /me 확인, CSRF·PUT 없음, 기존 고정 기록 영역 대체", async () => {
    s.member = WORKER; s.fx.on("GET", GET_URL(), json(200, result()));
    await s.toWorkerDetail();
    assert.ok(s.panel().textContent.includes("현재 저장된 변경 기록 · 버전 3"));
    assert.equal(s.button("사유 보완", s.panel()), undefined);
    assert.equal(getCalls(s.fx).length, 1); assert.equal(putCalls(s.fx).length, 0);
    assert.ok(!s.fx.calls.some(c => c.url.endsWith("/csrf")));
    assert.equal([...s.container.querySelectorAll("h3")].filter(x => x.textContent === "근무 취소 기록").length, 0, "기존 기록 영역 중복 없음");
  });
  test("근로자 GET 401 → 세션 차단 안내, 다른 회원 확인 뒤 이전 기록 미노출", async () => {
    s.member = WORKER; s.fx.on("GET", GET_URL(), json(200, result()));
    await s.toWorkerDetail();
    s.fx.on("GET", GET_URL(), json(401, {})); await s.press(s.button("최신 기록 확인", s.panel()));
    assert.ok(!s.panel()?.textContent.includes("비로 작업 불가"));
    s.member = { ...WORKER, id: 1009, name: "다른 가상 근로자" };
    const check = s.button("로그인 상태 확인"); if (check) await s.press(check);
    assert.ok(!s.text().includes("비로 작업 불가"));
  });
});
