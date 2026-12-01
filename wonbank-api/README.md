# 원뱅킹 API 데이터베이스

MySQL 8.4와 Flyway를 사용한다. 초기 스키마는
`src/main/resources/db/migration/V1__init_wonbank_schema.sql`이며 아래 9개 테이블을 생성한다.
기존 농업·보험 DB나 실제 계좌·거래 데이터는 변경하지 않고 초기 잔액·고객도 삽입하지 않는다.

| 테이블 | 역할 |
| --- | --- |
| `bank_customer` | 개인·법인·시스템 계좌 소유자와 로그인 정보 |
| `bank_account` | 계좌 참조값·소유자·암호화 번호·현재 원화 잔액·버전 |
| `external_member_link` | 은행 고객과 농업·보험 회원 연결 및 철회 이력 |
| `account_access_grant` | 소유 계좌에 대한 서비스별·목적별 동의 |
| `account_verification` | 계좌 확인 요청과 결과·확인 시각 |
| `bank_transaction` | 이체·급여·보험료·보험금·리워드·반환 거래 요청 |
| `bank_entry` | 거래별 입출금 원장 |
| `idempotency_request` | 요청 재전송에 대한 처리 상태·응답 |
| `outbox_event` | 거래 결과의 발행·재시도·실행 점유 정보 |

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

서버를 시작하면 Flyway가 V1을 자동 적용한다. Hibernate는 `ddl-auto: validate`이며 스키마를 생성·갱신하지 않는다.
한 번 적용한 V1은 수정하지 않고 후속 변경은 `V2__설명.sql`처럼 새 버전으로 추가한다.
회원·계좌·거래 API, 암호화 구현, 송금·발행 스케줄러는 이번 스키마 작업에 포함하지 않는다.

## 제약과 서비스 구현 경계

- 금액은 원화 정수 `BIGINT`, 시각은 UTC `DATETIME(6)`이다. 애플리케이션에서 UTC·마이크로초 단위로 전달한다.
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

DB의 행 단위 제약만으로 다음 규칙이 자동 보장되지는 않는다. 후속 서비스에서 구현해야 한다.

1. 은행 로그인·연결 소유권, 계좌 상태, 동의의 목적·만료·철회와 호출 서비스의 출금 권한을 검사한다.
2. 계좌 ID 순서로 잠근 뒤 잔액과 송금 조건을 검사하고, 출금·입금·버전 증가·원장 두 건·거래 성공·outbox를 같은 트랜잭션으로 커밋한다.
3. 원장 두 건은 거래의 출금·입금 계좌와 금액에 대응하고 합계가 0이어야 한다. 성공 거래만 원장에 기록한다.
4. 원장은 수정·삭제하지 않는다. 반환은 `REFUND` 거래의 `reversal_of_transaction_id`로 연결하고 누적 반환 한도를 검사한다.
5. outbox는 재전달될 수 있다. 소비자는 `event_ref`로 중복 처리하고, 발행자는 `lock_token`·`locked_until`로 만료된 실행을 구분한다.
6. 시스템·법인 고객 유형만으로 로그인·출금 권한을 부여하지 않는다. 초기 모의 자금 공급도 별도 정책과 원장 근거를 정한다.
7. 거래 참조·요청 응답·이벤트에는 필요한 식별값만 넣고 비밀번호·계좌 원문·예외 원문을 기록하지 않는다.

## 검증

Docker가 실행 중일 때 이 폴더에서 실행한다.

```bash
./gradlew test
```

Testcontainers가 별도의 MySQL 8.4 컨테이너에 Flyway를 실행한다. 포트와 접속 정보는 테스트에서 주입하며
기존 `127.0.0.1:3306` 개발 DB를 사용하지 않는다. 테이블 생성·재적용 방지, 계좌 소유권 FK,
중복 연결·지급·요청 방지, 금액·상태 CHECK, 계좌 확인 근거와 outbox 상태를 검증한다.
