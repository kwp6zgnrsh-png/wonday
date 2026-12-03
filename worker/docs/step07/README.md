현재는 [1년 가입·12개월 분납·보험료 가중평균안](UNIFIED_PRICING_RESEARCH.md)이다. 성능은 [메인 전체 위험 탐지 평가](MAIN_MODEL_EVALUATION.md), 사유별 약점은 [보조 진단](REASON_SELECTED_EVALUATION.md), 예상 보험금은 [작업군별 연 평균·과거 최대](EXPECTED_BENEFITS.md)를 따른다. `results/`의 전체 위험 탐지 성능은 메인으로 유지하며 그 안의 3개월 금액표는 과거 연구다.

# STEP07 최종 산출물

메인 모델 평가는 R1·R2 중 하나라도 발동했는지 본다. 실제 지급은 도농의 고용주 취소 사유에 따라 R1 또는 R2 하나만 계산한다. 경계·가중치·20/40/70%는 유지한다. 메인은 `results/`, 보조 진단은 `reason_selected_results/`, 현재 금액은 `annual_results/`·`public_mix_results/`로 보관한다.

- [과거 3개월 평균·최대·보험료 통합표](COMMON_COHORT_TABLES.md)
- [단일·통합·분리·AI 모델 비교](results/model_comparison.csv)
- [단계별 지표](results/stage_metrics.csv)
- [실행된 평가 노트북](results/evaluation_report.ipynb)
- [검증 결과](results/verification.json)
- [실행 코드와 재현 명령](../../code/step07/README.md)
- [통합 연 보험료 기준 예상 손익률](PROFITABILITY.md)
- [보험 서버 연동 변경 영향](../api/INTEGRATION_COMPATIBILITY_REVIEW.md)

Recall을 낮추는 것이 목표라는 뜻이 아니다. 작업군별 보장 범위를 반영하면서 공통 외부 기상 기준의 Recall이 낮아질 수 있고, 실제 시설 취소·손실 Recall은 미측정이다. 낮은 공통Recall만으로 시설 모델의 성공·실패를 단정하지 않는다.

## 현재 문서와 과거 연구

현재 기준의 전체 목록은 [문서 안내](../README.md)를 따른다. [STEP12 노션 본문](../step12/NOTION.md)에는 지원율별 부담·손익, 가입 규모별 표가 포함돼 있다. 기존 3개월·10년 자료는 연간 가격 계산의 입력·회귀 비교에 필요하므로 보존한다.
