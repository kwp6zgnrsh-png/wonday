# 보험 V2 근로자 등록정보 확인 API

## 범위

- 최신 main dac094e(보험 V2 호출 준비 PR #21 포함)에서 별도 worker-verification-v2 브랜치로 구현했다.
- signup 커밋 432477f는 signup 브랜치에 보존했다. 테스트 종료 후 V2 변경 9개를 해시 검증해 원래 C:\Users\HCB\Desktop\wonday의 worker-verification-v2 브랜치로 옮겼다.
- 기존 V1 경로·요청·응답·서비스·LEGACY/ENCRYPTED 전환 설정을 유지한다.
- 동의는 보험 서버가 관리한다. 정부기관 인증이 아니라 농업 플랫폼 등록 정보 대조다.

## 요청

`POST /api/internal/insurance/v2/worker-verifications`

기존 `Authorization: Bearer {token}`과 `Content-Type: application/json`을 사용한다.

```json
{
  "name": "TEST WORKER",
  "phone": "010-1234-5678",
  "nationalityType": "FOREIGN",
  "identityNumber": "900101-5000000"
}
```

모두 가상 예시다. 내국인은 nationalityType을 DOMESTIC으로 보낸다.

- 네 필드는 모두 필수 JSON 문자열이다. 숫자·boolean·배열·객체를 문자열로 자동 변환하지 않는다.
- 이름은 원문 최대 100자, 앞뒤 공백 제거, 빈 값·제어 문자 거절. 번역·대소문자 변환은 하지 않는다.
- 전화는 원문 최대 100자, 공백·하이픈 제거 후 ASCII 숫자 10~11자리다.
- 국적은 정확히 DOMESTIC 또는 FOREIGN이다. 번호에서 국적을 추측하지 않는다.
- 식별번호는 원문 최대 100자, 공백·하이픈 제거 후 ASCII 숫자 13자리다. 체크섬·진위는 검사하지 않는다.
- 번호 종류는 국적에 따라 서버가 결정한다. V1의 residentRegistrationNumber만 보내면 V2의 identityNumber가 없으므로 400이다.

## 처리 흐름

1. 기존 ServiceTokenFilter·InsuranceSecurityConfig가 서버 토큰만 인증한다. 브라우저 세션·CSRF를 사용하지 않는다.
2. InsuranceWorkerVerificationV2Api가 WorkerVerificationV2Request를 검증한다.
3. WorkerVerificationV2Service가 정규화·형식을 재확인하고 IdentityCrypto로 HMAC을 계산한다.
4. WorkerVerificationRepository가 WORKER·국적·번호 종류·HMAC·이름·전화를 모두 대조한다.
5. 저장된 암호문이 존재하고 국적이 명시된 계정만 최대 2건 조회한다.
6. 실제 조회된 회원 ID·정규화 이름/전화·국적을 반환한다.

V2는 V1의 FARM_IDENTITY_LOOKUP_MODE와 독립적으로 항상 HMAC 저장 구조를 사용한다. 원문 컬럼을 검색하거나 V1으로 fallback하지 않는다. 정보가 없는 기존 계정은 성공으로 처리하지 않으며, 확인된 이관 또는 후속 가입 데이터가 필요하다. 이번 작업에서는 실제 이관·데이터 입력을 하지 않았다.

## 응답

`200 OK`, `Cache-Control: no-store`:

```json
{
  "workerId": 101,
  "name": "TEST WORKER",
  "phone": "01012345678",
  "nationalityType": "FOREIGN"
}
```

workerId는 농업 회원 ID인 JSON 숫자다. 식별번호·번호 종류·암호문·HMAC·항목별 일치 여부는 반환하지 않는다. 요청과 응답의 toString도 개인정보를 가린다.

기존 InsuranceErrorHandler가 같은 컨트롤러 패키지의 V2에도 적용된다. 오류는 code/message 형태이며 토큰 필터의 no-store 정책도 유지한다.

| HTTP | 코드 | 조건 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | 필수값·문자열·국적·번호 등 입력 오류 |
| 401 | INVALID_SERVICE_TOKEN | 서버 토큰 누락·오류·미설정 |
| 403 | SERVICE_ACCESS_DENIED | API 호출 권한 없음 |
| 404 | WORKER_IDENTITY_NOT_MATCHED | 일치하는 근로자 없음. 고용주·미이관 정보 포함 |
| 409 | WORKER_IDENTITY_AMBIGUOUS | 복수 일치 |
| 503 | SERVICE_UNAVAILABLE | 키 설정 불가·일시적 DB 장애·조회 결과 해석 불가 |
| 500 | INTERNAL_SERVER_ERROR | 기타 내부 오류 |

V8 UNIQUE가 정상 적용된 데이터에서는 복수 HMAC 일치가 제한되지만 계약의 409 방어 분기는 유지한다. 개인정보나 원문 예외를 오류에 붙이지 않는다.

## 설정과 보험 팀 전달 사항

농업 서버는 기존 FARM_API_SERVICE_TOKEN과 기존 FARM_IDENTITY_ENCRYPTION_KEY/FARM_IDENTITY_HMAC_KEY를 사용한다. 기존 IdentityCrypto 설정 정책에 따라 두 키는 서로 다른 32바이트 Base64 값이어야 하며 저장 데이터를 만든 값과 같아야 한다. 실제 키는 코드·PR·보고서·브라우저에 넣지 않는다.

보험 서버는 기존 FARM_API_BASE_URL과 같은 FARM_API_SERVICE_TOKEN을 사용한다. 농업 V2 배포·상호 호출 검증 후 보험 서버의 FARM_WORKER_VERIFICATION_V2_ENABLED=true로 전환한다. 최신 main의 보험 클라이언트는 이 경로·네 요청/응답 필드와 맞으며 V2 오류 시 V1으로 자동 재전송하지 않는다. 보험 코드나 설정은 이번에 변경하지 않았다.

후속 공유 자료는 접속 주소·설정 방법·정보가 갖춰진 가상 내국인/외국인 workerId·성공/불일치 사례다. 실제 키는 별도 보안 경로로 전달한다. 아직 서버·DB를 실행하지 않았으므로 workerId나 연동 성공 사례를 임의로 만들지 않는다.

## 검증 상태

- JDK 21·Gradle 9.9.1의 compileJava compileTestJava --offline --no-daemon 통과: BUILD SUCCESSFUL, 36초.
- 신규·기존 테스트 실행, 서버, DB, 이관, 보험 서버 상호 호출, 커밋·푸시는 하지 않았다.
- 후속 단위 검증: 양쪽 국적·정규화·문자열 강제·잘못된 값·키 오류·조회 인자·0/1/2건·응답/예외 비노출·V1 fallback 없음·매핑·no-store.
- 실제 토큰 체인·세션 격리·Spring 바인딩·MySQL regexp/cast·projection·보험 클라이언트 상호 호출은 후속 통합 검증 대상이다.
- 기존 로그인·공고·좌표·회원 식별정보 테스트 결과를 이 API 성공 근거로 사용하지 않는다.
