# Step06 최종 실행 안내

현재 지급 정책은 `shared_payout_rules.json`의 `plan2_shared_reference_heat88_20_40_70_v1`이다. [최종 정책 설명](../../docs/step06/FINAL_POLICY.md)과 [노션 정리본](../../docs/step06/NOTION.md)을 제공한다.

```powershell
python worker/code/step06/build_shared_payout_rules.py
python -m unittest discover -s worker/code/step06 -p "test_*.py"
```

Step05 plan2 가중치와 ECOD를 유지한다. 모든 작업군에 R1 61.1/66.4/73, R2 88/93.3/98.7, 지급률 20/40/70%를 적용한다. 시설의 추가 강풍 감쇠는 적용하지 않는다(k=1.0). 취소 확인·결측 확인 대기·최고단계 하나만 지급·계약/작업일 중복 방지는 기존 정책대로다.

`adopted_payout_rules.json`은 공유 R1 경계의 출처 검증·정책 재생성에 필요한 근거다. 이전 후보 탐색·분기·보험료 스크립트는 정리했으며 현재 성능·금액표는 Step07에서 재현한다. 기존 계약에 새 연구 설정을 소급 적용하지 않는다.

현재 공개 가격표는 작업군별 60일 단독 시나리오다. 여러 작업을 하는 개인은 날짜별 작업군과 실제 예정일이 필요하며 금액표 6개를 더하지 않는다. 날짜별 혼합 일정 자동 견적은 현재 스크립트에서 제공하지 않는다.
