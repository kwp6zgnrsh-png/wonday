import assert from "node:assert/strict";
import {after,afterEach,beforeEach,test} from "node:test";
import {empty,installFetch,json,viteServer} from "./support.mjs";
const vite=await viteServer();after(()=>vite.close());const {getActivityLogs}=await vite.ssrLoadModule("/src/api/adminActivityApi.ts");
const filters={scope:"ALL",targetId:"",actorId:"",fromDate:"",toDate:""};
const base="/api/insurance/admin/activity-logs?scope=ALL&limit=20";
const row={id:"CLAIM:2",scope:"CLAIM",sourceId:2,occurredAt:"2026-12-03T09:00:00.123456+09:00",finishedAt:null,actorId:7,actorName:"관리자",action:"REJECT",targetId:108,contractId:208,targetLabel:"접수 #108",fromStatus:"REVIEWING",toStatus:"REJECTED",reason:"서류 보완",outcome:"SUCCESS"};
let fx;const original=globalThis.fetch;beforeEach(()=>{fx=installFetch();});afterEach(()=>{globalThis.fetch=original;});
test("서버 저장 로그 조회는 조건·커서·세션을 보내고 GET만 사용",async()=>{
 const cursor=Buffer.from("2026-12-03T00:00:00.123456|0|3").toString("base64url");
 const expected="/api/insurance/admin/activity-logs?scope=CLAIM&limit=20&targetId=108&actorId=7&fromDate=2026-12-03&toDate=2026-12-03&cursor="+cursor;
 fx.on("GET",expected,json(200,{items:[row],hasMore:false,nextCursor:null}));
 const data=await getActivityLogs({...filters,scope:"CLAIM",targetId:"108",actorId:"7",fromDate:"2026-12-03",toDate:"2026-12-03"},cursor,new AbortController().signal);
 assert.equal(data.items[0].reason,"서류 보완");assert.equal(fx.calls[0].method,"GET");assert.equal(fx.calls[0].init.credentials,"same-origin");assert.equal(fx.calls[0].init.cache,"no-store");
});
test("같은 밀리초의 마이크로초 순서와 구분별 ID를 보존",async()=>{
 fx.on("GET",base,json(200,{items:[{...row,sourceId:1,id:"CLAIM:1"},{...row,occurredAt:"2026-12-03T09:00:00.123455+09:00"}],hasMore:false,nextCursor:null}));
 assert.equal((await getActivityLogs(filters,null,new AbortController().signal)).items.length,2);
});
test("역순·중복·반복 커서·잘못된 필수 필드·조건 밖 응답은 거부",async()=>{
 for(const data of [
  {items:[row,row],hasMore:false,nextCursor:null},
  {items:[{...row,sourceId:1,id:"CLAIM:1"},row],hasMore:false,nextCursor:null},
  {items:[{...row,occurredAt:"broken"}],hasMore:false,nextCursor:null},
  {items:[{...row,actorId:-1}],hasMore:false,nextCursor:null},
  {items:[row],hasMore:true,nextCursor:null},
  {items:[],hasMore:true,nextCursor:"cursor"},
 ]){fx.on("GET",base,json(200,data));await assert.rejects(getActivityLogs(filters,null,new AbortController().signal));}
});
test("불완전한 조건은 요청 전 차단하고 서버 권한 오류는 유지",async()=>{
 for(const changed of [{targetId:"0"},{actorId:"1e3"},{fromDate:"2026-12-04",toDate:"2026-12-03"}])await assert.rejects(getActivityLogs({...filters,...changed},null,new AbortController().signal));
 assert.equal(fx.calls.length,0);
 for(const status of [401,403]){fx.on("GET",base,empty(status));await assert.rejects(getActivityLogs(filters,null,new AbortController().signal),error=>error.status===status);}
});
