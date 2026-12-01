import { JSDOM } from "jsdom";
import { createServer } from "vite";
export const json = (status, body) => new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
export const empty = status => new Response(null, { status });
export const deferred = () => { let resolve; const promise = new Promise(ok => { resolve = ok; }); return { promise, resolve }; };
// 헤더는 도착했지만 JSON 본문은 요청 취소 전까지 끝나지 않는 응답이다.
export const stalledJson = (status, signal, onRead = () => {}) => ({ status,
  headers: new Headers({ "Content-Type": "application/json" }), json: () => {
    onRead(); return new Promise((_, reject) => {
      const abort = () => reject(new DOMException("Aborted", "AbortError"));
      if (signal.aborted) abort(); else signal.addEventListener("abort", abort, { once: true });
    });
  },
});
export const flush = async () => { for (let i = 0; i < 10; i++) await new Promise(resolve => setImmediate(resolve)); };
export function installFetch() {
  const calls = [], queue = [], fallback = new Map();
  globalThis.fetch = (input, init = {}) => {
    const call = { url: String(input), method: init.method ?? "GET", init, signal: init.signal }; calls.push(call);
    const abort = () => new DOMException("Aborted", "AbortError");
    if (call.signal?.aborted) return Promise.reject(abort());
    const index = queue.findIndex(item => item.method === call.method && item.url === call.url);
    const reply = index < 0 ? fallback.get(call.method + " " + call.url) : queue.splice(index, 1)[0].reply;
    const value = typeof reply === "function" ? reply(call) : reply ?? json(599, { code: "NOT_MOCKED" });
    if (value instanceof Error) return Promise.reject(value);
    if (value?.then && !value.ignoreAbort) return new Promise((resolve, reject) => {
      call.signal?.addEventListener("abort", () => reject(abort()), { once: true }); value.then(resolve, reject);
    });
    return Promise.resolve(value);
  };
  return { calls, on(method, url, reply) { queue.push({ method, url, reply }); return this; }, always(method, url, reply) { fallback.set(method + " " + url, reply); return this; } };
}
export function installTimers() {
  const originalSet = globalThis.setTimeout, originalClear = globalThis.clearTimeout;
  const pending = new Map(); let next = 0;
  globalThis.setTimeout = (fn, delay, ...args) => {
    if (delay !== 15000) return originalSet(fn, delay, ...args);
    const id = `admin-timer-${++next}`; pending.set(id, () => fn(...args)); return id;
  };
  globalThis.clearTimeout = id => { if (!pending.delete(id)) originalClear(id); };
  return { pending, fire() { for (const [id, fn] of [...pending]) { pending.delete(id); fn(); } }, restore() { globalThis.setTimeout = originalSet; globalThis.clearTimeout = originalClear; } };
}
export function installDom() {
  const dom = new JSDOM("<!doctype html><html><body></body></html>", { url: "http://localhost:5174/", pretendToBeVisual: true });
  const window = dom.window;
  for (const name of ["window", "document", "HTMLElement", "HTMLInputElement", "HTMLSelectElement", "HTMLFormElement", "HTMLButtonElement",
    "Element", "Node", "FormData", "Event", "MouseEvent", "HashChangeEvent", "localStorage", "sessionStorage", "location", "history", "getComputedStyle", "requestAnimationFrame", "cancelAnimationFrame"]) {
    Object.defineProperty(globalThis, name, { value: window[name], configurable: true, writable: true });
  }
  Object.defineProperty(globalThis, "navigator", { value: window.navigator, configurable: true });
  window.scrollTo = () => {}; window.HTMLElement.prototype.scrollIntoView = () => {};
  window.HTMLDialogElement.prototype.showModal = function () { this.setAttribute("open", ""); };
  window.HTMLDialogElement.prototype.close = function () { this.removeAttribute("open"); };
  window.matchMedia = () => ({ matches: false, addEventListener() {}, removeEventListener() {} });
  class Observer { observe() {} unobserve() {} disconnect() {} }
  globalThis.ResizeObserver = Observer; globalThis.IntersectionObserver = Observer;
  globalThis.IS_REACT_ACT_ENVIRONMENT = true;
  return dom;
}
export const viteServer = () => createServer({ server: { middlewareMode: true, ws: false }, appType: "custom", logLevel: "error" });
export const byText = (root, selector, text) => [...root.querySelectorAll(selector)].find(node => node.textContent.replace(/\s+/g, " ").trim().includes(text));
export const click = node => node.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true }));
export function setInput(node, value) {
  Object.getOwnPropertyDescriptor(Object.getPrototypeOf(node), "value").set.call(node, value);
  node.dispatchEvent(new Event("input", { bubbles: true })); node.dispatchEvent(new Event("change", { bubbles: true }));
}
