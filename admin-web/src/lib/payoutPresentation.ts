import type { PayoutStatus } from "../api/adminPayoutApi";
import type { Tone } from "../demo/types";

// 은행 지급 상태 표시. 청구 심사 상태(승인 완료)와 섞지 않는다.
export const payoutStatusLabels: Record<PayoutStatus, { label: string; tone: Tone }> = {
  READY: { label: "지급 대기", tone: "amber" },
  CONFIRMING: { label: "지급 결과 확인 중", tone: "blue" },
  PAID: { label: "지급 완료", tone: "green" },
};
