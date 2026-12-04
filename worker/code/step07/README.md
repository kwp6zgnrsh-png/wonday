# Step07 ECOD 최종 실행 안내

현재 최종 모델은 학습 동결형 ECOD다. IF 결과를 현재 결과로 사용하지 않는다. 지급 경계 R1 61.1/66.4/73, R2 88/93.3/98.7, 지급률 20/40/70%, Step05 가중치와 시설 k=1.0은 유지한다.

[메인 전체 위험 탐지 평가](../../docs/step07/MAIN_MODEL_EVALUATION.md), [사유별 보조 진단](../../docs/step07/REASON_SELECTED_EVALUATION.md), [작업군별 연간 평균·최대 잠재 보험금](../../docs/step07/EXPECTED_BENEFITS.md), [새 기상 입력](../../docs/step07/NEW_WEATHER_INPUT.md)을 제공한다. `results/`의 기존 모델 성능은 메인으로 유지하며 기존 3개월 금액은 과거 연구다.

## 메인 모델 평가와 실제 지급

메인 모델 평가는 기존처럼 R1·R2 중 하나라도 발동하는 전체 기상 위험 탐지를 평가한다. `evaluate_final_design.py`·`verify_final_design_evaluation.py`를 그대로 사용하고 `build_main_model_report.py`로 현재 메인 설명을 생성한다. 실제 지급 정확도라고 소개하지 않는다.

## 실제 지급·사유별 보조 진단·가격 재현

`RAIN_WIND`는 R1·AI1만, `HEAT`는 R2·AI2만 계산한다. 사유는 고용주가 플랫폼에서 선택한 기록이며 입력에 없으면 오류다. 현재 정책은 `step06/reason_selected_policy.json`이다. `shared_payout_rules.json`은 현재 채택안에서 생성한 경계·지급률 참조다. 과거 OR 평가도 같은 경계와 명시적 지급률을 사용하며 현재 지급은 선택 사유 하나만 적용한다.

```powershell
python worker/code/step07/evaluate_reason_selected.py --output-dir output/reason_eval_new
python worker/code/step07/verify_reason_selected.py --result-dir output/reason_eval_new
python worker/code/step07/build_annual_pricing.py
python worker/code/step07/build_public_mix_pricing.py
python worker/code/step07/build_profitability.py
python worker/code/step07/build_main_model_report.py
python worker/code/step07/build_reason_selected_docs.py
```

새 보조 진단을 게시하려면 사유별 검증 명령에 `--publish-dir worker/docs/step07/reason_selected_results`를 추가한다. 마지막 문서 생성기는 게시된 검증·입력 해시가 일치해야 실행된다. 가격은 기존 작업군별 연간 보험료의 가중평균이다. 실제 취소 사유 분포로 보정한 요율은 아니다.

[예상 손익률](../../docs/step07/PROFITABILITY.md)은 보험료 대비 손익 가정이며 자본 ROI나 플랫폼 수수료 수익이 아니다. [기존 서버 연동 영향](../../docs/api/INTEGRATION_COMPATIBILITY_REVIEW.md)을 확인한 뒤 실행 코드·메시지 변경을 반영해야 한다.

## 현재 가입기간: 1년 전환안

2026-12-02부터 [연간 고정 요율 제안](../../docs/step07/ANNUAL_PRICING.md)을 현재 기획으로 사용한다. `python worker/code/step07/build_annual_pricing.py`로 사유별 시나리오와 보수적 상한 참고 요율을 산출한다. 과거 취소 사유가 없어 확정 판매 요율로 해석하지 않는다. 아래 3개월 산출은 기존 검증 재현용으로 보존한다.

## 메인 전체 위험 탐지 평가·기존 연구 재현

Python 3.10 이상, 저장소 루트에서 실행한다. 결과 폴더는 새 경로를 지정한다. 모델 재학습·외부 API 호출 없이 보관된 동결 참조와 기상 특성에서 재현한다.

```powershell
python -m pip install -r worker/code/step07/requirements.txt
python worker/code/step07/build_inputs.py
python worker/code/step07/evaluate_final_design.py --output-dir output/ecod_final_evaluation
python worker/code/step07/verify_final_design_evaluation.py --result-dir output/ecod_final_evaluation --publish-dir worker/docs/step07/results
python worker/code/step07/price_ten_year_contracts.py
python worker/code/step07/build_common_cohort_tables.py
python worker/code/step07/summarize_max_contract_benefits.py
python worker/code/step07/finalize_final_evaluation.py
python worker/code/step07/export_notion_notes.py
python -m unittest discover -s worker/code/step06 -p "test_*.py"
python -m unittest discover -s worker/code/step07 -p "test_*.py"
```

`build_inputs.py`는 `reference/`의 기상 기준표·ECOD 입력 특성·동결 학습 참조 NPZ·manifest를 검증하고 최종 입력을 재구성한다. 입력 74,215행, 학습기간 내58,105행·평가16,110행은 이전과 같으며 AI1/AI2만 ECOD로 재계산한다. ECOD 자체의 학습 표본은 AI1 58,654행, AI2 63,584행으로 공통 물리 평가 표본 수와 다르다.

## 새 날짜의 기상 특성 계산

원본 10분 관측 CSV부터 계산하려면 [통합 파이프라인](../pipeline/README.md)을 사용한다. 원시 정제·작업일 집계·물리점수·ECOD·계약별 지급액을 한 명령으로 연결한다. 아래 `score_ecod_weather.py`는 이미 준비된 특징을 직접 넣는 저수준 입력 방식으로 유지한다. 혼합 일정의 일별 지급 합산은 통합 파이프라인에서 지원하며 판매 보험료 자동 견적과는 구분한다.

```powershell
python worker/code/step07/score_ecod_weather.py --features worker/code/step07/reference/new_weather_example.csv --output output/ecod_prediction_example.csv --work-group OPEN_FIELD_HARVEST --cancellation unknown --cancellation-reason HEAT
```

입력은 전처리된 특성 CSV이며 원시 센서 한 행이 아니다. 기존 Step03·04 집계와 품질 검사를 먼저 해야 한다. S_W·S_H 및 작업·직전24시간 강수 등 8개 AI 특성, 작업창, 관측소, 강수 최고점 플래그가 필요하다. S_R은 저장된 학습 강수 기준으로 재계산한다. 입력 스키마·결측·지원 관측소 제한은 [새 입력 안내](../../docs/step07/NEW_WEATHER_INPUT.md)를 따른다.

새 날짜·입력 배치가 학습 CDF·왜도·백분위 기준을 바꾸지 않는다. 취소 미확인은 확인 대기, 결측·품질 보류는 정상 0점으로 대체하지 않는다. 출력은 계산 결과이며 실시간 수집·상품 등록·취소 검증·실제 송금까지 자동화한 것은 아니다.

## 금액표와 혼합 작업

현재 통합표는 2020~2025년 모든 달에 유효일 20개 이상인 12개 관측소를 고정하고 날짜가 빠른 유효일 20개로 월 일정을 구성한다. 같은 60일 계약들로 평균·최대·판매 제안가를 산출한다. 1~10월 시작은72계약씩, 11~12월은 다음해 자료 제한으로60계약씩이다. 결측을0원으로 채우지 않았지만 유효일 선택에 따른 편향 가능성은 남는다.

6개 작업군은 60일 모두 같은 작업군인 각각의 시나리오다. 여러 작업을 하는 개인은 날짜별 작업군·지역·시간·일급으로 별도 산정해야 하며 6개 금액을 합산하지 않는다. 혼합 일정 자동 견적은 이 코드에서 제공하지 않는다.

실제 취소·임금 손실 라벨이 없어 성능은 관측 위험 대리기준·경보 일치도다. 판매 제안가는 위험할증20%·변동사업비20%·고정비2,000원의 기획 가정이며 검증된 판매 요율이 아니다. 학습·경계·평가 표본을 바꿔 성능을 높인 것이 아니라 ECOD 교체 결과를 재산출했다.
