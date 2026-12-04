import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {installDom,flush,viteServer} from "../../../../../tests/farm-login-support.mjs";
installDom();const React=await import("react"),{act,createElement:h}=React,{createRoot}=await import("react-dom/client");const vite=await viteServer();after(()=>vite.close());
const {default:Panel}=await vite.ssrLoadModule("/src/domains/farm/components/FarmServerResume.tsx");
let manager,container,root,pending,closes;
const current={registered:true,summary:"서버 소개",experience:"",vehicleOwnership:null,version:1,updatedAt:"t1"};
beforeEach(()=>{closes=0;manager={ready:true,sessionError:null,state:{readRevision:1,current,lastSuccess:null,successRequest:null,request:null,draft:null,loading:false,saving:false,unresolved:false,needsComparison:false,error:null,readError:null,notice:null},load:async()=>null,save:()=>new Promise(r=>{pending=r;}),remember(){},cancel(){},retry:async()=>null,recheckSession(){}};container=document.createElement("div");document.body.append(container);root=createRoot(container);});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();});
const btn=t=>[...container.querySelectorAll("button")].find(b=>b.textContent===t),check=()=>container.querySelector("[type=checkbox]");
function Harness(){const [editing,setEditing]=React.useState(false);return h(Panel,{actions:manager,editing,onEdit(){setEditing(true);},onClose(){closes++;setEditing(false);}});}
const draw=async()=>{await act(async()=>root.render(h(Harness)));await act(async()=>{await flush(4);});};
const press=async b=>{b.focus();await act(async()=>b.click());};
async function startSave(){await draw();await press(btn("이력서 수정"));await act(async()=>check().click());const b=btn("이력서 저장");b.focus();await act(async()=>container.querySelector("form").dispatchEvent(new window.Event("submit",{bubbles:true,cancelable:true})));return b;}
const resolve=async v=>{await act(async()=>{pending(v);await flush(4);});};
const ok={version:2,updatedAt:"t2"};
test("A 키보드 저장 성공: 접히고 초점은 이력서 수정 버튼",async()=>{await startSave();await resolve(ok);assert.equal(container.querySelector("form"),null);assert.ok(document.activeElement===btn("이력서 수정"),"초점: "+document.activeElement?.tagName+" "+document.activeElement?.textContent);});
test("B 저장 중 비활성 버튼 초점이 body로 빠져도(크롬 동작) 성공 뒤 이력서 수정 버튼으로",async()=>{const b=await startSave();b.blur();assert.equal(document.activeElement,document.body);await resolve(ok);assert.equal(container.querySelector("form"),null);assert.ok(document.activeElement===btn("이력서 수정"),"초점: "+(document.activeElement?.tagName));});
test("C 저장 중 닫고 다시 연 새 편집기는 늦은 성공에 닫히지 않음",async()=>{await startSave();await press(btn("입력창 닫기"));await press(btn("이력서 수정"));const n=closes;await resolve(ok);assert.ok(container.querySelector("form"));assert.equal(closes,n);});
test("D 저장 중 밖으로 옮긴 초점은 성공 뒤에도 유지",async()=>{const o=document.createElement("button");document.body.append(o);try{await startSave();o.focus();await resolve(ok);assert.equal(container.querySelector("form"),null);assert.ok(document.activeElement===o,"초점: "+document.activeElement?.tagName+" "+document.activeElement?.textContent);}finally{o.remove();}});
test("E 실패(null)는 접지 않음",async()=>{await startSave();await resolve(null);assert.ok(container.querySelector("form"));assert.equal(closes,0);});
test("F(구성요소 단독) 저장 중 세션 차단 → 복구 뒤 늦은 성공은 닫지 않음",async()=>{await startSave();manager={...manager,ready:false};await draw();manager={...manager,ready:true};await draw();await resolve(ok);assert.ok(container.querySelector("form"),"차단 뒤 늦은 성공이 편집기를 닫음");});
test("G 저장 중 언마운트 뒤 늦은 성공은 onClose 호출 없음",async()=>{await startSave();await act(async()=>root.render(h("p",null,"다른 화면")));await resolve(ok);assert.equal(closes,0);});
test("H 화면이 숨겨진 뒤 늦은 성공은 접지 않음",async()=>{await startSave();Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await resolve(ok);}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}assert.ok(container.querySelector("form"));});
