// 과거 퍼블리싱 상태 전이의 순수 렌더링 회귀 테스트에만 사용한다. 앱에서 가져오지 않는다.
import type { Claim, CollectionJob } from "../src/demo/types";
import type { ReviewCase, CaseAction } from "../src/demo/workflow";
import { canApprove, receiptNumber } from "../src/demo/workflow";
export { canApprove, receiptNumber };
export const demoClaims: Claim[] = [
  {
    id: 108,
    memberId: 28,
    memberName: "김하루",
    contractId: 208,
    assignmentId: 7108,
    productName: "우리 WON데이 보험",
    status: "REVIEWING",
    openedAt: "2026-11-28T18:01:00+09:00",
    workDate: "2026-11-29",
    startAt: "2026-11-29T08:00:00+09:00",
    endAt: "2026-11-29T17:00:00+09:00",
    location: "경기도 이천시 장호원읍 진암리 · 예시 작업지",
    crop: "사과",
    workType: "수확",
    dailyWage: 120000,
    latitude: 37.123456,
    longitude: 127.654321,
    cancelledAt: "2026-11-28T16:20:00+09:00",
    reason: "RAIN",
    reasonDetail: "강수로 인한 작업 취소 · 시연용 사유",
    stationCode: "017421F029",
    distanceMeters: 3976.84,
    preparation: "READY",
  },
  {
    id: 107,
    memberId: 27,
    memberName: "박이음",
    contractId: 207,
    assignmentId: 7107,
    productName: "우리 WON데이 보험",
    status: "REVIEWING",
    openedAt: "2026-11-28T18:00:50+09:00",
    workDate: "2026-11-29",
    startAt: "2026-11-29T09:00:00+09:00",
    endAt: "2026-11-29T17:00:00+09:00",
    location: "경기도 포천시 신북면 · 예시 작업지",
    crop: "배추",
    workType: "수확",
    dailyWage: 110000,
    latitude: 37.925,
    longitude: 127.226,
    cancelledAt: "2026-11-28T15:40:00+09:00",
    reason: "WIND",
    reasonDetail: "강풍으로 인한 작업 취소 · 시연용 사유",
    stationCode: "487915A001",
    distanceMeters: 151.95,
    preparation: "MISSING_VALUES",
  },
  {
    id: 106,
    memberId: 26,
    memberName: "이로운",
    contractId: 206,
    assignmentId: 7106,
    productName: "우리 WON데이 보험",
    status: "REVIEWING",
    openedAt: "2026-11-28T18:00:40+09:00",
    workDate: "2026-11-29",
    startAt: "2026-11-29T08:00:00+09:00",
    endAt: "2026-11-29T16:00:00+09:00",
    location: "경기도 수원시 권선구 · 예시 작업지",
    crop: "상추",
    workType: "정식",
    dailyWage: 100000,
    latitude: 37.276,
    longitude: 126.994,
    cancelledAt: "2026-11-28T14:10:00+09:00",
    reason: "HEAT",
    reasonDetail: "온열 관련 작업 취소 · 시연용 사유",
    stationCode: "441707D001",
    distanceMeters: 280.34,
    preparation: "MISSING_WEATHER",
  },
  {
    id: 105,
    memberId: 25,
    memberName: "민소라",
    contractId: 205,
    assignmentId: 7105,
    productName: "우리 WON데이 보험",
    status: "REVIEWING",
    openedAt: "2026-11-28T18:00:30+09:00",
    workDate: "2026-11-29",
    startAt: "2026-11-29T07:00:00+09:00",
    endAt: "2026-11-29T15:00:00+09:00",
    location: "경기도 양평군 양평읍 · 예시 작업지",
    crop: "딸기",
    workType: "수확",
    dailyWage: 115000,
    latitude: null,
    longitude: null,
    cancelledAt: "2026-11-28T13:25:00+09:00",
    reason: "RAIN",
    reasonDetail: "강수로 인한 작업 취소 · 시연용 사유",
    stationCode: null,
    distanceMeters: null,
    preparation: "MISSING_COORDINATES",
  },
  {
    id: 104,
    memberId: 24,
    memberName: "윤다온",
    contractId: 204,
    assignmentId: 7104,
    productName: "우리 WON데이 보험",
    status: "REVIEWING",
    openedAt: "2026-11-27T18:00:20+09:00",
    workDate: "2026-11-28",
    startAt: "2026-11-28T08:00:00+09:00",
    endAt: "2026-11-28T17:00:00+09:00",
    location: "경기도 가평군 가평읍 · 예시 작업지",
    crop: "포도",
    workType: "수확",
    dailyWage: 120000,
    latitude: 37.849,
    longitude: 127.501,
    cancelledAt: "2026-11-27T15:30:00+09:00",
    reason: "RAIN",
    reasonDetail: "강수로 인한 작업 취소 · 시연용 사유",
    stationCode: "477802A001",
    distanceMeters: 310.65,
    preparation: "READY",
  },
  {
    id: 103,
    memberId: 23,
    memberName: "정가람",
    contractId: 203,
    assignmentId: 7103,
    productName: "우리 WON데이 보험",
    status: "REVIEWING",
    openedAt: "2026-11-27T18:00:10+09:00",
    workDate: "2026-11-28",
    startAt: "2026-11-28T09:00:00+09:00",
    endAt: "2026-11-28T17:00:00+09:00",
    location: "경기도 고양시 일산서구 · 예시 작업지",
    crop: "고추",
    workType: "수확",
    dailyWage: 110000,
    latitude: 37.676,
    longitude: 126.702,
    cancelledAt: "2026-11-27T12:20:00+09:00",
    reason: "WIND",
    reasonDetail: "강풍으로 인한 작업 취소 · 시연용 사유",
    stationCode: "411801A001",
    distanceMeters: 199.35,
    preparation: "MISSING_WEATHER",
  },
];

export const demoJobs: CollectionJob[] = [
  {
    id: 305,
    stationCode: "441707D001",
    date: "2026-11-28",
    state: "FAILED",
    updatedAt: "2026-11-28T18:06:20+09:00",
    observationCount: null,
    errorCode: "WEATHER_API_UNAVAILABLE",
    attempts: [
      {
        number: 1,
        trigger: "MANUAL",
        state: "FAILED",
        startedAt: "2026-11-28T18:06:00+09:00",
        errorCode: "WEATHER_API_UNAVAILABLE",
      },
    ],
  },
  {
    id: 304,
    stationCode: "411801A001",
    date: "2026-11-28",
    state: "RUNNING",
    updatedAt: "2026-11-28T18:05:00+09:00",
    observationCount: null,
    errorCode: null,
    attempts: [
      {
        number: 1,
        trigger: "MANUAL",
        state: "RUNNING",
        startedAt: "2026-11-28T18:05:00+09:00",
        errorCode: null,
      },
    ],
  },
  {
    id: 303,
    stationCode: "487915A001",
    date: "2026-11-27",
    state: "SUCCEEDED",
    updatedAt: "2026-11-28T18:04:30+09:00",
    observationCount: 144,
    errorCode: null,
    attempts: [
      {
        number: 1,
        trigger: "MANUAL",
        state: "FAILED",
        startedAt: "2026-11-28T18:02:00+09:00",
        errorCode: "WEATHER_API_UNAVAILABLE",
      },
      {
        number: 2,
        trigger: "RETRY",
        state: "SUCCEEDED",
        startedAt: "2026-11-28T18:04:00+09:00",
        errorCode: null,
      },
    ],
  },
  {
    id: 302,
    stationCode: "017421F029",
    date: "2026-11-27",
    state: "SUCCEEDED",
    updatedAt: "2026-11-28T18:01:30+09:00",
    observationCount: 144,
    errorCode: null,
    attempts: [
      {
        number: 1,
        trigger: "MANUAL",
        state: "SUCCEEDED",
        startedAt: "2026-11-28T18:01:00+09:00",
        errorCode: null,
      },
    ],
  },
  {
    id: 301,
    stationCode: "477802A001",
    date: "2026-11-27",
    state: "SUCCEEDED",
    updatedAt: "2026-11-28T18:00:30+09:00",
    observationCount: 144,
    errorCode: null,
    attempts: [
      {
        number: 1,
        trigger: "MANUAL",
        state: "SUCCEEDED",
        startedAt: "2026-11-28T18:00:00+09:00",
        errorCode: null,
      },
    ],
  },
];

// 예시 모델 결과와 금액은 화면 검토용 고정 값이다. 점수 → 지급률 계산 규칙은 정의하지 않는다.
export function initialCases(multipleClaims = false): ReviewCase[] {
  const cases: ReviewCase[] = demoClaims.map((claim) => {
    const assessment =
      claim.id === 108
        ? { score: 82.4, model: "R1" as const, amount: 72000 }
        : claim.id === 104
          ? { score: 77.2, model: "R1" as const, amount: 60000 }
          : null;
    return {
      claim,
      assessment,
      stage: claim.id === 104 ? "APPROVED" : "REVIEWING",
      paidAt: null,
      history: [
        {
          action: "자동 접수",
          at: claim.openedAt,
          reason: "기상 사유 근무 취소 접수 · 예시",
          actor: "시스템 · 예시",
        },
        ...(assessment
          ? [
              {
                action: "예시 분석 결과 준비",
                at: "2026-11-29T09:00:00+09:00",
                reason: "모델 결과와 산정 금액을 가정한 시연 데이터",
                actor: "시스템 · 예시",
              },
            ]
          : []),
        ...(claim.id === 104
          ? [
              {
                action: "승인",
                at: "2026-11-29T09:10:00+09:00",
                reason: "근무·계약 및 예시 산정 결과 확인",
                actor: "시연 관리자",
              },
            ]
          : []),
      ],
    };
  });
  if (!multipleClaims) return cases;
  const source = cases.find(item => item.claim.id === 108)!;
  const additional: ReviewCase[] = [27,25].map((day,index) => {
    const workDate = "2026-11-"+day;
    const before = "2026-11-"+(day-1);
    const approved = index === 0;
    return {...source, claim:{...source.claim,id:109+index,assignmentId:7109+index,workDate,startAt:workDate+"T08:00:00+09:00",endAt:workDate+"T17:00:00+09:00",openedAt:before+"T18:00:00+09:00",cancelledAt:before+"T16:00:00+09:00"},stage:approved?"APPROVED":"REJECTED",assessment:approved?{score:77.2,model:"R1",amount:60000}:null,history:[{action:"자동 접수",at:before+"T18:00:00+09:00",reason:"다중 청구 화면 확인용 가상 데이터",actor:"시스템 · 예시"},{action:approved?"승인":"반려",at:workDate+"T09:00:00+09:00",reason:approved?"근무·취소 근거 확인 · 예시":"약정된 근무 조건과 취소 근거 불일치 · 예시",actor:"시연 관리자"}]};
  });
  return [...cases,...additional];
}
// A resubmission waits for an explicit new-cycle simulated result.
export const canAnalyze = (item: ReviewCase) => item.stage === "REVIEWING" && !!item.revision &&
  item.assessment === null && item.claim.preparation === "READY" && item.claim.stationCode !== null &&
  initialCases().some(sample => sample.claim.id === item.claim.id && sample.assessment !== null);

// 버튼 상태와 별개로 전이를 검증한다. 빠른 중복 클릭도 승인·지급 이력을 중복 생성하지 않는다.
export function transitionCases(
  items: ReviewCase[],
  id: number,
  action: CaseAction,
  reason: string,
  at: string,
): ReviewCase[] {
  if (!reason.trim()) return items;
  return items.map((item) => {
    if (item.claim.id !== id) return item;
    if (action === "ANALYZE") {
      if (!canAnalyze(item)) return item;
      const assessment = initialCases().find(sample => sample.claim.id === id)!.assessment!;
      return { ...item, assessment: { ...assessment }, history: [...item.history, {
        action: "예시 분석 결과 준비", at, revision: item.revision,
        reason: "접수 #" + receiptNumber(item) + " 보완 자료 확인 후 새 차수의 예시 산정 결과 준비",
        actor: "시스템 · 예시",
      }] };
    }
    if (action === "RESUBMIT") {
      if (item.stage !== "REJECTED") return item;
      const revision = (item.revision ?? 0) + 1;
      return {...item, stage:"REVIEWING", revision, resubmittedAt:at, assessment:null, paidAt:null, history:[...item.history,{action:"서류 보완 재접수",at,reason:"접수 #"+item.claim.id+"-"+revision+" · "+reason.trim(),actor:"시연 관리자"}]};
    }
    if (action === "APPROVE" && !canApprove(item)) return item;
    if (action === "REJECT" && item.stage !== "REVIEWING") return item;
    if (
      action === "PAY" &&
      (item.stage !== "APPROVED" || !item.assessment || item.paidAt !== null)
    )
      return item;
    const stage =
      action === "APPROVE"
        ? "APPROVED"
        : action === "REJECT"
          ? "REJECTED"
          : "PAID";
    return {
      ...item,
      stage,
      paidAt: action === "PAY" ? at : item.paidAt,
      history: [
        ...item.history,
        {
          action:
            action === "APPROVE"
              ? "승인"
              : action === "REJECT"
                ? "반려"
                : "모의 지급 완료",
          at,
          reason: reason.trim(),
          revision: item.revision ?? 0,
          actor: "시연 관리자",
        },
      ],
    };
  });
}
