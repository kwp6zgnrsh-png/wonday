import type { PaymentMethod } from "./insurancePolicies";

export const paymentCardCompanies = ["우리카드", "신한카드", "KB국민카드", "삼성카드", "현대카드", "롯데카드", "하나카드", "NH농협카드"];
export const paymentBanks = ["우리은행", "신한은행", "KB국민은행", "하나은행", "NH농협은행", "카카오뱅크", "토스뱅크"];
export const paymentWallets = ["우리WON페이", "네이버페이", "카카오페이", "토스페이"];

export type PremiumPaymentDetailsValue = {
  cardCompany: string;
  installment: string;
  bank: string;
  account: string;
  wallet: string;
  walletVerified: boolean;
  autoDebitConsent?: boolean;
};
export const emptyPaymentDetails: PremiumPaymentDetailsValue = {
  cardCompany: "", installment: "일시불", bank: "", account: "", wallet: "", walletVerified: false,
};
export function paymentDetailsReady(method: PaymentMethod | undefined, details: PremiumPaymentDetailsValue) {
  if (method === "자동이체") return paymentBanks.includes(details.bank) && ["salary", "savings"].includes(details.account) && details.autoDebitConsent === true;
  if (method === "계좌이체") return paymentBanks.includes(details.bank) && ["salary", "savings"].includes(details.account);
  if (method === "간편결제") return paymentWallets.includes(details.wallet) && details.walletVerified;
  return false;
}
