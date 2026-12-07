# 3. 보험·원뱅킹 연동과 RabbitMQ·파이썬 위험지수 계산

> 작성 기준: 2026-12-07, `feat-farm-wonbank-salary` 브랜치의 코드.
> 목적: 보험료 수납, 기상 계산, 직원 승인, 보험금 지급이 어떻게 이어지며 어디에서 각각 확정되는지 이해한다.

앞 문서: [원뱅킹 백엔드](01-wonbank-backend.md), [농업과 원뱅킹](02-farm-wonbank-integration.md).

## 1. 보험 서버의 두 가지 외부 연동

| 연동 | 보내는 것 | 받는 것 | 보험 서버의 책임 |
| --- | --- | --- | --- |
| 보험 ↔ 원뱅킹 | 회원 연결·동의 검증·납부·지급 요청 | 계좌 확인·성공 거래·HTTP 콜백 | 어떤 계약·청구에 대한 돈인지 관리 |
| 보험 ↔ RabbitMQ ↔ 워커 | 고정한 근무·취소 사유·기상 관측·모델 계약 | R1 또는 R2 점수와 품질·모델 근거 | 계산 결과 저장, 지급 조건 검증, 직원 승인 |

워커는 돈을 보내지 않고, 원뱅킹은 기상 점수를 계산하지 않는다. **계산 완료, 직원 승인, 은행 지급 완료는 세 가지 별도 사건**이다.

```mermaid
flowchart TD
    M[보험 회원·계약] --> BILL[회차별 보험료 청구]
    BILL --> BANK[원뱅킹 보험료 수납]
    FARM[농업 변경·취소 기록] --> CLAIM[보험 청구 접수]
    CLAIM --> WEATHER[관측소·날씨 근거 준비]
    WEATHER --> JOB[계산 작업과 요청 outbox]
    JOB --> MQ[RabbitMQ]
    MQ --> PY[파이썬 워커]
    PY --> MQ
    MQ --> RESULT[위험 평가 저장]
    RESULT --> REVIEW[직원 검토·최종 승인]
    REVIEW --> PAYOUT[보험금 지급 건]
    PAYOUT --> BANK2[원뱅킹 지급]
    BANK2 --> INBOX[보험 HTTP 콜백 수신함]
    INBOX --> PAID[지급 완료 반영]
```

## 2. 패키지를 나눈 기준

| 패키지 | 책임 | 대표 클래스 |
| --- | --- | --- |
| `banking` | 은행 HTTP 통신과 공통 콜백 수신 | `WonbankHttpClient`, `WonbankCallbackInboxProcessor` |
| `banklink` | 보험 회원·목적별 계좌 연결 | `WonbankMemberLinkService`, `WonbankAccountLinkService` |
| `premium` | 회차별 보험료·자동출금·납부 복구 | `PremiumBillCreationService`, `PremiumPaymentService` |
| `payout` | 승인 근거에 따른 지급·복구·과거 건 이관 | `InsurancePayoutPreparationService`, `InsurancePayoutExecutionService` |
| `weather` | 외부 기상자료 수집·보관 | `WeatherDailyRainfallCollector` 등 |
| `assessment` | 청구별 계산 요청·MQ·결과·최신 평가 검증 | `WeatherAssessmentRequestFacade`, `WeatherAssessmentResultProcessor` |
| `claim` | 청구 상태·직원 검토·최종 승인 정책 | `AdminClaimReviewService`, `ClaimApprovalPolicy` |

`weather`는 날씨 원본을 모으고, `assessment`는 특정 청구에 사용할 자료를 고정해 계산 업무를 수행한다. 같은 기상자료를 다루더라도 ‘관측 저장’과 ‘청구별 판단 근거’의 책임이 다르다.

## 3. 보험 회원과 원뱅킹 고객 연결

보험 사용자가 `POST /api/banking/member-link`를 호출하면 다음 순서로 처리한다.

1. 보험 로그인 회원의 현재 식별정보를 읽는다.
2. 읽기 트랜잭션을 종료한다.
3. 보험 서비스 토큰으로 원뱅킹 내부 회원 연결 API를 호출한다.
4. 결과를 받은 뒤 별도 트랜잭션에서 현재 회원 정보·권한을 다시 확인한다.
5. `wonbank_member_link`에 은행 연결 ID와 고객 참조 정보를 보관한다.

네트워크 호출 중 DB 잠금을 유지하지 않는 대신, 응답 이후 정보가 바뀌지 않았는지 다시 검증한다. 농업 회원 확인과 보험 회원 연결, 원뱅킹 고객 연결은 서로 다른 연결이다. 보험과 농업이 연결됐다는 이유만으로 은행 연결까지 완료된 것은 아니다.

농업은 1원 인증을 통한 연결을 사용하고, 보험은 현재 코드의 식별정보 기반 서버 연결 경로를 사용한다. 두 서비스를 같은 인증 절차로 설명하면 안 된다.

참고: [회원 연결 서비스](../../insurance-api/src/main/java/com/wonday/insurance/banklink/WonbankMemberLinkService.java), [원뱅킹 회원 연결](../../wonbank-api/src/main/java/com/wonday/wonbankapi/memberlink/service/MemberLinkService.java).

## 4. 목적별 계좌 동의

보험은 같은 계좌를 사용해도 두 목적을 구분한다.

| 목적 | 동의가 허용하는 일 |
| --- | --- |
| `PREMIUM_PAYMENT` | 사용자의 계좌에서 보험료를 출금 |
| `PAYOUT_RECEIVE` | 사용자의 계좌로 보험금을 수령 |

원뱅킹 사용자 세션에서 동의를 만든 뒤 보험에 `accountRef`와 `grantRef`를 등록한다. 보험은 은행 내부 검증 API로 회원 소유·계좌·서비스·목적·유효기간이 일치하는지 확인한다.

`wonbank_account_link`는 보험이 보관하는 목적별 설정이다. 원뱅킹의 `account_access_grant`는 은행이 보관하는 동의 원본이다. 보험의 연결 해제와 은행 동의 철회는 다른 동작이다. 계좌를 등록해도 계약별 자동출금까지 자동 활성화되지는 않는다.

## 5. 보험료 청구와 보험금 지급은 별도 업무

| 항목 | 보험료 청구 | 보험금 지급 |
| --- | --- | --- |
| 보험 DB | `premium_bill` | `insurance_payout` |
| 돈의 방향 | 회원 → 보험사 | 보험사 → 회원 |
| 업무 단위 | 계약 ID + 납부 회차 | 지급 건 ID |
| 시작 계기 | 직접 납부 또는 자동출금 배치 | 직원 최종 승인 이후 |
| 은행 동의 | `PREMIUM_PAYMENT` | `PAYOUT_RECEIVE` |

`insurance_payout.id`는 보험 DB의 PK다. 원뱅킹은 이를 외부 업무 식별자로 받아 `claim-payout:{payoutId}` 거래를 만든다. 은행에 같은 이름의 보험 업무 테이블을 복제하거나 두 DB를 FK로 연결하지 않는다.

보험료 수납과 보험금 지급은 같은 보험사 `INSURER_OPERATING` 계좌를 사용하도록 정했다. `INSURER_VERIFICATION`은 1원 인증 재원용이며 공용 운영 계좌와 구분한다. 계좌 초기 잔액은 0이고 모의 자금 공급으로 재원을 준비해야 한다.

## 6. 계약 가입 시 회차별 보험료를 고정하기

현재 보험료 조건은 연 139,000원을 12회로 나눈다. 1~11회는 각 11,600원, 마지막은 11,400원이다. 합계는 139,000원이다. 금액은 상품 조건과 생성 시 검증을 거쳐 청구에 고정하므로 모든 상품에 임의로 같은 가격을 강제하는 설명과 구분한다.

신규 계약은 가입 트랜잭션에서 청구 12개를 함께 생성한다. 보장은 가입 시점에 시작하며 첫 납기는 가입 시각이다. 이후 납기는 **GMT+9 원래 가입 시각에 회차별 개월 수를 더해** 구한다.

```text
1월 31일 가입
  1회차: 1월 31일
  2회차: 2월 말일
  3회차: 3월 31일
```

2월 말일에서 다시 한 달을 더하면 3월 28일 같은 날짜로 이동할 수 있어, 항상 최초 가입 시각을 기준으로 계산한다. 결과는 UTC `DATETIME(6)`으로 저장한다.

기존 청구를 재조회하거나 생성 API를 다시 호출한다고 최신 상품 가격으로 바꾸지 않는다. 일부 회차만 존재하면 조용히 보완하지 않고 불일치로 처리한다.

참고: [납기 계산](../../insurance-api/src/main/java/com/wonday/insurance/premium/PremiumBillingSchedule.java), [청구 생성](../../insurance-api/src/main/java/com/wonday/insurance/premium/PremiumBillCreationService.java), [보험료 상세 문서](../../insurance-api/docs/premium-payments.md).

## 7. 직접 납부와 자동출금은 같은 납부 엔진을 사용한다

직접 납부는 사용자의 POST, 자동출금은 배치가 시작하지만 같은 계약·회차를 처리한다. 서로 다른 기능이라고 다른 은행 업무 키로 돈을 보내면 이중 출금될 수 있다.

| 상태 | 의미 |
| --- | --- |
| `READY` | 납기·설정 등을 확인해 출금을 시작할 수 있는 대기 상태 |
| `CONFIRMING` | 요청을 시작했고 결과 확인 중 |
| `PAID` | 은행 성공을 보험 DB에 반영함 |
| `CANCELLED` | 납부할 수 없는 취소 청구. 현재 별도 사용자 취소 API 제공과는 구분 |

신규 요청은 현재 납부 계좌·동의·금액·시도 번호를 고정하고 선점한 뒤 은행에 보낸다. 직접 납부 응답은 완료 시 200, 확인 중이면 202다. 202를 실패로 표시하거나 새 회차·새 키를 만들어 재출금하면 안 된다.

자동출금 후보는 납기 도래, 자동출금 활성화, 계약 상태와 보장 종료 시각 등을 검사한다. 설정 시점보다 이전 납기의 회차를 무조건 소급 출금하는 정책으로 읽으면 안 된다. 후보 조회뿐 아니라 잠금 이후의 실제 준비 단계도 조건을 다시 확인한다.

보장 종료 시각과 같으면 신규 자동출금을 시작하지 않는다. 반면 만기 전에 이미 출금한 회차의 결과 확인은 만료됐다는 이유로 중단하지 않는다. **새 돈을 보내는 조건과 과거 돈의 결과를 확인하는 조건**은 다르다.

## 8. 보험료 응답 불명과 동의 교체

응답이 불명확하면 저장된 요청으로 결과를 먼저 조회한다. 성공이면 `PAID`로 반영하고, 미발견·거절의 종류에 따라 재전송 또는 이전 시도 정리를 수행한다.

동의가 철회돼 확정 거절된 요청을 영원히 같은 동의로만 보내면 해당 회차는 계속 `CONFIRMING`으로 남는다. 새 동의가 준비됐을 때 이전 시도를 은행에서 차단한 뒤 다음 번호로 다시 준비하도록 보완했다.

```mermaid
flowchart LR
    A[기존 출금 요청] --> B[조회·거절 확인]
    B --> C[은행 시도 정리]
    C -->|PAID| D[기존 거래 반영]
    C -->|RETRY_ALLOWED| E[다음 시도·최신 동의 준비]
    C -->|응답 불명| F[기존 스냅샷 유지·재확인]
```

계좌가 바뀌었다고 확인 중 요청의 `grantRef`만 덮어쓰지 않는다. 은행이 이전 요청을 차단하기 전에 새 동의로 바꾸면 지연 성공과 새 출금이 겹칠 수 있기 때문이다.

참고: [납부 실행](../../insurance-api/src/main/java/com/wonday/insurance/premium/PremiumPaymentService.java), [납부 준비](../../insurance-api/src/main/java/com/wonday/insurance/premium/PremiumPaymentPreparationService.java), [결과 저장](../../insurance-api/src/main/java/com/wonday/insurance/premium/PremiumPaymentResultStore.java).

## 9. 청구 접수에서 기상 계산까지 필요한 근거

보험 청구는 ‘점수를 계산해 달라’는 요청만으로 만들어지는 것이 아니다. 농업의 취소·변경 사건, 적용 계약, 확정 근무 약정과 작업군, 기상 사유, 관측소 등이 있어야 한다.

`claim_case.work_snapshot`은 청구가 참고할 근무 근거다. 현재 공고가 바뀌었다고 과거 취소 건의 작업 종류·일당·날짜를 바꾸면 안 되므로 스냅샷을 사용한다. `agreedCropCode`, `agreedWorkTypeCode`, 확정 작업군은 서로 다른 필드다. 워커는 이름을 보고 작목·작업군을 임의 추정하지 않는다.

현재 계산 요청은 농진청 RDA 관측소, 기상 사유 취소, 지원하는 근무 창과 여섯 작업군 등의 계약을 검증한다. 관리자는 청구에 사용할 관측소를 먼저 선정한다. ‘아무 취소 건이나 MQ에 넣으면 자동 계산·자동 지급’되는 구조가 아니다.

## 10. 계산 요청은 왜 DB와 outbox를 먼저 저장하는가

청구 계산 요청에는 `request_id`가 있다. 같은 요청 ID를 재전송하는 것과 새 관측자료로 재계산하는 것을 구분한다.

1. 관리자가 계산 요청 API에 `Idempotency-Key`를 보낸다.
2. 준비 단계에서 청구·관측소·작업 원본을 확인한다.
3. R1이면 필요할 전날 공식 일강수량을 수집한다. 외부 API 호출 동안 청구 잠금을 유지하지 않는다.
4. 별도 트랜잭션에서 관리자 권한과 청구 원본 지문을 다시 확인한다.
5. 관측·공식 일강수·작업·사유를 포함한 요청 JSON과 지문을 고정한다.
6. `ai_analysis_job`과 보험 DB의 `outbox_event`를 함께 커밋한다.
7. 발행기가 저장된 JSON을 RabbitMQ에 보낸다.

같은 ID의 기존 요청은 최초 작업을 반환하고 외부 기상 API를 다시 호출하지 않는다. 새로운 자료로 재계산하려면 새 ID를 사용한다. 미완료 `REQUESTED`가 있으면 무분별하게 다음 요청을 만들지 못하게 막는다.

요청 outbox는 원뱅킹의 거래 outbox와 테이블 이름이 같아도 다른 DB의 별도 책임이다.

참고: [요청 Facade](../../insurance-api/src/main/java/com/wonday/insurance/assessment/WeatherAssessmentRequestFacade.java), [요청 저장](../../insurance-api/src/main/java/com/wonday/insurance/assessment/WeatherAssessmentRequestService.java), [요청 구성](../../insurance-api/src/main/java/com/wonday/insurance/assessment/WeatherAssessmentRequestFactory.java).

## 11. RabbitMQ에서 각 장치가 보장하는 것

| 장치 | 보장하려는 것 | 보장하지 않는 것 |
| --- | --- | --- |
| durable 큐 + persistent 메시지 | 브로커 재시작에 대비한 보관 | 업무가 한 번만 실행됨 |
| publisher confirm | 브로커가 발행을 수락했는지 | 워커 계산이나 보험 DB 저장 완료 |
| mandatory + 반환 확인 | 메시지가 큐로 라우팅됐는지 | 소비자의 성공 |
| consumer ACK | 해당 전달의 처리를 마쳤음을 브로커에 알림 | 다른 DB와의 원자적 커밋 |
| 요청 ID·본문 지문 | 중복·내용 충돌 판별 | 새로운 ID로 보낸 동일 업무의 무제한 중복 방지 |

현재 이름은 다음과 같다.

| 구성 | 값 |
| --- | --- |
| Exchange | `wonday.weather.assessment` |
| 요청 큐 | `wonday.weather.assessment.request.v1` |
| 결과 큐 | `wonday.weather.assessment.result.v1` |
| 요청 routing key | `assessment.request.v1` |
| 결과 routing key | `assessment.result.v1` |
| 요청 DLQ | `wonday.weather.assessment.request.dlq.v1` |
| 결과 DLQ | `wonday.weather.assessment.result.dlq.v1` |

보험 발행기는 시도마다 다른 발행 확인 식별자를 쓰면서 메시지의 업무 `request_id`는 유지한다. 발행 제한 시간은 선점 기간보다 짧게 두고, 수락 확인을 받지 못하면 동일 요청을 재발행할 수 있다.

## 12. 실제 워커는 어디에서 실행되는가

실행 모듈은 `worker.app`이다. Docker Compose 서비스 이름이 `weather-worker`여도 파이썬 모듈명이 같은 뜻은 아니다.

```text
worker/app/__main__.py : RabbitMQ 연결·실행
worker/app/consumer.py : 전달 수신·결과 발행·ACK·재시도
worker/app/assessment.py : 메시지 검증과 계산 연결
worker/app/store.py : SQLite 결과 보관·요청 중복 방지
worker/code/pipeline/run_weather_pipeline.py : 공통 정제·특성·예측 경로
```

워커는 보험 MySQL에 직접 접속해 청구를 바꾸거나 은행 송금을 하지 않는다. 받은 스냅샷으로 계산하고 결과를 돌려준다. CSV 검증 경로와 메시지 경로가 같은 계산 함수를 재사용하므로 서로 다른 수식이 생기는 일을 줄인다.

Docker 실행 방식은 [워커 README](../../worker/app/README.md)와 [큐 설정](../../worker/app/transport.json)이 기준이다. 실제 `.env`의 비밀번호를 코드나 학습 문서에 넣지 않는다.

## 13. 입력 JSON을 읽는 법

실제 전체 관측 배열 대신 구조만 보여 주는 학습용 예시다. 빈 배열로는 정상 점수를 계산할 수 없다.

```json
{
  "schema_version": "weather-score.v1",
  "request_id": "example-request-id",
  "claim_case_id": 123,
  "station_code": "486803A001",
  "cancellation_reason": "RAIN",
  "work": {
    "work_date": "2026-07-15",
    "work_start": "08:00",
    "work_end": "17:00",
    "timezone": "Asia/Seoul",
    "work_group_id": "OPEN_FIELD_HARVEST"
  },
  "observations": [],
  "official_daily_rainfall": []
}
```

관측의 짧은 필드명은 `date`, `wind`, `rn`, `temp`, `hum`이다. 특히 **`rn`은 10분 강수량이 아니라 일 누적강수량**이다. 이를 그대로 시간별 강수로 더하면 잘못된 점수가 나온다.

| 지수 | 대상 사유 | 주요 입력 |
| --- | --- | --- |
| R1 | 강수·강풍 | 평균풍속, 일 누적강수로 구한 구간 강수, 선행 24시간 강수 등 |
| R2 | 폭염 | 기온·습도에서 구한 체감온도 관련 특성 |

현재 지원 작업 창은 한국시간 08:00~17:00이다. 작업 구간은 10분 단위 54개이고, R1은 선행 강수 계산 때문에 전날 08:00~당일 17:00 양 끝을 포함한 관측 199개를 기본으로 사용한다. R2는 당일 08:10~17:00의 54개 관측을 사용한다.

빈 값과 정상 0을 구분한다. 결측은 점수 보류의 이유이고, 실제 강수 0은 유효한 값이다. 숫자 문자열·잘못된 시각·서로 다른 중복 관측 같은 계약 위반은 별도의 거절 사유다.

## 14. 전날 24:00과 공식 일강수량 보완

농진청 누적 강수는 날짜 경계에서 초기화될 수 있다. 원본 전날 `24:00`과 다음 날 `00:00`이 같은 정규화 시각으로 모이면, 그 시점의 0이 ‘하루 종일 강수 없음’인지 ‘다음 날 초기화’인지 구분하기 어려울 수 있다.

워커는 공식 자료가 없는 자정 0을 무조건 전날 총량으로 믿지 않는다. 이를 정상 0으로 임의 보완하면 누락이 가려지거나 잘못된 강수 차분이 생길 수 있다.

보험은 같은 RDA 관측소·전날 날짜의 공식 일강수량을 수집해 `weather_daily_rainfall`에 보관하고, 검증된 자료를 요청의 `official_daily_rainfall`에 넣는다. 전날 총량이 공식적으로 0이면 그 0도 유효하게 사용한다.

```text
자정 구간 강수 = 공식 전날 총량 - 전날 23:50 누적값
새날 00:10 구간 강수 = 새날 00:10 누적값
```

일강수 총량으로 누락된 여러 시간대의 강수를 임의 분배하지 않는다. 필요한 다른 관측이 빠졌다면 공식 일강수가 있어도 `PENDING`일 수 있다. R2 계산에는 이 전날 일강수 보완이 필요하지 않다.

시각은 DB에 UTC로 보관하되 작업일·자정·집계 창은 GMT+9로 해석한다. DB에서 `03:00`이 보인다고 한국시간 오전 3시의 근무라고 읽으면 안 된다. 한국시간 12시와 같은 순간일 수 있다.

참고: [공식 일강수 수집](../../insurance-api/src/main/java/com/wonday/insurance/weather/WeatherDailyRainfallCollector.java), [관측 선택](../../insurance-api/src/main/java/com/wonday/insurance/assessment/WeatherAssessmentObservationReader.java), [강수 차분](../../worker/code/pipeline/run_weather_pipeline.py).

## 15. Frozen ECOD와 점수의 의미

Frozen은 계산할 때마다 모델을 다시 학습하지 않고, 고정한 학습 기준·분포와 자산을 사용한다는 뜻이다. 같은 입력과 같은 모델·가중치·정책 버전이면 같은 근거로 결과를 재현할 수 있어야 한다.

ECOD 기반 AI 점수는 학습 기준에서 입력이 얼마나 특이한지 보는 이상도 성분이다. 물리 점수와 함께 가중합하지만, 최종 점수를 사고 확률이나 지급률로 바로 해석하지 않는다.

개념식은 다음과 같다. 실제 계수는 작업군별 `plan2` 가중치 파일이 기준이다.

```text
R1 = 강수 물리점수의 가중합 + 풍속 물리점수의 가중합 + AI1 이상도 점수의 가중합
R2 = 폭염 물리점수의 가중합 + AI2 이상도 점수의 가중합
```

예를 들어 `OPEN_FIELD_HARVEST`의 현재 plan2는 다음과 같다.

```text
R1 = 0.635 × S_R + 0.265 × S_W + 0.100 × S_AI1
R2 = 0.900 × S_H + 0.100 × S_AI2

가상의 성분 S_R=80, S_W=60, S_AI1=50이면 R1=71.7
```

71.7은 71.7% 지급을 뜻하지 않는다. 보험은 계약·사유·평가 근거와 지급 구간표를 적용해 금액을 결정한다. 워커 응답에는 모델·가중치·기준표·정책 버전의 참조도 포함한다.

참고: [고정 가중치](../../worker/code/step05/weights.json), [워커 계산 연결](../../worker/app/assessment.py).

## 16. 워커의 결과 보관 → 발행 → ACK

```mermaid
sequenceDiagram
    participant Q as RabbitMQ 요청 큐
    participant W as 워커
    participant S as SQLite
    participant R as 결과 큐
    Q->>W: request_id와 입력
    W->>S: 기존 ID·지문 확인
    W->>W: 신규이면 계산
    W->>S: 결과 커밋
    W->>R: 결과 발행·confirm 확인
    W->>Q: 원본 요청 ACK
```

같은 요청 ID와 같은 JSON은 SQLite의 저장 결과를 재사용한다. 같은 ID에 다른 본문은 `REQUEST_ID_REUSED`로 거절한다. JSON 객체 키 순서는 정규화하지만 관측 배열 순서나 추가 필드까지 무조건 같은 내용으로 취급하는 것은 아니다.

결과 발행 직후 연결이 끊기면 요청이 다시 전달되고 같은 결과가 재발행될 수 있다. 결과를 보내기 전에 원본을 ACK해 버리면 워커가 죽었을 때 결과가 영구 누락될 수 있어 순서가 중요하다.

현재 워커는 `prefetch=1`, 수동 ACK이며 내부 계산 실패는 최초 포함 최대 3회, 5초·30초 재시도 큐를 사용한다. 최종 실패는 `FAILED` 결과와 원본 DLQ 보관으로 이어진다.

SQLite 상태 볼륨은 재시작 시 유지해야 한다. 여러 워커가 각자의 로컬 SQLite를 쓰면 저장소가 공유되지 않으므로 다중 복제본의 공용 멱등 저장 전략은 별도로 설계해야 한다.

## 17. 보험 결과 수신과 평가 저장

보험의 Listener는 결과를 디코딩하고 별도 빈의 결과 처리기를 호출한다. 처리기가 트랜잭션 커밋까지 정상 반환한 후 컨테이너가 ACK한다. `AUTO` ACK 설정을 ‘DB 처리 전에 무조건 자동 확인’이라는 뜻으로 읽으면 안 된다.

처리 순서는 다음과 같다.

1. `request_id`로 원래 계산 작업을 찾는다.
2. 청구 → 작업 순서로 잠그고 현재 상태를 다시 읽는다.
3. 요청 ID·청구 ID·대상 지수·모델 참조·결과 구조를 검증한다.
4. 같은 결과 지문이면 중복으로 종료하고, 다른 결과면 충돌로 거절한다.
5. 최신 요청인지, 청구가 여전히 검토 가능한지, 원본이 일치하는지 확인한다.
6. 계산 완료면 `risk_assessment`를 만들고 작업의 `assessmentId`·완료 정보를 함께 커밋한다.
7. 보류·거절·실패면 결과 원문과 사유를 작업에 보관하고 정상 평가를 생성하지 않는다.

| 워커 상태 | 보험에서의 의미 |
| --- | --- |
| `CALCULATED` | 계산 완료. 지급 승인과 별개 |
| `PENDING` | 입력 부족·품질 보류. 점수를 0으로 간주하지 않음 |
| `REJECTED` | 입력·버전·작업군 등의 계약 위반 |
| `FAILED` | 워커 내부 오류가 재시도 후에도 지속 |

계산 요청 API의 응답은 작업 진행 정보다. `assessmentId`는 저장된 위험 평가의 ID이며 점수 그 자체가 아니다. 청구 상세의 평가 근거와 연결해서 읽어야 한다.

참고: [결과 처리](../../insurance-api/src/main/java/com/wonday/insurance/assessment/WeatherAssessmentResultProcessor.java), [Listener](../../insurance-api/src/main/java/com/wonday/insurance/assessment/WeatherAssessmentResultListener.java), [수신 재시도 설정](../../insurance-api/src/main/java/com/wonday/insurance/assessment/WeatherAssessmentResultListenerConfig.java).

## 18. DLQ와 관리자 작업 종료

보험 DB의 일시 장애는 결과 처리에서 최초 포함 최대 3회 재시도한다. 워커의 5초·30초 계산 재시도와 별도의 정책이다. 지속 실패나 처리할 수 없는 결과는 결과 DLQ로 이동할 수 있다.

이때 작업이 `REQUESTED`로 남으면 새 계산 요청이 차단된다. 복구 방식은 다음 두 가지를 구분한다.

- 장애 원인을 해결하고 **기존 결과를 다시 반영**한다. 같은 결과가 한 번만 저장돼야 한다.
- 관리자가 사유를 남겨 **기존 미완료 작업을 종료**하고 새 요청 ID로 다시 계산한다.

관리자 종료 API는 `/api/admin/assessment-requests/{requestId}/cancel`이다. RabbitMQ 큐에서 메시지를 즉시 제거하거나 실행 중인 파이썬 프로세스를 강제 종료하는 기능이 아니다. 보험 DB에서 해당 결과의 적용 권한을 종료하는 절차다.

종료 후 옛 결과가 늦게 도착하면 원문을 보관할 수 있지만 평가를 새로 만들거나 후속 요청을 덮지 않는다. 이 차단이 있어야 DLQ·지연 메시지와 새 계산이 함께 존재해도 최신 근거를 보존한다.

## 19. 재계산 중 옛 점수로 승인하지 않기

이미 지급 가능한 평가가 있더라도 새로운 요청이 `REQUESTED` 또는 `PENDING`이면 예전 평가로 최종 승인하면 안 된다. 단순히 가장 최근 `risk_assessment` 한 행만 찾는 정책으로는 이를 막을 수 없다.

`WeatherAssessmentApprovalGuard`는 최신 계산 작업이 `CALCULATED`인지, 그 작업의 `assessmentId`·요청 ID·지수가 승인 후보와 맞는지 확인한다. 미리보기와 실제 승인에서 같은 정책을 사용하며 실제 승인은 청구 잠금 안에서 검사한다.

직원이 이전 화면을 열어 두었다면 `expectedUpdatedAt`, 평가 ID, 지급 구간 ID, 기대 금액·규칙 버전을 다시 대조한다. 다른 청구와 한도를 공유하는 계약도 잠가 동시 승인에 의한 한도 초과를 방어한다.

참고: [승인 가드](../../insurance-api/src/main/java/com/wonday/insurance/assessment/WeatherAssessmentApprovalGuard.java), [최종 승인](../../insurance-api/src/main/java/com/wonday/insurance/claim/AdminClaimReviewService.java), [승인 정책](../../insurance-api/src/main/java/com/wonday/insurance/claim/ClaimApprovalPolicy.java).

## 20. 최종 승인 버튼이 지급을 시작한다

별도의 지급 버튼을 두는 흐름이 아니다. 현재 승인 조정 서비스는 다음 순서로 동작한다.

1. 직원 권한과 최신 승인 근거를 검증한다.
2. 청구 `APPROVED`, 승인 근거, 이력, `insurance_payout READY`를 같은 트랜잭션으로 저장한다.
3. 승인 커밋이 끝난 뒤 보험금 지급 실행 서비스를 호출한다.
4. 지급이 실패하거나 결과가 불명확해도 이미 커밋한 승인은 유지한다.
5. 남은 `READY`·`CONFIRMING`은 배치·조회·콜백으로 복구한다.

현재 `POST /api/admin/claims/{claimId}/approve`는 정상 승인 처리 후 **204**를 반환한다. 204를 은행 입금 완료로 해석하지 않는다. `/api/admin/claims/{claimId}/payout` 또는 본인 지급 조회에서 `PAID`를 확인한다.

이 문서는 현재 코드를 기준으로 작성했다. 과거 대화나 수동 테스트에서 보았던 다른 응답 본문과 현재 API를 혼동하지 않는다.

참고: [승인 조정 서비스](../../insurance-api/src/main/java/com/wonday/insurance/claim/AdminClaimApprovalService.java), [승인 API](../../insurance-api/src/main/java/com/wonday/insurance/claim/AdminClaimApi.java).

## 21. 보험금 지급·복구와 과거 승인 건 이관

보험금도 `READY → CONFIRMING → PAID`로 관리한다. 승인 평가·금액은 지급 건에 고정하고, 새 지급 시 수령 계좌·동의를 확인해 요청 스냅샷을 저장한다. 확인 중에는 같은 지급 ID·시도·금액·동의를 사용한다.

은행의 성공이 확인되면 저장하고, 결과가 불명확하면 조회한다. 수령 동의 거절로 더 진행할 수 없다면 이전 시도 정리를 요청한다. `RETRY_ALLOWED`일 때만 다음 시도의 `READY`로 전환하고 새 동의를 읽는다. 과거 지연 성공이 있으면 추가 지급 없이 그 결과를 반영한다.

은행 요청 전에 DB 트랜잭션을 끝내고, 응답 저장을 통신 예외 catch 밖에서 수행한다. DB 저장 실패를 은행 통신 실패로 바꾸면 장애 원인과 복구 상태를 잘못 이해할 수 있기 때문이다.

배포 전 `APPROVED`지만 지급 행이 없던 청구도 별도 이관 경로로 다뤘다. 저장된 승인 평가·금액을 사용해 대상 지급 행을 한 번 생성하며, 이관 대상이 없다고 임의 승인이나 송금을 새로 만드는 기능은 아니다. 기존 지급·은행 결과와의 대조가 필요한 건은 무조건 신규 지급으로 처리하지 않는다.

참고: [지급 실행](../../insurance-api/src/main/java/com/wonday/insurance/payout/InsurancePayoutExecutionService.java), [지급 준비](../../insurance-api/src/main/java/com/wonday/insurance/payout/InsurancePayoutPreparationService.java), [기존 건 이관](../../insurance-api/src/main/java/com/wonday/insurance/payout/InsurancePayoutBackfillService.java).

## 22. HTTP 콜백 Inbox와 MQ는 다른 경로다

| 구분 | 은행 거래 결과 | 기상 위험지수 계산 |
| --- | --- | --- |
| 전송 | 은행 outbox → HTTP 콜백 | 보험 outbox → RabbitMQ → 워커 → 결과 큐 |
| 결과 키 | `eventRef`, 은행 거래·업무 키 | `request_id`, 계산 작업 ID |
| 수신 근거 | 보험 `wonbank_callback_inbox` | `ai_analysis_job`의 요청·결과와 `risk_assessment` |
| 중복 방지 목적 | 같은 거래를 여러 번 지급 완료로 반영하지 않음 | 같은 계산 결과를 여러 평가로 생성하지 않음 |
| 실제 돈 변경 | 원뱅킹이 이미 수행 | 수행하지 않음 |

은행 콜백은 inbox 저장 후 204, 별도 처리에서 보험료·보험금 완료와 수신함 완료를 함께 커밋한다. 은행 결과 조회와 콜백이 동시에 도착해도 동일 거래는 한 번만 반영한다.

현재 보험금 지급 콜백을 새 MQ 경로로 바꾸지는 않았다. MQ는 기상 계산 워커 연동에 사용하고, 금융거래 결과는 HTTP 콜백 + outbox/inbox를 사용한다.

## 23. API 지도

| 목적 | 보험 API |
| --- | --- |
| 회원 연결 | `POST`, `GET /api/banking/member-link` |
| 목적별 계좌 | `PUT`, `DELETE /api/banking/accounts/{purpose}`, `GET /api/banking/accounts` |
| 회차별 청구 | `POST`, `GET /api/contracts/{contractId}/premium-bills` |
| 직접 납부 | `POST /api/contracts/{contractId}/premium-payments/{installmentNumber}` |
| 자동출금 설정 | `GET`, `PUT`, `DELETE /api/contracts/{contractId}/auto-payment` |
| 계산 요청 | `POST /api/admin/claims/{claimId}/assessment-requests` |
| 계산 작업 조회 | `GET /api/admin/assessment-requests/{requestId}` |
| 미완료 작업 종료 | `POST /api/admin/assessment-requests/{requestId}/cancel` |
| 청구 검토·최종 승인 | `GET /api/admin/claims/{claimId}`, `POST /api/admin/claims/{claimId}/approve` |
| 지급 조회 | `GET /api/claims/{claimId}/payout`, `GET /api/admin/claims/{claimId}/payout` |
| 은행 결과 수신 | `POST /api/internal/wonbank/transaction-events` |

일반 회원은 보험 로그인 세션, 직원 API는 관리자 세션을 사용한다. 변경 요청에는 현재 세션의 CSRF가 필요하다. 서버 간 Bearer 토큰을 사용자 세션 대신 넣는 것으로 권한을 얻을 수 없다.

## 24. 어떤 기록부터 보면 되는가

| 궁금한 것 | 먼저 볼 기록 |
| --- | --- |
| 납부해야 할 회차·금액 | `premium_bill` |
| 자동출금 활성화 여부 | `premium_auto_payment` |
| 어떤 계좌·동의를 사용할지 | `wonbank_account_link` |
| 계산을 요청했는지 | `ai_analysis_job` |
| 메시지를 보낼 의무가 저장됐는지 | 보험 `outbox_event` |
| 정상 평가가 생성됐는지 | 작업의 `assessment_id`와 `risk_assessment` |
| 어떤 근거로 직원이 승인했는지 | `claim_approval`, 청구 이력 |
| 실제 지급을 확인했는지 | `insurance_payout.transaction_ref`와 은행 성공 거래 |
| 콜백은 받았는데 반영이 안 됐는지 | `wonbank_callback_inbox`의 `PENDING`·오류·재처리 시각 |

같은 `outbox_event`라는 이름이어도 DB 소속을 확인한다. 점수가 없으면 은행부터 볼 것이 아니라 계산 요청·관측 품질·결과 큐·평가 저장 순서로 살펴본다. 반대로 이미 `PAID`인 돈의 문제는 모델을 재실행해서 해결하지 않는다.

## 25. 테스트를 통해 로직 읽기

| 테스트 | 공부할 내용 |
| --- | --- |
| [보험료 자동출금 흐름](../../insurance-api/src/test/java/com/wonday/insurance/premium/PremiumAutomaticPaymentFlowIntegrationTest.java) | 납기·선점·응답 불명·설정 해제 후 결과 확인 |
| [보험금 결과 저장](../../insurance-api/src/test/java/com/wonday/insurance/payout/InsurancePayoutResultStoreIntegrationTest.java) | 성공 반영·동의 전환·늦은 응답·롤백 |
| [기상 결과 DB 반영](../../insurance-api/src/test/java/com/wonday/insurance/assessment/WeatherAssessmentResultProcessorIntegrationTest.java) | 정상 평가·중복·충돌·같은 트랜잭션 |
| [기상 결과 RabbitMQ 수신](../../insurance-api/src/test/java/com/wonday/insurance/assessment/WeatherAssessmentResultRabbitIntegrationTest.java) | ACK·DB 장애 재시도·결과 DLQ |
| [기상 작업 복구](../../insurance-api/src/test/java/com/wonday/insurance/assessment/WeatherAssessmentRecoveryIntegrationTest.java) | 관리자 종료·늦은 결과·후속 요청 보호 |

```bash
# 저장소 루트에서 RabbitMQ 없이 워커 계산·저장·전달 로직의 단위 테스트
python -m unittest discover -s worker/tests -p 'test_*.py' -v

# insurance-api에서 특정 DB·MQ 통합 테스트
cd insurance-api
./gradlew test --tests 'com.wonday.insurance.assessment.WeatherAssessmentResultRabbitIntegrationTest'
```

Java 테스트가 격리 RabbitMQ·MySQL과 합성 메시지를 사용하는 것과 실제 파이썬 프로세스까지 실행하는 전체 연동 검증은 다르다. Java 테스트마다 개발용 RabbitMQ 비밀번호를 입력하거나 실제 워커 컨테이너를 항상 띄워야 하는 방식으로 만들지 않았다. 실제 전체 경로를 검증할 때는 별도 테스트 브로커와 워커, 모델 자산·상태 볼륨을 준비해야 한다.

이 문서는 현재 구현의 흐름을 정리한 학습 자료다. 작성 중 테스트·운영 호출을 새로 실행하지 않았고, 전체 프론트 연결·운영 배포 완료를 보증하지 않는다.
