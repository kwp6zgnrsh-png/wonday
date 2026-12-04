// 맞춤 설정 단위 테스트 공용 픽스처(검증자 작성, 2026-12-04). *.test.mjs가 아니므로 단독 실행되지 않는다. 모든 값은 가상이다.
import { json } from "./farm-login-support.mjs";
export const ME = "/api/farm/auth/me", CSRF_URL = "/api/farm/auth/csrf", URL_ = "/api/farm/me/job-preferences", OPTIONS = "/api/farm/job-search/options";
export const AT = "2026-12-04T01:02:03.123456Z", T = 20000;
export const CROP = "FT01010100010100", GROUP = "OPEN_FIELD_HARVEST";
export const fields = (regions = ["41"], cropCodes = [CROP], workGroupIds = [GROUP]) => ({ regions, cropCodes, workGroupIds });
export const none = () => ({ registered: false, regions: [], cropCodes: [], workGroupIds: [], version: 0, updatedAt: null });
export const saved = (version = 1, f = fields()) => ({ registered: true, ...f, version, updatedAt: AT });
export const ok = v => json(200, v);
export const puts = fx => fx.calls.filter(c => c.method === "PUT");
export const gets = fx => fx.calls.filter(c => c.method === "GET" && c.url === URL_);
export const bodyOf = c => JSON.parse(c.init.body);
export const flow = fx => fx.calls.map(c => c.url === ME ? "me" : c.url === CSRF_URL ? "csrf" : c.method);
// 서버 흉내: 저장 성공 시 다음 버전으로 답한다.
export const accept = call => { const { expectedVersion, ...f } = bodyOf(call); return ok(saved(expectedVersion + 1, f)); };
