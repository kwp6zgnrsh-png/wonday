import assert from "node:assert/strict";
import { after,afterEach,beforeEach,test } from "node:test";
import { empty,installFetch,installTimers,json,stalledJson,viteServer } from "./support.mjs";
import { ADMIN,CLAIM,DETAIL,HISTORY,page } from "./fixtures.mjs";
const vite=await viteServer();after(()=>vite.close());const api=await vite.ssrLoadModule("/src/api/adminWorkspaceApi.ts");
let fx,timers;beforeEach(()=>{fx=installFetch();timers=installTimers();});afterEach(()=>timers.restore());
test("서버 접수 상태·스냅샷을 전달하고 모르는 상태나 누락 점수를 승인·0점으로 바꾸지 않음",()=>{
  const item=api.caseFromServer({...CLAIM,status:"FUTURE_STATUS"},DETAIL,[HISTORY]);
  assert.equal(item.stage,"UNKNOWN");assert.equal(item.serverStatus,"FUTURE_STATUS");assert.equal(item.assessment,null);assert.equal(item.paidAt,null);
  assert.equal(item.claim.status,"FUTURE_STATUS");
  assert.equal(item.claim.id,CLAIM.id);assert.equal(item.claim.location,DETAIL.work.agreedWorkLocation);
  assert.equal(item.history[0].at,HISTORY.createdAt);
});
test("모든 이력 커서를 조회하며 같은 커서 반복이나 외부 취소는 실패로 유지",async()=>{
  const signal=new AbortController().signal,calls=[];
  const rows=await api.allPages(async cursor=>{calls.push(cursor);return cursor===undefined?page([{id:3}],true):page([{id:2}]);},signal);
  assert.deepEqual(rows,[{id:3},{id:2}]);assert.deepEqual(calls,[undefined,3]);
  await assert.rejects(api.allPages(async()=>page([{id:3}],true),signal));
  const stopped=new AbortController();stopped.abort();await assert.rejects(api.allPages(()=>{throw Error("must not run");},stopped.signal),{name:"AbortError"});
});
test("이력 저장 자료 조회 실패는 근무 상세와 구분하되 권한 오류는 전체 거부",async()=>{
  fx.always("GET","/api/insurance/admin/claims/101",()=>json(200,DETAIL));
  fx.on("GET","/api/insurance/admin/claims/101/history?limit=20",empty(500));
  const value=await api.readCase(101,new AbortController().signal);assert.equal(value.claim.location,DETAIL.work.agreedWorkLocation);assert.ok(value.historyError);
  fx.on("GET","/api/insurance/admin/claims/101/history?limit=20",empty(403));
  await assert.rejects(api.readCase(101,new AbortController().signal),error=>error.status===403);
});
test("서버 REJECT 이력은 반려 표시로 변환하고 실제 처리 시각을 보존",()=>{
  const value=api.caseFromServer({...CLAIM,status:"REJECTED"},DETAIL,[{...HISTORY,action:"REJECT",toStatus:"REJECTED",createdAt:"2026-12-01T18:10:00+09:00"}]);
  assert.equal(value.history[0].action,"반려");assert.equal(value.history[0].at,"2026-12-01T18:10:00+09:00");
});
test("반려는 확인한 관리자·CSRF·사유와 원래 ID로 POST하며 204만 성공",async()=>{
  fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN)).always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test"}));
  fx.on("POST","/api/insurance/admin/claims/101/reject",empty(204));
  await api.rejectAdminClaim(101,"  근거 확인  ",ADMIN.id,new AbortController().signal,CLAIM.updatedAt);
  const call=fx.calls.at(-1);assert.deepEqual(JSON.parse(call.init.body),{reason:"근거 확인",expectedUpdatedAt:CLAIM.updatedAt});assert.equal(call.init.headers["X-CSRF-TOKEN"],"test");
  fx.on("POST","/api/insurance/admin/claims/101/reject",json(200,{}));
  await assert.rejects(api.rejectAdminClaim(101,"근거 확인",ADMIN.id,new AbortController().signal,CLAIM.updatedAt));
});
test("관리자가 바뀌거나 CSRF가 잘못되면 반려 POST를 보내지 않음",async()=>{
  fx.on("GET","/api/insurance/auth/me",json(200,{...ADMIN,id:ADMIN.id+1}));
  await assert.rejects(api.rejectAdminClaim(101,"근거 확인",ADMIN.id,new AbortController().signal,CLAIM.updatedAt),error=>error.status===403);
  fx.on("GET","/api/insurance/auth/me",json(200,ADMIN)).on("GET","/api/insurance/auth/csrf",json(200,{headerName:"bad",token:"test"}));
  await assert.rejects(api.rejectAdminClaim(101,"근거 확인",ADMIN.id,new AbortController().signal,CLAIM.updatedAt));assert.ok(fx.calls.every(call=>call.method==="GET"));
});
test("반려의 지연 JSON 권한 오류도 본문보다 HTTP 상태를 우선",async()=>{
  fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN)).always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test"}));
  for(const status of [401,403]){fx.on("POST","/api/insurance/admin/claims/101/reject",call=>stalledJson(status,call.signal));await assert.rejects(api.rejectAdminClaim(101,"확인",ADMIN.id,new AbortController().signal,CLAIM.updatedAt),error=>error.status===status);}
});


test("상세 갱신 토큰이 없으면 반려 요청을 보내지 않음",async()=>{
  await assert.rejects(api.rejectAdminClaim(101,"근거 확인",ADMIN.id,new AbortController().signal,undefined),e=>e.status===400);
  assert.equal(fx.calls.length,0);
});

test("완료 접수는 현재 지급표 미리보기를 승인 금액으로 사용하지 않음",()=>{
  for(const status of ["APPROVED","PAID"]){
    const claim={...CLAIM,status};
    const review={ready:true,approved:false,blockedReason:null,assessmentId:7,targetIndex:"R1",score:90,payoutBandId:8,amount:99610,ruleVersion:"payout-v1"};
    assert.equal(api.caseFromServer(claim,{...DETAIL,claim,review}).assessment,null);
    assert.equal(api.caseFromServer(claim,{...DETAIL,claim,review:{...review,amount:56920,ruleVersion:"payout-v2"}}).assessment,null);
    assert.equal(api.caseFromServer(claim,{...DETAIL,claim,review:{...review,ready:false,approved:true}}).assessment.amount,99610);
  }
});

test("보류·재개는 원래 접수의 서버 갱신 시각·관리자·CSRF와 사유를 전송",async()=>{
  fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN)).always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test"}));
  const item=api.caseFromServer(CLAIM,DETAIL,[HISTORY]);
  for(const action of ["HOLD","RESUME"]){
    fx.on("POST","/api/insurance/admin/claims/101/"+action.toLowerCase(),empty(204));
    await api.reviewAdminClaim(item,action,"  확인 근거  ",ADMIN.id,new AbortController().signal);
    assert.deepEqual(JSON.parse(fx.calls.at(-1).init.body),{reason:"확인 근거",expectedUpdatedAt:CLAIM.updatedAt});
    assert.equal(fx.calls.at(-1).init.headers["X-CSRF-TOKEN"],"test");
  }
});
test("승인은 서버 지급표로 확인한 결과 ID와 예상 금액만 보내고 점수 누락은 거절",async()=>{
  const decision={ready:true,approved:false,blockedReason:null,assessmentId:7,targetIndex:"R2",score:82.4,payoutBandId:8,amount:99610,ruleVersion:"payout-v1"};
  const item=api.caseFromServer(CLAIM,{...DETAIL,review:decision},[HISTORY]);
  assert.deepEqual(item.assessment,{score:82.4,model:"R2",amount:99610});
  fx.always("GET","/api/insurance/auth/me",()=>json(200,ADMIN)).always("GET","/api/insurance/auth/csrf",()=>json(200,{headerName:"X-CSRF-TOKEN",token:"test"}));
  fx.on("POST","/api/insurance/admin/claims/101/approve",empty(204));
  await api.reviewAdminClaim(item,"APPROVE","근거",ADMIN.id,new AbortController().signal);
  assert.deepEqual(JSON.parse(fx.calls.at(-1).init.body),{reason:"근거",expectedUpdatedAt:CLAIM.updatedAt,assessmentId:7,payoutBandId:8,expectedAmount:99610,expectedRuleVersion:"payout-v1"});
  const count=fx.calls.length;
  await assert.rejects(api.reviewAdminClaim(api.caseFromServer(CLAIM,DETAIL,[]),"APPROVE","근거",ADMIN.id,new AbortController().signal),e=>e.status===409);
  assert.equal(fx.calls.length,count);
});
