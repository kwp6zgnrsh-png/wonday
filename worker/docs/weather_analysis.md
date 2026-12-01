# 기상 분석 실행 안내

최종 모델은 학습 동결형 ECOD다. 현재 파일 구성과 진입점은 [worker 안내](../README.md)를 따른다.

| 목적 | 안내 |
| --- | --- |
| 원시 날씨부터 일별 지급액까지 | [통합 파이프라인](../code/pipeline/README.md) |
| 물리점수 산식과 독립 검증 | [Step03](step03/README.md) |
| 공통 특징·복원·연구 비교 | [Step04](step04/README.md) |
| 현재 지급 기준 | [Step06](step06/FINAL_POLICY.md) |
| 성능·금액표 재현 | [Step07](../code/step07/README.md) |
| 평균·최대·보험료 통합표 | [공통 표본 금액표](step07/COMMON_COHORT_TABLES.md) |

중복 Step01·02 노트북과 단일 관측소 집계기는 통합 파이프라인으로 대체했다. 정제 CSV의 10분 증가량과 원본의 일 누적강수량을 혼동하지 않는다. 삭제한 파일과 복구 기준 커밋은 [정리 기록](CLEANUP_20261201.md)에 남겼다.
