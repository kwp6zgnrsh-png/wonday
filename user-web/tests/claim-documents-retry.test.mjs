import assert from "node:assert/strict";
import { after, test } from "node:test";
import { byText, click, flush, installDom, installFetch, json, CSRF, viteServer } from "./farm-login-support.mjs";
installDom();const React=await import("react");const {createRoot}=await import("react-dom/client");const {act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());const {default:ClaimDocuments}=await vite.ssrLoadModule("/src/domains/insurance/components/ClaimDocuments.tsx");
test("저장은 완료됐으나 응답을 잃어도 재시도는 같은 제출 키를 사용한다",async()=>{
 const fx=installFetch();let rows=[];
 fx.always("GET","/api/insurance/claims/10/documents",()=>json(200,rows)).always("GET","/api/insurance/auth/csrf",()=>json(200,CSRF))
  .on("POST","/api/insurance/claims/10/documents",()=>{rows=[{id:1,name:"evidence.pdf",size:8}];return new TypeError("response lost");})
  .on("POST","/api/insurance/claims/10/documents",json(200,{id:1,name:"evidence.pdf",size:8}));
 const box=document.createElement("div");document.body.append(box);const root=createRoot(box);
 const settle=async()=>{await act(async()=>{await flush(10);});};
 const press=async text=>{await act(async()=>click(byText(box,"button",text)));await settle();};
 try{
  await act(async()=>root.render(h(ClaimDocuments,{claimId:10})));await press("증빙 자료 업로드");
  const input=box.querySelector('input[type=file]');Object.defineProperty(input,"files",{value:[new window.File(["%PDF-1.7"],"evidence.pdf",{type:"application/pdf"})],configurable:true});
  await act(async()=>input.dispatchEvent(new window.Event("change",{bubbles:true})));
  await press("선택한 서류 등록");assert.ok(box.querySelector('[role=alert]'));
  await press("선택한 서류 등록");
  const uploads=fx.calls.filter(c=>c.method==="POST");assert.equal(uploads.length,2);
  assert.match(uploads[0].init.headers["Idempotency-Key"],/^[a-f0-9-]{36}$/);assert.equal(uploads[1].init.headers["Idempotency-Key"],uploads[0].init.headers["Idempotency-Key"]);
  assert.match(box.textContent,/1개 서류를 등록/);assert.equal(box.querySelector("ul"),null);
 }finally{await act(async()=>root.unmount());box.remove();}
});
