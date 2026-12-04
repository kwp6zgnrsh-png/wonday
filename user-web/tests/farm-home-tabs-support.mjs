// 근로자 홈 전체·맞춤·지역별 탭 단위 테스트 공용 픽스처(검증자 작성, 2026-12-04). *.test.mjs가 아니므로 단독 실행되지 않는다. 모든 값은 가상이다.
import { json } from "./farm-login-support.mjs";
import { posting, page as listPage } from "./farm-job-support.mjs";
export { posting };
export const ME = "/api/farm/auth/me", CSRF_URL = "/api/farm/auth/csrf", PREFS = "/api/farm/me/job-preferences", OPTIONS = "/api/farm/job-search/options";
export const LIST_PREFIX = "/api/farm/job-postings?", CAL_PREFIX = "/api/farm/job-postings/calendar?";
export const T = 20000;
// 화면이 쓰는 한국 기준 현재 달(컴포넌트와 같은 계산)
export const thisMonth = () => new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(new Date()).slice(0, 7);
export const shiftMonth = (m, d) => { const x = new Date(Number(m.slice(0, 4)), Number(m.slice(5)) - 1 + d, 1); return String(x.getFullYear()).padStart(4, "0") + "-" + String(x.getMonth() + 1).padStart(2, "0"); };
export const daysOf = m => Array.from({ length: new Date(Number(m.slice(0, 4)), Number(m.slice(5)), 0).getDate() }, (_, i) => m + "-" + String(i + 1).padStart(2, "0"));
// 월별 집계 응답: counts는 {일: 건수}
export const calendar = (m, counts = {}, total = Math.max(0, ...Object.values(counts), 0)) => ({ month: m, asOf: "2026-12-04T00:00:00Z", postingCount: total, days: daysOf(m).map(d => ({ workDate: d, postingCount: counts[Number(d.slice(8))] ?? 0 })) });
export const page = (ids, o = {}) => listPage(ids.map(n => posting(n)), o);
export const ok = v => json(200, v);
export const query = call => { const p = new URL("http://x" + call.url).searchParams; const o = {}; for (const k of new Set(p.keys())) o[k] = p.getAll(k); return o; };
export const lists = fx => fx.calls.filter(c => c.method === "GET" && c.url.startsWith(LIST_PREFIX));
export const cals = fx => fx.calls.filter(c => c.method === "GET" && c.url.startsWith(CAL_PREFIX));
export const writes = fx => fx.calls.filter(c => c.method !== "GET").map(c => c.method + " " + c.url);
export const DISTRICTS = [{ provinceCode: "11", code: "11110", provinceName: "서울특별시", name: "종로구" }, { provinceCode: "41", code: "41500", provinceName: "경기도", name: "이천시" }, { provinceCode: "41", code: "41110", provinceName: "경기도", name: "수원시" }];
export const options = () => ({ districts: DISTRICTS, crops: [{ code: "FT01010100010100", name: "사과" }] });
export const prefs = (regions = ["41500"], cropCodes = ["FT01010100010100"], workGroupIds = ["OPEN_FIELD_HARVEST"], version = 1) => ({ registered: true, regions, cropCodes, workGroupIds, version, updatedAt: "2026-12-03T00:00:00Z" });
export const noPrefs = () => ({ registered: false, regions: [], cropCodes: [], workGroupIds: [], version: 0, updatedAt: null });
// 목록·캘린더처럼 조건마다 주소가 바뀌는 GET을 접두어로 처리한다. 처리기가 undefined를 돌려주면 기존 fx 처리(정확한 주소 mock·예상 밖 요청 기록)로 넘긴다.
export function route(fx, handlers) {
  const real = globalThis.fetch;
  globalThis.fetch = (input, init = {}) => {
    const url = String(input);
    for (const [prefix, handler] of handlers) if ((init.method ?? "GET") === "GET" && url.startsWith(prefix)) { const reply = handler({ url, query: query({ url }), init }); if (reply !== undefined) fx.on("GET", url, reply); break; }
    return real(input, init);
  };
}
