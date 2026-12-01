# 보험 서버 ↔ ECOD 모델 서버 계산 API 명세 v1

상태: **구현 기준 제안 명세**. 현재 저장소의 파일 기반 파이프라인과 보험 DB/DTO를 확인해 작성했다. 아래 HTTP 엔드포인트·JSON 어댑터·요청 이력 저장·인증은 아직 구현된 기능이 아니다. 기존 CLI의 함수들을 이 계약에 맞게 감싸는 작업이 필요하다.

기계 판독 명세: [OpenAPI](weather-assessment.openapi.json). 전체 199개 관측을 담은 [정상 요청](examples/request.calculated.json), [해당 응답](examples/response.calculated.json), [취소 미확인 응답](examples/response.pending.json), [자료 결측 응답](examples/response.partial.json)을 제공한다. 예시는 가상 날씨·가상 접수이며 실제 보험 사고가 아니다.

## 1. 핵심 합의

1. 보험 서버가 선정 관측소·약정 스냅샷·취소 확인·적용 모델/정책을 고정해서 보낸다. 모델 서버는 DB를 직접 조회하지 않는다.
2. **한 번의 요청으로 R1·R2를 모두 계산**하고 현재 공통 정책에 따라 최고 단계 하나를 적용한다. `HEAT`를 이유로 R1을 생략하거나 `RAIN/WIND`를 이유로 R2를 생략하지 않는다.
3. `weather_reason_code`는 취소 사유와 참고 위험군 표시다. 현재 지급 정책의 지수 선택 필터가 아니다. 사유별 지수 하나만 지급에 쓰려면 별도의 정책 버전·성능/보험료 재검증이 필요하다.
4. 기상 산출 상태와 취소 확인을 반영한 지급 계산 상태는 별개다. 점수가 계산돼도 지급액은 보류될 수 있다.
5. 모델은 점수·잠재 지급률·산식상 지급액을 반환한다. 보험 서버가 보장기간·상품 대상·청구 중복·계약 한도·승인·송금을 최종 처리한다.

## 2. 엔드포인트

```http
POST /internal/v1/weather-assessments
Authorization: Bearer <insurance-to-model 전용 서비스 토큰>
Content-Type: application/json
Accept: application/json
```

보험 서버가 호출하고 모델 서버가 JSON으로 동기 응답한다. 운영 호스트/포트는 배포 설정으로 지정한다. 브라우저 세션이나 기존 농업↔보험 토큰을 재사용하지 않고 별도 서비스 인증을 구현한다. 쿠키/CSRF 기반 관리자 API와 구분하며 응답은 `Cache-Control: no-store`로 제공한다. 임의 콜백 URL을 요청으로 받지 않는다.

초기 제안: 연결 제한 3초·전체 응답 제한 30초. 429/503/네트워크 실패는 같은 요청 본문·같은 `request_id`로 재시도한다. 영구 입력 오류는 수정 없이 반복하지 않는다.

## 3. 요청 상위 필드

필수 필드는 키 누락을 허용하지 않는다. nullable은 값을 모를 때 JSON `null`을 사용할 수 있다는 뜻이며, 숫자 0과 다르다.

| 필드 | 타입 | 필수 | 출처/정의 |
| --- | --- | --- | --- |
| `schema_version` | string | O | 고정 `weather-assessment.v1` |
| `request_id` | string, 1~100자 | O | 보험 서버가 생성한 계산 요청 고유 ID |
| `claim_case_id` | positive integer | O | `claim_case.id` |
| `contract_id` | positive integer | O | `claim_case.contract_id` |
| `station_code` | string | O | `claim_weather_station.station_id` → `weather_station.station_code` |
| `weather_reason_code` | enum | O | `platform_work_event.source_payload.weatherReasonCode`: `RAIN`, `WIND`, `HEAT` |
| `cancellation_confirmed` | boolean/null | O | 보험 서버가 접수/원 이벤트를 검증한 작업 취소 확인값. null은 미확인 |
| `source_event` | object | O | 아래 이벤트 식별/유형 |
| `work` | object | O | 확정된 근무 약정 |
| `benefit_basis` | object | O | 상품/계약에 고정한 보장기준액. 현재 초안은 FIXED·142300·KRW |
| `model_reference` | object | O | 계약에 고정할 모델·가중치·정책 버전 |
| `weather_sources` | array, 0~4개 | O | 사용한 원본 수집본의 식별·정규화 정보 |
| `observations` | array, 0~300개 | O | 원본 단위를 보존한 10분 관측. 비어 있으면 자료 대기로 처리 |
| `official_daily_rainfall` | array, 0~1개 | O | 작업 전날의 검증된 일강수 총량. 없으면 빈 배열 |

`source_event` 필드:

| 필드 | 타입 | 출처/정의 |
| --- | --- | --- |
| `event_id` | positive integer | `claim_case.trigger_event_id` → `platform_work_event.id` |
| `source_version` | string | `platform_work_event.source_version` |
| `change_type` | enum | v1은 `CANCELLED`만 지원. `EARLY_ENDED`는 전일 취소와 같은 금액으로 자동 처리하지 않음 |

OTHER·농장 사정·조기 종료 등은 현재 전일 기상취소 모델의 지급 대상으로 자동 변환하지 않는다. 보험 서버가 별도 검토 경로로 분기한다.

## 4. work: 약정·작업군 및 보장기준액

| 필드 | 타입 | 필수 | 현재 출처/검증 |
| --- | --- | --- | --- |
| `work_date` | YYYY-MM-DD | O | `work_snapshot.agreedWorkDate` |
| `work_start` | offset date-time | O | `agreedStartAt`. 예: `2026-07-15T08:00:00+09:00` |
| `work_end` | offset date-time | O | `agreedEndAt`. 예: `2026-07-15T17:00:00+09:00` |
| `timezone` | enum | O | `agreedTimeZone`: `Asia/Seoul` 또는 `GMT+9` |
| `agreed_crop_code` | string | O | `agreedCropCode`, 문자열 그대로 |
| `agreed_work_type_code` | string | O | `agreedWorkTypeCode`, 예: `0058`. 앞의 0 보존 |
| `work_group_id` | enum | O | 아래 6개 중 보험 서버가 확정한 값 |
| `work_group_source` | enum | O | `AGREED_SNAPSHOT` 또는 `APPROVED_CODE_PAIR_MAPPING` |
| `work_group_mapping_version` | string/null | O | 확정 약정 직접 사용 시 null, 코드 조합 매핑이면 승인된 불변 매핑 버전 |
| `is_mountain` | boolean | O | 현재 동결 파이프라인은 false만 지원 |

현재 동결 모델은 **현지 기준 같은 날 08:00~17:00**만 지원한다. 오프셋을 같은 순간의 한국시간으로 변환한 뒤 `work_date`와 일치하는지 검증한다. 다른 근무시간을 08~17로 강제 치환하지 않고 422 `UNSUPPORTED_WORK_WINDOW`를 반환한다. 휴게시간을 임의 차감하지 않는다. 산지 true·다른 시간대도 현 버전에서는 미지원 오류다.

### benefit_basis: 실제 일급과 구분

최신 저장소의 약관 초안 v0.5는 실제 근로 일급과 관계없이 **고정 보장기준액 142,300원**을 사용한다. 따라서 현재 API 제안은 `benefit_basis={"basis_type":"FIXED","amount_krw":142300,"currency":"KRW"}`를 필수로 받는다. 보험 서버가 `insurance_contract.product_version_id`에 연결된 상품/계약 지급 설정에서 고정해 전달하며, 해당 설정을 저장할 명시적 키는 연동 구현 때 추가해야 한다. 근로 약정의 `agreedDailyWage`로 이 금액을 대체하지 않는다. 실제 약정 일급은 보험 서버에 보존하고 현재 모델 요청에는 보내지 않아도 된다.

기존 파이프라인의 `daily_wage` 인수에는 어댑터가 이 **보장기준액**을 전달한다. 함수의 가변 금액 지원과 현재 상품의 고정 기준을 구분한다. API v1에서 다른 금액/통화/방식은 422 `UNSUPPORTED_BENEFIT_BASIS`다. 약관은 검토용 초안이므로 실제 상품 확정 시 계약에 고정할 지급 설정도 함께 확정해야 한다.

### 작업군 매핑의 실제 상태

현재 코드의 `FarmWorkResponse.Assignment`와 농업 약정에는 **`agreedWorkGroupId`가 이미 추가돼 있다.** 값이 있는 확정 스냅샷은 그것을 우선 사용한다. 과거 스냅샷에는 null/누락이 가능하다.

| work_group_id | 의미 |
| --- | --- |
| OPEN_FIELD_HARVEST | 노지 수확 |
| OPEN_FIELD_TRANSPLANTING | 노지 정식 |
| OPEN_FIELD_PESTICIDE_SPRAYING | 노지 농약 살포 |
| FACILITY_HARVEST | 시설 수확 |
| FACILITY_TRANSPLANTING | 시설 정식 |
| FACILITY_PESTICIDE_SPRAYING | 시설 농약 살포 |

과거 약정에서 코드 조합을 사용한다면 보험 서버가 **승인된 `(agreedCropCode, agreedWorkTypeCode) → work_group_id` 표**를 적용하고 버전을 함께 보낸다. 모델 서버는 같은 버전의 표로 조합·결과를 검증한다. 미등록 조합·표 미배포·해석 불명확은 422 `WORK_GROUP_UNRESOLVED`, 확정 약정/승인 매핑과 ID 불일치는 422 `WORK_GROUP_MISMATCH`다.

현재 저장소에 모든 조합을 확정한 운영 매핑표는 없다. `crop-codes.json`/`work-type-codes.json`은 이름 카탈로그이지 작업군 확정표가 아니다. 시설/노지가 명시되지 않은 작목을 모두 노지로 넣지 않는다. `0058=수확`, `0038=아주 심기`는 확인되지만, `0052=병해충 방제` 전체를 농약 살포로 간주해서는 안 된다. 이식·방제 방식 등 모호한 조합은 검토/명시적 작업군 확인이 필요하다. 매핑표가 배포되기 전 v1 운영은 `AGREED_SNAPSHOT` 경로만 사용한다.

## 5. observations: 모델 서버에 보낼 기상 원시값

**R1/R2 배열을 나누지 않고 같은 관측 배열**을 보낸다. `stn_Cd`/`station_code`, `date`/`observed_at`처럼 같은 의미의 필드를 중복 전송하지 않는다. 관측소는 상위 `station_code` 하나이며 원본 수집 정보와 일치해야 한다.

| observations[] 필드 | 타입 | 필수 | DB 출처/단위 |
| --- | --- | --- | --- |
| `observed_at` | offset date-time | O | `weather_observation.observed_at`의 UTC 순간을 Z 또는 오프셋 포함 ISO 8601로 직렬화 |
| `temperature_c` | number/null | O | `temperature_c`, ℃. 원본 temp |
| `humidity_pct` | number/null | O | `humidity_pct`, 0~100%. 원본 hum |
| `wind_speed_mps` | number/null | O | `wind_speed_ms`, **10분 평균풍속**, m/s. 원본 필드 wn |
| `rainfall_cumulative_mm` | number/null | O | `rainfall_mm`, **일 누적강수**, mm. 원본 rn |
| `source_collection_id` | positive integer | O | `source_collection_id` |
| `source_observation_date` | YYYY-MM-DD | O | `source_observation_date` |
| `source_observed_at` | string | O | 원래 `2026-07-14 24:00` 등의 표기. `source_observed_at` |
| `value_quality` | object | O | `value_quality_json`의 temp/hum/wn/rn을 아래 표준 키로 변환 |

`value_quality`는 `temperature_c`, `humidity_pct`, `wind_speed_mps`, `rainfall_cumulative_mm` 네 키를 모두 포함하며 값은 `OBSERVED`, `MISSING`, `INVALID`다. `OBSERVED`면 유한한 범위 내 숫자, 나머지는 null을 보낸다. 상태와 값이 모순되면 422 `INVALID_QUALITY_VALUE`다. JSON NaN/Infinity와 문자열 숫자는 허용하지 않는다. 행 전체가 INCOMPLETE라는 이유만으로 정상인 다른 필드까지 삭제하지 않는다.

현재 `max_wind_speed_ms`가 최대 10분 평균인지 실제 순간풍속인지 검증되지 않았으므로 gust로 보내지 않는다. 이 v1 입력은 `gust_mps`를 받지 않고 현재 관측 계약대로 평균풍속을 사용한다. `S_R/S_W/S_H/AI1/AI2`를 보험 서버가 계산해서 보내지 않는다.

### UTC 변환

DB가 `2026-07-14 23:10:00` UTC이면 `2026-07-14T23:10:00Z` 또는 `2026-07-15T08:10:00+09:00`으로 보낸다. 단순히 DB 숫자에 `+09:00`만 붙이지 않는다. 모델 어댑터는 오프셋을 해석해 한국시간으로 변환한 후 기존 파이프라인의 timezone 없는 KST 시각으로 전달한다. 분은 10분 배수, 초·소수초는 0이어야 한다.

### 요청 기간과 기대 구간 수

작업일 D, 08:00~17:00 기준:

| 용도 | 종료시각 기준 범위 | 필요한 구간 |
| --- | --- | ---: |
| 작업 중 특징 | D 08:10~17:00 | 54 |
| 직전 24시간 강수 | D-1 08:10~D 08:00 | 144 |
| 첫 구간 차분 기준점 | D-1 08:00 | 1개 누적값 |
| 원본 요청 범위 | **D-1 08:00~D 17:00, 양끝 포함** | 보통 **199개 시각** |

보험 DB 조회도 현지 양끝을 UTC로 변환한 범위로 한다. 작업시간 54개만 보내면 R2는 계산될 수 있어도 선행강수가 필요한 R1·최종 잠재 지급액은 보류될 수 있다. 이전 24시간의 기온·습도·풍속은 해당 특징의 필수값이 아니며, null이어도 작업시간 필수값이 완전하면 그 지수를 막지 않는다. 범위 밖 자료는 이 API에서는 422로 거부해 요청 범위를 고정한다.

### 원본 선택·중복

`weather_collection_job.last_collection_id`로 선택한 원본에 대해 `weather_collection_normalization.state=SUCCEEDED`, `normalization_version=rda-tenmin-v1`인 행을 조회한다. 관측소·시각만으로 다른 수집본을 합치거나 MAX(id)로 최신 관측을 고르지 않는다.

`weather_sources[]`는 `collection_id`, `observation_date`, `normalization_version`, `payload_sha256`을 포함한다. 각 관측의 source ID·관측일이 이 목록과 맞아야 한다. 같은 시각·같은 값/품질의 정확한 중복은 하나로 계산하되 원본 목록은 남긴다. 같은 시각의 다른 값/품질은 409 `CONFLICTING_OBSERVATIONS`로 반환한다.

특히 전날 24:00과 당일 00:00은 같은 순간이지만 누적강수 의미가 다를 수 있다. 원래 날짜·표기를 보존하고, 현재 단일시각 파이프라인에 모순된 두 행을 그대로 넣지 않는다. 임의 최신값·평균·최댓값으로 해결하지 않는다. 별도 검증된 경계 정규화 규칙이 없다면 충돌로 검토한다.

## 6. official_daily_rainfall: 자정·선행강수 근거

| 필드 | 타입 | 필수 | 의미 |
| --- | --- | --- | --- |
| `station_code` | string | O | 상위 관측소와 동일 |
| `observation_date` | YYYY-MM-DD | O | D-1 |
| `daily_rain_mm` | number/null | O | 검증된 해당 날짜 일강수 총량 |
| `data_status` | enum | O | `VALID`, `MISSING`, `INVALID` |
| `source_reference` | string | O | 보험 서버에 보관한 공식 원자료의 식별자. 서버가 가져갈 URL이 아님 |
| `source_sha256` | 64자 SHA256 | O | 해당 공식 원자료 해시 |

현재 확인한 보험 DB에는 이 검증된 일강수 자료의 전용 조회 경로가 없다. 별도 공식 자료 수집/보관을 연결하거나 빈 배열을 보낸다. 일 누적값의 MAX/SUM으로 총량을 만들어 넣지 않는다.

VALID 자료만 사용한다. 같은 관측소·전날의 총량을 자정 차분과 기존 Step04 복원 검증에 적용하며, 기타 구간 결측을 나누어 채우지 않는다. 자정 0만 보고 전날 강수 0으로 단정하지 않는다. 근거가 부족하면 보류한다. 어댑터는 대문자 상태를 기존 `load_daily`의 `valid/missing/invalid`로 변환한다.

## 7. model_reference: 버전 고정

| 필드 | 필수 값/출처 |
| --- | --- |
| `algorithm` | `FrozenECOD_training_frozen_v1` |
| `model_manifest_sha256` | `ecod_model_manifest.json` 파일의 SHA256 |
| `rule_version` | `plan2_shared_reference_heat88_20_40_70_v1` |
| `weights_sha256` | 현재 shared policy가 참조하는 Step05 weights SHA256 |

보험 서버가 상품/계약의 고정 계산 설정에서 보내고 모델 서버가 로드한 자산과 대조한다. 현재 상품 JSON에 이 키가 모두 저장됐다고 가정하지 않으며, 연결 구현 때 고정 설정을 추가해야 한다. 현재 서버에 없는 과거 버전은 409 `MODEL_VERSION_MISMATCH`로 거부한다. 요청마다 최신 버전으로 자동 대체하지 않는다.

현재 모델 manifest SHA256: `0801d90d4e3b86552f270fee65ae33c9da78fd3e4fba608688ba06e36f903dc0`.

현재 weights SHA256: `004764129dbb77da5dc83bd0880fb021ac9b89f1b28b89693f23eb88d98ae05e`.

## 8. 모델 서버 내부 처리

1. 요청/버전/작업군/시간/원본/품질 계약 검증.
2. JSON 관측을 KST 원시 RDA 형식으로 변환. 누적강수는 그대로 전달하고 공식 일강수 근거 연결.
3. 기존 파이프라인의 정제·구간강수·작업시간 및 직전 24시간 특징 계산.
4. Step03 물리점수, 고정 학습 기준 ECOD AI1·AI2 계산. 새 요청으로 재학습하지 않음.
5. 작업군별 plan2 가중치로 R1·R2 계산. 지수는 기존처럼 소수점 6자리 반올림 후 경계 비교.
6. 각 지수의 단계·지급률 및 두 지수 중 최고 단계 산출.
7. 기존 취소 확인 게이트와 보장기준액을 적용해 산식상 지급액 반환.

| 단계 | R1 경계 | R2 경계 | 지급률 |
| --- | ---: | ---: | ---: |
| 1 | 61.1 | 88.0 | 0.20 |
| 2 | 66.4 | 93.3 | 0.40 |
| 3 | 73.0 | 98.7 | 0.70 |

경계 이상(>=)부터 적용한다. 미발동은 0. 두 지수 지급률을 합산하지 않는다. 금액은 `보장기준액 × 적용 지급률`을 원 단위 ROUND_HALF_UP으로 계산한다. AI 점수는 반올림 전 값을 지수 산식에 사용한다. 응답을 보기 좋게 반올림한 AI 값으로 다시 지급액을 계산하지 않는다.

AI 점수와 R1/R2는 0~100 지수이며 취소 확률이나 피해 확률이 아니다. R2가 82.4라면 온열 첫 경계 88 미만이므로 R2 자체는 미발동이다. 현재 OR 정책에서는 R1이 발동하면 별도로 최고 단계를 적용할 수 있다.

## 9. 성공 응답: HTTP 200

| 필드 | 의미 |
| --- | --- |
| `schema_version`, `request_id`, `claim_case_id`, `contract_id` | 요청과 상관관계 확인 |
| `station_code`, `work_group_id`, `work_date`, `benefit_basis` | 실제 사용한 고정 조건 |
| `status` | `CALCULATED`(두 지수 계산), `PARTIAL`(한 지수만 계산), `WAITING_FOR_DATA`(둘 다 미계산) |
| `reason_target_index` | 사유상 참고 지수: RAIN/WIND→R1, HEAT→R2. 지급 선택과 구분 |
| `indices.R1`, `indices.R2` | 각 지수의 상태·최종 점수·단계·지급률·부족 특징 목록 |
| `component_scores` | S_R·S_W·S_H·AI1·AI2. 미계산은 null |
| `weather_payout` | 취소와 무관한 기상조건의 최고 단계·잠재 지급률·잠재 지급액 |
| `claim_calculation` | 취소 확인까지 적용한 PAYABLE/NOT_PAYABLE/PENDING 및 산식상 금액 |
| `data_quality` | 필요/유효 구간 수·누락 특징·선행강수 출처 |
| `model_reference` | 요청과 대조한 실제 모델/가중치/정책 |
| `audit` | 요청 본문·실행 코드·정책 해시, 파이프라인 버전 |

API의 `audit.pipeline_code_sha256`는 `run_weather_pipeline.py`를 UTF-8 원문 기준 CRLF→LF만 정규화한 바이트의 SHA256이다. Windows/Linux 체크아웃 차이를 제거한다. 기존 CLI manifest의 원시 파일 바이트 해시와 다를 수 있으므로 이름이 비슷하다는 이유로 혼용하지 않는다. 정책·모델 manifest는 저장된 파일의 SHA256, 요청 본문은 아래 멱등성 규칙의 원본 바이트 SHA256을 사용한다.

`indices.*`는 `{status, score, stage, payout_rate, missing_features}`다. 계산되면 상태 CALCULATED이며 점수/단계/율은 숫자다. 미계산은 WAITING_FOR_DATA이고 세 값은 null이다. 0점·0단계·0%는 실제 계산된 미발동이다.

`weather_payout.applied_index`는 R1/R2/BOTH_TIED/NONE/null이다. 같은 양수 단계면 BOTH_TIED지만 한 번만 지급한다. 두 지수가 0단계면 NONE, 어느 한 지수라도 미계산이면 null이며 잠재 합계도 null이다.

### 산출 응답 예시

동봉한 가상 입력을 현재 파이프라인으로 계산한 수치다. 실제 HTTP 응답 실행 이력이라는 뜻은 아니다.

```json
{
  "request_id": "example-heat-001",
  "claim_case_id": 123,
  "status": "CALCULATED",
  "reason_target_index": "R2",
  "indices": {
    "R1": {"status": "CALCULATED", "score": 8.771778, "stage": 0, "payout_rate": 0.0, "missing_features": []},
    "R2": {"status": "CALCULATED", "score": 99.998899, "stage": 3, "payout_rate": 0.7, "missing_features": []}
  },
  "weather_payout": {"status": "CALCULATED", "applied_index": "R2", "stage": 3, "rate": 0.7, "potential_amount_krw": 99610},
  "claim_calculation": {"status": "PAYABLE", "reason": "conditions_met", "rate": 0.7, "amount_krw": 99610, "pending_reasons": []}
}
```

상위 표의 기타 필드까지 포함한 완전한 JSON은 동봉한 예시 파일을 따른다.

### 취소·결측 처리의 우선순위

| 조건 | claim_calculation |
| --- | --- |
| cancellation_confirmed=null | PENDING / cancellation_unconfirmed / 금액 null |
| cancellation_confirmed=false | NOT_PAYABLE / no_cancellation / 금액 0 |
| true이나 지수 중 하나 미계산 | PENDING / missing_weather / 금액 null |
| true, 두 지수 계산, 미발동 | NOT_PAYABLE / weather_below_threshold / 금액 0 |
| true, 두 지수 계산, 발동 | PAYABLE / conditions_met / 단계 금액 |

기존 `evaluate_claim`의 순서다. `pending_reasons`에는 미확인 취소와 날씨 부족을 함께 기록할 수 있지만 대표 reason은 이 순서를 따른다. 점수 계산 실패와 취소 없음으로 인한 미지급을 섞지 않는다. PAYABLE은 모델 산식상 결과이며 지급 승인/송금 완료가 아니다.

## 10. 오류와 재시도

오류는 `{schema_version, request_id, claim_case_id, error:{code,message,retryable,details}}` 형식이다. 파싱 불가로 ID를 읽지 못한 경우 ID는 null이다.

| HTTP | code | 처리 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | 필수 키·타입·시각 형식 오류 수정 |
| 401/403 | UNAUTHORIZED / FORBIDDEN | 서비스 인증/권한 확인 |
| 409 | REQUEST_ID_CONFLICT | 같은 request_id에 다른 본문. 새 요청 ID 필요 |
| 409 | REQUEST_IN_PROGRESS | 같은 ID 계산 중. Retry-After에 따라 동일 본문 재시도 |
| 409 | MODEL_VERSION_MISMATCH | 계약 고정 모델/정책을 제공하는 서버로 전달. 최신 버전 대체 금지 |
| 409 | CONFLICTING_OBSERVATIONS | 같은 시각의 다른 원본 값. 원본 선택/검토 필요 |
| 422 | UNSUPPORTED_WORK_WINDOW / UNSUPPORTED_TIMEZONE / UNSUPPORTED_TERRAIN | 지원 모델 밖의 조건 |
| 422 | UNSUPPORTED_STATION | 현재 고정 강수 보정/모델 지원 관측소가 아님 |
| 422 | WORK_GROUP_UNRESOLVED / WORK_GROUP_MISMATCH | 작업군 확정/승인 매핑 필요 |
| 422 | INVALID_QUALITY_VALUE / INVALID_WEATHER_SOURCE / OUTSIDE_OBSERVATION_WINDOW | 품질·출처·범위 계약 오류 |
| 422 | UNSUPPORTED_CHANGE_TYPE / UNSUPPORTED_WEATHER_REASON | 조기종료/OTHER 등 별도 검토 |
| 422 | UNSUPPORTED_BENEFIT_BASIS | 현재 상품의 고정 142,300원/KRW 설정과 다름 |
| 429 | RATE_LIMITED | Retry-After 후 같은 요청 재시도 |
| 503 | MODEL_UNAVAILABLE | 모델 자산/계산 서비스 장애, 미지급으로 저장하지 않고 재시도 |

정상 형식의 관측 누락은 오류가 아니라 200 PARTIAL/WAITING_FOR_DATA다. 모델 파일 해시 불일치·내부 계산 장애를 날씨 부족으로 숨기지 않는다.

`request_id`는 불변 요청 단위다. 모델 서버는 수신한 **HTTP JSON 본문 원본 UTF-8 바이트**의 SHA256과 200 응답을 저장한다. 같은 ID·동일 바이트는 같은 응답 재전달, 같은 ID·다른 바이트는 409다. 공백·키 순서도 달라지면 다른 바이트이므로 보험 서버는 outbox 등에 직렬화한 본문을 그대로 저장해 재시도한다. 관측 보완·취소 확인·원 이벤트/버전 변경은 새 request_id로 요청한다. 200 보류 응답을 같은 ID로 자동 재계산하지 않는다. 동일 ID 동시 요청은 한 번만 계산하도록 구현한다.

## 11. 보험 서버 저장·최종 처리

현재 V2 이후 risk_assessment는 `index_results_json`, `applied_rates_json`, `weather_features_json`, `data_quality_json`, `rule_version`, `calculated_amount` 구조다. **V1의 r1_score/r2_score 별도 컬럼은 현재 저장 위치가 아니다.**

| 반환 값 | 저장/처리 제안 |
| --- | --- |
| indices, component_scores, model_reference, audit | `index_results_json` 등에 원 응답 정밀도로 보관 |
| 관측 입력/파생 특징·원본 수집 ID 목록 | `weather_features_json` 또는 별도 불변 요청 저장소와 해시 참조 |
| weather_payout·claim_calculation의 단계/율 | `applied_rates_json` |
| 유효 구간·결측·복원·상태 | `data_quality_json` |
| 현재 정책 버전 | `rule_version` |
| 확정된 산식상 금액 | `calculated_amount` |
| 보류 이유/미발동 이유 | `decision_reason`, 접수 이력 |

현재 `calculated_amount`는 NOT NULL이므로 PENDING/null을 0원으로 밀어 넣지 않는다. **별도 계산 요청/응답 이력에 보류 상태를 저장하고 완결 계산만 assessment에 기록**하거나 nullable 금액과 상태를 추가하는 마이그레이션이 필요하다. 모델 호출/assessment 저장/승인·송금 연결은 아직 구현되지 않았다.

보험 서버는 응답의 request/claim/contract/station/group/date/모델 버전이 현재 대기 중인 요청과 맞는지 확인한다. 늦게 도착한 과거 요청 결과가 최신 assessment를 덮어쓰지 않게 한다. 계약·작업일 중복 지급, 보장기간, 지급 대상 취소, 계약 한도 등은 보험 서버의 트랜잭션으로 검증한다. 모델 서비스에서 계좌·개인식별 정보·약정 전체를 요청하지 않는다.

## 12. 연결 구현 체크리스트

- 보험: 확정 약정 작업군 사용, 구약정 승인 매핑과 버전(필요 시), UTC 원본 선택/품질 직렬화, 보장기준액·취소 확인, 계약 모델 버전 고정.
- 모델: HTTP 인증·불변 요청 저장·중복 방지, JSON↔원시 CSV 어댑터, 기존 파이프라인 호출, 응답 변환·부분 결과/오류 구분.
- 양쪽: 공식 일강수 자료 경로, 24:00 중복 출처 처리, 미지원 근무창/조기종료 검토 경로, 보류 결과 DB 저장·재요청 정책.
- 인수 검증: 현재 파이프라인과 같은 입력의 점수·단계·금액 일치, UTC/KST 날짜 경계, 결측/자정/중복, 모델 버전 불일치, 취소 상태, 중복 요청과 늦은 응답.

## 명세 예제 검증

```powershell
python -m pip install -r worker/code/step07/requirements.txt
python worker/docs/api/validate_examples.py
```

OpenAPI 컴포넌트의 JSON Schema와 완전한 요청/응답 3쌍을 검증하고, 각 JSON을 문서용 변환기로 기존 파일 파이프라인에 재입력해 점수·단계·율·금액을 대조한다. 정상 계산, 취소 미확인, 작업 중 온도 결측을 포함하며 UTC 입력도 한국시간의 같은 순간으로 재현한다. HTTP 서버·인증·멱등 저장·승인 매핑표가 구현됐다는 검증은 아니다.

## 확인한 구현 근거

- [현재 파이프라인](../../code/pipeline/run_weather_pipeline.py), [ECOD 입력 계산기](../../code/step07/score_ecod_weather.py), [지급 함수](../../code/step06/payout_rules.py)
- [약정 DTO](../../../insurance-api/src/main/java/com/wonday/insurance/platform/FarmWorkResponse.java), [작업군 enum](../../../insurance-api/src/main/java/com/wonday/insurance/work/WorkGroupId.java)
- [기상 관측 저장 규격](../../../insurance-api/docs/weather-observation-storage.md), [시간 규격](../../../insurance-api/docs/api-time.md), [관측소 선정](../../../insurance-api/docs/claim-weather-station.md)
- [농업 작업군 약정](../../../farm-api/docs/job-work-group-api.md), [작업 코드](../../../farm-api/src/main/resources/reference/work-type-codes.json), [작목 코드](../../../farm-api/src/main/resources/reference/crop-codes.json)
- [현재 약관 초안 v0.5](../insurance/WONDAY_WEATHER_TERMS_DRAFT.md)
- [현재 risk_assessment 마이그레이션](../../../insurance-api/src/main/resources/db/migration/V2__align_insurance_schema_with_product_coverage.sql)
