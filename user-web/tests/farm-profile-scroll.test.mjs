import assert from 'node:assert/strict';
import {after,test} from 'node:test';
import {installDom,viteServer} from './farm-login-support.mjs';
installDom();
const React=await import('react');const {createRoot}=await import('react-dom/client');const {act,createElement:h,useState}=React;
const vite=await viteServer();after(()=>vite.close());
const {FarmProfile}=await vite.ssrLoadModule('/src/domains/farm/components/FarmDiscovery.tsx');
test('MY 현황은 첫 클릭 뒤 맨 아래로 이동하고 늦게 로딩된 높이도 반영',async()=>{
 const original={raf:globalThis.requestAnimationFrame,caf:globalThis.cancelAnimationFrame,observer:globalThis.ResizeObserver};
 const frames=new Map();let next=0;const observers=[];
 globalThis.requestAnimationFrame=fn=>{frames.set(++next,fn);return next;};globalThis.cancelAnimationFrame=id=>frames.delete(id);
 globalThis.ResizeObserver=class {constructor(fn){this.fn=fn;this.active=true;observers.push(this);}observe(){}disconnect(){this.active=false;}};
 const drain=()=>{while(frames.size){const batch=[...frames.values()];frames.clear();batch.forEach(fn=>fn());}};
 const host=document.createElement('div');host.className='farm-screen';document.body.append(host);let height=900;const moves=[];
 Object.defineProperty(host,'scrollHeight',{get:()=>height});host.scrollTo=value=>moves.push(value.top);
 const root=createRoot(host);
 function Harness(){const [page,setPage]=useState('지원한 일자리');return h(FarmProfile,{employer:false,metrics:[['지원한 일자리',0],['찜한 일자리',0],['맞춤 일자리','보기','']],activeMetric:page,onMetricSelect:i=>setPage(['지원한 일자리','찜한 일자리','맞춤 일자리'][i]),onManage(){},onCreate(){},onResumeManagement(){},onInsurance(){},onLogout(){}},h('section',null,page));}
 try{
  await act(async()=>root.render(h(Harness)));
  for(const index of [1,2]){
   moves.length=0;await act(async()=>host.querySelectorAll('.farm-profile-metrics button')[index].click());drain();
   assert.equal(moves.at(-1),height,'첫 클릭에 현재 맨 아래로 이동');
   height+=400;observers.filter(o=>o.active).forEach(o=>o.fn());drain();assert.equal(moves.at(-1),height,'로딩 후 늘어난 맨 아래까지 이동');
  }
  host.dispatchEvent(new window.Event('wheel'));const before=moves.length;height+=200;observers.filter(o=>o.active).forEach(o=>o.fn());drain();assert.equal(moves.length,before,'사용자 스크롤 후 자동 이동 중단');
 }finally{await act(async()=>root.unmount());host.remove();globalThis.requestAnimationFrame=original.raf;globalThis.cancelAnimationFrame=original.caf;globalThis.ResizeObserver=original.observer;}
});
