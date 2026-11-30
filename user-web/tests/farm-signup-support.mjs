// farm-signup 단위 테스트 전용 도우미. *.test.mjs가 아니므로 단독 테스트로 실행되지 않는다.
// 공용 도우미(farm-login-support.mjs)는 바꾸지 않고, 회원가입 화면 조작과 체험 인증 타이머 제어만 더한다.
// 모든 값은 가상 값이며 실제 회원·전화번호·식별번호·계좌가 아니다.
import { byText, click, flush, setInput } from "./farm-login-support.mjs";

// 화면 입력값(기존 필드명)과 그에 대응하는 서버 요청(서버 필드명)
export const SCREEN = {
  memberName: "가상 가입자", memberPhone: "01012345678", identityFront: "000000", identityBack: "1234567",
  memberId: "newuser01", newPassword: " 가상 비밀번호 1 ", confirmPassword: " 가상 비밀번호 1 ",
};
export const REQUEST = {
  loginId: "newuser01", password: " 가상 비밀번호 1 ", name: "가상 가입자", phone: "01012345678",
  role: "WORKER", nationalityType: "DOMESTIC", identityNumber: "0000001234567",
};
export const created = (request, id = 3003) =>
  ({ id, loginId: request.loginId, name: request.name, role: request.role, nationalityType: request.nationalityType });

// 체험 인증 자동 입력의 65ms 간격 타이머만 가짜로 보관한다. 그 밖의 간격 타이머는 실제 타이머로 넘긴다.
export const SMS_TICK = 65;
export function installIntervals() {
  const realSet = window.setInterval, realClear = window.clearInterval;
  const timers = new Map();
  let nextId = 1;
  window.setInterval = (fn, ms, ...args) => {
    if (ms !== SMS_TICK) return realSet.call(window, fn, ms, ...args);
    const id = 700000 + nextId++; timers.set(id, () => fn(...args)); return id;
  };
  window.clearInterval = id => { if (timers.has(id)) timers.delete(id); else realClear.call(window, id); };
  return {
    active: () => timers.size,
    tick(count = 1) { for (let i = 0; i < count; i++) for (const fn of [...timers.values()]) fn(); },
    restore() { window.setInterval = realSet; window.clearInterval = realClear; },
  };
}

// 회원가입 화면 조작. root 안의 첫 회원가입 폼을 대상으로 한다.
export function signupDriver(root, act) {
  const q = selector => root.querySelector(selector);
  const field = name => q(`.farm-signup [name=${name}]`);
  const run = async fn => { await act(async () => { fn(); await flush(); }); };
  const driver = {
    field,
    form: () => q(".farm-signup form"),
    submitButton: () => byText(root, ".farm-signup button[type=submit]", ""),
    alert: () => q(".farm-signup-error[role=alert]")?.textContent ?? "",
    smsAlert: () => q(".demo-sms [role=alert]")?.textContent ?? "",
    smsStatus: () => [...root.querySelectorAll(".demo-sms [role=status]")].map(el => el.textContent).join(" | "),
    // 단계별 입력 영역 중 열린 개수(이름 다음부터 6단계)
    openedSteps: () => [...root.querySelectorAll(".farm-signup-reveal")].filter(el => !el.hidden).length,
    type: (name, value) => run(() => setInput(field(name), value)),
    choose: (name, value) => run(() => q(`.farm-signup input[name=${name}][value="${value}"]`).click()),
    clickButton: text => run(() => click(byText(root, ".farm-signup button", text))),
    async requestCode() { await driver.clickButton("인증번호 요청"); },
    async enterCode(code) { await run(() => setInput(q(".demo-sms input[autocomplete=one-time-code]"), code)); },
    async verifyPhone(phone, code = "123456") {
      await driver.type("memberPhone", phone);
      await driver.requestCode();
      await driver.enterCode(code);
      await driver.clickButton("인증 확인");
    },
    // 이름 → 전화번호 체험 인증 → 식별번호 → 아이디 → 비밀번호 → 확인 순서로 직접 입력한다.
    async fill(values = {}, { role, nationality } = {}) {
      const v = { ...SCREEN, ...values };
      if (role) await driver.choose("memberRole", role);
      if (nationality) await driver.choose("nationality", nationality);
      await driver.type("memberName", v.memberName);
      await driver.verifyPhone(v.memberPhone);
      await driver.type("identityFront", v.identityFront);
      await driver.type("identityBack", v.identityBack);
      await driver.type("memberId", v.memberId);
      await driver.type("newPassword", v.newPassword);
      await driver.type("confirmPassword", v.confirmPassword);
    },
    toggleAccount: () => run(() => field("includeSalaryAccount").click()),
    selectBank: value => run(() => {
      const select = field("bankCode");
      Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, value);
      select.dispatchEvent(new window.Event("change", { bubbles: true }));
    }),
    async account({ bank, custom, number, holder }) {
      if (!field("bankCode")) await driver.toggleAccount();
      if (bank !== undefined) await driver.selectBank(bank);
      if (custom !== undefined) await driver.type("customBankCode", custom);
      if (number !== undefined) await driver.type("accountNumber", number);
      if (holder !== undefined) await driver.type("accountHolderName", holder);
    },
    submit: () => run(() => driver.form().requestSubmit()),
  };
  return driver;
}

// 브라우저 저장소 전체 문자열(민감값 저장 여부 확인용)
export function storageDump() {
  const dump = store => Array.from({ length: store.length }, (_, i) => store.key(i) + "=" + store.getItem(store.key(i))).join("\n");
  return dump(localStorage) + "\n" + dump(sessionStorage);
}

// console 출력 기록. restore()로 원래 함수를 돌려놓는다.
export function captureConsole() {
  const methods = ["log", "info", "warn", "error", "debug"];
  const original = Object.fromEntries(methods.map(m => [m, console[m]]));
  const lines = [];
  for (const m of methods) console[m] = (...args) => { lines.push(m + ": " + args.map(String).join(" ")); };
  return { lines, restore() { Object.assign(console, original); } };
}
