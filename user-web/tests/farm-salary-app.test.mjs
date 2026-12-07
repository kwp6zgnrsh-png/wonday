// App.tsx 전체를 jsdom에서 렌더링해 근로자 MY의 실제 급여 계좌 관리 연결을 확인한다.
// 모든 fetch는 모의 함수이며 실제 농업·보험·은행 서버로 나가지 않는다(모의하지 않은 경로는 599로 응답하고 기록만 한다).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, empty, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { ME_URL } from "./farm-job-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { CSRF_URL, SALARY_URL, none, putOk, registered, salaryCalls, writes } from "./farm-salary-support.mjs";
import { MINE_URL, mineBody, mineCalls } from "./farm-employer-support.mjs";
import { BANK_CUSTOMER, BANK_ACCOUNT } from "./banking-api-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const DEMO_KEY = "wonday-demo-salary-accounts";
const B = { ...WORKER, id: 1002, name: "가상 근로자 B" };
let fx, clock, root, container, member, reads, originalGetItem;
const settle = async (n = 14) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const nav = text => press(byText(container, ".bottom-nav button", text));
const openFarm = () => press(byText(container, ".studio-links button", agriworkName));
const card = () => $(".farm-salary-section");
const gets = () => salaryCalls(fx).filter(c => c.init.method === "GET").length;
async function requestSalaryAccountFromBanking() {
  fx.always("GET", "/api/wonbank/auth/me", () => json(200, BANK_CUSTOMER));
  fx.always("GET", "/api/wonbank/accounts", () => json(200, [BANK_ACCOUNT]));
  await press(byText(container, ".studio-links button", "우리WON뱅킹"));
  assert.equal($("iframe"), null, "뱅킹은 iframe 없이 직접 렌더링");
  const shadow = $(".won-banking-screen").shadowRoot;
  assert.ok(shadow);
  assert.ok(shadow.querySelector(".won-reference-home"), "원뱅킹 서버 세션으로 홈을 복원");
  await press(byText(shadow, ".bank-group-carousel button", "꿀머니"));
  await press(shadow.querySelector('[aria-label="우리은행 급여 계좌 등록하기"]'));
}

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([1400, 2400]); member = WORKER; reads = [];
  // 기존 체험 계좌 키를 읽는지 확인하려고 getItem 호출 키를 기록한다.
  // jsdom Storage는 인스턴스 속성 대입을 저장 항목으로 처리하므로 프로토타입 메서드를 감싼다.
  originalGetItem = window.Storage.prototype.getItem;
  window.Storage.prototype.getItem = function (key) { if (this === localStorage) reads.push(key); return originalGetItem.call(this, key); };
  // main 통합 후 찜·이력서 배경 조회를 명시적으로 모의한다.
  fx.always("GET","/api/farm/me/favorites/summary",()=>json(200,{totalCount:0})).always("GET","/api/farm/me/resume",()=>json(200,{registered:false,summary:"",experience:"",vehicleOwnership:null,version:0,updatedAt:null}));
  fx.always("GET", ME_URL, () => member ? json(200, member) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF))
    .always("GET", "/api/farm/me/applications/summary", () => json(200, { totalCount: 0 }))
    .always("GET", "/api/farm/me/applications?status=ALL&limit=20", () => json(200, { items: [], nextCursor: null, hasMore: false }));
});
afterEach(async () => {
  if (root) await unmount();
  clock.restore();
  window.Storage.prototype.getItem = originalGetItem;
});

describe("근로자 MY 계좌 조회", () => {
  test("근로자 로그인 → MY에서 실제 계좌 GET, 회원가입 때 저장한 계좌를 마스킹 결과로 표시", async () => {
    fx.always("GET", SALARY_URL, () => json(200, registered({ bankCode: "020", maskedAccountNumber: "*********6789", accountHolderName: "가입 때 예금주" })));
    await mount(); await openFarm();
    assert.equal(gets(), 0, "MY 진입 전 조회 없음");
    await nav("MY");
    assert.equal(gets(), 1);
    const summary = $(".farm-salary-summary").textContent;
    assert.ok(summary.includes("우리은행") && summary.includes("*********6789") && summary.includes("가입 때 예금주"));
  });

  // 2026-12-01 main 통합 재검증(검증자): 이전에는 /mine을 모의하지 않아 고용주 화면이 599(내 공고 조회 실패) 상태에서 단언했다.
  // 정상 조회 상태에서도 계좌 API를 부르지 않는지 확인하도록 /mine 빈 응답을 보완하고, 조회 성공·실패 안내 없음을 추가로 확인한다.
  // 기존 단언(계좌 요청 0건, 카드 없음)은 그대로 유지한다.
  test("고용주 MY에는 근로자 계좌 관리 API 호출·카드 없음", async () => {
    member = EMPLOYER;
    fx.always("GET", MINE_URL, () => json(200, mineBody([])));
    await mount(); await openFarm(); await nav("MY");
    assert.deepEqual(salaryCalls(fx), []);
    assert.equal(card(), null);
    assert.ok(mineCalls(fx).length >= 1, "고용주 화면은 본인 공고를 정상 조회한 상태");
    assert.equal($(".farm-employer-query [role=alert]")?.textContent ?? null, null, "내 공고 조회 실패 안내 없음");
  });

  test("기존 체험 계좌(wonday-demo-salary-accounts)를 읽거나 실제 계좌로 이관하지 않음", async () => {
    const demo = JSON.stringify({ [String(WORKER.id)]: { bank: "가상은행", accountNumber: "4444555566", holder: "체험예금주" } });
    localStorage.setItem(DEMO_KEY, demo);
    fx.always("GET", SALARY_URL, () => json(200, none(0)));
    await mount(); await openFarm(); await nav("MY");
    assert.ok(reads.length > 0, "getItem 기록 장치가 실제 App 읽기를 잡는지 확인");
    assert.ok(!reads.includes(DEMO_KEY), "체험 계좌 키 읽기 없음");
    assert.ok(!container.textContent.includes("체험예금주") && !container.textContent.includes("5566"));
    assert.ok(card().querySelector("form"));
    assert.deepEqual(writes(fx), [], "이관 PUT 없음");
    assert.equal(localStorage.getItem(DEMO_KEY), demo, "체험 저장값 변경 없음");
  });
});

describe("저장·계정 변경", () => {
  test("App에서 새 계좌 저장: PUT 1회, 계좌번호 원문을 localStorage·sessionStorage에 저장하지 않음", async () => {
    fx.always("GET", SALARY_URL, () => json(200, none(0))).on("PUT", SALARY_URL, putOk());
    await mount(); await openFarm(); await nav("MY");
    assert.ok(card().querySelector("form"),"입력 폼 기본 펼침");
    await press(byText(card(), ".farm-bank-options button", "우리은행"));
    await act(async () => { setInput(card().querySelector("input[name=accountNumber]"), "1002123456789"); });
    await act(async () => { setInput(card().querySelector("input[name=accountHolderName]"), "가상 예금주"); });
    await press(byText(card(), "button", "1원 인증 요청"));
    await act(async () => { setInput(card().querySelector("input[name=accountDemoCode]"), "1234"); });
    await press(byText(card(), "button", "인증 확인"));
    await act(async () => { card().querySelector("form").requestSubmit(); await flush(4); });
    await settle();
    assert.equal(writes(fx).length, 1);
    assert.match(card().textContent, /급여 계좌를 저장했어요/);
    const stored = [...Array(localStorage.length).keys()].map(i => localStorage.getItem(localStorage.key(i))).join("|")
      + [...Array(sessionStorage.length).keys()].map(i => sessionStorage.getItem(sessionStorage.key(i))).join("|");
    assert.ok(!stored.includes("1002123456789") && !stored.includes("1002-123-456789"));
  });

  test("로그아웃 → 이전 계좌·입력 미노출, 다른 근로자 재접속 시 그 회원 계좌만", async () => {
    fx.on("GET", SALARY_URL, json(200, registered({ accountHolderName: "A 예금주" })));
    await mount(); await openFarm(); await nav("MY");
    await press(byText(card(), "button", "계좌 수정"));
    await act(async () => { setInput(card().querySelector("input[name=accountNumber]"), "123456123456"); });
    fx.on("POST", "/api/farm/auth/logout", empty(204));
    member = null;
    await press($(".farm-profile-logout"));
    assert.ok($("input[name=loginId]"), "로그인 화면");
    assert.equal(card(), null);
    assert.ok(!container.textContent.includes("A 예금주"));
    assert.ok(![...container.querySelectorAll("input")].some(i => i.value.includes("123456")));
    await unmount();
    member = B;
    fx.on("GET", SALARY_URL, json(200, registered({ accountHolderName: "B 예금주", version: 1 })));
    await mount(); await openFarm(); await nav("MY");
    assert.match(card().textContent, /B 예금주/);
    assert.ok(!container.textContent.includes("A 예금주"));
  });

  // 2026-12-01 main 통합 재검증(검증자): 고용주 단계의 /mine 미모의(599) 상태를 정상 빈 응답으로 보완했다.
  // 추가 단언: 근로자 단계에서는 /mine 요청 0건, 고용주 단계에서는 정상 조회·실패 안내 없음. 기존 단언(카드 없음, 계좌 GET 1회)은 유지.
  test("근로자 → 고용주 역할 변경 재접속 시 근로자 계좌 카드·조회 없음", async () => {
    fx.on("GET", SALARY_URL, json(200, registered()));
    fx.always("GET", MINE_URL, () => json(200, mineBody([])));
    await mount(); await openFarm(); await nav("MY");
    assert.ok(card());
    assert.equal(mineCalls(fx).length, 0, "근로자는 고용주 본인 공고 API 미호출");
    await unmount();
    member = EMPLOYER;
    await mount(); await openFarm(); await nav("MY");
    assert.equal(card(), null);
    assert.equal(gets(), 1);
    assert.ok(mineCalls(fx).length >= 1, "고용주 화면은 본인 공고를 정상 조회한 상태");
    assert.equal($(".farm-employer-query [role=alert]")?.textContent ?? null, null, "내 공고 조회 실패 안내 없음");
  });
});

describe("외부 화면에서 계좌 등록 진입(initiallyEditing)", () => {
  test("우리WON뱅킹의 계좌 등록 버튼 → 농업 MY로 이동해 편집기를 연 상태로 표시", async () => {
    fx.always("GET", SALARY_URL, () => json(200, none(0)));
    await mount();
    await requestSalaryAccountFromBanking();
    assert.ok(clock.delays().includes(1400), "이동 지연 타이머");
    await act(async () => { clock.fire(1400); });
    await settle();
    assert.ok(card(), "농업 MY 급여 계좌 카드");
    assert.ok(card().querySelector("input[name=accountNumber]"), "편집기 열린 상태");
    assert.equal(card().querySelector("input[name=accountNumber]").disabled, true, "은행 선택 전 번호 입력 비활성");
    assert.deepEqual(writes(fx), []);
    await nav("홈"); await nav("MY");
    assert.ok(card());
    assert.ok(card().querySelector("input[name=accountNumber]"),"미등록 계좌 입력 폼은 기본 펼침");
    assert.ok(card().querySelector("form"));

    await requestSalaryAccountFromBanking();
    await act(async () => { clock.fire(1400); }); await settle();
    assert.ok(card().querySelector("input[name=accountNumber]"), "새 외부 등록 요청은 다시 한 번 편집기를 열 수 있음");
  });

  test("다른 출처의 계좌 등록 메시지는 무시", async () => {
    await mount();
    await press(byText(container, "button", "우리WON뱅킹"));
    assert.ok($(".won-banking-screen").shadowRoot);
    await act(async () => {
      window.dispatchEvent(new window.MessageEvent("message", { data: { type: "wonday:register-salary-account" }, origin: "https://evil.example", source: window }));
      window.dispatchEvent(new window.MessageEvent("message", { data: { type: "wonday:register-salary-account" }, origin: window.location.origin, source: window }));
    });
    await settle();
    assert.ok(!clock.delays().includes(1400));
  });
});


test("MY는 지원 내역을 중복 표시하지 않고 지원한 일자리 클릭 시 내 근무로 이동한다", async () => {
  fx.always("GET", SALARY_URL, () => json(200, none(0)));
  await mount(); await openFarm(); await nav("MY");
  assert.equal($(".farm-server-applications"), null);
  assert.equal(container.querySelectorAll(".farm-profile-editor-section").length, 2);
  await press(byText(container, ".farm-profile-metrics button", "지원한 일자리"));
  assert.equal($(".farm-profile"), null);
  assert.ok($(".farm-server-applications"));
  assert.equal(byText(container, ".bottom-nav button", "내 근무").getAttribute("aria-current"), "page");
});


test("이력서 저장 후 폼이 접히고 다시 수정하면 저장한 내용 유지", async () => {
  let record={registered:false,summary:"",experience:"",vehicleOwnership:null,version:0,updatedAt:null};
  fx.always("GET","/api/farm/me/resume",()=>json(200,record)).always("PUT","/api/farm/me/resume",call=>{const b=JSON.parse(call.init.body);record={registered:true,summary:b.summary,experience:b.experience,vehicleOwnership:b.vehicleOwnership,version:b.expectedVersion+1,updatedAt:"2026-12-04T00:00:00Z"};return json(200,record);});
  fx.always("GET", SALARY_URL, () => json(200, none(0)));
  await mount(); await openFarm(); await nav("MY");
  await press(byText(container, ".farm-profile-menu-grid button", "이력서·경력"));
  await act(async () => {
    setInput($('textarea[name="summary"]'), "저장한 자기소개");
    setInput($('textarea[name="experience"]'), "수확 경험");
    click($('input[name="vehicleOwnership"][value="OWNED"]'));

  });
  await settle();
  await press($('form[aria-label="이력서·경력"] input[type="checkbox"]'));
  await press($('form[aria-label="이력서·경력"] button[type="submit"]'));
  assert.equal($('form[aria-label="이력서·경력"]'), null);
  assert.equal(fx.calls.filter(c=>c.url==="/api/farm/me/resume"&&c.method==="PUT").length,1);
  await press(byText(container, ".farm-profile-editor-section button", "이력서 수정"));
  assert.equal($('textarea[name="summary"]').value, "저장한 자기소개");
  assert.equal($('textarea[name="experience"]').value, "수확 경험");
  assert.equal($('input[name="vehicleOwnership"][value="OWNED"]').checked, true);
});

test("MY와 홈 탭을 다시 누르면 선택한 하위 화면과 보기 방식을 초기화한다", async () => {
  fx.always("GET", "/api/farm/me/resume", () => json(200, { registered: false, summary: "", experience: "", vehicleOwnership: null, version: 0, updatedAt: null }));
  fx.always("GET", SALARY_URL, () => json(200, none(0)));
  await mount(); await openFarm(); await nav("MY");
  await press(byText(container, ".farm-profile-editor-section button", "이력서 수정"));
  await act(async () => setInput(container.querySelector('textarea[name="summary"]'), "저장하지 않은 내용"));
  assert.ok(container.querySelector('form[aria-label="이력서·경력"]'));
  await nav("MY");
  assert.equal(container.querySelector('form[aria-label="이력서·경력"]'), null);
  assert.ok(card().querySelector("form"),"입력 폼 기본 펼침");
  assert.ok(card().querySelector("form"));
  await nav("MY");
  assert.ok(card().querySelector("form"));
  await nav("홈");
  await press(byText(container, ".farm-home-view-toggle button", "캘린더형"));
  assert.equal(byText(container, ".farm-home-view-toggle button", "캘린더형").getAttribute("aria-pressed"), "true");
  await nav("홈");
  assert.equal(byText(container, ".farm-home-view-toggle button", "목록형").getAttribute("aria-pressed"), "true");
});

test("MY 기본 화면은 계좌·이력서·맞춤 설정 순서이며 수정 버튼을 누르면 폼이 펼쳐진다", async () => {
  fx.always("GET", "/api/farm/me/resume", () => json(200, { registered: false, summary: "", experience: "", vehicleOwnership: null, version: 0, updatedAt: null }));
  fx.always("GET", SALARY_URL, () => json(200, none(0)));
  fx.always("GET", "/api/farm/me/job-preferences", () => json(200, { registered: false, regions: [], cropCodes: [], workGroupIds: [], version: 0, updatedAt: null }));
  fx.always("GET", "/api/farm/job-search/options", () => json(200, { crops: [], districts: [] }));
  await mount(); await openFarm(); await nav("MY");
  const headings=[...container.querySelectorAll(".farm-salary-section > h3, .farm-profile-editor-section > h3")].map(item=>item.textContent);
  assert.deepEqual(headings,["급여 수령 계좌","이력서·경력","맞춤 설정"]);
  assert.equal($(".farm-profile-tools"),null);
  assert.equal(container.querySelector('form[aria-label="이력서·경력"]'), null);
  assert.equal(container.querySelector('form[aria-label="서버 관심 조건 편집"]'), null);
  await press(byText(container, ".farm-profile-editor-section button", "이력서 수정"));
  assert.ok(container.querySelector('form[aria-label="이력서·경력"]'));
  await press(byText(container, ".farm-profile-menu-grid button", "맞춤 설정"));
  // 갱신(2026-12-04 맞춤 설정 서버 연결): 서버 편집기가 펼쳐진다.
  assert.ok(container.querySelector('form[aria-label="서버 관심 조건 편집"]'));
});
