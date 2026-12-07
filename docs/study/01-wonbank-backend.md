# 1. 원뱅킹 백엔드: 돈과 거래를 책임지는 서버

> 작성 기준: 2026-12-07, `feat-farm-wonbank-salary` 브랜치의 코드.
> 목적은 기능 목록 암기가 아니라 **돈이 언제 움직이고, 실패했을 때 무엇을 믿어야 하는지** 이해하는 것이다.
> 내부 모의 은행 구현을 설명한다. 실제 금융기관의 계좌망이나 타행 이체 연동을 구현했다는 뜻은 아니다.

읽는 순서: 이 문서 → [농업 연동](02-farm-wonbank-integration.md) → [보험 연동과 기상 계산 워커](03-insurance-banking-and-weather-worker.md).

## 1. 전체 시스템에서 원뱅킹의 역할

원뱅킹은 고객과 계좌를 관리하고, 계좌 잔액을 변경하며, 그 근거를 거래와 원장으로 남긴다. 농업은 어느 근무에 얼마를 지급할지, 보험은 어느 회차를 납부하고 어느 청구에 보험금을 지급할지를 결정한다. 그 결정에 따른 **금전 이동의 확정 기록**은 원뱅킹에 있다.

```mermaid
flowchart LR
    U[사용자 화면] -->|로그인·계좌·이체·알림| B[원뱅킹 API]
    F[농업 API] -->|1원 인증·동의 검증·급여 지급| B
    I[보험 API] -->|회원 연결·보험료 수납·보험금 지급| B
    B --> DB[(원뱅킹 DB)]
    DB --> O[거래 결과 outbox]
    O -->|HTTP 콜백| F
    O -->|HTTP 콜백| I
    O --> N[은행 알림 DB·SSE]
```

세 서버의 DB가 같은 MySQL에 있어도 서로의 테이블을 직접 수정하는 방식으로 연결하지 않는다. HTTP 요청과 응답, 이벤트로 연결하므로 DB를 별도 MySQL로 분리하더라도 이 구조를 유지할 수 있다.

## 2. 우리가 구현한 기능 지도

| 영역 | 실제 하는 일 | 읽을 코드 |
| --- | --- | --- |
| 회원·인증 | 가입, 비밀번호 검증, 세션 로그인, 본인 조회, 로그아웃 | [CustomerAuthApi](../../wonbank-api/src/main/java/com/wonday/wonbankapi/customer/api/CustomerAuthApi.java) |
| 식별정보 | 식별번호 정규화·암호화·검색용 HMAC, 중복 확인 | [CustomerIdentityCrypto](../../wonbank-api/src/main/java/com/wonday/wonbankapi/customer/crypto/CustomerIdentityCrypto.java) |
| 계좌 | 번호 생성, 개설, 본인 목록, 거래 내역 | [AccountApi](../../wonbank-api/src/main/java/com/wonday/wonbankapi/account/api/AccountApi.java) |
| 운영 계좌 | 관리자에 의한 보험사 인증용·공용 운영 계좌 생성 | [AdminInsurerOperatingAccountService](../../wonbank-api/src/main/java/com/wonday/wonbankapi/admin/service/AdminInsurerOperatingAccountService.java) |
| 모의 자금 | 잔액 0 계좌에 테스트 재원을 공급하고 거래·원장 기록 | [SimulationFundingProcessor](../../wonbank-api/src/main/java/com/wonday/wonbankapi/funding/service/SimulationFundingProcessor.java) |
| 개인 이체 | 본인 계좌에서 내부 수취 계좌로 이체, 중복 방지, 결과 조회 | [TransferProcessor](../../wonbank-api/src/main/java/com/wonday/wonbankapi/transfer/service/TransferProcessor.java) |
| 외부 회원 연결 | 서비스별 회원 ID와 은행 고객을 연결 | [MemberLinkService](../../wonbank-api/src/main/java/com/wonday/wonbankapi/memberlink/service/MemberLinkService.java) |
| 동의·계좌 확인 | 목적별 동의 생성·철회·검증, 계좌 확인 기록 | [AccountGrantService](../../wonbank-api/src/main/java/com/wonday/wonbankapi/accountgrant/service/AccountGrantService.java) |
| 1원 인증 | 입금, 코드 확인, 실패 횟수, 만료, 성공 결과 복구 | [OneWonConfirmProcessor](../../wonbank-api/src/main/java/com/wonday/wonbankapi/onewon/service/OneWonConfirmProcessor.java) |
| 서버 금융거래 | 농업 급여, 보험료 수납, 보험금 지급 | [SalaryPaymentProcessor](../../wonbank-api/src/main/java/com/wonday/wonbankapi/salary/service/SalaryPaymentProcessor.java) |
| 시도 정리 | 과거 요청의 뒤늦은 실행을 막은 뒤 다음 지급 시도 허용 | [SalaryPaymentResolutionService](../../wonbank-api/src/main/java/com/wonday/wonbankapi/salary/service/SalaryPaymentResolutionService.java) |
| 결과 전달 | outbox 선점·재시도·HTTP 콜백 | [OutboxPublisher](../../wonbank-api/src/main/java/com/wonday/wonbankapi/outbox/service/OutboxPublisher.java) |
| 알림 | 은행 내부 알림 저장·목록·미읽음 건수·읽음·SSE 신호 | [BankNotificationApi](../../wonbank-api/src/main/java/com/wonday/wonbankapi/notification/api/BankNotificationApi.java) |

`REWARD`, `REFUND` 같은 enum 값이나 `REWARD_POOL` 계좌 유형이 있다는 사실만으로 해당 업무의 정책과 API까지 완성됐다고 판단하면 안 된다. 리워드 지급 정책은 이번 구현 범위에서 확정하지 않았다.

## 3. 처음 헷갈리기 쉬운 식별값

| 값 | 뜻 | 예시로 이해하기 |
| --- | --- | --- |
| `customerId` | 원뱅킹 고객의 내부 PK | 은행 고객 10번 |
| 외부 회원 ID | 농업·보험에서의 회원 PK | 농업 10번과 보험 10번은 서로 다른 소속 |
| `accountRef` | API에 노출하는 계좌 UUID | 계좌번호와 별개인 계좌 식별값 |
| 계좌번호 | 사람이 거래할 때 보는 번호 | `1002-123-456789` 같은 표시 형식 |
| `linkId` | 외부 회원과 은행 고객의 연결 ID | 어느 서비스의 누구를 연결했는지 |
| `grantRef` | 특정 목적의 계좌 사용 동의 UUID | 보험료 출금 동의와 보험금 수령 동의는 별개 |
| `transactionRef` | 확정 거래를 추적하는 UUID | 어느 이체가 실제 반영됐는지 |
| 업무 키 | 어떤 업무에 대한 돈인지 | `salary:근로배정ID`, `premium:계약ID:회차` |
| `eventRef` | 거래 결과 전달 이벤트 UUID | 같은 콜백인지 판별하는 기준 |

이 값들은 서로 대체할 수 없다. 같은 계좌에 동의를 두 개 만들면 `accountRef`는 같고 `grantRef`는 다를 수 있다. 다른 계좌를 새로 개설하면 새로운 `accountRef`가 나온다.

## 4. DB를 고객·계좌·거래·원장으로 나누는 이유

현재 핵심 테이블은 다음 15개다. Flyway 자체 이력 테이블은 제외했다.

| 테이블 | 보관하는 사실 |
| --- | --- |
| `bank_customer` | 고객·로그인·역할·상태·식별정보 |
| `bank_account` | 소유자, 계좌 참조값, 암호화 번호, 현재 잔액, 상태·버전 |
| `external_member_link` | 서비스별 외부 회원과 은행 고객의 연결 |
| `account_access_grant` | 계좌 사용 목적과 동의·철회·만료 |
| `account_verification` | 서버가 수행한 계좌 확인의 근거 |
| `bank_transaction` | 업무별 금융거래 한 건과 결과 |
| `bank_entry` | 계좌별 입출금 원장 |
| `idempotency_request` | 동일 요청 판별과 저장 응답 |
| `outbox_event` | 전달해야 할 거래 성공 이벤트 |
| `bank_crypto_key_registry` | DB가 사용하는 HMAC 키의 검증값 |
| `one_won_verification` | 1원 인증 대상·입금·코드 검증값·결과 |
| `bank_notification` | 고객에게 보여 줄 은행 알림 |
| `premium_payment_control` | 보험료 납부 시도 번호와 차단 근거 |
| `claim_payout_control` | 보험금 지급 시도 번호와 차단 근거 |
| `salary_payment_control` | 급여 지급 시도 번호와 차단 근거 |

잔액만 저장하면 ‘왜 이 금액이 됐는지’를 설명할 수 없다. 예를 들어 A가 B에게 12만 원을 보냈다면 거래는 1건이지만 원장은 A의 `-120000`, B의 `+120000` 두 행이다. 같은 거래의 입출금 합은 0이어야 한다.

모의 자금 공급은 외부 재원이 들어온 것으로 모델링한 별도 거래이므로 일반 이체처럼 두 고객 계좌의 합계가 보존되는 사례와 구분한다. 처음부터 모든 계좌에 임의의 양수 잔액을 넣는 방식도 사용하지 않는다.

## 5. 가입 → 로그인 → 본인 조회 → 로그아웃

사용자 인증은 `UserDetailsService`와 `AuthenticationManager`를 사용하는 Spring Security 세션 방식이다.

1. 가입 서비스가 입력을 검증하고 비밀번호 해시와 고객 정보를 저장한다. 가입 성공이 자동 로그인은 아니다.
2. 로그인 서비스가 `AuthenticationManager`에 인증 요청을 넘긴다.
3. 사용자 조회와 비밀번호 검증에 성공하면 인증 객체를 얻는다.
4. 컨트롤러가 세션 인증 전략을 적용하고 `SecurityContext`를 저장한다.
5. 이후 요청은 같은 세션 쿠키로 본인을 확인한다.
6. 로그아웃하면 세션·인증이 정리되어 같은 세션으로 보호 API를 사용할 수 없다.

CSRF는 로그인과 별개다. 로그인 세션은 요청자를 식별하고, CSRF 토큰은 쿠키가 자동 전송되는 환경에서 변경 요청의 출처를 확인하는 데 쓰인다. 로그인 과정에서 토큰이 변경될 수 있어 **로그인 후 CSRF를 다시 조회**한다.

| 호출 유형 | 인증 수단 | CSRF |
| --- | --- | --- |
| 사용자·관리자 화면 → 원뱅킹 | 은행 로그인 세션 | 변경 요청에 필요 |
| 농업·보험 서버 → 원뱅킹 내부 API | 서비스별 Bearer 토큰 | 별도 stateless 체인 |
| 원뱅킹 → 농업·보험 콜백 | 수신 서버용 콜백 토큰 | 서버 인증으로 처리 |

서버 토큰은 서비스의 신원이며 특정 사용자의 계좌 동의를 대신하지 않는다. 토큰이 맞아도 회원 연결·계좌 소유자·동의 목적이 맞지 않으면 지급을 허용하지 않는다.

## 6. 계좌번호·식별번호·비밀번호의 보호 방식

계좌번호는 AES-GCM으로 암호화하고, 동등 비교와 유일성 검사에는 HMAC-SHA256을 쓴다. AES는 키가 있으면 복호화할 수 있고 HMAC은 검색·검증용 값이다. 비밀번호는 복호화 대상이 아니므로 비밀번호 해시를 사용한다.

AES-GCM은 임의 IV 때문에 같은 번호를 암호화해도 암호문이 달라질 수 있다. 암호문 자체를 UNIQUE로 지정하는 것만으로 계좌번호 중복을 막을 수 없는 이유다.

HMAC도 키가 바뀌면 같은 원문이 다른 값으로 나온다. 그래서 `AccountHmacKeyGuard`와 식별번호용 가드가 DB에 등록된 키 검증값을 확인한다. **같은 DB를 공유하는 인스턴스는 같은 검색 키를 사용해야 한다.** 키 검증값은 키 원문이 아니다.

계좌번호 생성기는 개인용 `1002`, 기업용 `1005` 접두어 뒤에 9자리 난수를 붙인다. 이는 프로젝트의 모의 계좌 번호 규칙이다. 실제 우리은행에 계좌를 개설하거나 그 계좌의 존재를 보증하지 않는다. 중복은 DB 유일성 제약으로 최종 방어한다.

참고: [AccountNumberCrypto](../../wonbank-api/src/main/java/com/wonday/wonbankapi/account/crypto/AccountNumberCrypto.java), [AccountHmacKeyGuard](../../wonbank-api/src/main/java/com/wonday/wonbankapi/account/crypto/AccountHmacKeyGuard.java), [AccountNumberGenerator](../../wonbank-api/src/main/java/com/wonday/wonbankapi/account/service/AccountNumberGenerator.java).

## 7. 이체 한 건은 어떤 단위로 커밋되는가

```mermaid
sequenceDiagram
    participant C as 호출자
    participant S as 이체 서비스
    participant D as 원뱅킹 DB
    C->>S: transferRef와 이체 요청
    S->>D: 멱등 요청 조회·등록
    S->>D: 두 계좌를 ID 오름차순 잠금
    S->>D: 소유·상태·잔액·금액 검증
    S->>D: 출금·입금·성공 거래·원장·outbox 저장
    S->>D: 응답 저장 후 함께 커밋
    S-->>C: 성공 응답
```

출금, 입금, 거래, 원장, outbox, 해당 멱등성 결과는 하나의 금융 트랜잭션 안에서 처리된다. 원장이나 응답 직렬화가 실패하면 앞서 변경한 잔액도 롤백한다.

계좌 ID 순서로 잠그는 이유는 잔액의 우선순위가 아니라 교착 방지다. A→B와 B→A 이체가 동시에 들어와도 두 작업이 작은 ID부터 잠그게 한다. 반대 순서로 잠그면 서로 상대방의 잠금을 기다릴 수 있다.

잠금 전 조회만 믿으면 안 된다. 두 작업이 동시에 잔액 10만 원을 읽고 각각 8만 원을 출금할 수 있으므로 실제 잔액 검사는 잠금을 얻은 뒤 한다. `@Version`은 변경 충돌 검출에 쓰이며, 이체에서 사용하는 행 잠금과 같은 개념은 아니다.

수취 계좌의 미등록·정지와 잔액 부족을 서로 다른 상세 오류로 노출하면 돈을 보내지 않고도 타인의 계좌를 탐색할 수 있다. 현재 일반 이체는 수취 관련 거절 응답을 통일한다.

## 8. 멱등성: 재시도해도 돈은 한 번만

예를 들어 은행이 이체를 커밋한 직후 응답이 유실됐다고 하자. 호출자는 실패로 보지만 실제로 돈은 이동했다. 새 요청 ID로 다시 이체하면 돈이 두 번 움직일 수 있다.

[IdempotencyService](../../wonbank-api/src/main/java/com/wonday/wonbankapi/idempotency/service/IdempotencyService.java)는 서비스·작업·요청 키로 기존 기록을 찾고, 요청 내용 지문과 저장 응답을 확인한다.

| 재호출 | 처리 |
| --- | --- |
| 같은 키 + 같은 내용 + 완료 기록 | 저장된 상태 코드·응답 반환 |
| 같은 키 + 다른 금액·대상 | 409, 기존 요청 재사용 거절 |
| 동시 중복 INSERT | 유일성 제약 충돌 트랜잭션을 롤백한 후 다른 트랜잭션에서 결과 확인 |
| 금융 처리 중 예외로 전체 롤백 | 성공 거래가 남은 것으로 간주하지 않음 |

멱등성은 ‘모든 실패를 영원히 캐시’하는 규칙이 아니다. 예를 들어 인증번호 오입력은 실패 횟수 변경까지 커밋해야 하므로 해당 오류 응답도 저장할 수 있고, 금융 처리 예외는 요청 전체가 롤백될 수 있다. 실제 서비스의 커밋 방식까지 함께 읽어야 한다.

지문 버전을 변경할 때 과거 완료 기록의 호환성 검사도 필요하다. 같은 HMAC 키에 대한 고정 기댓값 테스트를 둔 이유 역시 저장 데이터와의 호환성을 확인하기 위해서다.

## 9. 금융 업무별 중복 방지 단위

| 업무 | 보내는 업무 식별자 | 자금 이동 |
| --- | --- | --- |
| 개인 이체 | `transferRef` | 본인 → 내부 수취인 |
| 모의 자금 공급 | `fundingRef` | 모의 재원 → 대상 계좌 |
| 급여 | 근로배정 ID, `salary:{id}` | 고용주 → 근로자 |
| 보험료 | 계약 ID + 납부 회차, `premium:{contractId}:{회차}` | 회원 → 보험사 운영 계좌 |
| 보험금 | 보험의 지급 건 ID, `claim-payout:{payoutId}` | 보험사 운영 계좌 → 회원 |

업무 키와 시도 번호는 역할이 다르다. ‘이 급여는 한 번만 지급’이라는 업무는 유지하면서, 철회된 동의 대신 새 동의로 안전하게 다시 시도할 수 있어야 한다.

## 10. 시도 정리가 필요한 이유

거래 조회 404는 그 순간 성공 기록을 찾지 못했다는 뜻이다. 네트워크에서 지연 중인 이전 요청이 이후에 커밋될 가능성까지 제거하지 않는다.

시도 정리 API는 금융 처리와 **같은 제어 행을 잠근다.**

- 지급이 먼저 잠그고 성공했다면 정리는 기다린 뒤 `PAID`와 기존 결과를 돌려준다.
- 정리가 먼저 잠그고 이전 시도를 차단했다면 그 번호의 늦은 지급은 거절된다.
- `RETRY_ALLOWED`를 받은 호출자만 다음 시도 번호로 이동한다.

은행의 제어 행, 거래 처리와 정리의 공통 잠금, 호출 서버의 선점 검사가 함께 있어야 이중 지급을 막는다. 단순히 시도 번호를 1 늘리는 것만으로는 충분하지 않다.

공용 보험사 계좌 설정은 새 거래를 실행할 때 읽는다. 완료된 응답을 재조회할 때 현재 운영 계좌가 바뀌거나 비어 있다는 이유로 원래 성공을 잃어버리지 않도록 요청 지문과 실행 설정을 구분했다.

## 11. Outbox → HTTP 콜백 → Inbox

outbox는 **보낼 결과를 DB에 먼저 남기는 장치**다. 은행 송금은 성공했지만 콜백 HTTP가 실패해도 거래를 취소하지 않고 통지 작업을 재시도한다.

1. 송금 트랜잭션에서 성공 이벤트를 함께 저장한다.
2. 발행기가 처리 가능한 이벤트를 선점하고 토큰·기한을 기록한다.
3. 은행 내부 알림을 중복 없이 생성하고 SSE 전송을 요청한다.
4. 농업·보험 대상이면 HTTP 콜백을 전송한다. 은행 자체 거래는 외부 콜백을 생략한다.
5. 200 또는 204를 받으면 소유한 선점에 한해 `PUBLISHED`로 반영한다.
6. 실패하면 다음 처리 시각을 예약한다. 작업자가 죽으면 선점 만료 후 다른 실행이 인계한다.

후보 정렬은 처리 가능 시각을 우선하고 ID는 동률에 사용한다. 오래된 실패 이벤트 하나가 작은 배치를 계속 독점하는 일을 막기 위해서다. HTTP는 헤더뿐 아니라 본문 완료까지 제한 시간을 적용하고, 시간 초과 시 실제 요청도 취소한다.

수신 서버는 inbox에 커밋한 뒤 성공 응답을 준다. 수신 직후 응답이 유실되면 은행이 같은 이벤트를 다시 보낼 수 있다. 그래서 **한 번 이상 전달될 수 있지만 반영은 중복되지 않게** 설계한다. `PUBLISHED`는 수신 서버가 요청을 수락했다는 뜻이며 그 서버의 후속 업무 처리 완료와 구분한다.

## 12. 은행 알림과 SSE

`bank_notification`은 보관할 알림이고 SSE는 현재 연결된 브라우저에 변화를 알리는 통로다. SSE의 `notification` 이벤트는 `notificationRef`를 전달한다. 브라우저는 알림 목록과 미읽음 건수를 다시 조회할 수 있다.

SSE 연결 시 `ready` 신호를 보내고 heartbeat를 유지한다. 연결은 고객과 실제 로그인 세션에 묶이며 로그아웃·세션 종료 시 정리한다. SSE 전송 실패가 은행 거래나 농업·보험 콜백을 되돌리지는 않는다.

연결 레지스트리는 현재 프로세스 메모리에 있다. 서버를 이중화하면 A 인스턴스에 연결된 브라우저에게 B 인스턴스의 이벤트가 자동 전달되지 않는다. 공용 세션과 인스턴스 간 알림 전달 수단을 설계해야 하며, 외부 요청의 세션 쿠키 유지와 프록시 버퍼링·타임아웃도 함께 점검해야 한다. DB에 보관한 알림 조회는 끊긴 SSE를 보완하는 경로다.

## 13. API를 역할별로 읽기

아래는 이번 작업 범위의 API 지도다. 개별 DTO의 필수 필드·오류 계약은 실제 컨트롤러와 서비스가 기준이다.

| 목적 | 메서드·경로 |
| --- | --- |
| 인증 | `GET /api/auth/csrf`, `POST /api/auth/signup`, `POST /api/auth/login`, `GET /api/auth/me`, `POST /api/auth/logout` |
| 계좌 | `POST /api/accounts`, `GET /api/accounts`, `GET /api/accounts/{accountRef}/transactions` |
| 개인 이체·결과 | `POST /api/transfers`, `GET /api/transfers/{transferRef}` |
| 본인 동의 | `POST /api/account-grants`, `GET /api/account-grants`, `DELETE /api/account-grants/{grantRef}` |
| 관리자 | `POST /api/admin/insurers/verification-accounts`, `POST /api/admin/insurers/operating-accounts`, `POST /api/admin/simulation-fundings` |
| 알림 | `GET /api/notifications`, `GET /api/notifications/unread-count`, `POST /api/notifications/{notificationRef}/read`, `GET /api/notifications/stream` |
| 내부 연결·검증 | `POST /api/internal/member-links`, `POST /api/internal/account-verifications`, `POST /api/internal/account-grants/verify` |
| 내부 인증 | `POST /api/internal/one-won-verifications`, `POST /api/internal/one-won-verifications/{verificationRef}/confirm`, `POST /api/internal/one-won-verifications/{verificationRef}/resolve` |
| 내부 금융거래 | `POST /api/internal/salary-payments`, `POST /api/internal/premium-payments`, `POST /api/internal/claim-payouts`와 각 경로의 `/resolve` |
| 내부 결과 조회 | `GET /api/internal/transactions/salary-payments/{workAssignmentId}`, `GET /api/internal/transactions/premium-payments?contractId=…&installmentNumber=…`, `GET /api/internal/transactions/claim-payouts/{payoutId}` |

## 14. PL이 리뷰할 때 확인할 순서

1. 업무 키가 무엇인지 확인한다. 같은 일을 다른 키로 중복 실행할 수 없는가?
2. 잠금 후 현재 상태를 다시 확인하는가? 같은 영속성 컨텍스트의 오래된 엔티티를 그대로 믿지 않는가?
3. 잔액·거래·원장·outbox가 같은 커밋 단위인가?
4. 타임아웃을 확정 실패로 취급하지 않는가?
5. 재시도할 때 요청의 대상·금액·동의가 조용히 바뀌지 않는가?
6. 동의를 바꿀 경우 이전 요청을 먼저 차단하는가?
7. HTTP 성공을 수신함 처리·실제 지급 완료와 혼동하지 않는가?

`REQUIRES_NEW`는 새로운 DB 트랜잭션, `MANDATORY`는 기존 트랜잭션 참여, `NEVER`는 활성 트랜잭션이 없어야 함을 뜻한다. 네트워크 호출을 담당하는 조정 서비스와 DB 저장 서비스를 나눈 이유를 이 세 애너테이션을 따라가며 읽으면 이해하기 쉽다.

예상 가능한 계좌 미설정은 복구 조회에서 결과로 반환한다. 별도 빈의 런타임 예외로 이미 rollback-only가 된 트랜잭션을 바깥에서 catch했다고 정상 커밋할 수 있는 것은 아니다.

## 15. 학습용 실행과 범위

```bash
cd /Users/yun/Desktop/wonday/wonbank-api
./gradlew test --tests 'com.wonday.wonbankapi.salary.SalaryPaymentIntegrationTest'
./gradlew test --tests 'com.wonday.wonbankapi.onewon.OneWonVerificationIntegrationTest'
```

통합 테스트는 격리 MySQL에서 실행한다. 실제 운영 환경 검증과 동일하지 않다. 이 문서 작성 중에는 테스트나 서버를 새로 실행하지 않았으며, 운영 키·토큰 값도 읽거나 기록하지 않았다.

더 읽기: [원뱅킹 실행·설정 README](../../wonbank-api/README.md). 업무별 동의와 재시도 사례는 다음 두 문서에서 이어서 설명한다.
