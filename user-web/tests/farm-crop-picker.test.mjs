import assert from 'node:assert/strict';
import {after,test} from 'node:test';
import {installDom,viteServer} from './farm-login-support.mjs';
installDom();const React=await import('react');const {act,createElement:h,useState}=React;const {createRoot}=await import('react-dom/client');const vite=await viteServer();after(()=>vite.close());
const {default:Picker}=await vite.ssrLoadModule('/src/domains/farm/components/FarmCropPicker.tsx');
test('대표 품목 선택과 해당 세부 품목 전체 선택·해제는 다른 품목을 유지',async()=>{
 const crops=[{code:'FC05050100050101',name:'봄감자'},{code:'FC05050100050103',name:'가을감자'},{code:'FT01060100060100',name:'사과'}];
 const host=document.createElement('div');document.body.append(host);const root=createRoot(host);let selected=['FT01060100060100'];
 function Harness(){const [codes,setCodes]=useState(selected);return h(Picker,{crops,selected:codes,onChange:value=>{selected=value;setCodes(value);},onError:message=>assert.equal(message,'')});}
 try{
  await act(async()=>root.render(h(Harness)));
  const potato=[...host.querySelectorAll('.farm-crop-families button')].find(b=>b.textContent==='감자');await act(async()=>potato.click());
  assert.ok(host.querySelector('[aria-label="감자 세부 품목"]'));assert.equal(host.querySelectorAll('.farm-crop-detail-options input').length,3);
  await act(async()=>host.querySelector('.farm-crop-select-all input').click());assert.equal(selected.length,3);
  await act(async()=>host.querySelector('.farm-crop-select-all input').click());assert.deepEqual(selected,['FT01060100060100']);
  assert.ok(host.querySelector('[aria-label="사과 삭제"]'));
 }finally{await act(async()=>root.unmount());host.remove();}
});
