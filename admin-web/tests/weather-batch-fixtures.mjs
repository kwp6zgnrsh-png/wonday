export const BATCH_DATE = "2025-07-17";
export function batch(date = BATCH_DATE, succeeded = 0, failed = 0, started = false) {
  const previous = new Date(Date.parse(date) - 86400000).toISOString().slice(0, 10);
  return { date, asOf: date + "T18:00:00+09:00", state: !started ? "NOT_STARTED" : succeeded + failed === 46 ? failed ? "COMPLETED_WITH_FAILURES" : "SUCCEEDED" : "RUNNING",
    total: 46, succeeded, failed, pending: 46 - succeeded - failed, waiting: 0, running: 0, successRate: Math.round(succeeded / 46 * 100),
    targets: !started ? [] : Array.from({ length: 46 }, (_, i) => ({ stationCode: "STN" + String(i % 23).padStart(3, "0"), observationDate: i < 23 ? previous : date,
      state: i < succeeded ? "SUCCEEDED" : i < succeeded + failed ? "FAILED" : "PENDING", waitReason: null, errorCode: null, jobId: null, attemptId: null })) };
}
