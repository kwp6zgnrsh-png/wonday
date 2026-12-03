// farmJobCreateModel.ts(등록 폼 → 서버 요청 변환) 단위 테스트(검증자 작성, 2026-12-01).
// 순수 함수만 확인한다. 실제 서버 검증(Bean Validation·Strict 역직렬화)·DB 저장은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, describe, test } from "node:test";
import { viteServer } from "./farm-login-support.mjs";
import { ADDRESS, OPTIONS, WORK_GROUPS, formData } from "./farm-job-create-support.mjs";

const vite = await viteServer();
after(() => vite.close());
const { postingDraft, postingWorkGroups, validPostingDate } = await vite.ssrLoadModule("/src/domains/farm/model/farmJobCreateModel.ts");

const build = (overrides, remove) => postingDraft(formData(overrides, remove), OPTIONS);
const rejects = (overrides, pattern, remove) => assert.throws(() => build(overrides, remove), pattern);
const MSG = {
  // 갱신(2026-12-01 작업군 단일 선택): 이전 code 문구 /품목과 작업형태를 목록에서 선택/ → 품목만 검사하는 새 문구
  text: /공고 제목은 200자 이내로/, code: /품목을 목록에서 선택/, group: /작업군을 직접 선택/,
  location: /작업지 주소를 검색하고 지도에서 작업장 위치를 확정/, coordinate: /작업장 위치를 지도에서 다시 확인/,
  number: /일급과 모집 인원은 양의 정수/, date: /올바른 근무일/, time: /시작·종료·휴게 시각을 순서대로/, length: /길이를 줄여/,
};

describe("정상 변환", () => {
  test("서버 요청 형식: 필드 집합 고정, GMT+9, JSON 숫자, 날짜 정렬·날짜별 일정, 동결 객체", () => {
    const d = build();
    // 갱신(2026-12-01): 이전 기대 필드 집합에 workTypeCode가 있었다. 새 계약은 작업형태를 만들거나 보내지 않으므로 필드 집합에서 뺐다(고정 집합 검사는 유지).
    assert.deepEqual(Object.keys(d).sort(), ["cropCode", "dailyWage", "description", "districtCode", "headcount", "latitude", "longitude", "provinceCode", "schedules",
      "timeZone", "title", "workGroupId", "workLocation"]);
    // 갱신(2026-12-03 서버 검색): 신규 등록은 검색 지역 코드가 필수다. 고정 집합 검사는 유지하고 값과 누락·미확인 거절을 더했다.
    assert.deepEqual([d.provinceCode, d.districtCode], ["41", "41500"]);
    for (const bad of [{ provinceCode: "" }, { districtCode: "" }, { provinceCode: "11" }, { districtCode: "4150" }, { searchRegionConfirmed: "" }]) assert.throws(() => build(bad), JSON.stringify(bad));
    assert.equal(d.timeZone, "GMT+9");
    assert.equal(d.workLocation, ADDRESS);
    assert.deepEqual([d.latitude, d.longitude, d.headcount, d.dailyWage], [37.1234567, 127.5678901, 2, 120000]);
    assert.deepEqual(d.schedules, [
      { workDate: "2026-12-20", plannedStartAt: "2026-12-20T08:00:00", plannedEndAt: "2026-12-20T17:00:00", breakStartAt: "2026-12-20T12:00:00", breakEndAt: "2026-12-20T13:00:00" },
      { workDate: "2026-12-21", plannedStartAt: "2026-12-21T08:00:00", plannedEndAt: "2026-12-21T17:00:00", breakStartAt: "2026-12-21T12:00:00", breakEndAt: "2026-12-21T13:00:00" },
    ]);
    const body = JSON.stringify(d);
    assert.match(body, /"latitude":37\.1234567,/);
    assert.match(body, /"headcount":2,/);
    assert.match(body, /"dailyWage":120000,/);
    assert.ok(Object.isFrozen(d) && Object.isFrozen(d.schedules) && Object.isFrozen(d.schedules[0]));
  });
  test("폼에 섞인 소유자 ID·모집 상태·공고 번호 등 임의 필드는 요청에 들어가지 않음", () => {
    const d = build({ employerId: "9999", status: "CLOSED", jobPostingId: "77", recruiting: "true", ownerId: "1" });
    for (const key of ["employerId", "status", "jobPostingId", "recruiting", "ownerId"]) assert.ok(!(key in d), key);
    assert.ok(d.schedules.every(s => !("status" in s) && !("workScheduleId" in s)));
  });
  test("휴게 두 칸을 모두 비우면 날짜별 휴게는 null", () => {
    const d = build({ rs: "", re: "" });
    assert.ok(d.schedules.every(s => s.breakStartAt === null && s.breakEndAt === null));
  });
  test("중복 날짜·앞뒤 공백은 한 날짜로 정리", () => {
    const d = build({ dates: " 2026-12-21 ,2026-12-20,2026-12-21" });
    assert.deepEqual(d.schedules.map(s => s.workDate), ["2026-12-20", "2026-12-21"]);
  });
  test("코드 값은 공백만 정리하고, 화면 이름으로 코드를 추정하지 않음", () => {
    assert.equal(build({ cropCode: " FT01010100010100 " }).cropCode, "FT01010100010100");
    rejects({ cropCode: "사과(가상 코드)" }, MSG.code);
    // 갱신(2026-12-01): 이전에는 workTypeCode "수확"·"58"을 거절했다. 새 계약은 작업형태 입력을 읽지 않으므로,
    // 폼에 남은 값이 있어도 요청에 들어가지 않고 작업군에서 추론한 코드도 생기지 않는지 확인한다.
    for (const stray of ["수확", "58", "0058"]) assert.ok(!("workTypeCode" in build({ workTypeCode: stray })), stray);
  });
});

describe("작업 내용 결합·UTF-8 길이", () => {
  test("필요 경력·복리후생·교통 안내를 항목명과 함께 작업 내용 뒤에 결합", () => {
    const d = build({ experience: "경력 필요", benefits: "이천역 08시 집결, 왕복 차량" });
    assert.equal(d.description, "사과 수확과 선별 작업\n\n[필요 경력]\n경력 필요\n\n[복리후생·교통 안내]\n이천역 08시 집결, 왕복 차량");
    assert.equal(build({ benefits: "중식 제공" }).description, "사과 수확과 선별 작업\n\n[복리후생·교통 안내]\n중식 제공");
    assert.equal(build({ experience: "경력 무관" }).description, "사과 수확과 선별 작업\n\n[필요 경력]\n경력 무관");
  });
  test("결합 결과가 UTF-8 65535바이트면 허용, 65536바이트면 거절(한글 3바이트 기준)", () => {
    const max = "가".repeat(21845); // 65535바이트
    assert.equal(new TextEncoder().encode(build({ description: max }).description).length, 65535);
    rejects({ description: max + "a" }, MSG.length);
  });
  test("작업 내용 단독은 한도 안이어도 추가 안내를 결합해 넘치면 거절", () => {
    rejects({ description: "가".repeat(21840), benefits: "가".repeat(10) }, MSG.length);
  });
});

describe("필수 항목", () => {
  test("제목·작업 내용 누락, 공백만, 제목 201자 거절(200자 허용)", () => {
    rejects({ title: "" }, MSG.text);
    rejects({ title: "   " }, MSG.text);
    rejects({ description: "  " }, MSG.text);
    rejects({}, MSG.text, ["title"]);
    assert.equal(build({ title: "가".repeat(200) }).title.length, 200);
    rejects({ title: "가".repeat(201) }, MSG.text);
  });
  // 갱신(2026-12-01): 이전 이름 "품목·작업형태가 서버 선택지에 없으면 거절". 이전 기대 workTypeCode ""·"0059" 거절 →
  // 새 계약은 작업형태가 없어도 등록 가능. 품목 거절 기대는 그대로 유지한다.
  test("품목이 서버 선택지에 없으면 거절, 작업형태는 비어 있거나 선택지 밖이어도 요청에 넣지 않음", () => {
    rejects({ cropCode: "" }, MSG.code);
    rejects({ cropCode: "UNKNOWN" }, MSG.code);
    for (const stray of ["", "0059"]) assert.ok(!("workTypeCode" in build({ workTypeCode: stray })), stray);
    assert.ok(!("workTypeCode" in build()), "작업형태 입력이 없어도 등록 요청 생성");
  });
  test("작업군은 6개 허용값만 직접 선택(목록 순서·값 고정), 빈 값·이름·소문자 거절", () => {
    assert.deepEqual(postingWorkGroups.map(x => x[0]), WORK_GROUPS);
    for (const group of WORK_GROUPS) assert.equal(build({ workGroupId: group }).workGroupId, group);
    rejects({ workGroupId: "" }, MSG.group);
    rejects({ workGroupId: "노지 수확" }, MSG.group);
    rejects({ workGroupId: "open_field_harvest" }, MSG.group);
    rejects({ workGroupId: "OTHER" }, MSG.group);
  });
});

describe("주소·확정 좌표", () => {
  test("확정한 주소와 현재 주소가 다르거나 확정 표시가 없으면 거절", () => {
    rejects({ pinAddress: "경기도 이천시 다른 주소 1" }, MSG.location);
    rejects({ pinAddress: "" }, MSG.location);
    rejects({ pinConfirmed: "" }, MSG.location);
    rejects({ pinConfirmed: "true" }, MSG.location);
    rejects({ workLocation: "", pinAddress: "" }, MSG.location);
  });
  test("주소 500자 허용, 501자 거절", () => {
    const a500 = "경기도 " + "가".repeat(496);
    assert.equal(build({ workLocation: a500, pinAddress: a500 }).workLocation.length, 500);
    const a501 = a500 + "나";
    rejects({ workLocation: a501, pinAddress: a501 }, MSG.location);
  });
  test("빈 좌표·숫자가 아닌 값·범위 초과 거절, 상세 지도와 같은 경계값 허용", () => {
    for (const [latitude, longitude] of [["", "127.1"], ["37.1", ""], [" ", "127.1"], ["abc", "127.1"], ["NaN", "127.1"], ["Infinity", "127.1"],
      ["90.0000001", "127.1"], ["-91", "127.1"], ["37.1", "180.0000001"], ["37.1", "-181"]]) {
      rejects({ latitude, longitude }, MSG.coordinate);
    }
    const edge = build({ latitude: "36.8", longitude: "128" });
    assert.deepEqual([edge.latitude, edge.longitude], [36.8, 128]);
  });
});

describe("일급·정원", () => {
  test("양의 정수만 허용: 0·음수·소수·지수·공백·문자 거절", () => {
    for (const value of ["0", "-1", "1.5", "1e3", " ", "", "abc", "+3", "0x10"]) {
      rejects({ wage: value }, MSG.number);
      rejects({ count: value }, MSG.number);
    }
  });
  test("정원은 2147483647까지, 일급은 Number.MAX_SAFE_INTEGER까지", () => {
    assert.equal(build({ count: "2147483647" }).headcount, 2147483647);
    rejects({ count: "2147483648" }, MSG.number);
    assert.equal(build({ wage: "9007199254740991" }).dailyWage, Number.MAX_SAFE_INTEGER);
    rejects({ wage: "9007199254740992" }, MSG.number);
  });
});

describe("근무일·시각", () => {
  test("근무일 누락·잘못된 날짜·0000년·빈 항목 거절", () => {
    for (const dates of ["", "2026-02-30", "2026-13-01", "2026-12-1", "0000-01-01", "2026-12-20,", "20261220"]) rejects({ dates }, MSG.date);
    rejects({}, MSG.date, ["dates"]);
  });
  test("validPostingDate: 윤년 2월 29일만 허용", () => {
    assert.equal(validPostingDate("2028-02-29"), true);
    assert.equal(validPostingDate("2026-02-29"), false);
    assert.equal(validPostingDate("2026-12-31"), true);
  });
  test("같은 날 시작이 종료보다 앞서야 함(같거나 역순 거절), 형식 오류 거절", () => {
    rejects({ start: "17:00", end: "08:00", rs: "", re: "" }, MSG.time);
    rejects({ start: "08:00", end: "08:00", rs: "", re: "" }, MSG.time);
    for (const value of ["8:00", "24:00", "08:60", "08:00:00", ""]) rejects({ start: value }, MSG.time);
    rejects({ end: "" }, MSG.time);
  });
  test("휴게는 두 칸 모두 비우거나 근무 구간 안의 유효한 구간만 허용", () => {
    rejects({ rs: "12:00", re: "" }, MSG.time);
    rejects({ rs: "", re: "13:00" }, MSG.time);
    rejects({ rs: "13:00", re: "12:00" }, MSG.time);
    rejects({ rs: "12:00", re: "12:00" }, MSG.time);
    rejects({ rs: "08:00", re: "09:00" }, MSG.time);
    rejects({ rs: "16:00", re: "17:00" }, MSG.time);
    rejects({ rs: "07:00", re: "09:00" }, MSG.time);
    rejects({ rs: "25:00", re: "26:00" }, MSG.time);
    assert.equal(build({ rs: "08:01", re: "16:59" }).schedules[0].breakEndAt, "2026-12-20T16:59:00");
  });
});


describe("PR #76: 등록·상세 지도의 좌표 범위 일치", () => {
  test("허용 범위 경계의 저장 좌표를 상세에서도 그대로 사용", async () => {
    const {getWorkplaceMap}=await vite.ssrLoadModule("/src/domains/farm/model/farmMapLocation.ts");
    for(const [latitude,longitude] of [[36.8,126.25],[38.4,128],[37.2,127.5]]) {
      const draft=build({latitude:String(latitude),longitude:String(longitude)});
      const map=getWorkplaceMap(draft.workLocation,{latitude:draft.latitude,longitude:draft.longitude});
      assert.deepEqual(map.pin,{latitude,longitude});
      for(const url of [map.previewUrl,map.detailUrl])assert.equal(new URL(url).searchParams.get("marker"),latitude+","+longitude);
    }
  });
  test("경계 바로 바깥 좌표는 hidden 필드를 직접 바꿔도 제출 변환에서 거절", () => {
    for(const [latitude,longitude] of [[36.7999999,127],[38.4000001,127],[37,126.2499999],[37,128.0000001]]) {
      rejects({latitude:String(latitude),longitude:String(longitude)},MSG.coordinate);
    }
  });
});

// 작업군 단일 선택 보완(검증자 추가, 2026-12-01): 숨은 작업형태 기본값·추론이 없는지, 작업군 거절은 그대로인지.
describe("작업군 단일 선택 보완(검증자)", () => {
  test("서버 선택지에 workTypes가 없어도 등록 요청을 만들고, 6개 작업군 어느 것에서도 작업형태 코드를 만들지 않음", () => {
    for (const group of WORK_GROUPS) {
      const d = postingDraft(formData({ workGroupId: group }), { crops: OPTIONS.crops });
      assert.equal(d.workGroupId, group);
      assert.ok(!("workTypeCode" in d), group);
      assert.ok(!JSON.stringify(d).includes("workType"), group);
    }
  });
  test("작업형태 값이 폼에 있어도 작업군 누락·빈 값·허용값 외는 그대로 거절(작업형태로 작업군을 대신하지 않음)", () => {
    rejects({ workTypeCode: "0058" }, MSG.group, ["workGroupId"]);
    rejects({ workTypeCode: "0058", workGroupId: "" }, MSG.group);
    rejects({ workTypeCode: "0058", workGroupId: "HARVEST" }, MSG.group);
  });
});
