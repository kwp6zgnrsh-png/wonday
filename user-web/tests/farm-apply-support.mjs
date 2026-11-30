// farm-apply(APP-02) 단위 테스트 공용 픽스처. *.test.mjs가 아니므로 단독 테스트로 실행되지 않는다.
// 모든 응답은 가상 값이며, 계약은 farm-api ApplyJobPostingResponse(소스)와 user-web/docs/farm-apply-api.md를 따른다.
import { CSRF, json } from "./farm-login-support.mjs";

export const APPLY_URL = id => `/api/farm/job-postings/${id}/applications`;
export const CSRF_URL = "/api/farm/auth/csrf";
export const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
export const APPLY_TIMEOUT = 20000;
export const SERVER_SECRET_MESSAGE = "<b>서버 원문 SERVER-RAW-MESSAGE</b>";

// 요청 일정 → 서버 접수 응답(최초 PENDING). base로 지원 ID 시작값, round로 회차를 바꾼다.
export function receiptBody(jobPostingId, schedules, { base = 9001, round = 1, appliedAt = "2026-11-30T10:15:30+09:00" } = {}) {
  return {
    jobPostingId,
    applications: schedules.map((row, i) => ({
      applicationId: base + i, workScheduleId: row.workScheduleId, applicationRound: round,
      status: "PENDING", appliedTermsVersion: row.termsVersion, appliedAt,
    })),
  };
}
// 요청 본문을 그대로 읽어 접수 응답을 만드는 모의 처리기
export const receiptFor = (jobPostingId, status = 201, options) => call =>
  json(status, receiptBody(jobPostingId, JSON.parse(call.init.body).schedules, options));

export const csrfOk = (fx, body = CSRF) => fx.on("GET", CSRF_URL, json(200, body));
export const postCalls = fx => fx.calls.filter(c => c.method === "POST");
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];
export const bodyOf = call => JSON.parse(call.init.body);

// 지원 요청의 20초 제한 타이머와 인증 요청의 15초 타이머만 가짜로 보관한다. 그 밖의 타이머는 실제로 넘긴다.
export function installApplyTimers(delays = [APPLY_TIMEOUT, 15000]) {
  const realSet = globalThis.setTimeout, realClear = globalThis.clearTimeout;
  const timers = new Map();
  let nextId = 1;
  globalThis.setTimeout = (fn, ms = 0, ...args) => {
    if (!delays.includes(ms)) return realSet(fn, ms, ...args);
    const id = "fake-apply-" + nextId++; timers.set(id, { fn, ms, args }); return id;
  };
  globalThis.clearTimeout = id => { if (timers.has(id)) timers.delete(id); else realClear(id); };
  return {
    timers, delays: () => [...timers.values()].map(t => t.ms),
    fire(ms) { for (const [id, t] of [...timers]) if (t.ms === ms) { timers.delete(id); t.fn(...t.args); } },
    restore() { globalThis.setTimeout = realSet; globalThis.clearTimeout = realClear; },
  };
}
