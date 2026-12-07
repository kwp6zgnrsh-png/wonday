# 2. 농업과 원뱅킹 연동: 본인 확인에서 급여 지급 복구까지

> 작성 기준: 2026-12-07, `feat-farm-wonbank-salary` 브랜치의 코드.
> 이 문서는 원뱅킹과 연결하기 위해 추가한 농업 기능을 설명한다. 농업의 공고·지원·선정 API 전체 명세는 범위에 포함하지 않는다.

앞 문서: [원뱅킹 백엔드](01-wonbank-backend.md) · 다음 문서: [보험 연동과 기상 워커](03-insurance-banking-and-weather-worker.md).

## 1. 두 서버가 각각 책임지는 것

| 사실 | 책임지는 서버 |
| --- | --- |
| 누가 고용주·근로자인가 | 농업 |
| 어느 약정으로 근무했고 완료됐는가 | 농업 |
| 급여를 얼마 지급해야 하는가 | 농업의 확정 근로배정 |
| 어느 은행 고객·계좌에 연결됐는가 | 연결 근거는 원뱅킹, 농업에는 연결 결과 보관 |
| 출금·수령 동의가 유효한가 | 원뱅킹이 금융 처리 시 최종 검증 |
| 돈이 실제 이동했는가 | 원뱅킹의 성공 거래·원장 |
| 사용자가 급여 상태를 어떻게 조회하는가 | 농업의 지급 상태 조회 |

농업의 `salary_payment`가 필요한 이유가 여기에 있다. 은행의 거래 한 건만으로 농업은 ‘이 근무의 급여 요청을 준비했는지, 결과가 불명인지, 어느 시도를 복구 중인지’를 충분히 관리할 수 없다.

두 DB 사이에는 하나의 공유 트랜잭션이 없다. 농업이 DB에 기록한 뒤 원뱅킹을 호출하고, 은행 성공 결과를 농업에 다시 저장하는 여러 단계로 이어진다.

## 2. 전체 흐름을 먼저 보기

```mermaid
flowchart TD
    A[농업 가입·로그인] --> B[원뱅킹 고객·본인 계좌 준비]
    B --> C[농업에서 1원 인증 시작]
    C --> D[원뱅킹 거래 내역에서 인증 코드 확인]
    D --> E[농업에서 코드 확인]
    E --> F[농업 회원과 은행 고객 연결]
    F --> G[원뱅킹에서 목적별 동의 생성]
    G --> H[농업에 출금·수령 계좌 동의 연결]
    H --> I[근무 완료 버튼]
    I --> J[농업 급여 지급 건 생성]
    J --> K[원뱅킹 급여 요청]
    K --> L[결과 저장·조회·콜백으로 PAID 확정]
```

고용주도 근로자도 이 연결을 준비한다. 고용주에게는 `SALARY_PAYMENT`, 근로자에게는 `SALARY_RECEIVE` 동의가 필요하다. 둘 다 은행 계좌를 갖고 있다는 사실만으로 급여 지급이 허용되지는 않는다.

## 3. 어떤 테이블에 어떤 정보를 보관하는가

| 농업 테이블 | 역할 |
| --- | --- |
| `member` | 농업 회원·역할·암호화 식별정보 |
| `member_salary_account` | 기존 계좌번호·예금주 저장 기능. 번호는 암호화하여 보관 |
| `wonbank_one_won_verification` | 인증 시작 요청·상태·은행 인증 참조값·만료·완료 |
| `wonbank_member_link` | 은행 회원 연결 ID·인증한 계좌 참조값 |
| `wonbank_account_link` | 회원별 출금·수령 목적의 계좌·동의 설정 |
| `work_assignment` | 확정 근무 약정과 실제 완료 기록 |
| `salary_payment` | 근로배정별 급여 금액·시도·요청·결과·복구 상태 |
| `wonbank_callback_inbox` | 은행 콜백 수신과 후속 처리 상태 |

기존 계좌번호 저장과 원뱅킹 연결은 서로 다른 기능이다. `member_salary_account`가 있다고 은행이 해당 계좌를 확인하거나 출금 동의를 받은 것은 아니다. 연동 경로에서는 `accountRef`·`grantRef`와 확인 근거가 추가된다.

마이그레이션은 V24~V26이 회원 인증·계좌 연결, V27이 급여 지급, V28이 콜백 수신함을 다룬다. 과거 데이터를 무조건 연결 완료나 급여 지급 완료로 간주해 소급 채우지 않는다.

## 4. 농업 회원을 직접 연결하지 않고 1원 인증을 거치는 이유

이름·전화·식별정보로 은행 고객을 찾는 것과, 사용자가 특정 계좌를 확인할 수 있다는 것은 다른 사실이다. 농업의 직접 회원 연결은 원뱅킹에서 차단하고 1원 인증 완료 경로로 연결을 만든다.

1원은 외부 실제 은행 계좌로 보내지 않는다. 원뱅킹의 보험사 인증 전용 모의 계좌에서 사용자 모의 계좌로 이체한다. 출금 재원은 `INSURER_VERIFICATION` 계좌이고, 잔액이 부족하면 인증 시작이 실패한다.

### 4.1 인증 시작

농업은 로그인 회원의 정보를 읽고 은행 코드·계좌번호와 함께 원뱅킹 요청을 구성한다. 최초 요청을 암호화한 스냅샷과 지문, 고정 시작 키를 농업 DB에 저장한 뒤 외부 호출을 한다.

```text
농업 요청 참조값: requestRef
은행 시작 키: one-won-start:{requestRef}
은행이 반환하는 별도 값: verificationRef
```

`requestRef`와 `verificationRef`는 같은 값이 아니다. 전자는 농업의 시작 요청을 식별하고, 후자는 은행 인증 자체를 식별한다.

응답이 끊기면 농업 상태는 `STARTING`으로 남는다. 같은 참조값으로 재시도하면 처음의 회원 정보·계좌·키를 복원한다. 중간에 회원 정보가 바뀌었다고 복구 요청의 내용을 바꾸지 않는다.

### 4.2 코드 확인

은행의 입금 거래에는 `원뱅킹`과 인증 코드가 결합된 입금자명이 기록된다. 사용자는 원뱅킹 거래 내역에서 코드를 보고 농업 화면에서 입력한다.

인증 확인 요청에는 `confirmationRef`를 사용한다. 같은 확인 요청의 재시도로 오입력 횟수가 중복 증가하지 않도록 은행의 멱등성 키를 고정한다. 다른 코드를 새로 입력하는 시도와 같은 요청을 재전송하는 동작을 구분해야 한다.

은행 확인 성공 후 농업은 인증 `VERIFIED`와 `wonbank_member_link` 저장을 같은 트랜잭션으로 처리한다. 한쪽 저장이 실패하면 둘 다 롤백하고 은행의 기존 성공 결과로 복구할 수 있어야 한다.

참고: [시작 서비스](../../farm-api/src/main/java/com/wonday/farm/banking/onewon/service/WonbankOneWonStartService.java), [시작 저장소](../../farm-api/src/main/java/com/wonday/farm/banking/onewon/service/WonbankOneWonStartStore.java), [확인 저장소](../../farm-api/src/main/java/com/wonday/farm/banking/onewon/service/WonbankOneWonConfirmStore.java).

### 4.3 인증 상태를 읽는 법

| 상태 | 의미 |
| --- | --- |
| `STARTING` | 은행 시작 결과를 아직 확보하지 못함. 입금 여부가 불명일 수 있음 |
| `PENDING` | 입금 시작 결과를 저장했고 코드 확인을 기다림 |
| `VERIFIED` | 은행 성공을 확인하고 농업 회원 연결에 반영함 |
| `EXPIRED` | 은행에서 만료가 확정됨 |
| `LOCKED` | 입력 가능 횟수를 초과함 |
| `REJECTED` | 시작 요청의 확정 거절 또는 은행에서 취소된 인증의 정리 |

## 5. 인증 만료와 성공 응답 유실을 함께 다루기

시계만 보고 `PENDING → EXPIRED`로 바꾸면 안 된다. 은행에서 코드 확인은 성공했지만 농업이 성공 응답을 받지 못했을 수 있기 때문이다.

농업은 새 인증 시작과 현재 인증 조회 전에 만료된 대기 인증을 찾는다. 회원 잠금 아래 복구 대상을 읽고 잠금을 해제한 뒤 은행의 `/one-won-verifications/{verificationRef}/resolve`를 호출한다.

| 은행 결과 | 농업의 반영 |
| --- | --- |
| `VERIFIED` | 기존 성공과 회원 연결 복구. 현재 인증 목록에는 진행 중으로 남기지 않음 |
| `EXPIRED` | 만료 저장 후 새 `requestRef`로 시작 가능 |
| `LOCKED` | 입력 잠금 종료 상태 저장 |
| `CANCELLED` | 거절 종료 상태 저장 |
| `PENDING` | 농업 시각만으로 임의 종료하지 않음 |
| 통신 오류·미발견·일치하지 않는 응답 | 기존 상태를 보존하고 오류 반환 |

새 인증 시작 중 옛 성공을 회수했다면 **추가 입금 없이 409**를 반환한다. 현재 회원 연결을 다시 조회하면 성공을 확인할 수 있다. 반면 옛 인증이 확실히 만료됐다면 새 요청 참조값으로 시작한다. 만료된 옛 키로 새 입금을 생성하지 않는다.

`STARTING`은 아직 만료 시각 자체를 모를 수 있다. 오래됐다는 이유만으로 지우지 않고 원래 시작 요청의 재시도로 결과를 먼저 회수한다.

참고: [농업 복구 서비스](../../farm-api/src/main/java/com/wonday/farm/banking/onewon/service/WonbankOneWonRecoveryService.java), [원뱅킹 복구 서비스](../../wonbank-api/src/main/java/com/wonday/wonbankapi/onewon/service/OneWonRecoveryService.java).

## 6. 계좌 동의는 어떻게 연결하는가

1. 원뱅킹에 해당 사용자로 로그인한다.
2. 본인 계좌와 농업 회원 연결을 대상으로 목적별 동의를 생성한다.
3. 응답의 `grantRef`를 받는다.
4. 농업에 로그인해 해당 `accountRef`·`grantRef`를 포함한 급여 계좌 등록을 요청한다.
5. 농업이 원뱅킹 내부 동의 검증 API를 호출한다.
6. 계좌 소유자·서비스·목적·유효기간과 현재 농업 정보가 맞으면 연결 결과를 저장한다.

현재 급여 계좌 등록에는 기존 은행 코드·계좌번호·예금주 필드도 있다. 연동 요청의 그 값들이 1원 인증 정보와 다르면 409로 거절한다. `accountRef`를 쓴다는 이유만으로 원문 계좌번호 입력까지 사라진 구조는 아니다.

서버 토큰은 농업 서버가 호출했다는 증거다. `grantRef`는 사용자가 특정 계좌의 특정 목적에 동의했다는 근거다. 토큰 하나로 고용주·근로자의 모든 계좌를 사용할 수는 없다.

참고: [연결 준비](../../farm-api/src/main/java/com/wonday/farm/banking/accountlink/service/WonbankAccountLinkPreparationService.java), [연결 저장](../../farm-api/src/main/java/com/wonday/farm/banking/accountlink/service/WonbankAccountLinkStore.java).

## 7. 근무 완료와 급여 지급은 어떻게 이어지는가

직원이 따로 은행 송금 버튼을 누르는 구조가 아니라, 고용주의 근무 완료 버튼이 급여 지급 시작점이다. 업무 단위는 **근로배정 1건당 1회**이며, 금액은 당시 확정한 `agreedDailyWage`다.

```mermaid
sequenceDiagram
    participant U as 고용주
    participant F as 농업
    participant D as 농업 DB
    participant B as 원뱅킹
    U->>F: 근무 완료
    F->>D: 근무 행 잠금·완료 기록
    F->>D: 급여 READY 생성 후 함께 커밋
    F->>D: 계좌·동의 스냅샷과 선점 저장
    F->>B: 고정 요청으로 급여 지급
    B-->>F: 성공 또는 결과 불명
    F->>D: PAID 또는 CONFIRMING 저장
    F-->>U: 근무 완료 응답
```

첫 트랜잭션에서 근무 완료와 급여 지급 건 생성을 함께 처리한다. 원뱅킹 호출은 그 커밋 이후다. 은행 통신 실패가 이미 완료한 근무를 취소하지 않는다.

`WorkCompletionWithSalaryService`의 연동 활성화 설정은 완료 후 외부 지급 실행 여부를 제어한다. 근무 완료 서비스 자체의 급여 행 생성과 구분해서 읽어야 한다. 기존에 이미 완료된 근무를 재호출한다고 과거 급여를 무조건 소급 생성하지도 않는다.

원본 공고의 일당이 나중에 바뀌어도 지급 금액은 변하면 안 된다. 확정 약정 → 급여 행의 금액 → 은행 요청의 금액이 이어지는 이유다.

읽을 순서: [완료 서비스](../../farm-api/src/main/java/com/wonday/farm/work/service/WorkCompletionService.java) → [급여 생성](../../farm-api/src/main/java/com/wonday/farm/salary/payment/service/SalaryPaymentCreationService.java) → [지급 실행](../../farm-api/src/main/java/com/wonday/farm/salary/payment/service/SalaryPaymentExecutionService.java).

## 8. 급여 상태와 선점

```mermaid
stateDiagram-v2
    [*] --> READY
    READY --> CONFIRMING: 요청 내용·시도·선점 저장
    CONFIRMING --> CONFIRMING: 결과 조회·재확인 예약
    CONFIRMING --> PAID: 은행 성공 확인
    CONFIRMING --> READY: 은행이 이전 시도 차단·다음 번호 허용
    PAID --> [*]
```

`CONFIRMING`은 ‘은행이 반드시 처리 중’이라는 뜻보다 넓다. 농업이 요청을 시작했고 확정 결과를 저장하지 못한 상태다. 요청이 은행에 도달하지 않았을 수도, 은행이 이미 송금했을 수도 있다.

여러 배치·요청이 같은 건을 동시에 처리하지 않도록 시도 번호·`leaseToken`·`leaseUntil`을 저장한다. 선점이 만료되면 다른 작업자가 인계할 수 있고, 이전 작업자의 늦은 응답은 현재 시도와 토큰이 맞지 않으면 반영하지 않는다.

회원과 계좌 잠금은 ID 오름차순으로 통일한다. 잠금 대기 동안 동의가 만료될 수 있으므로 시간을 다시 확인한다. JPA 엔티티도 잠금 후 `refresh`하여 최신 상태로 판정한다.

참고: [준비 서비스](../../farm-api/src/main/java/com/wonday/farm/salary/payment/service/SalaryPaymentPreparationService.java), [계좌 리더](../../farm-api/src/main/java/com/wonday/farm/salary/payment/service/SalaryPaymentAccountReader.java), [급여 엔티티](../../farm-api/src/main/java/com/wonday/farm/salary/payment/entity/SalaryPayment.java).

## 9. 응답 불명일 때 복구하는 정확한 순서

1. 저장된 지급 건을 선점한다.
2. 원뱅킹의 `salary:{workAssignmentId}` 거래를 조회한다.
3. 기존 성공이 있으면 현재 계좌가 해제됐더라도 그 결과를 반영한다.
4. 미발견이면 기존 요청과 현재 농업 계좌·동의가 같은지 확인한다.
5. 같고 유효할 때만 원래 요청을 재전송한다.
6. 해제·만료·교체됐다면 지급 POST 없이 이전 시도 정리 API를 호출한다.
7. 조회 통신 실패는 미발견으로 취급하지 않고 재확인을 예약한다.

이 순서에는 두 가지 서로 다른 목적이 있다. 이미 송금한 돈을 잊지 않는 것과, 해제한 계좌에 새 출금을 시작하지 않는 것이다.

### 사례 A: 은행 성공 뒤 응답 유실

은행은 이미 12만 원을 보냈다. 다음 조회가 성공 거래를 반환하므로 농업은 `PAID`를 저장한다. 중간에 농업 계좌 설정을 지웠더라도 이미 발생한 거래를 지우거나 다시 보내지 않는다.

### 사례 B: 첫 요청 유실 뒤 계좌 해제

첫 POST는 은행에 도달하지 않았다. 사용자는 농업 급여 계좌를 해제했다. 은행의 옛 동의는 아직 유효할 수 있다. 이때 저장된 요청을 바로 재전송하면 해제한 계좌에서 돈이 나간다.

수정한 흐름은 현재 농업 연결이 사용 불가임을 확인하고 먼저 은행의 이전 시도를 정리한다. `RETRY_ALLOWED`라면 다음 번호의 `READY`로 바꾸지만, 유효한 계좌가 준비되지 않으면 새 지급을 보내지 않고 기다린다.

### 사례 C: 원래 요청이 늦게 도착하는 중

조회 404만으로는 이전 요청이 나중에 커밋되지 않는다고 보장할 수 없다. 은행의 시도 정리는 실제 송금과 공통 제어 행을 잠근다. 먼저 성공했다면 `PAID`, 먼저 차단했다면 `RETRY_ALLOWED`를 반환한다. 농업은 이 결과를 받은 뒤에만 새 동의로 넘어간다.

계좌 해제 전에 이미 시작한 거래까지 무조건 취소하거나 환불하는 정책은 아니다. 경합 중 이미 확정된 성공은 보존하고 추가 지급을 막는 방식이다.

## 10. 동의 교체와 트랜잭션 예외를 구분하기

현재 계좌 확인 결과는 `UNCHANGED`, `CHANGED`, `UNAVAILABLE`, `STALE`로 나눈다.

| 결과 | 뜻 | 다음 동작 |
| --- | --- | --- |
| `UNCHANGED` | 요청의 계좌·동의와 현재 유효한 설정이 같음 | 지급 요청 가능 |
| `CHANGED` | 유효한 현재 설정이 다른 계좌나 동의를 가리킴 | 이전 시도 정리 |
| `UNAVAILABLE` | 해제·만료·미설정·부적격 회원 | 이전 시도 정리 후 준비될 때까지 대기 |
| `STALE` | 현재 작업자의 선점이 아님 | 지급·정리 없이 종료 |

예전에는 별도 빈의 `MANDATORY` 리더가 업무 예외를 던지고 바깥에서 catch했다. 하지만 트랜잭션은 이미 rollback-only로 표시되어 종료 시 `UnexpectedRollbackException`이 발생할 수 있었다.

현재 복구용 `findAvailable()`은 예상 가능한 사용 불가 상태를 빈 결과로 반환한다. 실제 DB·잠금 오류까지 빈 결과로 숨기지는 않는다. 새 지급 준비의 엄격한 `read()`와 복구 판단의 `findAvailable()`을 나눈 이유다.

## 11. 콜백 수신함은 왜 따로 처리하는가

은행은 성공 거래의 outbox를 농업의 `/api/internal/wonbank/transaction-events`로 보낸다. 농업은 이벤트 ID와 내용 지문을 확인하고 inbox에 커밋한 후 204를 반환한다.

그 뒤 별도 처리기가 급여 `PAID`와 inbox `PROCESSED`를 같은 트랜잭션으로 저장한다. 중간에 실패하면 둘 다 롤백한다. 은행은 수신 성공을 이미 받았어도 농업 내부 재처리 배치가 다시 반영할 수 있다.

| 상황 | 처리 |
| --- | --- |
| 같은 이벤트 ID·같은 내용 | 기존 수신 결과 재사용 |
| 같은 이벤트 ID·다른 내용 | 충돌 거절 |
| 이미 `PAID`인 동일 거래 | 중복 반영하지 않음 |
| 요청과 다른 금액·계좌 | 지급 완료로 반영하지 않음 |
| 1원 입금 성공 이벤트 | 입금 발생 사실일 뿐 코드 확인 완료로 바꾸지 않음 |

조회 복구와 콜백은 경쟁할 수 있다. 어느 쪽이 먼저 오더라도 같은 거래로 한 번만 완료되도록 엔티티 검증을 공유한다.

참고: [수신 서비스](../../farm-api/src/main/java/com/wonday/farm/banking/callback/service/WonbankCallbackReceiveService.java), [수신함 처리기](../../farm-api/src/main/java/com/wonday/farm/banking/callback/service/WonbankCallbackInboxProcessor.java), [결과 저장소](../../farm-api/src/main/java/com/wonday/farm/salary/payment/service/SalaryPaymentResultStore.java).

## 12. 농업 API 지도

| 기능 | 메서드·경로 | 호출 주체 |
| --- | --- | --- |
| 1원 인증 시작 | `POST /api/me/banking/one-won-verifications` | 농업 로그인 회원 |
| 인증 코드 확인 | `POST /api/me/banking/one-won-verifications/{requestRef}/confirm` | 해당 회원 |
| 현재 인증 조회 | `GET /api/me/banking/one-won-verifications/current` | 해당 회원 |
| 은행 회원 연결 조회 | `GET /api/me/banking/member-link` | 해당 회원 |
| 원뱅킹 급여 계좌 연결 상태 | `GET /api/me/banking/salary-account` | 해당 회원 |
| 급여 계좌 관리 | `GET`, `PUT`, `DELETE /api/me/salary-account` | 고용주·근로자 본인 |
| 근무 완료·급여 시작 | `POST /api/work-assignments/{assignmentId}/completion` | 본인 공고 고용주 |
| 급여 상태 조회 | `GET /api/work-assignments/{assignmentId}/salary-payment` | 해당 고용주·근로자 |
| 은행 결과 수신 | `POST /api/internal/wonbank/transaction-events` | 원뱅킹 서버 |

원뱅킹 동의 생성은 원뱅킹 사용자 API에서 한다. 위 농업 API가 임의로 사용자 동의를 만들어 주는 구조는 아니다.

## 13. 실행 설정을 읽는 법

| 설정 | 의미 |
| --- | --- |
| `FARM_WONBANK_ENABLED` | 농업의 원뱅킹 연동 실행 활성화 |
| `WONBANK_API_BASE_URL` | 농업에서 접근하는 은행 주소. 로컬 기본 8082 |
| `WONBANK_FARM_SERVICE_TOKEN` | 농업 → 원뱅킹 서비스 인증 |
| `FARM_WONBANK_REQUEST_HMAC_KEY` | 인증 요청 지문용 키 |
| `FARM_WONBANK_SALARY_PAYMENT_BACKGROUND_ENABLED` | 급여 신규 지급·복구 배치 활성화 |
| `FARM_WONBANK_CALLBACK_PROCESSING_ENABLED` | 수신함 후속 처리 활성화 |
| `WONBANK_OUTBOX_FARM_CALLBACK_URL` | 원뱅킹에 설정하는 농업 수신 URL |
| `WONBANK_OUTBOX_FARM_CALLBACK_TOKEN` | 은행 → 농업 콜백 인증. 양쪽 값 일치 필요 |

서비스 토큰과 콜백 토큰의 방향을 뒤집지 않는다. `.env`를 수정한 뒤에는 해당 프로세스를 재시작해야 한다. outbox에 `CALLBACK_NOT_CONFIGURED`가 남았던 수동 검증에서도 설정·재시작 후 동일 이벤트가 재시도되어 `PUBLISHED`로 전환됐다.

농업 `salary_payment`의 `PAID`, 은행 `bank_transaction`의 `SUCCEEDED`, 은행 outbox의 `PUBLISHED`, 농업 inbox의 `PROCESSED`는 각각 다른 단계다. 하나만 보고 나머지 처리가 모두 완료됐다고 판단하면 안 된다.

## 14. 공부할 때 따라갈 테스트

| 테스트 | 확인할 질문 |
| --- | --- |
| [인증 시작·복구 MySQL 테스트](../../farm-api/src/test/java/com/wonday/farm/banking/onewon/service/WonbankOneWonStartIntegrationTest.java) | 입금 응답 유실, 만료, 확인 성공 응답 유실을 어떻게 구분하는가? |
| [급여 계좌 리더](../../farm-api/src/test/java/com/wonday/farm/salary/payment/service/SalaryPaymentAccountReaderTest.java) | 잠금 순서·만료 경계·현재 설정을 어떻게 확인하는가? |
| [급여 전체 흐름](../../farm-api/src/test/java/com/wonday/farm/salary/payment/service/SalaryPaymentFlowIntegrationTest.java) | 완료 커밋 후 송금하는가? 해제 후 재전송을 막는가? 저장 실패 후 복구되는가? |
| [근무 완료 HTTP](../../farm-api/src/test/java/com/wonday/farm/work/api/WorkCompletionHttpIntegrationTest.java) | 사용자 요청·동시성·알림 실패 롤백에서도 약정을 보존하는가? |

```bash
cd /Users/yun/Desktop/wonday/farm-api
./gradlew unitTest --tests 'com.wonday.farm.salary.payment.*'
./gradlew integrationTest --tests 'com.wonday.farm.salary.payment.service.SalaryPaymentFlowIntegrationTest'
```

테스트의 미래 근무를 완료할 때는 근무 완료 시계와 급여 생성 시계를 함께 이동해야 한다. 한쪽만 이동하면 ‘급여 생성 시각이 근무 완료보다 과거’가 되어 503을 받는다. 검증을 제거하는 대신 테스트 시계를 동기화한 이유다.

농업 MySQL 흐름 테스트는 은행 클라이언트를 mock으로 대체한다. 은행 실제 잠금·원장 처리는 은행 통합 테스트가 검증하며, 실제 두 서버의 HTTP 연결 검증은 별도 범위다. 문서 작성 중에는 테스트나 운영 요청을 새로 실행하지 않았다.
