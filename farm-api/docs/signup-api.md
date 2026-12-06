# 회원가입 API와 본인 조회 국적 응답

## 범위와 기준

- 2026-11-26 최신 main `78d9f9d`에서 `signup` 브랜치를 만들었다.
- `POST /api/auth/signup`과 `GET /api/auth/me`의 국적 응답을 구현한다.
- 기존 로그인·로그아웃·세션·CSRF·BCrypt 검증을 유지한다. 가입은 자동 로그인이 아니다.

## 회원가입 요청

서버 경로: `POST /api/auth/signup`, `Content-Type: application/json`.
먼저 `GET /api/auth/csrf`에서 받은 토큰과 같은 농업 세션 쿠키를 보낸다. 익명 가입에도 CSRF가 필요하다.

```json
{
  "loginId": "worker01",
  "password": "ExamplePass123!",
  "name": "TEST WORKER",
  "phone": "010-1234-5678",
  "role": "WORKER",
  "nationalityType": "FOREIGN",
  "identityNumber": "900101-5000000",
  "salaryAccount": {
    "bankCode": "020",
    "accountNumber": "1002-0030-0400",
    "accountHolderName": "TEST WORKER"
  }
}
```

모든 정보는 가상 예시다. 문자 필드에는 JSON 문자열만 받으며 숫자·boolean을 문자열로 자동 변환하지 않는다.

- `loginId`: 필수, 최대 100자. 기존 로그인 필터와 맞춰 앞뒤 ASCII 공백을 제거하고 저장한다.
- `password`: 공백만 있는 값은 거절한다. 임의 최소 길이·문자 조합 규칙을 추가하지 않고 기존 BCrypt의 UTF-8 72바이트 상한을 적용한다. 비밀번호 자체는 trim하지 않는다.
- `name`: 필수, 최대 100자, 앞뒤 공백만 제거한다. 외국인 이름을 번역하거나 대소문자를 바꾸지 않는다.
- `phone`: 원문 최대 100자. 공백·하이픈 제거 후 ASCII 숫자 10~11자리.
- `role`: 정확히 `WORKER` 또는 `EMPLOYER`. `nationalityType`: 정확히 `DOMESTIC` 또는 `FOREIGN`.
- `identityNumber`: 원문 최대 100자. 공백·하이픈 제거 후 ASCII 숫자 13자리. 체크섬·정부기관 진위 확인은 하지 않는다.
- 식별번호 종류는 서버가 국적에 따라 정한다. 요청으로 회원 ID·해시·식별번호 종류를 받지 않는다.
- `salaryAccount`: 생략 또는 null 허용. 객체를 보내면 세 필드가 모두 필수다.
- `bankCode`: 앞자리 0을 포함하는 숫자 3자리 문자열. 우리은행 `020` 외에도 형식에 맞는 코드를 받으며 실제 은행 코드 목록·계좌 존재·예금주 검증은 하지 않는다.
- 계좌번호: 사용자 합의에 따라 숫자·ASCII 하이픈 입력을 허용하고 하이픈을 제거한 숫자 1~30자리를 암호화한다. 앞자리 0은 유지한다. 공백·다른 문자는 거절하고 원문 길이는 100자까지 받는다. 은행별 하이픈 위치를 추측하거나 강제하지 않는다.
- 예금주명: 필수, 최대 100자, 앞뒤 공백 제거.

## 성공 응답과 로그인 흐름

`201 Created`:

```json
{
  "id": 101,
  "loginId": "worker01",
  "name": "TEST WORKER",
  "role": "WORKER",
  "nationalityType": "FOREIGN"
}
```

번호·계좌·해시·비밀번호는 반환하지 않는다. 서버 발급 `id`가 소유자 식별용 ID다.

1. `GET /api/auth/csrf` → 농업 쿠키·토큰 확보
2. `POST /api/auth/signup` → JSON·동일 쿠키·CSRF 헤더 → 201
3. 기존 `POST /api/auth/login` → `application/json` 본문 `{"loginId":"...","password":"..."}`·동일 쿠키·CSRF 헤더 → 204
4. `GET /api/auth/me` → 로그인 세션으로 조회
5. 로그인 후 쓰기 요청 전에는 CSRF를 다시 조회한다.

가입만 하고 로그인하지 않은 익명 세션의 `/me`는 기존대로 401이다. 이미 로그인했던 세션으로 가입하더라도 새 계정으로 인증을 바꾸지 않는다.

`GET /api/auth/me`의 기존 `id`, `name`, `role`을 유지하고 다음 필드를 추가한다.

```json
{
  "id": 101,
  "name": "TEST WORKER",
  "role": "WORKER",
  "nationalityType": "FOREIGN"
}
```

기존 미이관 계정의 국적은 `null`이다. 국적은 로그인할 때 DB에서 읽어 세션에 보관하므로, 별도 이관 후 이미 로그인한 세션에는 재로그인이 필요하다. 식별번호는 반환하지 않는다.

## 저장·중복·원자성

`SignupApi` → `SignupService` → `MemberRepository` / `IdentityCrypto` → 선택 시 `SalaryAccountCrypto` / `MemberSalaryAccountRepository` 순서다.

- 유효성 검사·필수 키 확인 후 로그인 ID 중복, 새 HMAC 중복, 기존 원문 컬럼의 정규화 번호 중복을 조회한다.
- 신규 회원 ID를 발급한 뒤 `Member.assignIdentity`로 국적·종류·암호문·HMAC을 연결한다. 기존 원문 컬럼에는 신규 번호를 쓰지 않는다.
- 계좌는 회원 ID·은행 코드를 AAD로 결합한 AES-GCM 암호문으로 저장한다. 이름·은행 코드와 생성/수정 시각을 함께 기록한다.
- 하나의 `@Transactional`에서 회원 발급·식별정보 연결·선택 계좌 저장·flush를 수행한다. 중간 실패 시 이번 가입 전체를 롤백하도록 구성했다. 실패한 ID 번호의 공백은 생길 수 있으며 기존 회원이나 계좌를 삭제하지 않는다.
- 사전 조회 뒤 동시 가입은 기존 DB UNIQUE로 보호하고, 제약 이름에 따라 로그인 ID·식별번호 중복 409로 변환한다. 트랜잭션 안에서 실패한 저장을 계속 진행하지 않는다.
- 기존 LEGACY 조회 모드는 변경하지 않는다. 신규 가입 번호는 암호문/HMAC에만 저장하므로 기존 보험 V1이 신규 내국인까지 확인하려면 검토된 이관·조회 전환 후 `ENCRYPTED` 모드를 사용해야 한다. 외국인 V2 확인은 후속 API다.

## 키와 마이그레이션

필수 설정:

- 모든 신규 가입: 기존 `FARM_IDENTITY_ENCRYPTION_KEY`, `FARM_IDENTITY_HMAC_KEY` (서로 다른 32바이트 Base64 키)
- 계좌를 함께 저장할 때: `FARM_SALARY_ACCOUNT_ENCRYPTION_KEY` (별도로 생성한 32바이트 Base64 계좌 키)

키는 실제 서버의 비밀 환경 설정으로 제공하고 저장소·PR·화면·로그에 넣지 않는다. 키를 재시작마다 새로 생성하지 않는다. 이 작업에서는 실제 키나 `.env`를 만들거나 수정하지 않았다.

키를 설정하지 않아도 기존 로그인·공고 기능은 유지한다. 가입에 필요한 키가 없거나 잘못되면 503으로 거절한다. 계좌를 생략하면 계좌 키는 필요 없다.

신규 `V9__add_member_salary_account.sql`:

- `member_id` PK·FK로 회원당 최대 한 계좌
- `bank_code CHAR(3)`, `account_number_ciphertext VARCHAR(256)` (ascii_bin), `account_holder_name VARCHAR(100)`
- `created_at`, `updated_at`: DATETIME(6), 애플리케이션이 UTC로 저장
- 기존 회원 계좌를 자동으로 채우지 않음
- V1~V8과 기존 데이터는 수정하지 않음

## 실패 응답

신규 업무 오류는 `{"code":"...","message":"..."}` 형식이며 입력값·SQL·키·식별번호·계좌번호를 포함하지 않는다.

| HTTP | 코드 | 내용 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | 필수값·문자열 형식·역할·국적·전화·식별번호·계좌·비밀번호 상한 오류 |
| 409 | LOGIN_ID_ALREADY_EXISTS | 로그인 ID 중복 |
| 409 | IDENTITY_ALREADY_EXISTS | 새 HMAC 또는 기존 번호 중복 |
| 503 | SERVICE_UNAVAILABLE | 필수 암호화 설정 오류·일시적 DB 장애 |
| 500 | INTERNAL_SERVER_ERROR | 기타 내부 오류. 원문 예외 비노출 |

`Content-Type`이 `application/json`이 아닌 요청(예: `application/x-www-form-urlencoded`)은 `415 Unsupported Media Type`이다. 이 응답은 컨트롤러 선택 전에 Spring 기본 처리로 만들어지므로 위 `{"code","message"}` 형식이 아니며, 요청은 가입 서비스에 도달하지 않는다. (2026-11-26 독립 검증 D-1 결정: 415 유지)

로그인·권한·CSRF 차단 응답은 기존 Security 처리를 유지한다.

## 검증 상태와 후속 작업

- 기존 `AuthApiTest`의 응답 필드 기대값을 4개로 갱신했다.
- Flyway 기존 단언을 제거하지 않고 V9까지의 버전과 실행 개수(빈 DB 9개, V3 이후 6개)를 갱신했다. 새 계좌 컬럼과 기존 계좌 자동 등록 없음 검증을 추가했지만 실행하지 않았다.
- 가입 단위 검증은 정상 역할·국적·계좌 선택, 문자열 형식·정규화·UTF-8 상한·중복·키 실패, 응답 비노출과 트랜잭션 설정을 확인해야 한다.
- 실제 트랜잭션 롤백·동시 중복·V9 제약·Hibernate 매핑·Security/CSRF·가입 후 로그인 연결은 별도 통합 검증 대상이다. 컴파일 통과를 실행 검증으로 해석하지 않는다.
- 급여 계좌 조회·교체·해제·마스킹 응답과 보험 V2·계좌 조회, 근무 완료, 프론트 연결은 다음 기능이다.

## 파일을 따라가는 요청 흐름

1. 프런트가 JSON 요청과 CSRF 헤더를 만든다. `SecurityConfig`가 기존 CSRF 검사를 적용한다.
2. `SignupApi`가 요청을 받고 `SignupRequest`/`SignupSalaryAccountRequest`가 문자열 형식·필수값을 검사한다.
3. `SignupService`가 정규화·키·중복을 확인하고 같은 트랜잭션에서 처리한다.
4. `MemberRepository`가 회원 ID를 발급한다. `IdentityCrypto`와 `Member.assignIdentity`가 식별정보를 암호화/HMAC으로 연결한다.
5. 계좌가 있으면 `SalaryAccountValidator` → `SalaryAccountCrypto` → `MemberSalaryAccountRepository`가 정규화·암호화·저장을 처리한다.
6. flush와 트랜잭션 완료 후 `SignupResponse`로 201을 반환한다. 입력·중복·설정 오류는 `SignupErrorHandler`가 원문을 숨긴 응답으로 바꾼다.
7. 별도 로그인 요청은 기존 `SecurityConfig`의 로그인 필터 → `FarmUserDetailsService` → `MemberRepository` → BCrypt 검증을 거친다. 성공하면 국적을 포함한 `FarmPrincipal`을 세션에 보관한다.
8. AuthApi의 /me는 세션의 국적을 반환한다. 계좌 관리는 정식 본인 급여 계좌 API를 사용한다.
