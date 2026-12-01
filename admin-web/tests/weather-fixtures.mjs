export const STATION = { stationCode: "477802A001", name: "가평 관측소", coordinatesAvailable: true, address: "경기도 가평군", latitude: 37.84, longitude: 127.5, metadataSyncedAt: "2026-11-28T09:00:00+09:00" };
export const JOB = { id: 301, stationCode: STATION.stationCode, observationDate: "2026-11-30", state: "FAILED", attemptCount: 1,
  lastErrorCode: "WEATHER_SERVICE_UNAVAILABLE", lastCollectionId: null, leaseExpiresAt: null, retryable: true, createdAt: "2026-12-01T09:00:00+09:00", updatedAt: "2026-12-01T09:00:05+09:00" };
export const ATTEMPT = { id: 701, attemptNumber: 1, requestedByMemberId: 1, triggerType: "COLLECT", state: "FAILED", startedAt: JOB.createdAt, finishedAt: JOB.updatedAt, errorCode: JOB.lastErrorCode, collectionId: null };
export const COLLECTION = { id: 501, stationCode: STATION.stationCode, observationDate: JOB.observationDate, state: "RECEIVED", observationCount: 144, payloadSha256: "a".repeat(64), collectedAt: "2026-12-01T10:00:00+09:00" };
export const SUCCESS_JOB = { ...JOB, state: "SUCCEEDED", attemptCount: 2, lastErrorCode: null, lastCollectionId: COLLECTION.id, retryable: false };
export const SUCCESS_ATTEMPT = { ...ATTEMPT, id: 702, attemptNumber: 2, triggerType: "RETRY", state: "SUCCEEDED", errorCode: null, collectionId: COLLECTION.id };
export const REQUEST_KEY = "9e054522-ea67-4d17-ae38-d3eb5e5f1574";
