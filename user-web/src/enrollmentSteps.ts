export const enrollmentStages = [
  {
    title: "연동 동의",
    steps: ["개인정보 동의"],
  },
  {
    title: "본인 확인",
    steps: ["본인 확인 완료"],
  },
  {
    title: "약관·보험 가입",
    steps: ["상품 약관·보험 가입"],
  },
];

export const enrollmentSteps = enrollmentStages.flatMap(({ steps }, stageIndex) =>
  steps.map((title) => ({ title, stageIndex })),
);
