import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, empty, flush, html, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";
import { CLAIM, CLAIMS, CLAIM_DETAIL } from "./insurance-claim-fixtures.mjs";

installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(10); }); };
const counter = () => $(".home-insurance-counts").querySelectorAll("button")[1].querySelector("strong");
const requests = () => fx.calls.filter(call => call.url.startsWith("/api/insurance/claims"));
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, `${text} 버튼`);
  await act(async () => click(button)); await settle();
}
async function mount() {
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle(); await press(".studio-links button", "WON데이 보험");
}
async function history() { await press(".bottom-nav button", "보험금 청구"); await press(".claim-guide-footer button", "청구현황 확인"); }
async function select(id) { await act(async () => click($(`[aria-controls=claim-detail-${id}]`))); await settle(); }
const csrf = () => fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF));
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/farm/auth/me", empty(401)).always("GET", "/api/insurance/auth/me", () => json(200, WORKER))
    .always("GET", "/api/insurance/contracts", () => json(200, []))
    .always("GET", "/api/insurance/platform/link", () => json(200, { linked: false, consentRequired: true, requiredConsentVersion: "farm-platform-v1", consentVersion: null, consentedAt: null }))
    .always("GET", "/api/insurance/claims", () => json(200, []));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("홈 건수와 진행 중 목록은 서버 상태를 사용하고 옛 브라우저 모의 청구를 무시", async () => {
  localStorage.setItem("onday-claims-v3", JSON.stringify([{ id: "CL-DEMO-OLD", status: "심사 중", work: { job: { title: "다른 회원 모의 근무" } } }]));
  fx.always("GET", "/api/insurance/claims", () => json(200, CLAIMS)); await mount();
  assert.match(counter().textContent, /^2건/); assert.match(counter().textContent, /상태 확인 1건/);
  await press(".home-insurance-counts button", "진행 중 청구");
  assert.equal($(".claim-filters button[aria-pressed=true]").textContent, "진행 중");
  assert.ok($(".claim-status-panel .claim-filters"));
  assert.equal(container.querySelectorAll('[aria-label="청구 상태 필터"]').length, 1);
  assert.ok(!$(".insurance-claim-list").textContent.includes("기상 취소 근무는 서버에서 자동 접수 조건을 확인해요."));
  assert.equal(container.querySelectorAll(".claim-record").length, 2); assert.match($(".insurance-claim-list").textContent, /심사 중/);
  assert.ok(!$(".insurance-claim-list").textContent.includes("CL-DEMO-OLD"));
  assert.ok(!$(".insurance-claim-list").textContent.includes("다른 회원 모의 근무"));
  for (const filter of ["지급 완료", "미지급"]) {
    await press(".claim-filters button", filter); assert.equal(container.querySelectorAll(".claim-record").length, 1);
  }
  await press(".claim-filters button", "전체"); assert.equal(container.querySelectorAll(".claim-record").length, 5);
  assert.ok(requests().every(call => call.method === "GET")); assert.ok(!fx.calls.some(call => call.url.endsWith("/csrf")));
});

test("미지급 필터는 관리자 서버의 반려 사유를 상세 클릭 없이 표시", async () => {
  const rejected = { ...CLAIM, status: "REJECTED" };
  fx.always("GET", "/api/insurance/claims", () => json(200, [rejected]));
  fx.on("GET", "/api/insurance/claims/501", json(200, { ...CLAIM_DETAIL, claim: rejected, rejectionReason: "제출한 증빙으로 기상 취소 요건을 확인할 수 없습니다." }));
  await mount(); await history();
  assert.ok(!requests().some(call => call.url === "/api/insurance/claims/501"));
  await press(".claim-filters button", "미지급");
  assert.match($('[aria-label="보상 501 반려 사유"]').textContent, /제출한 증빙으로 기상 취소 요건을 확인할 수 없습니다/);
  assert.equal($(".claim-status-panel h3"), null);
  assert.equal(container.querySelectorAll(".claim-filters button").length, 4);
  await select(501);
  assert.match($('[aria-label="보상 501 상세"]').textContent, /제출한 증빙으로 기상 취소 요건을 확인할 수 없습니다/);
});

test("빈 목록·진행 중 0건·조회 오류를 구분하고 명시적 재조회로 복구", async () => {
  await mount(); assert.equal(counter().textContent, "0건"); await history();
  assert.match($(".insurance-claim-list").textContent, /접수된 청구가 없어요/);
  fx.on("GET", "/api/insurance/claims", empty(500)); await act(async () => click($(".claim-refresh-button"))); await settle();
  assert.ok($(".insurance-claim-list [role=alert]")); assert.ok(!$(".insurance-claim-list").textContent.includes("접수된 청구가 없어요"));
  fx.on("GET", "/api/insurance/claims", json(200, [CLAIM])); await press(".insurance-claim-list button", "보상 목록 다시 조회");
  assert.match($(".insurance-claim-list").textContent, /접수된 보상 1건/);
  await press(".claim-filters button", "지급 완료"); assert.match($(".insurance-claim-list").textContent, /이 상태의 보상 내역이 없어요/);
});

test("상세를 펼칠 때만 조회하고 접수 근거·약정·저장 관측소·GMT+9를 표시", async () => {
  fx.always("GET", "/api/insurance/claims", () => json(200, [CLAIM])); await mount(); await history();
  assert.ok(!requests().some(call => call.url === "/api/insurance/claims/501"));
  fx.on("GET", "/api/insurance/claims/501", json(200, CLAIM_DETAIL)); await select(501);
  const detail = $('[aria-label="보상 501 상세"]'); assert.ok(detail);
  for (const value of ["강풍으로 작업 취소", "경기 가평군 약정 농장", "노지 수확", "가평 관측소", "477802A001", "120,000원", "GMT+9", "1.25km"]) assert.ok(detail.textContent.includes(value), value);
  assert.match(detail.textContent, /위험지수와 지급액.*확인 대기/); assert.ok(!detail.textContent.includes("기준값 60"));
  assert.ok(!detail.textContent.includes("완료금"), "약정 일급을 지급액으로 표시하지 않음");
  await select(501); assert.equal($('[aria-label="보상 501 상세"]'), null);
  fx.on("GET", "/api/insurance/claims/501", json(200, { ...CLAIM_DETAIL, intakeSource: { ...CLAIM_DETAIL.intakeSource, reasonDetail: "갱신된 사유" } }));
  await select(501); assert.match($('[aria-label="보상 501 상세"]').textContent, /갱신된 사유/);
});

test("관측소·과거 작업군·상세 사유가 없으면 확인 대기를 표시하고 값을 추측하지 않음", async () => {
  fx.always("GET", "/api/insurance/claims", () => json(200, [CLAIM])); await mount(); await history();
  fx.on("GET", "/api/insurance/claims/501", json(200, { ...CLAIM_DETAIL, work: { ...CLAIM_DETAIL.work, agreedWorkGroupId: null },
    intakeSource: { ...CLAIM_DETAIL.intakeSource, reasonDetail: null }, weatherStation: null })); await select(501);
  const text = $('[aria-label="보상 501 상세"]').textContent;
  assert.match(text, /관측소 선정 결과 확인 대기/); assert.match(text, /작업군 확인 필요/); assert.match(text, /등록된 상세 사유 없음/);
});

test("선택한 접수와 다른 ID 응답·404를 상세 성공으로 표시하지 않고 재조회 제공", async () => {
  fx.always("GET", "/api/insurance/claims", () => json(200, [CLAIM])); await mount(); await history();
  fx.on("GET", "/api/insurance/claims/501", json(200, { ...CLAIM_DETAIL, claim: { ...CLAIM, id: 999 } })); await select(501);
  assert.ok($(".claim-record-detail [role=alert]")); assert.equal($('[aria-label="보상 501 상세"]'), null);
  fx.on("GET", "/api/insurance/claims/501", empty(404)); await press(".claim-record-detail button", "보상 상세 다시 조회");
  assert.match($(".claim-record-detail [role=alert]").textContent, /접수 건을 찾을 수 없어요/);
  fx.on("GET", "/api/insurance/claims/501", json(200, CLAIM_DETAIL)); await press(".claim-record-detail button", "보상 상세 다시 조회");
  assert.ok($('[aria-label="보상 501 상세"]'));
});

test("홈 조회 중·실패는 0건으로 표시하지 않고 목록에서 재조회 가능", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/claims", reply.promise); await mount();
  assert.match(counter().textContent, /조회 중/); reply.resolve(html(200)); await settle();
  assert.match(counter().textContent, /조회 실패/);
  await press(".home-insurance-counts button", "진행 중 청구");
  assert.match($(".insurance-claim-list").textContent, /접수된 청구가 없어요/);
});

test("목록 시간 초과·HTML 응답도 오류로 표시하고 자동 재시도하지 않음", async () => {
  await mount(); const pending = deferred(); fx.always("GET", "/api/insurance/claims", () => pending.promise); await history();
  assert.match($(".insurance-claim-list [role=status]").textContent, /불러오는 중/);
  const before = requests().length; await act(async () => timers.fire(15000)); await settle();
  assert.ok($(".insurance-claim-list [role=alert]")); assert.equal(requests().length, before);
  fx.on("GET", "/api/insurance/claims", html(200)); await press(".insurance-claim-list button", "보상 목록 다시 조회");
  assert.ok($(".insurance-claim-list [role=alert]"));
});

test("조회 세션 만료 시 로그인 확인으로 이동하고 다른 회원의 보상 결과를 재사용하지 않음", async () => {
  await mount(); fx.always("GET", "/api/insurance/claims", () => empty(401)); await history();
  // 청구 API의 401이 확인되면 앱 인증도 즉시 해제하며 재확인 클릭을 기다리지 않는다.
  assert.ok($(".insurance-server-login")); assert.equal($(".insurance-claim-list"), null);
  fx.always("GET", "/api/insurance/claims", () => json(200, []));
  csrf().on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, id: 9091 }));
  setInput($('.insurance-server-login [name=loginId]'), "other-worker"); setInput($('.insurance-server-login [name=password]'), "sample-password");
  await act(async () => $(".insurance-server-login form").requestSubmit()); await settle();
  assert.ok($(".insurance-home")); await history();
  assert.match($(".insurance-claim-list").textContent, /접수된 청구가 없어요/);
});

test("상세 A 요청 도중 B를 선택하면 A를 취소하고 늦은 A 응답은 표시하지 않음", async () => {
  fx.always("GET", "/api/insurance/claims", () => json(200, CLAIMS.slice(0, 2))); await mount(); await history();
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/claims/501", reply.promise); await select(501);
  const second = { ...CLAIM_DETAIL, claim: CLAIMS[1], work: { ...CLAIM_DETAIL.work, assignmentId: 7002 },
    intakeSource: { ...CLAIM_DETAIL.intakeSource, reasonDetail: "두 번째 접수 사유" }, weatherStation: null };
  fx.on("GET", "/api/insurance/claims/502", json(200, second)); await select(502);
  reply.resolve(json(200, CLAIM_DETAIL)); await settle();
  assert.ok($('[aria-label="보상 502 상세"]')); assert.match($('[aria-label="보상 502 상세"]').textContent, /두 번째 접수 사유/);
  assert.equal($('[aria-label="보상 501 상세"]'), null); assert.equal(requests().find(call => call.url.endsWith("/501")).signal.aborted, true);
});

test("다른 앱에 갔다가 홈으로 돌아오면 옛 결과 대신 조회 중부터 표시하고 늦은 응답을 폐기", async () => {
  fx.always("GET", "/api/insurance/claims", () => json(200, [CLAIM])); await mount(); assert.equal(counter().textContent, "1건");
  await press(".studio-links button", agriworkName);
  const reply = deferred(); fx.on("GET", "/api/insurance/claims", reply.promise);
  await press(".studio-links button", "WON데이 보험"); assert.match(counter().textContent, /조회 중/);
  reply.resolve(json(200, [])); await settle(); assert.equal(counter().textContent, "0건");
});

test("다른 앱의 입력 중 늦은 상세 응답은 화면과 입력을 변경하지 않음", async () => {
  fx.always("GET", "/api/insurance/claims", () => json(200, [CLAIM])); await mount(); await history();
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/claims/501", reply.promise); await select(501);
  await press(".studio-links button", agriworkName); const field = $('[name=loginId]'); setInput(field, "작성 중인 농업 아이디");
  reply.resolve(json(200, CLAIM_DETAIL)); await settle(); assert.ok($(".farm-ui")); assert.equal(field.value, "작성 중인 농업 아이디");
  assert.equal(requests().find(call => call.url.endsWith("/501")).signal.aborted, true);
});

test("로그아웃·다른 회원 로그인 뒤 옛 목록·홈 건수·지연 응답을 재사용하지 않음", async () => {
  fx.always("GET", "/api/insurance/claims", () => json(200, [CLAIM])); await mount(); assert.equal(counter().textContent, "1건");
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/claims", reply.promise); await history();
  await press(".bottom-nav button", "MY"); csrf().on("POST", "/api/insurance/auth/logout", empty(204)); await press("button", "보험 앱 로그아웃");
  fx.always("GET", "/api/insurance/claims", () => json(200, []));
  csrf().on("POST", "/api/insurance/auth/login", empty(204)).on("GET", "/api/insurance/auth/me", json(200, { ...WORKER, id: 9091 }));
  setInput($('.insurance-server-login [name=loginId]'), "other-worker"); setInput($('.insurance-server-login [name=password]'), "sample-password");
  await act(async () => $(".insurance-server-login form").requestSubmit()); await settle();
  await press(".bottom-nav button", "홈"); reply.resolve(json(200, [CLAIM])); await settle(); assert.equal(counter().textContent, "0건");
  await history(); assert.match($(".insurance-claim-list").textContent, /접수된 청구가 없어요/);
});

for (const member of [null, { ...WORKER, role: "ADMIN" }]) {
  test(`${member ? "관리자" : "미로그인"}는 고객 보상 API를 호출하지 않음`, async () => {
    fx.always("GET", "/api/insurance/auth/me", member ? () => json(200, member) : empty(401)); await mount(); await history();
    assert.equal(requests().length, 0); assert.equal($(".insurance-claim-list"), null);
  });
}

test("청구 안내는 자동 접수 일정·범위를 표시하며 준비 중인 수동 접수에서 모의 기록을 생성하지 않음", async () => {
  await mount(); await press(".bottom-nav button", "보험금 청구");
  assert.match($(".claim-guide").textContent, /근무 전날 00:00/); assert.match($(".claim-guide").textContent, /18시/);
  await press(".claim-guide-footer button", "보험금 청구");
  const dialog = $('[role=dialog][aria-label="수동 접수"]'); assert.ok(dialog); assert.match(dialog.textContent, /직접 접수 기능은 준비 중/);
  assert.equal(dialog.querySelector("form"), null); await press("[role=dialog] button", "접수된 보상 내역 확인");
  assert.match($(".insurance-claim-list").textContent, /접수된 청구가 없어요/);
  assert.equal(localStorage.getItem("onday-claims-v3"), null); assert.ok(requests().every(call => call.method === "GET"));
});
