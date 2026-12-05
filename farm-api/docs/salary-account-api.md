# 근로자 본인 급여 계좌 관리 API

## 작업 기준과 선행 PR

- 작업 위치: C:\Users\HCB\Desktop\wonday, 브랜치 salary-account.
- 병합 대기 중인 signup 커밋 432477f에서 분기했다. signup의 계좌 V9·암호화·입력 검증을 재사용한다.
- 보험 V2 브랜치와 두 기존 PR은 수정하지 않는다. 이 브랜치에는 보험 V2 변경이 포함되지 않는다.
- signup 병합 전 PR을 만들면 base를 signup으로 두어 계좌 관리 변경만 검토할 수 있다. signup 병합 뒤에는 실제 main의 병합 방식과 차이를 확인한 후 base·브랜치를 정리한다. 자동으로 리베이스·병합·커밋·푸시하지 않는다.
- 회원가입 단계의 기존 선택 계좌 저장 동작은 유지하고, 이번 본인 계좌 관리 API의 접근은 근로자로 제한한다.

## 확정 정책

- 근로자 본인만 사용한다. 회원 ID는 세션의 FarmPrincipal에서 가져온다.
- 현재 DB의 회원 존재·근로자 역할도 확인한다. 고용주·삭제 계정·역할 변경 계정은 거절한다.
- 회원당 현재 계좌 최대 1개, 미등록 허용.
- 은행 코드는 숫자 3자리 문자열, 계좌는 ASCII 하이픈을 제거한 숫자 1~30자리다. 앞자리 0을 보존한다.
- 예금주명은 앞뒤 공백을 제거하고 빈 값·100자 초과를 거절한다.
- PUT의 세 계좌 필드와 version은 모두 필수다. 문자열 필드는 JSON 문자열, version은 0 이상의 JSON 정수만 받는다.
- 마스킹은 5자리 이상이면 마지막 4자리만 표시하고, 4자리 이하면 모두 가린다.
- 오래된 버전의 PUT은 409다. DELETE는 현재 등록된 계좌의 버전이 달라지면 409, 현재 미등록이면 오래된 버전이어도 204다.
- 409 이후에는 GET으로 최신 정보를 확인하고 사용자가 다시 저장해야 한다. 자동 재저장하지 않는다.
- DELETE도 version 누락·형식 오류 등 유효하지 않은 요청은 400이다. 이미 미등록인 경우의 204는 인증·권한·CSRF·입력 검사를 통과한 요청에 적용한다.

## 공통 인증

기존 농업 로그인 세션(FARMSESSION)을 사용한다. 내부 보험용 Bearer 토큰으로 호출하는 경로가 아니다.
PUT·DELETE 직전 GET /api/auth/csrf에서 받은 토큰을 같은 세션의 헤더로 전달한다.
기존 인증·CSRF 처리 순서를 유지하며, 특히 CSRF가 없는 쓰기 요청은 로그인 검사보다 먼저 403이 될 수 있다.
성공 및 컨트롤러 업무 오류 응답에는 Cache-Control: no-store를 적용한다.

## 1. 조회

GET /api/me/salary-account

200 (등록됨):

```json
{
  "registered": true,
  "bankCode": "020",
  "maskedAccountNumber": "********0400",
  "accountHolderName": "TEST WORKER",
  "version": 0
}
```

200 (미등록):

```json
{
  "registered": false,
  "bankCode": null,
  "maskedAccountNumber": null,
  "accountHolderName": null,
  "version": 0
}
```

version은 계좌 등록 여부와 관계없이 제공한다. 기존 V9 계좌도 V10 적용 직후에는 0에서 시작한다.
1자리 번호는 *, 4자리는 ****, 5자리 12345는 *2345다.
번호를 응답에 표시할 때만 서버 내부에서 AES-GCM 인증 복호화·숫자 형식 확인 후 마스킹한다.
복호화한 원문을 반환하거나 로그에 넣지 않는다. 키 불일치·암호문 변조는 503으로 처리한다.
미등록 조회는 계좌 암호화 키 없이도 가능하다.

## 2. 등록·교체

PUT /api/me/salary-account
Content-Type: application/json
X-CSRF-TOKEN: 발급받은 토큰

```json
{
  "bankCode": "020",
  "accountNumber": "1002-0030-0400",
  "accountHolderName": "TEST WORKER",
  "version": 0
}
```

200: 조회와 같은 형식이며 성공한 새 version을 반환한다.
미등록이면 신규 등록, 등록 상태면 전체 계좌 교체다. 마스킹 문자열을 저장 요청으로 보내면 안 된다.
유효한 PUT은 같은 값을 보내더라도 버전을 증가시킨다. 이전 버전으로 재전송한 요청은 409다.
교체 시 created_at을 보존하고 updated_at은 UTC 마이크로초로 갱신한다.

## 3. 해제

DELETE /api/me/salary-account?version=1
X-CSRF-TOKEN: 발급받은 토큰

본문은 사용하지 않는다. version은 조회 당시 버전이다.
성공 시 204이며 응답 본문은 없다. 새 버전이 필요하면 GET으로 다시 조회한다.
등록된 계좌를 해제하면 버전을 증가시킨다. 미등록 상태의 반복 해제는 204이며 버전을 증가시키지 않는다.
해제는 계좌 복호화를 요구하지 않는다. 회원·근무·보험 변경 기록은 삭제하지 않는다.

## 버전과 저장 흐름

SalaryAccountApi → SalaryAccountService → MemberRepository / MemberSalaryAccountRepository → SalaryAccountCrypto

- V10에서 member.salary_account_version BIGINT NOT NULL DEFAULT 0을 추가한다.
- 회원 행은 계좌가 없거나 해제돼도 남으므로 버전이 0으로 되돌아가지 않는다.
- PUT·DELETE는 JPA의 PESSIMISTIC_WRITE로 회원 행을 잠그고 현재 역할·버전을 확인한다.
- 계좌 변경과 회원 버전 증가를 같은 트랜잭션에서 flush한다. 실패하면 함께 롤백하도록 구성했다.
- 최초 등록 경합과 해제 후 재등록도 같은 회원 잠금을 사용한다.
- GET은 REPEATABLE_READ 트랜잭션에서 회원 버전과 계좌를 같은 스냅샷으로 읽도록 구성했다.
- 실제 MySQL 잠금·스냅샷·롤백 동작은 아직 실행 검증하지 않았다.
- V1~V9 파일과 기존 계좌 암호문·기존 회원 정보는 수정하지 않는다. V10은 신규 버전 컬럼만 추가한다.
- 기존 가입·이관 데이터의 키를 새로 생성하거나 교체하지 않는다. 앱 및 회원 매핑을 사용하는 도구는 V10 적용 후 사용한다.

## 실패 응답

```json
{
  "code": "SALARY_ACCOUNT_VERSION_CONFLICT",
  "message": "급여 계좌가 변경되었습니다. 최신 정보를 확인한 뒤 다시 요청해 주세요."
}
```

| HTTP | 코드 | 조건 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | 필수값·형식·버전 오류 |
| 401·403 | 기존 인증·CSRF 처리 | 로그인 필요·CSRF 오류 |
| 403 | WORKER_ROLE_REQUIRED | 고용주·삭제 계정·현재 DB 역할이 근로자가 아님 |
| 409 | SALARY_ACCOUNT_VERSION_CONFLICT | PUT 또는 등록된 계좌 DELETE의 오래된 버전 |
| 415 | Spring 기본 처리 | PUT의 Content-Type이 application/json이 아님 |
| 503 | SERVICE_UNAVAILABLE | 계좌 키·암호문 처리 오류·일시적 DB 장애 |
| 500 | INTERNAL_SERVER_ERROR | 기타 내부 오류 |

Content-Type 415는 컨트롤러 선택 전에 발생할 수 있으므로 code/message 업무 오류 형식을 보장하지 않는다.
오류에 계좌번호·키·암호문·SQL·내부 예외 원문을 포함하지 않는다.

## 검증 상태

구현 및 소스 확인 단계다. 테스트·서버·실제 DB·V10 적용·커밋·푸시는 실행하지 않는다.
기존 FlywayMigrationTests의 적용 버전·개수와 컬럼 기대값은 V10에 맞춰 갱신하지만 실행하지 않는다.
추후 단위 검증에는 근로자·소유자·정규화·마스킹 경계·버전 충돌·미등록 반복 해제·암호문 오류를 포함한다.
실제 Security·CSRF·MySQL 최초 등록 경합·교체/해제 경합·계좌 해제 후 재등록·롤백·스냅샷은 후속 통합 검증 대상이다.

### 작성 후 컴파일 확인

JDK 21·Gradle 9.9.1에서 compileJava compileTestJava --offline --no-daemon 통과: BUILD SUCCESSFUL, 2분 46초. 테스트 태스크는 실행하지 않았고 서버·DB·V10 적용·커밋·푸시도 하지 않았다.
