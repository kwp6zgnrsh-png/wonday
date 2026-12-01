# Step06 현재 지급 기준

최종 모델은 동결 ECOD이며 Step05 plan2 가중치를 유지한다. 현재 정책은 `shared_payout_rules.json`의 `plan2_shared_reference_heat88_20_40_70_v1`이다.

| 항목 | 현재 기준 |
| --- | --- |
| R1 | 모든 작업군 61.1 / 66.4 / 73.0 |
| R2 | 모든 작업군 88.0 / 93.3 / 98.7 |
| 지급률 | 20 / 40 / 70% |
| 두 지수 동시 발동 | 최고 단계 하나만 적용 |
| 시설 강풍 추가 계수 | k=1.0 |
| 취소 미확인·필수 날씨 결측 | 보류 |

[최종 정책](FINAL_POLICY.md), [노션 정리본](NOTION.md), [최종 성능](../step07/FINAL_REPORT.md), [평균·최대·보험료](../step07/COMMON_COHORT_TABLES.md)를 참조한다.

## 정책 재현

```powershell
python worker/code/step06/build_shared_payout_rules.py --output output/shared_payout_rules_rebuilt.json
python -m unittest discover -s worker/code/step06 -p "test_*.py"
```

`adopted_payout_rules.json`은 기존 학습에서 정한 노지 수확 R1 경계를 다시 가져오기 위한 **근거 자료**다. 현재 지급에 직접 사용하지 않으며 삭제하지 않는다. 새 자료로 지급 경계를 다시 맞추거나 기존 계약에 정책을 소급하지 않는다.

기존 후보 경계 탐색기, 30/60/90% 분석, 이전 분기·보험료·예시 생성기는 삭제했다. 현재 금액표와 검증은 Step07이 담당한다. [정리 기록](../CLEANUP_20261201.md).

새 날씨 계산과 날짜별 혼합 작업 지급 합산은 [통합 파이프라인](../../code/pipeline/README.md)에서 수행한다. 현재 공개 금액표는 60일 동일 작업군 시나리오이며 혼합 일정의 판매 보험료 견적은 별도다.
