export const CONSENT_DOCUMENT = { version: "farm-platform-v1", status: "FINAL", title: "연동 동의 v1 (테스트)", text: "v1 확정 본문 테스트: 개인정보 수집·이용 및 농업 근무 정보 조회에 동의합니다." };
export const UNLINKED = { consentDocument: CONSENT_DOCUMENT, linked: false, consentRequired: true, requiredConsentVersion: "farm-platform-v1", consentVersion: null, consentedAt: null };
export const LINKED = { consentDocument: CONSENT_DOCUMENT, linked: true, consentRequired: false, requiredConsentVersion: "farm-platform-v1", consentVersion: "farm-platform-v1", consentedAt: "2026-11-30T09:15:00.123456+09:00" };
export const INPUT = { platformConsentAccepted: true, consentVersion: "farm-platform-v1",
  identity: { name: "가상 근로자", phone: "01000000000", nationalityType: "DOMESTIC", identityNumber: "9001011234567" } };
