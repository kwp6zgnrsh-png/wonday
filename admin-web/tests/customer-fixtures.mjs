import { DETAIL } from "./fixtures.mjs";
export const CUSTOMER = { id: 3, name: "실제 보험 고객", nationalityType: "FOREIGN", phoneMasked: "***-****-5678" };
export const CUSTOMER_DETAIL = { customer: CUSTOMER, platformLink: { linked: true, consentRequired: false, consentVersion: "farm-platform-v1", consentedAt: "2026-11-29T10:00:00+09:00" } };
export const CUSTOMER_CONTRACT = { id: 42, memberId: 3, productVersionId: 52, productName: DETAIL.contract.productName, productVersionNo: 2,
  status: "ACTIVE", acceptedAt: DETAIL.contract.acceptedAt, coverageFrom: DETAIL.contract.coverageFrom, coverageTo: DETAIL.contract.coverageTo };
