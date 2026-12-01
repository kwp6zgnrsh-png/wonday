import assert from "node:assert/strict";
import { after, afterEach, beforeEach, test } from "node:test";
import { byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, stalledJson, viteServer } from "./support.mjs";
import { ADMIN, CLAIM, DETAIL, HISTORY, page } from "./fixtures.mjs";

installDom(); const React = await import("react"); const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React; const vite = await viteServer(); after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/App.tsx");
let fx, timers, root, container;
const $ = selector => container.querySelector(selector);
const settle = async () => { await act(async () => { await flush(); }); };
const dataCalls = () => fx.calls.filter(call => call.url.startsWith("/api/insurance/admin/claims"));
async function press(selector, text) {
  const button = byText(container, selector, text); assert.ok(button, `${text} 버튼`);
  await act(async () => { const previous = location.hash; click(button); if (location.hash !== previous) window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle();
}
async function go(hash) { await act(async () => { location.hash = hash; window.dispatchEvent(new HashChangeEvent("hashchange")); }); await settle(); }
async function mount(hash = "") {
  history.replaceState(null, "", "/" + hash);
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
  await act(async () => root.render(h(App))); await settle();
}
async function applyFilters(status = "", member = "", limit = "20") {
  const form = $('[aria-label="접수 조회 조건"]');
  setInput(form.querySelector('[name=status]'), status); setInput(form.querySelector('[name=memberId]'), member); setInput(form.querySelector('[name=limit]'), limit);
  await act(async () => form.requestSubmit()); await settle();
}
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); timers = installTimers();
  fx.always("GET", "/api/insurance/auth/me", () => json(200, ADMIN))
    .always("GET", "/api/insurance/admin/claims?limit=20", () => json(200, page([CLAIM])))
    .always("GET", "/api/insurance/admin/claims/101", () => json(200, DETAIL))
    .always("GET", "/api/insurance/admin/claims/101/history?limit=20", () => json(200, page([HISTORY])));
});
afterEach(async () => { if (root) { await act(async () => root.unmount()); root = null; container.remove(); } timers.restore(); });

test("첫 진입은 로그인 화면 없이 기존 관리자 세션을 확인하고 실제 접수 목록 조회", async () => {
  await mount(); assert.match($(".admin-claim-results").textContent, /테스트 근로자/);
  assert.equal(fx.calls[0].url, "/api/insurance/auth/me"); assert.equal(dataCalls().length, 1);
  assert.equal($('[name=password]'), null); assert.equal($(".entry-screen"), null); assert.equal($(".preview-options"), null);
  assert.ok(!$("#main-content").textContent.includes("시연 기준")); assert.ok(!$(".admin-claim-results").textContent.includes("김하루"));
  assert.ok(fx.calls.every(call => call.method === "GET"));
});

test("관리자 접근 확인 중에는 접수 API를 호출하지 않음", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/auth/me", reply.promise); await mount();
  assert.match($("#main-content").textContent, /접근 상태를 확인/); assert.equal(dataCalls().length, 0);
  reply.resolve(json(200, ADMIN)); await settle(); assert.ok($(".admin-claim-results"));
});

for (const [response, text] of [[empty(401), "관리자 자동 접속을 확인하지 못"], [empty(403), "권한이 없어요"], [json(200, { ...ADMIN, role: "WORKER" }), "권한이 없어요"]]) {
  test(`${text}: 권한 없는 상태에서 로그인 폼·예시 접수를 표시하거나 자동 로그인하지 않음`, async () => {
    fx.on("GET", "/api/insurance/auth/me", response); await mount();
    assert.match($(".admin-access-error").textContent, new RegExp(text)); assert.equal(dataCalls().length, 0);
    assert.equal($('[name=password]'), null); assert.ok(!$("#main-content").textContent.includes("테스트 근로자"));
    await press(".admin-access-error button", "접근 상태 다시 확인"); assert.ok($(".admin-claim-results"));
  });
}

test("상태·회원·표시 개수는 서버 필터로 전달하고 잘못된 숫자는 호출 전에 거부", async () => {
  await mount(); fx.on("GET", "/api/insurance/admin/claims?limit=50&status=REVIEWING&memberId=3", json(200, page([CLAIM])));
  await applyFilters("REVIEWING", "3", "50"); assert.equal(dataCalls().at(-1).url, "/api/insurance/admin/claims?limit=50&status=REVIEWING&memberId=3");
  const count = dataCalls().length; await applyFilters("REVIEWING", "not-a-number");
  assert.ok($('[aria-label="접수 조회 조건"] [role=alert]')); assert.equal(dataCalls().length, count);
});

test("페이지 실패는 기존 행과 커서를 유지하고 같은 필터·커서로 재조회", async () => {
  fx.on("GET", "/api/insurance/admin/claims?limit=20", json(200, page([CLAIM], true))); await mount();
  fx.on("GET", "/api/insurance/admin/claims?limit=20&beforeId=101", empty(500)); await press("button", "접수 더 불러오기");
  assert.ok($(".admin-claim-results [role=alert]")); assert.equal(container.querySelectorAll(".admin-claim-results tbody tr").length, 1);
  fx.on("GET", "/api/insurance/admin/claims?limit=20&beforeId=101", json(200, page([{ ...CLAIM, id: 100 }])));
  await press("button", "접수 다음 페이지 다시 조회"); assert.equal(container.querySelectorAll(".admin-claim-results tbody tr").length, 2);
  assert.equal(dataCalls().at(-1).url, dataCalls().at(-2).url);
});

test("더보기 중 중복 클릭은 한 번만 전송하고 필터 변경은 옛 요청을 폐기", async () => {
  fx.on("GET", "/api/insurance/admin/claims?limit=20", json(200, page([CLAIM], true))); await mount();
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/admin/claims?limit=20&beforeId=101", reply.promise);
  const button = byText(container, "button", "접수 더 불러오기"); await act(async () => { click(button); click(button); }); await settle();
  assert.equal(dataCalls().filter(call => call.url.includes("beforeId")).length, 1);
  fx.on("GET", "/api/insurance/admin/claims?limit=20&memberId=4", json(200, page([{ ...CLAIM, id: 500, memberId: 4, memberName: "새 조회 고객" }])));
  await applyFilters("", "4"); reply.resolve(json(200, page([{ ...CLAIM, id: 100 }]))); await settle();
  assert.match($(".admin-claim-results").textContent, /새 조회 고객/); assert.ok(!$(".admin-claim-results").textContent.includes("접수 #100"));
  assert.equal(dataCalls().find(call => call.url.includes("beforeId")).signal.aborted, true);
});

test("상세에서 고객·계약·근무·취소·관측소와 처리 이력을 표시하고 저장 작업을 제공하지 않음", async () => {
  await mount(); await press(".admin-claim-results button", "접수 #101");
  const main = $("#main-content");
  for (const value of ["테스트 근로자", "기상 보장 보험", "경기 가평군 약정 농장", "노지 수확", "강풍으로 작업 취소", "가평 관측소", "1.25km", "GMT+9", "자동 접수", "이력 #201"]) assert.ok(main.textContent.includes(value), value);
  assert.equal(main.querySelector("script"), null); assert.ok(main.textContent.includes(DETAIL.contract.termsText));
  assert.equal(byText(main, "button", "승인 검토"), undefined); assert.equal(byText(main, "button", "반려"), undefined); assert.equal(byText(main, "button", "모의 지급"), undefined);
  assert.ok(fx.calls.every(call => call.method === "GET"));
  await press("button", "목록으로"); assert.ok($(".admin-claim-results"));
});

test("상세 근거 오류가 있어도 처리 이력은 별도로 조회·재조회", async () => {
  fx.on("GET", "/api/insurance/admin/claims/101", json(500, { code: "CLAIM_DATA_INVALID", message: "private-payload" }));
  await mount("#claims/101"); assert.match($(".admin-claim-evidence").textContent, /저장된 상세 근거/);
  assert.match($(".admin-claim-history").textContent, /기상 사유 취소 자동 접수/); assert.ok(!$("#main-content").textContent.includes("private-payload"));
  await press(".admin-claim-evidence button", "다시 조회"); assert.match($(".admin-claim-evidence").textContent, /약정 농장/);
});

test("처리 이력 오류와 빈 목록은 상세를 숨기지 않고 이력을 생성하지 않음", async () => {
  fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20", empty(500)); await mount("#claims/101");
  assert.ok($(".admin-claim-history [role=alert]")); assert.match($(".admin-claim-evidence").textContent, /약정 농장/);
  fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20", json(200, page([]))); await press(".admin-claim-history button", "다시 조회");
  assert.match($(".admin-claim-history").textContent, /저장된 처리 이력이 없어요/); assert.ok(fx.calls.every(call => call.method === "GET"));
});

test("이력 더보기는 접수별 커서를 사용하고 다음 페이지 실패 후 같은 위치에서 복구", async () => {
  fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20", json(200, page([HISTORY], true))); await mount("#claims/101");
  fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20&beforeId=201", empty(500)); await press("button", "이력 더 불러오기");
  assert.equal(container.querySelectorAll(".timeline li").length, 1);
  fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20&beforeId=201", json(200, page([{ ...HISTORY, id: 200, actorId: 9 }])));
  await press("button", "이력 다음 페이지 다시 조회"); assert.equal(container.querySelectorAll(".timeline li").length, 2);
  assert.match($(".admin-claim-history").textContent, /회원 #9/);
});

test("미선정 관측소와 과거 좌표·작업군·기상 사유 누락은 미확보로 표시", async () => {
  fx.on("GET", "/api/insurance/admin/claims/101", json(200, { ...DETAIL,
    work: { ...DETAIL.work, agreedLatitude: null, agreedLongitude: null, agreedWorkGroupId: null },
    intakeSource: { ...DETAIL.intakeSource, weatherReasonCode: null }, weatherStation: null }));
  await mount("#claims/101"); assert.match($(".admin-claim-evidence").textContent, /선정된 관측소가 없어요/);
  assert.match($(".admin-claim-evidence").textContent, /미확보/); assert.ok(!$(".admin-claim-evidence").textContent.includes("가평 관측소"));
});

test("접수 A의 늦은 상세·이력 응답은 접수 B를 덮어쓰지 않음", async () => {
  const detailReply = deferred(), historyReply = deferred(); detailReply.promise.ignoreAbort = true; historyReply.promise.ignoreAbort = true;
  fx.on("GET", "/api/insurance/admin/claims/101", detailReply.promise).on("GET", "/api/insurance/admin/claims/101/history?limit=20", historyReply.promise);
  await mount("#claims/101");
  const second = { ...DETAIL, claim: { ...CLAIM, id: 102, memberName: "두 번째 접수 고객" }, weatherStation: null };
  fx.on("GET", "/api/insurance/admin/claims/102", json(200, second)).on("GET", "/api/insurance/admin/claims/102/history?limit=20", json(200, page([])));
  await go("#claims/102"); detailReply.resolve(json(200, DETAIL)); historyReply.resolve(json(200, page([HISTORY]))); await settle();
  assert.match($(".admin-claim-evidence").textContent, /두 번째 접수 고객/); assert.ok(!$(".admin-claim-history").textContent.includes("이력 #201"));
  assert.ok(dataCalls().filter(call => call.url.includes("/101")).every(call => call.signal.aborted));
});

test("조회 도중 관리자 권한 오류가 나면 이미 표시한 상세도 지우고 접근 재확인", async () => {
  const reply = deferred(); fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20", reply.promise); await mount("#claims/101");
  assert.match($(".admin-claim-evidence").textContent, /테스트 근로자/); reply.resolve(empty(403)); await settle();
  assert.ok($(".admin-access-error")); assert.equal($(".admin-claim-evidence"), null); assert.ok(!$("#main-content").textContent.includes("테스트 근로자"));
  await press("button", "접근 상태 다시 확인"); assert.ok($(".admin-claim-evidence"));
});

test("상세가 404이거나 접수 번호가 잘못되어도 예시 자료로 대체하지 않음", async () => {
  fx.on("GET", "/api/insurance/admin/claims/101", json(404, { code: "CLAIM_NOT_FOUND" })); await mount("#claims/101");
  assert.match($(".admin-claim-evidence").textContent, /접수 건을 찾을 수 없어요/);
  for (const hash of ["#claims/01", "#claims/abc", "#claims/101/extra", "#claims/9223372036854775808"]) {
    const count = dataCalls().length; await go(hash); assert.match($("#main-content").textContent, /접수 번호를 확인/); assert.equal(dataCalls().length, count);
  }
});

test("목록 빈 결과·장애·시간 초과를 구분하고 자동 재시도하지 않음", async () => {
  fx.on("GET", "/api/insurance/admin/claims?limit=20", json(200, page([]))); await mount(); assert.match($("#main-content").textContent, /조건에 맞는 접수가 없어요/);
  const reply = deferred(); fx.on("GET", "/api/insurance/admin/claims?limit=20", reply.promise); await press("button", "목록 새로고침");
  assert.match($("#main-content").textContent, /목록을 불러오는 중/); const count = dataCalls().length;
  await act(async () => timers.fire()); await settle(); assert.ok($(".admin-query-error")); assert.equal(dataCalls().length, count);
  await press("button", "다시 조회"); assert.ok($(".admin-claim-results"));
});

test("다른 메뉴로 이동하면 접수 요청을 취소하고 복귀 시 새로 조회", async () => {
  const reply = deferred(); reply.promise.ignoreAbort = true; fx.on("GET", "/api/insurance/admin/claims?limit=20", reply.promise); await mount();
  await press("nav button", "운영 관리"); reply.resolve(json(200, page([CLAIM]))); await settle();
  assert.equal($(".admin-claim-results"), null); assert.equal($(".preview-banner"), null); assert.equal(dataCalls()[0].signal.aborted, true);
  await press("nav button", "보상 심사"); assert.ok($(".admin-claim-results"));
});

test("브라우저 저장소의 시안 자료를 읽거나 서버 접수·인증 정보를 저장하지 않음", async () => {
  localStorage.setItem("admin-cases", "old-demo-record"); const before = JSON.stringify({ ...localStorage, ...sessionStorage });
  await mount("#claims/101"); assert.equal(JSON.stringify({ ...localStorage, ...sessionStorage }), before);
  assert.ok(!$("#main-content").textContent.includes("old-demo-record")); assert.ok(fx.calls.every(call => call.method === "GET"));
});

test("다른 메뉴의 예시 접수 링크는 실제 서버의 같은 번호를 열지 않고 목록으로 이동", async () => {
  await mount("#payments/104"); assert.equal($(".preview-banner"), null); assert.equal(dataCalls().length, 0);
  await press("button", "심사 근거 보기"); assert.equal(location.hash, "#claims");
  assert.ok($(".admin-claim-results")); assert.ok(dataCalls().every(call => call.url === "/api/insurance/admin/claims?limit=20"));
});

for (const status of [401, 403]) {
  test(`${status} 오류 본문 대기 중에도 목록 더보기의 기존 고객 행을 제거`, async () => {
    fx.on("GET", "/api/insurance/admin/claims?limit=20", json(200, page([CLAIM], true))); await mount();
    assert.match($(".admin-claim-results").textContent, /테스트 근로자/);
    fx.on("GET", "/api/insurance/admin/claims?limit=20&beforeId=101", call => stalledJson(status, call.signal));
    await press("button", "접수 더 불러오기"); await act(async () => timers.fire()); await settle();
    assert.ok($(".admin-access-error")); assert.equal($(".admin-claim-results"), null);
    assert.ok(!$("#main-content").textContent.includes("테스트 근로자"));
    assert.ok(byText(container, "button", "접근 상태 다시 확인"));
  });

  test(`${status} 이력 오류 본문이 끝나지 않아도 병렬로 성공한 상세 자료를 제거`, async () => {
    const reply = deferred(); let responseSignal;
    fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20", call => { responseSignal = call.signal; return reply.promise; });
    await mount("#claims/101"); assert.match($(".admin-claim-evidence").textContent, /테스트 근로자/);
    reply.resolve(stalledJson(status, responseSignal)); await settle(); await act(async () => timers.fire()); await settle();
    assert.ok($(".admin-access-error")); assert.equal($(".admin-claim-evidence"), null); assert.equal($(".admin-claim-history"), null);
    assert.ok(!$("#main-content").textContent.includes("테스트 근로자"));
    assert.ok(byText(container, "button", "접근 상태 다시 확인"));
  });

  test(`${status} 이력 더보기의 오류 본문 대기 중에도 상세와 기존 이력을 제거`, async () => {
    fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20", json(200, page([HISTORY], true))); await mount("#claims/101");
    assert.match($(".admin-claim-history").textContent, /이력 #201/);
    fx.on("GET", "/api/insurance/admin/claims/101/history?limit=20&beforeId=201", call => stalledJson(status, call.signal));
    await press("button", "이력 더 불러오기"); await act(async () => timers.fire()); await settle();
    assert.ok($(".admin-access-error")); assert.equal($(".admin-claim-evidence"), null); assert.equal($(".admin-claim-history"), null);
    assert.ok(byText(container, "button", "접근 상태 다시 확인"));
  });
}
