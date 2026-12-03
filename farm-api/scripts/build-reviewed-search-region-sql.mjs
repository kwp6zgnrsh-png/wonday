// 검토 완료 JSON -> 조건부 UPDATE SQL 생성. DB 드라이버·네트워크 사용 없음.
import fs from "node:fs";
import path from "node:path";
const [input, output] = process.argv.slice(2);
if (!input || !output || path.resolve(input) === path.resolve(output)) throw new Error("검토완료 JSON과 다른 출력 SQL 경로를 지정하세요.");
const csv = fs.readFileSync(new URL("../src/main/resources/reference/search-regions.csv", import.meta.url), "utf8");
const allowed = new Set(csv.trim().split(/\r?\n/).slice(1).map(line => line.split(",").slice(0, 2).join(":")));
const rows = JSON.parse(fs.readFileSync(input, "utf8")), ids = new Set();
if (!Array.isArray(rows) || !rows.length) throw new Error("검토한 공고 목록이 필요합니다.");
const statements = rows.map(row => {
  if (row.reviewed !== true || !Number.isSafeInteger(row.jobPostingId) || row.jobPostingId <= 0 ||
    !Number.isInteger(row.expectedVersion) || row.expectedVersion < 0 || row.expectedVersion >= 2147483647 ||
    typeof row.expectedWorkLocation !== "string" || !row.expectedWorkLocation.trim() || row.expectedWorkLocation.length > 500 ||
    !allowed.has(row.provinceCode + ":" + row.districtCode) || ids.has(row.jobPostingId)) throw new Error("검토 여부·ID·주소·지역 코드·버전을 확인하세요.");
  ids.add(row.jobPostingId);
  const address = Buffer.from(row.expectedWorkLocation, "utf8").toString("hex");
  return "UPDATE job_posting SET province_code = '" + row.provinceCode + "', district_code = '" + row.districtCode +
    "', search_region_version = search_region_version + 1, search_region_confirmed_at = UTC_TIMESTAMP(6), search_region_source = 'REVIEWED_BATCH'" +
    " WHERE id = " + row.jobPostingId + " AND province_code IS NULL AND district_code IS NULL AND search_region_version = " +
    row.expectedVersion + " AND BINARY work_location = 0x" + address + ";\nSELECT " + row.jobPostingId + " AS job_posting_id, ROW_COUNT() AS updated_rows;";
});
if (fs.existsSync(output)) throw new Error("기존 출력 파일은 덮어쓰지 않습니다.");
fs.writeFileSync(output, "-- 검토한 지역 미등록 공고만 보완합니다. 주소·좌표·약정은 보존합니다.\nSTART TRANSACTION;\n" +
  statements.join("\n") + "\nCOMMIT;\n", { encoding: "utf8", flag: "wx" });
console.log("SQL 생성 완료: " + rows.length + "건. DB 실행 없음.");
