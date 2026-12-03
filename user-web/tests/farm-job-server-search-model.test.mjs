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

const maxTarget = 4096, reservedPrefix = "/api/farm/job-postings?page=2147483647&size=100";
const dateList = n => Array.from({length:n},(_,i)=>new Date(Date.UTC(2026,0,i+1)).toISOString().slice(0,10));
test("[PR126 P2-1] 366일·품목 100개의 복합 조건은 전송 크기 한도로 거절",()=>{
 assert.throws(()=>normalize({...empty,dates:dateList(366),cropCodes:Array.from({length:100},(_,i)=>"C"+i)}),/4,096바이트/);
});
test("[PR126 P2-1] 인코딩 주소 4096 경계는 허용하고 1바이트 초과는 거절",()=>{
 const dates=dateList(Math.floor((maxTarget-reservedPrefix.length-4)/17));
 const remaining=maxTarget-reservedPrefix.length-dates.length*17-3;
 const value={...empty,dates,q:"a".repeat(remaining)};
 const encoded=params(value).toString();
 assert.equal(reservedPrefix.length+1+encoded.length,maxTarget);
 assert.doesNotThrow(()=>normalize(value));
 assert.throws(()=>normalize({...value,q:value.q+"a"}),/줄여/);
});
test("[PR126 P2-1] 한글·특수문자는 UTF-8 퍼센트 인코딩 길이로 검사",()=>{
 const dates=dateList(200),q="가".repeat(80);
 assert.ok(reservedPrefix.length+1+new URLSearchParams([...dates.map(d=>["dates",d]),["q",q]]).toString().length>maxTarget);
 assert.throws(()=>normalize({...empty,dates,q}),/줄여/);
 assert.doesNotThrow(()=>normalize({...empty,dates:dateList(100),q}));
});

// PR #126 P2 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
const SPECIAL = "~*-._!'()+&%=#/?", SPECIAL_ENCODED = "%7E*-._%21%27%28%29%2B%26%25%3D%23%2F%3F";
const sizeOf = v => reservedPrefix.length + 1 + params(v).toString().length;
test("[P2-1 보강] 특수문자·공백의 인코딩 결과가 서버 검사와 같은 문자열", () => { assert.equal(params({ ...empty, q: SPECIAL + " 가" }).toString(), "q=" + SPECIAL_ENCODED + "+%EA%B0%80"); });
for (const [l, tail] of [["영문", "a"], ["한글", "가"], ["특수문자", "&"], ["이모지", "😀"], ["공백 포함", "a b"]]) test("[P2-1 보강] " + l + "로 끝나도 정확히 4096 허용, 한 글자 더하면 거절", () => {
  let found = null;
  for (let n = 220; n <= 238 && !found; n++) for (let k = 0; k < 90 && !found; k++) { const v = { ...empty, dates: dateList(n), q: "b".repeat(k) + tail }; const raw = new URLSearchParams([...v.dates.map(d => ["dates", d]), ["q", v.q]]).toString(); if (reservedPrefix.length + 1 + raw.length === maxTarget) found = v; }
  assert.ok(found); assert.equal(sizeOf(found), maxTarget); assert.throws(() => normalize({ ...found, q: found.q + "c" }), /줄여/); assert.equal(sizeOf(found), maxTarget, "입력 객체 불변");
});
test("[P2-1 보강] 크기는 중복·하위 지역·검색어를 정리한 뒤 계산", () => { assert.doesNotThrow(() => normalize({ ...empty, dates: [...dateList(180), ...dateList(180)] })); assert.doesNotThrow(() => normalize({ ...empty, dates: dateList(230), q: "사과 ".repeat(200) })); });
test("[P2-1 보강] 개별 한도 안이어도 합쳐서 넘으면 거절, 하나를 줄이면 허용", () => { const crops = Array.from({ length: 100 }, (_, i) => "FT01010100" + String(i).padStart(6, "0")); assert.doesNotThrow(() => normalize({ ...empty, cropCodes: crops })); assert.throws(() => normalize({ ...empty, cropCodes: crops, dates: dateList(120) }), /줄여/); assert.doesNotThrow(() => normalize({ ...empty, cropCodes: crops.slice(0, 50), dates: dateList(120) })); });
test("[P2-1 보강] 날짜만 366개도 거절(개별 개수 한도와 별개), 조건 없음은 허용", () => { assert.throws(() => normalize({ ...empty, dates: dateList(366) }), /4,096바이트/); assert.equal(params(empty).toString(), ""); });
