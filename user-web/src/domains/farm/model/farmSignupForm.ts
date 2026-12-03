import type { FarmSignupRequest } from "../api/farmAuthApi";

// 기존 농업 서버의 회원가입 계약과 farm-demo 은행 선택 목록을 사용한다.
export const signupBanks = [
  ["020", "우리은행"], ["004", "KB국민은행"], ["088", "신한은행"], ["081", "하나은행"],
  ["011", "NH농협은행"], ["012", "지역 농·축협"], ["003", "IBK기업은행"], ["002", "KDB산업은행"],
  ["007", "Sh수협은행"], ["023", "SC제일은행"], ["027", "한국씨티은행"], ["031", "iM뱅크"],
  ["032", "BNK부산은행"], ["034", "광주은행"], ["035", "제주은행"], ["037", "전북은행"],
  ["039", "BNK경남은행"], ["045", "새마을금고"], ["048", "신협"], ["050", "저축은행"],
  ["071", "우체국"], ["089", "케이뱅크"], ["090", "카카오뱅크"], ["092", "토스뱅크"],
] as const;

// 하이픈은 표시용이며 실제 허용 길이는 서버의 숫자 1~30자리를 유지한다.
const accountGroups: Record<string, readonly (readonly number[])[]> = {
  "020": [[4, 3, 6]], "004": [[6, 2, 6], [3, 2, 4, 3]], "088": [[3, 3, 6], [3, 2, 6]],
};
export function signupAccountHint(bankCode: string): string {
  const groups = accountGroups[bankCode];
  return groups ? `표시 예시: ${groups.map(group => group.map(length => "0".repeat(length)).join("-")).join(" / ")}` : "통장에 적힌 계좌번호를 입력해 주세요.";
}

export function formatSignupAccount(raw: string, bankCode: string): string {
  const digits = raw.replace(/-/g, "");
  if (!/^[0-9]*$/.test(digits) || digits.length > 30) return raw;
  const formats = accountGroups[bankCode];
  if (!formats) return raw;
  const groups = formats.find(group => group.reduce((total, length) => total + length, 0) === digits.length) ?? formats[0];
  // 대표 형식 길이 밖의 번호도 허용하며 임의로 잘라내지 않는다.
  if (digits.length > groups.reduce((total, length) => total + length, 0)) return raw;
  const parts: string[] = [];
  let start = 0;
  for (const length of groups) {
    if (start >= digits.length) break;
    parts.push(digits.slice(start, start + length));
    start += length;
  }
  return parts.join("-");
}

export function readFarmSignup(data: FormData): FarmSignupRequest {
  const aliases: Record<string, string> = {
    loginId: "memberId", password: "newPassword", name: "memberName", phone: "memberPhone",
    role: "memberRole", nationalityType: "nationality",
  };
  const value = (key: string) => String(data.get(aliases[key] ?? key) ?? "");
  const invalid = (message: string): never => { throw new Error(message); };
  const required = (key: string, label: string) => {
    const raw = value(key);
    if (!raw.trim() || raw.length > 100) invalid(`${label}을(를) 100자 이내로 입력해 주세요.`);
    return raw.trim();
  };
  const loginId = required("loginId", "아이디");
  const name = required("name", "이름");
  const password = value("password");
  if (!password.trim() || new TextEncoder().encode(password).length > 72) {
    invalid("비밀번호를 공백만으로 입력할 수 없으며 UTF-8 기준 72바이트까지 입력할 수 있어요.");
  }
  if (password !== value("confirmPassword")) invalid("비밀번호가 일치하지 않아요.");
  const phone = required("phone", "전화번호").replace(/[\s-]/gu, "");
  if (!/^[0-9]{10,11}$/.test(phone)) invalid("전화번호는 하이픈·공백을 제외하고 숫자 10~11자리로 입력해 주세요.");
  const role = value("role") === "근로자" ? "WORKER" : value("role") === "고용주" ? "EMPLOYER" : "";
  const nationalityType = value("nationalityType") === "내국인" ? "DOMESTIC" : value("nationalityType") === "외국인" ? "FOREIGN" : "";
  if (role !== "WORKER" && role !== "EMPLOYER") invalid("이용 유형을 선택해 주세요.");
  if (nationalityType !== "DOMESTIC" && nationalityType !== "FOREIGN") invalid("내·외국인 구분을 선택해 주세요.");
  const front = value("identityFront"), back = value("identityBack");
  const prefix = back.slice(0, 1), secret = back.slice(1);
  if (!/^[0-9]{6}$/.test(front) || !/^[0-9]$/.test(prefix) || !/^[0-9]{6}$/.test(secret)) {
    invalid("등록번호 앞 6자리와 뒤 7자리를 입력해 주세요.");
  }
  const input: FarmSignupRequest = {
    loginId, password, name, phone, role: role as FarmSignupRequest["role"],
    nationalityType: nationalityType as FarmSignupRequest["nationalityType"], identityNumber: front + prefix + secret,
  };
  if (data.has("includeSalaryAccount")) {
    const bankCode = value("bankCode") === "custom" ? value("customBankCode") : value("bankCode");
    if (!/^[0-9]{3}$/.test(bankCode)) invalid("은행을 선택하거나 숫자 3자리 은행 코드를 입력해 주세요.");
    const rawNumber = value("accountNumber");
    if (rawNumber.length > 100 || !/^[0-9-]+$/.test(rawNumber) || !/^[0-9]{1,30}$/.test(rawNumber.replace(/-/g, ""))) {
      invalid("계좌번호는 하이픈을 제외한 숫자 1~30자리로 입력해 주세요.");
    }
    const accountHolderName = required("accountHolderName", "예금주명");
    input.salaryAccount = { bankCode, accountNumber: rawNumber.replace(/-/g, ""), accountHolderName };
  }
  return input;
}
