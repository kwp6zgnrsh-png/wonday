# STEP07 최종 산출물

현재 기획·6개 작업군 점수와 공통 지급 기준·시작월1~12월의3개월 예상 보험금/보험료·성능과 Recall 해석은 [최종 보고서](FINAL_REPORT.md)를 따른다.

- [예상 보험금·보험료72개](results/expected_payouts_and_premiums.csv)
- [단일·통합·분리·AI 모델 비교](results/model_comparison.csv)
- [단계별 지표](results/stage_metrics.csv)
- [실행된 평가 노트북](results/evaluation_report.ipynb)
- [검증 결과](results/verification.json)
- [실행 코드와 재현 명령](../../code/step07/README.md)

Recall을 낮추는 것이 목표라는 뜻이 아니다. 작업군별 보장 범위를 반영하면서 공통 외부 기상 기준의 Recall이 낮아질 수 있고, 실제 시설 취소·손실 Recall은 미측정이다. 낮은 공통Recall만으로 시설 모델의 성공·실패를 단정하지 않는다.
