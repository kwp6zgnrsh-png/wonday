import { readFileSync } from "node:fs";
export const CONSENT_DOCUMENT = JSON.parse(readFileSync(new URL("../../insurance-api/src/main/resources/platform-consent/farm-platform-v1.json", import.meta.url), "utf8"));
export const UNLINKED = { consentDocument: CONSENT_DOCUMENT, linked: false, consentRequired: true, requiredConsentVersion: "farm-platform-v1", consentVersion: null, consentedAt: null };
export const LINKED = { consentDocument: CONSENT_DOCUMENT, linked: true, consentRequired: false, requiredConsentVersion: "farm-platform-v1", consentVersion: "farm-platform-v1", consentedAt: "2026-11-30T09:15:00.123456+09:00" };
export const INPUT = { platformConsentAccepted: true, consentVersion: "farm-platform-v1",
  identity: { name: "가상 근로자", phone: "01000000000", nationalityType: "DOMESTIC", identityNumber: "9001011234567" } };
