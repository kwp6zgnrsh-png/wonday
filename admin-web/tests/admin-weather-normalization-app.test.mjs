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

const NORM='/api/insurance/admin/weather/collections/501/normalization';
const status=(state,extra={})=>({collectionId:501,normalizationVersion:'rda-tenmin-v1',state,rowCount:state==='SUCCEEDED'?144:0,errorCode:state==='FAILED'?'WEATHER_OBSERVATION_STATION_NOT_FOUND':null,
 normalizedAt:state==='PENDING'?null:'2026-12-06T00:05:00+09:00',storageFailureCount:0,nextAttemptAt:null,lastStorageErrorCode:null,...extra});
const open=async()=>{await mount();await press('.preview-work-list button',STATION.name);};
const meta=()=>[...container.querySelectorAll('.data-meta>div')].find(d=>d.textContent.startsWith('관측값 정리'));
const retryButton=()=>byText(container,'button','관측값 다시 정리');
const posts=()=>fx.calls.filter(c=>c.method==='POST');

test('정리 완료면 상단에 행 수를 보여 주고 다시 정리 버튼은 없음',async()=>{
 fx.always('GET',NORM,()=>json(200,status('SUCCEEDED')));
 await open();
 assert.match(meta().textContent,/정리 완료 · 144행/);assert.equal($('.normalization-failure'),null);assert.ok(!retryButton());
});

test('정리 대기면 자동 재시도 횟수를 보여 주고 버튼은 없음',async()=>{
 fx.always('GET',NORM,()=>json(200,status('PENDING',{storageFailureCount:2,nextAttemptAt:'2026-12-06T00:10:00+09:00',lastStorageErrorCode:'DB_ERROR'})));
 await open();
 assert.match(meta().textContent,/정리 대기 · 재시도 2회/);assert.ok(!retryButton());
});

test('정리 실패면 사유와 다시 정리 버튼을 보여 주고, 누르면 한 번만 요청한 뒤 결과를 반영함',async()=>{
 fx.always('GET',NORM,()=>json(200,status('FAILED'))).always('GET','/api/insurance/auth/csrf',()=>json(200,{headerName:'X-CSRF-TOKEN',token:'t'}));
 await open();
 assert.match(meta().textContent,/정리 실패/);
 assert.match($('.normalization-failure').textContent,/관측소 기준정보에 없는 관측소예요/);
 // 수집 원본 표는 그대로 보여 준다.
 assert.ok($('.observations-table'));
 fx.on('POST',NORM,()=>{fx.always('GET',NORM,()=>json(200,status('SUCCEEDED')));return json(200,status('SUCCEEDED'));});
 await act(async()=>click(retryButton()));await settle();
 assert.equal(posts().length,1);assert.equal(new Headers(posts()[0].init.headers).get('X-CSRF-TOKEN'),'t');
 assert.match(container.textContent,/관측값을 다시 정리했어요\. 144행을 저장했어요/);
 assert.match(meta().textContent,/정리 완료 · 144행/);assert.equal($('.normalization-failure'),null);
});

test('원본을 읽지 못한 실패는 다시 정리해도 같으므로 버튼 대신 재수집을 안내함',async()=>{
 fx.always('GET',NORM,()=>json(200,status('FAILED',{errorCode:'INVALID_WEATHER_OBSERVATION_SOURCE'})));
 await open();
 assert.match($('.normalization-failure').textContent,/원본을 다시 수집해 주세요/);assert.ok(!retryButton());
});

test('다시 정리 중 다른 작업이 잡고 있으면(503) 안내하고 다시 누를 수 있음',async()=>{
 fx.always('GET',NORM,()=>json(200,status('FAILED'))).always('GET','/api/insurance/auth/csrf',()=>json(200,{headerName:'X-CSRF-TOKEN',token:'t'}));
 await open();
 fx.on('POST',NORM,()=>json(503,{code:'WEATHER_OBSERVATION_LOCK_TIMEOUT'}));
 await act(async()=>click(retryButton()));await settle();
 assert.match(container.textContent,/다른 작업이 같은 원본을 정리하고 있어요/);assert.equal(retryButton().disabled,false);
});

test('잘못된 정리 상태 응답(실패인데 사유 없음)은 실패로 단정하지 않음',async()=>{
 fx.always('GET',NORM,()=>json(200,status('FAILED',{errorCode:null})));
 await open();
 assert.match(meta().textContent,/확인 실패/);assert.equal($('.normalization-failure'),null);
});
