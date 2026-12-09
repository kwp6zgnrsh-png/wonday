import fixtures from "./demoFixtures.json";

export type DemoRole = "EMPLOYER" | "WORKER";
export function createDemoBackend(initialRole: DemoRole = "EMPLOYER", startApp = "farm") {
  const state = { role: initialRole, applied: startApp !== "farm", enrolled: startApp === "banking", cancelled: false, paid: false, notificationRead: false, premiumPaid: false, manual: false, created: initialRole === "WORKER", linked: true };
  const now = new Date().toISOString();
  const next = new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10);
  const data = JSON.parse(JSON.stringify(fixtures).replaceAll("2026-12-20", next)) as typeof fixtures;
  const worker = { id: 1001, name: "김하루", role: "WORKER", nationalityType: "DOMESTIC" };
  const employer = { id: 2002, name: "초록농장", role: "EMPLOYER", nationalityType: "DOMESTIC" };
  const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status, headers: { "Content-Type": "application/json" } });
  const accountRef = "20000000-0000-4000-8000-000000001001";
  const transactionRef = "30000000-0000-4000-8000-000000001001";
  const notificationRef = "40000000-0000-4000-8000-000000001001";
  const depositAmount = data.productDetail.payoutRules.amounts[0];
  const deposit = () => ({entryId:1,transactionRef,transactionType:"INSURANCE_PAYOUT",amountSigned:depositAmount,currency:"KRW",depositorName:"WONDAY 보험금",recordedAt:now});
  const empty = () => new Response(null, { status: 204 });
  const fetch: typeof globalThis.fetch = async (input, init) => {
    const url = new URL(typeof input === "string" ? input : input instanceof URL ? input.href : input.url, "http://demo.local");
    const path = url.pathname, method = init?.method ?? (input instanceof Request ? input.method : "GET");
    if (init?.signal?.aborted) throw new DOMException("Aborted", "AbortError");
    const body = () => typeof init?.body === "string" ? JSON.parse(init.body) : {};
    if (path === "/api/wonbank/auth/me") return json({ customerRef:"10000000-0000-4000-8000-000000001001",loginId:"wonday-demo",name:worker.name,phone:"01000000000",customerType:"INDIVIDUAL",nationalityType:"DOMESTIC",identityType:"RESIDENT_REGISTRATION_NUMBER" });
    if (path === "/api/wonbank/accounts") return json(state.paid ? [{accountRef,bankCode:"020",maskedAccountNumber:"1002-***-001001",accountType:"DEMAND_DEPOSIT",currency:"KRW",balance:depositAmount,status:"ACTIVE"}] : []);
    if (path === "/api/wonbank/notifications/unread-count") return json({unreadCount:state.paid && !state.notificationRead ? 1 : 0});
    if (path === "/api/wonbank/notifications") return json({notifications:state.paid && !(url.searchParams.get("unreadOnly")==="true" && state.notificationRead) ? [{notificationRef,accountRef,transactionRef,transactionType:"INSURANCE_PAYOUT",amountSigned:depositAmount,currency:"KRW",recordedAt:now,createdAt:now,readAt:state.notificationRead?now:null}] : [],nextCursor:null,hasNext:false});
    if (path === "/api/wonbank/notifications/"+notificationRef+"/read" && method === "POST" && state.paid) { state.notificationRead=true; return json({notificationRef,readAt:now}); }
    if (path === "/api/wonbank/accounts/"+accountRef+"/transactions") return json({transactions:state.paid?[deposit()]:[],nextCursor:null,hasNext:false});
    if (path.endsWith("/auth/me")) return json(path.includes("/insurance/") ? worker : state.role === "EMPLOYER" ? employer : worker);
    if (path.endsWith("/auth/csrf")) return json({ headerName: "X-CSRF-TOKEN", token: "isolated-demo-only" });
    if (path.endsWith("/auth/login") || path.endsWith("/auth/logout")) return empty();
    if (path === "/api/farm/job-search/options") return json(data.options);
    if (path === "/api/farm/job-postings/options") return json({ crops: data.options.crops, workTypes: [{ code: "0058", name: "수확" }] });
    if (path === "/api/farm/job-postings/mine") return json(state.created?{ ...data.mine, asOf: now }:{jobPostings:[],summary:{postingCount:0,recruitingPostingCount:0,applicantCount:0,pendingCount:0},asOf:now});
    if (path === "/api/farm/job-postings/calendar") {
      const month = url.searchParams.get("month") ?? next.slice(0,7), count = new Date(Number(month.slice(0,4)), Number(month.slice(5)), 0).getDate();
      return json({ month, asOf: now, postingCount: 1, days: Array.from({ length: count }, (_,i) => ({ workDate: `${month}-${String(i+1).padStart(2,"0")}`, postingCount: i + 1 === Number(next.slice(8)) ? 1 : 0 })) });
    }
    if (path === "/api/farm/job-postings" && method === "POST") {
      const request = body(); state.created = true;
      return json({ jobPostingId: 1, employerId: 2002, headcount: request.headcount, schedules: request.schedules.map((row: { workDate: string }, i: number) => ({ workScheduleId: 11+i, workDate: row.workDate, status: "OPEN" })) },201);
    }
    if (path === "/api/farm/job-postings") return json(data.listing);
    if (/\/job-postings\/1\/applications$/.test(path) && method === "POST") {
      state.applied = true;
      const request = body();
      return json({ jobPostingId: 1, applications: request.schedules.map((row: {workScheduleId: number; termsVersion: number}) => ({ applicationId: 101, workScheduleId: row.workScheduleId, applicationRound: 1, status: "PENDING", appliedAt: now, appliedTermsVersion: row.termsVersion })) },201);
    }
    if (/\/job-postings\/1\/schedules\/11\/applications$/.test(path)) return json(data.applicants);
    if (/\/job-postings\/1\/schedules\/11\/applications\/\d+$/.test(path)) return json({ ...data.applicants.items[0], appliedConditions: data.applicationDetail.appliedConditions, latestConditions: data.applicationDetail.latestConditions, changedFields: [], unavailableComparisonFields: [], comparisonComplete: true, assignment: null });
    if (path === "/api/farm/job-postings/1") return json(state.applied ? { ...data.detail, schedules: data.detail.schedules.map(row=>({...row,canApply:false,unavailableReason:"ALREADY_APPLIED"})) } : data.detail);
    if (path.endsWith("/search-region")) return json({ jobPostingId:1, workLocation:data.detail.workLocation, provinceCode:"41",districtCode:"41500",version:1,confirmedAt:now,source:"EMPLOYER" });
    if (path === "/api/farm/me/job-preferences") return json({ registered:false,version:0,updatedAt:null,regions:[],cropCodes:[],workGroupIds:[] });
    if (path === "/api/farm/me/favorites/summary") return json({ totalCount:0 });
    if (path === "/api/farm/me/favorites/status") return json({items:[{jobPostingId:1,available:true,favorite:false,version:0,favoritedAt:null,updatedAt:null}]});
    if (path.includes("/favorites")) return json(path.endsWith("/1") ? {jobPostingId:1,favorite:false} : {items:[],nextCursor:null,hasMore:false,totalCount:0});
    if (path.endsWith("/notifications/summary")) return json({ unreadCount:state.cancelled?1:0,totalCount:state.cancelled?1:0 });
    if (path.endsWith("/notifications")) return json({items:[],nextCursor:null,hasMore:false});
    if (path.endsWith("/applications/summary")) return json({ totalCount:state.applied||state.cancelled?1:0 });
    if (path === "/api/farm/me/applications") return json({ items:state.applied||state.cancelled?[{...data.application,applicationStatus:state.cancelled?"CANCELLED":"PENDING",displayStatus:state.cancelled?"CANCELLED":"PENDING",cancellationType:state.cancelled?"WORK_CANCELLED":null,assignmentId:state.cancelled?7001:null,cardSummary:{...data.application.cardSummary,source:state.cancelled?"AGREED":"LATEST",changeType:state.cancelled?"CANCELLED":null,reasonCode:state.cancelled?"WEATHER":null,weatherReasonCode:state.cancelled?"RAIN":null,effectiveAt:state.cancelled?now:null}}]:[],nextCursor:null,hasMore:false });
    if (path.endsWith("/insurance-status")) return json({ status:state.enrolled?"INSURED":"NOT_INSURED" });
    if (path === "/api/farm/me/banking/member-link") return json({linked:false,linkId:null,verifiedAccountRef:null,linkedAt:null,lastVerifiedAt:null});
    if (path === "/api/farm/me/banking/one-won-verifications/current") return json({exists:false,requestRef:null,status:null,verificationRef:null,requestedAt:null,expiresAt:null});
    if (path === "/api/farm/me/banking/salary-account") return json({configured:false,expired:false,purpose:state.role==="EMPLOYER"?"SALARY_PAYMENT":"SALARY_RECEIVE",version:0,accountRef:null,grantRef:null,consentVersion:null,expiresAt:null,verifiedAt:null});
    if (path.endsWith("/salary-account")) return json({registered:false,version:0,bankCode:null,bankName:null,maskedAccountNumber:null,accountHolderName:null,updatedAt:null});
    if (path.endsWith("/resume")) return json({registered:false,version:0,summary:"",experience:"",vehicleOwnership:null,updatedAt:null});
    if (path === "/api/insurance/products") return json([data.product]);
    if (path === `/api/insurance/products/${data.product.id}`) return json(data.productDetail);
    if (path === "/api/insurance/platform/link") {
      if (method === "POST") state.linked=true;
      return json(state.linked ? data.linked : data.unlinked);
    }
    if (path === "/api/insurance/contracts" && method === "POST") { state.enrolled=true; return json(data.contract,201); }
    if (path === "/api/insurance/contracts") return json(state.enrolled?[data.contract]:[]);
    const premiumBill = () => ({billId:1,contractId:data.contract.id,installmentNumber:1,amount:data.product.premiumTerms.installments.regularAmount,currency:"KRW",dueAt:new Date(Date.now()-86400000).toISOString(),status:state.premiumPaid?"PAID":"READY",completedAt:state.premiumPaid?now:null});
    if (path === `/api/insurance/contracts/${data.contract.id}/premium-bills` && method === "GET") return json([premiumBill()]);
    if (path === `/api/insurance/contracts/${data.contract.id}/auto-payment` && method === "GET") return json({contractId:data.contract.id,enabled:false,enabledAt:null,disabledAt:null});
    if (path === `/api/insurance/contracts/${data.contract.id}/premium-payments/1` && method === "POST") {state.premiumPaid=true;return json(premiumBill());}
    if (/\/api\/insurance\/contracts\/\d+$/.test(path)) return json(data.contract);
    if (path === "/api/insurance/claims") return json(state.cancelled?[{...data.claim,status:state.paid?"PAID":"REVIEWING",openedVia:state.manual?"MANUAL":"AUTO"}]:[]);
    if (/\/api\/insurance\/claims\/\d+$/.test(path)) return json({...data.claimDetail,claim:{...data.claim,status:state.paid?"PAID":"REVIEWING",openedVia:state.manual?"MANUAL":"AUTO"}});
    // No request falls through to a live API, including unknown future write endpoints.
    return json({ code:"DEMO_ENDPOINT_NOT_CONFIGURED", message:"자동 시연에 등록되지 않은 요청입니다.",path },404);
  };
  return { state, fetch, workDate:next };
}

function memoryStorage(): Storage {
  const values = new Map<string,string>();
  return { get length(){return values.size;}, clear:()=>values.clear(), getItem:key=>values.get(key)??null,
    key:index=>[...values.keys()][index]??null, removeItem:key=>{values.delete(key);}, setItem:(key,value)=>{values.set(key,String(value));} };
}
export function installDemoEnvironment() {
  if (window.parent === window) throw new Error("자동 시연은 전용 프레임에서만 실행됩니다.");
  const role = new URLSearchParams(location.search).get("demoRole") === "WORKER" ? "WORKER" : "EMPLOYER";
  let backend = createDemoBackend(role, new URLSearchParams(location.search).get("demoStart") ?? "farm");
  const local=createDemoStorage();
  Object.defineProperty(window,"localStorage",{configurable:true,value:local});
  Object.defineProperty(window,"sessionStorage",{configurable:true,value:memoryStorage()});
  window.fetch = (input, init) => backend.fetch(input, init);
  // Authenticated banking previews must not connect to the live notification stream.
  window.EventSource = class extends EventTarget {
    readonly readyState=0; close() {}
  } as unknown as typeof EventSource;
  document.documentElement.dataset.autoDemoFrame="true";
  window.addEventListener("keydown",event=>{if(event.key==="Escape"){event.preventDefault();window.parent.postMessage({type:"wonday-demo-close"},location.origin);}});
  window.addEventListener("message",event=>{
    if(event.origin!==location.origin||event.source!==window.parent||event.data?.type!=="wonday-demo-data")return;
    if(event.data.action==="link")backend.state.linked=true;
    if(event.data.action==="created")backend.state.created=true;
    if(event.data.action==="cancel")backend.state.cancelled=true;
    if(event.data.action==="paid")backend.state.paid=true;
    if(event.data.action==="manual")backend.state.manual=true;
  });
  return (role: DemoRole, startApp: string, resetBackend: boolean) => {
    if (resetBackend) {
      backend = createDemoBackend(role, startApp);
      Object.defineProperty(window,"localStorage",{configurable:true,value:createDemoStorage()});
      sessionStorage.clear();
    } else backend.state.role = role;
  };
}
export function createDemoStorage():Storage {
  const local=memoryStorage();
  local.setItem("wonday-premium-samples",JSON.stringify([{name:fixtures.product.name,from:fixtures.contract.coverageFrom.slice(0,10),to:fixtures.contract.coverageTo.slice(0,10),installments:{monthlyPremium:fixtures.product.premiumTerms.installments.regularAmount,paidInstallments:0,totalInstallments:fixtures.product.premiumTerms.installments.count}}]));
  return local;
}
