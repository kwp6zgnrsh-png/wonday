// 맞춤 설정 편집기·맞춤 목록 화면 단위 테스트(검증자 작성, 2026-12-04). React/jsdom + 모의 fetch.
import assert from "node:assert/strict";
import { after, afterEach, beforeEach, describe, test } from "node:test";
import { CSRF, WORKER, byText, click, deferred, flush, installDom, installFetch, json, viteServer } from "../../../../../tests/farm-login-support.mjs";
import { installApplyTimers } from "../../../../../tests/farm-apply-support.mjs";
import { page, posting, range } from "../../../../../tests/farm-job-support.mjs";
import { options } from "../../../../../tests/farm-job-server-search-support.mjs";
import { CROP, CSRF_URL, GROUP, ME, OPTIONS, T, URL_, accept, bodyOf, fields, none, ok, puts, saved } from "../../../../../tests/farm-preferences-support.mjs";
installDom();
const React = await import("react"), { createRoot } = await import("react-dom/client"), { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { FarmPreferencesEditor, FarmMatchedJobs } = await vite.ssrLoadModule("/src/domains/farm/components/FarmServerPreferences.tsx");
const { useFarmPreferences } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmPreferences.ts");
const { useFarmPostingList } = await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmJobQuery.ts");
const { preferencesSearch, emptyPreferences, hasPreferences } = await vite.ssrLoadModule("/src/domains/farm/api/farmPreferencesApi.ts");
let fx, clock, root, container, stored, session, optionsReply, listReply, log, matched, editing, enabled, realFetch;
function Harness() {
  const actions = useFarmPreferences(WORKER.id, enabled), view = actions.state.current, [edit, setEdit] = React.useState(editing);
  const query = useFarmPostingList(matched && actions.ready && !actions.state.loading && !actions.state.readError && view && hasPreferences(view) ? WORKER.id : null, preferencesSearch(view ?? emptyPreferences));
  return matched ? h(FarmMatchedJobs, { actions, query, onSettings: () => log.push("settings"), onOpen: j => log.push("open" + j.id), onCheckSession: () => log.push("check"), favoriteIds: [2], onToggleFavorite: j => log.push("fav" + j.id) })
    : h("div", { className: "farm-screen" }, h(FarmPreferencesEditor, { memberId: WORKER.id, actions, editing: edit, onEdit: () => setEdit(true), onClose: () => { log.push("close"); setEdit(false); }, onSaved: () => { log.push("saved"); setEdit(false); }, onCheckSession: () => log.push("check") }));
}
const settle = async () => { await act(async () => { await flush(28); }); };
const draw = async () => { await act(async () => root.render(h(Harness))); await settle(); };
const btn = l => byText(container, "button", l), text = () => container.textContent;
const press = async el => { assert.ok(el, "누를 요소"); await act(async () => { click(el); }); await settle(); };
const form = () => container.querySelector("form"), sel = () => [...form().querySelectorAll("select")], saveBtn = () => byText(form(), "button", "관심 조건 저장"), check = () => form().querySelector("input[type=checkbox]");
async function choose(el, v) { await act(async () => { Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, "value").set.call(el, v); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(); }
async function multi(el, vs) { await act(async () => { for (const o of el.options) o.selected = vs.includes(o.value); el.dispatchEvent(new window.Event("change", { bubbles: true })); }); await settle(); }
const fire = async (n, t = window) => { await act(async () => { t.dispatchEvent(new window.Event(n)); }); await settle(); };
const lists = () => fx.calls.filter(c => c.url.startsWith("/api/farm/job-postings?")).map(c => new URL("http://x" + c.url).searchParams);
beforeEach(() => {
  localStorage.clear(); sessionStorage.clear(); fx = installFetch(); clock = installApplyTimers([T, 15000]); stored = none(); session = WORKER; optionsReply = () => ok(options()); listReply = () => ok(page([posting(1), posting(2)])); log = []; matched = false; editing = true; enabled = true; realFetch = globalThis.fetch;
  globalThis.fetch = (i, init = {}) => { const u = String(i); if (u.startsWith("/api/farm/job-postings?")) fx.always("GET", u, () => listReply(new URL("http://x" + u).searchParams)); return realFetch(i, init); };
  fx.always("GET", ME, () => session ? json(200, session) : json(401, {})).always("GET", CSRF_URL, () => json(200, CSRF)).always("GET", URL_, () => ok(stored)).always("GET", OPTIONS, () => optionsReply());
  container = document.createElement("div"); document.body.append(container); root = createRoot(container);
});
afterEach(async () => { await act(async () => root.unmount()); container.remove(); await settle(); clock.restore(); assert.deepEqual(fx.unexpected, []); assert.equal(localStorage.length + sessionStorage.length, 0); });
// 첫 진입처럼: 편집을 열어야 훅이 켜진다(App의 preferencesEnabled와 같은 모양).
function Entry() {
  const [edit, setEdit] = React.useState(false), actions = useFarmPreferences(WORKER.id, edit);
  return h("div", { className: "farm-screen" }, h(FarmPreferencesEditor, { memberId: WORKER.id, actions, editing: edit, onEdit: () => setEdit(true), onClose: () => setEdit(false), onSaved: () => setEdit(false), onCheckSession: () => log.push("check") }));
}
let gate;
const enter = async () => { gate = deferred(); fx.always("GET", URL_, () => gate.promise.then(() => ok(stored))); await act(async () => root.render(h(Entry))); await settle(); const b = btn("맞춤 설정"); b.focus(); await press(b); };
const finish = async () => { await act(async () => { gate.resolve(); }); await settle(); };
const inside = () => !!container.querySelector(".farm-server-preferences")?.contains(document.activeElement) && document.activeElement !== document.body;
test("K1 조회가 늦게 끝나도 첫 키보드 진입 초점은 폼 안으로", async () => { await enter(); assert.match(text(), /불러오고 있어요/, "아직 조회 중"); assert.ok(!inside(), "조회 중에는 아직 이동하지 않음"); await finish(); assert.ok(form()); assert.ok(inside(), "초점: " + document.activeElement.tagName); });
test("K2 조회 중 사용자가 밖으로 옮긴 초점은 빼앗지 않음", async () => { const o = document.createElement("button"); document.body.append(o); try { await enter(); o.focus(); await finish(); assert.ok(form()); assert.ok(document.activeElement === o); } finally { o.remove(); } });
test("K3 조회 중 창 blur → 예약 폐기", async () => { await enter(); await fire("blur"); await fire("focus"); await finish(); assert.ok(form()); assert.ok(!inside(), "예약이 남아 초점이 이동함"); });
test("K4 조회 중 pagehide → 예약 폐기", async () => { await enter(); await fire("pagehide"); await fire("pageshow"); await finish(); assert.ok(form()); assert.ok(!inside(), "예약이 남아 초점이 이동함"); });
test("K5 조회 중 화면 숨김(visibilitychange만) → 복귀 뒤 초점 이동 없음", async () => { await enter(); Object.defineProperty(document, "visibilityState", { value: "hidden", configurable: true }); await fire("visibilitychange", document); Object.defineProperty(document, "visibilityState", { value: "visible", configurable: true }); await fire("visibilitychange", document); await finish(); assert.ok(form()); assert.ok(!inside(), "숨김 뒤에도 예약이 남아 초점이 이동함"); });
test("M1 맞춤 목록 자체의 다음 페이지는 유지: 같은 조건으로 page=1 조회", async () => {
  stored = saved(); matched = true; listReply = q => ok(q.get("page") === "1" ? page([posting(21)], { page: 1 }) : page(range(1, 20), { hasNext: true }));
  await draw(); const next = [...container.querySelectorAll("button")].find(b => b.textContent.includes("다음 공고 불러오기")); assert.ok(next, "다음 버튼: " + text().slice(0, 200));
  const first = lists().at(-1); await press(next); const q = lists().at(-1); assert.equal(q.get("page"), "1");
  for (const k of new Set([...first.keys()].filter(k => k !== "page"))) assert.deepEqual(q.getAll(k), first.getAll(k), k);
  assert.ok(q.getAll("regions").length + q.getAll("region").length + [...q.keys()].length > 2, "조건 포함");
});
