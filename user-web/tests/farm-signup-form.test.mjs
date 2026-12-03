// farmSignupForm.ts 실제 모듈(readFarmSignup·formatSignupAccount)을 vite SSR로 불러와 실행한다.
// 입력은 화면과 같은 기존 필드명의 FormData이며, 모든 값은 가상 값이다.
import assert from "node:assert/strict";
import { after, describe, test } from "node:test";
import { viteServer } from "./farm-login-support.mjs";
import { REQUEST, SCREEN } from "./farm-signup-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { readFarmSignup, formatSignupAccount, signupBanks } = await vite.ssrLoadModule("/src/domains/farm/model/farmSignupForm.ts");

// 화면 FormData와 같은 구성: 기존 필드명 + 화면 전용 값(confirmPassword·smsVerified)
function form(overrides = {}) {
  const values = { ...SCREEN, memberRole: "근로자", nationality: "내국인", smsVerified: "verified", ...overrides };
  const data = new FormData();
  for (const [name, value] of Object.entries(values)) if (value !== undefined) data.append(name, value);
  return data;
}
const read = overrides => readFarmSignup(form(overrides));
const rejects = (overrides, pattern) => assert.throws(() => read(overrides), pattern);
const withAccount = (account = {}) => read({
  includeSalaryAccount: "on", bankCode: "004", accountNumber: "123456-12-123456", accountHolderName: "가상 예금주", ...account,
});

describe("입력값 → 서버 요청 변환", () => {
  test("기존 필드명을 서버 필드명으로 변환, 화면 전용 값(confirmPassword·smsVerified·기존 이름) 미포함", () => {
    const request = read();
    assert.deepEqual(request, REQUEST);
    assert.deepEqual(Object.keys(request).sort(), ["identityNumber", "loginId", "name", "nationalityType", "password", "phone", "role"]);
  });

  test("근로자·고용주 → WORKER·EMPLOYER, 내국인·외국인 → DOMESTIC·FOREIGN", () => {
    const pairs = [["근로자", "내국인", "WORKER", "DOMESTIC"], ["근로자", "외국인", "WORKER", "FOREIGN"],
      ["고용주", "내국인", "EMPLOYER", "DOMESTIC"], ["고용주", "외국인", "EMPLOYER", "FOREIGN"]];
    for (const [memberRole, nationality, role, nationalityType] of pairs) {
      const request = read({ memberRole, nationality });
      assert.equal(request.role, role);
      assert.equal(request.nationalityType, nationalityType);
    }
  });

  test("이용 유형·국적이 없거나 알 수 없는 값이면 거절", () => {
    for (const memberRole of [undefined, "", "WORKER", "관리자"]) rejects({ memberRole }, /이용 유형을 선택해 주세요/);
    for (const nationality of [undefined, "", "DOMESTIC", "기타"]) rejects({ nationality }, /내·외국인 구분을 선택해 주세요/);
  });

  test("이름·아이디: 앞뒤 공백 제거, 필수, 100자 상한(100자 허용·101자 거절)", () => {
    const request = read({ memberName: "  가상 이름  ", memberId: "\tid01 " });
    assert.equal(request.name, "가상 이름");
    assert.equal(request.loginId, "id01");
    for (const blank of [undefined, "", "   "]) {
      rejects({ memberName: blank }, /이름을\(를\) 100자 이내로 입력해 주세요/);
      rejects({ memberId: blank }, /아이디을\(를\) 100자 이내로 입력해 주세요/);
    }
    assert.equal(read({ memberName: "가".repeat(100), memberId: "a".repeat(100) }).loginId, "a".repeat(100));
    rejects({ memberName: "가".repeat(101) }, /이름/);
    rejects({ memberId: "a".repeat(101) }, /아이디/);
  });

  test("기존 체험 가입의 아이디 4~20자·비밀번호 최소 8자 제한을 새 계약으로 추가하지 않음", () => {
    const request = read({ memberId: "ab", newPassword: "p", confirmPassword: "p" });
    assert.equal(request.loginId, "ab");
    assert.equal(request.password, "p");
    assert.equal(read({ memberId: "a".repeat(21) }).loginId.length, 21);
    assert.equal(read({ memberId: "user.name_01@farm" }).loginId, "user.name_01@farm");
  });

  test("비밀번호: trim하지 않고 원문 유지", () => {
    const password = "  앞뒤 공백 포함 pw\t";
    assert.equal(read({ newPassword: password, confirmPassword: password }).password, password);
  });

  test("비밀번호: 공백뿐·빈 값 거절, 확인 불일치 거절(앞뒤 공백 차이도 불일치)", () => {
    for (const blank of ["", "   ", "\t\n"]) {
      rejects({ newPassword: blank, confirmPassword: blank }, /비밀번호를 공백만으로 입력할 수 없으며/);
    }
    rejects({ newPassword: "pw-1", confirmPassword: "pw-2" }, /비밀번호가 일치하지 않아요/);
    rejects({ newPassword: "pw", confirmPassword: "pw " }, /비밀번호가 일치하지 않아요/);
    rejects({ confirmPassword: undefined }, /비밀번호가 일치하지 않아요/);
  });

  test("비밀번호: UTF-8 72바이트까지 허용, 초과 거절(ASCII·한글 3바이트·이모지 4바이트)", () => {
    const ok = ["a".repeat(72), "가".repeat(24), "😀".repeat(18)];
    const over = ["a".repeat(73), "가".repeat(24) + "a", "😀".repeat(18) + "a", "가".repeat(25)];
    for (const password of ok) assert.equal(read({ newPassword: password, confirmPassword: password }).password, password);
    for (const password of over) rejects({ newPassword: password, confirmPassword: password }, /UTF-8 기준 72바이트/);
  });

  test("전화번호: 하이픈·공백 제거 후 숫자 10~11자리만 허용", () => {
    assert.equal(read({ memberPhone: "010-1234-5678" }).phone, "01012345678");
    assert.equal(read({ memberPhone: " 02 1234 5678 " }).phone, "0212345678");
    assert.equal(read({ memberPhone: "0101234567" }).phone, "0101234567");
    for (const memberPhone of ["010123456", "010123456789", "010-1234-567a", "+821012345678", "０１０１２３４５６７８", "010.1234.5678"]) {
      rejects({ memberPhone }, /숫자 10~11자리/);
    }
    for (const memberPhone of [undefined, "", "  "]) rejects({ memberPhone }, /전화번호/);
  });

  test("식별번호: 앞 6자리 + 뒤 7자리 → 숫자 13자리", () => {
    assert.equal(read({ identityFront: "012345", identityBack: "0000007" }).identityNumber, "0123450000007");
  });

  test("식별번호: 잘못된 길이·문자 거절", () => {
    const bad = [["12345", "1234567"], ["1234567", "1234567"], ["123456", "123456"], ["123456", "12345678"],
      ["12345a", "1234567"], ["123456", "123456a"], ["123456", "-123456"], ["12 456", "1234567"],
      ["１２３４５６", "1234567"], ["123456", "１２３４５６７"], ["", "1234567"], ["123456", ""]];
    for (const [identityFront, identityBack] of bad) {
      rejects({ identityFront, identityBack }, /등록번호 앞 6자리와 뒤 7자리를 입력해 주세요/);
    }
  });

  test("식별번호: 생년월일·체크섬·국적별 뒷자리 규칙을 임의로 추가하지 않음", () => {
    // 존재하지 않는 날짜, 체크섬 불일치, 국적과 맞지 않는 성별 자리도 형식(숫자 13자리)만 맞으면 그대로 전달한다.
    assert.equal(read({ identityFront: "991399", identityBack: "9999999" }).identityNumber, "9913999999999");
    assert.equal(read({ nationality: "외국인", identityBack: "1000000" }).identityNumber, "0000001000000");
    assert.equal(read({ nationality: "내국인", identityBack: "5000000" }).identityNumber, "0000005000000");
  });

  test("거절 안내에 입력한 전화번호·식별번호·비밀번호를 포함하지 않음", () => {
    const cases = [{ memberPhone: "01012" }, { identityBack: "98765" }, { newPassword: "비밀-1", confirmPassword: "비밀-2" }];
    for (const overrides of cases) {
      try { read(overrides); assert.fail("거절되어야 함"); }
      catch (error) { for (const value of Object.values(overrides)) assert.ok(!error.message.includes(value), error.message); }
    }
  });
});

describe("선택 계좌", () => {
  test("계좌 체크를 끄면 salaryAccount 생략, 남은 은행·번호·예금주 값이 섞이지 않음", () => {
    const request = read({ bankCode: "004", accountNumber: "123456", accountHolderName: "남은 값", customBankCode: "999" });
    assert.equal("salaryAccount" in request, false);
    assert.deepEqual(request, REQUEST);
  });

  test("체크하면 은행·하이픈 제거 계좌번호·예금주(앞뒤 공백 제거)를 포함, 계좌 체험 인증번호 불필요", () => {
    const request = withAccount({ accountHolderName: "  가상 예금주 " });
    assert.deepEqual(request.salaryAccount, { bankCode: "004", accountNumber: "12345612123456", accountHolderName: "가상 예금주" });
    assert.deepEqual(Object.keys(request.salaryAccount).sort(), ["accountHolderName", "accountNumber", "bankCode"]);
  });

  test("은행 목록의 모든 코드는 숫자 3자리이고 그대로(앞자리 0 유지) 전달", () => {
    assert.ok(signupBanks.length > 0);
    for (const [code] of signupBanks) {
      assert.match(code, /^[0-9]{3}$/);
      assert.equal(withAccount({ bankCode: code }).salaryAccount.bankCode, code);
    }
  });

  test("기타 금융기관: 직접 입력한 숫자 3자리 코드 사용(앞자리 0 유지), 형식 오류 거절", () => {
    assert.equal(withAccount({ bankCode: "custom", customBankCode: "007" }).salaryAccount.bankCode, "007");
    for (const customBankCode of [undefined, "", "12", "1234", "0a1", "１２３", " 12"]) {
      assert.throws(() => withAccount({ bankCode: "custom", customBankCode }), /숫자 3자리 은행 코드/);
    }
  });

  test("은행 미선택·목록 밖 형식은 거절", () => {
    for (const bankCode of [undefined, "", "4", "0004", "abc"]) {
      assert.throws(() => withAccount({ bankCode }), /은행을 선택하거나 숫자 3자리 은행 코드/);
    }
  });

  test("계좌번호: 하이픈 제거 후 ASCII 숫자 1~30자리 허용, 앞자리 0 유지", () => {
    const ok = [["0", "0"], ["0012-34", "001234"], ["1".repeat(30), "1".repeat(30)], ["12-34-56-78", "12345678"],
      ["0".repeat(30), "0".repeat(30)]];
    for (const [accountNumber, expected] of ok) assert.equal(withAccount({ accountNumber }).salaryAccount.accountNumber, expected);
  });

  test("계좌번호: 빈 값·하이픈만·공백·다른 문자·전각 숫자·30자리 초과 거절", () => {
    const bad = [undefined, "", "-", "---", "123 456", " 123456", "123456 ", "123a456", "123_456", "１２３４５６", "1".repeat(31), "1-".repeat(30) + "1"];
    for (const accountNumber of bad) {
      assert.throws(() => withAccount({ accountNumber }), /하이픈을 제외한 숫자 1~30자리/, String(accountNumber));
    }
  });

  test("예금주명: 필수·앞뒤 공백 제거·100자 상한", () => {
    assert.equal(withAccount({ accountHolderName: "가".repeat(100) }).salaryAccount.accountHolderName, "가".repeat(100));
    for (const accountHolderName of [undefined, "", "   ", "가".repeat(101)]) {
      assert.throws(() => withAccount({ accountHolderName }), /예금주명을\(를\) 100자 이내로 입력해 주세요/);
    }
  });

  test("부분 입력(은행만·번호만·예금주만)은 거절", () => {
    const only = [{ bankCode: "004", accountNumber: undefined, accountHolderName: undefined },
      { bankCode: undefined, accountNumber: "123456", accountHolderName: undefined },
      { bankCode: undefined, accountNumber: undefined, accountHolderName: "가상 예금주" }];
    for (const account of only) assert.throws(() => withAccount(account));
  });
});

describe("계좌번호 자동 하이픈 표시(formatSignupAccount)", () => {
  const digitsOf = value => value.replace(/-/g, "");

  test("확인된 대표 형식: 우리 4-3-6, 국민 6-2-6·3-2-4-3, 신한 3-3-6·3-2-6", () => {
    assert.equal(formatSignupAccount("1002123456789", "020"), "1002-123-456789");
    assert.equal(formatSignupAccount("12345612123456", "004"), "123456-12-123456");
    assert.equal(formatSignupAccount("123451234123", "004"), "123-45-1234-123");
    assert.equal(formatSignupAccount("110123456789", "088"), "110-123-456789");
    assert.equal(formatSignupAccount("11012123456", "088"), "110-12-123456");
  });

  test("한 자리씩 입력하는 동안 숫자를 바꾸거나 빠뜨리지 않음(앞자리 0 포함, 30자리까지)", () => {
    const source = "000123456789012345678901234567";
    for (const bank of ["020", "004", "088", "011", ""]) {
      let shown = "";
      for (const digit of source) {
        shown = formatSignupAccount(shown + digit, bank);
        assert.ok(/^[0-9-]*$/.test(shown), shown);
      }
      assert.equal(digitsOf(shown), source, bank);
    }
  });

  test("대표 형식보다 긴 번호도 자르지 않고 입력 그대로 두며, 서버 허용 범위(1~30자리)로 전송", () => {
    const long = "1002123456789012";
    assert.equal(formatSignupAccount(long, "020"), long);
    assert.equal(withAccount({ bankCode: "020", accountNumber: long }).salaryAccount.accountNumber, long);
    const short = "123";
    assert.equal(digitsOf(formatSignupAccount(short, "004")), short);
    assert.equal(withAccount({ bankCode: "004", accountNumber: formatSignupAccount(short, "004") }).salaryAccount.accountNumber, short);
  });

  test("형식을 모르는 은행·기타 금융기관·숫자 외 문자는 입력을 바꾸지 않음", () => {
    assert.equal(formatSignupAccount("12345678901234", "011"), "12345678901234");
    assert.equal(formatSignupAccount("12-34", "999"), "12-34");
    assert.equal(formatSignupAccount("12a45", "020"), "12a45");
    assert.equal(formatSignupAccount("1".repeat(31), "020"), "1".repeat(31));
  });

  test("이미 표시된 하이픈을 다시 정리해도 숫자는 그대로", () => {
    assert.equal(formatSignupAccount("1-0-0-2-1-2-3", "020"), "1002-123");
    assert.equal(formatSignupAccount("123456-12-123456", "004"), "123456-12-123456");
  });
});
