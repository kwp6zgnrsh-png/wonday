import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test,after } from "node:test";
import { installDom,viteServer,flush,click,setInput } from "./farm-login-support.mjs";
installDom();
document.documentElement.dataset.autoDemoFrame="true";
const React=await import("react"),{createRoot}=await import("react-dom/client");
const {act,createElement:h}=React;
const vite=await viteServer();after(()=>vite.close());
const {createDemoBackend,createDemoStorage}=await vite.ssrLoadModule("/src/app/demo/demoEnvironment.ts");
const {liveDemoSteps,demoAppProgress,previousDemoPlan}=await vite.ssrLoadModule("/src/app/demo/liveDemoSteps.ts");
const {queryDemoElements}=await vite.ssrLoadModule("/src/app/demo/liveDemoDom.ts");
const {default:App}=await vite.ssrLoadModule("/src/app/App.tsx");
test("app progress tracks returns, previous steps and completion on both routes",()=>{
 for(const route of ["automatic","manual"]){
  const steps=liveDemoSteps(route);
  assert.ok(steps.every(step=>step.app));
  const banking=steps.findIndex(step=>step.app==="banking");
  const cancellation=steps.findIndex(step=>step.data==="cancel");
  const progress=demoAppProgress(steps,banking);
  assert.equal(progress.find(app=>app.id==="banking").active,true);
  for(const id of ["farm","insurance"]){const app=progress.find(app=>app.id===id);assert.equal(app.completed,app.total);}
  assert.ok(demoAppProgress(steps,cancellation).every(app=>app.completed===app.total));
  const insuranceStart=steps.findIndex(step=>step.app==="insurance");
  assert.equal(demoAppProgress(steps,insuranceStart).find(app=>app.id==="farm").completed,insuranceStart);
  assert.equal(demoAppProgress(steps,insuranceStart-1).find(app=>app.id==="farm").completed,insuranceStart-1);
  assert.equal(demoAppProgress(steps,cancellation).find(app=>app.id==="farm").active,true);
  assert.equal(demoAppProgress(steps,banking-1).find(app=>app.id==="insurance").active,true);
  assert.ok(demoAppProgress(steps,steps.length-1,true).every(app=>!app.active&&app.completed===app.total));
 }
});

test("demo product and premium payment match the confirmed annual product",async()=>{
 const confirmed=JSON.parse(readFileSync(new URL("../../insurance-api/docs/annual-project-product.json",import.meta.url),"utf8"));
 const backend=createDemoBackend();
 const products=await (await backend.fetch("/api/insurance/products")).json();
 assert.deepEqual(products[0].premiumTerms,confirmed.premium);
 const payments=JSON.parse(createDemoStorage().getItem("wonday-premium-samples"));
 assert.equal(payments[0].installments.monthlyPremium,confirmed.premium.installments.regularAmount);
 assert.equal(payments[0].installments.totalInstallments,confirmed.premium.installments.count);
});

test("demo backend is fail-closed for unknown reads and writes",async()=>{
 const backend=createDemoBackend();
 for(const method of ["GET","POST","PUT","DELETE"]) {
  const response=await backend.fetch("/api/unknown-live-resource",{method});
  assert.equal(response.status,404);
  assert.equal((await response.json()).code,"DEMO_ENDPOINT_NOT_CONFIGURED");
 }
});

for(const [route,startApp] of [["automatic","farm"],["manual","farm"],["automatic","insurance"],["automatic","banking"]])test(`${route} tour from ${startApp} uses existing App screens and actual controls throughout`,async()=>{
 const previousFetch=globalThis.fetch;let backend=createDemoBackend(startApp==="farm"?"EMPLOYER":"WORKER",startApp);const requests=[];
 globalThis.fetch=(input,init)=>{requests.push({url:String(input),method:init?.method??"GET"});return backend.fetch(input,init);};
 const container=document.createElement("div");document.body.append(container);let root=createRoot(container);
 const render=async()=>{await act(async()=>root.render(h(App)));await act(async()=>flush(18));};
 const settle=async()=>{await act(async()=>flush(18));};
 try{
  localStorage.setItem("wonday-premium-samples",createDemoStorage().getItem("wonday-premium-samples"));
  await render();
  if(startApp!=="farm"){await act(async()=>window.dispatchEvent(new window.MessageEvent("message",{origin:location.origin,source:window,data:{type:"wonday-demo-navigate",destination:startApp}})));await settle();}
  const tour=liveDemoSteps(route); const start=tour.findIndex(step=>step.app===startApp);
  for(const [index,step] of tour.entries()){
   if(index<start)continue;
   if(step.role){await act(async()=>root.unmount());container.replaceChildren();backend=createDemoBackend("WORKER");root=createRoot(container);await render();continue;}
   if(step.data) {
    if(step.data==="created")backend.state.created=true;
    if(step.data==="cancel")backend.state.cancelled=true;
    if(step.data==="paid")backend.state.paid=true;
    if(step.data==="manual")backend.state.manual=true;
   }
   if(step.destination){
    await act(async()=>window.dispatchEvent(new window.MessageEvent("message",{origin:location.origin,source:window,data:{type:"wonday-demo-navigate",destination:step.destination}})));
    await settle();continue;
   }
   let element;
   for(let attempt=0;attempt<120&&!element;attempt++) {
    element=queryDemoElements(container,step.selector).find(el=>!el.closest('[hidden]')&&!el.disabled&&(!step.text||el.textContent.replace(/\s+/g," ").trim().includes(step.text)));
    if(!element)await act(async()=>{await new Promise(r=>setTimeout(r,25));});
   }
   assert.ok(element,`step ${index+1}: ${step.title} (${step.selector} / ${step.text??""})\n${container.textContent.slice(-1600)}`);
   if(step.action!=="view"&&step.action!=="scroll")await act(async()=>{if(step.action==="fill"){if(element.tagName==="SELECT"){element.value=step.value;element.dispatchEvent(new window.Event("change",{bubbles:true}));}else setInput(element,step.value);}else click(element);});
   await settle();
  }
  assert.equal(backend.state.applied,true,"actual application hook submitted to mock API");
  assert.equal(requests.filter(r=>r.method==="POST"&&r.url==="/api/farm/job-postings").length,0,"registration is a scrolling overview, with no submission");
  assert.equal(liveDemoSteps(route).filter(step=>step.action==="scroll").length,2);
  assert.equal(backend.state.enrolled,true,"actual enrollment hook submitted to mock API");
  if(startApp!=="banking") {
   assert.equal(backend.state.premiumPaid,true,"actual premium payment hook submitted to isolated demo API");
   assert.equal(requests.filter(r=>r.method==="POST"&&r.url==="/api/insurance/contracts/9001/premium-payments/1").length,1);
  }
  assert.equal(backend.state.paid,true);
  assert.equal(backend.state.notificationRead,true,"deposit notification is marked read");
  const receipt=queryDemoElements(document,'.transfer-detail-receipt')[0];
  assert.ok(receipt,"notification opens deposit details");
  assert.match(receipt.textContent,/WONDAY 보험금/);
  assert.match(receipt.textContent,/28,460/);
  assert.equal(requests.filter(r=>r.method==="POST"&&r.url.includes('/notifications/')&&r.url.endsWith('/read')).length,1);
 }finally{await act(async()=>root.unmount());container.remove();globalThis.fetch=previousFetch;localStorage.clear();}
});

test("previous from insurance or banking restores from that app even when the full tour started in farm",()=>{
 for(const route of ["automatic","manual"]){
  const steps=liveDemoSteps(route);
  for(const app of ["insurance","banking"]){
   const start=steps.findIndex(step=>step.app===app);
   assert.deepEqual(previousDemoPlan(steps,start),{app,start,target:null});
   assert.deepEqual(previousDemoPlan(steps,start+2),{app,start,target:start+1});
   assert.ok(steps.slice(start,start+2).every(step=>step.app===app));
  }
 }
});
test("playback clock remains paused and resumes the same pending action without restarting",async()=>{
 const {playbackDelay}=await vite.ssrLoadModule("/src/app/demo/demoPlayback.ts");
 const controller=new AbortController();let running=false,completed=0;
 const pending=playbackDelay(60,controller.signal,()=>({running,speed:1})).then(()=>completed++);
 await new Promise(resolve=>setTimeout(resolve,100));assert.equal(completed,0);
 running=true;await pending;assert.equal(completed,1);
 running=false;const aborted=playbackDelay(60,controller.signal,()=>({running,speed:1}));
 controller.abort();await assert.rejects(aborted,{name:"AbortError"});
});
