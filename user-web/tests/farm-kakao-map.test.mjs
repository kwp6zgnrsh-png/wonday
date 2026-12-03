// farmKakaoMap.ts(SDK 로더)·FarmWorkplacePicker.tsx(주소 검색→결과 선택→핀 조정→확정) 단위 테스트(검증자 작성, 2026-12-01).
// 실제 카카오 SDK·dapi.kakao.com 스크립트·지도·주소 검색 요청을 보내지 않는다. 직접 만든 모의 SDK(fakeKakao)를 쓰고,
// 문서에 붙이려는 외부(https://) script는 가로채 붙이지 않는다. 지도 키는 테스트가 만든 가짜 값(FAKE_KEY)뿐이다.
// 실제 브라우저의 지도 렌더링·드래그·크기 변경·bfcache는 검증하지 않는다(jsdom 이벤트 모의).
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { byText, click, flush, installDom, installFetch, viteServer } from "./farm-login-support.mjs";
import { installApplyTimers } from "./farm-apply-support.mjs";
import { captureConsole } from "./farm-signup-support.mjs";
import { ADDRESS, FAKE_KEY, PLACE, fakeKakao, place } from "./farm-job-create-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer({ VITE_KAKAO_MAP_JAVASCRIPT_KEY: FAKE_KEY });
after(() => vite.close());
const { default: FarmWorkplacePicker } = await vite.ssrLoadModule("/src/domains/farm/components/FarmWorkplacePicker.tsx");

const SDK = "https://dapi.kakao.com/v2/maps/sdk.js?autoload=false&libraries=services&appkey=" + FAKE_KEY;
const TIMEOUT = 15000;
let fx, clock, logs, scripts, realAppend, geo, observers;
// 모듈 안의 로딩 상태(loading)를 테스트마다 새로 시작하려고 쿼리를 바꿔 별도 인스턴스로 불러온다.
let version = 0;
const freshLoader = async () => (await vite.ssrLoadModule("/src/domains/farm/model/farmKakaoMap.ts?verifier=" + ++version)).loadKakaoMaps;
async function rejection(promise) { try { await promise; } catch (error) { return error; } assert.fail("거절되어야 함"); }

beforeEach(() => {
  fx = installFetch(); clock = installApplyTimers([TIMEOUT]); logs = captureConsole(); scripts = [];
  delete window.kakao;
  // 외부 스크립트 차단: https:// src를 가진 script는 기록만 하고 문서에 붙이지 않는다(네트워크 요청 없음).
  realAppend = document.head.append;
  document.head.append = function (...nodes) {
    const rest = nodes.filter(node => !(node?.tagName === "SCRIPT" && /^https?:/.test(node.src ?? "")));
    for (const node of nodes) if (!rest.includes(node)) scripts.push(node);
    return rest.length ? realAppend.apply(this, rest) : undefined;
  };
  // 휴대폰 현재 위치 API 호출 감시
  geo = { calls: 0 };
  Object.defineProperty(navigator, "geolocation", { configurable: true, value: {
    getCurrentPosition() { geo.calls++; }, watchPosition() { geo.calls++; return 1; }, clearWatch() {} } });
  // 지도 크기 변경 감시용 ResizeObserver
  observers = [];
  globalThis.ResizeObserver = window.ResizeObserver = class {
    constructor(callback) { this.callback = callback; this.targets = []; this.disconnected = false; observers.push(this); }
    observe(target) { this.targets.push(target); } unobserve() {} disconnect() { this.disconnected = true; }
  };
});
afterEach(async () => {
  if (root) { await act(async () => { root.unmount(); }); root = null; container.remove(); }
  document.head.append = realAppend; clock.restore(); logs.restore();
  assert.deepEqual(fx.calls.map(c => c.url), [], "지도·주소 검색은 농업 서버 fetch를 쓰지 않음");
  assert.equal(geo.calls, 0, "현재 위치 API 미사용");
  assert.deepEqual(logs.lines.filter(l => l.startsWith("error")), [], "React 경고·오류 없음");
});

describe("SDK 로더 loadKakaoMaps", () => {
  test("키 미설정·형식 오류(32자 영숫자 아님)는 스크립트 없이 '지도 설정이 필요해요'", async () => {
    const load = await freshLoader();
    for (const key of ["", "short", FAKE_KEY + "0", FAKE_KEY.slice(1), FAKE_KEY.slice(1) + "-", " " + FAKE_KEY.slice(1)]) {
      const error = await rejection(load(key));
      assert.match(error.message, /지도 설정이 필요해요/, JSON.stringify(key));
    }
    assert.deepEqual(scripts, []);
  });
  test("성공: autoload=false·services 스크립트 1개, kakao.maps.load 콜백 뒤 SDK 반환, 시간 제한 타이머 정리", async () => {
    const load = await freshLoader(); const fake = fakeKakao();
    const pending = load();
    assert.equal(scripts.length, 1);
    assert.equal(scripts[0].src, SDK, "가짜 키가 환경값으로 전달");
    assert.equal(scripts[0].async, true);
    assert.deepEqual(clock.delays(), [TIMEOUT]);
    window.kakao = { maps: fake.maps };
    scripts[0].onload();
    assert.equal(await pending, fake.maps);
    assert.equal(fake.log.loads, 1);
    assert.deepEqual(clock.delays(), []);
    assert.equal(await load(), fake.maps, "로드 후 재호출은 기존 SDK 사용");
    assert.equal(scripts.length, 1);
  });
  test("이미 services까지 준비된 SDK가 있으면 스크립트를 다시 넣지 않음", async () => {
    const load = await freshLoader(); const fake = fakeKakao();
    window.kakao = { maps: fake.maps };
    assert.equal(await load(FAKE_KEY), fake.maps);
    assert.deepEqual(scripts, []);
  });
  test("중복 호출은 같은 로딩을 공유(스크립트 1개)", async () => {
    const load = await freshLoader(); const fake = fakeKakao();
    const first = load(), second = load();
    assert.equal(first, second);
    assert.equal(scripts.length, 1);
    window.kakao = { maps: fake.maps }; scripts[0].onload();
    assert.equal(await second, fake.maps);
  });
  test("스크립트 오류 → 실패 안내·스크립트 제거·재시도 시 새 스크립트", async () => {
    const load = await freshLoader();
    const pending = load();
    scripts[0].onerror();
    assert.match((await rejection(pending)).message, /지도를 불러오지 못했어요/);
    assert.deepEqual(clock.delays(), []);
    const retry = load();
    assert.equal(scripts.length, 2, "재시도는 새 로딩");
    const fake = fakeKakao(); window.kakao = { maps: fake.maps }; scripts[1].onload();
    assert.equal(await retry, fake.maps);
  });
  test("15초 시간 초과 → 실패, 이후 늦은 onload는 무시, 재시도 가능", async () => {
    const load = await freshLoader(); const fake = fakeKakao();
    const pending = load();
    clock.fire(TIMEOUT);
    assert.match((await rejection(pending)).message, /지도를 불러오지 못했어요/);
    window.kakao = { maps: fake.maps };
    assert.equal(scripts[0].onload, null, "늦은 onload 처리기 제거");
    delete window.kakao;
    load(); assert.equal(scripts.length, 2);
  });
  test("onload 뒤 kakao.maps.load 없음·예외·services 없음은 실패", async () => {
    for (const maps of [undefined, { load() { throw new Error("sdk"); } }, { load(cb) { cb(); } }]) {
      const load = await freshLoader(); delete window.kakao;
      const pending = load();
      if (maps) window.kakao = { maps };
      scripts.at(-1).onload();
      assert.match((await rejection(pending)).message, /지도를 불러오지 못했어요/);
    }
  });
});

// ── FarmWorkplacePicker ──
let root, container, fake;
function Harness({ address, disabled }) {
  return h("form", null, h(FarmWorkplacePicker, { address, disabled }));
}
const settle = async (n = 12) => { await act(async () => { await flush(n); }); };
async function render(address = ADDRESS, disabled = false) {
  if (!root) { container = document.createElement("div"); document.body.append(container); root = createRoot(container); }
  await act(async () => { root.render(h(Harness, { address, disabled })); });
  await settle();
}
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const $ = s => container.querySelector(s);
const value = name => $(`input[name=${name}]`).value;
const pin = () => ({ pinAddress: value("pinAddress"), latitude: value("latitude"), longitude: value("longitude"), pinConfirmed: value("pinConfirmed") });
const EMPTY_PIN = { pinAddress: "", latitude: "", longitude: "", pinConfirmed: "" };
const searchButton = () => byText(container, "button", "주소 검색") ?? byText(container, "button", "주소 다시 검색");
const resultButtons = () => [...container.querySelectorAll(".farm-location-results button")];
const alertText = () => $("[role=alert]")?.textContent ?? "";
const confirm = () => press(byText(container, "button", "이 위치로 확정"));
async function search(rows = [PLACE], status) {
  await press(searchButton());
  if (rows !== null) { fake.reply(rows, status ?? fake.Status.OK); await settle(); }
}
async function pickFirst() { await search(); await press(resultButtons()[0]); }
async function event(name, arg) { await act(async () => { fake.fire(name, arg); }); await settle(); }
async function pageEvent(name, persisted = true) {
  await act(async () => { const e = new window.Event(name); Object.defineProperty(e, "persisted", { value: persisted }); window.dispatchEvent(e); });
  await settle();
}

describe("작업장 위치 선택: 주소 검색", () => {
  beforeEach(() => { fake = fakeKakao(); window.kakao = { maps: fake.maps }; });
  test("주소가 비어 있으면 검색하지 않고 안내", async () => {
    await render("");
    await press(searchButton());
    assert.match(alertText(), /작업지 주소를 먼저 입력/);
    assert.deepEqual(fake.log.searches, []);
  });
  test("현재 주소만 Geocoder에 전달(size 30·page 1), 농업 세션·CSRF·토큰 전달 경로 없음", async () => {
    await render();
    await search(null);
    assert.deepEqual(fake.log.searches, [{ address: ADDRESS, options: { size: 30, page: 1 } }]);
    assert.match($("[role=status]").textContent, /주소를 검색하고 있어요/);
    fake.reply([PLACE]); await settle();
    assert.deepEqual(resultButtons().map(b => b.textContent), [ADDRESS]);
    assert.deepEqual(clock.delays(), [], "검색 시간 제한 타이머 정리");
  });
  test("검색 결과 선택 → 지도 중심·마커가 해당 좌표(y=위도, x=경도)로 이동, 아직 미확정", async () => {
    await render();
    await pickFirst();
    const marker = fake.marker(), map = fake.map();
    assert.deepEqual([marker.getPosition().getLat(), marker.getPosition().getLng()], [37.1311111, 127.5977777]);
    assert.equal(marker.map, map, "마커 표시");
    assert.deepEqual([map.center.getLat(), map.center.getLng()], [37.1311111, 127.5977777]);
    assert.deepEqual(pin(), { pinAddress: ADDRESS, latitude: "37.1311111", longitude: "127.5977777", pinConfirmed: "" });
  });
  test("확정 → pinConfirmed=yes, 확정 버튼 비활성", async () => {
    await render();
    await pickFirst(); await confirm();
    assert.equal(pin().pinConfirmed, "yes");
    assert.ok(byText(container, "button", "작업장 위치 확정됨").disabled);
  });
  test("좌표는 7자리로 반올림해 숫자 문자열로 저장", async () => {
    await render();
    await search([place(ADDRESS, "37.123456789", "127.987654321")]); await press(resultButtons()[0]);
    assert.deepEqual([value("latitude"), value("longitude")], ["37.1234568", "127.9876543"]);
  });
  test("숫자 형식이 아니거나 범위를 벗어난 x·y 결과는 선택해도 좌표로 쓰지 않음", async () => {
    for (const row of [place(ADDRESS, "37.1", "127.5abc"), place(ADDRESS, "1e1", "127.5"), place(ADDRESS, "", "127.5"),
      place(ADDRESS, "91", "127.5"), place(ADDRESS, "37.1", "181"), place(ADDRESS, " 37.1", "127.5")]) {
      await render();
      await search([row]); await press(resultButtons()[0]);
      assert.match(alertText(), /검색된 좌표를 확인하지 못했어요/, JSON.stringify(row));
      assert.deepEqual(pin(), EMPTY_PIN);
      await act(async () => { root.unmount(); }); root = null; container.remove();
      fake = fakeKakao(); window.kakao = { maps: fake.maps };
    }
  });
  test("x·y가 문자열이 아니거나 주소명이 빈 결과는 목록에서 제외", async () => {
    await render();
    await search([{ address_name: "숫자 좌표", x: 127.5, y: 37.1 }, { address_name: " ", x: "127.5", y: "37.1" }, null, PLACE]);
    assert.deepEqual(resultButtons().map(b => b.textContent), [ADDRESS]);
  });
  test("0건 → 자세한 주소 안내, 결과·좌표 없음", async () => {
    await render();
    await search([], fake.Status.ZERO_RESULT);
    assert.match(alertText(), /검색 결과가 없어요/);
    assert.deepEqual(resultButtons(), []);
    assert.deepEqual(pin(), EMPTY_PIN);
  });
  test("검색 실패 상태 → 실패 안내", async () => {
    await render();
    await search([], fake.Status.ERROR);
    assert.match(alertText(), /주소 검색에 실패했어요/);
    assert.deepEqual(pin(), EMPTY_PIN);
  });
  test("15초 안에 응답이 없으면 시간 초과 안내, 이후 늦은 응답은 결과를 바꾸지 않음", async () => {
    await render();
    await search(null);
    await act(async () => { clock.fire(TIMEOUT); }); await settle();
    assert.match(alertText(), /주소 검색 시간이 초과/);
    fake.reply([PLACE]); await settle();
    assert.deepEqual(resultButtons(), []);
  });
  test("SDK 로딩 실패는 안내만 하고 좌표 없음(키 형식 오류 안내는 로더 테스트에서 확인)", async () => {
    delete window.kakao;
    await render();
    await press(searchButton());
    assert.equal(scripts.length, 1);
    await act(async () => { scripts[0].onerror(); }); await settle();
    assert.match(alertText(), /지도를 불러오지 못했어요/);
    assert.deepEqual(pin(), EMPTY_PIN);
  });
});

describe("작업장 위치 선택: 핀 조정·재확정", () => {
  beforeEach(() => { fake = fakeKakao(); window.kakao = { maps: fake.maps }; });
  test("검색 결과 선택 전 지도 클릭·핀 이동으로는 위치가 생기지 않음(시·군 중심 좌표 미사용, 초기 마커 숨김)", async () => {
    await render();
    await search();
    assert.equal(fake.marker().map, null, "초기 중심 마커는 지도에 표시하지 않음");
    await event("click", { latLng: new fake.LatLng(37.5, 127.1) });
    await event("dragend");
    assert.deepEqual(pin(), EMPTY_PIN);
    assert.equal(byText(container, "button", "이 위치로 확정"), undefined, "확정 버튼 없음");
  });
  test("확정 후 지도 클릭 → 새 좌표, 확정 해제(재확정 필요)", async () => {
    await render();
    await pickFirst(); await confirm();
    await event("click", { latLng: new fake.LatLng(37.2, 127.6) });
    assert.deepEqual(pin(), { pinAddress: ADDRESS, latitude: "37.2", longitude: "127.6", pinConfirmed: "" });
    await confirm();
    assert.equal(pin().pinConfirmed, "yes");
  });
  test("확정 후 핀 끌기(dragend) → 마커 위치 좌표로 바뀌고 확정 해제", async () => {
    await render();
    await pickFirst(); await confirm();
    fake.marker().setPosition(new fake.LatLng(37.3, 127.7));
    await event("dragend");
    assert.deepEqual(pin(), { pinAddress: ADDRESS, latitude: "37.3", longitude: "127.7", pinConfirmed: "" });
  });
  // PR #76 재검증(검증자 갱신): 이전 기대는 "범위 밖 클릭은 무시하고 기존 확정(37.1311111, 127.5977777, yes) 유지"였다.
  // 새 계약 "범위를 벗어나면 안내하고 좌표·확정을 무효화"에 맞춰, 범위 밖 좌표가 선택되지 않는 점과 기존 확정 무효화를 함께 단언한다.
  test("범위를 벗어난 지도 좌표는 선택하지 않고 기존 확정도 무효화(PR #76 새 계약)", async () => {
    for (const bad of [[95, 127.6], [Number.NaN, 127.6]]) {
      await render();
      await pickFirst(); await confirm();
      assert.equal(pin().pinConfirmed, "yes");
      await event("click", { latLng: new fake.LatLng(...bad) });
      assert.deepEqual(pin(), EMPTY_PIN, String(bad));
      assert.match(alertText(), /허용 범위/);
      assert.equal(fake.marker().map, null, "범위 밖 좌표에 마커를 두지 않음");
      await act(async () => { root.unmount(); }); root = null; container.remove();
      fake = fakeKakao(); window.kakao = { maps: fake.maps };
    }
  });
  test("주소 변경 → 이전 확정 좌표 제거, 원래 주소로 되돌려도 이전 확정 재사용 불가", async () => {
    await render(ADDRESS);
    await pickFirst(); await confirm();
    await render(ADDRESS + "-1");
    assert.deepEqual(pin(), EMPTY_PIN);
    assert.deepEqual(resultButtons(), [], "이전 주소의 검색 결과 숨김");
    await render(ADDRESS);
    assert.deepEqual(pin(), EMPTY_PIN, "되돌린 주소도 다시 검색·확정 필요");
    await event("click", { latLng: new fake.LatLng(37.2, 127.6) });
    assert.deepEqual(pin(), EMPTY_PIN, "주소 변경 뒤 새 지도에서는 검색 결과 선택 전 클릭 무시");
  });
  test("이전 주소의 늦은 검색 응답은 무시", async () => {
    await render(ADDRESS);
    await search(null);
    await render("경기도 이천시 다른 길 3");
    fake.reply([PLACE]); await settle();
    assert.deepEqual(resultButtons(), []);
    assert.deepEqual(pin(), EMPTY_PIN);
    assert.equal(alertText(), "");
  });
  test("비활성(등록 중·차단) 상태에서는 검색 버튼 비활성, 지도 클릭·결과 선택 무시, 마커 끌기 해제", async () => {
    await render(ADDRESS);
    await pickFirst(); await confirm();
    await render(ADDRESS, true);
    assert.equal(searchButton().disabled, true);
    assert.equal(fake.marker().draggable, false);
    await event("click", { latLng: new fake.LatLng(37.2, 127.6) });
    assert.equal(pin().latitude, "37.1311111");
    assert.equal(pin().pinConfirmed, "yes");
  });
});

describe("작업장 위치 선택: 수명·정리", () => {
  beforeEach(() => { fake = fakeKakao(); window.kakao = { maps: fake.maps }; });
  test("pagehide 중 늦은 검색 응답·지도 클릭은 선택을 바꾸지 않음, pageshow 뒤 다시 사용 가능", async () => {
    await render();
    await search(null);
    await pageEvent("pagehide");
    fake.reply([PLACE]); await settle();
    assert.deepEqual(resultButtons(), []);
    await pageEvent("pageshow");
    await pickFirst(); await confirm();
    await pageEvent("pagehide");
    await event("click", { latLng: new fake.LatLng(37.2, 127.6) });
    assert.equal(pin().latitude, "37.1311111");
  });
  test("언마운트 → 지도 이벤트 해제·크기 감시 해제, 늦은 검색 응답에 경고 없음", async () => {
    await render();
    await search(null);
    assert.equal(fake.listenerCount("click"), 1);
    assert.equal(fake.listenerCount("dragend"), 1);
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.equal(fake.listenerCount("click"), 0);
    assert.equal(fake.listenerCount("dragend"), 0);
    assert.ok(observers.every(o => o.disconnected));
    fake.reply([PLACE]); await flush(10);
  });
  test("주소 변경 시 이전 지도 이벤트를 해제하고 새 지도에 한 번만 등록", async () => {
    await render();
    await search();
    await render(ADDRESS + "-2");
    assert.equal(fake.listenerCount("click"), 1);
    assert.equal(fake.listenerCount("dragend"), 1);
    assert.equal(fake.log.maps.length, 2);
  });
  test("지도 영역 크기 변경 시 relayout 호출", async () => {
    await render();
    await search();
    const observer = observers.at(-1);
    assert.ok(observer.targets.includes($(".farm-location-map")));
    observer.callback([]);
    assert.equal(fake.map().relayouts, 1);
  });
});

// FIX_REQUEST F02 재현: 주소 검색 중 주소를 바꾸면 이전 검색은 무시되지만 '주소를 검색하고 있어요.' 상태가 다음 검색 전까지 남는다.
// 수정 후 일반 회귀 테스트로 실행한다. 원래 기대값은 유지한다.
describe("F02 회귀: 검색 중 주소 변경", () => {
  beforeEach(() => { fake = fakeKakao(); window.kakao = { maps: fake.maps }; });
  test("검색 중 주소를 바꾸면 '검색 중' 표시가 남지 않음", async () => {
    await render(ADDRESS);
    await search(null);
    await render("경기도 이천시 다른 길 3");
    fake.reply([PLACE]); await settle();
    const statuses = [...container.querySelectorAll("[role=status]")].map(e => e.textContent);
    assert.ok(!statuses.some(s => /주소를 검색하고 있어요/.test(s)), JSON.stringify(statuses));
    assert.ok(byText(container, "button", "작업지 주소 검색"), "버튼 문구도 검색 전 상태");
  });
});

describe("지도 키 미설정", () => {
  test("키가 없는 빌드에서는 검색 시 '지도 설정이 필요해요', 스크립트·좌표 없음(위치 확정 불가 → 등록 모델이 거절)", async () => {
    delete window.kakao;
    const keyless = await viteServer(); // VITE_* 값을 모두 지운 별도 서버(키 없음)
    try {
      const { default: KeylessPicker } = await keyless.ssrLoadModule("/src/domains/farm/components/FarmWorkplacePicker.tsx");
      container = document.createElement("div"); document.body.append(container); root = createRoot(container);
      await act(async () => { root.render(h("form", null, h(KeylessPicker, { address: ADDRESS, disabled: false }))); });
      await settle();
      await press(searchButton());
      assert.match(alertText(), /지도 설정이 필요해요/);
      assert.deepEqual(scripts, []);
      assert.deepEqual(pin(), EMPTY_PIN);
    } finally { await keyless.close(); }
  });
});


describe("F02 회귀: 검색 취소 타이머 정리", () => {
  beforeEach(() => { fake = fakeKakao(); window.kakao = { maps: fake.maps }; });
  test("주소 변경은 이전 검색 타이머를 즉시 지우고 늦은 응답을 무시", async () => {
    await render(ADDRESS); await search(null);
    assert.deepEqual(clock.delays(), [TIMEOUT]);
    await render(ADDRESS + " 새 주소");
    assert.deepEqual(clock.delays(), []);
    assert.ok(byText(container, "button", "작업지 주소 검색"));
    fake.reply([PLACE]); await settle();
    assert.equal(container.querySelector('input[name="pinConfirmed"]').value, "");
    assert.deepEqual(clock.delays(), []);
  });
  test("언마운트는 검색 타이머를 즉시 지우고 늦은 응답에 상태를 갱신하지 않음", async () => {
    await render(); await search(null); assert.deepEqual(clock.delays(), [TIMEOUT]);
    await act(async () => { root.unmount(); }); root = null; container.remove();
    assert.deepEqual(clock.delays(), []);
    fake.reply([PLACE]); await settle(); assert.deepEqual(clock.delays(), []);
  });
  test("pagehide는 검색 타이머를 지우고 늦은 응답을 표시하지 않음", async () => {
    await render(); await search(null); assert.deepEqual(clock.delays(), [TIMEOUT]);
    await act(async () => { window.dispatchEvent(new window.Event("pagehide")); }); await settle();
    assert.deepEqual(clock.delays(), []);
    fake.reply([PLACE]); await settle();
    assert.equal(container.querySelector('input[name="pinConfirmed"]').value, "");
    assert.ok(!container.textContent.includes("주소를 검색하고 있어요."));
  });
});


describe("PR #76: 검색·수동 핀의 공통 범위", () => {
  beforeEach(()=>{fake=fakeKakao();window.kakao={maps:fake.maps};});
  test("검색 결과의 경계 좌표는 확정할 수 있고 바깥 결과는 이전 확정까지 무효화", async () => {
    await render();
    for(const [lat,lng] of [[36.8,126.25],[38.4,128]]) {
      await search([place(ADDRESS,String(lat),String(lng))]);await press(resultButtons()[0]);await confirm();
      assert.equal(pin().pinConfirmed,"yes");
      assert.equal(pin().latitude,String(lat));assert.equal(pin().longitude,String(lng));
    }
    await search([place(ADDRESS,"37.2","128.0000001")]);await press(resultButtons()[0]);
    assert.deepEqual(pin(),EMPTY_PIN);assert.match(alertText(),/허용 범위/);
  });
  test("수동 클릭·드래그가 범위를 벗어나면 확정과 저장 좌표를 지움", async () => {
    await render();await pickFirst();await confirm();
    await event("click",{latLng:new fake.maps.LatLng(37.2,128.0000001)});
    assert.deepEqual(pin(),EMPTY_PIN);assert.match(alertText(),/허용 범위/);
    await event("click",{latLng:new fake.maps.LatLng(38.4,128)});await confirm();
    assert.equal(pin().pinConfirmed,"yes");
    fake.marker().setPosition(new fake.maps.LatLng(38.4000001,128));
    await event("dragend");
    assert.deepEqual(pin(),EMPTY_PIN);assert.match(alertText(),/허용 범위/);
    assert.equal(fake.marker().map,null);
  });
});

// PR #76 재검증 보완(검증자 작성, 2026-12-01): 아래쪽 경계(위도 36.8, 경도 126.25)와 드래그의 경계 안쪽을 따로 확인한다. 모의 SDK만 사용한다.
describe("PR #76 재검증 보완: 아래쪽 경계·드래그 경계", () => {
  beforeEach(() => { fake = fakeKakao(); window.kakao = { maps: fake.maps }; });
  test("검색 결과: 아래쪽 경계는 확정 가능, 바로 바깥(위도·경도 각각)은 이전 확정까지 무효화", async () => {
    await render();
    await search([place(ADDRESS, "36.8", "126.25")]); await press(resultButtons()[0]); await confirm();
    assert.deepEqual(pin(), { pinAddress: ADDRESS, latitude: "36.8", longitude: "126.25", pinConfirmed: "yes" });
    for (const [lat, lng] of [["36.7999999", "127"], ["37", "126.2499999"]]) {
      await search([place(ADDRESS, "37.2", "127.2")]); await press(resultButtons()[0]); await confirm();
      assert.equal(pin().pinConfirmed, "yes");
      await search([place(ADDRESS, lat, lng)]); await press(resultButtons()[0]);
      assert.deepEqual(pin(), EMPTY_PIN, lat + "," + lng);
      assert.match(alertText(), /허용 범위/);
      assert.equal(fake.marker().map, null);
    }
  });
  test("수동 클릭: 아래쪽 경계 안쪽은 새 좌표(미확정), 바로 바깥은 확정 좌표 제거", async () => {
    await render(); await pickFirst(); await confirm();
    await event("click", { latLng: new fake.LatLng(36.8, 126.25) });
    assert.deepEqual(pin(), { pinAddress: ADDRESS, latitude: "36.8", longitude: "126.25", pinConfirmed: "" });
    await confirm();
    await event("click", { latLng: new fake.LatLng(36.7999999, 126.25) });
    assert.deepEqual(pin(), EMPTY_PIN);
    assert.match(alertText(), /허용 범위/);
  });
  test("드래그: 경계 정확히 위(38.4, 126.25)는 새 좌표로 미확정, 확정 버튼으로 다시 확정 가능", async () => {
    await render(); await pickFirst(); await confirm();
    fake.marker().setPosition(new fake.LatLng(38.4, 126.25));
    await event("dragend");
    assert.deepEqual(pin(), { pinAddress: ADDRESS, latitude: "38.4", longitude: "126.25", pinConfirmed: "" });
    assert.equal(alertText(), "");
    await confirm();
    assert.equal(pin().pinConfirmed, "yes");
  });
});
