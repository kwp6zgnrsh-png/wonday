// 공고 서버 검색·검색 지역 보완 단위 테스트 공용 픽스처(검증자 작성, 2026-12-03). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 응답이다. 계약은 user-web/docs/farm-job-server-search-api.md와 farm-api 소스를 따른다.
import { EMPLOYER, json } from "./farm-login-support.mjs";
export const ME_URL = "/api/farm/auth/me", CSRF_URL = "/api/farm/auth/csrf", OPTIONS_URL = "/api/farm/job-search/options";
export const ID = EMPLOYER.id, POSTING = 1, TIMEOUT = 20000, ADDRESS = "경기도 이천시 가상로 1";
export const REGION_URL = (p = POSTING) => `/api/farm/job-postings/${p}/search-region`;
const d = (provinceCode, code, provinceName, name) => ({ provinceCode, code, provinceName, name });
export const DISTRICTS = [d("11", "11110", "서울특별시", "종로구"), d("41", "41110", "경기도", "수원시"), d("41", "41111", "경기도", "수원시 장안구"), d("41", "41500", "경기도", "이천시")];
export const CROPS = [{ code: "FT01010100010100", name: "사과" }, { code: "VC02100100100102", name: "딸기" }];
export const options = (extra = {}) => ({ crops: CROPS, districts: DISTRICTS, ...extra });
export const region = (extra = {}) => ({ jobPostingId: POSTING, workLocation: ADDRESS, provinceCode: null, districtCode: null, version: 0, confirmedAt: null, source: null, ...extra });
export const stored = (districtCode = "41500", version = 1, extra = {}) => region({ provinceCode: districtCode.slice(0, 2), districtCode, version, confirmedAt: "2026-12-03T01:02:03.123456Z", source: "EMPLOYER", ...extra });
export const CHOICE = { provinceCode: "41", districtCode: "41500" }, OTHER = { provinceCode: "41", districtCode: "41110" };
export const request = (choice = CHOICE, expectedVersion = 0) => ({ expectedVersion, provinceCode: choice.provinceCode, districtCode: choice.districtCode, confirmed: true });
export const putCalls = fx => fx.calls.filter(c => c.method === "PUT");
export const bodyOf = call => JSON.parse(call.init.body);
export const flow = fx => fx.calls.map(c => c.url === ME_URL ? "me" : c.url === CSRF_URL ? "csrf" : c.url === OPTIONS_URL ? "options" : c.method);
export const ok = v => json(200, v);
