import type { Preparation, Tone } from "./types";

export const preparationLabels: Record<
  Preparation,
  { label: string; tone: Tone; description: string }
> = {
  CHECKING: { label: "심사 자료 확인 중", tone: "blue", description: "저장된 자료와 분석 결과를 확인하는 중입니다." },
  READY: {
    label: "모델 연동 대기",
    tone: "blue",
    description:
      "예시 자료가 준비된 상태입니다. 분석 구간·결측 처리 규격 확정 후 모델을 연결합니다.",
  },
  MISSING_WEATHER: {
    label: "기상 자료 확인",
    tone: "amber",
    description:
      "필요한 기상 자료가 아직 확보되지 않은 상황을 보여주는 예시입니다.",
  },
  MISSING_COORDINATES: {
    label: "근무 좌표 없음",
    tone: "amber",
    description:
      "접수 당시 근무 약정에 좌표가 없어 관측소를 선정하지 못한 상황의 예시입니다.",
  },
  MISSING_VALUES: {
    label: "관측값 결측",
    tone: "red",
    description:
      "풍속이 숫자 대신 “-”로 제공되는 상황의 예시입니다. 결측 처리 정책은 미정입니다.",
  },
};
export const reasonLabels = {
  OTHER: "사유 확인 필요", RAIN: "강수", WIND: "강풍", HEAT: "온열" };
