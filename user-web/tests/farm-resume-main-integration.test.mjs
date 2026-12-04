import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,byText,click,setInput,flush,installDom,installFetch,json,viteServer} from "./farm-login-support.mjs";
installDom();const React=await import("react"),{act,createElement:h}=React,{createRoot}=await import("react-dom/client");const vite=await viteServer();after(()=>vite.close());
const {default:App}=await vite.ssrLoadModule("/src/app/App.tsx");const {agriworkName}=await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const url="/api/farm/me/resume";let fx,root,container,current;
async function settle(){await act(async()=>{await flush(30);});}async function press(el){assert.ok(el);await act(async()=>click(el));await settle();}
const panel=()=>container.querySelector('[aria-label="본인 이력서"]');
beforeEach(async()=>{
 localStorage.clear();sessionStorage.clear();localStorage.setItem("onday-farm-resume",JSON.stringify({summary:"기존 브라우저 자료",experience:"이관 금지"}));
 current={registered:false,summary:"",experience:"",vehicleOwnership:null,version:0,updatedAt:null};fx=installFetch();
 fx.always("GET","/api/farm/auth/me",()=>json(200,WORKER)).always("GET","/api/farm/auth/csrf",()=>json(200,CSRF))
  .always("GET","/api/farm/job-postings?page=0&size=20",()=>json(200,{jobPostings:[],page:0,size:20,hasNext:false}))
  // main의 찜 건수 조회도 명시적으로 모의한다. 이력서 검증 기대는 유지한다.
  .always("GET","/api/farm/me/favorites/summary",()=>json(200,{totalCount:0}))
  .always("GET","/api/farm/me/applications/summary",()=>json(200,{totalCount:0}))
  .always("GET","/api/farm/me/applications?status=ALL&limit=20",()=>json(200,{items:[],nextCursor:null,hasMore:false}))
  .always("GET","/api/farm/me/salary-account",()=>json(200,{registered:false,bankCode:null,maskedAccountNumber:null,accountHolderName:null,version:0}))
  .always("GET",url,()=>json(200,current)).always("PUT",url,call=>{const body=JSON.parse(call.init.body);current={registered:true,summary:body.summary,experience:body.experience,vehicleOwnership:body.vehicleOwnership,version:body.expectedVersion+1,updatedAt:"2026-12-03T00:00:00Z"};return json(200,current);});
 container=document.createElement("div");document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();
 await press(byText(container,".studio-links button",agriworkName));await press(byText(container,".bottom-nav button","MY"));await settle();
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();assert.deepEqual(fx.unexpected.filter(u=>u.includes("/api/farm/")),[]);});
// M-1 재현: 서버 응답을 모두 정상으로 준비해도 저장 뒤 입력창이 접히는지 본다(main 356f242의 동작).
const M=()=>container.querySelector('[name=summary]');
test("[회귀 M-1] 서버 저장 성공",async()=>{
 await press(byText(panel(),"button","이력서 수정"));await act(async()=>setInput(M(),"저장한 자기소개"));await settle();await press(panel().querySelector('[type=checkbox]'));await press(byText(panel(),"button","이력서 저장"));
 assert.equal(current.summary,"저장한 자기소개");assert.equal(current.version,1);
});
test("[회귀 M-1] 서버 저장 성공 뒤 입력창이 접혀야 함",async()=>{
 await press(byText(panel(),"button","이력서 수정"));await act(async()=>setInput(M(),"저장한 자기소개"));await settle();await press(panel().querySelector('[type=checkbox]'));await press(byText(panel(),"button","이력서 저장"));
 assert.ok(M()===null,"저장 뒤에도 입력창이 열려 있음");
});

test("[회귀 M-1] 저장 실패는 입력창과 초안 유지",async()=>{await press(byText(panel(),"button","이력서 수정"));await act(async()=>setInput(M(),"보존할 자기소개"));await settle();await press(panel().querySelector('[type=checkbox]'));fx.on("PUT",url,json(500,{}));await press(byText(panel(),"button","이력서 저장"));assert.ok(M());assert.equal(M().value,"보존할 자기소개");assert.equal(fx.calls.filter(c=>c.method==="PUT").length,1);});
