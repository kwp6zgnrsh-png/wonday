// 실행 중인 로컬 Vite → Spring Boot → MySQL의 실제 연결을 확인한다.
// 전용 SQL 데이터만 변경하며 쿠키·CSRF·DB 비밀번호는 출력하지 않는다.
import assert from "node:assert/strict";
import { createServer } from "vite";
import { mkdir,writeFile } from "node:fs/promises";
const origin="http://127.0.0.1:5197", nativeFetch=globalThis.fetch, cookies=new Map();
globalThis.window={location:new URL(origin+"/#contracts")};
globalThis.fetch=async(input,init={})=>{
  const headers=new Headers(init.headers);if(cookies.size)headers.set("Cookie",[...cookies].map(([name,value])=>`${name}=${value}`).join("; "));
  const response=await nativeFetch(new URL(input,origin),{...init,headers});
  for(const cookie of response.headers.getSetCookie()){const first=cookie.split(";",1)[0],equal=first.indexOf("=");cookies.set(first.slice(0,equal),first.slice(equal+1));}
  return response;
};
const vite=await createServer({server:{middlewareMode:true,ws:false},appType:"custom",logLevel:"error"});
try {
  const api=await vite.ssrLoadModule("/src/api/adminWorkspaceApi.ts"),auth=await vite.ssrLoadModule("/src/api/adminClaimApi.ts"),weather=await vite.ssrLoadModule("/src/api/adminWeatherApi.ts"),dashboard=await vite.ssrLoadModule("/src/api/adminDashboardApi.ts");
  const signal=new AbortController().signal,admin=await auth.getAdminIdentity(signal);
  assert.equal(admin.role,"ADMIN");
  const customers=await api.loadAdminPage("customers",undefined,signal),contracts=await api.loadAdminPage("contracts",undefined,signal),claims=await api.loadAdminPage("claims",undefined,signal);
  assert.equal(customers.items.length,10);assert.equal(contracts.items.length,9);assert.equal(claims.items.length,8);
  assert.ok(customers.items.every(row=>row.customer.name.includes("로컬")));
  assert.ok(contracts.items.some(row=>row.related.length===0),"접수가 없는 계약 보존");
  const signupOnly=customers.items.find(row=>row.customer.name.startsWith("조다은"));
  const profile=await api.loadSelection("customers",signupOnly.id,signal);assert.equal(profile.contracts.length,0);assert.equal(profile.related.length,0);
  const stations=await weather.getWeatherStations(signal),jobs=await api.loadAdminPage("weather",undefined,signal);
  assert.equal(stations.length,24);assert.equal(jobs.items.length,1);
  const job=await api.loadSelection("weather",jobs.items[0].id,signal);assert.equal((await api.loadWeatherEvidence(job.job.source,signal)).attempts.length,1);
  const selected=claims.items.find(row=>row.item.stage==="REVIEWING");assert.ok(selected,"반려 저장 검증 대상");
  const before=await api.loadSelection("claims",selected.id,signal);assert.ok(before.item.source.work.agreedWorkGroupId);assert.ok(before.item.source.weatherStation);
  const reason="로컬 실제 연결 검증: 취소 확인서 보완 필요";
  await api.rejectAdminClaim(selected.id,reason,admin.id,signal,before.item.source.claim.updatedAt);
  const after=await api.loadSelection("claims",selected.id,signal);assert.equal(after.item.stage,"REJECTED");assert.ok(after.item.history.some(entry=>entry.reason===reason));
  const persisted=await api.loadSelection("claims",selected.id,signal);assert.equal(persisted.item.stage,"REJECTED");
  const summary=await dashboard.getAdminDashboard(7,signal);assert.equal(summary.customerCount,10);assert.equal(summary.contracts.total,9);assert.equal(summary.claims.total,8);
  const result={database:"insurance_admin_preview_verify",origin,customers:customers.items.length,contracts:contracts.items.length,claims:claims.items.length,stations:stations.length,weatherJobs:jobs.items.length,
    signupOnlyMemberId:signupOnly.id,noClaimContracts:contracts.items.filter(row=>row.related.length===0).length,rejectedClaimId:selected.id,rejectionPersisted:true,claimStates:summary.claims.byStatus};
  await mkdir("../logs",{recursive:true});await writeFile("../logs/admin-preview-local-verification.json",JSON.stringify(result,null,2)+"\n");
  console.log(JSON.stringify(result,null,2));
} finally {globalThis.fetch=nativeFetch;await vite.close();}
