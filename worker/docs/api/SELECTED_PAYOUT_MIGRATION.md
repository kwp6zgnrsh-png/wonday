# 선택 사유 지급 로직: 보험 서버 연동 변경 안내

작성일: 2026-12-03. 이번 main 반영은 ECOD 계산 함수·파일 파이프라인·메시지 계약과 예제·연간 가격 및 수익성 자료를 포함한다. 실제 RabbitMQ consumer/publisher, 보험 DB 반영, 승인·송금 코드는 이 변경에 포함되지 않는다.

## 1. 계산 정책

고용주가 취소할 때 선택한 사유를 요청 시점에 확정한다. `RAIN_WIND`는 AI1·R1, `HEAT`는 AI2·R2 하나만 계산한다. 두 점수를 비교하거나 선택하지 않은 지수로 대체하지 않는다.

- ECOD 모델 자산·Step05 작업군 가중치·기존 지급 경계는 변경하지 않았다.
- R1 경계: 61.1 / 66.4 / 73.0. R2 경계: 88 / 93.3 / 98.7.
- 지급률: 20 / 40 / 70%. 기준액 142,300원이면 28,460 / 56,920 / 99,610원.
- 실제 적격 취소 확인이 없으면 지급 확정으로 처리하지 않는다.
- 전체 기상 위험의 메인 성능평가와 실제 선택 사유 지급 평가는 목적이 다르다. 기존 메인 성능 수치를 실제 청구 지급 정확도로 사용하지 않는다.

## 2. 기존 호출과 호환되지 않는 부분

| 항목 | 기존 호출의 가정 | 변경 후 필요한 처리 |
| --- | --- | --- |
| Python `predict_records` | 사유 없이 R1·R2 계산 | `cancellation_reason` 필수. `RAIN_WIND` 또는 `HEAT` 전달 |
| 특징 CSV 실행 명령 | 사유 옵션 생략 | `--cancellation-reason RAIN_WIND` 또는 `HEAT` 필수 |
| 파이프라인 일정 CSV | 기존 일정 열만 전달 | 각 작업일에 `cancellation_reason` 열 추가 |
| 선택하지 않은 값 | R1·R2 모두 숫자 | 미선택 R·AI·물리점수는 `null` 또는 CSV 빈 값. 0으로 변환하지 않음 |
| 선택 지수 자료 누락 | 다른 지수로 지급 가능하다고 가정 | 계산·지급 보류. 다른 지수로 대체하지 않음 |
| 정책 파일 배포 | 기존 정책만 복사 | `reason_selected_policy.json`과 기존 `shared_payout_rules.json` 모두 필요 |
| 이전 HTTP 계약 | OpenAPI의 `indices`, `weather_payout` 등 사용 | 이번 RabbitMQ 메시지 계약으로 요청 DTO·응답 DTO·저장 매핑 변경 필요 |

`predict_legacy_records`와 기존 `evaluate_claim`은 과거 연구 재현용으로 남겼다. 사유가 없는 실제 청구를 이 함수로 우회하지 않는다. 모델·가중치·경계 해시 불일치 또는 지원하지 않는 사유는 오류로 중단한다.

## 3. 보험 서버가 보낼 값

전체 필수 필드와 제약은 [메시지 명세](WEATHER_ASSESSMENT_API_V1.md)와 [JSON Schema](weather-assessment.messages.schema.json)를 따른다. 아래 표는 기존 보험 서버에서 특히 맞춰야 하는 항목이다.

| 원본 또는 요청 값 | 서버 처리 |
| --- | --- |
| 원 이벤트의 `weatherReasonCode=RAIN/WIND` | 원본 값은 `source_event.source_weather_reason_code`에 보존하고 `cancellation_reason=RAIN_WIND`, `target_index=R1`로 전달 |
| 원 이벤트의 `weatherReasonCode=HEAT` | `cancellation_reason=HEAT`, `target_index=R2` 전달 |
| `OTHER` 또는 미확인 사유 | 기상 점수로 사유를 추측하지 않음. 현재 계약 밖 사유로 별도 처리 |
| `work_group_id` | 약정 스냅샷의 확정 작업군 또는 승인된 작물·작업 코드 매핑 사용. 임의 추정 금지 |
| `agreedWorkTypeCode` + `agreedCropCode` | 단순 문자열 조합만으로 노지/시설이 확정되지는 않음. 승인 매핑과 버전이 있어야 `APPROVED_CODE_PAIR_MAPPING`으로 전달 |
| `cancellation_confirmed` | 서버 검증 결과인 true / false / null. 취소 사유 문자열만으로 true를 만들지 않음 |
| `request_id` | 하나의 불변 계산 요청 ID. 관측 자료·취소 확인·원 이벤트가 변경되면 새 ID 발급 |
| `benefit_basis.amount_krw` | 현재 메시지 계약의 고정 기준액 142,300원 사용 |
| `work`의 시간·시간대 | 현재 동결 모델은 08:00~17:00, Asia/Seoul 지원. 임의 작업시간으로 계산하지 않음 |

R1은 작업일 전날 08:00부터 당일 17:00까지 양끝을 포함한 10분 관측을 요청한다. 보통 199개 시각이며 강수 차분 기준점과 선행 24시간 강수 계산에 필요하다. `rainfall_cumulative_mm`는 일 누적강수이므로 10분 구간 강수를 그대로 넣거나 누적값을 합산하면 안 된다. 공식 전날 일강수 자료는 별도 배열로 제공하며 없으면 빈 배열로 보낸다.

R2는 당일 08:10~17:00의 54개 10분 구간에 대해 기온·습도를 전달한다. R1 요청에 기온·습도를, R2 요청에 강수·풍속을 섞지 않는다. 상세 품질·시간 규칙은 명세를 따른다.

## 4. 응답과 DB 처리

| 응답 값 | 보험 서버 처리 |
| --- | --- |
| `target_index`, `score`, `component_scores` | 선택 지수만 저장. 반대 지수에 가짜 0을 생성하지 않음 |
| `stage`, `payout_rate`, `potential_amount_krw` | 기상 조건만으로 계산한 단계·율·잠재 금액. 지급 승인·송금 완료를 뜻하지 않음 |
| `claim_calculation.status=PAYABLE` | 적격 취소와 기상 기준을 충족한 계산 결과. 서버의 보장기간·중복 지급·승인 절차는 계속 필요 |
| `claim_calculation.status=NOT_PAYABLE` | 취소 미발생 또는 기상 기준 미달. `reason`으로 구분 |
| `claim_calculation.status=PENDING` | 금액 null 유지. 보류를 0원 미지급 확정으로 저장하지 않음 |
| 최상위 `status=WAITING_FOR_DATA` | 관측 자료 부족. `CALCULATED` 또는 시스템 오류와 구분 |
| `model_reference`, `audit`, `data_quality` | 모델·정책 버전, 요청 원본 해시, 누락 자료 근거와 함께 보관 |

파일 파이프라인의 `claim_status`는 `payable/not_payable/pending` 소문자이며 메시지의 `claim_calculation.status`는 대문자다. 실제 브로커 어댑터는 검증 예제와 같은 필드·상태 변환을 수행해야 한다. 파일 CSV를 메시지 JSON으로 그대로 보내지 않는다.

현재 main의 `risk_assessment.calculated_amount`는 NOT NULL이다. 따라서 PENDING의 null을 바로 삽입할 수 없다. 별도 요청·결과 이력에 보류를 저장하거나, 상태·nullable 금액을 지원하는 DB 변경을 먼저 적용해야 한다. 이번 변경은 이 DB 마이그레이션을 수행하지 않는다.

## 5. RabbitMQ 연결과 처리 보장

- 현재 저장소 Compose 기준 AMQP 포트는 5672, 관리 화면은 15672다. 관리 화면 포트를 AMQP 주소로 쓰지 않는다. 실제 배포의 포트 매핑이 다르면 해당 매핑을 확인한다.
- 메시지 계약의 exchange·queue·routing key는 [계약 설정](rabbitmq-contract.json)을 따른다. 명세 파일을 추가한 것만으로 브로커에 자동 생성되지 않는다.
- 요청 소비·결과 발행, publisher confirm, ACK, 재시도·DLQ와 멱등 저장은 실제 어댑터에서 구현해야 한다.
- 같은 요청 ID와 같은 본문은 중복 계산·지급하지 않는다. 같은 ID에 다른 본문은 충돌로 격리한다.
- 보류 후 자료를 보완하면 새 요청 ID를 발급한다. 과거 응답이 최신 접수 상태를 덮어쓰지 않도록 요청 버전과 원 이벤트를 대조한다.

## 6. 검증 범위와 배포 영향

2026-12-03 로컬 검증: Step06 11개, Step07 56개, 파이프라인 12개로 총 79개 테스트 통과. 메시지 예제 5개에서 R1 계산, R2 계산, 취소 미확인 보류, 관측 누락 보류, 기준 미달을 검증했다. 사유·지수 불일치와 불필요한 위험 관측 필드 거절도 확인했다.

실제 RabbitMQ 접속 → 요청 수신 → 계산 → 결과 발행 → 보험 DB 저장 → 승인·송금까지의 통합 검증은 수행하지 않았다. 최신 main 소스 검색에서는 `RabbitListener/RabbitTemplate/AmqpTemplate`을 사용하는 실제 ML 요청·결과 처리 코드를 확인하지 못했다. 별도 저장소·미커밋 코드·서버 배포 구현의 부재를 뜻하지 않는다.

main 병합은 소스 반영이다. 현재 CI/CD는 main 변경 시 빌드를 실행하며, `WONDAY_DEPLOY_ENABLED=true`이면 배포가 실행될 수 있다. 그 변수의 실제 설정은 확인하지 않았다. 확인한 workflow에는 Python ML 워커를 자동 배포하는 단계가 없다. 보험 서버의 별도 연동 구현과 새 워커 정책을 함께 배포·검증해야 한다.

## 7. 연동 담당자에게 전달할 파일

- [RabbitMQ 메시지 명세](WEATHER_ASSESSMENT_API_V1.md)
- [메시지 JSON Schema](weather-assessment.messages.schema.json)
- [Exchange·queue 계약](rabbitmq-contract.json)
- [R1 요청](examples/request.r1-calculated.json) / [결과](examples/response.r1-calculated.json)
- [R2 요청](examples/request.r2-calculated.json) / [결과](examples/response.r2-calculated.json)
- [자료 누락 보류 결과](examples/response.r2-missing.json)
- [새 기상자료 실행 방법](../step07/NEW_WEATHER_INPUT.md)
