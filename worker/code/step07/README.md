# Step07 실행 안내

Step07는 고정 ECOD와 현재 지급 정책으로 **성능 평가·잠재 보험금·보험료 연구표를 재현**한다. 역할과 결과 위치는 [문서 안내](../../docs/step07/README.md), 현재 지급 정책은 [Step06 통합 문서](../../docs/step06/FINAL_POLICY.md)를 따른다.

## 입력과 준비

저장소 루트 `C:\Users\user\wonday`에서 실행한다. Python 3.10 이상과 `requirements.txt`의 의존성을 사용한다. `reference/`의 NPZ·압축 CSV·JSON은 고정 입력이며 삭제하지 않는다. `build_inputs.py`는 검증된 자산에서 입력을 재구성하고 학습 참조를 새로 맞추지 않는다.

```powershell
python -m pip install -r worker/code/step07/requirements.txt
python worker/code/step07/build_inputs.py
```

고정 입력은 74,215행(학습기간 58,105·평가 16,110)이며 ECOD 학습 표본 AI1 58,654·AI2 63,584와 다르다. 원시 관측 수집·Step03 재학습을 실행하지 않는다.

## 1. 전체 기상 위험 평가

새 결과 폴더를 지정한다. 먼저 생성·검증하고 게시가 필요할 때만 검증 명령의 `--publish-dir`을 지정한다.

```powershell
python worker/code/step07/evaluate_final_design.py --output-dir output/step07_overall_new
python worker/code/step07/verify_final_design_evaluation.py --result-dir output/step07_overall_new
```

전체 위험 평가는 두 지수 중 하나라도 발동하는지를 비교하는 메인 연구다. 실제 취소·지급 정확도는 아니다. 게시된 지표에서 설명 문서를 다시 만들려면 `python worker/code/step07/build_main_model_report.py`를 실행한다. 이미 게시된 결과 폴더에 원시 평가를 덮어쓰지 않는다.

## 2. 사유별 보조 평가

```powershell
python worker/code/step07/evaluate_reason_selected.py --output-dir output/step07_selected_new
python worker/code/step07/verify_reason_selected.py --result-dir output/step07_selected_new
```

고용주 사유가 `RAIN_WIND`면 R1·AI1, `HEAT`면 R2·AI2만 계산한다. 실제 관측 취소 사유 라벨이 없어 사유별 가상 조건으로 평가한다. 사유별 검증도 명시적인 `--publish-dir`로 게시하며, `build_reason_selected_docs.py`는 검증된 게시 파일로 설명 문서를 만든다.

## 3. 현재 연간 보험금·보험료

기존 게시물을 바꾸지 않고 새 폴더에 재현하는 예시다.

```powershell
python worker/code/step07/build_annual_pricing.py --output-dir output/step07_annual_new
python worker/code/step07/build_public_mix_pricing.py --annual-dir output/step07_annual_new --output-dir output/step07_mix_new
```

기본 출력은 각각 `worker/docs/step07/annual_results/`, `public_mix_results/`다. 연간 계산은 12개 관측소·2020~2025년·월 20일·연 240일이며 결측을 0원으로 대치하지 않는다. 세 시나리오 `R1_ONLY`, `R2_ONLY`, `WEATHER_UPPER_REFERENCE`를 구분한다.

가격 참고 시나리오는 두 가상 지급액 중 큰 값이지만 실제 청구는 선택 지수 하나만 적용한다. 비용 가정은 위험할증 20%·변동사업비 20%·연 고정비 2,000원이며 실측 비용이 아니다. 통합 연 제안가 139,000원과 12회 분납은 공공통계 추정 작업 비중을 적용한 연구 제안이다.

## 4. 새 날씨 계산

원시 10분 CSV는 [통합 파이프라인](../pipeline/README.md)을 사용한다. 이미 집계·검증한 특징만 직접 넣으려면 다음 명령을 사용한다.

```powershell
python worker/code/step07/score_ecod_weather.py --features worker/code/step07/reference/new_weather_example.csv --output output/ecod_prediction_new.csv --work-group OPEN_FIELD_HARVEST --cancellation unknown --cancellation-reason HEAT
```

새 날짜는 학습 CDF·왜도·백분위·가중치·경계를 갱신하지 않는다. 취소 미확인·선택 자료 부족은 보류다. 원시 자료 수집·실제 취소 확인·브로커·송금·보험료 자동 견적은 이 명령의 범위가 아니다.

## 5. 과거 가격 연구 재현

다음은 현재 연간 상품 가격을 새로 정하는 실행이 아니라, 보존된 3개월·전체 기간 연구를 재현하는 경로다.

```powershell
python worker/code/step07/price_ten_year_contracts.py
python worker/code/step07/build_common_cohort_tables.py
python worker/code/step07/summarize_max_contract_benefits.py
python worker/code/step07/finalize_final_evaluation.py
```

이 경로는 기본적으로 보관된 과거 표·보고서를 다시 쓴다. 기존 산출물을 보존하려면 해당 코드의 출력 인수 또는 별도 복사본을 사용하고, 위 명령을 현재 연간 가격 실행과 섞지 않는다. `pricing_assumptions.json`, 과거 CSV·노트북은 이 재현 경로의 근거라 보존한다.

## 6. 테스트

```powershell
python -B -m unittest discover -s worker/code/step06 -p "test_*.py"
python -B -m unittest discover -s worker/code/step07 -p "test_*.py"
python -B -m unittest discover -s worker/code/pipeline -p "test_*.py"
```

`verify_current_review.py`는 연간 가격 재현·사유별 검증·파이프라인 예제·테스트를 한 번에 대조하는 보조 도구여서 보존한다. `export_notion_notes.py`와 중복 `docs/step07/NOTION.md`는 제거했으며 현재 문서는 [문서 안내](../../docs/step07/README.md)에서 읽는다.
