import assert from "node:assert/strict";
import {test,after} from "node:test";
import {installDom,viteServer,click} from "./farm-login-support.mjs";
installDom();
const React=await import("react");
const {createRoot}=await import("react-dom/client");
const {act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {default:LiveAutoDemo}=await vite.ssrLoadModule("/src/app/demo/LiveAutoDemo.tsx");
const {demoFrameReady}=await vite.ssrLoadModule("/src/app/demo/liveDemoDom.ts");

test("only the current same-origin demo frame can exit to a supported app",async()=>{
 const container=document.createElement("div");document.body.append(container);const root=createRoot(container);
 const destinations=[];
 try{
  await act(async()=>root.render(h(LiveAutoDemo,{onClose:()=>{},onNavigate:destination=>destinations.push(destination)})));
  const speed=container.querySelector('select[aria-label="시연 재생 속도"]');
  assert.equal(container.querySelector('.live-tour-speed-value').textContent,'2배속');
  await act(async()=>{speed.value='3';speed.dispatchEvent(new window.Event('change',{bubbles:true}));});
  assert.equal(container.querySelector('.live-tour-speed-value').textContent,'3배속');
  const frame=container.querySelector("iframe");
  const send=(origin,source,destination)=>act(async()=>window.dispatchEvent(new window.MessageEvent("message",{origin,source,data:{type:"wonday-demo-exit",destination}})));
  await send("https://untrusted.example",frame.contentWindow,"insurance");
  await send(location.origin,window,"insurance");
  await send(location.origin,frame.contentWindow,"unsupported");
  assert.deepEqual(destinations,[]);
  for(const app of ["home","farm","insurance","banking","global"])await send(location.origin,frame.contentWindow,app);
  assert.deepEqual(destinations,["home","farm","insurance","banking","global"]);
 }finally{await act(async()=>root.unmount());container.remove();}
});

test("next waits for the current frame listener, performs each paused action once, and pauses at the next step",async()=>{
 const container=document.createElement("div");document.body.append(container);
 const root=createRoot(container);let first=0,second=0;
 const button=text=>[...container.querySelectorAll("button")].find(el=>el.textContent===text||el.getAttribute("aria-label")===text);
 const settle=ms=>act(async()=>{await new Promise(resolve=>setTimeout(resolve,ms));});
 try{
  await act(async()=>root.render(h(LiveAutoDemo,{onClose:()=>{}})));
  await act(async()=>click(button("일시정지")));
  const frame=container.querySelector("iframe"),doc=frame.contentDocument;
  doc.open();doc.write('<html><body><div class="studio-links"><button>도농인력중개플랫폼</button></div><nav class="bottom-nav"><button>공고 등록</button></nav></body></html>');doc.close();
  doc.documentElement.dataset.autoDemoFrame="true";
  for(const item of doc.querySelectorAll("button")){
   item.getClientRects=()=>[{}];item.scrollIntoView=()=>{};
  }
  doc.querySelector(".studio-links button").onclick=()=>{first++;};
  doc.querySelector(".bottom-nav button").onclick=()=>{second++;};
  assert.equal(demoFrameReady(doc,0),false);
  await act(async()=>click(button("다음 단계")));
  await settle(200);
  assert.equal(first,0,"no click before the iframe navigation listener is installed");
  assert.match(container.querySelector('[role="status"] small').textContent,/^1 \/ /);
  doc.documentElement.dataset.autoDemoReady="true";
  assert.equal(demoFrameReady(doc,1),false,"previous-session documents are rejected");
  for(let i=0;i<60&&!button("계속 재생");i++)await settle(25);
  assert.equal(first,1);assert.equal(second,0);
  assert.match(container.querySelector('[role="status"] small').textContent,/^2 \/ /);
  assert.ok(button("계속 재생"));
  await act(async()=>click(button("다음 단계")));
  for(let i=0;i<60&&!button("계속 재생");i++)await settle(25);
  assert.equal(first,1);assert.equal(second,1);
  assert.match(container.querySelector('[role="status"] small').textContent,/^3 \/ /);
  assert.ok(button("계속 재생"));
 }finally{await act(async()=>root.unmount());container.remove();}
});

test("previous reuses the completed scene immediately without resetting the iframe",async()=>{
 const container=document.createElement("div");document.body.append(container);const root=createRoot(container);
 const settle=ms=>act(async()=>{await new Promise(resolve=>setTimeout(resolve,ms));});
 const button=label=>container.querySelector(`button[aria-label="${label}"]`);
 try{
  await act(async()=>root.render(h(LiveAutoDemo,{onClose:()=>{}})));
  await act(async()=>click([...container.querySelectorAll('button')].find(b=>b.getAttribute('aria-label')==='일시정지')));
  const frame=container.querySelector('iframe'),source=frame.getAttribute('src'),doc=frame.contentDocument;
  doc.open();doc.write('<html><body><div class="studio-links"><button>도농인력중개플랫폼</button></div></body></html>');doc.close();
  doc.documentElement.dataset.autoDemoFrame='true';doc.documentElement.dataset.autoDemoReady='true';
  const target=doc.querySelector('button');target.getClientRects=()=>[{}];target.scrollIntoView=()=>{};
  await act(async()=>click(button('다음 단계')));
  for(let i=0;i<80&&button('이전 단계').disabled;i++)await settle(25);
  assert.equal(button('이전 단계').disabled,false);
  const messages=[];frame.contentWindow.postMessage=message=>messages.push(message);
  await act(async()=>click(button('이전 단계')));
  assert.equal(container.querySelector('iframe'),frame);
  assert.equal(frame.getAttribute('src'),source);
  assert.deepEqual(messages,[], 'already completed scene needs neither replay nor reset');
  assert.equal(doc.documentElement.dataset.autoDemoReady,'true');
  assert.equal(button('이전 단계').disabled,true);
  assert.ok([...container.querySelectorAll('button')].some(b=>b.getAttribute('aria-label')==='계속 재생'));
 }finally{await act(async()=>root.unmount());container.remove();}
});
