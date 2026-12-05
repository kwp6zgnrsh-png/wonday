# 백엔드 확인용 간이화면(demo) 제거 검증 (2026-12-05)

- 검증자: Claude. 제품 코드, 테스트, 문서는 수정하지 않았습니다. 이 기록 폴더만 추가했습니다.
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-remove-backend-demo\wonday` (실제 경로를 확인함)
- 브랜치: `codex/farm-remove-backend-demo`
- HEAD: `a28dbdb3fc99aa82899d7f0db5dd4c575e8ba836` (PR #143 병합)
- MERGE_HEAD 없음, 스테이징 0개
- 다른 worktree에는 접근하지 않았습니다.

## 1. 결론

- **컴파일 성공:** `compileJava`와 `compileTestJava` 모두 종료 코드 0입니다. 강제 재컴파일(`--rerun-tasks`)도 0입니다.
- **단위 테스트:** 선별한 7개 클래스, 48개 테스트가 모두 통과했습니다. 실패·건너뜀은 0입니다.
- **정적 확인:**
  - 정식 인가 규칙 42개는 순서와 내용이 그대로입니다.
  - `anyRequest().denyAll()`, 정식 오류 코드·메시지, no-store, CSRF 예외 분기도 그대로입니다.
  - 제거된 것은 demo 경로 규칙 30개와 demo 전용 오류 분기 3개뿐입니다.
- **결함: 없음.** 다만 실행할 수 없는 demo 안내가 남은 활성 문서 2개(O-1)와 demo 전용으로 쓰이던 운영 메서드 1개(O-2)를 관찰 사항으로 남깁니다.
- **범위 한계:** 정식 API 유지는 **단위 테스트와 정적 확인 범위**로만 확인했습니다. 실제 HTTP, 보안 필터 체인, DB 검증은 하지 않았습니다.

## 2. 미커밋 변경 범위 (작업 전 기록, `before/`)

- `git diff --stat`: 157개 파일, 추가 90줄, 삭제 19,698줄
- **삭제 118개**
  - demo 패키지 Java 94개(main 48, test 46)
  - demo HTML 20개
  - `scripts/demo` 2개(README, SQL)
  - 문서 2개(`farm-api/docs/work-selection-demo.md`, `user-web/docs/demo-data-guide.md`)
- **수정 39개**
  - `SecurityConfig.java`, `build.gradle`
  - 테스트 6개(`WorkAssignmentCompletionResponseTest`, `WorkAssignmentWorkGroupTest`, `AuthApiTests`, `InsuranceSalaryAccount*` 3개)
  - 문서 30개
  - `user-web/src/domains/farm/model/farmSignupForm.ts`(주석 1줄만)
- **미추적 1개:** `farm-api/docs/backend-demo-removal.md`
- 전체 목록: `before/status-full.txt`, `before/diffstat.txt`

## 3. 실행 명령과 결과

모두 `farm-api`에서 실행했고, `JAVA_HOME=C:\Users\HCB\Desktop\woori-workspace\00.sw\jdk-21.0.12.1+1`입니다. 명령 원문은 `logs/*.cmd`, 출력은 `logs/*.log`(마지막 줄에 종료 코드)에 있습니다.

| 실행 | 명령 | 종료 코드 | 결과 |
|---|---|---|---|
| compile | `.\gradlew.bat --offline --no-daemon --console=plain compileJava compileTestJava` | 0 | 성공. `compileJava`가 UP-TO-DATE로 표시돼, 다음 실행으로 강제 재컴파일함 |
| compile-rerun | 위 명령 + `--rerun-tasks` | 0 | 성공. 3개 작업 모두 실제 실행됨. 경고는 기존 deprecation·unchecked Note뿐(`PreferenceApi`, `JobSearchRequestSizeHttpTest`) |
| unit-run1-modified | `.\gradlew.bat --offline --no-daemon --console=plain unitTest --tests com.wonday.farm.insurance.service.WorkAssignmentCompletionResponseTest --tests com.wonday.farm.insurance.service.WorkAssignmentWorkGroupTest` | 0 | 13/13 통과 |
| unit-run2-securityconfig-source | `... unitTest --tests com.wonday.farm.auth.JobPostingOptionsSecurityDeclarationTest --tests com.wonday.farm.favorite.FavoriteApiTest --tests com.wonday.farm.insurance.status.InsuranceStatusConfigTest --tests com.wonday.farm.preferences.PreferenceApiTest --tests com.wonday.farm.work.api.PostingApplicantGroupApiTest` | 0 | 35/35 통과 |

- 재컴파일 후 `build/classes`에 `farm/demo` 클래스는 0개입니다.
- Gradle 배포본은 이미 로컬에 있어 `--offline`으로 실행됐습니다. 이전 시도의 네트워크 제한 문제는 이번에는 발생하지 않았습니다.

### 클래스별 건수 (JUnit XML: `test-results/`)

| 실행 | 클래스 | 실행 | 통과 | 실패 | 오류 | 건너뜀 |
|---|---|---|---|---|---|---|
| run1 | WorkAssignmentCompletionResponseTest (서비스 매핑 7 + JSON 응답 2) | 9 | 9 | 0 | 0 | 0 |
| run1 | WorkAssignmentWorkGroupTest (보험 상세) | 4 | 4 | 0 | 0 | 0 |
| run2 | JobPostingOptionsSecurityDeclarationTest | 2 | 2 | 0 | 0 | 0 |
| run2 | FavoriteApiTest | 11 | 11 | 0 | 0 | 0 |
| run2 | InsuranceStatusConfigTest | 5 | 5 | 0 | 0 | 0 |
| run2 | PreferenceApiTest | 10 | 10 | 0 | 0 | 0 |
| run2 | PostingApplicantGroupApiTest | 7 | 7 | 0 | 0 | 0 |

**run2를 고른 근거:**
- 테스트 소스 중 `SecurityConfig`를 언급하는 파일은 14개입니다.
- 이 가운데 `SecurityConfig.java`를 실제로 읽어 선언을 검사하는 파일은 위 5개뿐입니다. 나머지 9개는 주석에서만 언급합니다.
- 5개 모두 `@Tag`·Spring 컨텍스트·DB가 없는 단위 테스트입니다.
- 실제 보안 체인을 쓰는 `AuthApiTests`와 `InsuranceSalaryAccount*HttpTests`는 `@Tag("integration")` + MySQL Testcontainers라서 실행하지 않았습니다.

## 4. 수정된 두 테스트의 약화 여부

### WorkAssignmentCompletionResponseTest (9개 → 9개)

- 제거된 것:
  - demo 컨트롤러로 만든 MockMvc와 근로자 SecurityContext 준비
  - `demoBody()`, 두 JSON 테스트 반복문에서 `demoBody()` 항목
- 유지된 것:
  - **서비스 매핑 7개**는 diff가 없습니다(완료 시각 +09:00 변환·마이크로초, 미완료 null, completedBy 성분 없음, 좌표·휴게, 필수 정보 누락 503, findOwned만 호출, 반쪽 완료 특성화).
  - JSON 2개는 보험 응답에 대해 같은 단언을 그대로 수행합니다. completedAt 키 존재·null, completedBy 없음, 완료 값 문자열이 그대로입니다.
- **판단:** 정식(보험) API 검사는 약화되지 않았습니다. 사라진 것은 삭제된 demo 엔드포인트에 대한 검사뿐입니다.

### WorkAssignmentWorkGroupTest (5개 → 4개)

- 제거된 것: `Demo.sameResult` 1개. demo 상세의 저장값·기존 null과, demo 응답이 보험 응답과 같은지를 검사하던 테스트입니다.
- 유지된 것(diff 없음): 보험 상세 4개
  - 저장값 반환, 현재 공고 값 미사용, 소유자 두 ID 조회
  - 기존 null → 200, JSON `agreedWorkGroupId: null` 키
  - 다른 필수 정보 누락 503
  - 다른 근로자 404(소유자 오류)
- **판단:** 기존 null 호환성과 소유자 오류 검사는 보험 경로에서 그대로 유지됩니다. 약화 없음.

## 5. 정적 확인 결과

| 항목 | 결과 | 근거 |
|---|---|---|
| 삭제한 Java 클래스·HTML·fixture 경로를 운영 코드가 참조하지 않음 | 확인 | 컴파일 성공. `src/main`의 "demo" 문자열은 `DemoApi`, `WorkChangeRecorder` 주석 1줄, V2 마이그레이션 주석뿐. `src/main/resources/application.yaml`에 farm-demo 설정 없음. `user-web/src`에 `/demo/` 호출 없음 |
| 삭제된 테스트가 정식 API만 검사하던 것은 아닌지 | 확인 | 삭제된 테스트 46개 모두 HEAD 기준 Demo 클래스 또는 `/demo/` 경로를 참조함 |
| 정식 인가 규칙 유지 | 확인 | `static/security-compare.txt`: HEAD 72개 중 demo 30개 제외 42개 = 현재 42개, 순서·내용 동일. `anyRequest().denyAll()` 동일 |
| 오류 코드·no-store·CSRF 예외 분기 유지 | 확인 | demo를 뺀 문자열(경로 패턴·오류 JSON)이 순서·내용 모두 같음. 줄어든 3개 분기(no-store 14→11, `instanceof CsrfException` 17→14, FORBIDDEN 19→16)는 모두 demo 전용 조건 분기였음(work-selection fixtures, my-applications fixtures, employer work-assignments) |
| 혼합 분기 | 확인 | 정식 경로와 demo 경로를 함께 묶었던 분기 7개(지원자 조회, 지원 POST, 개인 취소, 변경 사유, 모집 마감, 날짜 전체 취소, 조기 종료)는 demo 조건만 빠지고 정식 조건·메서드·응답은 그대로 |
| accessDeniedHandler 이후(LoginRequestFilter, formLogin, logout) | 동일 | 공백을 제거하고 비교. CSRF는 별도 설정 없이 Spring 기본값이며 변경 없음 |
| 제거된 `Environment` 인자 | 영향 없음 | farm-demo 프로필 분기에만 쓰였음 |
| DemoApi 루트 상태 응답 | 보존 | `DemoApi.java`(`GET /` → "플랫폼 API 실행 중")와 `DemoApiTest` 변경 없음. `/`는 permitAll 유지 |
| 이름에 Demo가 있는 실제 사용 기능 | 보존 | `user-web`의 `DemoSmsVerification`·`DemoAccountVerification`, insurance-api의 `AdminDemo*`, admin-web의 `src/demo/*`는 변경 없음 |
| 프런트 변경 | 주석만 | `farmSignupForm.ts`는 주석 1줄만 바뀜. 은행 목록은 그대로 |
| H2 의존성 필요 여부 | 불필요 | `src/`에서 `jdbc:h2`·`org.h2`·`h2database` 참조 0건. `src/test/resources` 없음. 통합 테스트는 `MySqlTestDatabase`(Testcontainers) 사용. 컴파일과 단위 테스트가 H2 없이 성공 |
| 삭제 경로 거절 검증 테스트 4개 | 소스 확인·컴파일 성공, 실행 안 함 | 아래 참고 |
| 활성 문서의 삭제 파일 링크 | 없음 | 삭제 파일 이름(README.md 제외 117개)으로 `*.md`를 검색(검증 기록·개발 로그 제외). 결과 0건 |
| 실행할 수 없는 demo 안내 | **2개 문서에 남음 (O-1)** | 아래 6절 |
| `git diff --check` | 종료 코드 0 | |

**삭제 경로 거절 검증 테스트 (모두 `@Tag("integration")` + MySQL, 실행 안 함):**
- `AuthApiTests.removedDemoPageIsNotServed`: 익명 `GET /demo/login` → 401 단언 유지(이름만 바뀜)
- `InsuranceSalaryAccountNoTokenHttpTests.removedDemoRoutesRemainDenied`
  - 로그인한 근로자의 demo 화면·API → 403, no-store, 응답 본문에 계좌 정보 없음
  - 없어진 클래스의 bean 부재 단언만 빠짐(클래스 삭제로 참조 불가)
- `InsuranceSalaryAccountSecurityHttpTests`
  - farm-demo 프로필을 `insurance-salary-security-test`로 바꿈. NoToken 테스트와 같은 이름이며, 이 이름의 설정 파일은 없음(관찰 O-3)
  - demo 기능 동작 테스트 3개와, 서비스 토큰 401 목록의 demo API 항목을 삭제함
  - 정식 경로 `/api/auth/me`, `/api/me/salary-account`의 토큰 거절 단언은 유지
- `InsuranceSalaryAccountHttpSupport`: FARM_DEMO 비밀번호 속성 2개 삭제, 경로 상수 이름만 `REMOVED_*`로 바꿈

## 6. 결함과 관찰

**결함: 없음.**

관찰:

- **O-1. 이번에 수정되지 않은 활성 문서에 실행할 수 없는 demo 안내가 남음**
  - `farm-api/docs/farm-insurance-guide.md` 78행: "기존 demo/login 또는 프런트에서 근로자로 로그인한다." `/demo/login`은 이제 거절됩니다.
  - `farm-api/docs/insurance-integration-api.md` 58~64행, 135행: "기본 데모 근로자", `login_id = 'demo-worker'` 계정에 가상 정보를 넣는 SQL.
    - 시연 계정은 더 이상 자동 생성되지 않으므로, 새 환경에서는 대상 행이 없습니다.
    - 기존 DB에 남은 계정에는 여전히 적용될 수 있습니다.
  - 그 밖에 수정된 문서에 남은 "demo HTML·스크립트 구문 검사 통과" 같은 문장(change-04 142행, job-work-group 108행, work-02 152행, user-web farm-job-list 115행)은 과거 검증 기록이라 실행 안내가 아닙니다.
- **O-2. demo에서만 쓰던 운영 메서드가 남음**
  - `WorkChangeRecorder.recordValidatedChange`(114행 주석: "내부 시연·검증된 변경 저장용")는 HEAD에서 demo 코드 6곳이 호출했습니다. 지금 `src/main`에는 호출자가 없습니다(테스트 3개 파일에서만 참조).
  - 61행 주석의 "기존 demo 준비·조기 종료 저장 경로"도 지금은 맞지 않는 설명입니다.
  - 동작에는 영향이 없습니다. 정리할지는 작성자가 판단할 일입니다.
  - 같은 방식으로 HEAD demo main 코드가 호출한 메서드 198개를 검사했는데, 호출자가 사라진 public 메서드는 이것 하나였습니다.
- **O-3.** `InsuranceSalaryAccountSecurityHttpTests`의 새 프로필 이름 `insurance-salary-security-test`에는 대응하는 설정 파일이 없어, 사실상 이름표 역할만 합니다. NoToken 테스트와 같은 값이라 컨텍스트를 공유할 수 있습니다. 문제는 아닙니다.
- **O-4.** 로컬에 빈 폴더가 남아 있습니다: `src/main/java/.../farm/demo/*`, `src/test/java/.../farm/demo/*`, `src/main/resources/demo`, `scripts/demo`. 파일은 0개이고 Git·빌드에는 영향이 없습니다.

## 7. Git 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-remove-backend-demo | 같음 |
| HEAD | a28dbdb3fc99… | 같음 |
| MERGE_HEAD | 없음 | 없음 |
| 스테이징 | 0개 | 0개 |
| 인덱스 해시 | b22e93023176… | 같음 |
| 상태(삭제 118, 수정 39, 미추적 1) | 기록 | 같음 + 이 기록 폴더 |
| 파일 내용 해시 | 기록 | 변경 0개 (`after/changed-files.txt` 비어 있음) |

- Gradle 실행으로 Git이 무시하는 `farm-api/build/`(클래스, 테스트 결과, 보고서)가 다시 만들어졌습니다. 소스와 추적 파일은 바뀌지 않았습니다.
- git add, 커밋, 푸시, 병합, 브랜치 변경, 의존성 설치·업데이트, DB·Docker·서버 기동, 마이그레이션은 하지 않았습니다.

## 8. 검증하지 않은 것

- 통합 테스트(`AuthApiTests`, `InsuranceSalaryAccount*HttpTests` 등), 전체 `unitTest`, 전체 테스트
- 실제 HTTP 요청, Spring Security 필터 체인 동작, CSRF 토큰 처리, 세션·서버 토큰 분리의 실행 확인
  - 정식 API 유지는 단위 테스트와 소스 비교로만 확인했습니다.
- 삭제된 경로의 실제 401/403 응답(테스트 소스만 확인)
- DB, 마이그레이션, 기존 시연 계정·데이터 상태
- 프런트(user-web) 테스트·빌드, 실제 브라우저 화면
- insurance-api 모듈

## 9. 생성한 파일

이 폴더(`farm-api/docs/verification/2026-12-05-backend-demo-removal/`) 안:

- `RECHECK_REPORT.md`
- `before/`: `git.txt`, `status.txt`, `status-full.txt`, `diffstat.txt`, `hashes.txt`
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`
- `logs/`
  - `compile.cmd`, `compile.log`
  - `compile-rerun.cmd`, `compile-rerun.log`
  - `unit-run1-modified.cmd`, `unit-run1-modified.log`
  - `unit-run2-securityconfig-source.cmd`, `unit-run2-securityconfig-source.log`
- `static/security-compare.txt`
- `test-results/unit-run1-modified/`: JUnit XML 3개
- `test-results/unit-run2-securityconfig-source/`: JUnit XML 5개

모든 기록 파일의 줄 끝 공백과 마지막 빈 줄을 정리했습니다.
