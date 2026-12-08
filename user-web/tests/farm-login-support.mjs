// farm-login 단위 테스트 공용 도우미. *.test.mjs가 아니므로 단독 테스트로 실행되지 않는다.
// 실제 네트워크·서버·DB는 사용하지 않는다. fetch는 모의 함수로 교체하고, 응답은 테스트가 정한다.
import { JSDOM } from "jsdom";
import { createTestViteServer } from "./vite-test-server.mjs";

// ── 모의 fetch ──
export const json = (status, body, headers = {}) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { "Content-Type": "application/json", ...headers } });
export const empty = status => new Response(null, { status });
export const html = (status, text = "<!doctype html><title>index</title>") =>
  new Response(text, { status, headers: { "Content-Type": "text/html" } });
const abortError = () => new DOMException("The operation was aborted.", "AbortError");

// 신호를 존중하는 지연 응답. resolve(response)로 끝내고, 중단되면 AbortError로 거절한다.
export function deferred() {
  let resolve, reject;
  const promise = new Promise((ok, fail) => { resolve = ok; reject = fail; });
  return { promise, resolve, reject };
}

// 본문 읽기(json) 중에만 멈추는 응답: 신호가 중단되면 거절한다.
export function stalledBody(signal, status = 200) {
  return {
    status, ok: status >= 200 && status < 300,
    headers: new Headers({ "Content-Type": "application/json" }),
    json: () => new Promise((_, fail) => signal.addEventListener("abort", () => fail(abortError()), { once: true })),
  };
}

export const CSRF = { headerName: "X-CSRF-TOKEN", parameterName: "_csrf", token: "csrf-test-token-1" };
export const WORKER = { id: 1001, name: "가상 근로자", role: "WORKER", nationalityType: "DOMESTIC" };
export const EMPLOYER = { id: 2002, name: "가상 고용주", role: "EMPLOYER", nationalityType: null };

// 경로·메서드별 처리기를 순서대로 소비한다. 처리기가 없으면 실패 응답을 주고 기록한다.
export function installFetch() {
  const calls = [];
  const queue = [];
  const unexpected = [];
  const fallback = new Map();
  // App 공통 은행 알림이 세션을 확인한다. 농업 테스트의 기본 은행 상태는 비로그인이다.
  // 호출은 calls에 기록하며, 은행 테스트가 등록한 처리기는 이 기본값을 덮어쓴다.
  fallback.set("GET /api/wonbank/auth/me", () => json(401, {}));
  // 기존 농업 업무 테스트는 은행 연결을 별도로 설정하지 않는다. 미설정 은행 조회는 503으로 명시한다.
  for (const path of ["member-link", "one-won-verifications/current", "salary-account"])
    fallback.set("GET /api/farm/me/banking/" + path, () => json(503, {}));
  const fetch = (input, init = {}) => {
    const url = String(input);
    const method = init.method ?? "GET";
    const call = { url, method, init, signal: init.signal };
    calls.push(call);
    if (init.signal?.aborted) return Promise.reject(abortError());
    const index = queue.findIndex(item => item.method === method && item.url === url);
    let reply;
    if (index >= 0) reply = queue.splice(index, 1)[0].reply;
    else if (fallback.has(method + " " + url)) reply = fallback.get(method + " " + url);
    else if (method === 'GET' && /^\/api\/farm\/work-assignments\/[1-9][0-9]*\/salary-payment$/.test(url)) return Promise.resolve(json(404, {}));
    else { unexpected.push(method + " " + url); return Promise.resolve(json(599, { code: "NOT_MOCKED" })); }
    const value = typeof reply === "function" ? reply(call) : reply;
    if (value instanceof Error) return Promise.reject(value);
    if (value && typeof value.then === "function" && value.ignoreAbort) return value;
    if (value && typeof value.then === "function") {
      return new Promise((ok, fail) => {
        init.signal?.addEventListener("abort", () => fail(abortError()), { once: true });
        value.then(ok, fail);
      });
    }
    return Promise.resolve(value);
  };
  globalThis.fetch = fetch;
  return {
    calls, unexpected,
    on(method, url, reply) { queue.push({ method, url, reply }); return this; },
    always(method, url, reply) { fallback.set(method + " " + url, reply); return this; },
    pending: () => queue.map(item => item.method + " " + item.url),
    auth: () => calls.filter(c => c.url.startsWith("/api/farm/auth/")).map(c => c.method + " " + c.url.slice("/api/farm/auth".length)),
  };
}

// 중단을 무시하고 늦게 끝나는 응답(이전 요청의 늦은 결과 재현용)
export function lateIgnoringAbort() {
  const d = deferred();
  d.promise.ignoreAbort = true;
  return d;
}

// ── 제어 가능한 타이머: 인증 요청의 15초 타이머만 가짜로 보관하고, 그 밖의 타이머(vite·React 내부)는 실제 타이머로 넘긴다 ──
export const AUTH_TIMEOUT = 15000;
export function installTimers() {
  const realSet = globalThis.setTimeout, realClear = globalThis.clearTimeout;
  const timers = new Map();
  let nextId = 1;
  globalThis.setTimeout = (fn, ms = 0, ...args) => {
    if (ms !== AUTH_TIMEOUT) return realSet(fn, ms, ...args);
    const id = "fake-" + nextId++; timers.set(id, { fn, ms, args }); return id;
  };
  globalThis.clearTimeout = id => { if (timers.has(id)) timers.delete(id); else realClear(id); };
  return {
    timers,
    delays: () => [...timers.values()].map(t => t.ms),
    fire(ms) {
      for (const [id, t] of [...timers]) if (t.ms === ms) { timers.delete(id); t.fn(...t.args); }
    },
    restore() { globalThis.setTimeout = realSet; globalThis.clearTimeout = realClear; },
  };
}

export const flush = async (n = 5) => { for (let i = 0; i < n; i++) await new Promise(r => setImmediate(r)); };

// ── jsdom 전역 설치 ──
export function installDom() {
  const dom = new JSDOM("<!doctype html><html><body><div id=\"root\"></div></body></html>", { url: "http://localhost:5173/", pretendToBeVisual: true });
  const { window } = dom;
  const names = ["window", "document", "HTMLElement", "HTMLInputElement", "HTMLFormElement", "HTMLButtonElement", "HTMLTextAreaElement",
    "HTMLSelectElement", "Element", "Node", "Text", "FormData", "Event", "MouseEvent", "KeyboardEvent", "FocusEvent", "InputEvent",
    "SubmitEvent", "CustomEvent", "localStorage", "sessionStorage", "getComputedStyle", "requestAnimationFrame", "cancelAnimationFrame",
    "MutationObserver", "DOMParser", "HTMLAnchorElement", "HTMLImageElement", "SVGElement", "DocumentFragment", "location", "history"];
  for (const name of names) Object.defineProperty(globalThis, name, { value: window[name], configurable: true, writable: true });
  Object.defineProperty(globalThis, "navigator", { value: window.navigator, configurable: true, writable: true });
  window.matchMedia ??= () => ({ matches: false, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} });
  globalThis.matchMedia = window.matchMedia;
  window.scrollTo = () => {}; globalThis.scrollTo = window.scrollTo;
  window.HTMLElement.prototype.scrollIntoView = function () {};
  window.HTMLElement.prototype.scrollTo = function () {};
  class Observer { observe() {} unobserve() {} disconnect() {} takeRecords() { return []; } }
  globalThis.IntersectionObserver = window.IntersectionObserver = Observer;
  globalThis.ResizeObserver = window.ResizeObserver = Observer;
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  return dom;
}

// ── vite SSR 모듈 로더 (기존 tests의 방식과 같음) ──
// 테스트의 Vite 모듈에는 실제 .env·.env.local·셸 VITE_* 값을 주입하지 않는다.
// envDir:false와 셸 값 정리로 격리하고, 각 테스트가 지정한 가상 값만 사용한다.
export async function viteServer(env = {}) {
  for (const key of Object.keys(process.env)) if (key.startsWith("VITE_")) delete process.env[key];
  Object.assign(process.env, env);
  // 지정한 경우에만 Vite 테스트 캐시 경로를 변경한다.
  const cacheDir = process.env.FARM_TEST_VITE_CACHE_DIR;
  return createTestViteServer({
    envDir: false,
    ...(cacheDir ? { cacheDir } : {}),
    // 공유 node_modules/.vite-temp에 쓰지 않아야 할 때만 설정 파일 읽기 방식을 지정한다(검증용, 기본 동작 불변).
    ...(process.env.FARM_TEST_VITE_CONFIG_LOADER ? { configLoader: process.env.FARM_TEST_VITE_CONFIG_LOADER } : {}),
  });
}

// ── DOM 조회 도우미 ──
export const byText = (root, selector, text) =>
  [...root.querySelectorAll(selector)].find(el => [el.textContent, el.getAttribute("aria-label") || ""].some(value => value.replace(/\s+/g, " ").trim().includes(text)));
export function setInput(input, value) {
  const setter = Object.getOwnPropertyDescriptor(Object.getPrototypeOf(input), "value").set;
  setter.call(input, value);
  input.dispatchEvent(new window.Event("input", { bubbles: true }));
}
export const click = el => el.dispatchEvent(new window.MouseEvent("click", { bubbles: true, cancelable: true }));
