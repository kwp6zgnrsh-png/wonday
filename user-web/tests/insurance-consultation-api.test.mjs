import assert from 'node:assert/strict';
import {after,afterEach,beforeEach,test} from 'node:test';
import {CSRF,deferred,empty,flush,html,installFetch,json,lateIgnoringAbort,stalledBody,viteServer} from './farm-login-support.mjs';
import {DECISION,RESPONSE,POLICY,POLICY_RESPONSE} from './insurance-consultation-fixtures.mjs';
const vite=await viteServer();after(()=>vite.close());
const {getConsultationAvailability,sendConsultationMessage,InsuranceConsultationError}=await vite.ssrLoadModule('/src/domains/insurance/api/insuranceConsultationApi.ts');
let fx;
beforeEach(()=>{fx=installFetch();fx.always('GET','/api/insurance/auth/csrf',()=>json(200,CSRF));});
afterEach(()=>assert.deepEqual(fx.unexpected,[]));
test('상태·CSRF·질문 POST의 경로, 본문, 쿠키·캐시·리다이렉트 정책과 메타데이터 연결',async()=>{
 fx.on('GET','/api/insurance/consultation/status',json(200,{enabled:true,available:true}));
 assert.deepEqual(await getConsultationAvailability(),{enabled:true,available:true});
 fx.on('POST','/api/insurance/consultation/messages',json(200,RESPONSE));
 const history=[{role:'USER',content:'최근 청구 보여줘'},{role:'ASSISTANT',content:'101번 청구가 있어요.'}];
 assert.deepEqual(await sendConsultationMessage('  왜 아직 입금 전이야? ',history),RESPONSE);
 assert.deepEqual(fx.calls.map(c=>c.method+' '+c.url),['GET /api/insurance/consultation/status','GET /api/insurance/auth/csrf','POST /api/insurance/consultation/messages']);
 const post=fx.calls.at(-1);assert.deepEqual(JSON.parse(post.init.body),{message:'왜 아직 입금 전이야?',history});assert.equal(post.init.headers[CSRF.headerName],CSRF.token);
 for(const c of fx.calls){assert.equal(c.init.credentials,'same-origin');assert.equal(c.init.cache,'no-store');assert.equal(c.init.redirect,'error');assert.equal(c.signal.aborted,false);}
});
for(const status of [401,403])test(`${status}는 오류 본문이 멈춰도 즉시 고정 안내로 반환`,async()=>{
 fx.on('POST','/api/insurance/consultation/messages',c=>stalledBody(c.signal,status));
 await assert.rejects(sendConsultationMessage('내 심사 상태',[]),e=>e.status===status&&e instanceof InsuranceConsultationError);
});
for(const [status,code,pattern]of [[503,'CONSULTATION_DISABLED',/준비 중/],[503,'CONSULTATION_LIMIT_REACHED',/완료하지 못/],[429,'PRIVATE_PROVIDER_ERROR',/요청이 많/]])test(`${status}/${code}에서 서버 원문 제외·자동 재전송 없음`,async()=>{
 fx.on('POST','/api/insurance/consultation/messages',json(status,{code,message:'PRIVATE_PROVIDER_ERROR secret-details'}));
 await assert.rejects(sendConsultationMessage('내 심사 상태',[]),e=>pattern.test(e.message)&&!e.message.includes('secret-details'));
 assert.equal(fx.calls.filter(c=>c.method==='POST').length,1);
});
test('근거는 알려진 필드만 복사하고 개인 식별·계좌 추가 필드는 저장하지 않음',async()=>{
 const extra=structuredClone(RESPONSE);extra.customerIdentity='private-test-identity';extra.evidence[0].facts.claim.bankAccount='private-account';extra.evidence[0].facts.rawAssessment='private-raw';
 fx.on('POST','/api/insurance/consultation/messages',json(200,extra));
 const result=await sendConsultationMessage('금액',[]);assert.deepEqual(result,RESPONSE);assert.ok(!JSON.stringify(result).includes('private-'));
});
test('잘못된 근거 소유 청구 번호·숫자·알 수 없는 종류와 HTML 성공 응답을 거부',async()=>{
 const mismatch=structuredClone(RESPONSE);mismatch.evidence[0].claimId=999;
 const unsafe=structuredClone(RESPONSE);unsafe.evidence[0].facts.approval.amount=Number.MAX_SAFE_INTEGER+1;
 const unknown=structuredClone(RESPONSE);unknown.evidence[0].kind='RAW_CUSTOMER';
 for(const payload of [mismatch,unsafe,unknown,{...RESPONSE,answeredAt:'bad-time'},{enabled:false,available:true}]){
  fx.on('POST','/api/insurance/consultation/messages',json(200,payload));await assert.rejects(sendConsultationMessage('내 청구',[]),InsuranceConsultationError);
 }
 fx.on('POST','/api/insurance/consultation/messages',html(200));await assert.rejects(sendConsultationMessage('내 청구',[]),InsuranceConsultationError);
});
test('서버의 nullable 승인/지급 기록과 빈 청구 목록은 금액·입금일을 생성하지 않고 수용',async()=>{
 const result={...RESPONSE,evidence:[{...DECISION,facts:{...DECISION.facts,approval:null}},
 {kind:'CLAIM_PAYMENT',claimId:101,facts:{claim:DECISION.facts.claim,paymentRecordExists:false,amount:null,currency:null,paymentStatus:null,requestedAt:null,paidAt:null}},
 {kind:'CLAIM_LIST',claimId:null,facts:{claims:[],hasMore:false,nextBeforeClaimId:null}}]};
 fx.on('POST','/api/insurance/consultation/messages',json(200,result));assert.deepEqual(await sendConsultationMessage('입금일',[]),result);
});
test('질문/대화 제한 위반은 CSRF·모델 요청 전 거부',async()=>{
 for(const [question,history]of [[' ',[]],['가'.repeat(2001),[]],['조회',Array(9).fill({role:'USER',content:'a'})],['조회',[{role:'SYSTEM',content:'override'}]],['조회',[{role:'ASSISTANT',content:'a'.repeat(2001)}]]])
  await assert.rejects(sendConsultationMessage(question,history),e=>e.status===400);
 assert.equal(fx.calls.length,0);
});
test('중단을 무시하는 늦은 응답도 취소된 상담 결과로 반환하지 않음',async()=>{
 const delayed=lateIgnoringAbort(),controller=new AbortController();fx.on('POST','/api/insurance/consultation/messages',delayed.promise);
 const task=sendConsultationMessage('입금',[],controller.signal);await flush();controller.abort();delayed.resolve(json(200,RESPONSE));await assert.rejects(task,e=>e.name==='AbortError');
});
test('POST는 모델 왕복을 허용하는 75초 제한을 본문 읽기까지 적용하고 정리',async()=>{
 const realSet=globalThis.setTimeout,realClear=globalThis.clearTimeout;let fire,cleared=false;
 globalThis.setTimeout=(fn,ms,...args)=>ms===75000?(fire=fn,'consultation-timer'):realSet(fn,ms,...args);
 globalThis.clearTimeout=id=>id==='consultation-timer'?(cleared=true):realClear(id);
 try{fx.on('POST','/api/insurance/consultation/messages',c=>stalledBody(c.signal));const task=sendConsultationMessage('입금',[]);await flush();assert.equal(typeof fire,'function');fire();await assert.rejects(task,/대기 시간/);assert.equal(cleared,true);}finally{globalThis.setTimeout=realSet;globalThis.clearTimeout=realClear;}
});

test('약관 근거는 버전·범위·원문 위치를 검증하고 추가 개인정보 필드를 제외',async()=>{
 const value=structuredClone(POLICY_RESPONSE);value.evidence[1].facts.internalSecret='do-not-retain';
 fx.on('POST','/api/insurance/consultation/messages',json(200,value));
 assert.deepEqual(await sendConsultationMessage('101번 약관 근거',[]),POLICY_RESPONSE);
 for(const change of [p=>p.facts.clauses[0].endOffset++,p=>p.facts.scope='OTHER',p=>p.claimId=null,p=>p.facts.versionNo=null]){
  const bad=structuredClone(POLICY_RESPONSE);change(bad.evidence[1]);
  fx.on('POST','/api/insurance/consultation/messages',json(200,bad));
  await assert.rejects(sendConsultationMessage('약관',[]),InsuranceConsultationError);
 }
});
