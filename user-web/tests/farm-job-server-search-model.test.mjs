import assert from "node:assert/strict";
import { after, test } from "node:test";
import { viteServer } from "./farm-login-support.mjs";
const vite = await viteServer(); after(() => vite.close());
const { emptyServerSearch: empty, normalizeServerSearch: normalize, serverSearchParams: params } =
  await vite.ssrLoadModule("/src/domains/farm/model/farmServerSearch.ts");
test("시도 전체는 하위 시군구 선택을 정리하고 다른 지역 선택을 유지", () => {
  assert.deepEqual(normalize({ ...empty, regions: ["41500", "41", "11110"] }).regions, ["11110", "41"]);
});
test("공백·중복·대소문자 정리 후 코드 포인트 제한 적용", () => {
  assert.equal(normalize({ ...empty, q: "  APPLE apple \n 사과  " }).q, "apple 사과");
  assert.equal(normalize({ ...empty, q: "😀".repeat(100) }).q, "😀".repeat(100));
  assert.throws(() => normalize({ ...empty, q: "😀".repeat(101) }));
  assert.throws(() => normalize({ ...empty, q: "a b c d e f g h i j k" }));
  assert.equal(normalize({ ...empty, q: " ".repeat(110) }).q, "");
});
test("잘못된 시간·날짜·작업군을 거절", () => {
  assert.throws(() => normalize({ ...empty, startTime: "09:00", endTime: "09:00" }));
  assert.throws(() => normalize({ ...empty, startTime: "24:00" }));
  assert.throws(() => normalize({ ...empty, dates: ["2026-02-30"] }));
  assert.throws(() => normalize({ ...empty, workGroupIds: ["0058"] }));
});
test("배열은 반복 파라미터·미입력 항목 생략, 검색어는 리터럴 보존", () => {
  const p = params({ ...empty, regions: ["41", "11"], workGroupIds: ["OPEN_FIELD_HARVEST"], q: "사과% _" });
  assert.deepEqual(p.getAll("regions"), ["11", "41"]);
  assert.equal(p.get("q"), "사과% _"); assert.equal(p.has("startTime"), false);
});
