// 모의 HTTP만 사용하는 단위 테스트. 실제 서버·DB는 사용하지 않는다.
import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,installFetch,json,viteServer} from "./farm-login-support.mjs";
const vite=await viteServer();after(()=>vite.close());
const api=await vite.ssrLoadModule("/src/domains/farm/api/farmApplicationWithdrawalApi.ts");
const r={applicationId:301,jobPostingId:101,workScheduleId:201,applicationRound:1};
const receipt={...r,status:"WITHDRAWN",withdrawnAt:"2026-12-03T01:02:03.123456Z"};
const url="/api/farm/me/applications/301/withdrawal",me="/api/farm/auth/me",csrf="/api/farm/auth/csrf";
let fx;
beforeEach(()=>{fx=installFetch();fx.always("GET",me,()=>json(200,WORKER)).always("GET",csrf,()=>json(200,CSRF));});
afterEach(()=>assert.deepEqual(fx.unexpected,[]));
test("본문 없는 POST와 CSRF, 전후 본인 확인, 동일 응답 재확인",async()=>{
 fx.always("POST",url,()=>json(200,receipt));
 const first=await api.withdrawFarmApplication(WORKER.id,r),second=await api.withdrawFarmApplication(WORKER.id,r);
 assert.deepEqual({...first},receipt);assert.deepEqual(first,second);
 assert.deepEqual(fx.calls.slice(0,5).map(c=>[c.method,c.url]),[["GET",me],["GET",csrf],["GET",me],["POST",url],["GET",me]]);
 const post=fx.calls.find(c=>c.method==="POST");
 assert.equal(post.init.body,undefined);assert.equal(post.init.headers["X-CSRF-TOKEN"],CSRF.token);
 assert.equal(post.init.credentials,"same-origin");assert.equal(post.init.cache,"no-store");assert.equal(post.init.redirect,"error");
});
test("CSRF 전처리 실패는 POST 전송 없음",async()=>{
 fx.on("GET",csrf,json(500,{}));
 await assert.rejects(api.withdrawFarmApplication(WORKER.id,r),e=>!e.requestSent&&!e.outcomeUnknown);
 assert.equal(fx.calls.filter(c=>c.method==="POST").length,0);
});
test("POST 503과 잘못된 성공 응답은 미확정",async()=>{
 fx.on("POST",url,json(503,{})).on("POST",url,json(200,{...receipt,applicationRound:2}));
 await assert.rejects(api.withdrawFarmApplication(WORKER.id,r),e=>e.requestSent&&e.outcomeUnknown);
 await assert.rejects(api.withdrawFarmApplication(WORKER.id,r),e=>e.requestSent&&e.outcomeUnknown);
});
test("선정 경합 409는 최신 상태를 확인할 수 있는 명시적 거절",async()=>{
 fx.on("POST",url,json(409,{code:"APPLICATION_ALREADY_SELECTED"}));
 await assert.rejects(api.withdrawFarmApplication(WORKER.id,r),e=>e.status===409&&!e.outcomeUnknown&&e.code==="APPLICATION_ALREADY_SELECTED");
});
test("POST 인증 거절 및 후속 다른 회원은 이전 결과를 노출하지 않음",async()=>{
 fx.on("POST",url,json(401,{}));
 await assert.rejects(api.withdrawFarmApplication(WORKER.id,r),e=>e.status===401&&e.sessionChanged&&!e.outcomeUnknown);
 fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,json(200,{...WORKER,id:WORKER.id+1}));
 fx.on("POST",url,json(200,receipt));
 await assert.rejects(api.withdrawFarmApplication(WORKER.id,r),e=>e.sessionChanged&&e.outcomeUnknown);
});
test("GET 준비는 서버 허용 상태와 실제 보관 영수증을 읽고 POST하지 않음",async()=>{
 const body={...r,title:"가상 공고",workDate:"2026-12-10",plannedStartAt:"2026-12-10T09:00:00",plannedEndAt:"2026-12-10T17:00:00",timeZone:"GMT+9",canWithdraw:false,unavailableReason:"ALREADY_WITHDRAWN",asOf:"2026-12-03T01:02:03Z",receipt};
 fx.on("GET",url,json(200,body));
 const result=await api.getWithdrawalPreview(WORKER.id,r);
 assert.deepEqual({...result.receipt},receipt);
 assert.equal(fx.calls.filter(c=>c.method==="POST").length,0);
});

// 아래는 검증자 보강(2026-12-03).
const body={...r,title:"가상 공고",workDate:"2026-12-10",plannedStartAt:"2026-12-10T09:00:00",plannedEndAt:"2026-12-10T17:00:00",timeZone:"GMT+9",canWithdraw:true,unavailableReason:null,asOf:"2026-12-03T01:02:03Z",receipt:null};
const posts=()=>fx.calls.filter(c=>c.method==="POST");
const failWith=async(p)=>{let e;await assert.rejects(p,x=>{e=x;return x instanceof api.FarmWithdrawalError;});return e;};
const write=()=>api.withdrawFarmApplication(WORKER.id,r);
for(const [k,bad]of[["applicationId",[302,"301",null]],["jobPostingId",[1]],["workScheduleId",[1]],["applicationRound",[2,0]],["status",["NOT_SELECTED",null]],["withdrawnAt",[null,"","2026-12-03","2026-12-03T01:02:03","2026-02-30T01:02:03Z","2026-12-03T25:02:03Z","2026-12-03T01:02:03.1234567Z",1]]])for(const v of bad)
 test(`잘못된 성공 응답 ${k}=${v} → 미확정`,async()=>{fx.on("POST",url,json(200,{...receipt,[k]:v}));const e=await failWith(write());assert.ok(e.requestSent&&e.outcomeUnknown);});
for(const [l,v]of[["null",()=>json(200,null)],["배열",()=>json(200,[])],["HTML",()=>new Response("<p>",{status:200,headers:{"Content-Type":"text/html"}})],["깨진 JSON",()=>new Response("{",{status:200,headers:{"Content-Type":"application/json"}})],["201",()=>json(201,receipt)],["204",()=>new Response(null,{status:204})],["통신 실패",()=>new TypeError("x")]])
 test("POST "+l+" → 미확정, 자동 재전송 없음",async()=>{fx.on("POST",url,v());const e=await failWith(write());assert.ok(e.requestSent&&e.outcomeUnknown);assert.equal(posts().length,1);});
for(const st of[408,429,500,502,503,504])test("POST "+st+" → 미확정",async()=>{fx.on("POST",url,json(st,{code:"APPLICATION_NOT_PENDING"}));assert.ok((await failWith(write())).outcomeUnknown);});
for(const c of["APPLICATION_CONFLICT","UNKNOWN",null,1])test("알 수 없는 409("+c+") → 미확정",async()=>{fx.on("POST",url,json(409,{code:c}));assert.ok((await failWith(write())).outcomeUnknown);});
for(const c of["APPLICATION_ALREADY_SELECTED","APPLICATION_NOT_CURRENT","APPLICATION_NOT_PENDING","SCHEDULE_REMOVED","SCHEDULE_STARTED","WORK_TERMS_UNAVAILABLE"])test("정의된 409("+c+") → 거절, 서버 문구 노출 없음",async()=>{fx.on("POST",url,json(409,{code:c,message:"SERVER-RAW"}));const e=await failWith(write());assert.ok(!e.outcomeUnknown&&e.requestSent);assert.equal(e.code,c);assert.doesNotMatch(e.message,/SERVER-RAW/);});
for(const st of[400,404,415])test("POST "+st+" → 거절",async()=>{fx.on("POST",url,json(st,{}));assert.equal((await failWith(write())).outcomeUnknown,false);});
for(const [l,u]of[["로그인 확인",me],["보안 토큰",csrf]])for(const st of[404,409,500])test(`전송 전 ${l} ${st} → POST 없음`,async()=>{fx.on("GET",u,json(st,{code:"APPLICATION_NOT_PENDING"}));const e=await failWith(write());assert.equal(posts().length,0);assert.ok(!e.requestSent&&!e.outcomeUnknown);});
for(const [l,m]of[["다른 회원",{...WORKER,id:9}],["같은 ID 고용주",{...WORKER,role:"EMPLOYER"}]]){
 test("보안 토큰 사이에 "+l+"로 바뀜 → POST 없음",async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,m));const e=await failWith(write());assert.equal(posts().length,0);assert.ok(e.sessionChanged);});
 test("조회 뒤 "+l+"로 바뀜 → 결과를 주지 않음",async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,m)).on("GET",url,json(200,body));assert.ok((await failWith(api.getWithdrawalPreview(WORKER.id,r))).sessionChanged);});
}
test("성공 뒤 로그인 확인 일시 실패 → 성공으로 확정하지 않고 미확정",async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,json(503,{})).on("POST",url,json(200,receipt));const e=await failWith(write());assert.ok(e.outcomeUnknown&&!e.sessionChanged);});
for(const bad of[{applicationId:0},{jobPostingId:-1},{workScheduleId:1.5},{applicationRound:"1"},{applicationId:2**53}])test("잘못된 대상 "+JSON.stringify(bad)+" → 요청 없음",async()=>{await failWith(api.withdrawFarmApplication(WORKER.id,{...r,...bad}));assert.equal(fx.calls.length,0);});
test("시작 전에 중단된 신호 → POST 없음",async()=>{const c=new AbortController();c.abort();await failWith(api.withdrawFarmApplication(WORKER.id,r,c.signal));assert.equal(posts().length,0);});
for(const bad of[{canWithdraw:true,unavailableReason:"X"},{canWithdraw:false,unavailableReason:null},{canWithdraw:true,receipt},{applicationId:302},{applicationRound:2},{workDate:"2026-02-30"},{asOf:"x"},{canWithdraw:"true"},{receipt:{...receipt,applicationId:302}}])test("잘못된 준비 응답 "+JSON.stringify(bad).slice(0,60)+" → 오류, 미확정 아님",async()=>{fx.on("GET",url,json(200,{...body,...bad}));const e=await failWith(api.getWithdrawalPreview(WORKER.id,r));assert.equal(e.requestSent,false);});
test("GET 준비는 보안 토큰을 요청하지 않음",async()=>{fx.on("GET",url,json(200,body));assert.ok((await api.getWithdrawalPreview(WORKER.id,r)).canWithdraw);assert.ok(!fx.calls.some(c=>c.url===csrf));});
// 기존 공고는 시간대가 null일 수 있고 서버는 WORK_TERMS_UNAVAILABLE을 보낸다. 화면은 그 이유를 안내할 수 있어야 한다.
for(const x of[{timeZone:null}])test("[회귀 W-2] 기존 기록에 "+Object.keys(x)[0]+"가 없음 → 서버의 취소 불가 이유를 전달",async()=>{fx.on("GET",url,json(200,{...body,...x,canWithdraw:false,unavailableReason:"WORK_TERMS_UNAVAILABLE"}));let v;try{v=await api.getWithdrawalPreview(WORKER.id,r);}catch(e){assert.fail("응답을 읽지 못함: "+e.message);}assert.equal(v.unavailableReason,"WORK_TERMS_UNAVAILABLE");});

// W-1~W-5 재검증 보강(검증자 작성, 2026-12-03).
for(const c of["WORK_TERMS_UNAVAILABLE","APPLICATION_ALREADY_SELECTED","APPLICATION_NOT_CURRENT","APPLICATION_NOT_PENDING","SCHEDULE_REMOVED","SCHEDULE_STARTED"])test("[W-2 보강] timeZone null + 취소 불가 "+c+" → 이유 그대로 전달",async()=>{fx.on("GET",url,json(200,{...body,timeZone:null,canWithdraw:false,unavailableReason:c}));const v=await api.getWithdrawalPreview(WORKER.id,r);assert.equal(v.unavailableReason,c);assert.equal(v.canWithdraw,false);assert.equal(v.timeZone,null);assert.ok(api.withdrawalReasons[c]);});
test("[W-2 보강] timeZone null + 이미 취소한 기록 → 영수증 전달",async()=>{fx.on("GET",url,json(200,{...body,timeZone:null,canWithdraw:false,unavailableReason:"ALREADY_WITHDRAWN",receipt}));assert.equal((await api.getWithdrawalPreview(WORKER.id,r)).receipt.withdrawnAt,receipt.withdrawnAt);});
test("[W-2 보강] timeZone null + 취소 가능 → 거절",async()=>{fx.on("GET",url,json(200,{...body,timeZone:null}));await failWith(api.getWithdrawalPreview(WORKER.id,r));});
for(const z of[undefined,1,false,{},[]])for(const can of[true,false])test("[W-2 보강] timeZone "+JSON.stringify(z)+" · 취소 가능 "+can+" → 거절",async()=>{const b={...body,timeZone:z,...(can?{}:{canWithdraw:false,unavailableReason:"WORK_TERMS_UNAVAILABLE"})};fx.on("GET",url,json(200,b));await failWith(api.getWithdrawalPreview(WORKER.id,r));});
