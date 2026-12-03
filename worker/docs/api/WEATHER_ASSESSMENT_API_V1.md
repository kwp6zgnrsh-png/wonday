# 보험 서버 ↔ ECOD 워커 RabbitMQ 메시지 명세 v1

상태: **선택 지수 계산 코드와 함께 버전 관리하는 연동 계약 제안**. HTTP API 대신 기존 Docker RabbitMQ를 사용한다. 이 문서는 메시지 계약·선택 지수 검증 예제를 정의하며 실제 RabbitMQ 소비자·발행자·DB 저장을 구현/배포한 상태는 아니다. 기존 보험 서버의 변경 항목은 [선택 사유 지급 연동 변경 안내](SELECTED_PAYOUT_MIGRATION.md)를 따른다.

## 1. 확정한 계산 원칙

고용자가 선택한 취소 사유 **하나**에 해당하는 지수만 계산한다.

| 취소 사유 cancellation_reason | target_index | 계산할 특징·AI | 반환 |
| --- | --- | --- | --- |
| RAIN_WIND: 강수·강풍 | R1 | 강수·강풍 물리점수 + ECOD AI1 | R1 점수·단계·금액 |
| HEAT: 온열 | R2 | 온열 물리점수 + ECOD AI2 | R2 점수·단계·금액 |

- HEAT 요청에서는 R1/AI1을 계산하지 않고 강수·풍속·선행강수를 요구하지 않는다.
- RAIN_WIND 요청에서는 R2/AI2를 계산하지 않고 기온·습도를 요구하지 않는다.
- 선택하지 않은 지수의 자료가 없어도 보류하지 않는다. 다른 지수 발동으로 지급을 보충하거나 두 지수 중 높은 단계를 고르지 않는다.
- 사유와 target_index가 다르면 TARGET_INDEX_MISMATCH 오류 결과를 반환한다.
- 기존 플랫폼 코드 RAIN 또는 WIND는 보험 서버가 RAIN_WIND로 변환한다. 원래 코드는 source_event.source_weather_reason_code에 보존한다. 현재 Java enum은 RAIN/WIND/HEAT/OTHER이므로 UI에서 RAIN_WIND를 직접 보내려면 별도 enum/저장 연동 수정이 필요하다. OTHER는 지원하지 않는다.

현재 파일 파이프라인도 **사유 선택 지수 방식**으로 수정했다. `reason_selected_index_20_40_70_v1`을 사용하며 [사유별 성능](../step07/REASON_SELECTED_EVALUATION.md)과 [작업군별 잠재 보험금](../step07/EXPECTED_BENEFITS.md)을 구분한다. 과거 최고단계 정책의 성능을 현재 수치로 쓰지 않는다. 실제 취소 사유 라벨이 없어 현재 평가는 사유별 조건부 시나리오다. 기존 학습 모델·지급 경계·20/40/70%는 유지한다. 사용하지 않는 지수는 빈 값이며 가짜 0을 넣어 OR 함수에 전달하지 않는다.

## 2. 연결 방식과 현재 Docker 설정

```text
보험 서버 → 요청 exchange/queue → Python ECOD 워커
보험 서버 ← 결과 exchange/queue ← Python ECOD 워커
```

| 항목 | 값 |
| --- | --- |
| 프로토콜 | AMQP 0-9-1 |
| 호스트에서 실행하는 보험/모델 프로세스 | 127.0.0.1:5672 |
| 같은 Compose 네트워크 안의 컨테이너 | rabbitmq:5672 |
| vhost | / (현재 기본값) |
| 개발 사용자 | wonday |
| 비밀번호 | RABBITMQ_PASSWORD 환경변수. 메시지에 포함하지 않음 |
| 관리 UI | 127.0.0.1:15672. AMQP 연결 주소로 사용하지 않음 |

근거는 compose.yaml의 rabbitmq:4-management와 insurance-api의 Spring AMQP 의존성/접속 설정이다. 아래 exchange/queue 이름은 **새로 선언할 제안 이름**이며 현재 브로커에 존재한다고 가정하지 않는다. RabbitMQ 컨테이너를 재생성하거나 관리 UI로 설정을 변경하지 않았다.

## 3. Exchange·Queue·Routing key

일반/재시도 exchange는 wonday.weather.assessment, DLX는 wonday.weather.assessment.dlx다. 둘 다 direct·durable이다. 모든 queue는 durable·non-exclusive·non-auto-delete로 선언한다. 배포 시 한 구성에서 같은 인수로 선언한다.

| queue | binding routing key | 소비자/역할 |
| --- | --- | --- |
| wonday.weather.assessment.request.v1 | assessment.request.v1 | Python 워커 |
| wonday.weather.assessment.result.v1 | assessment.result.v1 | 보험 서버 |
| wonday.weather.assessment.request.retry.5s.v1 | assessment.request.retry.5s.v1 | TTL 5초 후 request로 DLX 이동 |
| wonday.weather.assessment.request.retry.30s.v1 | assessment.request.retry.30s.v1 | TTL 30초 후 request로 DLX 이동 |
| wonday.weather.assessment.result.retry.5s.v1 | assessment.result.retry.5s.v1 | TTL 5초 후 result로 DLX 이동 |
| wonday.weather.assessment.result.retry.30s.v1 | assessment.result.retry.30s.v1 | TTL 30초 후 result로 DLX 이동 |
| wonday.weather.assessment.request.dlq.v1 | request.dead.v1 (DLX) | 형식 불능/추적 불가 메시지 검토 |
| wonday.weather.assessment.result.dlq.v1 | result.dead.v1 (DLX) | 결과 처리 반복 실패 검토 |

요청/결과 기본 queue의 x-dead-letter-exchange는 위 DLX, x-dead-letter-routing-key는 각각 request.dead.v1/result.dead.v1이다. retry queue의 x-message-ttl은 5000/30000이고 x-dead-letter-exchange는 일반 exchange, x-dead-letter-routing-key는 각각 assessment.request.v1/assessment.result.v1이다. 재시도 큐에는 소비자를 붙이지 않는다.

기계 판독용 [RabbitMQ 계약 설정](rabbitmq-contract.json)은 앱/운영 설정의 참고 계약이며 RabbitMQ Management import 파일은 아니다. [메시지 JSON Schema](weather-assessment.messages.schema.json)는 HTTP OpenAPI를 대체한다.

## 4. 메시지 속성과 처리 보장

| AMQP 속성 | 요청 | 결과 |
| --- | --- | --- |
| content_type / content_encoding | application/json / utf-8 | 동일 |
| delivery_mode | 2 (persistent) | 2 |
| message_id | request_id | request_id + :result:v1 |
| correlation_id | request_id | 같은 request_id |
| type | weather.assessment.request.v1 | weather.assessment.result.v1 |
| headers.schema_version | weather-assessment.amqp.v1 | 동일 |
| headers.target_index | 본문의 R1 또는 R2 | 동일 |
| headers.x-attempt | 최초 1, 재시도 2/3 | 최초 1, 결과 처리 재시도 2/3 |

JSON 본문과 message_id/correlation_id/target_index가 모순되면 오류 처리한다. 임의 reply_to나 콜백 URL로 결과를 보내지 않고 고정 결과 exchange/routing key를 사용한다. 연결 인증은 RabbitMQ 계정/vhost 권한으로 처리하며 HTTP Bearer·CSRF·HTTP 상태코드는 이 계약에서 사용하지 않는다.

보험 서버는 DB outbox의 불변 요청 본문을 발행하고 publisher confirm 및 mandatory 반환 여부를 확인한 뒤 발행 완료로 표시한다. Python 워커는 auto_ack=false로 소비하고 결과/재시도 메시지 발행 확인 뒤 요청을 ACK한다. 보험 서버는 결과·이력·접수 상태를 DB 트랜잭션으로 저장/중복 확인한 뒤 결과를 ACK한다.

전달 보장은 at-least-once다. 한 번만 도착한다고 가정하지 않으며 broker ACK만으로 보험금 중복을 막지 않는다. 결과 발행 확인은 보험 DB 저장 완료를 뜻하지 않는다. 발행 confirm을 받지 못하면 ACK하지 않는다. 연결 복구에는 백오프를 적용해 즉시 재전송 루프를 피한다. 운영 시 publisher/consumer DB 이력과 DLQ를 감시한다. durable/persistent/confirm만으로 모든 장애에서 전달 원자성이 보장되는 것은 아니며, TTL→DLX 구간의 실패·브로커 재시작은 별도 통합 검증 대상이다.

### 멱등성·재시도

- request_id + 수신 JSON 본문 UTF-8 원본 바이트 SHA256을 저장한다. 같은 ID·같은 바이트는 저장한 결과를 재발행한다. 다른 본문은 REQUEST_ID_CONFLICT 오류다. AMQP x-attempt 같은 전달 헤더는 본문 해시에 넣지 않는다.
- 보험 서버도 request_id와 결과 본문을 중복 확인한다. 결과 저장과 접수 갱신은 같은 트랜잭션으로 수행한다. 처리한 동일 결과는 ACK만 하고 승인/송금을 반복하지 않는다. 같은 ID의 서로 다른 결과는 검토 대상으로 격리한다.
- 같은 요청 동시 소비는 DB unique/lease로 한 번만 계산하도록 구현한다. 계산 중인 중복을 미지급이나 두 번째 별도 결과로 확정하지 않는다.
- 관측/취소 확인/원 이벤트가 달라지면 새 request_id를 발행한다. 보류 결과도 불변 결과이므로 같은 ID로 보완 자료를 덮어쓰지 않는다.
- 계산의 일시 장애: 최초 실패 → x-attempt=2로 5초 retry queue, 두 번째 실패 → 3으로 30초 retry queue, 세 번째 실패 → ERROR / RETRY_EXHAUSTED 결과를 발행하고 확인 후 ACK. 무한 재시도하지 않는다.
- retry 메시지 발행 confirm 뒤 원본을 ACK한다. 그 사이 장애로 중복될 수 있으므로 수신 멱등성은 여전히 필요하다.
- 보험 결과 저장 장애도 같은 3회/5초/30초 규칙으로 result retry queue를 사용한다. 소진하면 result DLQ로 보내 검토하고 재계산/송금을 새로 실행하지 않는다.
- 유효한 요청의 영구 입력 오류는 ERROR 결과를 발행하고 확인 후 ACK한다. JSON 파싱조차 안 돼 요청을 식별할 수 없으면 request DLQ로 reject(requeue=false)한다. 자료 부족은 오류/DLQ가 아니라 정상 WAITING_FOR_DATA 결과다.

## 5. 요청 공통 필드

필수 키는 누락할 수 없고 nullable 값은 JSON null을 사용한다. 숫자 0과 null을 구분한다.

| 필드 | 타입 | 출처/의미 |
| --- | --- | --- |
| schema_version | string | weather-assessment.amqp.v1 |
| request_id | string, 1~100자 | 보험 서버의 불변 계산 요청 ID |
| claim_case_id | positive integer | claim_case.id |
| contract_id | positive integer | claim_case.contract_id |
| station_code | string | 접수에 선정/고정된 weather_station.station_code |
| cancellation_reason | enum | RAIN_WIND 또는 HEAT |
| target_index | enum | RAIN_WIND면 R1, HEAT면 R2 |
| cancellation_confirmed | boolean/null | 보험 서버가 검증한 취소 여부. null은 미확인 |
| source_event | object | event_id, source_version, change_type=CANCELLED, source_weather_reason_code |
| work | object | 아래 약정/작업군 |
| benefit_basis | object | {basis_type: FIXED, amount_krw: 142300, currency: KRW} |
| model_reference | object | 동결 모델/가중치/경계/선택 정책 버전 |
| weather_sources | array | 선택 원본 수집본 목록 |
| observations | array | 선택한 지수에 필요한 관측만 포함 |
| official_daily_rainfall | array | R1에만 필수 키(자료 없으면 []). R2에는 전송하지 않음 |

기존 플랫폼 RAIN/WIND는 source_event.source_weather_reason_code에 그대로 남기고 cancellation_reason은 RAIN_WIND로 보낸다. HEAT는 둘 다 HEAT다. 현재 문서의 본문과 AMQP 헤더가 모두 이 분기를 사용한다.

## 6. work·보장기준액·작업군

2026-12-02 가입 기획은 [1년 가입·12개월 분납·연간 요율](../step07/ANNUAL_PRICING.md)로 전환했다. 일별 메시지는 변경하지 않으며 연간 보험기간·가입 유효성·회차별 보험료 납부·등록 작업일 검증은 보험 서버 책임이다.

| work 필드 | 출처/제약 |
| --- | --- |
| work_date | work_snapshot.agreedWorkDate, YYYY-MM-DD |
| work_start / work_end | agreedStartAt/agreedEndAt, 오프셋 포함 일시 |
| timezone | agreedTimeZone. Asia/Seoul 또는 GMT+9 |
| agreed_crop_code / agreed_work_type_code | agreedCropCode/agreedWorkTypeCode. 앞의 0 보존 |
| work_group_id | 6개 확정 작업군 중 하나 |
| work_group_source | AGREED_SNAPSHOT 또는 APPROVED_CODE_PAIR_MAPPING |
| work_group_mapping_version | 확정 약정 직접 사용이면 null, 승인 코드 조합이면 매핑 버전 |
| is_mountain | 현 버전은 false |

현지 같은 날 08:00~17:00만 지원한다. 시간/시간대/날짜가 다르면 변환 후 검증하고 임의로 근무창을 바꾸지 않는다. 휴게시간 임의 차감과 조기종료 비례보상은 구현 범위 밖이다.

작업군은 OPEN_FIELD_HARVEST / OPEN_FIELD_TRANSPLANTING / OPEN_FIELD_PESTICIDE_SPRAYING / FACILITY_HARVEST / FACILITY_TRANSPLANTING / FACILITY_PESTICIDE_SPRAYING이다.

현재 약정 DTO에 agreedWorkGroupId가 추가돼 있다. 코드 조합을 사용하는 경우 보험 서버가 승인된 (agreedCropCode, agreedWorkTypeCode)→work_group_id 표와 버전으로 확정하고 모델 쪽도 같은 표로 검증한다. 현재 이름 카탈로그가 곧 완성된 매핑표는 아니다. 0058=수확, 0038=아주 심기지만 0052=병해충 방제를 전부 농약 살포로 분류하지 않는다. 미등록·모호한 조합은 WORK_GROUP_UNRESOLVED, 확정값과 불일치는 WORK_GROUP_MISMATCH다. 어느 지수를 선택하더라도 작업군 확정은 필요하다.

최신 약관 초안 v0.5의 고정 보장기준액 142,300원을 명세에 유지한다. 실제 약정 일급 agreedDailyWage로 바꾸지 않는다. benefit_basis는 상품/계약의 고정 설정에서 전달하며, 실제 약관/상품 확정 때 그 설정도 고정해야 한다. 기존 계산 함수의 가변 일급 인수는 이 보장기준액에 대응한다.

## 7. 지수별 관측 필드와 범위

### R1: 강수·강풍

| observations[] 필드 | 출처/의미 |
| --- | --- |
| observed_at | DB observed_at의 UTC 순간을 Z 또는 오프셋 포함 ISO 8601로 직렬화 |
| wind_speed_mps | wind_speed_ms, 원본 wn. 10분 평균풍속 m/s 또는 null |
| rainfall_cumulative_mm | rainfall_mm, 원본 rn. **일 누적강수량** mm 또는 null |
| source_collection_id / source_observation_date / source_observed_at | 원본 수집 ID·원래 관측일·24:00 등 원래 시각 표기 |
| value_quality | wind_speed_mps와 rainfall_cumulative_mm 각각 OBSERVED/MISSING/INVALID |

작업일 D의 **D-1 08:00~D 17:00 양끝 포함**, 보통 199개 시각을 요청한다. 작업시간 54구간, 선행강수 144구간, 차분 기준점 1개가 필요하다. 풍속은 작업시간 54구간만 필수이며 이전 구간은 null일 수 있다. R1이면 강수와 강풍을 모두 평가하며 원래 사유가 RAIN이어도 풍속을 생략하지 않는다.

일 누적강수를 합계로 더하거나 10분 증가량으로 오인하지 않는다. 워커 어댑터가 기존 정제·복원 산식으로 변환한다. official_daily_rainfall[]는 station_code, observation_date=D-1, daily_rain_mm, data_status=VALID/MISSING/INVALID, source_reference, source_sha256이다. 검증된 자료가 없으면 []이며 자정 0을 전날 무강수로 단정하지 않는다. 다른 누락 구간을 일강수량으로 임의 배분하지 않는다. 기존 보험 DB에서 별도 공식 일강수 보관/조회 연결이 필요하다.

### R2: 온열

| observations[] 필드 | 출처/의미 |
| --- | --- |
| observed_at | 오프셋 포함 실제 관측 순간 |
| temperature_c | temperature_c, 원본 temp. ℃ 또는 null |
| humidity_pct | humidity_pct, 원본 hum. 0~100% 또는 null |
| source_collection_id / source_observation_date / source_observed_at | 원본 출처 |
| value_quality | temperature_c와 humidity_pct 각각 OBSERVED/MISSING/INVALID |

**D 08:10~D 17:00 종료 구간 54개만** 있으면 된다. D-1 데이터, 풍속, 누적강수, 공식 일강수, R1 점수, AI1은 요구하지 않는다. 최고 기온·평균 습도·체감온도 31도 이상 지속시간으로 AI2 특징을 만들고 온열 물리점수와 결합한다.

관측 누락·필드 null이면 선택 지수의 완전성만 판단한다. R1 요청에 기온/습도를, R2 요청에 강수/풍속을 추가하지 않는다. 순간풍속 열도 v1에는 받지 않는다. 임의의 최대풍속을 gust로 대체하지 않는다.

### 시간·원본·품질 공통 규칙

- DB 시각은 UTC다. 2026-07-14T23:10:00Z와 2026-07-15T08:10:00+09:00는 같은 순간이다. 숫자에 단순히 +09:00만 붙이지 않는다. 워커는 KST로 변환 후 분 10분 배수·초/소수초 0을 검사한다.
- weather_sources[]는 collection_id, observation_date, normalization_version=rda-tenmin-v1, payload_sha256을 포함한다. job.last_collection_id로 고른 정규화 성공본을 사용하며 MAX(observation.id)로 여러 수집본을 섞지 않는다.
- 같은 시각·같은 값/품질은 합칠 수 있지만 다른 값/품질은 CONFLICTING_OBSERVATIONS다. 전날 24:00/당일 00:00 충돌도 원표기를 보존하고 임의 최신/평균/최댓값으로 해결하지 않는다.
- OBSERVED는 유한한 정상 숫자, MISSING/INVALID는 null이다. 숫자 문자열/NaN/Infinity는 금지한다. 행 단위 INCOMPLETE 때문에 정상 필드까지 제거하지 않는다.

## 8. 버전·산식·지급 판단

| model_reference 필드 | 값 |
| --- | --- |
| algorithm | FrozenECOD_training_frozen_v1 |
| model_manifest_sha256 | 고정 학습 참조 manifest의 SHA256 |
| weights_sha256 | Step05 plan2 weights SHA256 |
| threshold_reference_version | plan2_shared_reference_heat88_20_40_70_v1 (기존 경계의 출처) |
| decision_policy_version | **reason_selected_index_20_40_70_v1** (이번 사유 선택 방식) |

새 선택 정책 버전은 이 명세에서 제안하며 기존 shared policy JSON을 조용히 덮어쓰지 않는다. 계약에 버전을 고정하고 불일치는 MODEL_VERSION_MISMATCH 오류다. 기존 평가용 OR 정책과 버전을 혼용하지 않는다.

```text
R1 요청: 기존 작업군별 강수 가중치×S_R + 강풍 가중치×S_W + 0.1×AI1
R2 요청: 0.9×S_H + 0.1×AI2
```

| 선택 지수 | 20% | 40% | 70% |
| --- | ---: | ---: | ---: |
| R1 | 61.1 이상 | 66.4 이상 | 73.0 이상 |
| R2 | 88.0 이상 | 93.3 이상 | 98.7 이상 |

선택 지수 점수만 기존 방식으로 소수점 6자리 반올림해 경계와 비교한다. AI는 반올림 전 값으로 결합한다. 미발동은 0%, 자료 부족은 null이다. 보장기준액×지급률을 원 단위 ROUND_HALF_UP으로 계산한다. 현재 1일 금액은 28,460/56,920/99,610원이다. 지수는 확률이 아니다.

예: HEAT이고 R2=82.4라면 88 미만이므로 지급률 0%다. R1이 높을 수 있다는 이유로 R1을 추가 계산하거나 대신 지급하지 않는다.

## 9. 결과 메시지

성공/보류/입력 오류를 같은 결과 queue에 전달한다. HTTP 응답 코드는 없다.

| 필드 | 의미 |
| --- | --- |
| schema_version / request_id / claim_case_id / contract_id | 요청 상관관계 |
| station_code / work_group_id / work_date / benefit_basis | 실제 사용 조건 |
| target_index | 계산한 **하나의** 지수 |
| status | CALCULATED, WAITING_FOR_DATA 또는 ERROR |
| score | 선택 지수의 최종 점수, 미계산이면 null |
| stage / payout_rate | 선택 지수의 단계·기상 지급률. 미계산이면 null |
| component_scores | R1이면 S_R/S_W/AI1만, R2이면 S_H/AI2만 포함 |
| potential_amount_krw | 선택 지수 기준의 취소 요건 가정 잠재 금액 |
| claim_calculation | 취소 확인 반영 PAYABLE/NOT_PAYABLE/PENDING·reason·율·금액 |
| data_quality | 해당 지수만의 유효 구간 수·누락 특징·R1이면 선행강수 출처 |
| model_reference / audit | 실제 버전·본문 해시·선택 ECOD 모델·요청 본문·경계 근거 해시 |

계산하지 않은 지수를 0으로 넣지 않고 아예 반환하지 않는다. indices.R1/R2 동시 반환, BOTH_TIED, 두 지수 최고단계 필드는 제거했다.

```json
{
  "request_id": "example-heat-001",
  "claim_case_id": 123,
  "target_index": "R2",
  "status": "CALCULATED",
  "score": 99.998899,
  "stage": 3,
  "payout_rate": 0.7,
  "component_scores": {"S_H": 100.0, "AI2": 99.98899094111727},
  "potential_amount_krw": 99610,
  "claim_calculation": {"status": "PAYABLE", "reason": "conditions_met", "rate": 0.7, "amount_krw": 99610, "pending_reasons": []}
}
```

위는 설명용 일부 필드다. 완전한 메시지는 examples/에 있으며 JSON Schema로 검증한다.

| 조건 | 지급 계산 |
| --- | --- |
| cancellation_confirmed=null | PENDING/cancellation_unconfirmed/금액 null |
| false | NOT_PAYABLE/no_cancellation/금액 0 |
| true, **선택 지수** 필수 특징 부족 | PENDING/missing_weather/금액 null |
| true, 선택 지수 미발동 | NOT_PAYABLE/weather_below_threshold/금액 0 |
| true, 선택 지수 발동 | PAYABLE/conditions_met/해당 단계 금액 |

대표 reason은 위 순서이며 pending_reasons에는 취소 미확인과 선택 지수 자료 부족을 함께 표시할 수 있다. status는 점수 산출 상태라 CALCULATED여도 취소 미확인 지급액은 PENDING일 수 있다. PAYABLE은 산식상 계산 결과이며 보험 서버의 최종 승인/실제 송금은 아니다.

## 10. 오류·보험 서버 저장

ERROR 결과는 공통 ID·target_index와 error:{code,message,retryable,details}를 포함한다. 유효한 요청을 식별할 수 있으면 결과 발행 확인 뒤 ACK한다.

| code | 처리 |
| --- | --- |
| INVALID_REQUEST / TARGET_INDEX_MISMATCH | 타입·필수 키·사유/지수 오류 수정 |
| REQUEST_ID_CONFLICT | 같은 ID에 다른 본문. 새 ID 필요 |
| MODEL_VERSION_MISMATCH | 고정 모델/선택 정책 제공 워커로 전달 |
| WORK_GROUP_UNRESOLVED / WORK_GROUP_MISMATCH | 승인 작업군 매핑/확정값 검토 |
| UNSUPPORTED_WORK_WINDOW / UNSUPPORTED_TIMEZONE / UNSUPPORTED_TERRAIN | 지원 모델 밖 조건 |
| UNSUPPORTED_STATION / UNSUPPORTED_BENEFIT_BASIS | 고정 관측소/보장기준액 검토 |
| INVALID_QUALITY_VALUE / INVALID_WEATHER_SOURCE / CONFLICTING_OBSERVATIONS | 품질·원본 선택 검토 |
| UNSUPPORTED_CHANGE_TYPE / UNSUPPORTED_WEATHER_REASON | 조기종료/OTHER 등 별도 검토 |
| MODEL_UNAVAILABLE | 일시 자산/계산 장애, bounded retry |
| RETRY_EXHAUSTED | 최대 시도 소진, 보험 서버가 검토 상태 저장 |

예상 결측은 WAITING_FOR_DATA로 정상 응답하며 시스템 장애를 0점/미지급으로 저장하지 않는다. 보험 서버는 request_id/접수/계약/원 이벤트/선택 사유/작업군/관측소/버전을 현재 대기 요청과 대조하고 과거 결과로 최신 상태를 덮어쓰지 않는다.

V2 이후 risk_assessment의 index_results_json에는 선택 지수 하나와 component/audit를, applied_rates_json에는 선택 지수의 단계·율을 기록한다. 반대 지수의 가짜 0을 넣지 않는다. data_quality_json과 rule_version에도 선택 방식과 원본 근거를 보존한다. 현재 calculated_amount는 NOT NULL이므로 보류 null을 0으로 넣지 말고 별도 불변 요청/결과 이력에 저장하거나 상태/nullable 금액 마이그레이션이 필요하다. 계약·작업일 중복 지급/보장기간/승인/송금은 보험 서버 책임이다.

## 11. 현재 구현과 다음 작업

현재 약관 초안에도 두 지수 중 최고 단계 문구가 남아 있으므로 상품 확정 시 이번 사유 선택 방식과 일치하도록 별도 수정이 필요하다. 이번 작업에서 약관 파일을 임의 변경하지 않는다.

현재 파일 파이프라인의 `predict_records`와 `evaluate_selected_claim`은 선택 지수 전용 계산·지급 게이트를 사용한다. 선택되지 않은 ECOD와 R값은 계산하지 않는다. 과거 OR 정책은 `predict_legacy_records` 및 기존 `evaluate_claim`에 재현용으로 남기며 현재 경로에서 호출하지 않는다. 실제 연동에는 RabbitMQ consumer/publisher, publisher confirm, 요청/결과 멱등 저장, retry/DLQ 연결이 더 필요하다. 파일 입력 계산과 브로커 연동 배포 완료를 구분한다.

[검증 도구](validate_examples.py)는 선택 ECOD 모델 하나만 score 호출하고 그 지수의 자료·경계·지급액을 대조한다. 온열 경계 미달이면 R1으로 대체하지 않고 0원을 반환하는 예제도 포함한다. R2 54개 관측에 강수/풍속이 없어도 계산되고 R1에는 기온/습도가 없어도 계산되는 예제를 포함한다. 실제 브로커 송수신/ACK/재시도 통합 검증과 구분한다.

```powershell
python -m pip install -r worker/code/step07/requirements.txt
python worker/docs/api/validate_examples.py
```

원래 HTTP OpenAPI와 두 지수 동시 계산 예제/검증 결과는 제거했다. 새 메시지 JSON Schema·RabbitMQ 계약·선택 지수 예제로 대체했다. 기존 운영 코드·Docker·보험 서버·최종 과거 평가표는 이번에 수정하지 않는다.

## 근거

- [Compose RabbitMQ](../../../compose.yaml), [보험 서버 AMQP 설정](../../../insurance-api/src/main/resources/application.yaml)
- [현재 파이프라인](../../code/pipeline/run_weather_pipeline.py), [고정 ECOD](../../code/step07/ecod_inference.py), [현재 지급 정책 근거](../../code/step06/shared_payout_rules.json)
- [기상 저장 단위·출처](../../../insurance-api/docs/weather-observation-storage.md), [시각 규격](../../../insurance-api/docs/api-time.md)
- [농업 작업군 약정](../../../farm-api/docs/job-work-group-api.md), [현재 약관 초안](../insurance/WONDAY_WEATHER_TERMS_DRAFT.md)
