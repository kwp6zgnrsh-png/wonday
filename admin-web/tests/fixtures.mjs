export const ADMIN = { id: 1, name: "테스트 관리자", role: "ADMIN" };
export const CLAIM = { id: 101, memberId: 3, memberName: "테스트 근로자", contractId: 42, productName: "기상 보장 보험", productVersionNo: 2,
  assignmentId: 7001, status: "REVIEWING", openedVia: "AUTO", openedAt: "2026-11-30T18:00:00.123456+09:00", updatedAt: "2026-11-30T18:00:00.123456+09:00" };
export const DETAIL = { claim: CLAIM,
  contract: { id: 42, productVersionId: 52, productCode: "WEATHER", productName: CLAIM.productName, productVersionNo: 2,
    status: "ACTIVE", acceptedAt: "2026-11-01T09:00:00+09:00", coverageFrom: "2026-11-01T09:00:00+09:00", coverageTo: "2027-02-01T09:00:00+09:00", termsText: "가입 당시 약관 <script>unsafe()</script>" },
  intakeSource: { eventId: 801, changeId: 9001, sourceVersion: "2", changeType: "CANCELLED", reasonCode: "WEATHER", weatherReasonCode: "WIND",
    reasonDetail: "강풍으로 작업 취소", occurredAt: "2026-11-30T07:00:00+09:00", sourceUpdatedAt: "2026-11-30T07:00:00+09:00", receivedAt: "2026-11-30T18:00:00+09:00" },
  work: { assignmentId: 7001, workerId: 77, confirmedAt: "2026-11-20T09:00:00+09:00", agreedWorkDate: "2026-11-30", agreedTimeZone: "GMT+9",
    agreedWorkLocation: "경기 가평군 약정 농장", agreedCropCode: "CABBAGE", agreedWorkTypeCode: "HARVEST", agreedWorkGroupId: "OPEN_FIELD_HARVEST",
    agreedStartAt: "2026-11-30T08:00:00+09:00", agreedEndAt: "2026-11-30T17:00:00+09:00", agreedBreakStartAt: null, agreedBreakEndAt: null,
    agreedDailyWage: 120000, agreedLatitude: 37.8, agreedLongitude: 127.5 },
  weatherStation: { claimCaseId: 101, stationId: 1, provider: "RDA", stationCode: "477802A001", name: "가평 관측소", address: "경기 가평군",
    latitude: 37.846217, longitude: 127.500637, distanceMeters: 1250, selectionRule: "nearest-gyeonggi-haversine-v1", selectedAt: "2026-11-30T18:00:00.123456+09:00" } };
export const HISTORY = { id: 201, action: "AUTO_RECEIVED", fromStatus: null, toStatus: "REVIEWING", reason: "기상 사유 취소 자동 접수",
  actorId: null, assessmentId: null, createdAt: "2026-11-30T18:00:00.123456+09:00" };
export const page = (items, more = false) => ({ items, hasMore: more, nextBeforeId: more ? items.at(-1).id : null });
