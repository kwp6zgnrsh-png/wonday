import assert from 'node:assert/strict';
import {after,afterEach,beforeEach,test} from 'node:test';
import {byText,click,deferred,empty,flush,installDom,installFetch,installTimers,json,viteServer} from './support.mjs';
import {ADMIN,page} from './fixtures.mjs';
import {COLLECTION,JOB,STATION,SUCCESS_JOB} from './weather-fixtures.mjs';
import {evidence,progress,historyFixture} from './weather-evidence-fixtures.mjs';
installDom();const React=await import('react'),{createRoot}=await import('react-dom/client'),{act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());const {default:App}=await vite.ssrLoadModule('/src/App.tsx');
let fx,root,container,timers;const $=s=>container.querySelector(s),settle=async()=>{await act(async()=>{await flush();});};
async function press(selector,text){const b=byText(container,selector,text);assert.ok(b,text);await act(async()=>click(b));await settle();}
async function mount(){history.replaceState(null,'','/?weatherRunDate='+JOB.observationDate+'#weather');container=document.createElement('div');document.body.append(container);root=createRoot(container);await act(async()=>root.render(h(App)));await settle();}
beforeEach(()=>{fx=installFetch();timers=installTimers();fx.always('GET','/api/insurance/auth/me',()=>json(200,ADMIN)).always('GET','/api/insurance/weather/stations',()=>json(200,[STATION]))
 .always('GET','/api/insurance/admin/weather/batches?date='+JOB.observationDate,()=>json(200,progress())).always('GET','/api/insurance/admin/weather/batches/history?date='+JOB.observationDate,()=>json(200,historyFixture()))
 .always('GET','/api/insurance/admin/weather/collection-jobs/301',()=>json(200,SUCCESS_JOB)).always('GET','/api/insurance/admin/weather/collection-jobs/301/attempts?limit=20',()=>json(200,page([])))
 .always('GET','/api/insurance/admin/weather/collections/501/observations',()=>json(200,evidence())).always('GET','/api/insurance/admin/weather/collections/501',()=>json(200,{collection:COLLECTION,pages:['<source><value>&lt;script&gt;</value></source>']}));});
afterEach(async()=>{if(root){await act(async()=>root.unmount());container.remove();root=null;}timers.restore();});
test('4탭과 오른쪽 검색을 유지하고 실제 저장 이력만 로그에 표시',async()=>{await mount();assert.equal(container.querySelectorAll('.preview-batch-tabs button').length,4);assert.equal($('.review-selection-left input[type=search]'),null);await press('.preview-batch-tabs button','실시간 로그');assert.equal($('.preview-work-search'),null);assert.equal(container.querySelectorAll('.live-event').length,2);assert.match($('.live-log-stream').textContent,/수집 요청 시작/);assert.doesNotMatch($('.live-log-stream').textContent,/응답 수신/);assert.equal(fx.calls.filter(c=>c.method==='POST').length,0);});
test('관측자료 표는 결측과 0을 구분하고 원본 XML은 요청할 때만 읽는다',async()=>{await mount();await press('.preview-work-list button',STATION.name);assert.equal(container.querySelectorAll('.observations-table tbody tr').length,55);assert.match($('.observations-table').textContent,/결측/);assert.match($('.observations-table').textContent,/0.00/);assert.ok(!fx.calls.some(c=>c.url==='/api/insurance/admin/weather/collections/501'));await press('.data-detail-tabs button','원본 XML');assert.equal($('.data-raw-json').textContent,'<source><value>&lt;script&gt;</value></source>');assert.equal($('.data-raw-json script'),null);});
test('이번 회차가 실패하면 같은 작업의 이전 성공 원본을 이번 결과로 보여주지 않는다',async()=>{const p=progress();p.failed=1;p.succeeded=45;p.successRate=98;p.state='COMPLETED_WITH_FAILURES';p.targets[0]={...p.targets[0],state:'FAILED',collectionId:null,errorCode:'WEATHER_SERVICE_UNAVAILABLE'};fx.on('GET','/api/insurance/admin/weather/batches?date='+JOB.observationDate,json(200,p)).on('GET','/api/insurance/admin/weather/collection-jobs/301',json(200,{...JOB,lastCollectionId:501}));await mount();await press('.preview-work-list button',STATION.name);assert.match($('.preview-data-detail').textContent,/이번 수집 요청의 저장 원본이 없어요/);assert.equal($('.observations-table'),null);assert.ok(!fx.calls.some(c=>c.url.endsWith('/501/observations')));});
test('원본 조회 403은 기존 표와 이력을 함께 제거한다',async()=>{await mount();await press('.preview-work-list button',STATION.name);fx.on('GET','/api/insurance/admin/weather/collections/501',empty(403));await press('.data-detail-tabs button','원본 XML');assert.ok($('.admin-access-error'));assert.equal($('.preview-data-detail'),null);});
test('이력 조회 실패는 수집 완료 수치를 지우거나 실제 수집 실패로 바꾸지 않는다',async()=>{fx.on('GET','/api/insurance/admin/weather/batches/history?date='+JOB.observationDate,empty(503));await mount();assert.match($('.preview-summary').textContent,/100%/);assert.match(container.textContent,/수집 이력 조회 실패/);assert.equal(container.querySelectorAll('.preview-work-list>button').length,46);});
test('이전 관측소의 늦은 관측 응답은 다음 선택의 표를 덮어쓰지 않는다',async()=>{const p=progress();p.targets[1]={...p.targets[1],jobId:302,attemptId:702,collectionId:502,stationCode:'OTHER',observationDate:JOB.observationDate};fx.on('GET','/api/insurance/admin/weather/batches?date='+JOB.observationDate,json(200,p));const late=deferred();late.promise.ignoreAbort=true;fx.on('GET','/api/insurance/admin/weather/collections/501/observations',late.promise);const c={...COLLECTION,id:502,stationCode:'OTHER'},b=evidence(c);b.observations.forEach(r=>{r.temperatureC=19;r.quality.temp='OBSERVED';});fx.always('GET','/api/insurance/admin/weather/collection-jobs/302',()=>json(200,{...SUCCESS_JOB,id:302,stationCode:'OTHER',lastCollectionId:502})).always('GET','/api/insurance/admin/weather/collection-jobs/302/attempts?limit=20',()=>json(200,page([]))).always('GET','/api/insurance/admin/weather/collections/502/observations',()=>json(200,b));await mount();await press('.preview-work-list button',STATION.name);await press('button','전체 내역');await press('.preview-work-list button','OTHER');late.resolve(json(200,evidence()));await settle();assert.match($('.observations-table').textContent,/19.00/);assert.doesNotMatch($('.observations-table').textContent,/30.00/);});

for(const readFails of [false,true]) test(`재수집 응답 유실 후 상태 조회 ${readFails?'실패와 복구':'지연'} 동안 추가 POST를 막는다`,async()=>{
 const path='/api/insurance/admin/weather/batches',failed=progress();
 failed.state='COMPLETED_WITH_FAILURES';failed.succeeded=45;failed.failed=1;failed.successRate=98;
 failed.targets[0]={...failed.targets[0],state:'FAILED',collectionId:null,errorCode:'WEATHER_SERVICE_UNAVAILABLE'};
 fx.always('GET',path+'?date='+JOB.observationDate,()=>json(200,failed))
   .always('GET','/api/insurance/auth/csrf',()=>json(200,{headerName:'X-CSRF-TOKEN',token:'csrf'}))
   .on('POST',path,new TypeError('Response lost after registration'));
 await mount();assert.equal($('.preview-collect').disabled,false);
 await press('.preview-collect','실패한 자료 재수집');assert.equal($('.preview-collect').disabled,true);
 await press('.preview-collect','실패한 자료 재수집');
 const delayed=deferred();fx.on('GET',path+'?date='+JOB.observationDate,delayed.promise);
 await press('.text-button','수집 상태 새로고침');assert.equal($('.preview-collect').disabled,true);
 await press('.preview-collect','실패한 자료 재수집');
 assert.equal(fx.calls.filter(c=>c.method==='POST'&&c.url===path).length,1);
 delayed.resolve(readFails?empty(503):json(200,failed));await settle();
 if(readFails){assert.equal($('.preview-collect').disabled,true);await press('.preview-collect','실패한 자료 재수집');assert.equal(fx.calls.filter(c=>c.method==='POST'&&c.url===path).length,1);await press('.text-button','수집 상태 새로고침');}
 assert.equal($('.preview-collect').disabled,false);assert.equal($('.weather-query-error'),null);
 assert.equal(fx.calls.filter(c=>c.method==='POST'&&c.url===path).length,1);
 fx.on('POST',path,json(202,progress()));await press('.preview-collect','실패한 자료 재수집');
 assert.equal(fx.calls.filter(c=>c.method==='POST'&&c.url===path).length,2);
});
