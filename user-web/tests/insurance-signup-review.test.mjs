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
async function enterSmsCode() { await act(async () => { await new Promise(resolve => setTimeout(resolve, 1100)); }); const code = document.querySelector('.bank-signup-message-code').textContent; await act(async () => setInput(box.querySelector('.demo-sms input[autocomplete=one-time-code]'), code)); }
async function phone() { await type("memberPhone", "01012345678"); await press("인증번호 요청"); await enterSmsCode(); await press("인증 확인"); }
async function account() { const select = box.querySelector('[name=bankCode]'); await act(async () => { select.value = "020"; select.dispatchEvent(new window.Event("change", { bubbles: true })); }); await type("accountNumber", "1002123456789"); await type("accountHolderName", "김하루"); }
async function verifyAccount() { await press("1원 인증 요청"); await type("accountDemoCode", "1234"); await press("인증 확인"); }
async function completeSignup() { await type("name", "김하루"); await type("identityFront", "900101"); await type("identityBack", "1234567"); await phone(); await type("loginId", "signup-worker"); await type("password", "Sample1234!"); await type("confirmPassword", "Sample1234!"); }

for (const action of ["번호 변경", "인증번호 재요청"]) test(`인증 완료 후 ${action}은 가입을 차단하고 재인증 후에만 허용`, async () => {
  let posted=0;
  await mount(h(InsuranceSignup, { auth: { status:"anonymous",operation:null,error:null,signup:async()=>{posted++;return false;} },onSuccess:()=>{} }));
  await completeSignup();
  if(action==="번호 변경") await type("memberPhone","01022223333"); else await press("인증번호 재요청");
  await act(async()=>box.querySelector("form").requestSubmit()); assert.equal(posted,0); assert.match(box.textContent,/현재 전화번호/);
  if(action==="번호 변경") await press("인증번호 요청");
  await enterSmsCode(); await press("인증 확인");
  await act(async()=>box.querySelector("form").requestSubmit()); assert.equal(posted,1);
});

for (const closeBy of ["닫기", "Escape"]) test(`미완료 초안을 ${closeBy}로 닫으면 가입 정보를 유지하고 초안 없이 가입한다`, async () => {
 const payloads=[];const host=document.createElement('main');host.className='phone';document.body.append(host);
 try {
  await mount(h(InsuranceSignup,{auth:{status:'anonymous',operation:null,error:null,signup:async value=>{payloads.push(value);return false;}},onSuccess:()=>{}}));
  host.append(box);await completeSignup();
  const name=box.querySelector('[name=name]').value;
  await act(async()=>click(box.querySelector('.platform-privacy-consent > .check-row input')));
  await act(async()=>click(host.querySelector('.consent-choice-box input')));
  await act(async()=>{
   if(closeBy==='닫기') click(host.querySelector('[aria-label="동의서 닫기"]'));
   else host.querySelector('[role=dialog]').dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',bubbles:true}));
  });
  assert.equal(box.querySelector('.platform-privacy-consent > .check-row input').checked,false);
  assert.equal(box.querySelector('[name=name]').value,name);
  await act(async()=>box.querySelector('form').requestSubmit());
  assert.equal(payloads.length,1);assert.equal(payloads[0].platformConsentDraft,undefined);
 }finally{box?.parentElement===host&&document.body.append(box);host.remove();}
});

test("완료한 초안의 항목별 선택만 가입 요청에 포함한다", async () => {
 const payloads=[];const host=document.createElement('main');host.className='phone';document.body.append(host);
 try{
  await mount(h(InsuranceSignup,{auth:{status:'anonymous',operation:null,error:null,signup:async value=>{payloads.push(value);return false;}},onSuccess:()=>{}}));
  host.append(box);await completeSignup();
  await act(async()=>click(box.querySelector('.platform-privacy-consent > .check-row input')));
  assert.equal(JSON.parse(box.querySelector('[name=platformConsentDraft]').value).enabled,false);
  for(const input of host.querySelectorAll('.consent-choice-box input')){const label=input.getAttribute('aria-label');if((/^[ABC]\./.test(label)&&label.endsWith(' 동의함'))||(label.includes('[선택]')&&label.endsWith(label.startsWith('E-1')?' 동의함':'동의하지 않음')))await act(async()=>click(input));}
  await act(async()=>click(host.querySelector('.consent-document-viewer footer button')));await act(async()=>box.querySelector('form').requestSubmit());
  assert.equal(payloads.length,1);assert.equal(payloads[0].platformConsentDraft.items['5-0'],true);assert.equal(payloads[0].platformConsentDraft.items['5-1'],false);
 }finally{box?.parentElement===host&&document.body.append(box);host.remove();}
});
