export const CLAIM = { id: 501, contractId: 9001, productName: "기상 보장 보험", assignmentId: 7001, status: "REVIEWING",
  openedVia: "AUTO", openedAt: "2026-11-30T18:00:00.123456+09:00", updatedAt: "2026-11-30T18:00:00.123456+09:00" };
export const CLAIM_DETAIL = { claim: CLAIM, rejectionReason: null,
  intakeSource: { changeId: 9901, sourceVersion: "3", changeType: "CANCELLED", reasonCode: "WEATHER", reasonDetail: "강풍으로 작업 취소", occurredAt: "2026-11-30T07:00:00+09:00" },
  work: { assignmentId: 7001, agreedWorkDate: "2026-11-30", agreedTimeZone: "GMT+9", agreedWorkLocation: "경기 가평군 약정 농장",
    agreedCropCode: "CABBAGE", agreedWorkTypeCode: "HARVEST", agreedWorkGroupId: "OPEN_FIELD_HARVEST",
    agreedStartAt: "2026-11-30T08:00:00+09:00", agreedEndAt: "2026-11-30T17:00:00+09:00", agreedDailyWage: 120000 },
  weatherStation: { claimCaseId: 501, stationCode: "477802A001", name: "가평 관측소", address: "경기 가평군 가평읍", distanceMeters: 1250,
    selectedAt: "2026-11-30T18:00:00.123456+09:00" } };
export const CLAIMS = [CLAIM, { ...CLAIM, id: 502, assignmentId: 7002, status: "APPROVED" },
  { ...CLAIM, id: 503, assignmentId: 7003, status: "PAID" }, { ...CLAIM, id: 504, assignmentId: 7004, status: "REJECTED" },
  { ...CLAIM, id: 505, assignmentId: 7005, status: "NEW_STATUS" }];
