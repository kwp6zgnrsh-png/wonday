# 원뱅킹 API

MySQL 8.4와 Flyway를 사용한다. 초기 스키마는
`src/main/resources/db/migration/V1__init_wonbank_schema.sql`이며 9개 테이블을 생성한다.
V2는 HMAC 키 검증값 테이블, V3는 고객 식별번호 컬럼, V4는 1원 인증 테이블과 거래 입금자명을 추가한다.
V5는 고객 역할 `CUSTOMER`·`ADMIN`을 추가한다. V6는 모의 자금 공급 거래 `MOCK_FUNDING`을
추가하고 해당 거래에만 출금 계좌 생략을 허용한다.
V7은 보험사 공용 계좌 유형 `INSURER_OPERATING`, V8은 거래의 수령 동의 `credit_grant_id`와
입금 계좌·서비스 일치 FK, V9는 `SALARY_PAYMENT`·`SALARY_RECEIVE` 동의 목적을 추가한다.
V10은 은행 내부 알림 `bank_notification`과 원장·이벤트 일치 제약을 추가한다.
V11은 보험료 회차별 출금 시도 제어 테이블 `premium_payment_control`을 추가한다.
현재 V11까지 총 13개 테이블을 관리한다(`flyway_schema_history` 제외).
기존 농업·보험 DB나 실제 계좌·거래 데이터는 변경하지 않고 초기 잔액·고객도 삽입하지 않는다.

| 테이블 | 역할 |
| --- | --- |
| `bank_customer` | 개인·법인·시스템 계좌 소유자와 로그인 정보 |
| `bank_account` | 계좌 참조값·소유자·암호화 번호·현재 원화 잔액·버전 |
| `external_member_link` | 은행 고객과 농업·보험 회원 연결 및 철회 이력 |
| `account_access_grant` | 소유 계좌에 대한 서비스별·목적별 동의 |
| `account_verification` | 계좌 확인 요청과 결과·확인 시각 |
| `bank_transaction` | 금융거래·1원 인증·모의 자금 공급 요청과 입금자명 |
| `bank_entry` | 거래별 입출금 원장 |
| `idempotency_request` | 요청 재전송에 대한 처리 상태·응답 |
| `outbox_event` | 거래 결과의 발행·재시도·실행 점유 정보 |
| `bank_crypto_key_registry` | 계좌번호·고객 식별번호 HMAC 키 일치 검증 |
| `one_won_verification` | 인증 대상·입금 거래·번호 검증값·실패 횟수·만료 및 완료 상태 |
| `bank_notification` | 고객별 입출금 알림·원장 및 outbox 참조·읽음 시각 |
| `premium_payment_control` | 보험료 회차별 허용 출금 시도 번호·동의와 정리·출금의 직렬화 |

## 로컬 MySQL 연결

Docker MySQL의 기본 접속 주소는 `127.0.0.1:3306`이고 DB 이름은 `wonbank_db`다.
현재 저장소의 Docker 초기화 SQL은 농업·보험 DB만 만든다. 기존 MySQL 볼륨을 지우지 말고,
원뱅킹 DB가 없다면 관리자가 다음 SQL을 별도로 실행한다. 이 SQL은 V1에 포함되지 않는다.

```sql
CREATE DATABASE IF NOT EXISTS wonbank_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
GRANT ALL PRIVILEGES ON wonbank_db.* TO 'wonday'@'%';
```

환경변수 또는 `wonbank-api` 기준 `../.env`, `./.env`에서 설정을 읽는다. 비밀번호는 저장소에 기록하지 않는다.

| 환경변수 | 기본값 | 용도 |
| --- | --- | --- |
| `MYSQL_HOST` | `127.0.0.1` | MySQL 호스트 |
| `MYSQL_PORT` | `3306` | MySQL 포트 |
| `MYSQL_USER` | `wonday` | MySQL 사용자 |
| `MYSQL_PASSWORD` | 없음, 필수 | MySQL 비밀번호 |
| `WONBANK_DB_NAME` | `wonbank_db` | DB 이름 |
| `WONBANK_API_PORT` | `8082` | API 포트 |
| `WONBANK_ACCOUNT_ENCRYPTION_KEY` | 없음, 필수 | 계좌번호 암호화용 32바이트 키의 Base64 값 |
| `WONBANK_ACCOUNT_HMAC_KEY` | 없음, 필수 | 계좌번호 검색용 별도 32바이트 키의 Base64 값 |
| `WONBANK_IDENTITY_ENCRYPTION_KEY` | 없음, 필수 | 고객 식별번호 암호화용 별도 32바이트 키의 Base64 값 |
| `WONBANK_IDENTITY_HMAC_KEY` | 없음, 필수 | 고객 식별번호 검색용 별도 32바이트 키의 Base64 값 |
| `WONBANK_ONE_WON_CODE_HMAC_KEY` | 없음, 필수 | 1원 인증번호 검증용 별도 32바이트 키의 Base64 값 |
| `WONBANK_ACCOUNT_INITIALIZE_EXISTING_KEY` | `false` | 기존 계좌를 검증한 뒤 HMAC 키 검증값 최초 등록 허용 |
| `WONBANK_ONE_WON_SOURCE_ACCOUNT_REF` | 빈 값 | 보험사 인증 전용 출금 계좌의 `accountRef` UUID |
| `WONBANK_INSURER_OPERATING_ACCOUNT_REF` | 빈 값 | 보험료 수납·보험금 지급에 함께 사용하는 보험사 공용 계좌의 `accountRef` UUID |
| `WONBANK_FARM_SERVICE_TOKEN` | 빈 값 | 농업 서버가 원뱅킹 내부 API를 호출할 때 사용하는 서버 전용 토큰 |
| `WONBANK_INSURANCE_SERVICE_TOKEN` | 빈 값 | 보험 서버가 원뱅킹 내부 API를 호출할 때 사용하는 별도 서버 전용 토큰 |
| `WONBANK_OUTBOX_ENABLED` | `false` | outbox 자동 발행 및 은행 알림 생성 활성화 |
| `WONBANK_OUTBOX_BATCH_SIZE` | `20` | 한 번의 발행 작업에서 처리할 최대 이벤트 수, 1~100 |
| `WONBANK_OUTBOX_LEASE_SECONDS` | `60` | 작업 점유 기한, 1~3600초. 콜백 요청 제한 시간보다 길어야 함 |
| `WONBANK_OUTBOX_RETRY_BASE_SECONDS` | `5` | 재시도 기본 지연, 1초 이상 |
| `WONBANK_OUTBOX_RETRY_MAX_SECONDS` | `300` | 재시도 최대 지연, 기본 지연 이상·86400초 이하 |
| `WONBANK_OUTBOX_FARM_CALLBACK_URL` | 빈 값 | 원뱅킹이 농업 서버에 결과를 전달할 전체 수신 URL |
| `WONBANK_OUTBOX_FARM_CALLBACK_TOKEN` | 빈 값 | 원뱅킹 → 농업 서버 콜백 전용 Bearer 토큰 |
| `WONBANK_OUTBOX_INSURANCE_CALLBACK_URL` | 빈 값 | 원뱅킹이 보험 서버에 결과를 전달할 전체 수신 URL |
| `WONBANK_OUTBOX_INSURANCE_CALLBACK_TOKEN` | 빈 값 | 원뱅킹 → 보험 서버 콜백 전용 Bearer 토큰 |
| `WONBANK_NOTIFICATION_SSE_HEARTBEAT_ENABLED` | `true` | SSE의 주기적 고객 상태 확인·heartbeat 활성화 |

### 기동 필수 키 5개 설정

새 환경에서는 다음 명령을 용도별로 한 번씩, 총 다섯 번 실행하여 서로 다른 키를 생성한다.
기존 환경에서는 이미 사용 중인 키를 유지하고 누락된 용도의 키만 추가한다.

```bash
# WONBANK_ACCOUNT_ENCRYPTION_KEY
openssl rand -base64 32
# WONBANK_ACCOUNT_HMAC_KEY
openssl rand -base64 32
# WONBANK_IDENTITY_ENCRYPTION_KEY
openssl rand -base64 32
# WONBANK_IDENTITY_HMAC_KEY
openssl rand -base64 32
# WONBANK_ONE_WON_CODE_HMAC_KEY
openssl rand -base64 32
```

각 결과를 주석에 적힌 환경변수에 하나씩 넣는다. 저장소 루트의 `.env.example`에서 항목을 참고하여
로컬 `.env`에 설정한다. 예시의 빈 값은 기동 가능한 키가 아니므로 실제 환경에서 채워야 한다.
실제 키는 커밋하거나 농업·보험 서버에 전달하지 않는다.

다섯 키 모두 해당 기능의 사용 여부와 관계없이 애플리케이션 기동에 필수다.
하나라도 누락되거나 Base64 해독 결과가 32바이트가 아니면 기동이 실패한다.
계좌번호의 암호화·HMAC 키 쌍과 식별번호의 암호화·HMAC 키 쌍은 각각 서로 달라야 한다.
1원 인증번호 키도 별도로 생성한다. 임시 기본 키나 기동 시 자동 생성한 키로 대체하지 않는다.

같은 DB를 사용하는 모든 인스턴스는 다섯 키 각각의 값을 동일하게 설정해야 한다.
재시작·재배포 때도 유지한다. 계좌번호·식별번호의 HMAC 키 검증값이 등록된 DB에 다른 HMAC 키를
설정하면 각 가드가 기동을 차단한다. 이 가드들은 암호화 키나 1원 인증번호 키의 일치까지 검사하지 않는다.
1원 인증번호 키를 임의로 바꾸면 진행 중인 인증의 검증값과 일치하지 않으므로 유지해야 한다.

### 서버 토큰과 1원 인증 출금 계좌

농업·보험 서버 토큰은 기동 필수 키와 별도로 설정한다. 두 토큰을 모두 설정할 때는 서로 다른 값을 사용한다.
호출 서버에는 해당 서비스의 토큰만 전달하고, 브라우저에는 노출하지 않는다.
두 값 모두 비어 있으면 서버는 기동하지만 서버 토큰 인증이 필요한 내부 API는 `503`을 반환한다.

1원 인증을 사용하려면 보험사 소유의 `INSURER_VERIFICATION` 계좌를 준비하고,
그 계좌의 `accountRef` UUID를 `WONBANK_ONE_WON_SOURCE_ACCOUNT_REF`에 설정한다.
계좌번호를 넣는 항목이 아니다. 계좌 생성과 모의 자금 충전은 별도 준비 작업이다.

이 값은 비어 있어도 기동할 수 있지만 인증 입금 요청은 `503`을 반환한다.
UUID 형식이 아닌 값을 설정하면 기동이 실패한다. 지정한 출금 계좌가 없거나 사용 불가하거나
잔액이 부족한 경우에도 인증 입금 요청은 `503`으로 거부한다.

### 1원 인증 만료·성공 결과 복구

서버 전용 토큰으로 `POST /api/internal/one-won-verifications/{verificationRef}/resolve`를 호출한다. JSON 본문은 다음과 같다.

```json
{"externalMemberId": "42"}
```

호출 서비스와 외부 회원이 일치하는 인증만 처리한다. 고객 → 인증 순서로 잠그고 현재 상태를 다시 읽는다. `PENDING`이 만료 시각에 도달했다면 `EXPIRED`를 커밋하고, 이미 `VERIFIED`라면 저장된 성공 결과를 반환한다. 인증번호 확인·입금·실패 횟수 증가는 수행하지 않는다.

200 응답은 `verificationRef`, `status`, `expiresAt`, `confirmation`을 포함하며 `Cache-Control: no-store`를 적용한다. `confirmation`은 성공 시 기존 확인 응답(`verificationRef`, `status`, `linkId`, `accountRef`, `verifiedAt`)이고 나머지 상태에서는 null이다. 기존 성공의 회원 연결이 철회·변경됐다면 복구를 거절한다. 반복 호출로 추가 입금이나 회원 연결을 생성하지 않는다.

농업은 이 결과를 반영한 뒤 새 인증을 시작한다. 통신이 불명확한 경우 기존 인증을 임의 종료하지 않고 같은 대상의 복구를 재시도한다. 이 API를 먼저 배포한 뒤 농업의 만료 복구 변경을 적용한다. 추가 환경변수·마이그레이션은 없다.

### 보험사 공용 계좌

보험료 수납과 보험금 지급에는 같은 보험사 소유 `INSURER_OPERATING` 계좌를 사용한다.
관리자 계좌 생성 API의 응답에서 받은 `accountRef`를 `WONBANK_INSURER_OPERATING_ACCOUNT_REF`에
설정하고 서버를 재시작한다. 인증 재원 계좌인 `WONBANK_ONE_WON_SOURCE_ACCOUNT_REF`와 구분한다.

빈 값은 기동을 허용하지만 새로운 보험료·보험금 거래는 필요한 계좌 설정이 없으면 `503`을 반환한다.
완료된 거래의 동일 요청은 현재 공용 계좌 설정을 확인하지 않고 기존 성공 응답을 반환한다.
값을 지정할 때는 실제 공용 계좌의 UUID만 넣는다. 설명 문구·따옴표·줄 끝 주석을 값에 붙이지 않는다.
UUID 형식이 잘못되면 기동이 실패하고, 계좌가 없거나 활성 법인 소유의 공용 원화 계좌가 아니면
새로운 보험 거래를 실행할 때 `503`으로 거절한다. 같은 DB를 쓰는 인스턴스는 동일한 공용 계좌를 설정한다.

### 서버 실행

DB와 필수 키 설정이 끝나면 `wonbank-api` 폴더에서 실행한다.

```bash
./gradlew bootRun
```

서버를 시작하면 Flyway가 V1~V11 중 미적용 마이그레이션을 적용한다.
Hibernate는 `ddl-auto: validate`이며 스키마를 생성·갱신하지 않는다.
이미 적용한 마이그레이션은 수정하지 않고 후속 변경은 새 버전으로 추가한다.

다른 터미널에서 다음 요청의 HTTP 200 응답과 CSRF 토큰을 확인할 수 있다.

```bash
curl -i http://127.0.0.1:8082/api/auth/csrf
```

포트를 변경했다면 요청 주소도 변경한다. 로그인과 계좌 개설에는 같은 세션 쿠키와 CSRF 헤더가 필요하다.
로그인 후에는 CSRF 토큰을 다시 발급받는다.

### 기존 계좌 DB의 HMAC 키 최초 등록

계좌가 없는 새 DB에서는 기본 설정(`false`)으로 최초 검증값을 자동 등록한다.
기존 계좌는 있지만 검증값이 없는 DB는 기본 설정에서 기동을 차단한다.
이 가드를 최초 도입할 때는 다음 절차를 따른다.

1. 같은 DB에 계좌를 생성·수정·삭제하는 모든 기존 인스턴스와 작업을 중단한다.
2. 기존 계좌 생성에 사용한 암호화 키와 HMAC 키를 유지한다.
3. 한 인스턴스에만 `WONBANK_ACCOUNT_INITIALIZE_EXISTING_KEY=true`를 설정하고 시작한다.
4. 가드가 모든 기존 계좌를 복호화하고 HMAC을 재계산하여 저장된 값과 비교한다.
   모두 일치할 때만 검증값을 등록한다. 하나라도 실패하면 등록하지 않고 기동을 중단한다.
5. 기동 성공 후 옵션을 `false`로 되돌리고 해당 인스턴스를 재시작한다.
6. 같은 키 설정을 사용하는 나머지 인스턴스를 시작한다.

이 옵션은 기존 키의 최초 등록용이며 키 교체 기능이 아니다. 이미 등록된 검증값과 키가
다르면 `true`여도 기동을 차단한다. 검증값을 임의로 INSERT·UPDATE하거나 삭제하여 차단을 우회하지 않는다.
현재 무중단 키 교체는 지원하지 않는다. HMAC 키 교체에는 모든 발급 인스턴스의 쓰기 중단,
기존 검색값 전환, 검증값과 인스턴스 설정 변경을 함께 수행하는 별도의 절차가 필요하다.

### 운영 환경 설정

운영서버에도 위의 필수 키 다섯 개를 서비스의 환경변수 또는 서비스가 읽는 환경 파일로 주입한다.
로컬 `.env`는 배포 시 자동 전달되지 않는다. `application.yaml`의 파일 경로는 프로세스 작업 디렉토리
기준이므로, 실제 서비스의 작업 디렉토리와 환경 파일 로딩 설정을 확인한다.
원뱅킹의 HMAC 키 최초 등록 옵션은 평소 `false`로 유지한다.
내부 연동에는 서비스별 서버 토큰을, 1원 입금에는 인증 전용 출금 계좌 설정과 재원도 준비한다.

## 관리자 계좌·재원 준비

### 최초 관리자 설정

일반 회원가입 API로 관리자용 개인 계정을 생성한다. 신규 계정의 역할은 `CUSTOMER`이며,
최초 관리자는 DB 관리자가 아래 SQL로 지정한다. 로그인 ID는 실제 가입한 계정으로 변경한다.

```sql
UPDATE bank_customer
SET customer_role = 'ADMIN',
    updated_at = UTC_TIMESTAMP(6)
WHERE login_id = 'admin01'
  AND customer_type = 'INDIVIDUAL'
  AND status = 'ACTIVE'
  AND customer_role = 'CUSTOMER';

SELECT login_id, customer_role, status
FROM bank_customer
WHERE login_id = 'admin01';
```

관리자 역할은 로그인 시 세션에 반영된다. 권한 변경 전에 로그인했다면 로그아웃 후 다시 로그인한다.
이후 `GET /api/auth/csrf`로 새 토큰을 발급받고, 응답의 `headerName`과 `token`을 사용한다.
로그인·토큰 발급·관리자 API 호출은 같은 호스트와 세션 쿠키를 유지해야 한다.
회원가입과 로그인에도 앞서 발급받은 CSRF 토큰이 필요하다.

### 보험사 인증 계좌 생성

관리자 로그인 세션과 유효한 CSRF 토큰으로 호출한다.

```http
POST /api/admin/insurers/verification-accounts
Content-Type: application/json
X-CSRF-TOKEN: 발급받은 토큰
```

```json
{
  "loginId": "insurer01",
  "password": "ReplaceWithYourPassword!",
  "name": "원데이 보험",
  "phone": "0212345678"
}
```

비밀번호 예시는 실제 사용할 값으로 변경한다. 요청의 로그인 ID와 비밀번호는 새로 생성할
보험사 법인 고객의 정보다. API를 호출하는 관리자는 로그인 세션으로 식별한다.

최초 계좌 생성은 `201`, 동일 정보로 기존 계좌를 반환하면 `200`이다.
계좌는 `INSURER_VERIFICATION`, `KRW`, 잔액 0원으로 생성된다.
기존 고객과 요청 정보가 다르면 `409`로 거절한다.

응답의 `accountRef`를 환경변수에 설정하고 서버를 재시작한다.

```ini
WONBANK_ONE_WON_SOURCE_ACCOUNT_REF=생성한_계좌의_accountRef
```

### 보험사 공용 계좌 생성

관리자 로그인 세션과 CSRF 토큰으로 기존 보험사 법인 고객 아래에 공용 계좌를 생성한다.
`customerRef`는 앞선 보험사 인증 계좌 생성 응답의 고객 UUID이며 계좌 UUID와 다르다.

```http
POST /api/admin/insurers/operating-accounts
Content-Type: application/json
X-CSRF-TOKEN: 로그인 후 발급받은 토큰
```

```json
{
  "customerRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"
}
```

예시 UUID는 실제 보험사 고객의 값으로 변경한다.
활성 법인 고객만 생성할 수 있으며 최초 생성은 `201`, 기존 공용 계좌 반환은 `200`이다.
초기 잔액은 0원이고 재요청하면 기존 계좌와 잔액을 유지한다.
고객 행을 잠가 동일 고객에 대한 동시 생성 요청을 조정한다.
기존 인증 전용 계좌를 공용 계좌로 바꾸거나 잔액을 옮기지 않는다.

공용 계좌 생성 응답의 `accountRef`를 다음에 설정하고 재시작한다.

```ini
WONBANK_INSURER_OPERATING_ACCOUNT_REF=생성한_공용계좌의_accountRef
```

### 모의 자금 공급

관리자 API로 모의 은행 내부에서 사용할 자금을 공급한다.
다른 계좌에서 출금하는 이체가 아니라 모의 자금 발행이며, 요청의 `accountRef`로 충전 대상을 선택한다.
관리자 로그인 세션과 로그인 후 발급받은 CSRF 토큰이 필요하다.

| 충전 대상 계좌 유형 | 필요한 소유자 유형 | 사용 예시 |
| --- | --- | --- |
| `CUSTOMER` | 활성 개인 고객 | 급여 지급을 위한 고용주 개인 계좌 충전 |
| `INSURER_VERIFICATION` | 활성 법인 고객 | 1원 인증 입금 재원 충전 |
| `INSURER_OPERATING` | 활성 법인 고객 | 보험금 지급 재원 충전 |

대상 계좌도 활성 상태이며 설정된 원뱅킹 은행 코드의 원화 계좌여야 한다.
그 외 계좌 유형은 충전할 수 없다. 개인 계좌 충전에 별도의 고용주 역할이나 근로배정 검증을 요구하지 않으며,
관리자가 충전 대상을 지정한다.

```http
POST /api/admin/simulation-fundings
Content-Type: application/json
X-CSRF-TOKEN: 발급받은 토큰
```

```json
{
  "fundingRef": "11111111-2222-4333-8444-555555555555",
  "accountRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
  "amount": 10000
}
```

- `accountRef`는 실제 충전 대상 계좌의 UUID이며 필수다. 계좌번호를 넣지 않는다.
- `WONBANK_ONE_WON_SOURCE_ACCOUNT_REF`는 1원 인증의 출금 계좌 설정이며 충전 대상을 결정하지 않는다.
  이 설정이 비어 있어도 모의 자금 공급은 가능하다.
- `amount`는 양수인 원화 JSON 정수다. 소수·지수 표기·문자열·null과 `long` 범위 초과는 거절한다.
- `fundingRef`는 공급 한 건을 식별하는 UUID이자 멱등성 요청 키다.
- 같은 건을 재시도할 때는 같은 `fundingRef`·`accountRef`·금액을 사용한다.
  새로운 추가 충전에는 새로운 `fundingRef`를 사용한다.
- 별도의 `Idempotency-Key` 헤더는 사용하지 않는다.
- 최초 성공과 저장된 성공 응답 재조회는 모두 `200`이다.
- 같은 공급 참조값에 금액이나 대상 계좌가 달라지면 `409`로 거절한다.
- 저장된 성공 응답을 재조회할 때도 현재 DB의 관리자 권한과 활성 상태를 확인한다.

성공하면 계좌 잔액, 거래, 입금 원장, 멱등성 응답을 한 트랜잭션으로 저장한다.
새 거래는 대상 계좌의 소유 고객을 먼저 잠근 뒤 계좌를 잠그고, 소유권·유형·상태·은행 코드·통화를 검증한다.
처리 중 예외가 발생하면 함께 롤백한다. 완료 시각은 `+09:00`으로 반환한다.
재시도 결과의 `transactionRef`가 동일하고 잔액이 추가되지 않는지 확인할 수 있다.

코드에서는 `SimulationFunding`이라는 이름을 사용하지만 저장 데이터 호환성을 위해
거래 유형, 멱등성 작업명과 요청 지문의 v1 식별 문자열은 기존 `MOCK_FUNDING`·`mock-funding` 값을 유지한다.
지문의 필드 순서와 인코딩도 유지하므로 기존 공급 건은 당시 계좌의 `accountRef`를 포함하면 재조회할 수 있다.
기존 요청 본문에 `accountRef`가 없으면 이제 `400`으로 거절되므로 호출 시 해당 필드를 추가해야 한다.
HTTP 경로는 `/api/admin/simulation-fundings`이며 보안 설정과 CSRF 처리 경로도 이 값과 일치해야 한다.

| 요청 상태 | HTTP 상태 |
| --- | --- |
| 비로그인 | `401` |
| 관리자 권한 없음 | `403` |
| 로그인 상태에서 CSRF 누락·불일치 | `403` |
| 잘못된 요청 | `400` |
| 정상 처리·동일 요청 재조회 | `200` |
| 공급 내용 충돌·잔액 한도 초과 | `409` |
| 대상 계좌 미존재·유형 또는 소유자 불일치·비활성·은행 코드 또는 통화 미지원 | `503` |

## 개인 계좌 간 이체

`POST /api/transfers`는 로그인한 고객이 본인 계좌에서 다른 원뱅킹 개인 계좌로 송금하는 API다.
같은 고객의 서로 다른 계좌 사이에서도 이체할 수 있다. 현재는 원뱅킹 DB에 있는 계좌와
설정된 은행 코드(`020`)만 지원하며, 현실의 외부 은행 계좌로 송금하지 않는다.

### 인증과 요청

1. `GET /api/auth/csrf`로 로그인용 CSRF 토큰과 세션 쿠키를 발급받는다.
2. 같은 세션과 토큰으로 `POST /api/auth/login`을 호출한다.
3. 로그인 후 `GET /api/auth/csrf`로 새 CSRF 토큰을 발급받는다.
4. 로그인 세션 쿠키와 새 토큰을 유지하고 이체를 요청한다.

이미 로그인한 상태라면 3~4번만 수행한다. 모든 요청에서 호스트를 동일하게 유지한다.
아래 UUID와 계좌번호는 형식 예시이며, 실제 본인 출금 계좌의 참조값과 입금 계좌번호로 변경한다.

```http
POST /api/transfers
Content-Type: application/json
X-CSRF-TOKEN: 로그인 후 발급받은 토큰
```

```json
{
  "transferRef": "33333333-4444-4555-8666-777777777777",
  "sourceAccountRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
  "destinationBankCode": "020",
  "destinationAccountNumber": "1002-123-456789",
  "amount": 1000
}
```

| 필드 | 규칙 |
| --- | --- |
| `transferRef` | 이체 한 건을 식별하는 UUID. 재시도할 때 유지하고 새 이체에는 새 UUID 사용 |
| `sourceAccountRef` | 로그인한 고객 소유 출금 계좌의 UUID |
| `destinationBankCode` | 숫자 3자리. 현재 설정된 원뱅킹 은행 코드만 지원 |
| `destinationAccountNumber` | 숫자 13자리 또는 `AAAA-BBB-CCCCCC` 형식. 내부에서는 하이픈 제거 |
| `amount` | 양수인 JSON 정수, `long` 범위 이내. 소수·지수 표기·문자열·null은 거절 |

출금·입금 계좌는 모두 활성 상태의 개인용 `CUSTOMER` 원화 계좌여야 한다.
송금인과 수취인은 활성 개인 고객이어야 하며, 같은 계좌로의 송금은 거절한다.
보험사 인증 재원 계좌 등 법인·시스템 용도의 계좌는 이 API로 이체하지 않는다.
입금자명은 클라이언트에서 받지 않고 송금인의 이름으로 기록한다.

성공 응답에는 `transferRef`, `transactionRef`, `sourceAccountRef`, `destinationBankCode`,
`destinationLastFour`, `amount`, `currency`, `completedAt`을 반환한다.
입금 계좌번호 전체는 반환하지 않으며 완료 시각은 `+09:00`이다. 응답에 `Cache-Control: no-store`를 적용한다.

### 멱등성과 잔액 반영

`transferRef`를 멱등성 요청 키로 사용하므로 별도의 `Idempotency-Key` 헤더는 필요 없다.
멱등성 작업명은 `ACCOUNT_TRANSFER`, 거래 유형은 `TRANSFER`다.
요청 지문에 고객 ID, 이체 참조값, 출금 계좌, 입금 은행·계좌 HMAC, 금액과 통화를 포함한다.

- 같은 고객이 같은 참조값과 내용으로 재요청하면 저장된 성공 응답을 반환하고 추가 출금하지 않는다.
- 같은 참조값으로 고객·금액·계좌 등 내용이 달라지면 `409`로 거절한다.
- 성공 응답 재조회 전에도 현재 고객의 존재·상태·유형을 확인한다.
- 실패하여 트랜잭션이 롤백된 요청은 완료된 멱등성 기록을 남기지 않는다.
- 출금·입금 계좌를 ID 오름차순으로 잠근 뒤 출금 소유권, 계좌 상태와 잔액 한도를 검사한다.
- 두 계좌 잔액, 성공 거래, 출금·입금 원장 두 건, 멱등성 응답과 outbox 이벤트를 하나의 트랜잭션으로 저장한다.
- 원장·응답·outbox 저장 중 실패하면 잔액 변경도 함께 롤백한다.

| 요청 상태 | HTTP 상태 |
| --- | --- |
| 정상 이체·동일 요청 성공 응답 재조회 | `200` |
| 잘못된 입력·소수 금액·타행 코드 | `400` |
| 비로그인·고객 삭제 | `401` |
| 로그인 상태에서 CSRF 누락·불일치 또는 송금 고객 상태·유형 제한 | `403` |
| 본인 출금 계좌 없음 또는 타인 소유 | `404` |
| 수취 계좌 없음·이체 불가 상태·잔액 부족·입금 한도 초과·같은 계좌 | `409` (`TRANSFER_REJECTED`) |
| 같은 이체 참조값에 다른 고객·계좌·금액 사용 | `409` (`TRANSFER_CONFLICT`) |
| 지원하지 않는 Content-Type | `415` |

수취 계좌의 등록 여부·계좌 또는 수취인 상태와 출금 잔액 부족을 오류 응답으로 구분할 수 없도록,
해당 이체 거절은 다음 코드와 메시지로 통일한다. 출금 잔액이 0원인 요청에도 같은 규칙을 적용한다.

```json
{
  "code": "TRANSFER_REJECTED",
  "message": "이체를 처리할 수 없습니다. 계좌 정보와 출금 가능 잔액을 확인해 주세요."
}
```

두 계좌의 ID 오름차순 잠금과 잠금 후 잔액 검증은 유지한다.
이 규칙은 HTTP 상태 코드와 응답 본문을 통한 수취 계좌 정보 노출을 줄이기 위한 것으로,
응답 시간 차이를 제거한다는 의미는 아니다.

일반 이체는 기존 `TRANSFER` 거래 구조를 사용한다. 은행 알림에는 V10 마이그레이션을 적용하고,
자동 알림 생성에는 아래 outbox 발행 설정을 활성화한다.
서버용 보험료 수납·보험금 지급·급여 지급 API는 다음 절을 참고한다.

### 개인 이체 결과 조회

`GET /api/transfers/{transferRef}`는 최초 이체 요청에 사용한 `transferRef`로 결과를 조회한다.
`transactionRef`를 넣는 경로가 아니다. 원뱅킹 로그인 세션과 `Accept: application/json`을 사용하며 GET에는 CSRF가 필요 없다.

응답 필드는 `transferRef`, `transactionRef`, `sourceAccountRef`, `destinationBankCode`,
`destinationLastFour`, `amount`, `currency`, `status`, `failureCode`, `requestedAt`, `completedAt`이다.
시각은 `+09:00`이며 `failureCode`·`completedAt`은 상태에 따라 null이다. 응답은 `Cache-Control: no-store`다.

- 현재 활성 개인 고객이 본인 출금 계좌의 거래만 조회한다. 수취인이나 다른 고객의 조회는 `404 TRANSFER_NOT_FOUND`다.
- 현재 출금 계좌가 정지·폐쇄되어도 고객의 접근 자격이 유지되면 과거 결과를 조회할 수 있다.
- 잘못된 UUID는 `400`, 비로그인은 `401`, 고객 상태·유형 제한은 `403`, 미지원 Accept는 `406`이다.
- GET은 잔액·거래·원장·멱등성 기록·outbox를 추가하거나 변경하지 않는다.
- 응답이 끊겼다면 같은 참조값으로 조회한다. `404`만으로 실패를 확정하지 않고 다시 조회하거나
  원래 POST를 같은 `transferRef`와 같은 본문으로 재전송한다. 새 참조값으로 다시 송금하지 않는다.

현재 이체는 성공 기록을 커밋하고 처리 실패는 롤백한다. 조회 DTO의 상태 필드가 있다고 해서
모든 실패 요청이 `FAILED` 거래로 저장되거나 중간 상태가 별도로 커밋되는 것은 아니다.

## 농업·보험 서버용 금융거래 API

내부 API는 서비스별 Bearer 토큰을 사용하며 로그인 세션·CSRF 토큰을 사용하지 않는다.
호출 서버의 토큰을 브라우저에 전달하지 않는다.

| API | 호출 서버 | 자금 이동 | 동의 목적 | 중복 방지 단위 |
| --- | --- | --- | --- | --- |
| `POST /api/internal/premium-payments` | 보험 | 사용자 → 보험사 공용 계좌 | `PREMIUM_PAYMENT` | 계약 ID + 납부 회차 |
| `POST /api/internal/claim-payouts` | 보험 | 보험사 공용 계좌 → 사용자 | `PAYOUT_RECEIVE` | `insurance_payout.id` |
| `POST /api/internal/salary-payments` | 농업 | 고용주 → 근로자 | 출금 `SALARY_PAYMENT`·입금 `SALARY_RECEIVE` | `work_assignment.id` 1건당 1회 |

농업 토큰으로 보험 금융거래를, 보험 토큰으로 급여 지급을 호출하면 `403`이다.
서버 토큰 누락·불일치는 `401`이며, 두 서비스 토큰이 모두 미설정이면 기존 내부 인증 필터가 `503`을 반환한다.

### 사용자 계좌 동의

사용자는 원뱅킹 로그인 세션과 CSRF 토큰으로 `POST /api/account-grants`를 호출한다.
`linkId`는 원뱅킹 회원 연결 ID, `accountRef`는 본인 계좌 UUID다.
동의 생성 응답의 `grantRef`를 호출 서버가 금융거래 요청에 사용한다.

```json
{
  "linkId": 1,
  "accountRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
  "scope": "PREMIUM_PAYMENT",
  "consentVersion": "v1",
  "expiresAt": null
}
```

| 회원 연결 서비스 | 생성 가능한 동의 목적 |
| --- | --- |
| `FARM` | `ACCOUNT_VERIFY`, `SALARY_PAYMENT`, `SALARY_RECEIVE` |
| `INSURANCE` | `ACCOUNT_VERIFY`, `PREMIUM_PAYMENT`, `PAYOUT_RECEIVE` |

금융 목적 동의는 활성 개인 고객의 활성 개인용 원화 계좌에 생성한다.
목적별로 별도 동의가 필요하며 `ACCOUNT_VERIFY`를 출금·수령 동의로 대신 사용할 수 없다.
같은 연결·계좌·목적의 미철회 동의가 있으면 먼저 철회해야 재생성할 수 있다.
조회는 `GET /api/account-grants`, 철회는 CSRF 토큰을 포함한 `DELETE /api/account-grants/{grantRef}`다.

### 보험료 수납

```http
POST /api/internal/premium-payments
Authorization: Bearer 보험서버_전용토큰
Content-Type: application/json
```

```json
{
  "contractId": 123,
  "installmentNumber": 1,
  "externalMemberId": "42",
  "grantRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
  "amount": 10000,
  "attemptNumber": 1
}
```

`externalMemberId`는 보험 서버 회원 ID를 문자열로 전달한다. `grantRef`는 해당 회원의
`INSURANCE` 연결·출금 계좌에 발급된 `PREMIUM_PAYMENT` 동의다.
보험 서버는 청구 대상·회차·최종 금액을 확정하며 원뱅킹이 보험 DB를 직접 조회하지 않는다.
요청 키와 거래 업무 참조값은 `premium:{contractId}:{installmentNumber}`다. `attemptNumber`는 허용된 출금 시도 번호이며 생략하면 기존 요청과 호환되는 1번이다. 명시적인 null·소수·문자열·범위 초과는 거절한다. 같은 회차에서 시도 번호를 바꿔도 별도 성공 거래를 추가할 수 없다.

응답 필드는 `contractId`, `installmentNumber`, `transactionRef`, `sourceAccountRef`,
`insurerAccountRef`, `amount`, `currency`, `completedAt`이다.

### 보험료 이전 출금 시도 정리

```http
POST /api/internal/premium-payments/resolve
Authorization: Bearer 보험서버_전용토큰
Content-Type: application/json
Accept: application/json
```

본문은 위 보험료 수납 요청과 동일하며 **정리할 이전 시도 번호·회원·동의·금액**을 보낸다. 새 동의를 전달하는 API가 아니다. 보험 서버 토큰만 허용하며 세션·CSRF는 사용하지 않는다. 응답은 JSON이고 `Cache-Control: no-store`를 적용한다.

| 결과 | HTTP | 응답 |
|---|---|---|
| 기존 성공 거래 확인 | 200 | `status=PAID`, `payment`에 기존 수납 성공 결과, `nextAttemptNumber=null` |
| 거래 없음·이전 시도 차단 완료 | 200 | `status=RETRY_ALLOWED`, `nextAttemptNumber`에 바로 다음 번호, `payment=null` |
| 기존 거래 미확정·요청 충돌·미허용 시도 | 409 | `PREMIUM_PAYMENT_CONFLICT` |
| 서버 인증 실패·다른 서비스 | 401 / 403 | 기존 내부 API 인증 오류 |

실제 출금과 정리는 같은 `premium_payment_control` 행을 먼저 잠근다. 출금이 먼저 잠갔다면 정리는 커밋·롤백을 기다려 결과를 확인한다. 정리가 먼저라면 커밋 후 이전 번호의 늦은 출금 요청은 거절한다. 기존 거래가 `REQUESTED`·`PROCESSING`·`FAILED`이면 다음 시도를 허용하지 않는다.

성공 결과 회수는 당시 동의·연결의 현재 철회 여부를 요구하지 않지만 기존 거래의 회원·금액·출금 계좌 관계는 검증한다. 현재 보험사 공용 계좌 설정으로 과거 거래의 입금 계좌를 덮어쓰지 않는다.

정리 자체는 자금을 이동하지 않는다. 반복 정리는 같은 다음 번호를 반환하며, 그 번호에 연결한 새 동의를 지우지 않는다. 두 단계 이상 진행한 오래된 미납 시도의 정리는 충돌로 거절하고, 기존 성공 거래가 있으면 그 결과를 반환한다. 정리 응답을 받지 못했다고 보험 서버가 임의로 번호를 증가시켜서는 안 된다.

원뱅킹의 다음 시도 허용을 보험 서버에 저장하고 새 동의를 확인한 후 새 번호로 납부한다. [보험 서버의 재납부·만기 정책 및 배포 순서](../insurance-api/docs/premium-payments.md)를 참고한다. 정리 기능을 사용할 때는 모든 원뱅킹 인스턴스가 제어 행 검사를 수행하는 버전이어야 한다.

### 보험금 지급

```http
POST /api/internal/claim-payouts
Authorization: Bearer 보험서버_전용토큰
Content-Type: application/json
```

```json
{
  "payoutId": 456,
  "externalMemberId": "42",
  "grantRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
  "amount": 100000
}
```

`payoutId`는 보험 DB의 `insurance_payout.id`다. 보험 서버가 승인 여부·수령 회원·지급 금액을
확정한 뒤 호출한다. `grantRef`는 해당 회원의 `PAYOUT_RECEIVE` 동의여야 한다.
요청 키와 거래 업무 참조값은 `claim-payout:{payoutId}`다.

응답 필드는 `payoutId`, `transactionRef`, `insurerAccountRef`, `destinationAccountRef`,
`amount`, `currency`, `completedAt`이다.

### 급여 지급

```http
POST /api/internal/salary-payments
Authorization: Bearer 농업서버_전용토큰
Content-Type: application/json
```

```json
{
  "workAssignmentId": 789,
  "employerExternalMemberId": "101",
  "workerExternalMemberId": "42",
  "employerGrantRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
  "workerGrantRef": "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff",
  "amount": 120000
}
```

`workAssignmentId`는 농업 DB의 `work_assignment.id`이며 배정 1건당 1회 지급한다.
분할·추가 지급은 현재 지원하지 않는다. 농업 서버가 근로배정의 고용주·근로자 관계,
지급 대상 여부와 최종 금액을 검증한 뒤 요청한다. 원뱅킹은 농업 DB를 직접 조회하지 않는다.

두 회원 ID는 농업 서버의 ID를 문자열로 전달한다. 두 회원은 서로 다른 원뱅킹 고객이어야 한다.
`employerGrantRef`는 고용주의 `SALARY_PAYMENT`, `workerGrantRef`는 근로자의
`SALARY_RECEIVE` 동의다. 두 동의 모두 해당 회원의 활성 `FARM` 연결에 속해야 한다.
출금·입금 계좌는 동의로 결정하며 요청에서 임의의 계좌번호를 지정하지 않는다.
요청 키와 거래 업무 참조값은 `salary:{workAssignmentId}`다.

응답 필드는 `workAssignmentId`, `transactionRef`, `employerAccountRef`, `workerAccountRef`,
`amount`, `currency`, `completedAt`이다.

### 서버 금융거래 공통 규칙

예시의 UUID·회원 ID·업무 ID는 실제 값으로 변경한다.
업무 ID·납부 회차·금액은 양수인 JSON 정수이며 소수·지수 표기·문자열·null과 `long` 범위 초과는 거절한다.
외부 회원 ID는 공백 없는 ASCII 문자열 1~100자다. UUID는 표준 소문자 형식으로 정규화한다.

- 별도의 `Idempotency-Key` 헤더는 필요 없다. 위 업무 참조값이 멱등성 요청 키다.
- 최초 성공과 같은 내용의 성공 응답 재조회는 모두 `200`이며 추가 출금하지 않는다.
- 완료된 같은 업무의 회원·동의·금액·보험료 시도 번호가 달라지면 `409`다. 미성공 보험료는 정리 API의 이전 시도 차단과 다음 번호 허용을 거쳐 새 동의로 재요청할 수 있다.
- 보험료 신규 지문은 시도 번호를 포함한 v3다. 과거 v1·v2 완료 기록은 시도 번호 1번에서만 호환한다. 보험금 지급은 기존 v2를 유지한다. 현재 지문에는 공용 계좌 설정을 포함하지 않는다.
- 완료된 보험 거래는 공용 계좌 설정을 변경하거나 제거한 뒤에도 동일 요청으로 기존 성공 응답을 반환한다.
- 기존 v1 기록은 저장된 성공 응답의 당시 공용 계좌 참조값을 이용해 요청 지문을 검증한다.
- 재조회는 기존 거래·잔액·원장·멱등성 기록을 변경하지 않는다.
- 새로운 보험 거래는 현재 공용 계좌 설정을 확인하며 설정이 없으면 `503`을 반환한다.
- 통신 타임아웃 시 새 업무 ID를 만들지 않고 같은 ID와 동일한 본문으로 재요청한다.
- 성공 후 동의가 철회되더라도 동일 요청은 과거 결과만 반환한다. 새 업무는 현재 연결·동의를 검증한다.
- 처리 예외로 롤백된 건은 잔액·거래·원장·멱등성 기록을 함께 취소한다.
- 보험료는 멱등성 요청 → 회차별 출금 제어 → 사용자 고객 → 연결 → 계좌 ID 오름차순 → 동의 순으로 잠근다. 정리는 제어 행 잠금 안에서 거래 조회와 이전 시도 차단을 수행한다.
- 보험금 지급은 사용자 고객 → 연결 → 계좌 ID 오름차순 → 동의 순으로 잠근다.
- 급여는 고객 → 연결 → 계좌 → 동의 순으로 각 종류의 두 행을 ID 오름차순으로 잠근다.
- 동의의 고객·연결·계좌·서비스·목적·버전·철회·만료를 검사하며 출금 직전 만료도 재확인한다.
- 금액은 원화이고 입출금 원장 두 건의 합계는 0이다. 완료 시각은 `+09:00`이며 응답은 `no-store`다.

거래의 `debit_grant_id`는 출금 동의, `credit_grant_id`는 수령 동의다.
보험료는 출금 동의만, 보험금은 수령 동의만, 급여는 둘 다 기록한다.
각 FK는 동의의 계좌·서비스가 실제 출금 또는 입금 계좌·호출 서비스와 일치하도록 제한한다.

| HTTP 상태 | 의미 |
| --- | --- |
| `200` | 정상 처리·기존 성공 결과 반환 |
| `400` | 요청 형식·필수 값·정수 입력 오류 |
| `401` | 서버 토큰 누락·오류 |
| `403` | 호출 서버 제한·회원 연결 또는 동의 검증 실패 |
| `409` | 동일 업무 내용 충돌·잔액 부족·입금 한도·이체 불가 계좌 |
| `415` | 미지원 Content-Type |
| `503` | 서버 인증 설정·보험사 공용 계좌 등 필수 자원 사용 불가 |
| `500` | 처리 중 서버 오류 |

업무 예외의 JSON은 `code`, `message`를 반환한다. 보안 필터와 MVC 매핑 단계의 오류는
응답 형식이 다를 수 있으므로 HTTP 상태를 함께 확인한다.
오류 코드는 보험료 `PREMIUM_PAYMENT_*`, 보험금 `CLAIM_PAYOUT_*`, 급여 `SALARY_PAYMENT_*`를 사용한다.
다른 서비스 토큰의 접근은 보안 필터에서 `SERVICE_ACCESS_DENIED`로 차단한다.

금융거래 결과는 아래 GET API로 조회하거나 동일 POST를 재시도하여 확인한다.
성공 거래는 같은 트랜잭션에서 outbox 이벤트를 저장한다. 자동 전달을 활성화하면 해당 서비스에 콜백을 보낸다.
초기 잔액은 0원이며 보험금·급여에는 충분한 출금 잔액이 필요하다.
관리자는 모의 자금 공급 API로 보험사 공용 계좌와 고용주 개인 계좌를 지정해 지급 재원을 충전할 수 있다.

### 금융거래 결과 조회

농업·보험 서버가 지급 요청의 응답을 받지 못한 경우 원래 업무 ID로 커밋된 거래 결과를 조회한다.
지급 API와 동일한 서버 전용 Bearer 토큰을 사용하며 세션·CSRF·`Idempotency-Key` 헤더는 필요 없다.

| API | 호출 서버 | 조회 업무 참조값 |
| --- | --- | --- |
| `GET /api/internal/transactions/premium-payments?contractId=123&installmentNumber=1` | 보험 | `premium:123:1` |
| `GET /api/internal/transactions/claim-payouts/{payoutId}` | 보험 | `claim-payout:{payoutId}` |
| `GET /api/internal/transactions/salary-payments/{workAssignmentId}` | 농업 | `salary:{workAssignmentId}` |

업무 ID와 납부 회차는 ASCII 숫자 `0`~`9`로만 구성된 1~19자리 문자열로 입력하며,
변환 결과는 양수인 `long` 범위여야 한다. 원본 문자열을 검증한 뒤 10진수로 변환한다.
앞뒤·내부 공백, `+`·`-` 부호와 `0x` 등 16진수 표기는 `400`으로 거절한다.
예를 들어 `contractId=12%203`을 123으로, `contractId=0x7B`를 123으로 바꾸어 조회하지 않는다.
호출 서비스·거래 유형·업무 참조값을 함께 조건으로 조회하며 다른 서버의 거래 종류는 조회할 수 없다.

```http
GET /api/internal/transactions/premium-payments?contractId=123&installmentNumber=1
Authorization: Bearer 보험서버_전용토큰
Accept: application/json
```

`Accept`는 `application/json`을 허용해야 한다. `*/*` 또는 JSON을 허용하는 복수 미디어 타입도 사용할 수 있다.
유효한 서버 토큰으로 `Accept: application/xml`처럼 지원하지 않는 응답 형식만 요청하면
본문 없는 `406`과 `Cache-Control: no-store`를 반환한다.
조회 경로의 형식 불일치는 MVC 예외 처리기에서 직접 마무리하여 `/error`로 재디스패치하지 않는다.
서버 인증·권한 검사는 이보다 먼저 수행하므로 같은 XML 요청도 토큰 누락·오류이면 `401`,
다른 서버의 거래 종류에 접근하면 `403`이다.

성공 응답 예시:

```json
{
  "transactionRef": "33333333-4444-4555-8666-777777777777",
  "transactionType": "PREMIUM",
  "businessReference": "premium:123:1",
  "sourceAccountRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
  "destinationAccountRef": "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff",
  "amount": 10000,
  "currency": "KRW",
  "status": "SUCCEEDED",
  "failureCode": null,
  "requestedAt": "2026-12-03T09:00:00+09:00",
  "completedAt": "2026-12-03T09:00:01+09:00"
}
```

- `transactionType`은 보험료 `PREMIUM`, 보험금 `CLAIM_PAYOUT`, 급여 `SALARY`다.
- 계좌 참조값은 실제 거래에 저장된 계좌 ID로 조회한다. 현재 보험사 공용 계좌 설정을 사용하지 않는다.
- 과거 거래 조회이므로 현재 회원 연결·동의의 철회 여부로 완료 결과 조회를 차단하지 않는다.
  호출 서버의 토큰 인증과 거래 종류별 접근 권한은 계속 확인한다.
- 조회는 잔액·거래·원장·멱등성 기록을 변경하지 않으며 응답은 `Cache-Control: no-store`다.
- 시각은 `+09:00`으로 반환한다. 완료되지 않은 기록의 `completedAt`은 null이다.
- 상태는 저장된 `REQUESTED`, `PROCESSING`, `SUCCEEDED`, `FAILED` 값을 반환한다.
  현재 지급 구현은 성공 시 커밋하고 처리 예외 시 롤백하므로 모든 실패가 `FAILED` 기록으로 남는 것은 아니다.

| HTTP 상태 | 의미 |
| --- | --- |
| `200` | 조회 가능한 거래 반환. 지급 완료 여부는 본문의 `status`로 판단 |
| `400` | 필수 업무 ID·납부 회차 누락, 잘못된 형식, 0 이하 또는 `long` 범위 초과 |
| `401` | 서버 토큰 누락·오류 |
| `403` | 다른 서버의 거래 종류 또는 등록되지 않은 경로·메서드 접근 |
| `404` | 현재 조회 가능한 거래 없음 (`TRANSACTION_NOT_FOUND`) |
| `406` | 인증·권한을 통과했으나 JSON을 허용하지 않는 응답 형식 요청. 빈 본문·`no-store` 반환 |
| `503` | 농업·보험 서버 토큰이 모두 미설정 |
| `500` | DB 장애 등 조회 처리 오류 |

보험사 공용 계좌 설정이 비어 있어도 이미 저장된 보험 거래 조회는 가능하다.
MVC 입력 오류는 `INVALID_REQUEST`, 조회 처리 오류는 `INTERNAL_SERVER_ERROR`,
다른 서버 토큰의 접근은 보안 필터에서 `SERVICE_ACCESS_DENIED`로 반환한다.

#### 응답 불명 상태 처리

1. 지급 POST의 응답이 끊기면 호출 서버는 결과를 확인 중인 상태로 유지한다.
2. 원래 업무 ID로 GET 조회를 수행한다.
3. `200`이고 `status`가 `SUCCEEDED`이면 업무 참조값·금액·계좌를 원래 요청과 대조한 뒤
   반환된 `transactionRef`와 완료 결과를 호출 서버에 저장한다.
4. `404`는 실패 확정이 아니다. 원래 요청이 아직 커밋되지 않았을 수 있으므로 같은 업무 ID로 다시 조회하거나
   원래 POST 본문을 그대로 재전송한다. 새 업무 ID를 만들어 다시 지급하지 않는다.
5. `REQUESTED`·`PROCESSING` 또는 조회 장애 시에도 완료로 단정하지 않고 결과 확인을 계속한다.
   같은 업무 ID의 POST가 `409`이면 원래 저장한 요청 본문과 재전송 내용이 일치하는지 확인한다.

조회 API는 별도의 멱등성 기록을 만들지 않는다. 실제 재지급 방지는 기존 지급 POST의 멱등성과 거래 유일성 제약이 담당한다.
추가 마이그레이션이나 환경변수는 필요 없다.

## 거래 결과 outbox와 자동 통지

일반 이체 `TRANSFER`, 급여 `SALARY`, 보험료 `PREMIUM`, 보험금 `CLAIM_PAYOUT`,
1원 인증 입금 `ONE_WON_VERIFICATION`, 모의 자금 공급 `MOCK_FUNDING`의 성공 시
잔액·거래·원장·멱등성 응답과 `TRANSACTION_SUCCEEDED` 이벤트를 함께 저장한다.
동일 요청 재조회는 새 거래나 이벤트를 만들지 않는다. 이벤트 저장 실패도 금융거래 전체를 롤백한다.

발행은 금융거래 커밋 후 다음 순서로 처리한다. 네트워크 요청 중에는 DB 트랜잭션을 유지하지 않는다.

1. 짧은 트랜잭션에서 이벤트 한 건을 선점하고 `lock_token`·`locked_until`을 저장한다.
2. 별도 트랜잭션에서 입출금 원장별 고객 알림을 저장하고 커밋한다.
3. 접속 중인 고객에게 보낼 SSE 작업을 등록한다.
4. 농업·보험 거래이면 해당 서버로 HTTP 콜백을 전송한다. 원뱅킹 자체 거래는 외부 전송을 생략한다.
5. 현재 작업 소유권이 유지되면 `PUBLISHED`로 변경한다. 실패하면 다음 시도를 예약한다.

알림·외부 전송 실패는 이미 커밋된 돈의 이동을 취소하지 않는다. 알림은 `(outbox_event_id, entry_id)`로
중복 생성을 막는다. 일반 이체는 원장 두 건에 대응하는 알림을 만들며, 본인 소유 두 계좌 간 이체도
계좌별 알림 두 건을 만든다. 모의 자금 공급은 입금 알림 한 건이다.

### 발행 설정과 재시도

기본 `WONBANK_OUTBOX_ENABLED=false`에서도 성공 이벤트는 저장된다.
자동 발행을 켜기 전에는 은행 알림 생성·SSE 통지·외부 콜백이 자동 실행되지 않는다.
수신 서버 설정과 수신 API를 준비한 뒤 `true`로 설정하고 재시작한다. 기존 미발행 이벤트도 처리 대상이다.

발행 작업은 시작 1초 후부터 배치 종료 후 1초 간격으로 실행하며, 기본 배치 최대 20건을
한 건씩 선점하여 처리한다. 점유 기한은 기본 60초다. 실패 시 기본 5·10·20·40·80·160·300초 순으로
지연하고 이후 최대 300초 간격으로 재시도한다. 현재 최대 재시도 횟수 제한은 없다.

후보는 실제 처리 가능 시각 오름차순으로 선택하며, 시각이 같을 때 ID 오름차순을 적용한다.
`PENDING`·`FAILED`는 `nextAttemptAt`, 기한이 만료된 `PROCESSING`은 `lockedUntil`을 기준으로 한다.
실패 후 재시도 시각이 뒤로 이동하면 먼저 대기하던 다른 이벤트가 처리 기회를 얻는다.
이는 처리 후보의 선택 순서이며, 여러 작업자의 발행 완료 순서까지 보장하지는 않는다.

상태는 `PENDING → PROCESSING → PUBLISHED`이며 실패하면 `FAILED`와 다음 시도 시각을 기록한다.
기한이 만료된 `PROCESSING`도 다시 선점할 수 있다. 이전 작업자는 만료된 토큰으로 완료·재시도를 반영할 수 없다.
이벤트의 `FAILED`는 통지 실패 상태이며 금융거래 실패를 의미하지 않는다.
`PUBLISHED`는 내부 알림 저장과 필요한 서버 콜백의 성공을 뜻하며, 브라우저 수신·사용자의 읽음까지 뜻하지 않는다.

### 농업·보험 서버 콜백 계약

콜백 수신 경로는 각 서버에서 구현하고, 전체 URL을 환경변수에 설정한다.
농업에는 `SALARY`·`ONE_WON_VERIFICATION`, 보험에는 `PREMIUM`·`CLAIM_PAYOUT`·`ONE_WON_VERIFICATION`을 전달한다.
`TRANSFER`·`MOCK_FUNDING`은 원뱅킹 내부 알림으로 처리한다.

보험 서버 수신 경로는 `POST /api/internal/wonbank/transaction-events`다. 로컬 전체 URL은
`http://127.0.0.1:8080/api/internal/wonbank/transaction-events`, 같은 운영 호스트에서는
`http://127.0.0.1:18082/api/internal/wonbank/transaction-events`를 사용한다.
보험 서버와 원뱅킹 양쪽에 같은 `WONBANK_OUTBOX_INSURANCE_CALLBACK_TOKEN`을 설정한다.
보험의 204는 DB 수신함 커밋 완료이며 보험료·보험금 상태 반영 완료를 의미하지 않는다.
보험 수신함 처리 배치가 업무 반영과 이벤트 완료를 함께 커밋한다. 1원 입금 성공 통지는
인증번호 확인 완료와 구분한다. [보험 지급·수신함 운영 설정](../README.md#원뱅킹-거래-결과-http-콜백과-수신함)을 참고한다.

| 방향 | URL 설정 | 인증 토큰 설정 |
| --- | --- | --- |
| 원뱅킹 → 농업 | `WONBANK_OUTBOX_FARM_CALLBACK_URL` | `WONBANK_OUTBOX_FARM_CALLBACK_TOKEN` |
| 원뱅킹 → 보험 | `WONBANK_OUTBOX_INSURANCE_CALLBACK_URL` | `WONBANK_OUTBOX_INSURANCE_CALLBACK_TOKEN` |

이 토큰은 농업·보험 → 원뱅킹 호출에 사용하는 `WONBANK_FARM_SERVICE_TOKEN`·
`WONBANK_INSURANCE_SERVICE_TOKEN`과 별도로 정한다. 해당 수신 서버에만 전달하고 프론트에는 노출하지 않는다.
URL·토큰의 빈 값은 기동을 허용하지만 해당 서비스의 이벤트 전달은 실패하여 재시도한다.
URL은 호스트가 있는 HTTP(S) 주소이며 사용자 정보·쿼리·프래그먼트를 포함하지 않는다.
토큰은 공백·제어문자가 없는 출력 가능한 ASCII 문자열이어야 한다. 잘못된 설정 형식은 기동 시 거절한다.

원뱅킹은 설정한 URL에 다음 헤더와 저장된 JSON 본문을 POST한다.

```http
Authorization: Bearer 수신서버와_합의한_콜백전용토큰
Content-Type: application/json
Accept: application/json
Idempotency-Key: 이벤트의_eventRef
```

본문 예시:

```json
{
  "schemaVersion": 1,
  "eventRef": "11111111-2222-4333-8444-555555555555",
  "eventType": "TRANSACTION_SUCCEEDED",
  "occurredAt": "2026-12-04T09:00:01+09:00",
  "clientService": "INSURANCE",
  "transactionRef": "33333333-4444-4555-8666-777777777777",
  "transactionType": "PREMIUM",
  "businessReference": "premium:123:1",
  "sourceAccountRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
  "destinationAccountRef": "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff",
  "amount": 10000,
  "currency": "KRW",
  "status": "SUCCEEDED",
  "completedAt": "2026-12-04T09:00:01+09:00"
}
```

`sourceAccountRef`는 모의 자금 공급에서만 null이다. 재전달 시 같은 `eventRef`와 저장된 본문을 사용한다.
계좌번호 원문·식별번호·비밀번호·입금자명·1원 인증번호는 포함하지 않는다.

수신 서버는 토큰을 검증하고 `eventRef` 중복 확인과 업무 상태 반영을 같은 트랜잭션으로 커밋한 뒤
`200` 또는 `204`를 반환한다. 이미 처리한 이벤트도 같은 성공 상태로 응답한다.
응답 유실로 재전달될 수 있으므로 요청 횟수만큼 업무를 반복 처리하면 안 된다.
`201`·`202`·`409` 등 다른 상태는 성공 확인으로 취급하지 않는다.
현재 연결 제한 시간은 3초, 요청 제한 시간은 5초이며 리다이렉트는 따라가지 않는다.
요청 제한 시간은 응답 헤더뿐 아니라 본문 수신 완료까지 적용한다. Java 21의
`HttpRequest.timeout()`만으로 본문 수신 시간을 제한하지 않고, `sendAsync()`의 원래 future를
제한 시간 동안 기다린다. 시간 초과 시 `cancel(true)`를 호출하고 `CALLBACK_TIMEOUT`으로
재시도를 예약한다. 대기 중 인터럽트가 발생한 경우에도 요청을 취소하고 인터럽트 상태를 복구한다.
수신 서버가 헤더만 보내고 본문을 끝내지 않아도 발행 워커가 계속 묶여 있지 않도록 한다.
이 수치와 발행 주기는 `application.yaml` 설정값이고 별도 `.env.example` 변수는 제공하지 않는다.

콜백은 GET 결과 조회를 대체하지 않는다. 호출 서버는 POST 응답 불명 시 원래 업무 키로 결과를 조회하고,
콜백과 조회가 같은 `transactionRef`·업무 참조값을 가리키는지 확인하여 한 번만 완료 처리한다.

## 원뱅킹 내부 알림

알림 API는 원뱅킹 로그인 세션을 사용하며 현재 활성 고객의 본인 알림만 제공한다.
모든 조회·읽음 응답에 `Cache-Control: no-store`를 적용한다.

| API | 용도 | CSRF |
| --- | --- | --- |
| `GET /api/notifications?size=20&unreadOnly=false` | 최신 알림부터 목록 조회 | 불필요 |
| `GET /api/notifications/unread-count` | `{"unreadCount": 0}` 형식의 미읽음 수 | 불필요 |
| `POST /api/notifications/{notificationRef}/read` | 본인 알림 읽음 처리, 요청 본문 없음 | 필요 |
| `GET /api/notifications/stream` | 실시간 SSE 구독 | 불필요 |

목록의 `size`는 1~100이며 기본 20이다. 다음 페이지에는 직전 응답의 `nextCursor`를 `cursor`로 넘긴다.
커서는 양의 숫자 ID이며 목록은 알림 ID 내림차순이다. `unreadOnly`는 `true`·`false`를 사용한다.
목록 응답은 `notifications`, `nextCursor`, `hasNext`이고 다음 페이지가 없으면 `nextCursor`는 null이다.

각 알림은 `notificationRef`, `accountRef`, `transactionRef`, `transactionType`, `amountSigned`,
`currency`, `recordedAt`, `createdAt`, `readAt`을 반환한다. 출금 금액은 음수, 입금 금액은 양수이며
시각은 `+09:00`이다. 읽기 전 `readAt`은 null이다. 인증번호·입금자명은 포함하지 않는다.
읽음 처리 응답은 `notificationRef`, `readAt`이며 반복 요청해도 최초 읽음 시각을 유지한다.

비로그인은 `401`, 비활성 고객은 `403`, 잘못된 입력은 `400`이다.
다른 고객의 알림과 없는 알림의 읽음 요청은 동일하게 `404`다.
로그인 상태의 읽음 요청에서 CSRF가 누락되거나 잘못되면 `403`이다.

### SSE 구독과 복구

SSE는 원뱅킹 세션 쿠키와 `Accept: text/event-stream`으로 구독한다.
user-web이 네 앱을 같은 화면에 보여주더라도 은행 세션 인증은 별도로 필요하다.
농업 서버가 은행 알림을 대신 전송하는 구조가 아니다. 프론트 구현은 별도 작업이다.

접속 시 `ready`, 신규 알림 생성 후 `notification` 이벤트를 보낸다.

```text
event: ready
retry: 3000
data: {"connected":true}

id: 알림의_notificationRef
event: notification
data: {"notificationRef":"알림의_notificationRef"}
```

SSE는 알림 도착 신호만 제공한다. 상세와 미읽음 수는 알림 조회 API에서 확인한다.
1원 입금 알림은 입금 사실을 뜻하며 인증번호 확인 완료를 뜻하지 않는다.
인증번호는 기존 본인 거래 내역의 입금자명에서 확인한다.

기본 15초마다 고객의 활성 상태를 확인하고 heartbeat 주석을 보낸다. 로그아웃·세션 종료·
세션 ID 변경 시 해당 세션의 연결을 닫는다. 고객 정지·삭제는 주기 확인에서도 연결을 종료한다.
heartbeat 설정을 끄면 이 주기 확인도 중단되며 SSE 엔드포인트 자체는 유지된다.
연결 제한은 고객당 5개·인스턴스당 1000개이고 초과하면 `429`다. 현재 연결 제한 시간은 60초다.
비로그인은 `401`, 비활성 고객은 `403`, 지원하지 않는 Accept는 `406`이다.

연결이 끊기면 재접속하고 `ready` 수신 후 목록·미읽음 수를 다시 조회해야 한다.
현재 `Last-Event-ID` 기반 누락 이벤트 재생은 구현하지 않았다.
outbox 재시도로 신호가 중복될 수 있으므로 프론트는 `notificationRef`로 중복을 구분한다.
SSE 전송 실패·작업 큐 초과는 금융거래와 외부 콜백을 취소하지 않는다. 저장된 알림은 조회로 복구한다.

응답에 `X-Accel-Buffering: no`를 설정한다. 배포 프록시의 스트리밍 버퍼링·시간 제한도 별도로 확인한다.
현재 SSE 연결 목록은 인스턴스 메모리에만 존재한다. 다른 인스턴스가 선점한 이벤트를 연결 보유 인스턴스에
전파하는 기능은 없으므로, 여러 원뱅킹 인스턴스에서 실시간 전달하려면 공용 메시지 전달 계층을 추가해야 한다.
현재 직접 SSE 전달은 단일 인스턴스 기준으로 사용한다.

## 구현 범위

회원가입·로그인·본인 조회·로그아웃, 개인 계좌 개설·본인 계좌 목록·거래 내역 조회를 제공한다.
신규 가입에는 전화번호와 식별번호가 필수다. 계좌번호와 식별번호는 암호화하고 검색용 HMAC을 저장한다.
계좌는 마지막 4자리도 저장하며 초기 잔액은 0원이다.

보험 회원 정보 대조 연결, 계좌 사용 동의 생성·조회·철회, 서버 토큰 기반 계좌 확인,
1원 인증 입금·번호 확인·성공 후 회원 연결과 요청 중복 처리를 제공한다.
농업의 기존 직접 연결 API는 `403 ONE_WON_VERIFICATION_REQUIRED`로 차단하며,
사용자는 원뱅킹 로그인 후 본인 거래 내역의 입금자명에서 인증번호를 확인한다.
관리자 전용 보험사 인증·공용 계좌 생성과 개인·인증 전용·보험사 공용 계좌의 모의 자금 공급 API를 제공한다.
관리자 역할은 고객 유형과 별도로 관리하며, 관리자 서비스는 현재 DB의 역할과 상태를 확인한다.
로그인한 개인 고객의 원뱅킹 내부 계좌 간 이체와 멱등성 처리를 제공한다.
농업 서버의 급여 지급과 보험 서버의 보험료 수납·보험금 지급 API를 제공한다.
외부 서버의 업무 관계·승인·금액 확정은 해당 서버가 담당하고, 원뱅킹은 연결·동의·계좌·잔액과 중복 실행을 검증한다.
업무 ID 기반 서버용 거래 결과 조회와 개인 이체 결과 조회를 제공한다.
성공 거래 outbox 저장·재시도 발행, 은행 알림 저장·조회·읽음 처리와 SSE 구독을 제공한다.
보험 서버에는 HTTP 콜백 수신함과 보험료·보험금 성공 반영 처리기를 연결한다.
실제 서버 간 콜백 전달 확인, 농업 콜백 수신과 user-web 프론트 연동, 반환 API는 별도 검증·작업 범위다.

## 제약과 서비스 구현 경계

- 금액은 원화 정수 `BIGINT`, 시각은 UTC `DATETIME(6)`이다. 저장은 UTC·마이크로초 단위이며 API 시각은 `+09:00`으로 표시한다.
- 코드·외부 ID·요청 키·업무 참조값은 ASCII 문자열로 대소문자를 구분한다. 은행 코드의 앞자리 0을 보존한다.
- 계좌번호는 암호문·검색용 HMAC·마지막 최대 4자리만 저장한다. 암호화 키·원문 번호·PIN은 이 스키마에 저장하지 않는다.
- 서로 다른 고객의 계좌에 동의를 연결하는 행과 다른 서비스의 동의를 사용하는 참조는 복합 FK로 거절한다.
- 같은 외부 회원의 미철회 연결은 한 건이다. 같은 연결·계좌·목적의 미철회 동의도 한 건이다.
  만료 동의를 새로 발급할 때도 이전 동의를 명시적으로 철회한다. 만료 시각 자체로 행을 자동 변경하지 않는다.
- 거래의 `(client_service, transaction_type, business_reference)`는 유일하다. 새 요청 키로 같은 업무를 중복 지급할 수 없다.
  `business_reference`에는 납부 회차·보험금 지급 건·리워드 지급 권리를 식별하는 안정적인 ID를 사용한다.
- 요청의 `(client_service, operation, request_key)`는 유일하다. 같은 키에 다른 fingerprint가 오면 서비스에서 거절한다.
  완료 응답은 JSON으로 저장하며, 본문 없는 HTTP 응답은 JSON `null` 등 응답 규격을 정해 보관한다.
- `VERIFIED` 계좌 확인에는 계좌·동의·은행 코드가 필요하다. 조회 장애는 `UNAVAILABLE`로 별도 기록한다.
- 닫힌 계좌는 잔액 0·폐쇄 시각이 필요하다. 모든 계좌의 음수 잔액을 금지하며 시작 잔액은 0이다.

DB의 행 단위 제약만으로 다음 규칙이 자동 보장되지는 않는다.
현재 회원 연결·동의·계좌 확인·1원 이체·모의 자금 공급·일반 이체·보험료·보험금·급여 서비스의 검증과 함께,
후속 금융거래 구현에서도 유지해야 한다. 현재 성공 거래는 outbox를 함께 저장하고,
커밋 후 별도 작업에서 은행 알림 생성과 외부 전달을 수행한다. 반환 API는 아직 제공하지 않는다.

1. 은행 로그인·연결 소유권, 계좌 상태, 동의의 목적·만료·철회와 호출 서비스의 출금 권한을 검사한다.
2. 일반 이체에서는 계좌 ID 순서로 잠근 뒤 잔액과 송금 조건을 검사하고,
   출금·입금·버전 증가·원장 두 건·거래 성공·멱등성 응답·outbox 이벤트를 같은 트랜잭션으로 커밋한다.
3. 일반 이체·1원 인증·보험료·보험금·급여의 출금·입금 원장은 거래의 계좌와 금액에 대응하고 합계가 0이어야 한다.
   모의 자금 공급 `MOCK_FUNDING`은 출금 계좌 없이 입금 원장 한 건을 기록하므로,
   전체 계좌 잔액 합계가 공급 금액만큼 증가한다. 모든 유형에서 성공한 거래만 원장에 기록한다.
4. 원장은 수정·삭제하지 않는다. 반환은 `REFUND` 거래의 `reversal_of_transaction_id`로 연결하고 누적 반환 한도를 검사한다.
5. outbox는 재전달될 수 있다. 소비자는 `event_ref`로 중복 처리하고, 발행자는 `lock_token`·`locked_until`로 만료된 실행을 구분한다.
6. 시스템·법인 고객 유형만으로 관리자·출금 권한을 부여하지 않는다.
   모의 자금 공급은 활성 관리자만 요청할 수 있으며,
   요청의 `accountRef`로 대상 계좌를 선택한다. 활성 개인 고객의 개인 계좌와
   활성 법인 고객의 인증 전용·보험사 공용 계좌만 허용하며, 계좌도 활성 상태이고
   설정된 원뱅킹 은행 코드의 원화 계좌여야 한다.
7. 거래 참조·요청 응답·이벤트에는 필요한 식별값만 넣고 비밀번호·계좌 원문·예외 원문을 기록하지 않는다.

## 검증

Docker가 실행 중일 때 이 폴더에서 전체 테스트를 실행한다. CI도 전체 테스트를 유지한다.

```bash
./gradlew clean test
```

Testcontainers가 테스트 JVM당 MySQL 8.4 컨테이너 하나를 기동하고, `TestDatabase`가 클래스별로
서로 다른 DB를 생성한다. 각 DB에서 Flyway를 독립 적용하므로 다른 클래스의 데이터·키 검증값·
스키마 검증이 섞이지 않는다. 컨테이너는 클래스 종료 때 중지하지 않고 테스트 JVM 종료 시 Ryuk이 정리한다.
재실행 간 컨테이너를 계속 보관하는 reuse 옵션은 사용하지 않는다.
포트와 접속 정보는 테스트에서 주입하며 기존 `127.0.0.1:3306` 개발 DB를 사용하지 않는다.
테스트용 키는 테스트가 별도로 생성·주입하며
실제 키를 사용하지 않는다. 테스트 통과만으로 로컬·운영의 필수 환경변수 설정이 확인되지는 않는다.
`src/test/resources/application.properties`는 자동 outbox 발행·SSE heartbeat를 끄고 외부 콜백 설정을
비워 두어 로컬 환경의 실제 수신 서버로 전달하지 않도록 한다. 필요한 통합 테스트는 전용 설정을 주입한다.
공유 MySQL의 연결 수를 제한하기 위해 테스트 연결 풀은 최대 6개·최소 유휴 0개이며 유휴 정리 시간은 10초다.

개발 중에는 다음 명령으로 실행 범위를 나눌 수 있다.

```bash
# Docker 없이 실행하는 단위 테스트
./gradlew unitTest

# MySQL·Spring Boot 통합 테스트만 실행
./gradlew integrationTest

# 변경이 없으면 컴파일·실행 결과를 재사용할 수 있는 전체 테스트
./gradlew test
```

통합 테스트에는 `@Tag("integration")`을 붙인다. Spring Boot·DB를 사용하는 테스트를 새로 추가할 때도
이 태그를 붙여 단위 테스트에 포함되지 않게 한다. 파일명이 `BankSchemaMigrationTest`인 스키마 테스트도
이름 패턴이 아닌 태그로 분류한다. 각 태스크의 HTML 리포트는 `build/reports/tests/<태스크명>/index.html`이다.
`test` 자체가 전체 범위를 실행하므로 `unitTest integrationTest test`를 한 번에 실행하면 중복 검증한다.
클래스·메서드의 자동 병렬 실행은 끄고, 기존 테스트 내부에서 스레드로 실행하는 동시성 검증은 유지한다.

- 마이그레이션 테스트: 테이블 생성·재적용 방지, 계좌 소유권 FK, 중복 연결·지급·요청 방지,
  금액·상태 CHECK, 계좌 확인 근거와 outbox 상태를 검증한다.
- HMAC 가드 통합 테스트: 최초 등록, 다른 키 차단, 기존 계좌의 초기 등록 검증과 등록값 보존을 확인한다.
- 계좌 보안 통합 테스트: 실제 로그인 세션과 CSRF 토큰으로 계좌 개설의 401·403·201 응답과
  로그아웃 후 접근 차단을 확인한다. MockMvc 기반이므로 실제 브라우저의 쿠키 처리·세션 만료 시간까지 검증하지 않는다.

모의 자금 공급 관련 테스트만 실행하려면 다음 명령을 사용한다.

```bash
./gradlew test --tests '*SimulationFunding*Test'
```

- 요청 DTO 테스트: 필수 공급·계좌 참조값과 UUID 정규화, 양수 정수·`long` 범위 및 잘못된 금액 토큰 거절
- 서비스 단위 테스트: 현재 관리자 권한, 요청 계좌를 포함한 기존 v1 지문 호환성,
  계좌·금액 변경에 따른 지문 구분, 기존 응답 반환과 실패 전달
- 처리 단위 테스트: 고객 → 계좌 잠금 순서, 허용 계좌·소유자 유형과 상태·은행 코드·통화,
  잔액 한도와 성공 거래·입금 원장 생성
- API 통합 테스트: 실제 세션·CSRF와 전용 MySQL에서 개인·인증 전용·공용 계좌의 지정 충전,
  대상 계좌·금액 변경 시 충돌, 중복 충전 방지, 동시 요청의 잔액 반영,
  원장 저장 실패 시 잔액·거래·멱등성 기록의 전체 롤백
- 금액 통합 테스트: 유효한 대상 계좌를 포함한 요청에서 잘못된 금액 거절과 성공 후 재시도의 잔액·기록 보존

이체 관련 테스트만 실행하려면 다음 명령을 사용한다.

```bash
./gradlew test --tests '*Transfer*Test'
```

- `TransferRequestTest`: 실제 Jackson 역직렬화로 금액 범위·소수 거절·필수 필드·UUID와 계좌번호 정규화 검증
- `TransferTransactionTest`: 일반 이체 거래 생성 규칙과 성공 거래의 출금·입금 원장 검증
- `TransferProcessorTest`: 계좌 잠금 순서·소유권·고객과 계좌 상태·잔액 부족·입금 한도 및 저장 실패 전달 검증
- `TransferServiceTest`: 고객 확인·v1 요청 지문 호환성·기존 응답 재사용과 실패 전달 검증
- `TransferIntegrationTest`: 실제 세션·CSRF와 MySQL에서 중복 이체·동시 출금·반대 방향 이체·전체 롤백 검증
- `TransferQueryServiceTest`·`TransferQueryIntegrationTest`: 본인 출금 거래 조회, 수취인·타인 정보 격리,
  실제 HTTP의 UUID·Accept 검증, 과거 거래 조회와 반복 GET의 금융 데이터 보존 검증
- `TransferRejectionIntegrationTest`: 출금 잔액이 0원인 상태에서 미등록·정상·정지·소유자 정지 수취 계좌의
  응답 코드·본문이 동일하고 잔액·거래·원장·멱등성 기록에 추가 변경이 없는지 검증

`TransferRequestTest` 등 단위 테스트는 Docker 없이 실행할 수 있다.
통합 테스트의 초기 잔액은 전용 테스트 DB에만 넣는 데이터이며,
실제 모의 자금 공급은 관리자 API에서 허용된 계좌의 `accountRef`를 지정해 요청한다.
위 테스트 명령은 기존 1원 인증 이체 테스트도 이름 패턴에 해당하면 함께 실행한다.

농업·보험 금융거래와 관련 멱등성 테스트를 실행하려면 다음 명령을 사용한다.

```bash
./gradlew test \
  --tests '*PremiumPayment*Test' \
  --tests '*ClaimPayout*Test' \
  --tests '*SalaryPayment*Test' \
  --tests '*IdempotencyServiceTest' \
  --tests '*IdempotencyLegacyReplayTest' \
  --tests '*InsuranceTransactionReplayIntegrationTest' \
  --tests '*InternalTransactionQuery*Test'
```

- 서비스 단위 테스트: 업무별 요청 키, 보험료의 독립 계산한 v3 지문과 최초 시도의 기존 v1·v2 호환성, 보험금의 v2 지문과 기존 v1 호환성,
  급여의 독립 계산한 v1 지문, 요청 내용 변경·재조회·호출 서비스 제한·실패 전달
- 멱등성 호환성 테스트: 기존 완료 응답 반환, 불일치 요청 거절,
  동시 INSERT 충돌 후 재조회와 검증 실패 전달
- 처리 단위 테스트: 고객·연결·계좌·동의의 잠금 순서, 목적·소유권·만료와 잔액 검사, 거래·원장 생성
- MySQL 통합 테스트: 서버 토큰 구분, 실제 동의 검증·FK, 중복·동시 지급과 잔액 보존, 원장 실패 시 전체 롤백
- 보험료 정리 테스트: 동의 거절 후 새 계좌·동의로 재납부, 이전 요청 차단, 기존 성공 회수, 반복 정리와 서버 토큰 제한
- 보험료 정리 동시성 테스트: 출금 우선이면 성공 회수, 정리 우선이면 이전 출금 차단. 최신 실행 결과는 별도로 확인한다.
- 급여 통합 테스트: 두 당사자·두 동의, 고용주 잔액을 초과하는 동시 지급과 반대 방향 지급
- 보험 거래 재조회 통합 테스트: 공용 계좌 변경·설정 제거 후 v1·v2 성공 결과 재조회,
  금액 변경 거절, 잔액·거래·원장 유지 및 새 거래의 현재 설정 사용
- 거래 결과 조회 단위 테스트: 호출 서비스·거래 유형·업무 참조값 조건, 계좌 참조값 연결과 `+09:00` 변환,
  상태 보존, 잘못된 호출·입력 거절 및 DB 오류 전달
- 거래 결과 조회 통합 테스트: 실제 지급 POST 후 GET 조회, 지급 전 `404`와 지급 후 성공 결과,
  반복 조회의 잔액·원장 보존, 연결·동의 철회와 공용 계좌 설정 제거 후 조회,
  서버 토큰별 접근 제한과 입력 오류
- 업무 ID 원본 형식 HTTP 통합 테스트: 실제 내장 서버와 MySQL에 거래를 준비하고
  정상 10진수 입력의 원래 거래 반환, 공백·16진수·부호 입력의 `400` 거절과 잔액·기록 보존 검증
- Accept HTTP 통합 테스트: 실제 내장 서버에서 XML 요청의 빈 본문 `406`·`no-store`,
  JSON 및 JSON을 허용하는 복수 형식 요청의 조회 처리, XML 요청에서도 인증 `401`·권한 `403` 유지 검증

### Outbox·알림·SSE 테스트

관련 테스트만 실행하려면 다음 명령을 사용한다.

```bash
./gradlew test \
  --tests '*Outbox*Test' \
  --tests '*BankNotification*Test' \
  --tests '*TransferQuery*Test'
```

- 이벤트 생성·금융거래 테스트: 성공 시 이벤트 저장, 동일 요청의 이벤트 중복 방지,
  outbox 저장 실패 시 잔액·거래·원장·멱등성 기록 롤백
- 선점 단위·MySQL 통합 테스트: 동시 선점의 단일 승자, 재시도 시각과 점유 만료 경계,
  이전 작업 토큰의 상태 변경 거절
- 콜백 테스트: 실제 로컬 HTTP 수신 서버에서 인증·멱등성 헤더와 저장 본문 전달,
  200·204 성공, 실패·리다이렉트 처리와 동일 이벤트 재전달
- 콜백 제한 시간 테스트: 본문이 끝나지 않는 실제 HTTP 응답의 시간 초과,
  원래 요청 future의 취소 호출과 인터럽트 복구, 이후 정상 콜백 전송
- 알림 생성·조회 통합 테스트: 원장별 생성, 중복·동시 생성 방지, 생성 실패 롤백,
  고객 격리·페이지 조회·미읽음 수·CSRF·반복 및 동시 읽음 처리
- SSE 단위·실제 내장 서버 테스트: ready·notification 신호, 연결 제한과 정리,
  실제 세션 로그아웃·ID 변경, 인증·고객 상태·Accept 검증
- 발행 통합 테스트: 커밋된 거래에서 알림 생성 후 실제 HTTP 콜백과 SSE 전달,
  통지 실패 후 재시도의 금융 데이터·알림 중복 방지, 미접속 고객 알림 보관
- 콜백 본문 중단 통합 테스트: 배치 1의 단일 워커에서 timeout 재시도 예약 후 다음 이벤트 발행
- 재시도 처리 순서 통합 테스트: 배치 1·재시도 1초 설정과 제어 가능한 시계로,
  계속 503을 반환하는 이벤트보다 먼저 대기하던 내부 이벤트를 우선 발행하고 금융 데이터 보존

발행 통합 테스트는 자동 스케줄러 대신 발행 메서드 또는 relay를 직접 호출한다.
실제 농업·보험 서버의 수신 구현, 운영 프록시의 SSE 전달과 다중 인스턴스 전파까지 검증하는 테스트는 아니다.

거래 결과 조회 테스트만 실행하려면 다음 명령을 사용한다.

```bash
./gradlew test --tests '*InternalTransactionQuery*Test'
```

공용 계좌와 동의 목적 제한 테스트는 다음으로 실행한다.

```bash
./gradlew test \
  --tests '*InsurerOperatingAccountServiceTest' \
  --tests '*AdminInsurerOperatingAccountIntegrationTest' \
  --tests '*AccountGrantFinancialScopeServiceTest' \
  --tests '*AccountGrantSalaryScopeServiceTest'
```

통합 테스트의 회원 연결·동의·초기 잔액은 전용 DB의 테스트 데이터다.
실제 농업·보험 서버의 연동 완료, 배포 설정 또는 테스트 실행 결과를 이 문서만으로 보증하지 않는다.

## WON Global USD 계좌와 환전

외국인(`FOREIGN`)인 활성 개인 회원은 USD 고객 계좌를 추가할 수 있다. 미해지 USD 계좌는 회원당 하나이며, 기존 원화 계좌는 유지된다. 원뱅킹 내부의 KRW↔USD 환전과 USD 계좌 간 이체를 지원한다.

- 금액은 DB와 기존 계좌·원장 조회 API에서 **정수 최소 단위**로 다룬다. KRW `balance=1000`은 1,000원, USD `balance=1000`은 10.00달러다. 기존 원화 금액을 재계산하거나 변경하지 않는다.
- `/api/fx` 요청·응답의 금액은 통화의 표시 단위에 맞는 문자열이다. 예: 원화 `"13000"`, 달러 `"10.00"`. USD는 소수점 두 자리까지만 허용한다.
- 환전은 Frankfurter 조회 결과로 서버가 발급한 견적을 사용한다. 적용 환율·기준일·출금액·입금액을 저장하며, 견적은 2분간 유효하고 한 번만 사용할 수 있다. 입금액은 USD 0.01달러 또는 KRW 1원 단위로 내림 처리한다. 현재 별도 수수료는 없다.
- 두 계좌를 ID 오름차순으로 잠근 뒤 현재 잔액과 상태를 재검증한다. 출금·입금·견적 사용·거래·통화별 원장·outbox·멱등성 결과가 하나의 DB 트랜잭션으로 반영된다.
- 입출금 알림은 기존 알림함과 SSE를 사용한다. USD 알림의 정수 금액도 센트 단위다. 외부 농업·보험 콜백은 기존 원화 계약을 유지하고, WONBANK의 USD·환전 이벤트는 내부에서 처리한다.

모든 API는 원뱅킹 고객 세션이 필요하고 POST에는 CSRF 헤더가 필요하다. 계좌 개설·환전·이체의 `requestRef`는 UUID이며, 응답 유실 시 새로운 키를 만들지 않고 기존 결과를 조회한다.

| API | 용도 |
| --- | --- |
| `POST /api/fx/accounts` | `{ "requestRef": "UUID" }`로 USD 계좌 개설 또는 기존 미해지 계좌 반환 |
| `GET /api/fx/accounts/{accountRef}/number` | 본인 USD 계좌번호 조회. `Cache-Control: no-store` |
| `POST /api/fx/quotes` | `{ "sourceAccountRef": "UUID", "destinationAccountRef": "UUID", "amount": "13000" }`로 본인 계좌 간 환전 견적 발급 |
| `POST /api/fx/exchanges` | `{ "requestRef": "UUID", "quoteRef": "UUID" }`로 견적의 환전 실행 |
| `POST /api/fx/transfers` | `{ "requestRef": "UUID", "sourceAccountRef": "UUID", "destinationAccountNumber": "숫자 13자리", "amount": "12.34" }`로 USD 이체 |
| `GET /api/fx/operations/{requestRef}?kind=OPEN\|EXCHANGE\|TRANSFER` | 본인이 제출한 완료 결과 복구 조회 |

계좌번호는 기존 암호화 저장을 사용한다. 개설 멱등성 응답에는 마스킹 계좌번호만 보관하며, 원문은 본인 계좌번호 조회 API로 확인한다.

적용 시 원뱅킹 서버를 재시작하면 Flyway `V16__add_usd_accounts_and_exchange.sql`이 실행된다. 기존 V1~V15 마이그레이션은 수정하지 않는다. 글로벌 프론트의 `나의 달러 계좌 / My USD account`에서 이용할 수 있다.
