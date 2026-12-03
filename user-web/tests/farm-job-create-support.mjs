// farm-job-create 단위 테스트 공용 픽스처(검증자 작성, 2026-12-01). *.test.mjs가 아니므로 단독 실행되지 않는다.
// 모든 값은 가상 값이다. 지도 키도 테스트 안에서 만든 가짜 문자열이며 실제 카카오 키·.env 값을 읽지 않는다.
// 카카오 SDK는 직접 만든 모의 객체다. 실제 dapi.kakao.com 스크립트·지도·주소 검색 요청을 보내지 않는다.
// 계약은 farm-api CreateJobPostingRequest/Response·JobPostingOptionsApi(소스)와 user-web/docs/farm-job-create-api.md를 따른다.
import { CSRF, EMPLOYER, json } from "./farm-login-support.mjs";

export const OPTIONS_URL = "/api/farm/job-postings/options";
export const CREATE_URL = "/api/farm/job-postings";
export const CSRF_URL = "/api/farm/auth/csrf";
export const ME_URL = "/api/farm/auth/me";
// 32자 영숫자 형식만 맞춘 가짜 키. 실제 발급 키가 아니다.
export const FAKE_KEY = "VerifierFakeKakaoKey000000000000";
export const CREATE_TIMEOUT = 20000;
export const OPTIONS_TIMEOUT = 15000;

export const OPTIONS = Object.freeze({
  crops: [{ code: "FT01010100010100", name: "사과(가상 코드)" }, { code: "FT01020100020100", name: "배(가상 코드)" },
    { code: "VC02100100100102", name: "노지가을배추" }],
  // 서버는 이전 클라이언트 호환용으로 workTypes를 계속 보낼 수 있다. 새 화면은 검사·선택하지 않는다(2026-12-01 작업군 단일 선택 계약).
  workTypes: [{ code: "0058", name: "수확" }, { code: "0001", name: "토양검정" }],
});
export const WORK_GROUPS = ["OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
  "FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"];

export const ADDRESS = "경기도 이천시 장호원읍 샘터길 12";
// 등록 폼(FormData) 기본값: 모델 검증을 모두 통과하는 가상 입력
// 갱신(2026-12-01 작업군 단일 선택): 이전 기본값 workTypeCode "0058" 제거. 새 화면에는 작업형태 입력이 없다.
export const FORM = Object.freeze({
  title: "[가상] 사과 수확", description: "사과 수확과 선별 작업", cropCode: "FT01010100010100",
  provinceCode: "41", districtCode: "41500", searchRegionConfirmed: "yes",
  workGroupId: "OPEN_FIELD_HARVEST", workLocation: ADDRESS, pinAddress: ADDRESS, pinConfirmed: "yes",
  latitude: "37.1234567", longitude: "127.5678901", wage: "120000", count: "2", dates: "2026-12-21,2026-12-20",
  start: "08:00", end: "17:00", rs: "12:00", re: "13:00", experience: "", benefits: "",
});
export function formData(overrides = {}, remove = []) {
  const form = new FormData();
  for (const [key, value] of Object.entries({ ...FORM, ...overrides })) if (!remove.includes(key)) form.append(key, value);
  return form;
}

// createFarmPosting에 넘기는 PostingDraft 기본값
// 갱신(2026-12-01 작업군 단일 선택): 이전 기본값 workTypeCode "0058" 제거. 새 요청은 작업형태를 만들거나 보내지 않는다.
export const DRAFT = Object.freeze({
  title: "[가상] 사과 수확", description: "사과 수확과 선별 작업", cropCode: "FT01010100010100",
  provinceCode: "41", districtCode: "41500",
  workGroupId: "OPEN_FIELD_HARVEST", workLocation: ADDRESS, latitude: 37.1234567, longitude: 127.5678901, timeZone: "GMT+9",
  headcount: 2, dailyWage: 120000,
  schedules: [
    { workDate: "2026-12-20", plannedStartAt: "2026-12-20T08:00:00", plannedEndAt: "2026-12-20T17:00:00", breakStartAt: "2026-12-20T12:00:00", breakEndAt: "2026-12-20T13:00:00" },
    { workDate: "2026-12-21", plannedStartAt: "2026-12-21T08:00:00", plannedEndAt: "2026-12-21T17:00:00", breakStartAt: null, breakEndAt: null },
  ],
});
export const draft = (overrides = {}) => ({ ...DRAFT, ...overrides });

// 요청 본문으로 만든 정상 201 응답(CreateJobPostingResponse 형식). mutate로 일부를 어긋나게 만든다.
export function receiptBody(request, { jobPostingId = 501, employerId = EMPLOYER.id, base = 9001, mutate } = {}) {
  const body = { jobPostingId, employerId, headcount: request.headcount,
    schedules: request.schedules.map((row, i) => ({ workScheduleId: base + i, workDate: row.workDate, status: "OPEN" })) };
  return mutate ? mutate(body) : body;
}
export const created = (options) => call => json(201, receiptBody(JSON.parse(call.init.body), options));

export const optionsOk = fx => fx.on("GET", OPTIONS_URL, json(200, OPTIONS, { "Cache-Control": "no-store" }));
export const csrfOk = (fx, body = CSRF) => fx.on("GET", CSRF_URL, json(200, body));
export const posts = fx => fx.calls.filter(c => c.method === "POST");
export const createCalls = fx => fx.calls.filter(c => c.url === CREATE_URL);
export const optionCalls = fx => fx.calls.filter(c => c.url === OPTIONS_URL);
export const sequence = fx => fx.calls.map(c => c.method + " " + c.url.replace("/api/farm", ""));
export const headerOf = (call, name) => Object.entries(call.init.headers ?? {}).find(([k]) => k.toLowerCase() === name.toLowerCase())?.[1];

// ── 직접 만든 카카오 지도 SDK 모의 객체 ──
// 실제 SDK의 kakao.maps API 중 화면이 쓰는 부분(LatLng·Map·Marker·event·services.Geocoder·load)만 흉내 낸다.
export function fakeKakao() {
  const log = { loads: 0, maps: [], markers: [], searches: [], removed: [] };
  const listeners = [];
  const pending = [];
  class LatLng {
    constructor(latitude, longitude) { this.latitude = latitude; this.longitude = longitude; }
    getLat() { return this.latitude; }
    getLng() { return this.longitude; }
  }
  class KMap {
    constructor(container, options) { this.container = container; this.center = options.center; this.level = options.level; this.relayouts = 0; log.maps.push(this); }
    setCenter(point) { this.center = point; }
    relayout() { this.relayouts++; }
  }
  class Marker {
    constructor({ map, position, draggable }) { this.map = map; this.position = position; this.draggable = draggable; log.markers.push(this); }
    getPosition() { return this.position; }
    setPosition(point) { this.position = point; }
    setMap(map) { this.map = map; }
    setDraggable(value) { this.draggable = value; }
  }
  const event = {
    addListener(target, name, handler) { listeners.push({ target, name, handler }); },
    removeListener(target, name, handler) {
      const index = listeners.findIndex(l => l.target === target && l.name === name && l.handler === handler);
      if (index >= 0) { listeners.splice(index, 1); log.removed.push(name); }
    },
  };
  class Geocoder {
    addressSearch(address, callback, options) { log.searches.push({ address, options }); pending.push({ address, callback }); }
  }
  const Status = { OK: "OK", ZERO_RESULT: "ZERO_RESULT", ERROR: "ERROR" };
  const maps = { load(callback) { log.loads++; callback(); }, LatLng, Map: KMap, Marker, event, services: { Status, Geocoder } };
  return {
    maps, log, listeners, pending, Status, LatLng,
    // 대기 중인 i번째 주소 검색에 응답한다(기본: 가장 오래된 것).
    reply(rows, status = Status.OK, index = 0) { const [item] = pending.splice(index, 1); item.callback(rows, status); return item; },
    // 지도 클릭·핀 이동 이벤트를 등록된 처리기로 보낸다.
    fire(name, arg) { for (const l of [...listeners]) if (l.name === name) l.handler(arg); },
    listenerCount: name => listeners.filter(l => l.name === name).length,
    map: () => log.maps.at(-1), marker: () => log.markers.at(-1),
  };
}
// 주소 검색 결과(카카오 형식: x=경도, y=위도 문자열)
export const place = (address_name, y, x) => ({ address_name, x: String(x), y: String(y) });
export const PLACE = place(ADDRESS, "37.1311111", "127.5977777");
