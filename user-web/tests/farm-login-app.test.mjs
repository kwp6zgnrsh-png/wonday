// App.tsx 전체를 jsdom에서 렌더링해 농업 로그인 연결만 확인한다. 모든 fetch는 모의 함수이며 실제 농업·보험 서버로 나가지 않는다.
// 농업 인증 외 경로(날씨·보험 등)는 모의 함수가 599로 응답하고 기록만 한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, EMPLOYER, WORKER, byText, click, deferred, empty, flush, installDom, installFetch, installTimers, json, setInput, viteServer } from "./farm-login-support.mjs";
import { REQUEST as SIGNUP_REQUEST, created as signupCreated, signupDriver, storageDump } from "./farm-signup-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

let fx, clock, root, container;
const settle = async (n = 10) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const $ = selector => container.querySelector(selector);
const sidebar = text => byText(container, ".studio-links button", text);
async function openFarm() { await act(async () => { click(sidebar(agriworkName)); }); await settle(); }
async function openInsurance() { await act(async () => { click(sidebar("WON데이 보험")); }); await settle(); }
async function openMy() { await act(async () => { click(byText(container, ".bottom-nav button", "MY")); }); await settle(); }
const loginInput = () => $("input[name=loginId]");
async function submitLogin(loginId, password) {
  setInput(loginInput(), loginId); setInput($("input[name=password]"), password);
  await act(async () => { loginInput().form.requestSubmit(); await flush(); });
}
const loginReplies = (me, login = empty(204)) => fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", login)
  .on("GET", "/api/farm/auth/me", me);
const profileText = () => $(".farm-profile-account")?.textContent ?? "";
const logoutButton = () => $(".farm-profile-logout");
async function openSignup() { await act(async () => { click(byText(container, "button", "처음이신가요? 회원가입")); }); await settle(); }
// 로그인 화면 → 회원가입 → 직접 입력(체험 인증 포함) → 가입 201까지 진행한다.
async function signupThroughApp(expected, extra) {
  fx.on("GET", "/api/farm/auth/me", empty(401));
  await mount(); await openFarm(); await openSignup();
  const ui = signupDriver(container, act);
  await ui.fill({}, { role: expected.role === "EMPLOYER" ? "고용주" : "근로자", nationality: expected.nationalityType === "FOREIGN" ? "외국인" : "내국인" });
  if (extra) await extra(ui);
  fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/signup", json(201, signupCreated(expected)));
  await ui.submit(); await settle();
}

beforeEach(() => { localStorage.clear(); fx = installFetch(); clock = installTimers(); });
afterEach(async () => { if (root) await unmount(); clock.restore(); });

describe("기존 체험 로그인 제거", () => {
  test("localStorage의 기존 로그인 플래그·회원 ID·역할·브라우저 회원만으로 인증되지 않음(/me 401이면 로그인 화면)", async () => {
    localStorage.setItem("onday-farm-login", "true");
    localStorage.setItem("wonday-farm-member-id", JSON.stringify("worker.demo"));
    localStorage.setItem("onday-role", JSON.stringify("고용주"));
    localStorage.setItem("wonday-farm-members-v1", JSON.stringify([{ id: "local01", name: "로컬 회원", role: "고용주", salt: "s", passwordHash: "h" }]));
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount();
    await openFarm();
    assert.ok(loginInput(), "로그인 화면");
    assert.equal(profileText(), "");
    assert.equal(loginInput().value, "");
    assert.deepEqual(fx.auth(), ["GET /me"]);
  });

  test("고정 체험 계정(worker.demo/onday2026)은 서버가 401이면 통과하지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/login", empty(401));
    await submitLogin("worker.demo", "onday2026"); await settle();
    assert.ok(loginInput(), "여전히 로그인 화면");
    assert.match($("[role=alert]").textContent, /아이디와 비밀번호를 확인해 주세요/);
  });
});

describe("서버 회원 연결", () => {
  test("근로자 탭에서 고용주 계정 로그인: 서버 역할(고용주)·이름으로 화면 전환, 프로필에 서버 이름", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm();
    loginReplies(json(200, EMPLOYER));
    await submitLogin("boss01", "pw"); await settle();
    assert.equal(loginInput(), null, "로그인 화면 종료");
    assert.ok(byText(container, ".bottom-nav button", "MY"));
    await openMy();
    assert.match(profileText(), /고용주 계정/);
    assert.match(profileText(), /가상 고용주님/);
    assert.ok(!profileText().includes("이온농장"), "고정 표시 이름으로 대체하지 않음");
  });

  test("재마운트(새로고침 해당): /me 200으로 로그인 복원, 자격 증명 재입력 없음, 근로자 이름·역할 표시", async () => {
    // 2026-11-30 farm-job-list: 근로자 로그인 후 공고 목록 API를 요청하고 요청 전후 /me로 같은 근로자인지 확인하는
    // 신규 계약(user-web/docs/farm-job-list-api.md). 세션 복원 /me 1회 + 공고 목록 전후 /me 2회, 고용주는 공고 목록 요청 없음.
    // 통합: 근로자의 APP-04·급여 계좌와 고용주의 /mine 조회는 각각 요청 전후 /me를 확인한다.
    // 기존 각 브랜치의 역할·조회 격리 단언을 유지하고 모든 실제 조회 수를 기대값에 반영한다.
    const MINE = "/api/farm/job-postings/mine";
    let current = WORKER;
    fx.always("GET", "/api/farm/auth/me", () => json(200, current))
      .always("GET", MINE, () => json(200, { jobPostings: [], summary: { postingCount: 0, recruitingPostingCount: 0, applicantCount: 0, pendingCount: 0 }, asOf: "2026-12-01T00:00:00Z" }))
      .always("GET", "/api/farm/me/salary-account", () => json(200, { registered: false, bankCode: null, maskedAccountNumber: null, accountHolderName: null, version: 0 }))
      .always("GET", "/api/farm/me/favorites/summary", () => json(200, { totalCount: 0 }))
      // 2026-12-03 이력서: 근로자 MY에서 본인 이력서를 조회한다(user-web/docs/farm-resume-api.md). 세션 확인 1회와 조회 전후 /me를 기대값에 더한다.
      .always("GET", "/api/farm/me/resume", () => json(200, { registered: false, summary: "", experience: "", vehicleOwnership: null, version: 0, updatedAt: null }))
      .always("GET", "/api/farm/me/applications/summary", () => json(200, { totalCount: 0 }))
      .always("GET", "/api/farm/me/applications?status=ALL&limit=20", () => json(200, { items: [], nextCursor: null, hasMore: false }))
      .on("GET", "/api/farm/job-postings?page=0&size=20", json(200, { jobPostings: [], page: 0, size: 20, hasNext: false }));
    const historyCalls = () => fx.calls.filter(c => c.url.startsWith("/api/farm/me/applications")).length;
    const resumeCalls = () => fx.calls.filter(c => c.url === "/api/farm/me/resume").length, RESUME_SESSION_CHECKS = 1;
    const salaryCalls = () => fx.calls.filter(c => c.url === "/api/farm/me/salary-account").length;
    // 홈의 독립적인 초기 세션 확인 1회를 더하고 기존 역할·조회 격리 단언은 유지한다.
    const HOME_SESSION_CHECKS = 1;
    // MY 공통 은행 연결 카드는 고용주·근로자 모두 조회 전후 같은 회원·역할을 확인한다.
    const BANKING_SESSION_CHECKS = 0; // 은행 연결 조회는 계좌 메뉴로 화면을 열었을 때만 시작한다.
    // 2026-12-03 서버 찜: 근로자 찜 건수 조회도 전후 /me 2회를 확인한다. 공고가 0건이라 상태 조회는 없다.
    const favoriteCalls = () => fx.calls.filter(c => c.url.startsWith("/api/farm/me/favorites")).length;
    await mount(); await openFarm();
    assert.equal(loginInput(), null);
    await openMy();
    assert.match(profileText(), /근로자 계정/);
    assert.match(profileText(), /가상 근로자님/);
    const workerHistoryCalls = historyCalls();
    assert.ok(workerHistoryCalls >= 1, "근로자 홈·MY 전체 건수·지원 내역 조회");
    const workerFavoriteCalls = favoriteCalls();
    assert.ok(workerFavoriteCalls >= 1, "근로자 찜 건수 조회");
    assert.deepEqual([...new Set(fx.calls.filter(c => c.url.startsWith("/api/farm/me/favorites")).map(c => c.method + " " + c.url))], ["GET /api/farm/me/favorites/summary"]);
    const workerAuthCalls = fx.auth().length;
    assert.equal(resumeCalls(), 1, "근로자 MY에서 본인 이력서 조회 1회");
    assert.equal(workerAuthCalls, 3 + RESUME_SESSION_CHECKS + HOME_SESSION_CHECKS + BANKING_SESSION_CHECKS + (workerHistoryCalls + salaryCalls() + resumeCalls() + workerFavoriteCalls) * 2, "근로자 구간에는 개인별 취소·조기 종료 /me 확인 없음");
    await unmount();
    current = EMPLOYER;
    await mount(); await openFarm(); await openMy();
    assert.match(profileText(), /가상 고용주님/);
    assert.equal(historyCalls(), workerHistoryCalls, "고용주는 summary·지원 내역 요청 없음");
    assert.equal(favoriteCalls(), workerFavoriteCalls, "고용주는 찜 요청 없음");
    const mineCalls = fx.calls.filter(c => c.url === MINE).length;
    assert.ok(mineCalls >= 1, "고용주 재마운트 후 본인 공고 조회");
    assert.equal(resumeCalls(), 1, "고용주는 이력서 조회 없음");
    assert.equal(salaryCalls(), 0, "MY에서는 기존 계좌번호 저장 API를 호출하지 않는다");
    const EMPLOYER_CANCELLATION_MOUNT_CHECKS = 1;
    const EMPLOYER_EARLY_END_MOUNT_CHECKS = 1;
    assert.deepEqual(
      fx.auth(),
      Array(
        4 +
        RESUME_SESSION_CHECKS + HOME_SESSION_CHECKS + BANKING_SESSION_CHECKS * 2 +
        (workerHistoryCalls + salaryCalls() + resumeCalls() + workerFavoriteCalls + mineCalls) * 2 +
        EMPLOYER_CANCELLATION_MOUNT_CHECKS +
        EMPLOYER_EARLY_END_MOUNT_CHECKS
      ).fill("GET /me")
    );
    assert.deepEqual(fx.pending(), [], "준비한 응답을 모두 사용");
    assert.deepEqual(fx.calls.filter(c => c.url.startsWith("/api/farm/job-postings") && c.url !== MINE).map(c => c.url), ["/api/farm/job-postings?page=0&size=20"]);
    assert.ok(!fx.auth().some(x => x.includes("login")));
  });

  // 2026-12-01 급여 계좌 관리 갱신: App MY는 체험 저장소(wonday-demo-salary-accounts) 대신 서버 계좌 GET 결과만 표시한다
  // (user-web/docs/farm-salary-account-api.md). 이전 기대: 회원 ID 키의 체험 계좌("회원키예금주"/5566) 표시.
  // 바꾼 기대: 역할 키·회원 ID 키 체험 계좌 모두 미표시, 서버의 회원별 계좌만 표시, 체험 저장값 변경·이관 없음. 역할 키 미표시 단언은 유지.
  test("급여 계좌는 역할 키·체험 저장소가 아니라 서버 회원 세션의 계좌만 표시(체험 계좌 미이관)", async () => {
    const demo = JSON.stringify({
      근로자: { bank: "가상은행", accountNumber: "1111222233", holder: "역할키예금주" },
      [String(WORKER.id)]: { bank: "가상은행", accountNumber: "4444555566", holder: "회원키예금주" },
    });
    localStorage.setItem("wonday-demo-salary-accounts", demo);
    fx.always("GET", "/api/farm/auth/me", () => json(200, WORKER))
      .always("GET", "/api/farm/me/salary-account", () => json(200, { registered: true, bankCode: "004", maskedAccountNumber: "**********7777", accountHolderName: "서버예금주", version: 2 }));
    await mount(); await openFarm(); await openMy();
    const text = $(".farm-profile").textContent;
    assert.ok(!text.includes("역할키예금주"), "역할 키 계좌 미표시");
    assert.ok(!text.includes("회원키예금주") && !text.includes("5566"), "체험 회원 ID 키 계좌 미표시");
    assert.ok(!text.includes("서버예금주") && !text.includes("**********7777"), "기존 계좌 저장 화면도 MY에서 제거");
    assert.ok(byText(container, '.farm-profile-menu-grid button', '급여 수령 계좌'), '계좌 연결 화면 진입 메뉴');
    assert.ok(!fx.calls.some(c => c.url === '/api/farm/me/salary-account'), '기존 계좌 저장 API 조회 없음');
    assert.equal(localStorage.getItem("wonday-demo-salary-accounts"), demo, "체험 저장값 변경 없음");
    assert.ok(!fx.calls.some(c => c.method === "PUT" || c.method === "DELETE"), "이관 쓰기 없음");
  });

  test("고용주 공고 소유자 ID는 서버 회원 ID: farmer.demo 데모 공고로 대체하지 않음", async () => {
    const { employerJobs } = await vite.ssrLoadModule("/src/domains/farm/model/farmEmployerJobs.ts");
    const jobs = [{ id: "a", demoPosting: true }, { id: "b", employerId: String(EMPLOYER.id) }, { id: "c", employerId: "farmer.demo" }];
    assert.deepEqual(employerJobs(jobs, String(EMPLOYER.id)).map(j => j.id), ["b"]);
    assert.deepEqual(employerJobs(jobs, "").map(j => j.id), []);
  });
});

describe("로그아웃", () => {
  test("프로필 로그아웃: CSRF → 서버 logout, 처리 중 버튼 잠금·중복 클릭 차단, 204 후 로그인 화면", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, WORKER));
    await mount(); await openFarm(); await openMy();
    const post = deferred();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", post.promise);
    await act(async () => { click(logoutButton()); await flush(); });
    assert.equal(logoutButton().disabled, true);
    assert.equal(logoutButton().textContent, "로그아웃 중…");
    await act(async () => { click(logoutButton()); logoutButton().disabled = false; click(logoutButton()); await flush(); });
    assert.equal(fx.auth().filter(x => x === "POST /logout").length, 1, "중복 POST 없음");
    post.resolve(empty(204)); await settle();
    assert.ok(loginInput(), "로그인 화면으로");
    assert.equal(fx.calls.find(c => c.url.endsWith("/logout")).init.headers["X-CSRF-TOKEN"], CSRF.token);
  });

  test("로그아웃 실패: 화면만 로그아웃하지 않고 회원 유지·오류 안내", async () => {
    fx.on("GET", "/api/farm/auth/me", json(200, WORKER));
    await mount(); await openFarm(); await openMy();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/logout", empty(500));
    await act(async () => { click(logoutButton()); await flush(); }); await settle();
    assert.equal(loginInput(), null);
    assert.match(profileText(), /가상 근로자님/);
    assert.match($(".farm-auth-error[role=alert]").textContent, /일시적으로 응답하지 못했어요/);
    assert.equal(logoutButton().disabled, false);
  });
});

describe("다른 앱 이동·회원가입·보험", () => {
  test("로그인 응답 대기 중 보험 앱으로 이동: 늦은 로그인 성공이 화면을 농업으로 강제 전환하지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm();
    const post = deferred();
    loginReplies(json(200, WORKER), post.promise);
    await submitLogin("user01", "pw");
    await openInsurance();
    const before = $(".bottom-nav").getAttribute("aria-label");
    assert.equal(before, "보험 메뉴");
    post.resolve(empty(204)); await settle();
    assert.equal($(".bottom-nav").getAttribute("aria-label"), "보험 메뉴", "보험 화면 유지");
    assert.equal(loginInput(), null);
    await openFarm();
    assert.equal(loginInput(), null, "세션은 서버 확인대로 인증 상태");
  });

  // 이전 「서버 연결 전 회원가입: 안내 표시·완료 버튼 비활성…」 테스트를 회원가입 API 연결 기준으로 갱신했다.
  // 준비 중 문구·영구 차단 기대만 제거하고, 저장소 미사용·제출 차단 검증은 유지·강화했다.
  test("회원가입 성공 후 서버 로그인과 세션 확인을 거쳐 홈으로 이동하고 민감정보를 저장하지 않음", async () => {
    const expected = { ...SIGNUP_REQUEST, role: "EMPLOYER", nationalityType: "FOREIGN",
      salaryAccount: { bankCode: "020", accountNumber: "1002123456789", accountHolderName: "가상 예금주" } };
    const me = { id: 3003, name: "서버 가입 회원", role: "EMPLOYER", nationalityType: "FOREIGN" };
    await signupThroughApp(expected, async ui => {
      await ui.account({ bank: "020", number: "1002123456789", holder: "가상 예금주" });
      await ui.clickButton("1원 인증 요청");
      await ui.type("accountDemoCode", "1234");
      await ui.clickButton("인증 확인");
      loginReplies(json(200, me));
      fx.always("GET", "/api/farm/auth/me", () => json(200, me))
        .always("GET", "/api/farm/job-postings/mine", () => json(200, { jobPostings: [], summary: { postingCount: 0, recruitingPostingCount: 0, applicantCount: 0, pendingCount: 0 }, asOf: "2026-12-01T00:00:00Z" }));
    });
    assert.deepEqual(JSON.parse(fx.calls.find(c => c.url === "/api/farm/auth/signup").init.body), expected);
    assert.equal($(".farm-signup"), null);
    assert.equal(loginInput(), null);
    assert.ok($(".farm-home"), "가입 완료 후 홈 화면");
    const login = JSON.parse(fx.calls.find(c => c.url.endsWith("/login")).init.body);
    assert.equal(login.loginId, SIGNUP_REQUEST.loginId);
    assert.equal(login.password, SIGNUP_REQUEST.password);
    await openMy();
    assert.match(profileText(), /서버 가입 회원님/);
    assert.equal(localStorage.getItem("wonday-farm-members-v1"), null);
    assert.equal(localStorage.getItem("onday-farm-login"), null);
    const stored = storageDump();
    for (const secret of [SIGNUP_REQUEST.loginId, SIGNUP_REQUEST.password.trim(), SIGNUP_REQUEST.identityNumber, SIGNUP_REQUEST.phone, "1002123456789"]) assert.ok(!stored.includes(secret), "민감정보 저장 없음");
  });

  test("가입 뒤 자동 로그인 실패 시 세션을 임의 생성하지 않고 로그인 화면 유지", async () => {
    const expected = { ...SIGNUP_REQUEST, role: "EMPLOYER", nationalityType: "FOREIGN" };
    await signupThroughApp(expected, async () => {
      loginReplies(empty(401), empty(401));
    });
    assert.ok(loginInput());
    assert.equal(profileText(), "");
    assert.equal(localStorage.getItem("onday-farm-login"), null);
  });

  test("가입 실패(409)·응답 이상(201): 로그인 성공처럼 전환하지 않고 가입 화면·오류 안내 유지, 인증 요청 없음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm(); await openSignup();
    const ui = signupDriver(container, act);
    await ui.fill();
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/signup", json(409, { code: "IDENTITY_ALREADY_EXISTS" }));
    await ui.submit(); await settle();
    assert.ok($(".farm-signup"));
    assert.match(ui.alert(), /이미 가입된 식별정보예요/);
    fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", "/api/farm/auth/signup", json(201, { id: 1 }));
    await ui.submit(); await settle();
    assert.ok($(".farm-signup"));
    assert.match(ui.alert(), /입력한 아이디로 로그인을 시도해 주세요/);
    assert.equal(loginInput(), null);
    assert.deepEqual(fx.auth(), ["GET /me", "GET /csrf", "POST /signup", "GET /csrf", "POST /signup"]);
  });

  test("잘못된 입력·미완료 체험 인증은 제출 차단: 입력 완료 전 버튼 비활성, CSRF·signup·인증 요청 없음, 가입 화면 유지·로컬 회원 생성 없음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401));
    await mount(); await openFarm(); await openSignup();
    const ui = signupDriver(container, act);
    assert.equal(ui.submitButton().disabled, true, "입력 단계 완료 전 비활성");
    assert.ok(!$(".farm-signup").textContent.includes("준비 중"));
    await ui.fill();
    await ui.type("memberPhone", "01055556666");
    await ui.submit(); await settle();
    assert.match(ui.alert(), /전화번호 체험 인증을 완료해 주세요/);
    await ui.verifyPhone("01055556666");
    await ui.type("confirmPassword", "다른 비밀번호");
    await ui.submit(); await settle();
    assert.match(ui.alert(), /비밀번호가 일치하지 않아요/);
    assert.ok($(".farm-signup"), "가입 화면 유지");
    assert.deepEqual(fx.auth(), ["GET /me"], "가입·인증 요청 없음");
    assert.equal(localStorage.getItem("wonday-farm-members-v1"), null);
    assert.equal(localStorage.getItem("onday-farm-login"), null);
  });

  test("보험 로그인은 보험 서버 세션을 사용하며 농업 인증 상태를 변경하지 않음", async () => {
    fx.on("GET", "/api/farm/auth/me", empty(401)).on("GET", "/api/insurance/auth/me", empty(401));
    await mount(); await openInsurance(); await openMy();
    const input = $(".insurance-server-login input[name=loginId]");
    assert.ok(input, "보험 로그인 화면");
    assert.equal(input.value, "", "기존 체험 계정을 자동 입력하지 않음");
    fx.on("GET", "/api/insurance/auth/csrf", json(200, CSRF)).on("POST", "/api/insurance/auth/login", empty(204))
      .on("GET", "/api/insurance/auth/me", json(200, WORKER));
    setInput(input, "insurance-worker"); setInput($(".insurance-server-login input[name=password]"), "sample-password");
    await act(async () => { input.form.requestSubmit(); await flush(); }); await settle();
    assert.equal($(".insurance-server-login"), null);
    assert.equal(localStorage.getItem("onday-ins-login"), null);
    assert.deepEqual(fx.auth(), ["GET /me"]);
    assert.equal(fx.calls.filter(c => c.url === "/api/insurance/auth/login").length, 1);

  });
});
