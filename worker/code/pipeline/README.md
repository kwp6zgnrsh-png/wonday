# 새 10분 날씨 → ECOD → 지급 계산

저장소 루트에서 실행하는 **파일 입력 기반 추론 파이프라인**이다. 원시 CSV 정제, 작업일 집계, Step03 물리점수, 동결 ECOD, Step05 plan2 작업군 가중치, Step06 지급 정책을 한 명령으로 연결한다. 기존 경계·가중치·20/40/70%는 변경하지 않는다.

```text
원본 10분 날씨 CSV + 작업일정 CSV (+ 공식 일강수 CSV)
  → 열·시각·센서값 정제 / 누적강수 → 구간강수
  → 08:00~17:00 및 직전 24시간 특징 집계
  → 기존 Step03 강수·강풍·온열 점수
  → 고용주가 선택한 취소 사유 확인: RAIN_WIND 또는 HEAT
  → RAIN_WIND이면 AI1·R1만 / HEAT이면 AI2·R2만
  → 고정 경계·지급률 + 일급 + 취소 확인값
  → 일별 계산 결과 + 계약별 합계 + 실행 manifest
```

Step01 누적강수 변환 규칙, Step03 특성·물리점수, Step04 공식 일강수 복원, Step07의 사유 선택 `predict_records`, Step06의 `evaluate_selected_claim`을 연결한다. 현재 버전은 `raw-weather-frozen-ecod-reason-selected-v2`다. `cancellation_reason`은 필수이며 점수가 높은 사유로 바꾸지 않는다. 선택하지 않은 ECOD·R값은 계산하지 않으며 빈 값으로 출력한다. 새 입력으로 분위수·ECOD·가중치·경계를 학습하지 않는다.

## 바로 실행

Python 3.10 이상. 예시는 **가상 날씨·가상 계약**이며 실제 관측·청구자료가 아니다.

```powershell
python -m pip install -r worker/code/pipeline/requirements.txt
python worker/code/pipeline/run_weather_pipeline.py --weather worker/code/pipeline/examples/weather_rda.csv --schedule worker/code/pipeline/examples/schedule.csv --official-daily worker/code/pipeline/examples/official_daily.csv --output-dir output/weather_pipeline_demo
```

성공하면 `output/weather_pipeline_demo/run_manifest.json`이 생성된다. 재실행할 때는 새 출력 폴더 이름을 사용한다. 기존 폴더는 덮어쓰지 않는다.

## 실제 데이터 입력

```powershell
python worker/code/pipeline/run_weather_pipeline.py --weather input/new_weather.csv --schedule input/work_schedule.csv --official-daily input/official_daily.csv --output-dir output/weather_run_001
```

공식 일강수 파일이 없으면 `--official-daily`를 생략할 수 있지만 자정 강수나 선행강수가 불완전하면 지급 계산이 보류될 수 있다. 복수 날씨 파일은 `--weather 파일1.csv --weather 파일2.csv`로 전달한다. 동일 관측의 정확한 중복은 합치고, 서로 다른 중복은 오류로 중단한다. 오류는 새 결과 폴더를 게시하기 전에 검출한다.

### 원본 형식: `--input-format rda` (기본)

UTF-8 CSV이며 다음 열을 사용한다. 추가 열은 무시한다. 작업일정에 지정한 관측소만 선택하며 도명으로 지역을 추정하지 않는다.

| 열 | 의미 |
| --- | --- |
| `station_code` | 관측소 코드, 앞의 0 보존 |
| `날짜` | 한국시간 10분 구간 종료시각, `2026-07-15 08:10` |
| `기온( ℃ )` | 기온 ℃ |
| `습도( % )` | 상대습도 % |
| `풍속( m/s )` | 10분 평균풍속 m/s |
| `강수량( mm )` | 일 누적강수량 mm. 10분 증가량을 이 열에 넣으면 안 됨 |

`24:00`은 다음 날 `00:00`으로 정규화한다. `00:10` 증가량은 당일 누적값이며 다른 시각은 연속 10분 누적값의 차이다. 시간 간격이 빠지거나 누적값이 감소하면 그 증가량은 결측이다. `00:00`의 0은 초기화일 수 있어 전날 일강수 총량으로 단정하지 않는다. STEP01과 같이 유효한 공식 전날 일강수량을 우선 사용하고, 없으면 양수인 자정 관측만 누적 총량 후보로 사용한다. 강수 증가량은 소수점 셋째 자리로 반올림한다.

### 기존 정제 파일: `--input-format clean`

다음 열을 사용한다.

```text
station_code,observed_at,temperature_c,humidity_pct,wind_mps,rain_10min_mm
```

`rain_10min_mm`은 이미 변환된 증가량이다. 다시 차분하지 않는다. `gust_mps`, `daily_cumulative_rain_mm`은 선택 열이다. 공식 일강수로 선행강수 복원을 검증하려면 원래 누적값도 제공해야 한다. 필수 열은 생략할 수 없으며 결측은 빈 셀로 기록한다.

### 작업일정

| 열 | 필수 | 의미 |
| --- | --- | --- |
| `contract_id` | 필수 | 계약 식별자. 실명·주민번호 대신 내부 식별자 사용 |
| `station_code` | 필수 | 해당 작업일의 관측소 |
| `work_date` | 필수 | `YYYY-MM-DD` |
| `work_group` | 필수 | 아래 6개 작업군 코드 중 하나 |
| `cancellation_reason` | 필수 | 플랫폼에서 고용주가 선택한 `RAIN_WIND` 또는 `HEAT`. 날씨로 추정하지 않음 |
| `daily_wage` | 필수 | 해당 작업일의 양수 일급 |
| `cancellation_confirmed` | 선택 | `true`, `false`, `unknown`. 생략 시 미확인 |
| `work_start`, `work_end` | 선택 | 기본 `08:00`, `17:00`. 다른 작업창은 거부 |
| `is_mountain` | 선택 | 기본 `false`. 현재 고정 참조 파이프라인은 비산지 지원 |

```text
OPEN_FIELD_HARVEST
OPEN_FIELD_TRANSPLANTING
OPEN_FIELD_PESTICIDE_SPRAYING
FACILITY_HARVEST
FACILITY_TRANSPLANTING
FACILITY_PESTICIDE_SPRAYING
```

하나의 계약에 날짜별로 다른 작업군·일급을 지정할 수 있다. **계약별 하루 한 작업군·한 관측소만** 지원하며 같은 계약·날짜의 중복은 거부한다. 여러 계약이 같은 관측소·날짜를 사용해도 취소 확인값과 일급은 각각 적용된다. 혼합 일정의 일별 지급액 합산이며 혼합 계약의 판매 보험료 견적 기능은 아니다.

### 공식 일강수 자료

기존 Step04의 검증된 형식을 사용한다.

```text
station_code,observation_date,daily_rain_mm,data_status
486803A001,2026-07-14,0,valid
```

`observation_date`는 일강수 관측일이며 작업일의 전날 자료가 필요하다. `data_status=valid`인 자료만 사용한다. 기존 `source_queries` 열도 허용한다. 관측소·날짜 중복은 거부한다. 다른 선행 구간 결측을 일강수 총량으로 임의 분배하지 않는다. 복원 근거와 원래 유효 관측 수는 특징 CSV에 남는다.

## 필요한 관측 범위와 결측

R1은 작업시간 강수·풍속 54개 및 직전24시간 강수 144개가 필요하다. 누적강수 차분을 위해 **전날 08:00부터 당일 17:00까지** 제공한다. R2는 당일 08:10~17:00 기온·습도 54개만 필요하며 전날 강수·풍속 자료는 요구하지 않는다. R1만 요청하면 기온·습도 열을, R2만 요청하면 강수·풍속 열을 생략할 수 있다. 공통 필드는 관측소·시각이다. 여러 사유를 같은 입력 파일로 처리하면 필요한 열의 합집합을 제공한다.

센서 결측·무한대·잘못된 숫자와 범위 밖 습도/음수 풍속·강수는 결측으로 기록한다. 원시 행별 결측 집계는 manifest에 기록한다. 빠진 관측을 정상 0으로 채우지 않는다. 부분 관측에서 최고점 경계가 확인돼도 AI 필수 특징이 부족하면 지급은 보류될 수 있다. 미지원 관측소/분위수 결측을 새로운 자료로 학습해 보완하지 않는다. 기존 AI1 제외 관측소 정책도 유지한다.

## 출력

| 파일 | 내용 |
| --- | --- |
| `weather_clean.csv` | 선택 관측소의 정제된 10분 구간 자료 |
| `weather_features.csv` | 관측소·작업일별 물리점수·AI 입력·유효 구간 수·품질/복원 근거 |
| `predictions.csv` | 계약·작업일별 취소 사유·target_index·선택 ECOD/R값·잠재 지급액·취소 반영 지급 상태. 미선택 값은 빈 값 |
| `contract_totals.csv` | 계약별 예정일·보류일·확정 계산액 소계·잠재 지급액 합계 |
| `run_manifest.json` | 완료 표식. 입력/출력/모델/정책/실행 코드 해시와 상태 집계 |

필수 날씨 누락이 있으면 `potential_weather_total_krw`는 빈 값이다. 취소 미확인 등 보류가 있으면 `claim_total_krw`도 빈 값이다. 이미 계산 가능한 금액만 `known_*_subtotal_krw`로 별도 제공한다. **빈 합계는 0원이 아니다.**

실제 보험료와 구분하기 위해 이 파이프라인에서는 판매 보험료를 계산하지 않는다. [현재 작업군별 잠재 보험금](../../docs/step07/EXPECTED_BENEFITS.md)과 [사유별 성능](../../docs/step07/REASON_SELECTED_EVALUATION.md)을 따른다. 새 입력을 누적해 자동으로 과거 가격표에 섞지 않는다. RabbitMQ consumer/publisher와 실제 송금은 아직 포함하지 않는다.

## 검증

```powershell
python -m unittest discover -s worker/code/pipeline -p "test_*.py" -v
python -m unittest discover -s worker/code/step06 -p "test_*.py"
python -m unittest discover -s worker/code/step07 -p "test_*.py"
```

원본/정제 입력의 동일 결과, 독립적으로 구성한 하루 특징과 ECOD 계산 일치, 자정 초기화·공식 일강수 처리, 기타 결측 보류, 6개 작업군·계약별 취소 분리, 혼합 일정의 미확정 합계, 24:00·중복·작업창·덮어쓰기 방지를 검증한다. 기존 Step07 테스트는 74,215행의 준비된 특징으로 물리점수·ECOD·지급 회귀를 검증한다. 전체 과거 원시 CSV를 이 신규 정제 경로에 재투입한 전량 검증과는 구분한다.

Step04 기존 집계기와 신규 집계의 AI 입력 8개도 같은 관측으로 정확히 대조한다. 강수 합산 순서를 유지해 부동소수점 차이가 동결 ECDF의 동점 경계에서 점수를 바꾸지 않게 했다. 구축 시 신규 파이프라인 10개, Step03 31개, Step06 32개, Step07 41개, 총 114개 테스트를 통과했다.

이후 불필요한 후보/이전 보험료 코드를 정리했다. 현재 보존한 전체 테스트는 145개(연구 비교 포함), 최종 파이프라인·Step03·현재 Step06·Step07은 93개다. 현재 지급 계산 검증을 유지하면서 폐기한 코드의 전용 테스트를 제거한 것이며, 정리 후 전체 성능·금액표 재현 결과도 일치했다. [정리 내역](../../docs/CLEANUP_20261201.md).

외부 날씨 API 수집, 정기 실행/실시간 감시, 재학습, 실제 취소 확인, 상품 요율 승인, 송금은 포함하지 않는다. 입력 파일이 준비되면 한 명령으로 실행하는 단계이며 자동 수집 서비스는 별도 연결해야 한다.
