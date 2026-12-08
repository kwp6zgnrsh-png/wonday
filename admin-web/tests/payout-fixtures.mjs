import { CLAIM, DETAIL } from "./fixtures.mjs";
export const APPROVED_REVIEW = { ready: false, approved: true, blockedReason: "ALREADY_APPROVED", assessmentId: 7, targetIndex: "R1", score: 82.4,
  payoutBandId: 8, amount: 99610, ruleVersion: "payout-v1" };
export const READY_REVIEW = { ...APPROVED_REVIEW, ready: true, approved: false, blockedReason: null };
export const claimWith = (status, id = CLAIM.id) => ({ ...CLAIM, id, assignmentId: 7000 + id - 100, status });
export const detailWith = (status, id = CLAIM.id, review = APPROVED_REVIEW) => {
  const claim = claimWith(status, id);
  return { ...DETAIL, claim, work: { ...DETAIL.work, assignmentId: claim.assignmentId },
    weatherStation: { ...DETAIL.weatherStation, claimCaseId: id }, review };
};
// transactionRef는 서버가 주지만 화면에 노출하면 안 되는 값이다.
export const payout = (status, overrides = {}) => ({ payoutId: 501, claimCaseId: CLAIM.id, amount: 88000, currency: "KRW", status,
  transactionRef: "wb-txn-secret-ref", requestedAt: "2026-12-08T10:00:00+09:00", paidAt: status === "PAID" ? "2026-12-08T10:05:00+09:00" : null, ...overrides });
