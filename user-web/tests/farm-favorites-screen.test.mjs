import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {flush,installDom,viteServer} from "./farm-login-support.mjs";
installDom();
const React=await import("react"),{createRoot}=await import("react-dom/client"),{act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {default:Button}=await vite.ssrLoadModule("/src/domains/farm/components/FarmFavoriteButton.tsx");
const {default:List}=await vite.ssrLoadModule("/src/domains/farm/components/FarmServerFavorites.tsx");
const {default:Notice}=await vite.ssrLoadModule("/src/domains/farm/components/FarmFavoriteNotice.tsx");
const {FarmFavoriteContext}=await vite.ssrLoadModule("/src/domains/farm/model/farmFavoriteContext.ts");
const at="2026-12-03T01:00:00Z",state={jobPostingId:101,available:true,favorite:true,version:1,favoritedAt:at,updatedAt:at};
let root,container,manager,calls;
async function render(children){await act(async()=>root.render(h(FarmFavoriteContext.Provider,{value:manager},children)));await act(async()=>{await flush(12);});}
beforeEach(()=>{
 calls=[];manager={ready:true,states:{101:state},entries:{},busy:false,statusLoading:false,statusError:null,countError:null,sessionError:null,pageError:null,pageLoading:false,hasMore:false,loadingMore:false,items:[],
 toggle:async(id,desired)=>{calls.push([id,desired]);return state;},retry:async()=>null,loadMore(){},refresh(){},recheckSession(){}};
 container=document.createElement("div");document.body.append(container);root=createRoot(container);
});
afterEach(async()=>{await act(async()=>root.unmount());container.remove();});
test("조회 전 상태는 미가입처럼 확정하지 않고 잠금, 조회 뒤 같은 자리의 해제 버튼",async()=>{
 manager={...manager,states:{},statusLoading:true};const button=h(Button,{postingId:101,title:"공고",selected:false,onClick(){throw Error("legacy");}});
 await render(button);assert.equal(container.querySelector("button").disabled,true);assert.equal(container.querySelector("button").hasAttribute("aria-pressed"),false);
 manager={...manager,states:{101:state},statusLoading:false};await render(button);
 assert.equal(container.querySelector("button").getAttribute("aria-pressed"),"true");
 await act(async()=>container.querySelector("button").click());assert.deepEqual(calls,[[101,false]]);
});
test("미확정은 새 토글을 막고 최초 요청 재확인 경로만 제공",async()=>{
 manager.entries={101:{request:{jobPostingId:101,favorite:false},unresolved:true,phase:"uncertain",lastSuccess:state,error:null}};
 await render(h("div",null,h(Button,{postingId:101,title:"공고",selected:true,onClick(){}}),h(Notice,{actions:manager})));
 assert.equal(container.querySelector(".farm-list-favorite").disabled,true);assert.match(container.textContent,/같은 요청으로 찜 결과 확인/);assert.match(container.textContent,/이전에 확인한 결과/);
 manager={...manager,ready:false,states:{},entries:{},sessionError:null};await render(h(Notice,{actions:manager}));
 assert.doesNotMatch(container.textContent,/이전에 확인한 결과|공고 번호 101/);
});
test("모집 종료 공고도 현재 조회 목록과 무관하게 서버 찜 카드 표시",async()=>{
 manager.items=[{state,posting:{jobPostingId:101,title:"목록 밖 마감 공고",workLocation:"경기도 이천시",cropCode:"FC0101",cropName:"사과",workTypeCode:null,workTypeName:null,workGroupId:"OPEN_FIELD_HARVEST",recruitmentStatus:"ENDED",headcount:3,dailyWage:120000,latitude:null,longitude:null,workDates:["2026-12-01"],recruitingWorkDates:[]}}];
 await render(h(List,{actions:manager,onOpen:job=>calls.push(job.id),onBrowse(){}}));
 assert.match(container.textContent,/목록 밖 마감 공고/);assert.match(container.textContent,/모집 마감/);
 assert.equal(container.querySelector(".farm-list-favorite").getAttribute("aria-pressed"),"true");
});

// ── 2026-12-03 단위 검증 보완(검증자). 위 기존 검사와 기대값은 바꾸지 않았다. ──
const listItem=(status,extra={})=>({state,posting:{jobPostingId:101,title:"찜 공고",workLocation:"경기도 이천시",cropCode:"FC0101",cropName:"사과",workTypeCode:null,workTypeName:null,workGroupId:"OPEN_FIELD_HARVEST",recruitmentStatus:status,headcount:3,dailyWage:120000,latitude:null,longitude:null,workDates:["2026-12-01"],recruitingWorkDates:[],...extra}});
const listView=(props={})=>h(List,{actions:manager,onOpen:job=>calls.push(job),onBrowse:()=>calls.push("browse"),...props});
const favButton=(extra={})=>h(Button,{postingId:101,title:"공고",selected:false,onClick(){calls.push("legacy");},...extra});
const btn=text=>[...container.querySelectorAll("button")].find(b=>b.textContent.includes(text));
for(const [status,label] of [["RECRUITING","모집 중"],["PAUSED","모집 일시중단"],["ENDED","모집 마감"],["UNKNOWN","모집 상태 확인 필요"]])
 test("모집 상태 "+status+" → '"+label+"'으로 구분, 찜 해제는 계속 가능",async()=>{manager.items=[listItem(status)];await render(listView());assert.equal(container.querySelector(".farm-job-meta span").textContent,label);assert.equal(container.querySelector(".farm-list-favorite").disabled,false);});
test("카드 배치: 기존 카드 구조 안의 위치·찜 자리 유지, 찜 클릭은 상세를 열지 않음",async()=>{manager.items=[listItem("RECRUITING")];await render(listView());const card=container.querySelector("article.farm-job-item");assert.ok(card.querySelector(":scope > .farm-job-card"));assert.ok(card.querySelector(":scope > .farm-job-list-actions > .farm-list-favorite"));
 await act(async()=>card.querySelector(".farm-list-favorite").click());assert.deepEqual(calls,[[101,false]]);await act(async()=>card.querySelector(".farm-job-card").click());assert.equal(calls[1].id,101);assert.equal(calls[1].serverPosting,true);});
test("조회 중·조회 실패·실제 0건을 서로 구분",async()=>{
 manager={...manager,pageLoading:true};await render(listView());assert.match(container.textContent,/불러오고 있어요/);assert.doesNotMatch(container.textContent,/찜한 일자리가 없어요/);
 manager={...manager,pageLoading:false,pageError:new Error("조회 실패 안내")};await render(listView());assert.match(container.querySelector("[role=alert]").textContent,/조회 실패 안내/);assert.doesNotMatch(container.textContent,/찜한 일자리가 없어요/);
 manager={...manager,pageError:null};await render(listView());assert.match(container.textContent,/찜한 일자리가 없어요/);await act(async()=>btn("일자리 둘러보기").click());assert.deepEqual(calls,["browse"]);
});
test("회원 확인 전에는 목록을 그리지 않음",async()=>{manager={...manager,ready:false,items:[listItem("ENDED")]};await render(listView());assert.doesNotMatch(container.textContent,/찜 공고|찜한 일자리가 없어요/);});
test("다음 페이지 버튼은 있을 때만, 불러오는 중에는 잠금",async()=>{manager={...manager,items:[listItem("ENDED")]};await render(listView());assert.equal(btn("다음 찜한"),undefined);let n=0;manager={...manager,hasMore:true,loadMore:()=>n++};await render(listView());await act(async()=>btn("다음 찜한").click());assert.equal(n,1);manager={...manager,loadingMore:true};await render(listView());assert.equal(btn("불러오는 중").disabled,true);});
for(const [name,change] of [["다른 요청 처리 중",{busy:true}],["상태 다시 조회 중",{statusLoading:true}],["상태 조회 실패",{statusError:new Error("x")}],["회원 확인 전",{ready:false}],["없는 공고",{states:{101:{...state,available:false,favorite:false,version:0}}}]])
 test("찜 버튼 잠금: "+name,async()=>{manager={...manager,...change};await render(favButton());const b=container.querySelector("button");assert.equal(b.disabled,true);await act(async()=>b.click());assert.deepEqual(calls,[]);});
test("회원 확인 전에는 찜 여부를 알리지 않음(aria-pressed 없음)",async()=>{manager={...manager,ready:false};await render(favButton({selected:true}));assert.equal(container.querySelector("button").hasAttribute("aria-pressed"),false);assert.doesNotMatch(container.textContent,/찜 해제/);});
test("상세 버튼도 같은 서버 상태·기존 클래스 사용",async()=>{await render(favButton({variant:"detail"}));const b=container.querySelector("button.farm-favorite-button");assert.equal(b.getAttribute("aria-pressed"),"true");await act(async()=>b.click());assert.deepEqual(calls,[[101,false]]);});
test("서버 공고가 아니면 기존 동작 유지",async()=>{await render(h(Button,{title:"시연",selected:true,onClick(){calls.push("legacy");}}));const b=container.querySelector("button");assert.equal(b.getAttribute("aria-label"),"시연 찜 해제");await act(async()=>b.click());assert.deepEqual(calls,["legacy"]);});
test("미확정 안내: 재확인은 같은 공고로 한 번, 처리 중에는 잠금",async()=>{const retried=[];manager={...manager,retry:async id=>{retried.push(id);return null;},entries:{101:{request:{jobPostingId:101,favorite:true},unresolved:true,phase:"uncertain",lastSuccess:null,error:new Error("처리됐을 수 있어요")}}};await render(h(Notice,{actions:manager,titles:{101:"사과 공고"}}));assert.match(container.textContent,/사과 공고 · 찜 등록/);await act(async()=>btn("같은 요청으로 찜 결과 확인").click());assert.deepEqual(retried,[101]);assert.equal(btn("최신 찜 상태 확인"),undefined);manager={...manager,busy:true};await render(h(Notice,{actions:manager}));assert.equal(btn("같은 요청으로 찜 결과 확인").disabled,true);});
test("확정 거절 안내: 이전 성공과 거절을 함께 보이고 재확인 버튼은 없음",async()=>{manager.entries={101:{request:{jobPostingId:101,favorite:false},unresolved:false,phase:"rejected",lastSuccess:state,error:new Error("거절")}};await render(h(Notice,{actions:manager}));assert.match(container.textContent,/이전에 확인한 결과: 찜 등록/);assert.ok(btn("최신 찜 상태 확인"));assert.equal(btn("같은 요청으로"),undefined);});
test("정상일 때 안내 영역 없음, 건수 실패는 안내로 구분",async()=>{await render(h(Notice,{actions:manager}));assert.equal(container.textContent,"");manager={...manager,countError:new Error("건수 실패")};await render(h(Notice,{actions:manager}));assert.match(container.querySelector("[role=alert]").textContent,/건수 실패/);});
test("회원 확인 대기는 오류·복구 버튼 없이 상태만 안내하고 이전 정보를 숨김",async()=>{manager={...manager,ready:false,countError:new Error("비밀")};await render(h(Notice,{actions:manager,titles:{101:"사과 공고"}}));assert.doesNotMatch(container.textContent,/비밀|사과 공고/);assert.match(container.querySelector('[role=status]').textContent,/찜 상태를 확인/);assert.equal(container.querySelector('[role=alert]'),null);assert.equal(btn("찜 로그인 상태 확인"),undefined);});
test("회원 확인 실패는 오류와 로그인 확인 버튼을 제공하고 이전 정보는 숨김",async()=>{let n=0;manager={...manager,ready:false,sessionChecking:false,sessionError:new Error("로그인 상태 확인 실패"),recheckSession:()=>n++,countError:new Error("비밀")};await render(h(Notice,{actions:manager,titles:{101:"사과 공고"}}));assert.doesNotMatch(container.textContent,/비밀|사과 공고/);assert.match(container.querySelector('[role=alert]').textContent,/로그인 상태 확인 실패/);await act(async()=>btn("찜 로그인 상태 확인").click());assert.equal(n,1);});
test("실패 뒤 세션 재확인 중에는 복구 버튼을 잠그고 중복 호출하지 않음",async()=>{let n=0;manager={...manager,ready:false,sessionChecking:true,sessionError:new Error("계정 확인 필요"),recheckSession:()=>n++};await render(h(Notice,{actions:manager}));assert.equal(btn("찜 로그인 상태 확인").getAttribute("aria-disabled"),"true");assert.equal(container.querySelector('[role=alert]'),null);assert.ok(container.querySelector('[role=status]'));await act(async()=>btn("찜 로그인 상태 확인").click());assert.equal(n,0);});
for(const [name,reply,expected] of [["성공",()=>state,"H3"],["실패",()=>null,"BUTTON"]])test("찜 해제 "+name+" 뒤 포커스 위치",async()=>{manager={...manager,items:[listItem("ENDED")],toggle:async()=>reply()};await render(listView());const b=container.querySelector(".farm-list-favorite");b.focus();await act(async()=>b.click());await act(async()=>{await flush(8);});assert.equal(document.activeElement.tagName,expected);});
test("해제 처리 중 사용자가 다른 곳으로 옮긴 포커스는 빼앗지 않음",async()=>{let done;manager={...manager,items:[listItem("ENDED")],toggle:()=>new Promise(r=>{done=r;})};await render(listView());const b=container.querySelector(".farm-list-favorite");b.focus();await act(async()=>b.click());const other=btn("찜 목록 새로 조회");other.focus();await act(async()=>{done(state);await flush(8);});assert.equal(document.activeElement,other);});

test("창 이탈 안내는 실제 확인 대기·오류와 구분하고 개인정보·복구 버튼을 숨김",async()=>{
 manager={...manager,ready:false,sessionAway:true,sessionChecking:false,countError:new Error("비밀")};
 await render(h(Notice,{actions:manager,titles:{101:"사과 공고"}}));
 assert.match(container.querySelector('[role=status]').textContent,/창으로 돌아오면 찜 상태를 자동 확인/);
 assert.doesNotMatch(container.textContent,/확인하고 있어요|비밀|사과 공고/);
 assert.equal(container.querySelector('[role=alert]'),null);assert.equal(btn("찜 로그인 상태 확인"),undefined);
});

for (const [label, state] of [["확인 대기", { sessionAway:false, sessionChecking:true }], ["창 이탈", { sessionAway:true, sessionChecking:false }]])
 test("[main 통합] MY 안내 숨김: " + label + "에는 대기 안내만 숨기고 실제 오류는 표시", async () => {
  manager={...manager,ready:false,...state,sessionError:null,countError:new Error("이전 계정의 건수 오류")};
  await render(h(Notice,{actions:manager,hideChecking:true,titles:{101:"개인 공고"}}));
  assert.equal(container.textContent,"");
  manager={...manager,sessionAway:false,sessionChecking:false,sessionError:new Error("현재 로그인 확인 실패")};
  await render(h(Notice,{actions:manager,hideChecking:true,titles:{101:"개인 공고"}}));
  assert.match(container.querySelector('[role=alert]').textContent,/현재 로그인 확인 실패/);
  assert.ok(btn("찜 로그인 상태 확인"));
  assert.doesNotMatch(container.textContent,/이전 계정의 건수 오류|개인 공고/);
 });
