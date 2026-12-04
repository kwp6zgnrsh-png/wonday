# Step07. 성능 검증·잠재 보험금·보험료 안내

현재 모델은 학습분포를 고정한 ECOD이며 지급률은 20/40/70%다. **현재 평가·가격과 과거 연구표를 구분해 읽는다.** 모델을 재학습하거나 실제 지급·수납을 수행하는 단계가 아니다.

## 현재 읽을 문서

| 확인할 내용 | 문서 |
| --- | --- |
| 전체 위험 탐지 성능과 Recall 해석 | [MAIN_MODEL_EVALUATION](MAIN_MODEL_EVALUATION.md) |
| 실제 선택 사유 방식의 R1·R2 보조 성능 | [REASON_SELECTED_EVALUATION](REASON_SELECTED_EVALUATION.md) |
| 하루·연간 평균·과거 최대 잠재 보험금 | [EXPECTED_BENEFITS](EXPECTED_BENEFITS.md) |
| 작업군별 연간 보험료·12회 분납 | [ANNUAL_PRICING](ANNUAL_PRICING.md) |
| 28개 작목 추정 비중·통합 연 139,000원 산출 | [UNIFIED_PRICING_RESEARCH](UNIFIED_PRICING_RESEARCH.md) |
| 신규 기상 특징 입력 | [NEW_WEATHER_INPUT](NEW_WEATHER_INPUT.md) |
| 실행 순서와 재현 명령 | [코드 실행 안내](../../code/step07/README.md) |
| 지급 경계·사유 선택·20/40/70 근거 | [Step06 통합 문서](../step06/FINAL_POLICY.md) |

## 실제 보관 결과

| 폴더 | 내용 | 해석 |
| --- | --- | --- |
| `results/` | 메인 모델 성능·혼동행렬·노트북·검증·과거 금액표 | 성능은 현재 메인, 3개월 금액은 과거 연구 |
| `reason_selected_results/` | 사유별 지표·일별 예측·검증 | R1·R2를 원인별 기상 대리기준으로 평가 |
| `annual_results/` | 240작업일 연간 계약·평균·최대·가격·분납 | 작업군별 세 가지 사유 시나리오 |
| `public_mix_results/` | 추정 작업 비중·통합 가격·분납·민감도 | 실제 가입자 비중이나 검증된 판매 요율은 아님 |
| `../../code/step07/reference/` | 평가 입력·학습 참조·기상 기준·특보 구간·해시 | 실행과 재현에 필요한 고정 자산 |

전체 위험 평가는 R1·R2 중 하나라도 발동하는지 보고, 실제 지급은 고용주가 선택한 사유의 지수 하나만 사용한다. Precision·Recall은 실제 취소 정답이 아닌 기상 대리기준·특보 일치도를 평가한다. 낮은 Recall은 대리 위험일의 보장 누락을 보여 주며 낮추는 것이 목표가 아니다.

현재 가격은 2020~2025년 고정 12개 관측소, 월별 시간순 첫 유효일 20개, 연 240일의 연구 시나리오다. 실제 취소 사유가 없어 `R1_ONLY`, `R2_ONLY`, 가격 비교용 `WEATHER_UPPER_REFERENCE`를 분리한다. 마지막 시나리오가 실제 최고값 지급 규칙을 뜻하지 않는다.

## 보존하는 과거 연구

| 자료 | 남기는 이유 |
| --- | --- |
| [FINAL_REPORT](FINAL_REPORT.md) | 전체 위험 평가·과거 3개월 가격 재현의 상세 기록 |
| [COMMON_COHORT_TABLES](COMMON_COHORT_TABLES.md) | 같은 계약 표본의 평균·최대·보험료 대조 근거 |
| [TEN_YEAR_PRICING](TEN_YEAR_PRICING.md) | 2016~2025년 유효 관측 기반 과거 가격 분석 |
| [MAXIMUM_BENEFITS](MAXIMUM_BENEFITS.md) | 과거 고정 일정·사후 최대 노출 시나리오 구분 |

위 자료를 현재 연간 보험료나 실제 수령 실적으로 소개하지 않는다. `pricing_assumptions.json`은 과거 연구의 입력이고 `annual_pricing_assumptions.json`은 현재 연간 시나리오 입력이므로 서로 덮어쓰지 않는다.

## 2026-12-04 정리

중복 안내 `NOTION.md`와 이를 상세 과거 보고서로 덮어쓰던 `export_notion_notes.py`를 삭제했다. 관련 링크·재생성 명령도 제거했다. `verify_current_review.py`, 평가·금액 계산기·테스트·결과 CSV·노트북·학습 자산은 현재 재현이나 검증에 쓰이므로 보존했다. 이번 정리는 계산식·모델·기준표·기존 수치 산출물을 변경하지 않는다.

수익률은 [Step12 관련 손익 근거](PROFITABILITY.md)에서 별도로 확인한다. 전체 문서 목록은 [상위 안내](../README.md)를 따른다.
