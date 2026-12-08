import assert from 'node:assert/strict';
import {after,afterEach,beforeEach,test} from 'node:test';
import {CSRF,WORKER,byText,click,empty,flush,installDom,installFetch,json,lateIgnoringAbort,setInput,stalledBody,viteServer} from './farm-login-support.mjs';
import {CLAIM,RESPONSE} from './insurance-consultation-fixtures.mjs';
installDom();
const {act,createElement:h}=await import('react');const {createRoot}=await import('react-dom/client');
const vite=await viteServer();after(()=>vite.close());
const {default:App}=await vite.ssrLoadModule('/src/app/App.tsx');
let fx,root,container;
const $=s=>container.querySelector(s),all=s=>[...container.querySelectorAll(s)];
const settle=async()=>{await act(async()=>{await flush(12);});};
async function press(selector,text){const b=byText(container,selector,text);assert.ok(b,text);await act(async()=>click(b));await settle();}
async function mount(){container=document.createElement('div');document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();await press('.studio-links button','WON데이 보험');}
async function open(){await press('button','AI 상담 열기');assert.ok($('[role=dialog][aria-labelledby="insurance-consultation-title"]'));}
async function send(question){await act(async()=>setInput($('#consultation-question'),question));await act(async()=>$('.consultation-composer').requestSubmit());await settle();}
const posts=()=>fx.calls.filter(c=>c.method==='POST'&&c.url==='/api/insurance/consultation/messages');
beforeEach(()=>{
 localStorage.clear();sessionStorage.clear();fx=installFetch();
 fx.always('GET','/api/farm/auth/me',empty(401)).always('GET','/api/insurance/auth/me',()=>json(200,WORKER))
 .always('GET','/api/insurance/auth/csrf',()=>json(200,CSRF)).always('GET','/api/insurance/contracts',()=>json(200,[]))
 .always('GET','/api/insurance/claims',()=>json(200,[])).always('GET','/api/insurance/consultation/status',()=>json(200,{enabled:true,available:true}))
 .always('POST','/api/insurance/consultation/messages',()=>json(200,RESPONSE));
 const weather='https://api.open-meteo.com/v1/forecast?latitude=37.272&longitude=127.435&';
 fx.always('GET',weather+'current=temperature_2m%2Cweather_code&daily=temperature_2m_max%2Ctemperature_2m_min&timezone=Asia%2FSeoul&forecast_days=1',empty(503))
 .always('GET',weather+'daily=weather_code%2Ctemperature_2m_max%2Cprecipitation_probability_max%2Cwind_gusts_10m_max&timezone=Asia%2FSeoul&forecast_days=1&current=temperature_2m',empty(503));
});
afterEach(async()=>{if(root){await act(async()=>root.unmount());root=null;container.remove();}assert.deepEqual(fx.unexpected,[]);});
test('홈에만 고정 버튼 추가·청구 화면/하단5탭 유지·열기 전 모델 호출 없음',async()=>{
 await mount();assert.ok($('.insurance-consultation-fab'));assert.equal(all('.bottom-nav button').length,5);assert.equal(posts().length,0);
 await press('.bottom-nav button','보험금 청구');assert.equal($('.insurance-consultation-fab'),null);assert.equal(byText(container,'button','이 청구 상담하기'),undefined);
 await press('.bottom-nav button','홈');assert.ok($('.insurance-consultation-fab'));
});
test('상담은 홈 DOM·스크롤을 보존, 배경 inert·Escape 닫기 후 초점 복원',async()=>{
 await mount();const home=$('.insurance-home'),screen=$('.screen');screen.scrollTop=123;
 await open();assert.equal($('.insurance-home'),home);assert.equal($('.screen'),screen);assert.equal(screen.scrollTop,123);assert.ok(screen.hasAttribute('inert'));
 await act(async()=>$('.insurance-consultation').dispatchEvent(new window.KeyboardEvent('keydown',{key:'Escape',bubbles:true})));await settle();
 assert.equal($('.insurance-consultation'),null);assert.equal(screen.scrollTop,123);assert.equal(screen.hasAttribute('inert'),false);assert.equal(document.activeElement,$('.insurance-consultation-fab'));
});
test('실제 API 클라이언트로 질문/근거를 연결, HTML은 실행하지 않고 강조만 안전하게 표시',async()=>{
 await mount();await open();const result={...RESPONSE,answer:'**확정 금액** <img src=x onerror=alert(1)>'};
 fx.on('POST','/api/insurance/consultation/messages',json(200,result));await send('왜 이 금액이야?');
 assert.equal(posts().length,1);assert.match($('.consultation-bubble strong').textContent,/확정 금액/);assert.equal($('.consultation-turn img'),null);
 assert.equal(all('.consultation-facts').length,2);assert.match($('.consultation-evidence').textContent,/50,000원/);assert.match($('.consultation-evidence').textContent,/지급 확인 중/);
 assert.ok(!localStorage.getItem('insurance-consultation'));assert.equal(sessionStorage.length,0);
});
test('연속 제출 차단·다음 질문에는 성공한 이전 문맥만 전달',async()=>{
 await mount();await open();const d=lateIgnoringAbort();fx.on('POST','/api/insurance/consultation/messages',d.promise);
 await act(async()=>{setInput($('#consultation-question'),'첫 질문');});
 await act(async()=>{$('.consultation-composer').requestSubmit();$('.consultation-composer').requestSubmit();});await settle();assert.equal(posts().length,1);
 assert.equal(document.activeElement,$('.consultation-log'));
 await act(async()=>$('.consultation-log').dispatchEvent(new window.KeyboardEvent('keydown',{key:'Tab',bubbles:true,cancelable:true})));
 assert.equal(document.activeElement,$('.consultation-back'));
 d.resolve(json(200,RESPONSE));await settle();await send('두 번째 질문');
 assert.deepEqual(JSON.parse(posts().at(-1).init.body).history,[{role:'USER',content:'첫 질문'},{role:'ASSISTANT',content:RESPONSE.answer}]);
});
test('상담 닫기와 다시 열기는 진행 요청 취소·초기화, 늦은 응답/이전 문맥 재등장 없음',async()=>{
 await mount();await open();const d=lateIgnoringAbort();fx.on('POST','/api/insurance/consultation/messages',d.promise);await send('이전 질문');
 await press('button','상담 닫고 홈으로');assert.equal(posts()[0].signal.aborted,true);await open();
 d.resolve(json(200,{...RESPONSE,answer:'이전 요청 비밀 답변'}));await settle();assert.equal($('.consultation-user'),null);assert.ok(!container.textContent.includes('비밀 답변'));
 await send('새 질문');assert.deepEqual(JSON.parse(posts().at(-1).init.body).history,[]);
});
test('여러 청구 목록과 선택은 상담 안에서만 질문으로 전달',async()=>{
 await mount();await open();fx.on('POST','/api/insurance/consultation/messages',json(200,{...RESPONSE,evidence:[{kind:'CLAIM_LIST',claimId:null,facts:{claims:[CLAIM],hasMore:true,nextBeforeClaimId:101}}]}));
 await send('내 청구 보여줘');await press('.consultation-claim-choice','접수 #101');
 assert.match(JSON.parse(posts().at(-1).init.body).message,/101번 청구/);assert.equal($('.insurance-home')!==null,true);assert.equal(all('.bottom-nav button').length,5);
});
test('기능 비활성화 안내와 수동 재확인·실패 시 원문 숨김 및 입력 복원',async()=>{
 await mount();fx.on('GET','/api/insurance/consultation/status',json(200,{enabled:false,available:false}));await open();assert.equal($('#consultation-question').disabled,true);assert.match($('.consultation-log').textContent,/준비 중/);assert.equal(posts().length,0);
 await press('.consultation-retry','연결 다시 확인');fx.on('POST','/api/insurance/consultation/messages',json(429,{message:'PRIVATE_PROVIDER_DETAIL'}));await send('보류 이유');
 assert.equal($('#consultation-question').value,'보류 이유');assert.ok(!container.textContent.includes('PRIVATE_PROVIDER_DETAIL'));assert.match($('.consultation-error').textContent,/요청이 많/);assert.equal(posts().length,1);
});
test('401 본문 지연에도 앱 인증 종료·대화와 입력 제거',async()=>{
 await mount();await open();await send('A의 청구');fx.on('POST','/api/insurance/consultation/messages',c=>stalledBody(c.signal,401));await send('이어서');
 assert.equal($('.insurance-consultation'),null);assert.ok($('.insurance-server-login'));assert.ok(!container.textContent.includes(RESPONSE.answer));assert.equal($('[name=password]').value,'');
});
test('403은 이전 대화를 지우고 재확인 제공·B로 계정 변경하면 A 문맥을 전송하지 않음',async()=>{
 await mount();await open();await send('A의 청구');fx.on('POST','/api/insurance/consultation/messages',empty(403));await send('다음 질문');
 assert.equal($('.consultation-turn'),null);assert.equal($('#consultation-question').value,'');assert.equal($('#consultation-question').disabled,true);
 fx.on('GET','/api/insurance/auth/me',json(200,{...WORKER,id:2002,name:'가상 B'}));await press('.consultation-retry','로그인 상태 다시 확인');
 await send('B의 청구');assert.deepEqual(JSON.parse(posts().at(-1).init.body).history,[]);assert.ok(!container.textContent.includes('A의 청구'));
});
test('탭 복귀 재확인 중에는 내용을 즉시 숨기고 늦은 이전 답변도 폐기',async()=>{
 await mount();await open();await send('민감한 이전 질문');const old=lateIgnoringAbort();fx.on('POST','/api/insurance/consultation/messages',old.promise);await send('진행 중 질문');
 const session=lateIgnoringAbort();fx.on('GET','/api/insurance/auth/me',session.promise);
 await act(async()=>window.dispatchEvent(new window.Event('focus')));await settle();assert.equal($('.consultation-turn'),null);assert.equal($('#consultation-question'),null);
 old.resolve(json(200,{...RESPONSE,answer:'뒤늦은 이전 답변'}));session.resolve(json(200,WORKER));await settle();
 assert.ok(!container.textContent.includes('뒤늦은 이전 답변'));assert.equal($('.consultation-user'),null);
});
test('비로그인은 기존 보험 로그인 사용·인증 후 상담으로 연결',async()=>{
 fx.always('GET','/api/insurance/auth/me',empty(401));await mount();await open();assert.ok($('.insurance-consultation .insurance-server-login'));assert.equal($('#consultation-question'),null);
 fx.always('GET','/api/insurance/auth/me',()=>json(200,WORKER)).on('POST','/api/insurance/auth/login',empty(204));
 await act(async()=>{setInput($('[name=loginId]'),'worker');setInput($('[name=password]'),'fictional-password');$('.insurance-server-login form').requestSubmit();});await settle();
 assert.ok($('#consultation-question'));assert.equal($('.insurance-server-login'),null);assert.equal(posts().length,0);
});
test('긴 답변·반복 대화도 다음 POST의 서버 이력 제한을 지킴',async()=>{
 await mount();await open();fx.on('POST','/api/insurance/consultation/messages',json(200,{...RESPONSE,answer:'가'.repeat(6000)}));
 for(let i=0;i<6;i++)await send(`질문 ${i}`);
 const bodies=posts().map(c=>JSON.parse(c.init.body));assert.equal(bodies[1].history[1].content.length,2000);
 assert.equal(bodies.at(-1).history.length,8);assert.equal(bodies.at(-1).history[0].content,'질문 1');
 assert.ok(bodies.every(b=>b.history.every(t=>t.content.length<=2000)));
});
