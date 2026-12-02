import assert from "node:assert/strict";
import {after,afterEach,test} from "node:test";
import {byText,click,flush,installDom,installFetch,json,viteServer} from "./support.mjs";
installDom();const React=await import("react");const {createRoot}=await import("react-dom/client");const {act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());const {default:Panel}=await vite.ssrLoadModule("/src/components/ClaimDocumentsPanel.tsx");let root,box;
afterEach(async()=>{if(root)await act(async()=>root.unmount());box?.remove();});
async function open(){box=document.createElement("div");document.body.append(box);root=createRoot(box);await act(async()=>root.render(h(Panel,{claimId:10})));await act(async()=>{click(byText(box,"button","등록된 증빙 확인"));await flush(10);});}
test("담당자는 해당 청구의 증빙 목록과 원본 다운로드 경로를 확인한다",async()=>{
 const fx=installFetch();fx.always("GET","/api/insurance/admin/claims/10/documents",()=>json(200,[{id:7,name:"evidence.pdf",size:8}]));await open();
 assert.equal(box.querySelector("a").getAttribute("href"),"/api/insurance/admin/claims/10/documents/7");assert.equal(box.querySelector("a").hasAttribute("download"),true);
});
test("공개 관리자 거부 응답에서는 원본 링크를 제공하지 않는다",async()=>{
 const fx=installFetch();fx.always("GET","/api/insurance/admin/claims/10/documents",()=>json(403,{}));await open();
 assert.equal(box.querySelector("a"),null);assert.match(box.textContent,/공개·시연 계정에서는 증빙을 열 수 없어요/);
});
