// 검토 완료 지역 일괄 보완 SQL 생성 도구 단위 테스트(검증자 작성, 2026-12-03).
// 임시 폴더와 가상 입력만 쓴다. 생성된 SQL은 글자로만 확인하고 어떤 DB에도 실행하지 않는다.
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { after, beforeEach, describe, test } from "node:test";
import { fileURLToPath } from "node:url";
const TOOL = fileURLToPath(new URL("../../farm-api/scripts/build-reviewed-search-region-sql.mjs", import.meta.url));
const root = fs.mkdtempSync(path.join(os.tmpdir(), "region-tool-")); after(() => fs.rmSync(root, { recursive: true, force: true }));
let dir, n = 0;
beforeEach(() => { dir = path.join(root, String(n++)); fs.mkdirSync(dir); });
const row = (extra = {}) => ({ reviewed: true, jobPostingId: 123, expectedVersion: 0, expectedWorkLocation: "경기도 이천시 가상로 1", provinceCode: "41", districtCode: "41500", ...extra });
const raw = text => { const i = path.join(dir, "in.json"), o = path.join(dir, "out.sql"); fs.writeFileSync(i, text); const r = spawnSync(process.execPath, [TOOL, i, o], { encoding: "utf8" }); return { ...r, sql: fs.existsSync(o) ? fs.readFileSync(o, "utf8") : null }; };
const run = rows => raw(JSON.stringify(rows));
const refused = r => { assert.notEqual(r.status, 0); assert.ok(r.sql === null, "SQL을 만들지 않음"); };
const updates = sql => sql.split("\n").filter(l => l.startsWith("UPDATE"));

describe("생성 SQL", () => {
  test("조건: 공고 ID, 지역 null, 예상 버전, 기존 주소 원문이 모두 일치하는 행만", () => {
    const r = run([row({ expectedVersion: 7 })]); assert.equal(r.status, 0, r.stderr);
    const [u] = updates(r.sql), where = u.slice(u.indexOf(" WHERE "));
    assert.equal(where, " WHERE id = 123 AND province_code IS NULL AND district_code IS NULL AND search_region_version = 7 AND BINARY work_location = 0x" + Buffer.from(row().expectedWorkLocation).toString("hex") + ";");
  });
  test("바꾸는 열은 지역·전용 버전·확인 시각·출처뿐(주소·좌표·약정·조건 버전 보존)", () => {
    const [u] = updates(run([row()]).sql), set = u.slice(u.indexOf(" SET ") + 5, u.indexOf(" WHERE "));
    assert.deepEqual(set.split(", ").map(x => x.split(" = ")[0]), ["province_code", "district_code", "search_region_version", "search_region_confirmed_at", "search_region_source"]);
    assert.match(u, /^UPDATE job_posting SET /); assert.match(set, /search_region_version = search_region_version \+ 1/); assert.match(set, /'REVIEWED_BATCH'/);
  });
  test("다른 문장 없음: 트랜잭션·UPDATE·영향 건수 확인만", () => {
    const { sql } = run([row(), row({ jobPostingId: 124 })]);
    for (const l of sql.trim().split("\n")) assert.match(l, /^(-- .*|START TRANSACTION;|COMMIT;|UPDATE job_posting SET .*;|SELECT \d+ AS job_posting_id, ROW_COUNT\(\) AS updated_rows;)$/);
    assert.equal(updates(sql).length, 2);
  });
  test("반복 적용: 지역이 채워지거나 버전이 오른 행은 조건에서 빠진다", () => { const [u] = updates(run([row()]).sql); assert.match(u, /province_code IS NULL AND district_code IS NULL AND search_region_version = 0/); });
  test("주소의 따옴표·주석·줄바꿈·이모지는 16진수로만 들어간다", () => {
    const evil = "a'; DROP TABLE job_posting; -- \\ \" \n/* 😀 */"; const { sql } = run([row({ expectedWorkLocation: evil })]);
    assert.doesNotMatch(sql, /DROP|😀|\/\*/); assert.equal(Buffer.from(sql.match(/0x([0-9a-f]+)/)[1], "hex").toString("utf8"), evil);
  });
  test("입력 파일을 바꾸지 않고 DB·네트워크 모듈을 쓰지 않는다", () => { const text = JSON.stringify([row()]); raw(text); assert.equal(fs.readFileSync(path.join(dir, "in.json"), "utf8"), text); assert.deepEqual([...fs.readFileSync(TOOL, "utf8").matchAll(/from "([^"]+)"/g)].map(m => m[1]), ["node:fs", "node:path"]); });
});

describe("거절", () => {
  const bad = { "미검토": { reviewed: false }, "검토 문자": { reviewed: "true" }, "ID 0": { jobPostingId: 0 }, "ID 음수": { jobPostingId: -1 }, "ID 문자": { jobPostingId: "1; DROP" }, "ID 소수": { jobPostingId: 1.5 }, "ID 초과": { jobPostingId: 2 ** 53 },
    "버전 음수": { expectedVersion: -1 }, "버전 최대": { expectedVersion: 2147483647 }, "버전 문자": { expectedVersion: "0" }, "버전 없음": { expectedVersion: undefined }, "빈 주소": { expectedWorkLocation: "  " }, "긴 주소": { expectedWorkLocation: "가".repeat(501) }, "주소 없음": { expectedWorkLocation: undefined },
    "코드 짝": { provinceCode: "11" }, "없는 코드": { districtCode: "41999" }, "코드 주입": { districtCode: "41500' OR '1'='1" }, "머리글 값": { provinceCode: "provinceCode", districtCode: "districtCode" }, "코드 없음": { districtCode: undefined } };
  for (const [l, x] of Object.entries(bad)) test(l, () => refused(run([row(x)])));
  test("한 행만 잘못돼도 전체를 만들지 않음", () => refused(run([row(), row({ jobPostingId: 2, reviewed: false })])));
  test("중복 ID", () => refused(run([row(), row({ districtCode: "41110" })])));
  for (const [l, t] of [["빈 배열", "[]"], ["객체", "{}"], ["null", "null"], ["null 행", "[null]"], ["깨진 JSON", "[{"], ["빈 파일", ""]]) test(l, () => refused(raw(t)));
  test("이미 있는 출력 파일은 덮어쓰지 않음", () => { fs.writeFileSync(path.join(dir, "out.sql"), "기존"); const r = run([row()]); assert.notEqual(r.status, 0); assert.equal(r.sql, "기존"); });
  test("입력과 출력이 같으면 거절하고 입력 보존", () => { const f = path.join(dir, "same.json"), t = JSON.stringify([row()]); fs.writeFileSync(f, t); for (const o of [f, path.join(dir, ".", "x", "..", "same.json")]) assert.notEqual(spawnSync(process.execPath, [TOOL, f, o]).status, 0); assert.equal(fs.readFileSync(f, "utf8"), t); });
  test("인자가 모자라면 거절", () => { for (const a of [[], [path.join(dir, "in.json")]]) assert.notEqual(spawnSync(process.execPath, [TOOL, ...a]).status, 0); });
});
