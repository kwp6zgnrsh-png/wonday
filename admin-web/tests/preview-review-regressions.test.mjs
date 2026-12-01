import {contractsFromCases} from "./preview-presenter-fixtures.mjs";
import assert from "node:assert/strict";
import {test,after} from "node:test";
import {createElement} from "react";
import {renderToStaticMarkup} from "react-dom/server";
import {JSDOM} from "jsdom";
import {createServer} from "vite";
globalThis.window={location:new URL("http://localhost:5174/?preview=1#contracts")};
const vite=await createServer({server:{middlewareMode:true,ws:false},appType:"custom",logLevel:"error"});after(()=>vite.close());
const {initialCases,transitionCases,receiptNumber,canApprove,canAnalyze}=await vite.ssrLoadModule("/tests/legacy-workflow-fixtures.ts");
const {Contracts,Reviews,Payments}=await vite.ssrLoadModule("/src/pages/CustomerOperations.tsx");
const {default:ReviewProgress}=await vite.ssrLoadModule("/src/components/ReviewProgress.tsx");
const at="2026-12-01T02:00:00Z";
const move=(cases,id,action,reason)=>transitionCases(cases,id,action,reason,at);
const render=(Component,props)=>new JSDOM(renderToStaticMarkup(createElement(Component,{navigate:()=>{},act:()=>{},contracts:contractsFromCases(props.cases ?? []),...props}))).window.document;
const button=(doc,text)=>[...doc.querySelectorAll("button")].find(b=>b.textContent===text);

test("108-1은 새 차수 산정 준비 전 승인 불가, 준비 후 승인과 모의 지급까지 진행",()=>{
 let cases=move(initialCases(),108,"REJECT","취소 확인서 보완");
 cases=move(cases,108,"RESUBMIT","취소 확인서 제출");
 let item=cases.find(i=>i.claim.id===108);
 assert.equal(receiptNumber(item),"108-1");assert.equal(item.assessment,null);assert.equal(canApprove(item),false);
 assert.ok(button(render(Reviews,{cases,selected:108}),"새 차수 예시 분석 결과 준비"));
 assert.equal(button(render(Reviews,{cases,selected:108}),"승인 검토").disabled,true);
 assert.equal(move(cases,108,"APPROVE","승인").find(i=>i.claim.id===108).stage,"REVIEWING");
 cases=move(cases,108,"ANALYZE","보완 자료 확인");item=cases.find(i=>i.claim.id===108);
 assert.equal(item.assessment.amount,72000);assert.equal(canApprove(item),true);
 assert.equal(button(render(Reviews,{cases,selected:108}),"승인 검토").disabled,false);
 assert.equal(move(cases,108,"ANALYZE","중복").find(i=>i.claim.id===108).history.length,item.history.length);
 const progress=render(ReviewProgress,{item,open:()=>{}});
 assert.ok(progress.querySelectorAll(".review-step-time")[2].getAttribute("datetime")===at);
 assert.equal(progress.querySelectorAll(".review-step-description")[3].textContent,"담당자 검토 대기");
 cases=move(cases,108,"APPROVE","새 차수 결과 승인");
 assert.ok(render(Payments,{cases,selected:108}).body.textContent.includes("108-1"));
 cases=move(cases,108,"PAY","대상 금액 확인");item=cases.find(i=>i.claim.id===108);
 assert.equal(item.stage,"PAID");assert.equal(receiptNumber(item),"108-1");assert.equal(item.claim.contractId,208);
});

test("자료 미준비나 미재접수 접수에는 새 차수 산정을 허용하지 않음",()=>{
 const initial=initialCases();assert.equal(canAnalyze(initial.find(i=>i.claim.id===108)),false);
 const cases=move(move(initial,107,"REJECT","보완"),107,"RESUBMIT","제출");
 const item=cases.find(i=>i.claim.id===107);assert.equal(canAnalyze(item),false);
 assert.equal(move(cases,107,"ANALYZE","자료 없음").find(i=>i.claim.id===107),item);
});

test("김하루 반려·재접수는 이로운의 표 행과 상세 번호·상태·이력에 영향을 주지 않음",()=>{
 const initial=initialCases();
 const row=cases=>[...render(Contracts,{cases,selected:null}).querySelectorAll("tbody tr")].find(tr=>tr.textContent.includes("이로운")).textContent;
 const detail=cases=>[...render(Reviews,{cases,selected:106}).querySelectorAll(".review-tracking-row, .review-page")].map(el=>el.textContent).join("");
 const baselineRow=row(initial), baselineDetail=detail(initial);
 let cases=move(initial,108,"REJECT","김하루 전용 사유");
 assert.equal(row(cases),baselineRow);assert.equal(detail(cases),baselineDetail);
 cases=move(cases,108,"RESUBMIT","김하루 전용 보완");
 assert.equal(row(cases),baselineRow);assert.equal(detail(cases),baselineDetail);
 assert.ok(!detail(cases).includes("김하루 전용"));assert.ok(!row(cases).includes("106-1"));
});

test("107-2 심사 상세에서 원접수와 1차의 반려 사유·처리시각을 구분해 확인",()=>{
 let cases=move(initialCases(),107,"REJECT","사유 A: 취소 확인서");
 cases=move(cases,107,"RESUBMIT","1차 보완");
 cases=transitionCases(cases,107,"REJECT","사유 B: 근무 조건","2026-12-02T02:00:00Z");
 cases=transitionCases(cases,107,"RESUBMIT","2차 보완","2026-12-03T02:00:00Z");
 const doc=render(Reviews,{cases,selected:107});const entries=[...doc.querySelectorAll('[aria-label="차수별 반려 이력"] li')];
 assert.equal(entries.length,2);
 assert.equal(entries[0].querySelector("strong").textContent,"접수 #107");assert.equal(entries[0].querySelector("p").textContent,"사유 A: 취소 확인서");
 assert.equal(entries[1].querySelector("strong").textContent,"접수 #107-1");assert.equal(entries[1].querySelector("p").textContent,"사유 B: 근무 조건");
 assert.equal(entries[0].querySelector("time").dateTime,at);assert.equal(entries[1].querySelector("time").dateTime,"2026-12-02T02:00:00Z");
 assert.ok(doc.body.textContent.includes("107-2"));
});

