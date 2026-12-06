# 원뱅킹 연결과 보험료 납부

보험 서버는 회차별 청구를 관리하고, 원뱅킹은 내부 모의 계좌 사이의 실제 잔액 변경과 원장 기록을 담당한다. 직접 납부와 자동출금은 같은 계약 ID·회차를 업무 키로 사용한다.

## 현재 범위

- 원뱅킹 회원 연결과 목적별 계좌 동의 등록·조회·연결 해제
- 계약 가입과 같은 트랜잭션에서 12개 보험료 청구 생성
- 회차별 직접 납부와 계약별 자동출금 설정
- 응답 불명 시 거래 조회·동일 요청 재시도와 선점 인계
- 별도 스레드를 사용하는 신규 자동출금 및 기존 거래 확인 배치

보험금 지급 요청, 거래 결과 콜백 수신·중복 처리는 후속 작업이다. `PAYOUT_RECEIVE` 계좌 연결이 존재하는 것만으로 보험금 지급까지 구현된 것은 아니다.

## 보험료와 납기

| 항목 | 기준 |
|---|---|
| 현재 확정 상품 연 보험료 | 139,000원 |
| 납부 회차 | 12회 |
| 1~11회 금액 | 회차별 11,600원 |
| 12회 금액 | 11,400원 |
| 첫 납기 | 가입 시각 |
| 이후 납기 | GMT+9 가입 시각에 회차별 개월 수를 더해 계산 |
| 월말 처리 | 대상 월에 같은 날짜가 없으면 그달 말일 |
| 보장 시작 | 가입 즉시. 납부 완료 시각과 분리 |

매번 원래 가입 시각에서 계산한다. 1월 31일 가입이면 2회차는 2월 말일, 3회차는 3월 31일이며 이전 회차의 말일에서 이어 계산하지 않는다. DB는 UTC `DATETIME(6)`, API는 GMT+9 `+09:00`으로 표현한다.

`premium_bill`에는 생성 시 금액·납기를 고정한다. 기존 12개 청구 재조회·재생성 요청은 당시 금액과 납기를 유지하며 최신 상품 가격으로 덮어쓰지 않는다. 일부 회차만 존재하면 자동 보완하지 않고 충돌로 처리한다.

## 로컬 주소와 인증

| 서버 | 로컬 주소 | 현재 운영 내부 주소 |
|---|---|---|
| 보험 | `http://localhost:8080` | `http://127.0.0.1:18082` |
| 원뱅킹 | `http://localhost:8082` | `http://127.0.0.1:18084` |

아래 요청 경로는 보험 API 직접 호출 기준이다. 웹의 보험 프록시를 사용하면 `/api/insurance/` 경로로 변환한다. 보험 사용자 API에는 `INSURANCESESSION` 쿠키를 유지하며 WORKER 권한과 본인 계약을 사용한다.

1. `GET /api/auth/csrf`로 CSRF 토큰을 조회한다.
2. `POST /api/auth/login`에 `application/x-www-form-urlencoded`로 `loginId`, `password`를 보내고 토큰 헤더를 함께 전달한다.
3. 로그인 성공 후 CSRF 토큰을 다시 조회한다.
4. POST·PUT·DELETE 요청에 새 토큰을 응답의 `headerName` 이름으로 전달한다. JSON 요청은 `Content-Type: application/json`, 응답은 `Accept: application/json`을 사용한다.

원뱅킹 사용자 세션과 보험 사용자 세션은 별개다. 보험 서버가 원뱅킹 내부 API를 호출할 때는 서버 전용 Bearer 토큰을 사용하며 브라우저에 전달하지 않는다.

## 회원과 납부 계좌 연결

| 기능 | 메서드·경로 |
|---|---|
| 보험 회원과 원뱅킹 고객 연결 | POST `/api/banking/member-link` |
| 현재 회원 연결 조회 | GET `/api/banking/member-link` |
| 보험료 출금 계좌 연결 | PUT `/api/banking/accounts/PREMIUM_PAYMENT` |
| 연결 계좌 목록 조회 | GET `/api/banking/accounts` |
| 보험 서버의 납부 계좌 연결 해제 | DELETE `/api/banking/accounts/PREMIUM_PAYMENT` |

회원 연결 POST는 본문 없이 현재 회원의 확인된 정보를 사용한다. 계좌 연결 PUT의 본문은 다음과 같다. UUID는 원뱅킹에서 실제로 발급받은 본인 계좌와 동의의 값으로 대체한다.

```json
{
  "accountRef": "22222222-2222-4222-8222-222222222222",
  "grantRef": "33333333-3333-4333-8333-333333333333"
}
```

원뱅킹에서 본인 세션으로 `PREMIUM_PAYMENT` 동의를 먼저 발급받아야 한다. 보험 서버는 내부 동의 검증 API로 소유자·호출 서비스·계좌·목적·유효기간을 확인한 뒤 등록한다. 계좌번호 대신 `accountRef`, 동의 식별값으로 `grantRef`를 사용한다.

보험 서버의 연결 해제 API는 로컬 계좌 설정을 해제한다. 원뱅킹 동의 자체를 철회하는 API와 구분한다. 계좌 동의 등록만으로 계약별 자동출금이 켜지지는 않는다.

## 청구 조회와 직접 납부

| 기능 | 메서드·경로 | 정상 응답 |
|---|---|---|
| 회차 목록 조회 | GET `/api/contracts/{contractId}/premium-bills` | 200, 회차 순 배열 |
| 기존 계약의 청구 생성·재조회 | POST `/api/contracts/{contractId}/premium-bills` | 200, 12개 배열 |
| 특정 회차 직접 납부 | POST `/api/contracts/{contractId}/premium-payments/{installmentNumber}` | 완료 200 / 결과 확인 중 202 |

POST 두 경로는 본문이 없다. 신규 계약은 가입 과정에서 청구를 함께 생성하므로 별도 청구 생성 호출이 필요하지 않다. 회차는 1~12이며 계약 ID는 양의 10진 정수로 전달한다.

직접 납부는 납기 도래 후 가능하다. 자동출금의 신규 출금 재시도 대기 중이라도 직접 납부는 즉시 시도할 수 있다. 이미 출금 요청을 시작한 `CONFIRMING`의 유효한 선점과 결과 재확인 대기는 직접 납부 재요청으로 해제하지 않는다.

청구 응답에는 `billId`, `contractId`, `installmentNumber`, `amount`, `currency`, `dueAt`, `status`, `transactionRef`, `completedAt`이 포함된다. 내부 동의·선점 정보는 노출하지 않는다. 사용자 금융 API의 응답에는 `Cache-Control: no-store`를 적용한다.

| 청구 상태 | 의미 |
|---|---|
| `READY` | 아직 출금을 시작하지 않은 미납 청구 |
| `CONFIRMING` | 출금 요청을 시작했으며 완료 여부 확인 중 |
| `PAID` | 원뱅킹 성공 결과를 보험 DB에 저장한 상태 |
| `CANCELLED` | 납부할 수 없는 취소 청구. 별도의 취소 API는 현재 제공하지 않음 |

`202`는 실패도 완료도 아니다. 같은 계약·회차를 조회하거나 동일 납부 경로를 재호출한다. 이미 `PAID`인 회차는 원뱅킹에 추가 출금을 요청하지 않고 기존 결과를 반환한다.

## 계약별 자동출금 설정

| 기능 | 메서드·경로 | 정상 응답 |
|---|---|---|
| 설정 조회 | GET `/api/contracts/{contractId}/auto-payment` | 200 |
| 활성화 | PUT `/api/contracts/{contractId}/auto-payment` | 200 |
| 해제 | DELETE `/api/contracts/{contractId}/auto-payment` | 204 |

세 요청 모두 본문이 없다. 설정이 없으면 조회 결과는 `enabled: false`이며, 설정 조회만으로 DB 행을 생성하지 않는다. 활성화에는 활성 계약·약관 동의·12개 청구·사용 가능한 납부 계좌 설정이 필요하다. 원뱅킹의 동의 유효성은 실제 출금 시 다시 검증된다.

- 설정 API 자체는 출금을 실행하지 않는다.
- **납기가 `enabledAt` 이상인 회차부터** 자동출금 대상으로 삼는다.
- 설정 전에 납기가 지난 미납분은 직접 납부한다.
- 설정 유지 중 납기가 도래한 회차는 미납이 되어도 적용 대상에서 제외하지 않는다.
- 이미 켜진 설정을 다시 켜면 기존 `enabledAt`을 유지한다.
- 해제 후 다시 켜면 새 `enabledAt`을 적용한다.
- 후보 조회 후에도 선점 시 최신 설정·적용 시작 시각을 재검증한다.
- 자동출금 해제는 이미 시작한 거래를 취소하지 않는다. 해당 거래의 확인·동일 요청 복구는 계속 필요하다.

예를 들어 12월 6일 설정 시 12월 1일 납기분은 직접 납부하고, 1월 1일 납기분부터 자동출금한다.

## 처리와 복구

```text
READY
  ├─ 계좌 등 출금 준비 실패 → READY 유지, 신규 출금 재시도 예약
  └─ 요청 스냅샷·선점 커밋 → CONFIRMING → 원뱅킹 호출
                                        ├─ 성공 → PAID
                                        └─ 응답 불명 → 거래 조회·재확인 예약
```

회원 → 계약 → 청구 순서로 잠그고 요청 스냅샷과 선점을 커밋한 뒤 HTTP를 호출한다. HTTP 통신 중에는 보험 DB 트랜잭션을 유지하지 않는다. 결과는 별도 트랜잭션으로 저장한다.

처리 중인 요청의 외부 회원 ID·출금 계좌·동의·금액은 고정한다. 현재 계좌 설정이 바뀌어도 기존 요청을 새 계좌나 동의로 바꾸지 않는다. 보험사 운영 계좌는 원뱅킹이 관리하며, 보험 서버가 현재 운영 계좌 설정을 조회해 기존 거래와 비교하지 않는다.

기존 거래 확인은 먼저 원뱅킹 거래 조회를 호출한다. 성공이면 추가 POST 없이 완료하고, 진행 중이면 확인을 예약한다. 404는 실패 확정이 아니므로 원래 업무 키와 동일 본문으로 재전송할 수 있다. 실제 `FAILED` 거래는 현재 로직에서 재확인 상태를 유지하며 새 지급·납부 건으로 자동 전환하지 않는다. 처리 중 요청의 동의 교체나 수동 종료·운영 복구 API는 후속 정책과 구현이 필요하다.

이전 작업자의 선점 토큰이 만료되거나 인계되면 해당 작업자는 완료·재예약을 덮어쓸 수 없다. 완료 결과 저장에는 현재 회원 역할, 계약 활성 여부, 로컬 계좌 연결 유지 여부를 요구하지 않는다. 이미 이동한 돈의 결과를 보존하기 위해서다.

## 실행 설정

보험 서버가 원뱅킹을 호출하려면 다음 값을 설정한다. `.env.example`의 항목을 로컬 `.env` 또는 운영 보험 서버 환경 파일에 반영한다.

```ini
INSURANCE_WONBANK_ENABLED=true
WONBANK_API_BASE_URL=http://127.0.0.1:8082
WONBANK_INSURANCE_SERVICE_TOKEN=원뱅킹과_공유한_보험서버_전용토큰

INSURANCE_PREMIUM_AUTO_PAYMENT_ENABLED=false
INSURANCE_PREMIUM_CONFIRMATION_ENABLED=false
```

운영 보험 서버의 원뱅킹 주소는 현재 `http://127.0.0.1:18084`다. 같은 `WONBANK_INSURANCE_SERVICE_TOKEN`을 원뱅킹에도 설정한다. 보험료 출금에는 원뱅킹의 보험사 운영 계좌 설정 `WONBANK_INSURER_OPERATING_ACCOUNT_REF`와 본인 출금 계좌 잔액도 필요하다.

검증 후 신규 자동출금은 `INSURANCE_PREMIUM_AUTO_PAYMENT_ENABLED=true`, 기존 요청의 자동 확인·복구는 `INSURANCE_PREMIUM_CONFIRMATION_ENABLED=true`로 각각 활성화하고 보험 서버를 재시작한다. 신규 자동출금을 중단하더라도 이미 처리 중인 거래를 복구하려면 결과 확인은 활성화 상태를 유지한다. 결과 확인은 직접 납부로 시작한 거래도 처리하며, 조회 외에 동일 요청 재전송을 할 수 있다.

| Spring 설정 | 기본값 | 의미 |
|---|---|---|
| `insurance.premium.auto-payment-initial-delay-ms` | 10000 | 신규 자동출금 최초 실행 대기 |
| `insurance.premium.auto-payment-delay-ms` | 60000 | 신규 자동출금 배치 완료 후 대기 |
| `insurance.premium.confirmation-initial-delay-ms` | 10000 | 기존 거래 확인 최초 실행 대기 |
| `insurance.premium.confirmation-delay-ms` | 30000 | 기존 거래 확인 배치 완료 후 대기 |
| `insurance.premium.batch-size` | 20 | 각 배치의 최대 후보 개수 |
| `insurance.premium.payment-lease-seconds` | 60 | 처리 선점 유효 시간 |
| `insurance.premium.start-retry-seconds` | 300 | 출금 준비 실패 후 신규 출금 재시도 간격 |
| `insurance.premium.confirmation-retry-seconds` | 30 | 기존 거래 결과 재확인 간격 |

두 배치는 각각 전용 단일 스레드에서 실행한다. 후보는 처리 가능 시각과 ID 순서로 조회하고, 한 후보의 실행 실패가 다른 후보 처리를 중단하지 않도록 한다. 선점 만료 후에는 다른 인스턴스가 기존 요청을 인계할 수 있다.

## 테스트와 확인 범위

Docker를 실행한 뒤 보험 모듈에서 실행한다.

```bash
./gradlew test --tests 'com.wonday.insurance.premium.*'
./gradlew clean test
```

공유 MySQL Testcontainers와 컨텍스트별 테스트 DB를 사용한다. 자동 실행 스케줄러는 테스트 기본 설정에서 비활성화하고, 스케줄러 조건 테스트에서 별도로 등록 여부를 검증한다. `PremiumAutomaticPaymentFlowIntegrationTest`는 실제 후보 조회·선점·재시도·결과 저장을 실행하고 원뱅킹 HTTP 응답만 대체한다.

로컬에서 원뱅킹 직접 납부·동일 요청 재조회와 잔액 유지, 자동출금 설정·조회·해제를 수동 확인했다. 자동출금으로 실제 원뱅킹 잔액과 원장까지 반영되는 서버 간 검증은 별도다. 운영 자동출금 실행을 검증한 것으로 해석하지 않는다.

관련 패키지는 외부 통신 `banking`, 회원·계좌 연결 `banklink`, 청구·납부·자동출금 `premium`이다. V26은 회원 연결, V27은 계좌 연결, V28은 청구와 자동출금 설정을 추가한다.
