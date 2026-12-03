// FarmSignup.tsx(DemoSmsVerification 포함) 실제 화면을 jsdom에서 렌더링해 확인한다.
// fetch는 모두 모의 함수이고, 체험 인증 자동 입력 타이머(65ms)와 요청 시간 제한(15초)은 제어 타이머로 대신한다.
// 전화번호 인증은 실제 문자 발송·서버 본인 인증이 아닌 체험 기능이며, 이 테스트도 화면 동작만 확인한다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, deferred, flush, installDom, installFetch, installTimers, json, lateIgnoringAbort, viteServer } from "./farm-login-support.mjs";
import { REQUEST, SCREEN, captureConsole, created, installIntervals, signupDriver, storageDump } from "./farm-signup-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer();
after(() => vite.close());
const { default: FarmSignup } = await vite.ssrLoadModule("/src/domains/farm/components/FarmSignup.tsx");

const SIGNUP = "/api/farm/auth/signup";
let fx, clock, intervals, out, root, container, ui, registered, cancelled;
async function mount(initialRole = "근로자") {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => {
    root.render(h(FarmSignup, { initialRole, onRegister: member => registered.push(member), onCancel: () => cancelled++ }));
  });
  ui = signupDriver(container, act);
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const replies = reply => fx.on("GET", "/api/farm/auth/csrf", json(200, CSRF)).on("POST", SIGNUP, reply);
const posts = () => fx.calls.filter(c => c.method === "POST");
const body = (index = 0) => JSON.parse(posts()[index].init.body);
const $ = selector => container.querySelector(selector);
async function verifyAccount() {
  await ui.clickButton("1원 인증 요청");
  await ui.type("accountDemoCode", "1234");
  await act(async () => $(".farm-account-verification button:last-of-type").click());
}

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installTimers(); intervals = installIntervals(); out = captureConsole();
  registered = []; cancelled = 0;
});
afterEach(async () => {
  if (root) await unmount();
  out.restore(); intervals.restore(); clock.restore();
  assert.deepEqual(out.lines, [], "console 출력 없음");
  assert.deepEqual(fx.unexpected, [], "모의 처리되지 않은 요청 없음");
});

describe("기존 이용 유형·국적 선택과 단계별 입력", () => {
  test("초기 선택값 유지, 이름 → 체험 인증 → 식별번호 → 아이디 → 비밀번호 → 확인 순서로 열리고 마지막 단계에서만 제출 가능", async () => {
    await mount("고용주");
    assert.equal(ui.field("memberRole").form.querySelector("input[value=고용주]").checked, true);
    assert.equal($("input[name=nationality][value=내국인]").checked, true);
    assert.equal(ui.openedSteps(), 0);
    assert.equal(ui.submitButton().disabled, true);
    await ui.type("memberName", SCREEN.memberName);
    assert.equal(ui.openedSteps(), 1, "체험 인증 영역");
    await ui.type("memberPhone", SCREEN.memberPhone);
    assert.equal(ui.openedSteps(), 1, "번호 입력만으로는 다음 단계가 열리지 않음");
    await ui.requestCode(); await ui.enterCode("123456"); await ui.clickButton("인증 확인");
    assert.equal(ui.openedSteps(), 2);
    assert.equal($(".farm-signup-identity legend").textContent, "주민등록번호 / 외국인등록번호");
    await ui.choose("nationality", "외국인");
    assert.equal($(".farm-signup-identity legend").textContent, "주민등록번호 / 외국인등록번호");
    await ui.type("identityFront", SCREEN.identityFront);
    assert.equal(ui.openedSteps(), 2, "뒤 7자리 전에는 열리지 않음");
    await ui.type("identityBack", SCREEN.identityBack);
    assert.equal(ui.openedSteps(), 3);
    await ui.type("memberId", SCREEN.memberId);
    await ui.type("newPassword", SCREEN.newPassword);
    assert.equal(ui.openedSteps(), 5);
    await ui.type("confirmPassword", "다른 값");
    assert.equal(ui.openedSteps(), 5, "확인 불일치면 마지막 단계가 열리지 않음");
    assert.equal(ui.submitButton().disabled, true);
    await ui.type("confirmPassword", SCREEN.confirmPassword);
    assert.equal(ui.openedSteps(), 6);
    assert.equal(ui.submitButton().disabled, false);
    assert.equal(ui.submitButton().textContent, "회원가입 완료");
  });

  test("로그인으로 돌아가기는 onCancel만 호출", async () => {
    await mount();
    await ui.clickButton("로그인으로 돌아가기");
    assert.equal(cancelled, 1);
    assert.deepEqual(fx.calls, []);
  });
});

describe("전화번호 체험 인증", () => {
  test("형식이 맞을 때만 요청 가능, 체험 인증번호 123456 안내, 오류·시간 만료 시 진행 불가, 재요청 후 확인", async () => {
    await mount();
    await ui.type("memberName", SCREEN.memberName);
    await ui.type("memberPhone", "0101234");
    assert.equal(container.querySelector(".demo-sms button").disabled, true, "형식 오류 번호는 요청 불가");
    await ui.type("memberPhone", SCREEN.memberPhone);
    await ui.requestCode();
    assert.match(ui.smsStatus(), /체험 인증번호 123456 · 유효시간 3분/);
    await ui.enterCode("654321"); await ui.clickButton("인증 확인");
    assert.match(ui.smsAlert(), /인증번호 123456을 입력해 주세요/);
    assert.equal(ui.openedSteps(), 1);
    const realNow = Date.now;
    try {
      const later = realNow() + 180_001;
      Date.now = () => later;
      await ui.enterCode("123456"); await ui.clickButton("인증 확인");
    } finally { Date.now = realNow; }
    assert.match(ui.smsAlert(), /인증 시간이 지났어요. 다시 요청해 주세요/);
    assert.equal(ui.openedSteps(), 1);
    assert.equal(ui.field("smsVerified").value, "");
    await ui.clickButton("인증번호 재요청");
    assert.equal($(".demo-sms input[autocomplete=one-time-code]").value, "", "재요청 시 입력 초기화");
    await ui.enterCode("123456"); await ui.clickButton("인증 확인");
    assert.match(ui.smsStatus(), /전화번호 인증 완료/);
    assert.equal(ui.smsAlert(), "");
    assert.equal(ui.field("smsVerified").value, "verified");
    assert.equal(ui.openedSteps(), 2);
  });

  test("인증 후 번호를 바꾸면 인증이 해제되어 제출 차단(POST 없음), 새 번호로 다시 인증하면 그 번호로 제출", async () => {
    await mount();
    await ui.fill();
    await ui.type("memberPhone", "01099998888");
    assert.equal(ui.field("smsVerified").value, "");
    await ui.submit();
    assert.match(ui.alert(), /전화번호 체험 인증을 완료해 주세요/);
    assert.deepEqual(fx.calls, []);
    await ui.requestCode(); await ui.enterCode("123456"); await ui.clickButton("인증 확인");
    replies(json(201, created({ ...REQUEST, phone: "01099998888" })));
    await ui.submit();
    assert.equal(body().phone, "01099998888");
    assert.equal(registered.length, 1);
  });
});

describe("가입 요청", () => {
  test("계좌 체험 인증 전에는 가입을 막고 계좌 정보 변경 시 재인증한다", async () => {
    await mount(); await ui.fill();
    await ui.account({ bank: "020", number: "1002123456789", holder: "가상 예금주" });
    await ui.submit();
    assert.equal(posts().length, 0);
    assert.match(ui.alert(), /1원 체험 인증/);
    await ui.clickButton("1원 인증 요청");
    await ui.type("accountDemoCode", "9999");
    await act(async () => $(".farm-account-verification button:last-of-type").click());
    assert.match($(".farm-account-verification [role=alert]").textContent, /일치하지/);
    await ui.type("accountDemoCode", "1234");
    await act(async () => $(".farm-account-verification button:last-of-type").click());
    assert.equal(ui.field("accountDemoVerified").value, "verified");
    await ui.type("accountHolderName", "변경한 예금주");
    assert.equal(ui.field("accountDemoVerified").value, "");
    await ui.submit();
    assert.equal(posts().length, 0);
    assert.match(ui.alert(), /1원 체험 인증/);
  });
  test("직접 입력(고용주·외국인)+선택 계좌: CSRF → signup 201, 서버 필드 본문·onRegister 1회·폼 초기화, 로그인·저장소 사용 없음", async () => {
    await mount();
    await ui.fill({}, { role: "고용주", nationality: "외국인" });
    await ui.toggleAccount();
    assert.equal(ui.field("accountNumber").disabled, true, "은행 선택 전 계좌번호 입력 잠금");
    assert.equal(ui.field("accountNumber").placeholder, "은행을 먼저 선택하세요");
    await ui.selectBank("004");
    assert.equal(ui.field("accountNumber").disabled, false);
    await ui.type("accountNumber", "00123412123456");
    assert.equal(ui.field("accountNumber").value, "001234-12-123456", "대표 형식 하이픈 표시, 앞자리 0 유지");
    await ui.type("accountHolderName", " 가상 예금주 ");
    await verifyAccount();
    const expected = { ...REQUEST, role: "EMPLOYER", nationalityType: "FOREIGN",
      salaryAccount: { bankCode: "004", accountNumber: "00123412123456", accountHolderName: "가상 예금주" } };
    replies(json(201, created(expected)));
    await ui.submit();
    assert.deepEqual(fx.auth(), ["GET /csrf", "POST /signup"], "자동 로그인·/me 요청 없음");
    assert.deepEqual(body(), expected);
    assert.deepEqual(registered, [created(expected)]);
    assert.equal(ui.field("memberName").value, "", "가입 성공 후 폼 초기화");
    assert.equal(ui.alert(), "");
    const stored = storageDump();
    for (const secret of [REQUEST.loginId, REQUEST.password.trim(), REQUEST.identityNumber, SCREEN.identityBack, "00123412123456", REQUEST.phone]) {
      assert.ok(!stored.includes(secret), "브라우저 저장소에 민감값 없음: " + secret);
    }
    assert.equal(localStorage.length + sessionStorage.length, 0);
  });

  test("계좌 체크 후 입력했다가 해제하면 salaryAccount 없이 전송(남은 값 미포함)", async () => {
    await mount();
    await ui.fill();
    await ui.account({ bank: "088", number: "110123456789", holder: "남은 예금주" });
    await ui.toggleAccount();
    assert.equal(ui.field("accountNumber"), null);
    replies(json(201, created(REQUEST)));
    await ui.submit();
    assert.deepEqual(body(), REQUEST);
  });

  test("은행 선택 해제 시 다시 잠금, 기타 금융기관은 숫자 3자리 코드 입력 후 번호 입력 가능(앞자리 0 유지·형식 추측 없음)", async () => {
    await mount();
    await ui.fill();
    await ui.account({ bank: "020" });
    assert.equal(ui.field("accountNumber").disabled, false);
    await ui.selectBank("");
    assert.equal(ui.field("accountNumber").disabled, true);
    await ui.selectBank("custom");
    assert.ok(ui.field("customBankCode"), "코드 직접 입력");
    assert.equal(ui.field("accountNumber").disabled, true);
    await ui.type("customBankCode", "07");
    assert.equal(ui.field("accountNumber").disabled, true, "3자리 전에는 잠금");
    await ui.type("customBankCode", "007");
    assert.equal(ui.field("accountNumber").disabled, false);
    await ui.type("accountNumber", "0012345678901234567");
    assert.equal(ui.field("accountNumber").value, "0012345678901234567");
    await ui.type("accountHolderName", "가상 예금주");
    await verifyAccount();
    replies(json(201, created(REQUEST)));
    await ui.submit();
    assert.deepEqual(body().salaryAccount, { bankCode: "007", accountNumber: "0012345678901234567", accountHolderName: "가상 예금주" });
  });

  test("유효성 오류(비밀번호 불일치·계좌번호 공백·문자·30자리 초과)는 안내만 하고 CSRF·POST 없음", async () => {
    await mount();
    await ui.fill();
    await ui.type("newPassword", "바뀐 비밀번호");
    await ui.submit();
    assert.match(ui.alert(), /비밀번호가 일치하지 않아요/);
    await ui.type("newPassword", SCREEN.newPassword);
    await ui.account({ bank: "004", holder: "가상 예금주" });
    for (const number of ["123 456", "123a456", "1".repeat(31)]) {
      await ui.type("accountNumber", number);
      await ui.submit();
      assert.match(ui.alert(), /계좌번호는 하이픈을 제외한 숫자 1~30자리/, number);
    }
    assert.deepEqual(fx.calls, []);
  });

  test("계좌 부분 입력(예금주 누락)은 제출되지 않음(POST 없음)", async () => {
    await mount();
    await ui.fill();
    await ui.account({ bank: "004", number: "12345612123456" });
    await ui.submit();
    assert.deepEqual(fx.calls, []);
    assert.equal(registered.length, 0);
  });
});

describe("처리 중·실패·재시도", () => {
  test("처리 중 필드·제출·취소 버튼 잠금, 빠른 중복 제출과 강제 재제출에도 CSRF·signup POST 1회", async () => {
    await mount();
    await ui.fill();
    const post = deferred();
    replies(post.promise);
    await act(async () => { ui.form().requestSubmit(); ui.form().requestSubmit(); await flush(); });
    assert.deepEqual(fx.auth(), ["GET /csrf", "POST /signup"]);
    assert.equal($(".farm-signup-fields").disabled, true);
    assert.equal(ui.field("memberId").matches(":disabled"), true);
    assert.equal(ui.field("memberPhone").matches(":disabled"), true);
    assert.equal(ui.submitButton().disabled, true);
    assert.equal(ui.submitButton().textContent, "가입 처리 중…");
    assert.equal(ui.form().getAttribute("aria-busy"), "true");
    ui.submitButton().disabled = false;
    await act(async () => { ui.form().requestSubmit(); await flush(); });
    await ui.clickButton("로그인으로 돌아가기");
    assert.equal(posts().length, 1, "중복 POST 없음");
    assert.equal(cancelled, 0, "처리 중 취소 버튼 비활성");
    post.resolve(json(201, created(REQUEST)));
    await act(async () => { await flush(10); });
    assert.equal(registered.length, 1);
    assert.equal(posts().length, 1);
  });

  test("409 아이디 중복: 안내 표시(입력값·서버 원문 미노출), 입력 유지·잠금 해제, 아이디 수정 후 재시도 성공", async () => {
    await mount();
    await ui.fill();
    replies(json(409, { code: "LOGIN_ID_ALREADY_EXISTS", message: "서버 원문 newuser01" }));
    await ui.submit();
    assert.match(ui.alert(), /HTTP 409 · 이미 사용 중인 아이디예요/);
    assert.ok(!ui.alert().includes("newuser01") && !ui.alert().includes("서버 원문"));
    assert.equal(registered.length, 0);
    assert.equal($(".farm-signup-fields").disabled, false);
    assert.equal(ui.field("memberId").value, "newuser01", "입력 유지");
    assert.equal(ui.submitButton().textContent, "회원가입 완료");
    await ui.type("memberId", "newuser02");
    replies(json(201, created({ ...REQUEST, loginId: "newuser02" })));
    await ui.submit();
    assert.equal(posts().length, 2);
    assert.equal(body(1).loginId, "newuser02");
    assert.equal(registered[0].loginId, "newuser02");
    assert.equal(ui.alert(), "");
  });

  test("201 응답 이상·POST 연결 실패: 가입 완료로 넘어가지 않고 입력한 아이디로 로그인 확인 안내, 재전송 없음", async () => {
    await mount();
    await ui.fill();
    replies(json(201, { ...created(REQUEST), loginId: "other" }));
    await ui.submit();
    assert.match(ui.alert(), /가입 요청은 처리됐지만 결과를 확인하지 못했어요. 입력한 아이디로 로그인을 시도해 주세요/);
    replies(new TypeError("Failed to fetch"));
    await ui.submit();
    assert.match(ui.alert(), /서버의 가입 결과를 확인하지 못했어요. 입력한 아이디로 로그인해 본 뒤 다시 시도해 주세요/);
    assert.equal(posts().length, 2, "제출 2회에 POST 2회(자동 재전송 없음)");
    assert.equal(registered.length, 0);
  });

  test("CSRF 대기 중 언마운트: 요청 중단, signup POST 없음, 완료 콜백 없음", async () => {
    await mount();
    await ui.fill();
    const csrf = deferred();
    fx.on("GET", "/api/farm/auth/csrf", csrf.promise);
    await ui.submit();
    const signal = fx.calls[0].signal;
    await unmount();
    assert.equal(signal.aborted, true);
    csrf.resolve(json(200, CSRF));
    await flush(10);
    assert.equal(posts().length, 0);
    assert.equal(registered.length, 0);
  });

  test("POST 대기 중 언마운트 후 늦은 201(중단을 무시하고 도착): 완료 콜백·화면 전환 없음", async () => {
    await mount();
    await ui.fill();
    const late = lateIgnoringAbort();
    replies(late.promise);
    await ui.submit();
    await unmount();
    assert.equal(posts()[0].signal.aborted, true);
    late.resolve(json(201, created(REQUEST)));
    await flush(10);
    assert.equal(registered.length, 0);
  });
});

describe("체험 정보 자동 입력(제어 타이머)", () => {
  for (const [nationality, prefix, nationalityType] of [["내국인", "1", "DOMESTIC"], ["외국인", "5", "FOREIGN"]]) {
    test(`${nationality}: 이름·무작위 아이디·가상 식별번호·비밀번호 채움, 체험 인증 완료 전 제출 차단, 완료 후 제출`, async () => {
      await mount();
      await ui.choose("nationality", nationality);
      await ui.clickButton("체험 정보 자동 입력");
      assert.equal(ui.openedSteps(), 6);
      assert.equal(ui.field("memberName").value, "김하루");
      assert.equal(ui.field("identityFront").value, "000000");
      assert.match(ui.field("identityBack").value, new RegExp(`^${prefix}[0-9]{6}$`));
      assert.match(ui.field("memberId").value, /^demo\.[0-9a-f]{8}$/);
      assert.equal(ui.field("newPassword").value, "Demo1234!");
      assert.equal(ui.field("confirmPassword").value, "Demo1234!");
      assert.equal(intervals.active(), 1, "자동 체험 인증 진행 중");
      await ui.submit();
      assert.deepEqual(fx.calls, [], "전화번호 입력 전 제출 없음");
      await act(async () => { intervals.tick(11); await flush(); });
      assert.equal(ui.field("memberPhone").value, "01000000000");
      await ui.submit();
      assert.match(ui.alert(), /전화번호 체험 인증을 완료해 주세요/, "번호 입력 후 인증 완료 전 제출 차단");
      assert.deepEqual(fx.calls, []);
      await act(async () => { intervals.tick(13); await flush(); });
      assert.match(ui.smsStatus(), /체험 인증번호 123456/);
      assert.equal(ui.field("smsVerified").value, "");
      await act(async () => { intervals.tick(6); await flush(); });
      assert.match(ui.smsStatus(), /전화번호 인증 완료/);
      assert.equal(ui.field("smsVerified").value, "verified");
      assert.equal(intervals.active(), 0, "완료 후 타이머 정리");
      const loginId = ui.field("memberId").value, back = ui.field("identityBack").value;
      const expected = { loginId, password: "Demo1234!", name: "김하루", phone: "01000000000", role: "WORKER",
        nationalityType, identityNumber: "000000" + back };
      replies(json(201, created(expected)));
      await ui.submit();
      assert.deepEqual(body(), expected);
      assert.equal(registered.length, 1);
    });
  }

  test("자동 입력 도중 언마운트하면 체험 인증 타이머 정리", async () => {
    await mount();
    await ui.clickButton("체험 정보 자동 입력");
    await act(async () => { intervals.tick(5); await flush(); });
    assert.equal(intervals.active(), 1);
    await unmount();
    assert.equal(intervals.active(), 0);
  });
});
