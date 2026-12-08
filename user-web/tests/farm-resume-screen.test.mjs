import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {installDom,flush,viteServer} from "./farm-login-support.mjs";
installDom();const React=await import("react"),{act,createElement:h}=React,{createRoot}=await import("react-dom/client");const vite=await viteServer();after(()=>vite.close());
const {default:Panel}=await vite.ssrLoadModule("/src/domains/farm/components/FarmServerResume.tsx");
let manager,container,root;
const current={registered:false,summary:"",experience:"",vehicleOwnership:null,version:0,updatedAt:null};
async function render(){await act(async()=>root.render(h(Panel,{actions:manager,editing:true,onEdit(){},onClose(){}})));await act(async()=>{await flush(8);});}
beforeEach(()=>{manager={ready:true,sessionError:null,state:{readRevision:1,current,lastSuccess:null,successRequest:null,request:null,draft:null,loading:false,saving:false,unresolved:false,needsComparison:false,error:null,readError:null,notice:null},load:async()=>null,save:async()=>null,remember(){},discardDraft(){manager.state={...manager.state,draft:null};},cancel(){},retry:async()=>null,recheckSession(){}};container=document.createElement("div");document.body.append(container);root=createRoot(container);});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();});
test("빈 내용·차량 미입력 표시, 사용자 확인 전 저장 차단",async()=>{await render();assert.equal(container.querySelector('[name=summary]').value,"");assert.equal(container.querySelector('[name=vehicleOwnership]:checked').value,"");assert.equal(container.querySelector('[type=submit]').disabled,true);await act(async()=>container.querySelector('[type=checkbox]').click());assert.equal(container.querySelector('[type=submit]').disabled,false);});
test("비교 필요·조회 실패는 초안을 남기고 저장 차단",async()=>{manager.state={...manager.state,needsComparison:true,draft:{summary:"초안",experience:"경험",vehicleOwnership:null},readError:new Error("조회 실패")};await render();assert.equal(container.querySelector('[name=summary]').value,"초안");assert.equal(container.querySelector('[type=submit]').disabled,true);assert.match(container.textContent,/조회 실패/);});
test("세션 차단은 이전 내용·성공·초안을 숨김",async()=>{manager={...manager,ready:false,state:{...manager.state,draft:{summary:"비공개 초안",experience:"",vehicleOwnership:null},lastSuccess:{...current,summary:"비공개 성공"}}};await render();assert.doesNotMatch(container.textContent,/비공개/);assert.equal(container.querySelector('textarea'),null);assert.match(container.textContent,/로그인/);});

// 단위 검증 보완(검증자 작성, 2026-12-03). 위 검사와 기대값은 바꾸지 않았다.
const btn=t=>[...container.querySelectorAll("button")].find(b=>b.textContent===t),check=()=>container.querySelector("[type=checkbox]"),put=p=>{manager={...manager,state:{...manager.state,...p}};};
const err=(m,status=null)=>Object.assign(new Error(m),{status}),saved=v=>({...current,registered:true,version:v,summary:"서버 소개",vehicleOwnership:"NOT_OWNED",updatedAt:"2026-12-03T00:00:00Z"});
test("조회 중·조회 실패·미등록을 구분해 표시",async()=>{put({current:null,loading:true});await render();assert.match(container.textContent,/확인하고 있어요/);assert.doesNotMatch(container.textContent,/아직 저장한 이력서가 없어요/);put({loading:false,readError:err("조회 실패")});await render();assert.match(container.textContent,/조회 실패/);assert.doesNotMatch(container.textContent,/아직 저장한 이력서가 없어요/);assert.equal(container.querySelector("fieldset").disabled,true);put({readError:null,current});await render();if(btn("기존 이력서 확인하기").getAttribute("aria-expanded")!=="true")await act(async()=>btn("기존 이력서 확인하기").click());assert.match(container.textContent,/아직 저장한 이력서가 없어요/);});
test("서버 기록을 그대로 표시, 차량 3가지 표시",async()=>{for(const [v,t] of [["OWNED","있어요"],["NOT_OWNED","없어요"],[null,"선택하지 않았어요."]]){put({current:{...saved(2),vehicleOwnership:v}});await render();if(btn("기존 이력서 확인하기").getAttribute("aria-expanded")!=="true")await act(async()=>btn("기존 이력서 확인하기").click());assert.equal(container.querySelector(".farm-resume-comparison dl > div:last-child dd").textContent,t);}});
test("새 조회·초안 변경·버전 변경은 이전 확인을 무효로 만듦",async()=>{for(const p of [{readRevision:2},{draft:{summary:"바뀜",experience:"",vehicleOwnership:null}},{current:saved(1)}]){put({readRevision:1,draft:null,current});await render();if(!check().checked)await act(async()=>check().click());assert.equal(check().checked,true);put(p);await render();assert.equal(check().checked,false);assert.equal(btn("이력서 저장").disabled,true);}});
test("확인 뒤 저장은 초안 그대로 1회, 확인 전 submit 이벤트는 무시",async()=>{const got=[];manager.save=async d=>{got.push(d);return null;};put({draft:{summary:" 앞뒤 공백 ",experience:"a\nb",vehicleOwnership:"OWNED"}});await render();const submit=async()=>{await act(async()=>container.querySelector("form").dispatchEvent(new window.Event("submit",{bubbles:true,cancelable:true})));};await submit();assert.equal(got.length,0);await act(async()=>check().click());await submit();assert.deepEqual(got,[{summary:" 앞뒤 공백 ",experience:"a\nb",vehicleOwnership:"OWNED"}]);});
for(const [n,p] of [["저장 중",{saving:true}],["미확정",{unresolved:true}],["조회 중",{loading:true}],["조회 실패",{readError:err("x")}],["비교 필요",{needsComparison:true}]])test(n+"에는 확인·저장 잠금",async()=>{await render();await act(async()=>check().click());put(p);await render();assert.equal(check().disabled,true);assert.equal(btn(n==="저장 중"?"이력서 저장 확인 중…":"이력서 저장").disabled,true);});
test("길이 초과 초안은 저장 잠금, 입력칸 최대 800",async()=>{put({draft:{summary:"a".repeat(801),experience:"",vehicleOwnership:null}});await render();await act(async()=>check().click());assert.equal(btn("이력서 저장").disabled,true);for(const t of container.querySelectorAll("textarea"))assert.equal(t.maxLength,800);});
test("내용은 HTML로 실행되지 않고 이전 성공·미확정을 따로 표시",async()=>{put({current:{...saved(3),summary:"<img src=x>"},lastSuccess:saved(1),unresolved:true,request:{}});await render();assert.equal(container.querySelector("img"),null);assert.doesNotMatch(container.textContent,/이전에 저장 응답을 확인한/);assert.match(container.textContent,/저장 결과가 미확정/);assert.ok(btn("같은 내용으로 저장 결과 확인"));});
const pressFocused=async b=>{b.focus();await act(async()=>b.click());};
test("재확인 버튼이 사라지면 초점이 이력서 영역에 남음",async()=>{put({unresolved:true});await render();await pressFocused(btn("같은 내용으로 저장 결과 확인"));put({saving:true});await render();put({saving:false,unresolved:false});await render();assert.equal(document.activeElement,container.querySelector(".farm-server-resume"));});
test("마우스 재확인·옮긴 초점·숨김·세션 차단에서는 초점을 옮기지 않음",async()=>{const o=document.createElement("button");document.body.append(o);try{for(const mode of ["mouse","moved","hidden","blocked"]){document.activeElement.blur?.();put({unresolved:true,saving:false});manager.ready=true;await render();const b=btn("같은 내용으로 저장 결과 확인");if(mode==="mouse")await act(async()=>b.click());else await pressFocused(b);if(mode==="moved")o.focus();if(mode==="hidden")Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});if(mode==="blocked")manager={...manager,ready:false};try{put({unresolved:false});await render();}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}manager={...manager,ready:true};await render();assert.equal(document.activeElement,mode==="moved"?o:document.body,mode);}}finally{o.remove();}});
test("저장 완료 뒤 초점이 이력서 영역 안",async()=>{await render();await act(async()=>check().click());const b=btn("이력서 저장");b.focus();await act(async()=>container.querySelector("form").dispatchEvent(new window.Event("submit",{bubbles:true,cancelable:true})));put({saving:true});await render();put({saving:false,current:saved(1),lastSuccess:saved(1)});await render();assert.ok(container.querySelector(".farm-server-resume").contains(document.activeElement));});

function EditingHarness({onOpening}){
 const [editing,setEditing]=React.useState(false);
 return h(Panel,{actions:manager,editing,onEdit(){onOpening?.();setEditing(true);},onClose(){setEditing(false);}});
}
test("[회귀 R-3] 키보드 열기는 첫 입력칸, 닫기는 호출 버튼으로 초점 복원",async()=>{
 await act(async()=>root.render(h(EditingHarness)));
 await pressFocused(btn("이력서 수정"));
 assert.equal(document.activeElement,container.querySelector('[name=summary]'));
 await pressFocused(btn("입력창 닫기"));
 assert.equal(document.activeElement,btn("이력서 수정"));
});
test("[회귀 R-3] 열기 도중 사용자가 밖으로 옮겼다 풀어도 초점을 빼앗지 않음",async()=>{
 const outside=document.createElement("button");document.body.append(outside);
 try{
  await act(async()=>root.render(h(EditingHarness,{onOpening(){outside.focus();outside.blur();}})));
  await pressFocused(btn("이력서 수정"));
  assert.equal(document.activeElement,document.body);
 }finally{outside.remove();}
});
test("[회귀 R-3] 열기 도중 세션이 차단되면 입력과 이전 성공을 숨기고 예약 폐기",async()=>{
 put({lastSuccess:saved(1),draft:{summary:"비공개 초안",experience:"",vehicleOwnership:null}});
 await act(async()=>root.render(h(EditingHarness,{onOpening(){manager={...manager,ready:false};}})));
 await pressFocused(btn("이력서 수정"));
 assert.equal(container.querySelector("textarea"),null);assert.doesNotMatch(container.textContent,/비공개 초안|서버 소개/);
 manager={...manager,ready:true};await act(async()=>root.render(h(EditingHarness)));
 assert.equal(document.activeElement,document.body,"세션 복구만으로 이전 초점 예약을 실행하지 않음");
});

// 재검증 보완(m1-recheck): 저장 성공 접힘의 수명·초점 경계
function SaveHarness({log}){const [editing,setEditing]=React.useState(false);return h(Panel,{actions:manager,editing,onEdit(){setEditing(true);},onClose(){log.n++;setEditing(false);}});}
async function startPendingSave(log){let resolve;manager={...manager,state:{...manager.state,current:saved(1)},save:()=>new Promise(r=>{resolve=r;})};await act(async()=>root.render(h(SaveHarness,{log})));await pressFocused(btn("이력서 수정"));await act(async()=>check().click());btn("이력서 저장").focus();await act(async()=>container.querySelector("form").dispatchEvent(new window.Event("submit",{bubbles:true,cancelable:true})));return async v=>{await act(async()=>{resolve(v);await flush(4);});};}
test("[회귀 M-1] 키보드 저장 성공은 접히고 초점은 이력서 수정 버튼",async()=>{const log={n:0},done=await startPendingSave(log);await done(saved(2));assert.equal(container.querySelector("form"),null);assert.equal(log.n,1);assert.ok(document.activeElement===btn("이력서 수정"));});
test("[회귀 M-1] 저장 실패·미확정(null)은 접지 않음",async()=>{const log={n:0},done=await startPendingSave(log);await done(null);assert.ok(container.querySelector("form"));assert.equal(log.n,0);});
test("[회귀 M-1] 저장 중 닫고 다시 연 새 편집기는 이전 세대의 늦은 성공에 닫히지 않음",async()=>{const log={n:0},done=await startPendingSave(log);await pressFocused(btn("입력창 닫기"));await pressFocused(btn("이력서 수정"));const n=log.n;await done(saved(2));assert.ok(container.querySelector("form"));assert.equal(log.n,n);});
test("[회귀 M-1] 저장 중 밖으로 옮긴 초점은 성공 뒤에도 빼앗지 않음",async()=>{const o=document.createElement("button");document.body.append(o);try{const log={n:0},done=await startPendingSave(log);o.focus();await done(saved(2));assert.equal(container.querySelector("form"),null);assert.ok(document.activeElement===o);}finally{o.remove();}});
test("[회귀 M-1] 화면 숨김·언마운트 뒤 늦은 성공은 접지 않음",async()=>{let log={n:0},done=await startPendingSave(log);Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await done(saved(2));}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}assert.ok(container.querySelector("form"));assert.equal(log.n,0);await act(async()=>root.render(h("p",null,"빈 화면")));log={n:0};done=await startPendingSave(log);await act(async()=>root.render(h("p",null,"다른 화면")));await done(saved(2));assert.equal(log.n,0);});

// M-2 재현 B를 정식 회귀로 전환. 기존 검증 기록의 재현 파일은 그대로 보존한다.
test("[회귀 M-2] 저장 대기 중 body로 빠진 초점은 성공 뒤 수정 버튼으로 복원",async()=>{
 const log={n:0},done=await startPendingSave(log),button=btn("이력서 저장");
 button.blur();assert.equal(document.activeElement,document.body);
 await done(saved(2));
 assert.equal(container.querySelector("form"),null);assert.equal(log.n,1);
 assert.equal(document.activeElement,btn("이력서 수정"));
});

test("[회귀 M-2] 사용자가 밖으로 옮겼다 풀어 body에 있어도 저장 뒤 초점을 빼앗지 않음",async()=>{
 const outside=document.createElement("button");document.body.append(outside);
 try{
  const log={n:0},done=await startPendingSave(log);
  outside.focus();outside.blur();assert.equal(document.activeElement,document.body);
  await done(saved(2));
  assert.equal(container.querySelector("form"),null);assert.equal(log.n,1);
  assert.equal(document.activeElement,document.body);
 }finally{outside.remove();}
});

test("[회귀 M-2] 마우스 제출로 body에 있던 초점은 저장 성공 뒤 임의 복원하지 않음",async()=>{
 const log={n:0};manager={...manager,save:async()=>saved(2)};
 await act(async()=>root.render(h(SaveHarness,{log})));
 await act(async()=>btn("이력서 수정").click());
 await act(async()=>check().click());assert.equal(document.activeElement,document.body);
 await act(async()=>{container.querySelector("form").dispatchEvent(new window.Event("submit",{bubbles:true,cancelable:true}));await flush(4);});
 assert.equal(container.querySelector("form"),null);assert.equal(log.n,1);
 assert.equal(document.activeElement,document.body);
});

// PR #139: 열린 편집기에서 미확정 재확인 성공도 저장과 같은 완료 흐름을 사용한다.
async function startPendingRetry(log){
 let resolve;
 manager={...manager,state:{...manager.state,current:saved(1),unresolved:true,draft:{summary:"최초 초안",experience:"",vehicleOwnership:null}},retry:()=>new Promise(r=>{resolve=r;})};
 await act(async()=>root.render(h(SaveHarness,{log})));
 await pressFocused(btn("이력서 수정"));
 await pressFocused(btn("같은 내용으로 저장 결과 확인"));
 return async v=>{await act(async()=>{resolve(v);await flush(4);});};
}
test("[회귀 PR139] 열린 편집기 재확인 성공은 접히고 수정 버튼으로 복원",async()=>{
 const log={n:0},done=await startPendingRetry(log);await done(saved(2));
 assert.equal(container.querySelector("form"),null);assert.equal(log.n,1);assert.ok(document.activeElement===btn("이력서 수정"));
});
test("[회귀 PR139] 재확인 대기 중 옮긴 초점은 성공 뒤에도 유지",async()=>{
 const outside=document.createElement("button");document.body.append(outside);
 try{const log={n:0},done=await startPendingRetry(log);outside.focus();await done(saved(2));assert.equal(container.querySelector("form"),null);assert.ok(document.activeElement===outside);}finally{outside.remove();}
});
test("[회귀 PR139] 재확인 실패는 편집기·초안을 유지",async()=>{
 const log={n:0},done=await startPendingRetry(log);await done(null);assert.equal(log.n,0);assert.equal(container.querySelector('[name=summary]').value,"최초 초안");
});
test("[회귀 PR139] 재확인 중 닫고 다시 연 편집기는 늦은 성공으로 닫지 않음",async()=>{
 const log={n:0},done=await startPendingRetry(log);await pressFocused(btn("입력창 닫기"));await pressFocused(btn("이력서 수정"));const n=log.n;await done(saved(2));assert.ok(container.querySelector("form"));assert.equal(log.n,n);
});
test("[회귀 PR139] 재확인 중 세션 차단은 이전 자료를 숨기고 늦은 성공으로 닫지 않음",async()=>{
 const log={n:0},done=await startPendingRetry(log);manager={...manager,ready:false};await act(async()=>root.render(h(SaveHarness,{log})));await done(saved(2));assert.equal(log.n,0);assert.equal(container.querySelector("textarea"),null);assert.doesNotMatch(container.textContent,/최초 초안|서버 소개/);
});

test("[회귀 PR139] 재확인 버튼이 성공 상태 반영으로 먼저 사라져도 수정 버튼으로 복원",async()=>{
 const log={n:0};let resolve;
 manager={...manager,state:{...manager.state,current:saved(1),unresolved:true},retry:()=>new Promise(r=>{resolve=r;})};
 await act(async()=>root.render(h(SaveHarness,{log})));await pressFocused(btn("이력서 수정"));await pressFocused(btn("같은 내용으로 저장 결과 확인"));
 put({unresolved:false,current:saved(2)});await act(async()=>root.render(h(SaveHarness,{log})));
 await act(async()=>{resolve(saved(2));await flush(4);});
 assert.equal(container.querySelector("form"),null);assert.equal(log.n,1);assert.ok(document.activeElement===btn("이력서 수정"));
});


// 재검증 보완(pr139-retry-recheck): 재확인 성공의 숨김·언마운트·마우스 경계
async function pendingRetryCheck(log,open){let resolve;manager={...manager,state:{...manager.state,current:saved(1),unresolved:true,draft:{summary:"최초 초안",experience:"",vehicleOwnership:null}},retry:()=>new Promise(r=>{resolve=r;})};await act(async()=>root.render(h(SaveHarness,{log})));if(open)await pressFocused(btn("이력서 수정"));await pressFocused(btn("같은 내용으로 저장 결과 확인"));return async v=>{await act(async()=>{resolve(v);await flush(4);});};}
test("[회귀 PR139] 열린 편집기 재확인 중 화면 숨김 → 늦은 성공은 닫지 않음", async()=>{const log={n:0},done=await pendingRetryCheck(log,true);Object.defineProperty(document,"visibilityState",{value:"hidden",configurable:true});try{await done(saved(2));}finally{Object.defineProperty(document,"visibilityState",{value:"visible",configurable:true});}assert.ok(container.querySelector("form"));assert.equal(log.n,0);});
test("[회귀 PR139] 열린 편집기 재확인 중 언마운트 → 늦은 성공은 onClose 없음", async()=>{const log={n:0},done=await pendingRetryCheck(log,true);await act(async()=>root.render(h("p",null,"다른 화면")));await done(saved(2));assert.equal(log.n,0);});
test("[회귀 PR139] 마우스 재확인 성공(열린 편집기) → 접히되 초점 이동 없음", async()=>{const log={n:0};let resolve;manager={...manager,state:{...manager.state,current:saved(1),unresolved:true},retry:()=>new Promise(r=>{resolve=r;})};await act(async()=>root.render(h(SaveHarness,{log})));await pressFocused(btn("이력서 수정"));document.activeElement.blur();await act(async()=>btn("같은 내용으로 저장 결과 확인").click());await act(async()=>{resolve(saved(2));await flush(4);});assert.equal(log.n,1);assert.ok(document.activeElement===document.body,"초점: "+document.activeElement.tagName);});

// P139-1 재현 P1을 정식 회귀로 전환. 원본 repro와 기존 실행 로그는 보존한다.
async function reflectClosedRetry(log){
 put({unresolved:false,current:saved(2),lastSuccess:saved(2)});
 await act(async()=>root.render(h(SaveHarness,{log})));
}
test("[회귀 P139-1] 닫힌 편집기 재확인 성공: 버튼이 먼저 사라져도 이력서 영역으로 복원",async()=>{
 const log={n:0};const done=await pendingRetryCheck(log,false);
 await reflectClosedRetry(log);await done(saved(2));
 assert.equal(log.n,0);assert.equal(container.querySelector("form"),null);
 assert.ok(document.activeElement===container.querySelector(".farm-server-resume"));
 assert.doesNotMatch(container.textContent,/이전에 저장 응답을 확인한/);
});
for(const released of [false,true])test("[회귀 P139-1] 닫힌 편집기 재확인 대기 중 옮긴 초점 보호: body 복귀 "+released,async()=>{
 const outside=document.createElement("button");document.body.append(outside);
 try{
  const log={n:0};const done=await pendingRetryCheck(log,false);
  outside.focus();if(released)outside.blur();await reflectClosedRetry(log);await done(saved(2));
  assert.equal(log.n,0);assert.ok(document.activeElement===(released?document.body:outside));
 }finally{outside.remove();}
});
test("[회귀 P139-1] 닫힌 편집기 마우스 재확인에는 임의 포커스 복원 없음",async()=>{
 const log={n:0};let resolve;
 manager={...manager,state:{...manager.state,current:saved(1),unresolved:true},retry:()=>new Promise(r=>{resolve=r;})};
 await act(async()=>root.render(h(SaveHarness,{log})));document.activeElement.blur?.();
 await act(async()=>btn("같은 내용으로 저장 결과 확인").click());await reflectClosedRetry(log);
 await act(async()=>{resolve(saved(2));await flush(4);});
 assert.equal(log.n,0);assert.ok(document.activeElement===document.body);
});
test("[회귀 P139-1] 닫힌 편집기 재확인 실패는 초안·이전 성공·미확정 유지",async()=>{
 const log={n:0};const done=await pendingRetryCheck(log,false);put({lastSuccess:saved(1)});await act(async()=>root.render(h(SaveHarness,{log})));await done(null);
 assert.equal(log.n,0);assert.equal(manager.state.unresolved,true);assert.equal(manager.state.draft.summary,"최초 초안");assert.equal(manager.state.lastSuccess.version,1);
 assert.ok(btn("같은 내용으로 저장 결과 확인"));
});
test("[회귀 P139-1] 닫힌 편집기 재확인 중 계정 차단·복구로 취소된 포커스 예약은 재실행 안 함",async()=>{
 const log={n:0};const done=await pendingRetryCheck(log,false);
 manager={...manager,ready:false};await act(async()=>root.render(h(SaveHarness,{log})));
 assert.doesNotMatch(container.textContent,/최초 초안|서버 소개/);
 manager={...manager,ready:true};await reflectClosedRetry(log);await done(saved(2));
 assert.equal(log.n,0);assert.ok(document.activeElement===document.body);
});

test("저장된 이력서는 비교 버튼을 누른 뒤에만 항목별로 표시",async()=>{
 let loads=0;manager.load=async()=>{loads++;return manager.state.current;};
 manager.state.current={...current,registered:true,summary:"사과 수확 경험",experience:"농작업 2년",vehicleOwnership:"OWNED",version:3};
 await render();
 assert.equal(container.querySelector('[aria-label="저장된 이력서"]'),null);
 const compare=[...container.querySelectorAll('button')].find(button=>button.textContent==="기존 이력서 확인하기");
 await act(async()=>compare.click());
 assert.equal(loads,1);
 const panel=container.querySelector('[aria-label="저장된 이력서"]');
 assert.ok(panel);assert.equal(panel.querySelectorAll('dt').length,3);
 assert.match(panel.textContent,/사과 수확 경험/);assert.match(panel.textContent,/있어요/);
 assert.equal(compare.getAttribute('aria-expanded'),'true');
 await act(async()=>compare.click());assert.equal(compare.getAttribute("aria-expanded"),"false");assert.equal(container.querySelector('[aria-label="저장된 이력서"]'),null);
});
