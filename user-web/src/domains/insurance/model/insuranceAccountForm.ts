export type InsuranceAccountInput = { bankCode: string; accountNumber: string; accountHolderName: string };

export function readInsuranceAccount(form: HTMLFormElement): InsuranceAccountInput {
  const data = new FormData(form);
  if (data.get("accountDemoVerified") !== "verified") throw new Error("1원 계좌 체험 인증을 완료해 주세요.");
  return { bankCode: String(data.get("bankCode") ?? ""), accountNumber: String(data.get("accountNumber") ?? "").replaceAll("-", ""),
    accountHolderName: String(data.get("accountHolderName") ?? "").trim() };
}
