# 새 기상자료의 ECOD 계산

실제 지급은 고용주가 도농에서 선택한 `cancellation_reason`에 따라 `RAIN_WIND→R1·AI1`, `HEAT→R2·AI2` **하나만** 계산한다. 사유가 없으면 오류이며 지급 시 두 지수 중 큰 값을 고르지 않는다. 오프라인 [메인 모델 평가](MAIN_MODEL_EVALUATION.md)는 기존 전체 위험 탐지 방식이고, [사유별 보조 진단](REASON_SELECTED_EVALUATION.md)과 구분한다. [작업군별 잠재 보험금](EXPECTED_BENEFITS.md)도 별도로 제공한다.

## 원시 10분 관측부터 계산할 때

새로 연결한 [통합 파이프라인 실행 안내](../../code/pipeline/README.md)를 사용한다.

```powershell
python worker/code/pipeline/run_weather_pipeline.py --weather input/new_weather.csv --schedule input/work_schedule.csv --official-daily input/official_daily.csv --output-dir output/weather_run_001
```

정제·작업시간 집계·물리점수·동결 ECOD·작업군별 지수·취소 상태 반영 지급액까지 계산한다. 공식 일강수 입력은 선택이며 근거가 부족한 선행강수는 보류한다. 데이터 API 자동 수집·재학습·보험료 재산정·실제 취소 확인·송금은 실행하지 않는다. 아래 내용은 가공된 특징을 직접 넣는 기존 입력기의 설명이다.

현재 모델: `FrozenECOD_training_frozen_v1`. 입력 날짜나 입력 묶음에 따라 재학습하지 않는다. 2016~2023년 학습 꼬리분포·왜도·점수 백분위를 고정한다. 모델 자산과 해시는 `worker/code/step07/reference/ecod_model_manifest.json`에 보관한다.

## 자동화된 범위

검증된 전처리 기상 특성 CSV와 취소 사유 → 선택 ECOD 하나 → 선택 R값 → 해당 지수 경계·잠재 지급률 → 취소 확인 상태별 지급 판단을 계산한다. R1은 강수·강풍 특성 및 AI1 품질 플래그만, R2는 온열 특성 및 AI2 품질 플래그만 필요하다. 원시 기상 수집, 실제 취소 확인, 상품 등록과 송금은 별도다. 혼합 작업의 일별 합산은 상위 파일 파이프라인에서 제공하고 판매 보험료 견적과 구분한다.

## 입력 필드

| 필드 | 의미·단위 |
| --- | --- |
| station_code, work_date | 등록 관측소 코드, YYYY-MM-DD |
| work_start, work_end | 현재 모델은 08:00, 17:00만 지원 |
| cancellation_reason | `RAIN_WIND` 또는 `HEAT`. CSV나 필수 CLI 옵션 `--cancellation-reason`으로 전달. 양쪽을 주면 일치해야 함 |
| S_W, S_H | 기존 Step03 방식과 품질 검사를 거친 강풍·온열 점수, 0~100 |
| rain_full_score | 강수 최고점 조건 여부, true/false. S_R은 이 값과 동결 강수 기준으로 재계산 |
| work_rain_mm | 작업시간 강수량 mm |
| prior_24h_rain_mm | 기존 품질·복원 정책을 통과한 직전24시간 강수량 mm |
| work_max_mean_wind_mps | 작업시간 10분 평균풍속의 최대, m/s |
| work_rain_minutes | 작업시간 중 강수 지속분 |
| work_strong_wind_minutes | 작업시간 중 기존 지역별 강풍 기준 충족분 |
| work_max_temperature_c | 작업시간 최고기온 ℃ |
| work_mean_humidity_pct | 작업시간 평균 상대습도 % |
| work_heat_minutes_ge31 | 기존 온열 산식의 체감31℃ 이상 지속분 |
| AI1_model_eligible, AI2_model_eligible | 필수 품질 확인 플래그. 상위 전처리에서 true로 확인한 경우만 해당 AI를 계산. false·미확인은 계산하지 않음 |
| cancellation_confirmed | 선택 필드. true/false/unknown. 실제 취소 기록이 없으면 unknown |

일별 최고기온·강수량 두 값만으로 충분하지 않다. 기존 Step03·04 특성 집계 정의와 단위를 따라야 한다. 결측 필드는 빈칸으로 전달하며 0으로 채우지 않는다. 품질 보류가 있으면 적격 플래그를 false로 넘긴다. 지원하지 않는 관측소의 강수 보정 기준이 없으면 필요한 지수가 결측이 되어 확인 대기할 수 있다.

## 실행

저장소 루트에서 실행한다. 기본 일급은 142,300원이고 계약 일급을 명시할 수 있다.

```powershell
python worker/code/step07/score_ecod_weather.py --features worker/code/step07/reference/new_weather_example.csv --output output/ecod_prediction_example.csv --work-group OPEN_FIELD_HARVEST --daily-wage 142300 --cancellation unknown --cancellation-reason HEAT
```

예시 입력은 과거 공개 기상 특성의 형식 예시이며 취소·지급 실적이 아니다. 출력은 기존 파일을 덮어쓰지 않으므로 새 경로를 사용한다. 실제 새 날짜도 동일한 필드로 입력한다.

## 출력과 지급 상태

출력에는 취소 사유·선택 target_index·decision_policy_version·ECOD 알고리즘·모델 해시·선택한 AI/R값·잠재 지급률과 지급 상태가 포함된다. 미선택 AI/R값과 미선택 물리점수 열은 빈 값이며 0이 아니다. 모델·정책 버전은 계약 시점 스냅샷과 함께 보존하고 기존 계약을 소급 변경하지 않는다.

| 상태 | 의미 |
| --- | --- |
| pending / cancellation_unconfirmed | 취소 미확인. 기상 점수가 있어도 지급 확정하지 않음 |
| pending / missing_weather | 취소는 확인됐지만 필요한 지수·보정 기준 등이 결측 |
| not_payable / no_cancellation | 취소가 없어 미지급 |
| not_payable / weather_below_threshold | 취소는 확인됐지만 기상 지급 경계 미달 |
| payable / conditions_met | 입력된 취소 확인과 기상조건상 계산되는 지급액. 실제 송금 실행은 아님 |

잠재 지급률은 실제 지급 여부와 구분한다. 지급 확인을 위해 CLI의 취소 값을 임의로 true로 두어서는 안 된다.

## 검증과 한계

전체 보관 관측일의 ECOD 점수를 동결 참조에서 재계산하고 원본 ECOD 점수와 대조했다. 새 입력 경로로 같은 과거 기상 특성을 재입력해 물리점수·AI 점수를 대조하는 테스트도 포함한다. 입력에 극단값을 추가하거나 한 건씩 나눠도 다른 행의 점수가 변하지 않는지 확인한다.

이것은 계산 일관성·결측 처리·미확인 취소 처리의 검증이다. 실제 취소·손실 예측이 정확하다거나 새로운 지역·기후에서 성능이 보장된다는 뜻은 아니다. 실시간 수집부터 지급까지의 운영 서비스가 완성된 상태도 아니다.
