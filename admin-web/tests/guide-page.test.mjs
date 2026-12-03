import assert from "node:assert/strict";
import {after,test} from "node:test";
import {installDom,installFetch,click,flush,viteServer} from "./support.mjs";
installDom(); const {act,createElement:h}=await import("react"); const {createRoot}=await import("react-dom/client");
const vite=await viteServer();after(()=>vite.close());const {default:App}=await vite.ssrLoadModule("/src/App.tsx");
test("가이드는 운영 관리 다음 메뉴이며 전체 문서·표·목차를 표시하고 API를 호출하지 않음",async()=>{
 const fx=installFetch();history.replaceState(null,"","/?preview=0#guide");
 const container=document.createElement("div");document.body.append(container);const root=createRoot(container);
 try {
  await act(async()=>{root.render(h(App));await flush();});
  const menu=[...container.querySelectorAll('[aria-label="관리자 메뉴"] button')];
  const guide=menu.findIndex(button=>button.textContent.includes("가이드"));
  assert.equal(menu[guide-2].textContent,"운영 관리");assert.equal(menu[guide].getAttribute("aria-current"),"page");
  const document=container.querySelector(".model-guide-document");assert.ok(document);
  for(const text of ["날씨보험 모델 유지보수 가이드","작성 기준일: 2026년 12월 3일","FrozenECOD_training_frozen_v1","고용주가 선택한 사유의 지수만 계산","139,000원","11,600원","11,400원","L_price(W)=(1-Z)×B_upper(W)","1.9 인하·인상·수시 검토","2.5 채택과 상품 반영","3.6 검증 후에도 개선되지 않으면 교체하지 않는다","4.3 계약별 버전과 복구","프로젝트에서 확인한 기준 파일","weather-observation-storage.md"])assert.ok(document.textContent.includes(text),text);
  const headings=[...document.querySelectorAll(".model-guide-body h3")];
  assert.equal(headings.length,6);
  headings.forEach((heading,index)=>assert.ok(heading.textContent.startsWith(`${index}. `)));
  assert.deepEqual([...container.querySelectorAll(".model-guide-contents nav button")].map(button=>button.textContent.replace(/\s/g,"")),headings.map(heading=>heading.textContent.replace(/\s/g,"")));
  assert.ok(document.querySelectorAll("table").length>=6);assert.equal(fx.calls.length,0);
  assert.equal(container.querySelector(".management-summary"),null);
  assert.ok(container.querySelector(".sidebar .model-guide-contents"));
  assert.equal(container.querySelector(".model-guide-layout .model-guide-contents"),null);
  const viewport=container.querySelector(".guide-contents-viewport");
  Object.defineProperty(viewport,"clientHeight",{get:()=>container.querySelector('[aria-label="목차 위로 이동"]').style.visibility==="visible"?80:100});Object.defineProperty(viewport,"scrollHeight",{value:600});
  const positions=[];viewport.scrollTo=options=>{positions.push(options.top);viewport.scrollTop=Math.min(viewport.scrollHeight-viewport.clientHeight,options.top);viewport.dispatchEvent(new Event("scroll"));};
  await act(async()=>{viewport.dispatchEvent(new Event("scroll"));await flush();});
  const down=container.querySelector('[aria-label="목차 아래로 이동"]');const up=container.querySelector('[aria-label="목차 위로 이동"]');
  assert.equal(down.style.visibility,"visible");assert.equal(up.style.visibility,"hidden");
  await act(async()=>{click(down);await flush();});assert.equal(positions.at(-1),600);assert.equal(viewport.scrollTop+viewport.clientHeight,viewport.scrollHeight);assert.equal(up.style.visibility,"visible");assert.equal(down.style.visibility,"hidden");
  await act(async()=>{click(up);await flush();});assert.equal(positions.at(-1),0);assert.equal(up.style.visibility,"hidden");
  const target=container.querySelectorAll('.model-guide-contents nav button')[1];let scrolled=false;
  const id=[...container.querySelectorAll('.model-guide-body h3')][1].id;
  const element=container.querySelector('#'+id);element.scrollIntoView=()=>{scrolled=true;};
  await act(async()=>{click(target);await flush();});
  assert.equal(location.hash,"#guide");assert.equal(scrolled,true);assert.equal(target.getAttribute("aria-current"),"location");
  await act(async()=>{location.hash="#stations";window.dispatchEvent(new HashChangeEvent("hashchange"));await flush();});
  assert.equal(container.querySelector(".model-guide-contents"),null);
 }finally{await act(async()=>root.unmount());container.remove();}
});

