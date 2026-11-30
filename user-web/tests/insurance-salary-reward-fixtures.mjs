export const REWARD_KEY = "be7d745b-7632-4272-afc7-dba7f829971e";
export const ELIGIBLE = { id: 42, result: "ELIGIBLE", reasonCode: "WOORI_SALARY_ACCOUNT", registered: true, bankCode: "020", sourceErrorCode: null,
  ruleVersion: "salary-woori-v1", checkedAt: "2026-11-30T19:00:00.123456+09:00", recordedAt: "2026-11-30T19:00:01.123456+09:00" };
export const OTHER_BANK = { ...ELIGIBLE, id: 43, result: "INELIGIBLE", reasonCode: "OTHER_BANK", bankCode: "004" };
export const NO_ACCOUNT = { ...ELIGIBLE, id: 44, result: "INELIGIBLE", reasonCode: "NO_SALARY_ACCOUNT", registered: false, bankCode: null };
export const UNAVAILABLE = { ...ELIGIBLE, id: 45, result: "UNAVAILABLE", reasonCode: "QUERY_FAILED", registered: null, bankCode: null, sourceErrorCode: "FARM_SERVICE_UNAVAILABLE" };
