// App.tsx 전체를 jsdom에서 렌더링해 고용주 '공고 등록' 화면(FarmJobCreate)의 실제 API 연결 흐름을 확인한다(검증자 작성, 2026-12-01).
// 모든 fetch는 모의 함수이며 실제 서버·DB로 나가지 않는다(모의하지 않은 경로는 599로 기록). 카카오 SDK는 직접 만든 모의 객체이고
// 지도 키는 가짜 값이다. 실제 브라우저 렌더링·Security 체인·DB 저장·카카오 지도 동작은 검증하지 않는다.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { EMPLOYER, WORKER, byText, click, deferred, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { MINE_URL, mineBody, empPosting, empSchedule } from "./farm-employer-support.mjs";
import { ADDRESS, CREATE_TIMEOUT, CREATE_URL, CSRF_URL, FAKE_KEY, ME_URL, OPTIONS, OPTIONS_TIMEOUT, OPTIONS_URL, PLACE, created,
  createCalls, csrfOk, fakeKakao, optionCalls, posts } from "./farm-job-create-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer({ VITE_KAKAO_MAP_JAVASCRIPT_KEY: FAKE_KEY });
after(() => vite.close());
const { default: App } = await vite.ssrLoadModule("/src/app/App.tsx");
const { agriworkName } = await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");

const OTHER = { ...EMPLOYER, id: 2003, name: "다른 가상 고용주" };
let fx, clock, root, container, member, fake, scripts, realAppend;
const settle = async (n = 16) => { await act(async () => { await flush(n); }); };
async function mount() {
  container = document.createElement("div"); document.body.append(container);
  root = createRoot(container);
  await act(async () => { root.render(h(App)); });
  await settle();
}
async function unmount() { await act(async () => { root.unmount(); }); root = null; container.remove(); }
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const openFarm = () => press(byText(container, ".studio-links button", agriworkName));
const nav = text => press(byText(container, ".bottom-nav button", text));
const $ = s => container.querySelector(s);
const text = () => container.textContent;
const form = () => [...container.querySelectorAll("form")].find(f => f.querySelector("input[name=title]"));
const field = name => form().querySelector(`[name="${name}"]`);
async function type(name, value) { await act(async () => { setInput(field(name), value); }); await settle(4); }
async function choose(name, value) {
  const select = field(name);
  await act(async () => {
    Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(select, value);
    select.dispatchEvent(new window.Event("change", { bubbles: true }));
  });
  await settle(4);
}
async function typeQuery(value) {
  const input = byText(container, "label", "품목 검색").querySelector("input");
  await act(async () => { setInput(input, value); }); await settle(4);
}
const writes = () => fx.calls.filter(c => c.method !== "GET").map(c => c.method + " " + c.url);
const alerts = () => [...container.querySelectorAll("[role=alert]")].map(e => e.textContent);
const workdays = () => [...container.querySelectorAll(".farm-home-calendar-grid button")].filter(b => !b.disabled);
async function submitForm() { await act(async () => { form().requestSubmit(); }); await settle(); }
async function openCreate() { await mount(); await openFarm(); await nav("공고 등록"); }

// 정상 입력: 서버 선택지에서 실제 코드 선택 → 주소 검색 → 결과 선택 → 확정 → 미래 근무일 2개
async function fillValid({ confirmPin = true } = {}) {
  await type("title", "[가상] 사과 수확");
  await typeQuery("사과");
  await choose("cropCode", "FT01010100010100");
  // 갱신(2026-12-01 작업군 단일 선택): 이전에는 choose("workTypeCode", "0058")로 작업형태를 골랐다. 새 화면에는 그 입력이 없다.
  await choose("workGroupId", "OPEN_FIELD_HARVEST");
  await act(async () => { setInput(field("description"), "사과 수확과 선별 작업"); }); await settle(4);
  await choose("experience", "경력 필요");
  await type("benefits", "이천역 집결, 왕복 차량");
  await choose("districtCode", "41500");
  await type("place", "장호원읍 샘터길 12");
  await press(byText(container, "button", "작업지 주소 검색"));
  fake.reply([PLACE]); await settle();
  await press(byText(container, ".farm-location-results button", ADDRESS));
  if (confirmPin) await press(byText(container, "button", "이 위치로 확정"));
  await press(field("searchRegionConfirmed"));
  for (const [label,value] of [["근무 시작","08:00"],["근무 종료","17:00"],["무급 휴게 시작","12:00"],["무급 휴게 종료","13:00"]]) {
    const picker = container.querySelector(`summary[aria-label="${label} 선택"]`).parentElement;
    picker.open=true;await press([...picker.querySelectorAll("button")].find(button=>button.textContent===value));
  }
  const days = workdays().slice(-2);
  for (const day of days) await press(day);
  return days.map(d => d.getAttribute("aria-label").slice(0, 10));
}

beforeEach(() => {
  localStorage.clear(); sessionStorage.clear();
  fx = installFetch(); clock = installApplyTimers([CREATE_TIMEOUT, OPTIONS_TIMEOUT]); member = EMPLOYER;
  fx.always("GET", ME_URL, () => member ? json(200, member) : json(401, {}))
    .always("GET", MINE_URL, () => json(200, mineBody([])))
    .always("GET", OPTIONS_URL, () => json(200, OPTIONS))
    .always("GET", "/api/farm/job-search/options", () => json(200, { crops: OPTIONS.crops, districts: [{ provinceCode: "41", code: "41500", provinceName: "경기도", name: "이천시" }] }));
  fake = fakeKakao(); window.kakao = { maps: fake.maps };
  scripts = []; realAppend = document.head.append;
  document.head.append = function (...nodes) {
    const rest = nodes.filter(node => !(node?.tagName === "SCRIPT" && /^https?:/.test(node.src ?? "")));
    for (const node of nodes) if (!rest.includes(node)) scripts.push(node);
    return rest.length ? realAppend.apply(this, rest) : undefined;
  };
});
afterEach(async () => {
  if (root) await unmount();
  clock.restore(); document.head.append = realAppend; delete window.kakao;
  assert.deepEqual(scripts, [], "외부 지도 스크립트를 붙이지 않음(모의 SDK 사용)");
});

describe("등록 화면 진입·선택지", () => {
  // 갱신(2026-12-01): 이전 이름 "…품목·작업형태는 서버 코드…", 이전 기대 작업형태 선택지 ["", "0058", "0001"].
  // 새 계약: 작업형태 드롭다운 없음(서버가 workTypes를 보내도 표시하지 않음). 품목·작업군 기대는 그대로 유지한다.
  test("진입 시 서버 선택지 조회(/me 전후 확인), 품목은 서버 코드, 작업형태 입력 없음, 작업군은 6개 중 직접 선택(기본값 없음)", async () => {
    await openCreate();
    assert.equal(optionCalls(fx).length, 1);
    assert.deepEqual([...field("cropCode").options].map(o => o.value), ["", ...OPTIONS.crops.map(c => c.code)]);
    assert.equal(form().querySelector('[name="workTypeCode"]'), null, "작업형태 입력 없음");
    assert.ok(!/작업형태/.test(form().textContent), "작업형태 문구 없음");
    assert.deepEqual([...field("workGroupId").options].map(o => o.value), ["", "OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING",
      "OPEN_FIELD_PESTICIDE_SPRAYING", "FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"]);
    assert.equal(field("workGroupId").value, "");
    assert.equal(form().querySelector("fieldset").disabled, false);
  });
  test("선택지 조회 중에는 입력 잠금·안내, 실패 시 오류와 다시 조회 → 성공하면 입력 가능", async () => {
    const reply = deferred(); fx.on("GET", OPTIONS_URL, reply.promise);
    await openCreate();
    // 갱신(2026-12-01): 이전 안내 /서버의 품목·작업형태를 불러오고 있어요/ → 품목만 조회한다는 새 안내
    assert.match(text(), /서버의 품목을 불러오고 있어요/);
    assert.equal(form().querySelector("fieldset").disabled, true);
    reply.resolve(json(500, {})); await settle();
    assert.ok(alerts().some(a => /등록 선택지를 불러오지 못했어요/.test(a)));
    assert.equal(form().querySelector("fieldset").disabled, true);
    await press(byText(container, "button", "등록 선택지 다시 조회"));
    assert.equal(optionCalls(fx).length, 2);
    assert.equal(form().querySelector("fieldset").disabled, false);
  });
  test("선택지 조회 중 계정이 바뀌면 양식 대신 로그인 확인 안내", async () => {
    fx.on("GET", OPTIONS_URL, () => { member = OTHER; return json(200, OPTIONS); });
    await openCreate();
    assert.equal(form(), undefined);
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    assert.deepEqual(writes(), []);
  });
  test("품목 검색은 서버 선택지 안에서만 걸러지고, 선택한 실제 코드는 검색어가 바뀌어도 유지", async () => {
    await openCreate();
    await typeQuery("사과");
    assert.deepEqual([...field("cropCode").options].map(o => o.value), ["", "FT01010100010100"]);
    await choose("cropCode", "FT01010100010100");
    await typeQuery("배추");
    assert.deepEqual([...field("cropCode").options].map(o => o.value), ["", "FT01010100010100", "VC02100100100102"]);
    assert.equal(field("cropCode").value, "FT01010100010100");
    await typeQuery("없는 품목");
    assert.equal(field("cropCode").value, "FT01010100010100");
  });
});

describe("정상 등록", () => {
  test("입력 → 위치 확정 → 등록: 순서 /me·CSRF·/me·POST·/me, 실제 코드·확정 좌표·항목별 안내 저장, 결과 표시, 브라우저 저장 없음", async () => {
    csrfOk(fx); fx.on("POST", CREATE_URL, created());
    await openCreate();
    const dates = await fillValid();
    const stored = JSON.stringify({ ...localStorage });
    const before = fx.calls.length;
    await submitForm();
    assert.deepEqual(fx.calls.slice(before).map(c => c.method + " " + c.url),
      ["GET " + ME_URL, "GET " + CSRF_URL, "GET " + ME_URL, "POST " + CREATE_URL, "GET " + ME_URL]);
    const body = JSON.parse(createCalls(fx)[0].init.body);
    assert.deepEqual(body, {
      title: "[가상] 사과 수확", description: "사과 수확과 선별 작업\n\n[필요 경력]\n경력 필요\n\n[복리후생·교통 안내]\n이천역 집결, 왕복 차량",
      // 갱신(2026-12-01): 이전 기대 본문에 workTypeCode: "0058"이 있었다. 새 계약은 작업형태를 보내지 않는다(본문 전체 일치 검사는 유지).
      // 갱신(2026-12-03 서버 검색): 화면에서 고르고 확인한 검색 지역이 본문에 들어간다(본문 전체 일치 검사는 유지).
      provinceCode: "41", districtCode: "41500",
      cropCode: "FT01010100010100", workGroupId: "OPEN_FIELD_HARVEST", workLocation: ADDRESS,
      latitude: 37.1311111, longitude: 127.5977777, timeZone: "GMT+9", headcount: 2, dailyWage: 120000,
      schedules: dates.map(d => ({ workDate: d, plannedStartAt: d + "T08:00:00", plannedEndAt: d + "T17:00:00", breakStartAt: d + "T12:00:00", breakEndAt: d + "T13:00:00" })),
    });
    assert.match(text(), /공고를 등록했어요/);
    assert.match(text(), /공고 번호 501 · 근무일 2일 · 하루 2명/);
    assert.equal(JSON.stringify({ ...localStorage }), stored, "브라우저 저장소에 공고·응답 저장 없음");
    assert.deepEqual(writes(), ["POST " + CREATE_URL]);
  });
  test("성공 후 '내 공고 확인' → 내 공고 탭으로 이동하고 서버 목록 다시 조회", async () => {
    csrfOk(fx); fx.on("POST", CREATE_URL, created());
    await openCreate(); await fillValid(); await submitForm();
    const mine = fx.calls.filter(c => c.url === MINE_URL).length;
    await press(byText(container, "button", "내 공고 확인"));
    assert.ok(fx.calls.filter(c => c.url === MINE_URL).length > mine, "내 공고 서버 재조회");
    assert.equal(form(), undefined, "등록 화면을 떠남");
    assert.ok(!/공고를 등록했어요/.test(text()));
  });
  test("성공 후 '다른 공고 등록' → 빈 새 양식(이전 제목·주소·확정 좌표 없음), 다시 등록 가능", async () => {
    csrfOk(fx); fx.on("POST", CREATE_URL, created());
    await openCreate(); await fillValid(); await submitForm();
    await press(byText(container, "button", "다른 공고 등록"));
    assert.equal(field("title").value, "");
    assert.equal(field("place").value, "");
    assert.deepEqual(["pinAddress", "latitude", "longitude", "pinConfirmed"].map(n => field(n).value), ["", "", "", ""]);
    assert.equal(field("dates").value, "");
    csrfOk(fx); fx.on("POST", CREATE_URL, created({ jobPostingId: 502 }));
    await fillValid(); await submitForm();
    assert.match(text(), /공고 번호 502/);
    assert.equal(posts(fx).length, 2);
  });
  test("빠른 중복 submit은 POST 1회", async () => {
    csrfOk(fx); const reply = deferred(); fx.on("POST", CREATE_URL, reply.promise);
    await openCreate(); await fillValid();
    await act(async () => { form().requestSubmit(); form().requestSubmit(); }); await settle();
    await act(async () => { form().requestSubmit(); }); await settle();
    assert.match(byText(container, "button", "공고 등록 중").textContent, /공고 등록 중/);
    reply.resolve(created()(createCalls(fx)[0])); await settle();
    assert.equal(posts(fx).length, 1);
  });
});

describe("입력 오류·전처리 실패·결과 미확정", () => {
  test("HTML 필수 입력 누락도 등록 버튼 근처에 안내하고 서버로 전송하지 않음", async () => {
    await openCreate();
    await submitForm();
    const alert = form().querySelector('[role=alert]');
    assert.match(alert.textContent, /공고 제목을 확인/);
    assert.equal(alert.nextElementSibling.type, 'submit');
    assert.equal(posts(fx).length, 0);
    await fillValid(); await press(field('searchRegionConfirmed')); await submitForm();
    assert.match(form().querySelector('[role=alert]').textContent, /확인란에 체크/);
    assert.equal(posts(fx).length, 0);
    await press(field('searchRegionConfirmed')); csrfOk(fx); fx.on('POST', CREATE_URL, created());
    await submitForm(); assert.equal(posts(fx).length, 1);
  });
  test("위치 미확정·핀 이동 후 미확정이면 등록하지 않고 안내, 입력 유지(POST 없음)", async () => {
    await openCreate(); await fillValid({ confirmPin: false });
    await submitForm();
    assert.ok(alerts().some(a => /지도에서 작업장 위치를 확정/.test(a)));
    assert.equal(field("title").value, "[가상] 사과 수확");
    await press(byText(container, "button", "이 위치로 확정"));
    await act(async () => { fake.fire("click", { latLng: new fake.LatLng(37.2, 127.6) }); }); await settle();
    await submitForm();
    assert.ok(alerts().some(a => /지도에서 작업장 위치를 확정/.test(a)));
    assert.deepEqual(writes(), []);
  });
  // required 칸이 비면 requestSubmit은 브라우저 기본 검증에서 멈춘다. 기본 검증을 우회한 제출(submit 이벤트 직접 발생)에도
  // 앱 자체 검증이 막는지 확인한다.
  test("작업군 미선택·근무일 없음은 등록 차단(브라우저 기본 검증 우회 시에도 앱 검증, 자동 추론 없음)", async () => {
    const rawSubmit = async () => { await act(async () => { form().dispatchEvent(new window.Event("submit", { bubbles: true, cancelable: true })); }); await settle(); };
    await openCreate(); await fillValid();
    await choose("workGroupId", "");
    assert.equal(form().checkValidity(), false, "브라우저 기본 검증도 작업군 필수");
    await rawSubmit();
    assert.ok(alerts().some(a => /작업군을 직접 선택/.test(a)));
    await choose("workGroupId", "FACILITY_HARVEST");
    await press(byText(container, "button", "전체 해제"));
    await rawSubmit();
    assert.ok(alerts().some(a => /올바른 근무일/.test(a)));
    assert.deepEqual(writes(), []);
  });
  test("전처리 실패(CSRF 500) → 오류 안내, 입력·확정 좌표 유지, POST 없음, 다시 등록 가능", async () => {
    fx.on("GET", CSRF_URL, json(500, {}));
    await openCreate(); await fillValid();
    await submitForm();
    assert.ok(alerts().some(a => /입력 내용은 유지/.test(a)));
    assert.equal(field("title").value, "[가상] 사과 수확");
    assert.equal(field("pinConfirmed").value, "yes");
    assert.equal(form().querySelector("fieldset").disabled, false);
    assert.deepEqual(posts(fx), []);
    csrfOk(fx); fx.on("POST", CREATE_URL, created());
    await submitForm();
    assert.match(text(), /공고를 등록했어요/);
  });
  test("POST 결과 미확정(500) → 다시 등록 잠금·내 공고 확인 안내, 탭 이동 후 돌아와도 유지, 재전송 없음", async () => {
    csrfOk(fx); fx.on("POST", CREATE_URL, json(500, {}));
    await openCreate(); await fillValid(); await submitForm();
    assert.ok(alerts().some(a => /다시 등록하지 말고 내 공고에서 먼저 확인/.test(a)));
    assert.ok(byText(container, "button", "내 공고에서 등록 결과 확인"));
    assert.equal(form().querySelector("fieldset").disabled, true);
    await submitForm();
    await nav("홈"); await nav("공고 등록");
    assert.ok(byText(container, "button", "내 공고에서 등록 결과 확인"), "화면 이동만으로 해제되지 않음");
    assert.equal(form().querySelector("fieldset").disabled, true);
    assert.equal(posts(fx).length, 1);
  });
  test("POST 대기 중 다른 탭으로 이동 → 결과 미확정 유지, 늦은 201도 성공으로 표시하지 않음", async () => {
    csrfOk(fx); const reply = deferred(); fx.on("POST", CREATE_URL, reply.promise);
    await openCreate(); await fillValid(); await submitForm();
    await nav("홈");
    reply.resolve(created()(createCalls(fx)[0])); await settle();
    await nav("공고 등록");
    assert.ok(!/공고를 등록했어요/.test(text()));
    assert.ok(byText(container, "button", "내 공고에서 등록 결과 확인"));
    assert.equal(posts(fx).length, 1);
  });
  test("전처리 중 탭 이동 → POST 없음(늦은 CSRF 응답이 와도 전송하지 않음)", async () => {
    const csrf = deferred(); fx.on("GET", CSRF_URL, csrf.promise);
    await openCreate(); await fillValid(); await submitForm();
    await nav("홈");
    csrf.resolve(json(200, { headerName: "X-CSRF-TOKEN", token: "late" })); await settle();
    assert.deepEqual(posts(fx), []);
  });
});

describe("계정·복원", () => {
  test("다른 고용주로 다시 로그인하면 이전 입력·성공 결과를 보이지 않음", async () => {
    csrfOk(fx); fx.on("POST", CREATE_URL, created());
    await openCreate(); await fillValid(); await submitForm();
    assert.match(text(), /공고 번호 501/);
    await unmount();
    member = OTHER;
    await openCreate();
    assert.ok(!/공고 번호 501|공고를 등록했어요/.test(text()));
    assert.equal(field("title").value, "");
  });
  test("근로자 계정에는 공고 등록 화면·선택지 조회가 없음", async () => {
    member = WORKER;
    fx.always("GET", "/api/farm/job-postings?page=0&size=20", () => json(200, { jobPostings: [], page: 0, size: 20, hasNext: false }));
    await mount(); await openFarm();
    assert.equal(byText(container, ".bottom-nav button", "공고 등록"), undefined);
    assert.deepEqual(optionCalls(fx), []);
    assert.equal(form(), undefined);
  });
  test("pageshow(persisted) 복원 → 선택지 재조회·로그인 재확인 요구, 확인 후 같은 고용주면 새 양식", async () => {
    await openCreate(); await fillValid();
    await act(async () => { const e = new window.Event("pagehide"); window.dispatchEvent(e); }); await settle();
    await act(async () => { const e = new window.Event("pageshow"); Object.defineProperty(e, "persisted", { value: true }); window.dispatchEvent(e); });
    await settle();
    assert.equal(optionCalls(fx).length, 2, "복원 시 선택지 재조회");
    assert.ok(byText(container, "button", "로그인 상태 확인"));
    assert.equal(form(), undefined);
    await press(byText(container, "button", "로그인 상태 확인"));
    assert.ok(form());
    assert.equal(field("title").value, "");
    assert.deepEqual(posts(fx), []);
  });
});

// FIX_REQUEST F01 재현: 201로 공고가 이미 만들어진 뒤 마지막 /me가 401이면 화면이 세션 만료 안내만 보여 주고,
// '로그인 상태 확인'으로 같은 고용주가 확인되면 빈 새 양식이 열려 다시 등록할 수 있다(중복 공고 위험).
// 문서(user-web/docs/farm-job-create-api.md) 계약: "성공 이후 세션 확인 실패는 결과 확인이 필요하다. 내 공고를 먼저 확인하도록 하고 새 제출을 막는다."
// 수정 후 일반 회귀 테스트로 실행한다. 원래 기대값은 유지한다.
describe("F01 회귀: 성공 뒤 세션 확인 실패", () => {
  async function createdThenSessionLost() {
    csrfOk(fx); fx.on("POST", CREATE_URL, created());
    await openCreate(); await fillValid();
    let lost = false;
    fx.always("GET", ME_URL, () => {
      if (createCalls(fx).length && !lost) { lost = true; return json(401, {}); }
      return member ? json(200, member) : json(401, {});
    });
    await submitForm();
    assert.equal(posts(fx).length, 1);
  }
  test("201 뒤 세션 확인 실패 → 등록 결과 확인 필요 안내와 '내 공고에서 등록 결과 확인' 제공", async () => {
    await createdThenSessionLost();
    assert.ok(alerts().some(a => /내 공고에서 (먼저 )?확인/.test(a)), JSON.stringify(alerts()));
    assert.ok(byText(container, "button", "내 공고에서 등록 결과 확인"), "결과 확인 버튼");
  });
  test("201 뒤 세션 확인 실패 → 같은 고용주로 다시 확인돼도 내 공고 확인 전에는 새 등록을 열지 않음", async () => {
    await createdThenSessionLost();
    await press(byText(container, "button", "로그인 상태 확인"));
    assert.ok(!form() || form().querySelector("fieldset").disabled, "새 등록 양식이 바로 열리면 안 됨");
    assert.ok(byText(container, "button", "내 공고에서 등록 결과 확인"));
    assert.equal(posts(fx).length, 1);
  });
});


describe("PR #76: 미확정 공고 확인 후 별개 공고 등록", () => {
  test("내 공고 확인만으로는 차단 유지, 공고 번호와 요청 내용 확인 후 새 폼·새 POST", async () => {
    await openCreate();await fillValid();
    csrfOk(fx);
    fx.on("POST",CREATE_URL,()=>{throw new TypeError("저장은 됐지만 응답 유실");});
    await submitForm();
    assert.ok(text().includes("내 공고에서 등록 결과 확인"));
    const original=JSON.parse(posts(fx)[0].init.body);
    const saved=empPosting(501,{/* 갱신(2026-12-01): 새 요청으로 저장된 공고는 workTypeCode null. 이전 픽스처는 기본값 "0003"(DRAFT가 "0058"로 덮음)이었다. */ ...original,workTypeCode:null,workTypeName:null,schedules:original.schedules.map((row,i)=>empSchedule(9001+i,row.workDate,{...row,remainingSlots:original.headcount}))});
    fx.always("GET",MINE_URL,()=>json(200,mineBody([saved])));
    await press(byText(container,"button","내 공고에서 등록 결과 확인"));
    await nav("공고 등록");
    assert.ok(text().includes("내 공고에서 등록 결과 확인"),"목록 조회 뒤에도 미확정 유지");
    const recovery=container.querySelector('[aria-label="미확정 등록 결과 확인"]');
    await act(async()=>{setInput(recovery.querySelector('input[type=number]'),"501");});await settle();
    await press(recovery.querySelector('input[type=checkbox]'));
    await press(byText(container,"button","이 요청 확인 완료"));
    assert.equal(container.querySelector('[aria-label="미확정 등록 결과 확인"]'),null);
    assert.equal(field("title").value,"","최초 입력을 재전송하지 않도록 새 폼으로 초기화");
    assert.equal(posts(fx).length,1,"복구는 조회만 수행");
    await fillValid();await type("title","별개의 두 번째 공고");
    csrfOk(fx);fx.on("POST",CREATE_URL,created({jobPostingId:502}));
    await submitForm();
    assert.equal(posts(fx).length,2);
    assert.equal(JSON.parse(posts(fx)[1].init.body).title,"별개의 두 번째 공고");
    assert.ok(text().includes("공고 번호 502"));
  });
});

// PR #76 재검증 보완(검증자 작성, 2026-12-01). 모의 카카오 SDK·모의 fetch만 사용한다.
describe("PR #76 재검증 보완: 화면 연결", () => {
  test("확정 뒤 핀을 범위 밖으로 옮기면 이전 확정 좌표로 제출되지 않음(POST 없음)", async () => {
    csrfOk(fx); fx.on("POST", CREATE_URL, created());
    await openCreate(); await fillValid();
    assert.equal(field("pinConfirmed").value, "yes");
    await act(async () => { fake.fire("click", { latLng: new fake.LatLng(36.7999999, 127.6) }); }); await settle();
    assert.equal(field("latitude").value, ""); assert.equal(field("pinConfirmed").value, "");
    await submitForm();
    assert.deepEqual(posts(fx), [], "이전 확정 좌표로 등록하지 않음");
    assert.ok(alerts().some(a => /허용 범위|작업장 위치/.test(a)), JSON.stringify(alerts()));
  });
  test("미확정 뒤 잘못된 공고 번호로 확인하면 차단 유지·안내, 양식 제출 불가", async () => {
    await openCreate(); await fillValid();
    csrfOk(fx); fx.on("POST", CREATE_URL, () => { throw new TypeError("응답 유실"); });
    await submitForm();
    const original = JSON.parse(posts(fx)[0].init.body);
    const saved = empPosting(501, { /* 갱신(2026-12-01): 새 요청으로 저장된 공고는 workTypeCode null. 이전 픽스처는 기본값 "0003"(DRAFT가 "0058"로 덮음)이었다. */ ...original, workTypeCode: null, workTypeName: null, schedules: original.schedules.map((row, i) => empSchedule(9001 + i, row.workDate, { ...row, remainingSlots: original.headcount })) });
    fx.always("GET", MINE_URL, () => json(200, mineBody([saved])));
    const recovery = () => container.querySelector('[aria-label="미확정 등록 결과 확인"]');
    assert.ok(byText(recovery(), "button", "이 요청 확인 완료").disabled, "번호·확인 체크 전 비활성");
    await act(async () => { setInput(recovery().querySelector("input[type=number]"), "777"); }); await settle();
    assert.ok(byText(recovery(), "button", "이 요청 확인 완료").disabled, "확인 체크 전 비활성");
    await press(recovery().querySelector("input[type=checkbox]"));
    await press(byText(recovery(), "button", "이 요청 확인 완료"));
    assert.ok(recovery(), "차단 유지");
    assert.ok(alerts().some(a => /일치하지/.test(a)), JSON.stringify(alerts()));
    await submitForm();
    assert.equal(posts(fx).length, 1, "재전송 없음");
  });
});

test("근무·휴게 시간은 미선택으로 시작하고 30분 단위로 고른다",async()=>{
  await openCreate();
  for(const name of ["start","end","rs","re"])assert.equal(field(name).value,"");
  const summary=container.querySelector('summary[aria-label="근무 시작 선택"]');
  assert.match(summary.textContent,/-- : --/);
  const picker=summary.parentElement;picker.open=true;
  const buttons=[...picker.querySelectorAll('button')].filter(button=>/^\d{2}:\d{2}$/.test(button.textContent));
  assert.equal(buttons.length,48);assert.ok(buttons.every(button=>/:(00|30)$/.test(button.textContent)));
  await press(buttons.find(button=>button.textContent==="08:30"));
  assert.equal(field("start").value,"08:30");assert.equal(picker.open,false);
});
