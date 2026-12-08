import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {installDom,viteServer} from "./farm-login-support.mjs";
installDom();
const React=await import("react"),{act,createElement:h}=React;
const {createRoot}=await import("react-dom/client"),vite=await viteServer();after(()=>vite.close());
const {useFarmBackAction,confirmFarmDiscard}=await vite.ssrLoadModule("/src/domains/farm/hooks/useFarmBackAction.ts");
let root,container,previousConfirm;
beforeEach(()=>{container=document.createElement("div");document.body.append(container);root=createRoot(container);previousConfirm=window.confirm;});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();window.confirm=previousConfirm;});
test("지원자 상세의 뒤로가기를 상위 공고 목록에서 중복 처리하지 않음",async()=>{
 let child=0,parent=0;
 function Child(){useFarmBackAction(()=>child++,20);return h("p",null,"지원 상세");}
 function Parent({visible}){useFarmBackAction(()=>parent++,10);return visible?h(Child):null;}
 await act(async()=>root.render(h(Parent,{visible:true})));
 const first=new window.Event("farm:back",{cancelable:true});await act(async()=>window.dispatchEvent(first));
 assert.equal(first.defaultPrevented,true);assert.equal(child,1);assert.equal(parent,0);
 await act(async()=>root.render(h(Parent,{visible:false})));
 await act(async()=>window.dispatchEvent(new window.Event("farm:back",{cancelable:true})));
 assert.equal(child,1);assert.equal(parent,1);
});
test("미저장 변경이 없으면 확인창 없이 닫고, 변경이 있으면 사용자 선택을 따름",()=>{
 let calls=0;window.confirm=()=>{calls++;return false;};
 assert.equal(confirmFarmDiscard(false),true);assert.equal(calls,0);
 assert.equal(confirmFarmDiscard(true),false);assert.equal(calls,1);
 window.confirm=()=>true;assert.equal(confirmFarmDiscard(true),true);
});
