import assert from "node:assert/strict";
import {after,test} from "node:test";
import {installDom,click,flush,viteServer} from "./support.mjs";
import {contractsFromCases} from "./preview-presenter-fixtures.mjs";
installDom();const {act,createElement:h}=await import("react");const {createRoot}=await import("react-dom/client");
const vite=await viteServer();after(()=>vite.close());
const {initialCases,transitionCases}=await vite.ssrLoadModule("/tests/legacy-workflow-fixtures.ts");
const {Contracts}=await vite.ssrLoadModule("/src/pages/CustomerOperations.tsx");
test("반려 상태만 누르면 사유를 열고 닫으며 접수 상세로 이동하지 않음",async()=>{
 history.replaceState(null,"","/#contracts");
 const cases=transitionCases(initialCases(),108,"REJECT","취소 확인서 보완이 필요합니다.","2026-12-03T10:00:00+09:00");
 const selected=[];const container=document.createElement("div");document.body.append(container);const root=createRoot(container);
 try{
  await act(async()=>{root.render(h(Contracts,{contracts:contractsFromCases(cases),cases,selected:null,navigate:(...args)=>selected.push(args)}));await flush();});
  assert.ok(![...container.querySelectorAll("th")].some(th=>th.textContent==="반려 사유"));
  const details=container.querySelector(".contract-rejection-toggle");assert.ok(details);assert.equal(details.open,false);
  await act(async()=>{click(details.querySelector("summary"));await flush();});
  assert.equal(details.open,true);assert.match(details.textContent,/취소 확인서 보완이 필요합니다/);assert.deepEqual(selected,[]);
  await act(async()=>{click(details.querySelector("summary"));await flush();});
  assert.equal(details.open,false);assert.deepEqual(selected,[]);
 }finally{await act(async()=>root.unmount());container.remove();}
});
