import { DETAIL } from "./fixtures.mjs";
export const CONTRACT = { id: 42, memberId: 3, memberName: "실제 계약 고객", productVersionId: 52, productCode: "WEATHER", productName: "기상 보험", productVersionNo: 2,
  status: "ACTIVE", acceptedAt: DETAIL.contract.acceptedAt, coverageFrom: DETAIL.contract.coverageFrom, coverageTo: DETAIL.contract.coverageTo };
export const CONTRACT_DETAIL = { contract: CONTRACT, termsText: "가입 당시 약관 <script>unsafe()</script>" };
