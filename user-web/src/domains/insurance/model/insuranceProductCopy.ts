import type { InsuranceProduct } from "../api/insuranceProductApi";

export const WEATHER_PRODUCT_INTRO = "갑작스러운 비와 강한 바람, 무더위로 약속된 농작업이 취소됐을 때. 보상 기준을 충족하면 보험금으로 하루의 소득 걱정을 덜어드려요.";
export const WEATHER_PRODUCT_BENEFIT = "1일 최대 고정 보장기준일급의 70% 지급";

// 고객 소개는 화면에서 관리하고 금액·기간·가입 대상의 식별은 서버 응답을 사용한다.
export function productIntroduction(product: Pick<InsuranceProduct, "productCode" | "description">): string | null {
  return product.productCode === "WONDAY-FARM-WEATHER-ANNUAL" ? WEATHER_PRODUCT_INTRO : product.description;
}

export function productBenefit(product: Pick<InsuranceProduct, "productCode">): string | null {
  return product.productCode === "WONDAY-FARM-WEATHER-ANNUAL" ? WEATHER_PRODUCT_BENEFIT : null;
}
