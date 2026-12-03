export const PRODUCT = {
  id: 31, productCode: "WON-DAY-TEST", name: "서버 농업 소득 보장", description: "서버에서 등록한 상품 설명입니다.",
  productVersionId: 52, versionNo: 2, salesStartAt: "2026-11-01T09:00:00+09:00", salesEndAt: null,
  premiumTerms: { amount: 5000, currency: "KRW" }, coveragePeriod: "P1Y",
};
export const DETAIL = {
  product: PRODUCT, termsText: "전날부터 근무 시작 전까지의 기상 취소를 확인합니다.\n보상 조건은 확정된 약관을 따릅니다.",
  eligibleWorkGroups: ["OPEN_FIELD_HARVEST", "FACILITY_TRANSPLANTING"],
  stationSelectionRule: { method: "NEAREST" }, windowRule: { type: "WORK_HOURS", coveragePeriod: "P1Y" },
  indexRules: { version: "test-v1" }, payoutRules: { threshold: 70 },
};
