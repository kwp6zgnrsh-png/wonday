import assert from "node:assert/strict";
import { after, afterEach, test } from "node:test";
import { WORKER, CSRF, byText, click, flush, installDom, installFetch, json, setInput, viteServer } from "./farm-login-support.mjs";

installDom();
const React = await import("react");
const { createRoot } = await import("react-dom/client");
const { act, createElement: h } = React;
const vite = await viteServer(); after(() => vite.close());
const { InsuranceSignup } = await vite.ssrLoadModule("/src/domains/insurance/components/InsuranceAuth.tsx");

let root, box;
const settle = async () => { await act(async () => { await flush(10); }); };
async function mount(node) { box = document.createElement("div"); document.body.append(box); root = createRoot(box); await act(async () => root.render(node)); await settle(); }
afterEach(async () => { if (root) await act(async () => root.unmount()); box?.remove(); });
async function type(name, value) { await act(async () => setInput(box.querySelector(`[name=${name}]`), value)); await settle(); }
async function press(text) { const button = byText(box, "button", text); assert.ok(button, text); await act(async () => click(button)); await settle(); }
async function phone() { await type("memberPhone", "01012345678"); await press("인증번호 요청"); await act(async () => setInput(box.querySelector('.demo-sms input[autocomplete=one-time-code]'), "123456")); await press("인증 확인"); }
async function account() { const select = box.querySelector('[name=bankCode]'); await act(async () => { select.value = "020"; select.dispatchEvent(new window.Event("change", { bubbles: true })); }); await type("accountNumber", "1002123456789"); await type("accountHolderName", "김하루"); }
async function verifyAccount() { await press("1원 인증 요청"); await type("accountDemoCode", "1234"); await press("인증 확인"); }
async function completeSignup() { await type("name", "김하루"); await phone(); await type("loginId", "signup-worker"); await type("password", "Sample1234!"); await type("confirmPassword", "Sample1234!"); }

for (const action of ["번호 변경", "인증번호 재요청"]) test(`인증 완료 후 ${action}은 가입을 차단하고 재인증 후에만 허용`, async () => {
  let posted=0;
  await mount(h(InsuranceSignup, { auth: { status:"anonymous",operation:null,error:null,signup:async()=>{posted++;return false;} },onSuccess:()=>{} }));
  await completeSignup();
  if(action==="번호 변경") await type("memberPhone","01022223333"); else await press("인증번호 재요청");
  await act(async()=>box.querySelector("form").requestSubmit()); assert.equal(posted,0); assert.match(box.textContent,/현재 전화번호/);
  if(action==="번호 변경") await press("인증번호 요청");
  await act(async()=>setInput(box.querySelector('.demo-sms input[autocomplete=one-time-code]'),"123456")); await press("인증 확인");
  await act(async()=>box.querySelector("form").requestSubmit()); assert.equal(posted,1);
});

test("초안 일부 체크 후 페이지 이동·접기에도 제출 차단, 선택 E 항목은 별도로 전송", async () => {
  const payloads=[];
  await mount(h(InsuranceSignup,{auth:{status:"anonymous",operation:null,error:null,signup:async value=>{payloads.push(value);return false;}},onSuccess:()=>{}}));
  await completeSignup();
  await act(async()=>click(box.querySelector(".platform-privacy-consent > .check-row input")));
  await press("다음 →"); await act(async()=>click(box.querySelector(".privacy-consent-sections article .check-row input")));
  await press("다음 →"); await press("개인정보 처리 동의서 자세히 보기");
  await act(async()=>box.querySelector("form").requestSubmit()); assert.equal(payloads.length,0); assert.match(box.textContent,/필수 확인/);
  await press("개인정보 처리 동의서 자세히 보기");
  await act(async()=>click(box.querySelector(".privacy-consent-sections article .check-row input"))); await press("다음 →");
  await act(async()=>click(box.querySelector(".privacy-consent-sections article .check-row input"))); await press("다음 →"); await press("다음 →");
  const optional=box.querySelectorAll(".privacy-consent-sections article .check-row input");assert.equal(optional.length,2);
  await act(async()=>click(optional[0]));await act(async()=>box.querySelector("form").requestSubmit());
  assert.equal(payloads.length,1);assert.equal(payloads[0].platformConsentDraft.items["5-0"],true);assert.notEqual(payloads[0].platformConsentDraft.items["5-1"],true);
});

