import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {EMPLOYER,byText,click,deferred,flush,installDom,installFetch,json,viteServer} from "./farm-login-support.mjs";
installDom();
const React=await import("react"),{act,createElement:h}=React,{createRoot}=await import("react-dom/client");
const vite=await viteServer();after(()=>vite.close());
const {default:Panel}=await vite.ssrLoadModule("/src/domains/farm/components/FarmApplicantResume.tsx");
const URL="/api/farm/job-postings/10/schedules/20/applications/30/resume";
let root,container,fx,session,reply,blocked,visibility;
const resume={registered:true,summary:"가상 자기소개",experience:"가상 농작업 경력",vehicleOwnership:"OWNED",version:1,updatedAt:"2026-12-08T00:00:00Z"};
const requests=()=>fx.calls.filter(c=>c.url===URL);
const settle=async()=>act(async()=>{await flush(24);});
const press=async label=>{const button=byText(container,"button",label);assert.ok(button,label);await act(async()=>click(button));await settle();};
async function draw(applicationId=30){await act(async()=>root.render(h("div",null,h("p",null,"부모 지원 상세"),h(Panel,{key:applicationId,memberId:EMPLOYER.id,postingId:10,scheduleId:20,applicationId,workerId:40,onCheckSession(){},onSessionBlocked(error){blocked.push(error);}}))));await settle();}
beforeEach(()=>{
 fx=installFetch();session=EMPLOYER;blocked=[];visibility="visible";
 Object.defineProperty(document,"visibilityState",{configurable:true,get:()=>visibility});
 reply=()=>json(200,{applicationId:30,workerId:40,resume});
 fx.always("GET","/api/farm/auth/me",()=>json(200,session)).always("GET",URL,()=>reply());
 container=document.createElement("div");document.body.append(container);root=createRoot(container);
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();assert.deepEqual(fx.unexpected,[]);});
test("명시적으로 눌렀을 때만 현재 이력서를 조회하고 no-store로 요청",async()=>{
 await draw();assert.equal(requests().length,0);await press("이력서 보기");
 assert.match(container.textContent,/가상 자기소개/);assert.match(container.textContent,/가상 농작업 경력/);
 assert.equal(requests()[0].init.cache,"no-store");await press("이력서 닫기");assert.doesNotMatch(container.textContent,/가상 자기소개/);
});
for(const event of ["blur","pagehide","visibilitychange"])test(event+"는 이력서만 숨기고 복귀 후 재클릭 전에는 조회하지 않음",async()=>{
 await draw();await press("이력서 보기");
 await act(async()=>{if(event==="visibilitychange")visibility="hidden";(event==="visibilitychange"?document:window).dispatchEvent(new window.Event(event));});
 assert.doesNotMatch(container.textContent,/가상 자기소개|가상 농작업 경력/);assert.match(container.textContent,/부모 지원 상세/);
 await act(async()=>{visibility="visible";document.dispatchEvent(new window.Event("visibilitychange"));window.dispatchEvent(new window.Event("pageshow"));window.dispatchEvent(new window.Event("focus"));});await settle();
 assert.equal(requests().length,1);assert.ok(byText(container,"button","이력서 보기"));
 await press("이력서 보기");assert.equal(requests().length,2);assert.match(container.textContent,/가상 자기소개/);
});
test("조회 중 창 이탈 후 늦은 응답은 표시하지 않음",async()=>{
 const pending=deferred();reply=()=>pending.promise;await draw();await press("이력서 보기");
 await act(async()=>window.dispatchEvent(new window.Event("blur")));assert.equal(requests()[0].signal.aborted,true);
 pending.resolve(json(200,{applicationId:30,workerId:40,resume}));await settle();assert.doesNotMatch(container.textContent,/가상 자기소개/);
});
test("응답 전후 계정이 바뀌면 이전 이력서를 표시하지 않고 세션 차단",async()=>{
 const pending=deferred();reply=()=>pending.promise;await draw();await press("이력서 보기");session={...EMPLOYER,id:EMPLOYER.id+1};
 pending.resolve(json(200,{applicationId:30,workerId:40,resume}));await settle();assert.doesNotMatch(container.textContent,/가상 자기소개/);assert.equal(blocked.length,1);
});
test("다른 지원자로 전환하면 이전 이력서와 열린 상태를 초기화",async()=>{
 await draw();await press("이력서 보기");await draw(31);assert.doesNotMatch(container.textContent,/가상 자기소개/);assert.ok(byText(container,"button","이력서 보기"));assert.equal(requests().length,1);
});
