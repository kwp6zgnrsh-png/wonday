import type { ProductJson } from "../api/insuranceProductApi";

export function productCoveragePeriod(period: "P1Y"): string { return period === "P1Y" ? "1년" : "상품 약관에서 확인"; }

// 금액·통화가 명시된 경우만 표시한다. 납입 주기·보장 기간은 별도 규격 없이 추정하지 않는다.
export function productPremium(terms: ProductJson): string {
  if (terms && typeof terms === "object" && !Array.isArray(terms) && terms.status === "PENDING_PRICING") {
    return "산정 중";
  }
  if (terms && typeof terms === "object" && !Array.isArray(terms) && terms.currency === "KRW" &&
      typeof terms.amount === "number" && Number.isSafeInteger(terms.amount) && terms.amount >= 0) {
    return new Intl.NumberFormat("ko-KR").format(terms.amount) + "원";
  }
  return "상품 약관에서 확인";
}
const saleTime = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hourCycle: "h23",
});
export function productSaleTime(time: string): string { return saleTime.format(new Date(time)) + " (GMT+9)"; }

const workGroups: Record<string, string> = {
  OPEN_FIELD_HARVEST: "노지 수확", OPEN_FIELD_TRANSPLANTING: "노지 정식", OPEN_FIELD_PESTICIDE_SPRAYING: "노지 농약 살포",
  FACILITY_HARVEST: "시설 수확", FACILITY_TRANSPLANTING: "시설 정식", FACILITY_PESTICIDE_SPRAYING: "시설 농약 살포",
};
export function productWorkGroups(value: ProductJson): string {
  if (!Array.isArray(value) || !value.length || value.some(code => typeof code !== "string" || !Object.hasOwn(workGroups, code))) return "상품 약관에서 확인";
  return value.map(code => workGroups[code as string]).join(" · ");
}

export function productPremiumLabel(terms: ProductJson): string {
  const amount = productPremium(terms);
  const monthly = terms && typeof terms === "object" && !Array.isArray(terms) && (terms.paymentPeriod === "P1M" || terms.billingPeriod === "MONTHLY");
  const annual = terms && typeof terms === "object" && !Array.isArray(terms) && terms.billingPeriod === "ANNUAL";
  if (annual && /^\d/.test(amount)) return "연 " + amount;
  return monthly && /^\d/.test(amount) ? "월 " + amount : amount;
}

export function productInstallments(terms: ProductJson): string | null {
  if (!terms || typeof terms !== "object" || Array.isArray(terms) || terms.currency !== "KRW" || terms.billingPeriod !== "ANNUAL" ||
      typeof terms.amount !== "number" || !Number.isSafeInteger(terms.amount) || terms.amount <= 0) return null;
  const schedule = terms.installments;
  if (!schedule || typeof schedule !== "object" || Array.isArray(schedule) || schedule.interval !== "P1M") return null;
  const { count, regularCount, regularAmount, finalAmount } = schedule;
  if (typeof count !== "number" || !Number.isSafeInteger(count) || count < 2 || count > 120 || regularCount !== count - 1 ||
      typeof regularAmount !== "number" || !Number.isSafeInteger(regularAmount) || regularAmount <= 0 ||
      typeof finalAmount !== "number" || !Number.isSafeInteger(finalAmount) || finalAmount <= 0 ||
      regularAmount * (count - 1) + finalAmount !== terms.amount) return null;
  return `${count}회 분납 · 1~${count - 1}회 각 ${regularAmount.toLocaleString("ko-KR")}원 · ${count}회차 ${finalAmount.toLocaleString("ko-KR")}원`;
}

export function productCardPremiumLabel(terms: ProductJson): string {
  if (productInstallments(terms) && terms && typeof terms === "object" && !Array.isArray(terms)) {
    const schedule = terms.installments;
    if (schedule && typeof schedule === "object" && !Array.isArray(schedule) && typeof schedule.regularAmount === "number") {
      return "월 " + schedule.regularAmount.toLocaleString("ko-KR") + "원";
    }
  }
  return productPremiumLabel(terms);
}
export function productAnnualLimit(rules: ProductJson): string | null {
  if (!rules || typeof rules !== "object" || Array.isArray(rules) || rules.currency !== "KRW") return null;
  const amount = rules.annualAmountLimit;
  return typeof amount === "number" && Number.isSafeInteger(amount) && amount > 0
    ? "연간 누적 보험금 최대 " + amount.toLocaleString("ko-KR") + "원" : null;
}
