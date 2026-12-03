import { PRODUCT, DETAIL } from "./insurance-product-fixtures.mjs";
export const CONTRACT = { id: 9001, productVersionId: PRODUCT.productVersionId, productName: PRODUCT.name, versionNo: PRODUCT.versionNo,
  acceptedAt: "2026-11-30T09:00:00.123456+09:00", coverageFrom: "2026-11-30T09:00:00.123456+09:00",
  coverageTo: "2027-11-30T09:00:00.123456+09:00", status: "ACTIVE", termsText: DETAIL.termsText };
export const ENROLLMENT = { productVersionId: PRODUCT.productVersionId, termsAccepted: true, platformConsentAccepted: true, consentVersion: "farm-platform-v1",
  identity: { name: "가상 근로자", phone: "01000000000", nationalityType: "DOMESTIC", identityNumber: "9001011234567" } };
