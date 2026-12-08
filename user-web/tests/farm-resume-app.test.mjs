import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,byText,click,setInput,flush,installDom,installFetch,json,viteServer} from "./farm-login-support.mjs";
installDom();const React=await import("react"),{act,createElement:h}=React,{createRoot}=await import("react-dom/client");const vite=await viteServer();after(()=>vite.close());
const {default:App}=await vite.ssrLoadModule("/src/app/App.tsx");const {agriworkName}=await vite.ssrLoadModule("/src/domains/farm/model/agriworkBrand.ts");
const url="/api/farm/me/resume";let fx,root,container,current;
async function settle(){await act(async()=>{await flush(30);});}
// setImmediate 반복만으로는 App의 rAF 초점 복원 완료를 보장할 수 없다.
async function waitForFocusFrame(){await act(async()=>{await new Promise(resolve=>window.requestAnimationFrame(()=>resolve()));});}async function press(el){assert.ok(el);await act(async()=>click(el));await settle();}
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
  // I-1: 서버 맞춤 설정의 조회·선택지만 모의한다. 이력서·스크롤 검증은 유지한다.
  .always("GET","/api/farm/me/job-preferences",()=>json(200,{registered:false,regions:[],cropCodes:[],workGroupIds:[],version:0,updatedAt:null}))
  .always("GET","/api/farm/job-search/options",()=>json(200,{districts:[],crops:[]}))
  .always("GET","/api/farm/me/salary-account",()=>json(200,{registered:false,bankCode:null,maskedAccountNumber:null,accountHolderName:null,version:0}))
  .always("GET",url,()=>json(200,current)).always("PUT",url,call=>{const body=JSON.parse(call.init.body);current={registered:true,summary:body.summary,experience:body.experience,vehicleOwnership:body.vehicleOwnership,version:body.expectedVersion+1,updatedAt:"2026-12-03T00:00:00Z"};return json(200,current);});
 container=document.createElement("div");document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();
 await press(byText(container,".studio-links button",agriworkName));await press(byText(container,".bottom-nav button","MY"));await settle();
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();assert.deepEqual(fx.unexpected.filter(u=>u.includes("/api/farm/")),[]);});
test("MY는 서버 빈 이력서부터 시작하고 기존 브라우저 자료를 이관·삭제하지 않음",async()=>{
 await press(byText(panel(),"button","이력서 수정"));assert.equal(panel().querySelector('[name=summary]').value,"");assert.equal(panel().querySelector('[name=experience]').value,"");assert.equal(panel().querySelector('[name=vehicleOwnership]:checked').value,"");
 assert.match(localStorage.getItem("onday-farm-resume"),/기존 브라우저 자료/);assert.equal(fx.calls.filter(c=>c.method==="PUT").length,0);
 await press(panel().querySelector('[type=checkbox]'));await press(byText(panel(),"button","이력서 저장"));assert.equal(current.vehicleOwnership,null);assert.equal(current.summary,"");assert.equal(current.version,1);
 assert.match(localStorage.getItem("onday-farm-resume"),/기존 브라우저 자료/);
});
test("409→GET 실패는 초안과 저장 잠금 유지, GET 성공 뒤 새 확인 필요",async()=>{
 await press(byText(panel(),"button","이력서 수정"));await act(async()=>setInput(panel().querySelector('[name=summary]'),"작성한 소개"));await settle();await press(panel().querySelector('[type=checkbox]'));
 fx.on("PUT",url,json(409,{code:"RESUME_VERSION_CONFLICT"}));await press(byText(panel(),"button","이력서 저장"));
 fx.on("GET",url,json(500,{}));if(byText(panel(),"button","기존 이력서 확인하기").getAttribute("aria-expanded")==="true")await press(byText(panel(),"button","기존 이력서 확인하기"));await press(byText(panel(),"button","기존 이력서 확인하기"));assert.equal(panel().querySelector('[name=summary]').value,"작성한 소개");assert.equal(byText(panel(),"button","이력서 저장").disabled,true);
 if(byText(panel(),"button","기존 이력서 확인하기").getAttribute("aria-expanded")==="true")await press(byText(panel(),"button","기존 이력서 확인하기"));await press(byText(panel(),"button","기존 이력서 확인하기"));assert.equal(panel().querySelector('[type=checkbox]').checked,false);assert.equal(panel().querySelector('[name=summary]').value,"작성한 소개");
 assert.equal(fx.calls.filter(c=>c.method==="PUT").length,1);
});

// 단위 검증 보완(검증자 작성, 2026-12-03). 위 검사와 기대값은 바꾸지 않았다.
const puts=()=>fx.calls.filter(c=>c.method==="PUT"),ev=async(n,t=window)=>{await act(async()=>{t.dispatchEvent(new window.Event(n));});await settle();},nav=t=>press(byText(container,".bottom-nav button",t));
const edit=()=>press(byText(panel(),"button","이력서 수정")),type=async s=>{await act(async()=>setInput(panel().querySelector("[name=summary]"),s));await settle();},confirm=()=>press(panel().querySelector("[type=checkbox]")),saveBtn=()=>panel().querySelector("[type=submit]");
async function saveText(s,reply){await edit();await type(s);await confirm();if(reply)fx.on("PUT",url,reply);await press(saveBtn());}
test("[회귀 R-1] 일반 403 → 비교 실패 → 성공 후 새 동의로만 저장",async()=>{
 await saveText("작성한 소개",json(403,{code:"FORBIDDEN"}));
 assert.equal(panel().querySelector("[name=summary]").value,"작성한 소개");
 assert.equal(saveBtn().disabled,true);assert.equal(panel().querySelector('[type=checkbox]').disabled,true);
 fx.on("GET",url,json(500,{}));if(byText(panel(),"button","기존 이력서 확인하기").getAttribute("aria-expanded")==="true")await press(byText(panel(),"button","기존 이력서 확인하기"));await press(byText(panel(),"button","기존 이력서 확인하기"));
 assert.equal(saveBtn().disabled,true);assert.equal(puts().length,1);
 assert.equal(panel().querySelector("[name=summary]").value,"작성한 소개");
 current={registered:true,summary:"다른 기기 소개",experience:"",vehicleOwnership:null,version:4,updatedAt:"2026-12-03T01:00:00Z"};
 if(byText(panel(),"button","기존 이력서 확인하기").getAttribute("aria-expanded")==="true")await press(byText(panel(),"button","기존 이력서 확인하기"));await press(byText(panel(),"button","기존 이력서 확인하기"));
 assert.equal(saveBtn().disabled,true);assert.equal(panel().querySelector('[type=checkbox]').checked,false);
 assert.equal(panel().querySelector("[name=summary]").value,"작성한 소개");
 assert.match(panel().textContent,/다른 기기 소개/);assert.equal(puts().length,1);
 await confirm();await press(saveBtn());assert.equal(puts().length,2);
 assert.equal(JSON.parse(puts()[1].init.body).expectedVersion,4);
 assert.equal(JSON.parse(puts()[1].init.body).summary,"작성한 소개");
});
test("409 → 최신 성공 → 새 확인 → 최신 버전으로 저장",async()=>{await saveText("작성한 소개",json(409,{code:"RESUME_VERSION_CONFLICT"}));current={registered:true,summary:"다른 기기",experience:"",vehicleOwnership:"OWNED",version:4,updatedAt:"2026-12-03T00:00:00Z"};if(byText(panel(),"button","기존 이력서 확인하기").getAttribute("aria-expanded")==="true")await press(byText(panel(),"button","기존 이력서 확인하기"));await press(byText(panel(),"button","기존 이력서 확인하기"));assert.match(panel().textContent,/다른 기기/);assert.equal(saveBtn().disabled,true);await confirm();await press(saveBtn());assert.equal(JSON.parse(puts()[1].init.body).expectedVersion,4);assert.equal(current.summary,"작성한 소개");});
test("차량 선택 3가지 저장값",async()=>{await edit();for(const [v,x] of [["OWNED","OWNED"],["NOT_OWNED","NOT_OWNED"],["",null]]){if(!panel().querySelector("[name=summary]"))await edit();await press(panel().querySelector('[name=vehicleOwnership][value="'+v+'"]'));await confirm();await press(saveBtn());assert.equal(current.vehicleOwnership,x);}assert.equal(puts().length,3);});
test("다른 탭에 갔다 오면 전송 중 저장은 중단·미확정, 자동 PUT 없이 재확인으로 복구",async()=>{await edit();await type("작성한 소개");await confirm();fx.on("PUT",url,()=>new Promise(()=>{}));await press(saveBtn());await nav("홈");assert.equal(puts()[0].init.signal.aborted,true);await nav("MY");assert.equal(puts().length,1);const b=byText(panel(),"button","같은 내용으로 저장 결과 확인");assert.ok(b);b.focus();await press(b);assert.equal(puts().length,2);assert.equal(puts()[0].init.body,puts()[1].init.body);assert.equal(document.activeElement,panel());});
test("창 포커스 확인은 전송 중 저장을 끊지 않고 대기 중 초안을 숨김",async()=>{await edit();await type("비공개 초안");await confirm();let done;fx.on("PUT",url,()=>new Promise(r=>{done=r;}));await press(saveBtn());await ev("blur");assert.doesNotMatch(container.textContent,/비공개 초안/);assert.equal(panel().querySelector("textarea"),null);await ev("focus");assert.equal(puts()[0].init.signal.aborted,false);current={registered:true,summary:"비공개 초안",experience:"",vehicleOwnership:null,version:1,updatedAt:"2026-12-03T00:00:00Z"};done(json(200,current));await settle();await press(byText(panel(),"button","기존 이력서 확인하기"));assert.match(panel().textContent,/버전 1/);assert.equal(puts().length,1);});
for(const [n,r] of [["다른 회원",()=>json(200,{...WORKER,id:WORKER.id+1,name:"다른 회원"})],["로그아웃",()=>json(401,{})],["고용주",()=>json(200,{...WORKER,role:"EMPLOYER",nationalityType:null})]])test("복귀 확인에서 "+n+" → 이전 내용·초안 숨김, 늦은 성공 차단",async()=>{await edit();await type("비공개 초안");await confirm();let done;fx.on("PUT",url,()=>{const p=new Promise(x=>{done=x;});p.ignoreAbort=true;return p;});await press(saveBtn());fx.on("GET","/api/farm/auth/me",r());await ev("focus");done(json(200,{registered:true,summary:"비공개 초안",experience:"",vehicleOwnership:null,version:1,updatedAt:"2026-12-03T00:00:00Z"}));await settle();assert.doesNotMatch(container.innerHTML,/비공개 초안/);assert.equal([...container.querySelectorAll("textarea")].some(t=>t.value==="비공개 초안"),false);assert.equal(puts().length,1);});
test("이력서 요청은 MY에서만, 브라우저 자료 원문 그대로",async()=>{const raw=localStorage.getItem("onday-farm-resume"),n=()=>fx.calls.filter(c=>c.url===url).length;const a=n();await nav("홈");assert.equal(n(),a);await saveTextFromMy();assert.equal(localStorage.getItem("onday-farm-resume"),raw);assert.doesNotMatch(container.textContent,/기존 브라우저 자료(?!는)|이관 금지/);});
async function saveTextFromMy(){await nav("MY");await saveText("새 소개");}
test("주소·저장소에 초안과 CSRF를 남기지 않음",async()=>{const snap=JSON.stringify([{...localStorage},{...sessionStorage}]);await saveText("비밀 소개");const now=JSON.stringify([{...localStorage},{...sessionStorage}]);assert.ok(!now.includes("비밀 소개")&&!now.includes(CSRF.token));assert.ok(!location.href.includes("비밀"));void snap;});
test("[회귀 R-3] 키보드로 입력창을 닫아 버튼이 사라져도 초점이 body로 빠지지 않아야 함",async()=>{await edit();const b=byText(panel(),"button","입력창 닫기");b.focus();await press(b);await waitForFocusFrame();assert.equal(b.isConnected,false);assert.ok(document.activeElement===container.querySelector('[data-profile-menu="resume"]'),"MY의 이력서 메뉴로 초점 복원");});
test("[회귀 R-3] 키보드로 이력서 수정을 열어 버튼이 사라져도 초점이 body로 빠지지 않아야 함",async()=>{const b=byText(panel(),"button","이력서 수정");b.focus();await press(b);assert.equal(b.isConnected,false);assert.equal(document.activeElement,panel().querySelector("[name=summary]"));});
test("[회귀 R-4] 서버 이력서 폼을 열 때 기존 화면 스크롤 복원",async()=>{
 const seen=[],old=window.HTMLElement.prototype.scrollTo;
 window.HTMLElement.prototype.scrollTo=function(options){seen.push({element:this,options});};
 try{
  await press(byText(container,".farm-profile-menu-grid button","맞춤 설정"));
  await act(async()=>{await new Promise(r=>setTimeout(r,30));});assert.ok(seen.length>0);seen.length=0;
  await press(byText(container,".farm-profile-menu-grid button","이력서·경력"));await act(async()=>{await new Promise(r=>setTimeout(r,30));});assert.ok(seen.length>0,"서버 입력창으로 이동");
  assert.equal(seen.at(-1).element,panel().closest(".farm-screen"));
  assert.equal(seen.at(-1).options.behavior,"instant");
  const close=byText(panel(),"button","입력창 닫기");close.focus();await press(close);seen.length=0;
  const trigger=byText(panel(),"button","이력서 수정");trigger.focus();await press(trigger);
  await act(async()=>{await new Promise(r=>setTimeout(r,30));});assert.ok(seen.length>0);assert.equal(document.activeElement,panel().querySelector("[name=summary]"));
  assert.equal(puts().length,0);
 }finally{window.HTMLElement.prototype.scrollTo=old;}
});

test("이력서 저장은 보이는 MY 메뉴로 초점을 복원하고 지원 건수를 다시 조회하지 않음", async () => {
  const summaryUrl = "/api/farm/me/applications/summary";
  const summaryReads = () => fx.calls.filter(call => call.method === "GET" && call.url === summaryUrl).length;
  fx.always("GET", summaryUrl, () => json(200, { totalCount: 7 }));
  await nav("홈");
  await nav("MY");
  const metric = () => byText(container, ".farm-profile-metrics button", "지원한 일자리");
  assert.match(metric().textContent, /7/);
  await edit();
  await type("저장할 소개");
  await confirm();
  const readsBeforeSave = summaryReads();
  fx.always("GET", summaryUrl, () => json(401, {}));
  const button = saveBtn();
  button.focus();
  await act(async () => button.form.requestSubmit(button));
  await settle();
  await waitForFocusFrame();
  assert.equal(puts().length, 1);
  assert.equal(panel().querySelector("form"), null);
  const resumeMenu = container.querySelector('[data-profile-menu="resume"]');
  assert.ok(resumeMenu, "MY 이력서 진입 메뉴가 존재해야 함");
  assert.ok(!resumeMenu.closest("[hidden]"), "초점 대상 메뉴는 숨겨진 편집기 밖에 있어야 함");
  assert.ok(document.activeElement === resumeMenu, "저장 후 보이는 MY 이력서 메뉴로 초점을 복원해야 함");
  assert.equal(summaryReads(), readsBeforeSave);
  assert.match(metric().textContent, /7/);
  await nav("홈");
  assert.ok(summaryReads() > readsBeforeSave, "실제 화면 이동은 지원 건수를 다시 조회");
});
