import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,installFetch,json,viteServer} from "./farm-login-support.mjs";
const vite=await viteServer();after(()=>vite.close());
const api=await vite.ssrLoadModule("/src/domains/farm/api/farmFavoriteApi.ts");
const me="/api/farm/auth/me",csrf="/api/farm/auth/csrf",base="/api/farm/me/favorites";
const key="12345678-1234-4123-8123-123456789abc",at="2026-12-03T01:00:00.123456Z";
const state=(favorite=true,version=1)=>({jobPostingId:101,available:true,favorite,version,favoritedAt:version?at:null,updatedAt:version?at:null});
const request=(favorite=true,expectedVersion=0)=>({jobPostingId:101,favorite,expectedVersion,requestKey:key});

for(const method of ["PUT","DELETE"])for(const [name,reply] of [
 ["HTML",()=>new Response("<html>not found</html>",{status:404,headers:{"Content-Type":"text/html"}})],
 ["코드 없음",()=>json(404,{})],["정의되지 않은 코드",()=>json(404,{code:"ROUTE_NOT_FOUND"})]
])test(`[회귀 F-1] ${method} ${name} 404는 처리 결과 미확정`,async()=>{
 fx.on(method,base+"/101",reply());
 await assert.rejects(api.changeFavorite(WORKER.id,request(method==="PUT",method==="PUT"?0:1)),
  error=>error.status===404&&error.requestSent&&error.outcomeUnknown&&!error.sessionChanged);
});
let fx;
beforeEach(()=>{fx=installFetch();fx.always("GET",me,()=>json(200,WORKER)).always("GET",csrf,()=>json(200,CSRF));});
afterEach(()=>assert.deepEqual(fx.unexpected,[]));
test("PUT·DELETE는 같은 키·본문을 유지하고 새 CSRF·전후 세션 확인",async()=>{
 fx.on("PUT",base+"/101",json(200,state())).on("PUT",base+"/101",json(200,state())).on("DELETE",base+"/101",json(200,state(false,2)));
 assert.deepEqual({...await api.changeFavorite(WORKER.id,request())},state());
 await api.changeFavorite(WORKER.id,request());await api.changeFavorite(WORKER.id,request(false,1));
 const calls=fx.calls.filter(c=>["PUT","DELETE"].includes(c.method));
 assert.deepEqual(calls.map(c=>c.method),["PUT","PUT","DELETE"]);
 assert.equal(calls[0].init.body,calls[1].init.body);assert.equal(calls[0].init.body,'{"expectedVersion":0}');
 for(const call of calls){assert.equal(call.init.headers["Idempotency-Key"],key);assert.equal(call.init.headers["X-CSRF-TOKEN"],CSRF.token);assert.equal(call.init.cache,"no-store");assert.equal(call.init.credentials,"same-origin");assert.equal(call.init.redirect,"error");}
 assert.deepEqual(fx.calls.slice(0,5).map(c=>c.url),[me,csrf,me,base+"/101",me]);
});
test("전처리 CSRF 404는 미전송, PUT 503과 잘못된 성공은 미확정",async()=>{
 fx.on("GET",csrf,json(404,{}));
 await assert.rejects(api.changeFavorite(WORKER.id,request()),e=>!e.requestSent&&!e.outcomeUnknown&&e.status===404);
 fx.on("PUT",base+"/101",json(503,{})).on("PUT",base+"/101",json(200,{...state(),jobPostingId:102}));
 await assert.rejects(api.changeFavorite(WORKER.id,request()),e=>e.requestSent&&e.outcomeUnknown);
 await assert.rejects(api.changeFavorite(WORKER.id,request()),e=>e.requestSent&&e.outcomeUnknown);
});
test("버전 충돌은 명시적 거절, POST 후 다른 회원은 결과 숨김 대상",async()=>{
 fx.on("PUT",base+"/101",json(409,{code:"FAVORITE_VERSION_CONFLICT"}));
 await assert.rejects(api.changeFavorite(WORKER.id,request()),e=>!e.outcomeUnknown&&e.requestSent&&e.code==="FAVORITE_VERSION_CONFLICT");
 fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,json(200,{...WORKER,id:9}));fx.on("PUT",base+"/101",json(200,state()));
 await assert.rejects(api.changeFavorite(WORKER.id,request()),e=>e.outcomeUnknown&&e.sessionChanged);
});
test("HTTP 인증 거절은 저장 결과 미확정과 구분",async()=>{
 fx.on("DELETE",base+"/101",json(403,{}));
 await assert.rejects(api.changeFavorite(WORKER.id,request(false,1)),e=>e.sessionChanged&&!e.outcomeUnknown&&e.status===403);
});
test("건수 0과 실패 구분, 배치 상태는 요청한 ID 집합만 허용",async()=>{
 fx.on("GET",base+"/summary",json(200,{totalCount:0}));assert.equal(await api.getFavoriteCount(WORKER.id),0);
 fx.on("GET",base+"/status?postingIds=101",json(200,{items:[state()]}));assert.equal((await api.getFavoriteStates(WORKER.id,[101]))[0].favorite,true);
 fx.on("GET",base+"/status?postingIds=101",json(200,{items:[{...state(),jobPostingId:102}]}));
 await assert.rejects(api.getFavoriteStates(WORKER.id,[101]));
});
test("모집 종료 공고도 목록 응답에 남고 다음 페이지 커서를 읽음",async()=>{
 const posting={jobPostingId:101,title:"마감 공고",workLocation:"경기도 이천시",cropCode:"FC0101",cropName:"사과",workTypeCode:null,workTypeName:null,workGroupId:"OPEN_FIELD_HARVEST",headcount:3,dailyWage:120000,latitude:null,longitude:null,recruitmentStatus:"ENDED",workDates:["2026-12-01"],recruitingWorkDates:[]};
 fx.on("GET",base+"?limit=20",json(200,{items:[{state:state(),posting}],hasMore:true,nextCursor:"next"}));
 const page=await api.getFavoritePage(WORKER.id,null);assert.equal(page.items[0].posting.recruitmentStatus,"ENDED");assert.equal(page.nextCursor,"next");
 assert.equal(fx.calls.filter(c=>c.method!=="GET").length,0);
});

// ── 2026-12-03 단위 검증 보완(검증자). 위 기존 검사와 기대값은 바꾸지 않았다. ──
const putUrl=base+"/101",writes=()=>fx.calls.filter(c=>["PUT","DELETE"].includes(c.method));
const fails=(check,message)=>assert.rejects(api.changeFavorite(WORKER.id,request()),e=>{check(e);return true;},message);
for(const [name,reply] of [["통신 오류",new TypeError("network")],["500",json(500,{})],["502 HTML",new Response("<html>",{status:502,headers:{"Content-Type":"text/html"}})],["504",json(504,{})],
 ["429",json(429,{})],["408",json(408,{})],["200 HTML",new Response("<html>",{status:200,headers:{"Content-Type":"text/html"}})],["200 빈 본문",new Response("",{status:200,headers:{"Content-Type":"application/json"}})],["204",new Response(null,{status:204})],
 ["201",json(201,state())],["409 코드 없음",json(409,{})],["409 IDEMPOTENCY_KEY_CONFLICT",json(409,{code:"IDEMPOTENCY_KEY_CONFLICT"})]])
 test("전송 뒤 "+name+" → 결과 미확정",async()=>{fx.on("PUT",putUrl,reply);await fails(e=>{assert.equal(e.requestSent,true);assert.equal(e.outcomeUnknown,true);assert.equal(e.sessionChanged,false);});assert.equal(writes().length,1);});
for(const [name,body] of [["다른 공고",{...state(),jobPostingId:102}],["반대 상태",state(false,1)],["사용 불가 공고",{...state(),available:false}],["기대보다 2 큰 버전",state(true,2)],["기대보다 낮은 버전",{...state(),version:-1}],
 ["문자 버전",{...state(),version:"1"}],["시각 없음",{...state(),favoritedAt:null}],["잘못된 날짜",{...state(),favoritedAt:"2026-02-30T01:00:00Z"}],["시간대 없는 시각",{...state(),updatedAt:"2026-12-03T01:00:00"}],["배열",[state()]],["null",null]])
 test("200 잘못된 성공 응답("+name+") → 결과 미확정",async()=>{fx.on("PUT",putUrl,json(200,body));await fails(e=>{assert.equal(e.requestSent,true);assert.equal(e.outcomeUnknown,true);});});
for(const status of [400,404,415])test("전송 뒤 명시적 "+status+" 거절은 미확정 아님",async()=>{fx.on("PUT",putUrl,json(status,{code:status===404?"JOB_POSTING_NOT_FOUND":"X"}));await fails(e=>{assert.equal(e.requestSent,true);assert.equal(e.outcomeUnknown,false);assert.equal(e.status,status);});});
for(const status of [401,403])test("쓰기 "+status+" → 인증 거절(미확정 아님, 자동 재전송 없음)",async()=>{fx.on("PUT",putUrl,json(status,{}));await fails(e=>{assert.equal(e.sessionChanged,true);assert.equal(e.outcomeUnknown,false);assert.equal(e.requestSent,true);});assert.equal(writes().length,1);});
for(const [name,reply] of [["통신 오류",new TypeError("x")],["500",json(500,{})]])
 test("성공 응답 뒤 세션 확인 "+name+" → 미확정",async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,reply).on("PUT",putUrl,json(200,state()));await fails(e=>{assert.equal(e.requestSent,true);assert.equal(e.outcomeUnknown,true);});});
for(const [name,reply] of [["401",json(401,{})],["403",json(403,{})],["역할 변경",json(200,{...WORKER,role:"EMPLOYER",nationalityType:null})],["다른 회원",json(200,{...WORKER,id:9})]])
 test("성공 응답 뒤 세션 확인 "+name+" → 미확정이면서 세션 변경",async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,reply).on("PUT",putUrl,json(200,state()));await fails(e=>{assert.equal(e.outcomeUnknown,true);assert.equal(e.sessionChanged,true);});});
test("버전 충돌 뒤 세션 확인 실패는 확정 거절로 보지 않음",async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,json(401,{})).on("PUT",putUrl,json(409,{code:"FAVORITE_VERSION_CONFLICT"}));await fails(e=>{assert.equal(e.outcomeUnknown,true);assert.equal(e.sessionChanged,true);});});
for(const [name,index] of [["첫 확인",0],["CSRF 뒤 확인",1]])for(const [kind,reply] of [["다른 회원",()=>json(200,{...WORKER,id:9})],["고용주",()=>json(200,{...WORKER,role:"EMPLOYER",nationalityType:null})],["401",()=>json(401,{})],["403",()=>json(403,{})]])
 test("전송 전 "+name+" "+kind+" → 쓰기 없음·미전송·세션 변경",async()=>{for(let i=0;i<index;i++)fx.on("GET",me,json(200,WORKER));fx.on("GET",me,reply());await fails(e=>{assert.equal(e.requestSent,false);assert.equal(e.outcomeUnknown,false);assert.equal(e.sessionChanged,true);});assert.equal(writes().length,0);});
for(const header of ["X-OTHER","Authorization","Idempotency-Key"])test("CSRF 헤더 이름 "+header+" → 쓰기 없음",async()=>{fx.on("GET",csrf,json(200,{...CSRF,headerName:header}));await fails(e=>{assert.equal(e.requestSent,false);assert.equal(e.outcomeUnknown,false);});assert.equal(writes().length,0);});
test("재확인은 메서드·공고·버전·키·본문을 유지하고 CSRF만 새 값",async()=>{
 const r=request(false,3);fx.on("GET",csrf,json(200,{...CSRF,token:"t1"})).on("GET",csrf,json(200,{...CSRF,token:"t2"})).on("DELETE",putUrl,json(503,{})).on("DELETE",putUrl,json(200,state(false,4)));
 await assert.rejects(api.changeFavorite(WORKER.id,r));await api.changeFavorite(WORKER.id,r);
 const [a,b]=writes();assert.deepEqual([a.method,a.url,a.init.body,a.init.headers["Idempotency-Key"]],[b.method,b.url,b.init.body,b.init.headers["Idempotency-Key"]]);
 assert.deepEqual([a.init.headers["X-CSRF-TOKEN"],b.init.headers["X-CSRF-TOKEN"]],["t1","t2"]);
});
test("요청 객체는 변경 불가이며 새 선택마다 다른 UUID v4",()=>{const a=api.favoriteRequest(state(),false),b=api.favoriteRequest(state(),false);assert.ok(Object.isFrozen(a));assert.notEqual(a.requestKey,b.requestKey);assert.match(a.requestKey,/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);assert.equal(a.expectedVersion,1);assert.throws(()=>api.favoriteRequest({...state(),available:false},false));});
for(const bad of [{...request(),requestKey:"x"},{...request(),expectedVersion:-1},{...request(),jobPostingId:0},{...request(),favorite:1}])test("잘못된 요청 "+JSON.stringify(bad)+"은 네트워크 전에 거절",async()=>{await assert.rejects(api.changeFavorite(WORKER.id,bad));assert.equal(fx.calls.length,0);});
test("전송 전 중단 → 쓰기 없음, 전송 뒤 중단 → 미확정",async()=>{
 const c=new AbortController();c.abort();await assert.rejects(api.changeFavorite(WORKER.id,request(),c.signal),e=>!e.requestSent&&!e.outcomeUnknown);assert.equal(writes().length,0);
 const d=new AbortController();fx.on("PUT",putUrl,()=>{d.abort();return json(200,state());});let sent=0;
 await assert.rejects(api.changeFavorite(WORKER.id,request(),d.signal,()=>sent++),e=>e.requestSent&&e.outcomeUnknown);assert.equal(sent,1);
});
test("CSRF·요청 키는 URL에 없고 저장소를 쓰지 않음",async()=>{fx.on("PUT",putUrl,json(200,state()));await api.changeFavorite(WORKER.id,request());for(const c of fx.calls){assert.ok(!c.url.includes(key));assert.ok(!c.url.includes(CSRF.token));}assert.ok(!writes()[0].init.body.includes(key));});
for(const body of [{},{totalCount:-1},{totalCount:"0"},{totalCount:1.5},null,[]])test("건수 응답 "+JSON.stringify(body)+"은 0건으로 바꾸지 않고 오류",async()=>{fx.on("GET",base+"/summary",json(200,body));await assert.rejects(api.getFavoriteCount(WORKER.id));});
for(const status of [401,403])test("조회 "+status+" → 세션 변경, 미확정 아님",async()=>{fx.on("GET",base+"/summary",json(status,{}));await assert.rejects(api.getFavoriteCount(WORKER.id),e=>e.sessionChanged&&!e.outcomeUnknown&&!e.requestSent);});
test("조회 응답 뒤 다른 회원이면 값을 반환하지 않음",async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,{...WORKER,id:9})).on("GET",base+"/summary",json(200,{totalCount:3}));await assert.rejects(api.getFavoriteCount(WORKER.id),e=>e.sessionChanged);});
test("상태 조회: 중복 ID 정리, 누락·중복·형식 오류 거절, 100개 제한",async()=>{
 const url=base+"/status?postingIds=101,102";const two=[state(),{...state(false,0),jobPostingId:102}];
 fx.on("GET",url,json(200,{items:two}));assert.equal((await api.getFavoriteStates(WORKER.id,[101,102,101])).length,2);
 for(const items of [[two[0]],[two[0],two[0]],[...two,{...two[0],jobPostingId:103}],[two[0],{...two[1],favoritedAt:at}]]){fx.on("GET",url,json(200,{items}));await assert.rejects(api.getFavoriteStates(WORKER.id,[101,102]));}
 const n=fx.calls.length;for(const ids of [[],[0],[1.5],Array.from({length:101},(_,i)=>i+1)])await assert.rejects(api.getFavoriteStates(WORKER.id,ids));assert.equal(fx.calls.length,n);
});
const listPosting=(extra={})=>({jobPostingId:101,title:"공고",workLocation:"이천",cropCode:"C",cropName:null,workTypeCode:null,workTypeName:null,workGroupId:null,headcount:3,dailyWage:1,latitude:null,longitude:null,recruitmentStatus:"ENDED",workDates:["2026-12-10"],recruitingWorkDates:[],...extra});
for(const [name,body] of [["items 없음",{hasMore:false,nextCursor:null}],["hasMore인데 커서 없음",{items:[{state:state(),posting:listPosting()}],hasMore:true,nextCursor:null}],["빈 목록인데 다음 있음",{items:[],hasMore:true,nextCursor:"n"}],["커서가 있는데 마지막",{items:[],hasMore:false,nextCursor:"n"}],
 ["해제 상태 항목",{items:[{state:state(false,2),posting:listPosting()}],hasMore:false,nextCursor:null}],["공고 번호 불일치",{items:[{state:state(),posting:listPosting({jobPostingId:102})}],hasMore:false,nextCursor:null}],["중복 공고",{items:[1,2].map(()=>({state:state(),posting:listPosting()})),hasMore:false,nextCursor:null}],
 ["모르는 모집 상태",{items:[{state:state(),posting:listPosting({recruitmentStatus:"CLOSED"})}],hasMore:false,nextCursor:null}],["전체에 없는 모집일",{items:[{state:state(),posting:listPosting({recruitingWorkDates:["2026-12-11"]})}],hasMore:false,nextCursor:null}],["좌표 한쪽",{items:[{state:state(),posting:listPosting({latitude:37})}],hasMore:false,nextCursor:null}]])
 test("목록 응답 오류("+name+")는 0건이 아닌 오류",async()=>{fx.on("GET",base+"?limit=20",json(200,body));await assert.rejects(api.getFavoritePage(WORKER.id,null));});
test("다음 커서는 인코딩해 전달, 같은 커서 반복 응답은 오류",async()=>{
 const url=base+"?limit=20&cursor=a%2Bb";fx.on("GET",url,json(200,{items:[],hasMore:false,nextCursor:null}));assert.deepEqual((await api.getFavoritePage(WORKER.id,"a+b")).items,[]);
 fx.on("GET",url,json(200,{items:[{state:state(),posting:listPosting()}],hasMore:true,nextCursor:"a+b"}));await assert.rejects(api.getFavoritePage(WORKER.id,"a+b"));
});

// F-1 재검증 보강(검증자 작성, 2026-12-03). 기존 검사는 그대로 두고 뒤에만 더했다.
for(const [name,reply] of [["빈 본문 404",()=>new Response("",{status:404,headers:{"Content-Type":"application/json"}})],["깨진 JSON 404",()=>new Response("{",{status:404,headers:{"Content-Type":"application/json"}})],["HTML 안의 코드 문구",()=>new Response('{"code":"JOB_POSTING_NOT_FOUND"}',{status:404,headers:{"Content-Type":"text/html"}})],["코드가 문자가 아님",()=>json(404,{code:404})],["소문자 코드",()=>json(404,{code:"job_posting_not_found"})],["배열",()=>json(404,["JOB_POSTING_NOT_FOUND"])]])
 for(const favorite of [true,false])test("[F-1 보강] "+(favorite?"PUT ":"DELETE ")+name+" → 미확정",async()=>{fx.on(favorite?"PUT":"DELETE",putUrl,reply());await assert.rejects(api.changeFavorite(WORKER.id,request(favorite,favorite?0:1)),e=>e.requestSent&&e.outcomeUnknown&&!e.sessionChanged&&e.status===404);assert.equal(writes().length,1);});
test("[F-1 보강] DELETE JOB_POSTING_NOT_FOUND는 확정 거절",async()=>{fx.on("DELETE",putUrl,json(404,{code:"JOB_POSTING_NOT_FOUND"}));await assert.rejects(api.changeFavorite(WORKER.id,request(false,1)),e=>e.requestSent&&!e.outcomeUnknown);});
test("[F-1 보강] JOB_POSTING_NOT_FOUND 뒤 세션 확인 실패면 확정 거절로 보지 않음",async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,json(401,{})).on("PUT",putUrl,json(404,{code:"JOB_POSTING_NOT_FOUND"}));await fails(e=>{assert.equal(e.outcomeUnknown,true);assert.equal(e.sessionChanged,true);});});
test("[F-1 보강] 전처리(CSRF·/me)의 404는 코드가 있어도 미전송",async()=>{for(const u of [csrf,me]){fx.on("GET",u,json(404,{code:"JOB_POSTING_NOT_FOUND"}));await fails(e=>{assert.equal(e.requestSent,false);assert.equal(e.outcomeUnknown,false);});}assert.equal(writes().length,0);});
