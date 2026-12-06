# 보험 로그인 API

`POST /api/auth/login`은 JSON 문자열 `loginId`·`password`를 받는다. 사용자 웹은 기존 프록시 주소 `/api/insurance/auth/login`을 사용한다.

```json
{"loginId":"worker01","password":"입력한 비밀번호"}
```

1. `GET /api/auth/csrf`로 세션 쿠키와 `headerName`·`token`을 받는다.
2. 쿠키와 CSRF 헤더를 포함해 `Content-Type: application/json`으로 로그인한다. `charset=UTF-8`도 허용한다.
3. 성공 시 세션 ID와 CSRF 토큰을 교체하고 인증을 서버 세션에 저장한다. `GET /api/auth/me`로 실제 회원·역할을 확인한다.
4. 변경 요청이나 로그아웃 전에는 새 CSRF 토큰을 조회한다. `POST /api/auth/logout`은 현재 세션을 종료한다.

| 결과 | 상태 |
| --- | --- |
| 로그인 성공·로그아웃 성공 | 204, 본문 없음 |
| 잘못된 자격 증명·UTF-8 비밀번호 72바이트 초과 | 401 |
| 내부 계정 조회 장애 | 401, 서버에 비식별 진단 ERROR 로그 |
| JSON 구문·필수값·필드 타입 오류, 로그인ID 100자 초과, URL 쿼리 포함 | 400 |
| 폼 등 비JSON 본문·Content-Type 누락 | 415 |
| CSRF 누락·유효하지 않은 토큰 | 403 |

두 필드는 문자열만 허용한다. 숫자·불리언은 문자열로 바꾸지 않는다. 로그인ID의 앞뒤 공백만 제거하고 비밀번호의 공백·한글·특수문자는 그대로 검증한다. BCrypt와 기존 계정·역할·INSURANCESESSION 쿠키는 유지한다.

내부 인증 서비스 장애는 `LOGIN_AUTHENTICATION_SERVICE_FAILURE`와 예외·원인 타입만 ERROR로 기록한다. 자격 증명·원시 예외 메시지·스택은 기록하지 않고, 일반적인 비밀번호 불일치는 이 장애 로그에 넣지 않는다.

공개 관리자·합성 시연 세션의 `/api/auth/admin-demo-session` 경로와 설정·권한 검사는 유지한다. 정상 관리자 비밀번호 로그인도 같은 JSON 경로를 사용한다. 내부 도농 서비스 토큰 인증은 별도 보안 체인이다.

보험 서버와 사용자 웹을 함께 배포한다. 기존 폼으로 호출하는 클라이언트·스크립트는 JSON으로 바꿔야 한다. DB 마이그레이션·수동 SQL·새 환경변수·프록시 설정은 필요하지 않다.

## 검증

`JsonLoginSecurityTests`는 실제 보안 필터 체인·DaoAuthenticationProvider·BCrypt를 사용하는 DB 없는 MVC 검사다. 기본 보험 `test` 작업과 PR CI에 포함된다.

```shell
./gradlew test --tests com.wonday.insurance.member.JsonLoginSecurityTests
```

JSON 타입 거절, 일반 회원·관리자 역할, 세션/CSRF 교체, 로그인 실패·조회 장애의 인증 미저장과 로그아웃을 확인한다. 기존 관리자 세션 및 로그인 단위 검사와 함께 실행하고, 실제 배포·외부 연동 검증과 구분한다.
