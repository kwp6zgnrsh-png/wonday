# PR #133 CI 단위 테스트 4건 재검증

## 결론
테스트 컴파일 성공, 지정한 네 클래스 21개 검사 모두 통과. 새 결함 없음, 관찰 3건.

## 실행 (farm-api에서, Git Bash)
- `./gradlew --no-daemon --offline --console=plain compileTestJava` → 종료 코드 0
- `./gradlew --no-daemon --offline --console=plain unitTest --tests <지정 네 클래스>` → 종료 코드 0
  (네 클래스 이름은 요청과 같음. `--tests`를 네 번 지정)
- 외부 접속을 막으려고 `--offline`을 더했다. JAVA_HOME·PATH는 실행 스크립트 안에서만 지정했다.
- 로그는 줄 끝 공백만 지우고 종료 코드를 덧붙였다.

실제 실행 여부: 첫 명령의 compileTestJava와 두 번째 명령의 unitTest는 실제로 실행됐다.
compileJava는 UP-TO-DATE라 운영 코드는 이번에 다시 컴파일되지 않았다.
두 번째 명령의 compileTestJava도 UP-TO-DATE다(첫 명령에서 이미 컴파일).

| 클래스 | 전체 | 통과 | 실패 | 오류 | 생략 |
|---|---|---|---|---|---|
| ApplicationEntityTest | 7 | 7 | 0 | 0 | 0 |
| MyApplicationsDemoPageTest | 4 | 4 | 0 | 0 | 0 |
| WorkSelectionDemoPageTest | 4 | 4 | 0 | 0 | 0 |
| WorkApplicantRepositoryDeclarationTest | 6 | 6 | 0 | 0 | 0 |

결과 XML은 이 네 개뿐이다(`test-results-xml/`).

## 중점 확인 (변경 내용 대조)
- 기존 단언은 지워지지 않았고 새 계약에 맞게 값만 바뀌거나 늘었다.
- 엔티티: 정확한 허용 집합 비교 유지. withdrawByWorker만 추가.
- 조회 SQL: WITHDRAWN 조합과 일반 미선정의 취소 사유 제외가 각각 검사됨.
  현재 회차·정렬·커서 경계·limit 검사 유지. 실제 SQL 선언과 일치.
- 보안 선언: WORKER GET·POST에 withdrawal 추가. demo 격리·permitAll 금지·CSRF 예외 제외 검사 유지.
- 이것은 글자(선언) 검사다. 실제 보안 필터와 MySQL 동작을 확인한 것이 아니다.

## 새 결함
없음.

## 관찰 (결함으로 세지 않음)
1. 권한 없는 역할의 withdrawal 요청에는 JSON 403 안내(WORKER_ROLE_REQUIRED)가 없다(코드로만 확인).
   SecurityConfig의 403 처리 조건이 목록·상세·history(160행)와 condition-confirmation(142행)만 다룬다.
   withdrawal은 기본 처리기로 넘어간다. 거절 자체는 93~94·118행의 WORKER 제한이 선언한다.
   의도한 것인지 확인이 필요하다.
2. GET 검사는 withdrawal 경로의 403 JSON 처리를 검사하지 않는다. 그래서 관찰 1이 테스트에 드러나지 않는다.
3. Gradle이 farm-api/build의 이전 단위 테스트 XML 2개(ApplicationWithdrawalApiTest·ServiceTest)를
   이번 결과로 바꾸었다. git이 무시하는 빌드 산출물이고, 문서 폴더의 기존 기록은 그대로다.

## 변경 파일
검증자가 수정한 소스·테스트 없음. 이 폴더의 보고서·로그·XML만 새로 만들었다.
git이 무시하는 farm-api/build·.gradle은 빌드로 갱신됐다.

## 상태 보존
`before/`·`after/` 비교, 결과 `after/summary.txt`, 공백 검사 `after/diff-check.txt`.

## 범위
실제 DB·MySQL·Flyway·서버·외부 API, 통합 테스트, 보안 필터 실행, 지정 외 테스트는 하지 않았다.
원격 CI 결과도 확인하지 않았다.
