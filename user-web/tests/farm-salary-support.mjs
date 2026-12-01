// 급여 계좌 관리(farm-salary-account) 단위 테스트 공용 픽스처. *.test.mjs가 아니므로 단독 테스트로 실행되지 않는다.
// 모든 계좌·예금주·토큰은 가상 값이며 실제 은행·농업 서버로 요청하지 않는다.
import { json } from "./farm-login-support.mjs";

export const SALARY_URL = "/api/farm/me/salary-account";
export const DELETE_URL = version => SALARY_URL + "?version=" + version;
export const CSRF_URL = "/api/farm/auth/csrf";
export const TIMEOUT = 15000;
// 입력(하이픈 포함·앞뒤 공백 예금주)과 서버로 보낼 정규화 값
export const INPUT = { bankCode: "020", accountNumber: "1002-123-456789", accountHolderName: "  가상 예금주  " };
export const NORMALIZED = { bankCode: "020", accountNumber: "1002123456789", accountHolderName: "가상 예금주" };
export const mask = digits => digits.length <= 4 ? "*".repeat(digits.length) : "*".repeat(digits.length - 4) + digits.slice(-4);
export const registered = (extra = {}) => ({ registered: true, bankCode: "004", maskedAccountNumber: "**********3456",
  accountHolderName: "가입 예금주", version: 3, ...extra });
export const none = (version = 0) => ({ registered: false, bankCode: null, maskedAccountNumber: null, accountHolderName: null, version });
// PUT 요청 본문을 읽어 서버 성공 응답을 만든다(마스킹·version+1).
export const putOk = (extra = {}) => call => {
  const body = JSON.parse(call.init.body);
  return json(200, { registered: true, bankCode: body.bankCode, maskedAccountNumber: mask(body.accountNumber),
    accountHolderName: body.accountHolderName, version: body.version + 1, ...extra });
};
export const salaryCalls = fx => fx.calls.filter(c => c.url.startsWith(SALARY_URL));
export const writes = fx => fx.calls.filter(c => c.method === "PUT" || c.method === "DELETE");
