import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {installDom,installFetch,json,empty,flush,click,byText,setInput,viteServer} from "./support.mjs";
import {ADMIN} from "./fixtures.mjs";
installDom();const {act,createElement:h}=await import("react");const {createRoot}=await import("react-dom/client");
const vite=await viteServer();after(()=>vite.close());const {default:App}=await vite.ssrLoadModule("/src/App.tsx");
const {koreaDate,monitorQuery}=await vite.ssrLoadModule('/src/api/activityMonitorApi.ts');
const date=koreaDate(),monitorUrl='/api/insurance/admin/activity-logs/monitor?'+monitorQuery({date,level:'ALL',service:'ALL',q:'',hour:null},null);
const capability=privateDetails=>({date,asOf:date+'T23:59:00+09:00',privateDetails,counts:{total:0,info:0,warn:0,error:0},buckets:Array.from({length:24},(_,hour)=>({hour,total:0,warn:0,error:0})),items:[],hasMore:false,nextCursor:null});
let fx,root,container;
const row={id:"CLAIM:2",scope:"CLAIM",sourceId:2,occurredAt:"2026-12-03T09:00:00+09:00",finishedAt:null,actorId:7,actorName:"심사 담당자",action:"REJECT",targetId:108,contractId:208,targetLabel:"접수 #108",fromStatus:"REVIEWING",toStatus:"REJECTED",reason:"취소 확인서 보완 필요",outcome:"SUCCESS"};
const base="/api/insurance/admin/activity-logs?scope=ALL&limit=20";
const cursor=Buffer.from("2026-12-03T00:00|0|2").toString("base64url");
beforeEach(()=>{fx=installFetch();fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN)).always('GET',monitorUrl,()=>json(200,capability(true))).always("GET",base,()=>json(200,{items:[row],hasMore:true,nextCursor:cursor}));});
afterEach(async()=>{if(root){await act(async()=>root.unmount());container.remove();root=null;}});
async function mount(hash='activity/audit'){history.replaceState(null,"","/#"+hash);container=document.createElement("div");document.body.append(container);root=createRoot(container);await act(async()=>{root.render(h(App));await flush();});}
async function press(text){await act(async()=>{click(byText(container,"button",text));await flush();});}
test("活動ログ 탭에서 서버 시각·담당자·대상·상태·사유를 표시하고 재조회",async()=>{
 await mount();
 assert.equal(container.querySelector('[aria-label="관리자 메뉴"] [aria-current=page]').textContent,'활동 로그');
 const table=container.querySelector(".activity-results");for(const value of ["심사 담당자","접수 #108","계약 #208","심사 중","반려","취소 확인서 보완 필요"])assert.ok(table.textContent.includes(value));
 const before=fx.calls.filter(c=>c.url===base).length;await press("로그 새로고침");assert.equal(fx.calls.filter(c=>c.url===base).length,before+1);
 assert.ok(fx.calls.every(c=>c.method==="GET"));
});
test("다음·이전은 서버 커서를 사용하고 조건 변경은 첫 페이지부터 조회",async()=>{
 fx.on("GET",base+"&cursor="+cursor,json(200,{items:[],hasMore:false,nextCursor:null}));await mount();await press("다음");assert.ok(container.textContent.includes("2페이지"));await press("이전");assert.ok(container.textContent.includes("1페이지"));
 fx.on("GET","/api/insurance/admin/activity-logs?scope=WEATHER&limit=20",json(200,{items:[],hasMore:false,nextCursor:null}));
 await act(async()=>{const select=container.querySelector('[name=scope]');select.value="WEATHER";select.dispatchEvent(new Event("change",{bubbles:true}));container.querySelector('form').requestSubmit();await flush();});
 assert.ok(container.textContent.includes("조회된 활동 로그가 없어요"));assert.ok(container.textContent.includes("1페이지"));
});
test("관리자 거부와 로그 403은 자료를 숨기고 서버 실패를 빈 로그로 표시하지 않음",async()=>{
 fx.on("GET",base,empty(403));await mount();assert.ok(container.querySelector(".admin-access-error"));assert.equal(container.querySelector(".activity-results"),null);
});
test("관리자가 아닌 세션에서는 활동 로그 API를 요청하지 않음",async()=>{
 fx.on("GET","/api/insurance/auth/me",json(200,{...ADMIN,role:"WORKER"}));await mount();assert.ok(container.querySelector(".admin-access-error"));assert.ok(!fx.calls.some(call=>call.url.includes("activity-logs")));
});
test("서버 500은 빈 로그 대신 오류와 재조회 버튼을 표시",async()=>{
 fx.on("GET",base,empty(500));await mount();assert.ok(container.querySelector('[role="alert"]'));assert.ok(byText(container,"button","다시 조회"));assert.ok(!container.textContent.includes("조회된 활동 로그가 없어요"));
});
const filtered="/api/insurance/admin/activity-logs?scope=WEATHER&limit=20&targetId=108&fromDate=2026-12-03";
const weatherRow={...row,id:"WEATHER:2",scope:"WEATHER",action:"WEATHER_RETRY",contractId:null,fromStatus:null,toStatus:"FAILED",reason:"WEATHER_API_UNAVAILABLE",outcome:"FAILED"};
async function applyFilters(){await act(async()=>{container.querySelector('[name=scope]').value="WEATHER";setInput(container.querySelector('[name=targetId]'),"108");setInput(container.querySelector('[name=fromDate]'),"2026-12-03");container.querySelector('form').requestSubmit();await flush();});}
function checkFilters(){assert.equal(container.querySelector('[name=scope]').value,"WEATHER");assert.equal(container.querySelector('[name=targetId]').value,"108");assert.equal(container.querySelector('[name=fromDate]').value,"2026-12-03");}
for(const code of [401,403])test(`접근 ${code} 복구 후 표시 조건과 요청 및 목록 일치`,async()=>{
 await mount();fx.on("GET",filtered,empty(code));await applyFilters();assert.ok(container.querySelector('.admin-access-error'));
 fx.on("GET",filtered,json(200,{items:[weatherRow],hasMore:false,nextCursor:null}));await press("접근 상태 다시 확인");checkFilters();assert.ok(container.querySelector('.activity-results').textContent.includes("WEATHER_API_UNAVAILABLE"));assert.equal(fx.calls.filter(c=>c.url.includes('activity-logs')).at(-1).url,filtered);
 await press("초기화");assert.equal(container.querySelector('[name=scope]').value,"ALL");assert.equal(container.querySelector('[name=fromDate]').value,"");assert.equal(fx.calls.filter(c=>c.url.includes('activity-logs')).at(-1).url,base);
});
test("다음 페이지 500 후 조건 유지하며 이전 페이지 복귀",async()=>{
 await mount();const next=Buffer.from("2026-12-03T00:00|1|2").toString("base64url");fx.always("GET",filtered,()=>json(200,{items:[weatherRow],hasMore:true,nextCursor:next}));await applyFilters();
 fx.on("GET",filtered+"&cursor="+next,empty(500));await press("다음");assert.ok(container.querySelector('[role=alert]'));checkFilters();await press("이전");checkFilters();assert.ok(container.textContent.includes("1페이지"));assert.ok(container.querySelector('.activity-results').textContent.includes("WEATHER_API_UNAVAILABLE"));assert.equal(fx.calls.filter(c=>c.url.includes('activity-logs')).at(-1).url,filtered);
});
test('실제 앱에서 일반 관리자는 모니터 링크로 담당자·기간별 감사 조회에 진입한다',async()=>{
 await mount('activity');const link=container.querySelector('a[href="#activity/audit"]');assert.ok(link);
 await act(async()=>{history.replaceState(null,'','/#activity/audit');window.dispatchEvent(new HashChangeEvent('hashchange'));await flush();});
 assert.ok(container.querySelector('.activity-results'));assert.match(container.textContent,/심사 담당자/);assert.match(container.textContent,/회원 #7/);
 const filtered=base+'&actorId=7&fromDate=2026-12-01&toDate=2026-12-03';fx.on('GET',filtered,json(200,{items:[row],hasMore:false,nextCursor:null}));
 await act(async()=>{setInput(container.querySelector('[name=actorId]'),'7');setInput(container.querySelector('[name=fromDate]'),'2026-12-01');setInput(container.querySelector('[name=toDate]'),'2026-12-03');container.querySelector('form').requestSubmit();await flush();});
 assert.equal(fx.calls.filter(c=>c.url===filtered).length,1);assert.match(container.querySelector('.activity-results').textContent,/심사 중.*반려/);
});
test('공개 관리자는 감사 링크가 없고 직접 앱 경로로 들어와도 감사 API를 호출하지 않는다',async()=>{
 fx.always('GET',monitorUrl,()=>json(200,capability(false)));await mount('activity');assert.equal(container.querySelector('a[href="#activity/audit"]'),null);
 await act(async()=>{history.replaceState(null,'','/#activity/audit');window.dispatchEvent(new HashChangeEvent('hashchange'));await flush();});
 assert.match(container.textContent,/일반 관리자만 조회/);assert.equal(container.querySelector('[name=actorId]'),null);assert.ok(!fx.calls.some(c=>c.url===base));
});
