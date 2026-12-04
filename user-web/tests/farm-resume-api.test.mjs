import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {CSRF,WORKER,installFetch,json,viteServer} from "./farm-login-support.mjs";
const vite=await viteServer();after(()=>vite.close());const api=await vite.ssrLoadModule("/src/domains/farm/api/farmResumeApi.ts");
const me="/api/farm/auth/me",csrf="/api/farm/auth/csrf",url="/api/farm/me/resume";
const fields={summary:"",experience:"",vehicleOwnership:null},empty={...fields,registered:false,version:0,updatedAt:null};
const saved={...fields,registered:true,version:1,updatedAt:"2026-12-03T00:00:00.123456Z"},input={...fields,expectedVersion:0};let fx;
beforeEach(()=>{fx=installFetch();fx.always("GET",me,()=>json(200,WORKER)).always("GET",csrf,()=>json(200,CSRF));});afterEach(()=>assert.deepEqual(fx.unexpected,[]));
test("본인 조회와 빈 내용·차량 미입력 저장, CSRF·전후 세션",async()=>{
 fx.on("GET",url,json(200,empty));assert.deepEqual(await api.getResume(WORKER.id),empty);fx.on("PUT",url,json(200,saved));assert.deepEqual(await api.putResume(WORKER.id,input),saved);
 const c=fx.calls.find(c=>c.method==="PUT");assert.deepEqual(JSON.parse(c.init.body),input);assert.equal(c.init.headers["X-CSRF-TOKEN"],CSRF.token);assert.equal(c.init.credentials,"same-origin");assert.equal(c.init.cache,"no-store");
});
test("409는 명시적 거절, 503·잘못된 200은 미확정",async()=>{
 fx.on("PUT",url,json(409,{code:"RESUME_VERSION_CONFLICT"}));await assert.rejects(api.putResume(WORKER.id,input),e=>e.status===409&&e.definiteRejection&&!e.outcomeUnknown);
 for(const reply of [json(503,{}),json(200,{...saved,summary:"다른 내용"})]){fx.on("PUT",url,reply);await assert.rejects(api.putResume(WORKER.id,input),e=>e.outcomeUnknown&&e.requestSent);}
});
test("전처리 실패는 미전송, 저장 응답 뒤 계정 변경은 숨김",async()=>{
 fx.on("GET",csrf,json(500,{}));await assert.rejects(api.putResume(WORKER.id,input),e=>!e.requestSent&&!e.outcomeUnknown);
 fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,json(200,{...WORKER,id:WORKER.id+1})).on("PUT",url,json(200,saved));
 await assert.rejects(api.putResume(WORKER.id,input),e=>e.sessionChanged&&e.outcomeUnknown);
});
test("입력 길이·차량 값·응답 버전 검증",async()=>{
 assert.throws(()=>api.putResume(WORKER.id,{...input,summary:"a".repeat(801)}));assert.throws(()=>api.parseResume({...empty,vehicleOwnership:"UNKNOWN"}));assert.throws(()=>api.parseResume({...saved,version:0}));
});

// 단위 검증 보완(검증자 작성, 2026-12-03). 위 검사와 기대값은 바꾸지 않았다.
const order=()=>fx.calls.map(c=>c.method+" "+c.url.replace("/api/farm/","")),fails=async p=>{try{await p;}catch(e){return e;}assert.fail("거절돼야 함");};
const other=()=>json(200,{...WORKER,id:WORKER.id+1}),htmlRes=s=>new Response("<html>",{status:s,headers:{"Content-Type":"text/html"}});
test("조회·저장 호출 순서, 조회는 CSRF 없음",async()=>{fx.on("GET",url,json(200,empty));await api.getResume(WORKER.id);assert.deepEqual(order(),["GET auth/me","GET me/resume","GET auth/me"]);fx.calls.length=0;fx.on("PUT",url,json(200,saved));await api.putResume(WORKER.id,input);assert.deepEqual(order(),["GET auth/me","GET auth/csrf","GET auth/me","PUT me/resume","GET auth/me"]);});
test("쓰기 본문은 허용한 네 값만, 줄바꿈·공백 그대로",async()=>{const t={summary:" 첫\r\n줄 ",experience:"😀",vehicleOwnership:"OWNED",expectedVersion:3};fx.on("PUT",url,json(200,{...saved,summary:t.summary,experience:t.experience,vehicleOwnership:"OWNED",version:4}));await api.putResume(WORKER.id,{...t,memberId:9,id:9,registered:true});assert.deepEqual(JSON.parse(fx.calls.find(c=>c.method==="PUT").init.body),t);});
test("800 UTF-16 단위까지 허용, 초과는 요청 없음",async()=>{const text="😀".repeat(400);fx.on("PUT",url,json(200,{...saved,summary:text}));await api.putResume(WORKER.id,{...input,summary:text});fx.calls.length=0;assert.throws(()=>api.putResume(WORKER.id,{...input,experience:text+"a"}));for(const v of [-1,1.5,"0",null])assert.throws(()=>api.putResume(WORKER.id,{...input,expectedVersion:v}));assert.equal(fx.calls.length,0);});
for(const [n,set] of [["첫 /me 500",()=>fx.on("GET",me,json(500,{}))],["CSRF 500",()=>fx.on("GET",csrf,json(500,{}))],["CSRF 빈 토큰",()=>fx.on("GET",csrf,json(200,{...CSRF,token:""}))],["둘째 /me 500",()=>fx.on("GET",me,json(200,WORKER)).on("GET",me,json(500,{}))],["둘째 /me 다른 회원",()=>fx.on("GET",me,json(200,WORKER)).on("GET",me,other())]])test("전처리 실패("+n+") → 미전송·PUT 없음",async()=>{set();const e=await fails(api.putResume(WORKER.id,input));assert.equal(e.requestSent,false);assert.equal(e.outcomeUnknown,false);assert.equal(e.definiteRejection,false);assert.ok(!fx.calls.some(c=>c.method==="PUT"));});
for(const [n,reply] of [["500",()=>json(500,{})],["통신 실패",()=>new TypeError("net")],["HTML 200",()=>htmlRes(200)],["미등록 200",()=>json(200,empty)],["버전 +2",()=>json(200,{...saved,version:2})],["시각 null",()=>json(200,{...saved,updatedAt:null})],["코드 없는 400",()=>json(400,{})],["코드 없는 409",()=>json(409,{})],["다른 코드 409",()=>json(409,{code:"OTHER"})],["HTML 404",()=>htmlRes(404)],["404",()=>json(404,{code:"X"})],["405",()=>json(405,{})],["429",()=>json(429,{})]])test("불명확 응답("+n+") → 미확정",async()=>{fx.on("PUT",url,reply());const e=await fails(api.putResume(WORKER.id,input));assert.equal(e.requestSent,true);assert.equal(e.outcomeUnknown,true);assert.equal(e.definiteRejection,false);});
for(const [s,c] of [[409,"RESUME_VERSION_CONFLICT"],[409,"RESUME_WRITE_CONFLICT"],[409,"RESUME_VERSION_EXHAUSTED"],[400,"INVALID_RESUME"],[403,"FORBIDDEN"],[403,"WORKER_ROLE_REQUIRED"],[401,null]])test("확정 거절 "+s+" "+c,async()=>{fx.on("PUT",url,json(s,{code:c}));const e=await fails(api.putResume(WORKER.id,input));assert.equal(e.definiteRejection,true);assert.equal(e.outcomeUnknown,false);assert.equal(e.sessionChanged,s===401||c==="WORKER_ROLE_REQUIRED");});
for(const [n,last,ch] of [["500",()=>json(500,{}),false],["401",()=>json(401,{}),true],["다른 회원",other,true]])for(const [r,reply] of [["200",()=>json(200,saved)],["409",()=>json(409,{code:"RESUME_VERSION_CONFLICT"})]])test(`PUT ${r} 뒤 /me ${n} → 미확정`,async()=>{fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,WORKER)).on("GET",me,last()).on("PUT",url,reply());const e=await fails(api.putResume(WORKER.id,input));assert.equal(e.outcomeUnknown,true);assert.equal(e.sessionChanged,ch);});
test("조회 전·후 다른 회원·역할이면 자료를 돌려주지 않음",async()=>{fx.on("GET",me,other());assert.ok((await fails(api.getResume(WORKER.id))).sessionChanged);assert.ok(!fx.calls.some(c=>c.url===url));fx.on("GET",me,json(200,WORKER)).on("GET",me,json(200,{...WORKER,role:"EMPLOYER",nationalityType:null})).on("GET",url,json(200,saved));assert.ok((await fails(api.getResume(WORKER.id))).sessionChanged);});
test("잘못된 조회 응답 거절",async()=>{for(const v of [null,[],{...empty,summary:"x"},{...empty,version:1},{...saved,registered:"true"},{...saved,version:1.5},{...saved,version:2147483648},{...saved,updatedAt:"2026-02-30T00:00:00Z"},{...saved,updatedAt:"2026-12-03T00:00:00"},{...saved,summary:"a".repeat(801)},{...saved,vehicleOwnership:undefined}])assert.throws(()=>api.parseResume(v));});
test("호출자가 중단하면 전송 뒤는 미확정, 시작 전은 요청 없음",async()=>{const c=new AbortController();fx.on("PUT",url,()=>{setImmediate(()=>c.abort());return new Promise(()=>{});});const e=await fails(api.putResume(WORKER.id,input,c.signal));assert.ok(e.requestSent&&e.outcomeUnknown);fx.calls.length=0;await fails(api.putResume(WORKER.id,input,c.signal));assert.equal(fx.calls.length,0);});
