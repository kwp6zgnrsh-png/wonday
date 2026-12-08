export type DemoRoute = "automatic" | "manual";
export type DemoApp = "farm" | "insurance" | "banking";
export type LiveDemoStep = { app?:DemoApp; title:string; note?:string; selector?:string; text?:string; value?:string; action?:"fill"|"click"|"view"|"scroll"; destination?:string; data?:string; role?:"WORKER" };
export function previousDemoPlan(steps:LiveDemoStep[],index:number) {
  const app=steps[index]?.app??"farm";
  const start=steps.findIndex(step=>step.app===app);
  return {app,start,target:index>start?index-1:null};
}
export function demoAppProgress(steps:LiveDemoStep[],index:number,done=false) {
  return ([{id:"farm",label:"도농인력"},{id:"insurance",label:"WONDAY"},{id:"banking",label:"우리WON뱅킹"}] as const).map(app=>{
    const start=steps.findIndex(step=>step.app===app.id);
    const next=start<0?-1:steps.findIndex((step,i)=>i>start&&step.app!==app.id);
    // The later cross-app compensation story does not reopen a completed app tour.
    const total=start<0?0:(next<0?steps.length:next)-start;
    return {...app,total,completed:done?total:Math.min(total,Math.max(0,index-start)),active:!done&&steps[index]?.app===app.id};
  });
}
export function liveDemoSteps(route:DemoRoute):LiveDemoStep[] {
  const common:LiveDemoStep[] = [
    {title:"고용주 홈",selector:".studio-links button",text:"도농인력중개플랫폼"},
    {title:"농작업 공고 등록",selector:".bottom-nav button",text:"공고 등록"},
    {title:"공고 등록 · 작업장과 근무일",selector:'.farm-workday-picker',action:"scroll",note:"작업장 위치와 근무 날짜를 정하는 과정을 빠르게 둘러봅니다."},
    {title:"공고 등록 · 근무 조건",selector:'.farm-create-fields input[name="count"]',action:"scroll",note:"근무시간·일급·모집 인원을 정한 뒤 공고를 등록할 수 있습니다."},
    {title:"등록된 공고 둘러보기",data:"created",destination:"farm",note:"입력·등록 과정은 생략하고 준비된 시연 공고로 이동합니다."},
    {title:"내 공고 관리",selector:'.bottom-nav button',text:"내 공고"},
    {title:"등록한 작업장 선택",selector:'.farm-management-farms > button',text:"샘터길"},
    {title:"공고 상세 열기",selector:'.farm-job-card,.farm-home-job-item,.farm-work-card',text:"사과 수확 함께해요"},
    {title:"지원 명단 조회",selector:'button',text:"이 날짜 지원자 조회"},
    {title:"지원자 홈으로 전환",role:"WORKER",note:"지원자 시연 세션으로 전환합니다. 실제 로그인 계정은 바뀌지 않습니다."},
    {title:"지원자 홈",selector:'.studio-links button',text:"도농인력중개플랫폼"},
    {title:"모집 공고 열기",selector:'.farm-home-job-item > button,.farm-job-card',text:"사과 수확 함께해요"},
    {title:"지원할 근무일 선택",selector:'.farm-server-date:not(:disabled)'},
    {title:"공고 지원",selector:'.farm-server-apply button:not(:disabled)'},
    {title:"지원 완료 · 보험 배너",selector:'.farm-wonday-action'},
    {app:"insurance",title:"보험 상품 확인",selector:'button',text:"상품 자세히 보기"},
    {title:"상품 약관 열기",selector:'.insurance-product-detail .weather-terms-item input'},
    {title:"상품 약관 확인",selector:'.weather-terms-confirm'},
    {title:"보험 가입 시작",selector:'button',text:"상품 가입하기"},
    {title:"도농 연계 확인",selector:'.insurance-platform-link button',text:"확인하고 다음으로",note:"기존 계정 연계 화면에서 연결 상태를 확인합니다."},
    {title:"본인 확인 정보 확인",selector:'.enrollment-footer button',text:"확인하고 다음으로"},
    {title:"가입자 이름",selector:'.insurance-enrollment-form [name="identityName"]',action:"fill",value:"김하루"},
    {title:"가입자 연락처",selector:'.insurance-enrollment-form [name="identityPhone"]',action:"fill",value:"01000000000"},
    {title:"시연용 본인 확인 정보",selector:'.insurance-enrollment-form [name="identityNumber"]',action:"fill",value:"9001011234567"},
    {title:"가입 약관 열기",selector:'.insurance-enrollment-form .weather-terms-item input'},
    {title:"가입 약관 확인",selector:'.weather-terms-confirm'},
    {title:"연계 동의 확인",selector:'.insurance-enrollment-form [name="platformConsentAccepted"]'},
    {title:"보험 가입 완료",selector:'.insurance-enrollment-form button[type="submit"]'},
    {title:"보험료 납입 화면",destination:"premium"},
    {title:"납입할 보험료 선택",selector:'.insurance-premium-pay',text:"보험료 납부하기"},
    {title:"출금할 보험료 확인",selector:'.insurance-premium-confirm',action:"view"},
    {title:"보험료 출금 확인 동의",selector:'.insurance-premium-confirm input[type="checkbox"]'},
    {title:"보험료 납부 요청",selector:'.insurance-premium-confirm button.primary',text:"납부하기",note:"격리된 시연 API로 처리하며 실제 은행 출금은 발생하지 않습니다."},
    {app:"banking",title:"WON뱅킹 꿀머니",destination:"banking"},
    {title:"다른 포인트 전환",selector:'.honey-attention',text:"다른 포인트 전환"},
    {title:"제휴사 포인트 전환 선택",selector:'.honey-point-action',text:"전환"},
    {title:"포인트 전환 시연 약관",selector:'.honey-point-check-all input'},
    {title:"포인트 전환 약관 확인",selector:'.honey-point-continue',text:"확인했어요"},
    {title:"포인트 전환 금액 화면",selector:'.honey-amount-main',action:"view",note:"전환 가능한 잔액이 0인 시연 화면입니다. 실제 포인트 전환은 진행하지 않습니다."},
    {title:"전환 제휴사 목록으로",selector:'.honey-amount-screen .honey-header button[aria-label="뒤로"]'},
    {title:"꿀머니 혜택으로 돌아가기",selector:'.honey-point-screen .honey-header button[aria-label="뒤로"]'},
    {title:"WONDAY 보험 가입하기",selector:'button[aria-label="WONDAY 보험 가입하기"]'},
    {title:"WONDAY 보험 연결",selector:'.farm-wonday-action'},
    {title:"연결된 WONDAY 상품 목록",selector:'button',text:"보험 상품 보기"},
    {title:"연결된 보험 상품 확인",selector:'.product-track',action:"view",note:"기존 보험 가입 경로로 연결됩니다. 앞에서 가입한 보험을 중복 가입하지 않습니다."},
    {title:"급여 계좌 등록 경로",destination:"banking"},
    {title:"우리은행 급여 계좌 등록하기",selector:'button[aria-label="우리은행 급여 계좌 등록하기"]'},
    {title:"급여 수령 계좌 연결 화면",selector:'.farm-banking-connection',action:"view"},
    {title:"은행 연결 상태 조회",selector:'.farm-banking-card-top button',text:"새로고침",note:"계좌 연결 화면을 확인합니다. 실제 계좌 정보 입력과 저장은 생략합니다."},
    {title:"WON뱅킹 보험 메뉴",destination:"banking"},
    {title:"보험 탭",selector:'.honey-tabs button',text:"보험"},
    {title:"보험료 납부하기",selector:'.honey-wonday-payment button',text:"꿀머니로 납부하기"},
    {title:"연결된 보험료 납부 화면",selector:'.insurance-premium-card',action:"view",note:"WON뱅킹 보험 메뉴에서 WONDAY 보험료 납부 화면으로 연결됩니다."},
    {app:"farm",title:"기상으로 인한 근무 취소",data:"cancel",destination:"work",note:"기존 내 근무 화면에서 기상으로 취소된 일정을 확인합니다."},
  ];
  if(route==="manual") common.push(
    {app:"insurance",title:"보험금 수동 청구 안내",destination:"claim-guide",data:"manual"},
    {title:"수동 청구 선택",selector:'.claim-guide-footer button',text:"보험금 청구"},
    {title:"기존 청구 안내 화면",selector:'.sheet',action:"view",note:"현재 앱의 수동 청구는 준비 중 안내를 표시합니다. 새 청구를 생성하지 않습니다."},
    {title:"접수된 보상 내역",selector:'button',text:"접수된 보상 내역 확인"},
  );
  else common.push({app:"insurance",title:"자동 접수·심사 내역",destination:"claims"});
  common.push({title:"보험금 지급 내역",data:"paid",destination:"claims"},
    {title:"최신 지급 결과 조회",selector:'.insurance-claim-list button[aria-label="청구 목록 새로고침"]'},
    {title:"보험금 수령 확인",selector:'.insurance-claim-list,.server-claims,.claim-list',action:"view",note:"기존 청구 내역 화면에서 시연용 지급 결과를 확인합니다. 실제 보험금은 지급되지 않습니다."});
  let app:DemoApp="farm";
  return common.map(step=>{app=step.app??app;return {...step,app};});
}
