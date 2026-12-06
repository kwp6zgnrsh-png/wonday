export const CANCELLATION_DATE = "2025-07-17";
export function cancellationResult(date = CANCELLATION_DATE, received = 2) {
  return { date, asOf: date + "T18:00:00+09:00", state: "COMPLETED", collection: {
    totalLinks: 1, completedLinks: 1, pages: 1, savedEvents: 3, remainingLinkIds: [], failures: [],
  }, processedEvents: received + 1, outcomes: { RECEIVED: received, NON_WEATHER_REASON: 1 }, failedEventIds: [], hasMoreEvents: false, remainingEvents: 0, retryWaitingEvents: 0, nextRetryAt: null, newClaimIds: Array.from({length:received},(_,i)=>101+i) };
}
export function partialResult(date = CANCELLATION_DATE) {
  return { ...cancellationResult(date), state: "PARTIAL", hasMoreEvents: true, remainingEvents: 1, retryWaitingEvents: 1, nextRetryAt: "2026-12-05T18:01:00+09:00" };
}
