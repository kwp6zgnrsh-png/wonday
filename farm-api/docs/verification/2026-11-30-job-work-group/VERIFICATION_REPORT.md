# 작업군 API·farm-demo 변경 단위 테스트 검증 보고서

- 작성일: 2026-11-30
- 검증자: 독립 검증. 운영 코드는 수정하지 않았습니다.
- 참고 문서: `farm-api/docs/job-work-group-api.md`

## 1. 작업 기준

- 저장소 `C:\Users\HCB\Desktop\wonday`, 실행 폴더 `farm-api`
- 브랜치: `job-work-group`(확인 후 진행)
- HEAD: `9f27ed2`. 검증은 커밋되지 않은 작업 파일 기준입니다.
- 작업자의 미커밋 변경:
  - 수정: 운영 Java 31개, demo HTML 5개, `README.md`, 기존 테스트 26개(이 중 `WorkSelectionApiTest`는 검증자도 4장대로 한 줄 갱신)
  - 신규: `WorkGroupUpdateApi`, `UpdateWorkGroupRequest`, `UpdatedWorkGroupResponse`, `WorkGroupUpdateErrorHandler`, `StrictWorkGroupDeserializer`, `WorkGroupUpdateService`, `WorkGroupValidator`, `V16__add_work_group.sql`, `farm-job-work-group.html`, 문서
  - 모두 보존했습니다.
- 다른 작업의 파일(저장소 루트의 미추적 파일, `farm-api/docs`의 다른 검증 자료, 다른 worktree)은 건드리지 않았습니다.
- 커밋·푸시·병합·PR 생성은 하지 않았습니다.
- `.env`, 암호화 키, 비밀번호, 토큰은 읽거나 출력하지 않았습니다.

## 2. 실행한 명령과 결과

### 2.1 Java 1차 실행 (새 테스트 + 영향 받은 기존 단위 테스트)

```
cd farm-api
JAVA_HOME=C:\Users\HCB\Desktop\woori-workspace\00.sw\jdk-21.0.12.1+1
./gradlew unitTest --tests *.<클래스> … --offline --no-daemon
```

정확한 `--tests` 목록 55개는 `java-run1.txt` 둘째 줄에 있습니다.

- **새 클래스 10개:** `WorkGroupValidatorTest`, `WorkGroupRequestJsonTest`, `JobPostingWorkGroupServiceTest`, `WorkGroupUpdateServiceTest`, `WorkGroupUpdateApiTest`, `JobPostingWorkGroupApiTest`, `WorkSelectionWorkGroupTest`, `ApplicationConditionMapperWorkGroupTest`, `WorkAssignmentWorkGroupTest`, `JobWorkGroupDemoPageTest`
- **기존 클래스 45개:** 작업자가 수정한 단위 테스트 전부와, 이번에 바뀐 운영 코드를 다루는 기존 단위 테스트
  - application: `ApplicationConditionMapperTest`, `ConditionConfirmationServiceTest`, `ConditionConfirmationApiTest`, `ConditionConfirmationMapperTest`, `MyApplicationQueryServiceTest`, `MyApplicationApiTest`
  - demo: `DemoWorkAssignmentApiTest`, `DemoWorkCancellationAllFixtureServiceTest`, `DemoWorkCancellationFixtureServiceTest`, `DemoWorkApplicantFixtureServiceTest`, `DemoJobApplicationServiceTest`, `DemoMyApplicationFixtureServiceTest`, `DemoWorkChangeReasonFixtureServiceTest`, `DemoWorkEarlyEndFixtureServiceTest`, `DemoWorkSelectionFixtureServiceTest`, `AuthDemoPageTest`, `JobLocationDemoPageTest`, `MyApplicationsDemoPageTest`, `WorkApplicantsDemoPageTest`, `WorkSelectionDemoPageTest`
  - insurance: `InsuranceIntegrationApiTest`, `WorkAssignmentCompletionResponseTest`, `WorkAssignmentQueryServiceTest`, `WorkAssignmentCoordinatesTest`
  - job: `JobLocationApiTest`, `WorkerJobPostingApiTest`, `JobPostingApiTest`, `MyJobPostingApiTest`, `CreateJobPostingRequestJsonNotationTest`, `CreateJobPostingRequestJsonTest`, `CreateJobPostingRequestValidationTest`, `JobLocationRequestTest`, `JobLocationQueryTest`, `JobLocationServiceTest`, `JobPostingQueryServiceMissingCountsTest`, `JobPostingQueryServiceTest`, `JobPostingServiceTest`, `WorkerJobPostingQueryServiceTest`, `WorkLocationTinyExponentTest`
  - work: `WorkSelectionApiTest`, `WorkSelectionServiceTest`, `SelectionTermsTest`, `WorkApplicantQueryServiceTest`, `WorkApplicantApiTest`, `WorkSelectionQueryResponsesTest`
- **제외:** 지정한 클래스에 `@Tag("integration")`이 없음을 확인했습니다. 다음 통합 테스트는 실행하지 않았습니다.
  - `FlywayMigrationTests`, `DemoJobApplicationHistoryMySqlTests`, `JobPostingHttpTests`, `JobPostingRollbackTests`, `DemoProfileTests`, 보안 HTTP 테스트
  - 무필터 `unitTest`·`test`·`fullTest`·`integrationTest`도 실행하지 않았습니다.

| 실행 | 실행 | 성공 | 실패 | 제외(skipped) | 종료 코드 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Java 1차(55개 클래스) | 1243 | 1242 | 1 | 0 | 1 |
| Java 2차(`WorkSelectionApiTest`만 재실행) | 25 | 25 | 0 | 0 | 0 |

- 두 실행은 합산하지 않았습니다.
- 1차 실패 1건은 기존 테스트의 기대값이 신규 계약과 달라진 경우입니다(4장). 기대값을 갱신한 뒤 그 클래스만 다시 실행했습니다.
- 1차의 클래스별 XML은 2차 실행이 같은 결과 폴더를 덮어써서 남아 있지 않습니다. 남은 근거는 다음과 같습니다.
  - Gradle 출력의 총계: `1243 tests completed, 1 failed`(`java-run1.txt`)
  - 실패 클래스 XML 사본: `java-run1-failure.txt`. 그 클래스는 25건 중 실패 1건이었습니다.
- 2차 결과 XML 경로는 `farm-api/build/test-results/unitTest/TEST-com.wonday.farm.work.api.WorkSelectionApiTest.xml`입니다. HTML 보고서는 문서 폴더에 복사하지 않았습니다.

### 2.2 Node (farm-demo 작업군 화면)

```
cd farm-api
node --test --test-reporter=spec docs/verification/2026-11-30-job-work-group/farm-job-work-group.test.mjs
```

| 실행 | 실행 | 성공 | 실패 | 제외 | 종료 코드 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Node 1회 | 23 | 23 | 0 | 0 | 0 |

Node v26.13.1입니다. 로그는 `node-run.txt`입니다.

### 2.3 개발 중 실행 (정식 결과 아님, 합산하지 않음)

- 새 Java 클래스 9개(`JobPostingWorkGroupApiTest` 추가 전)를 한 번 실행했습니다. 169건 모두 통과했습니다.
- Node 파일을 한 번 실행했습니다. 23건 모두 통과했습니다.
- 수정이 필요한 테스트 코드 버그는 없었습니다. `JobPostingWorkGroupApiTest`는 작성 중 import 정리만 하고 정식 1차 실행에 포함했습니다.

## 3. 검증 항목별 결과

### 3.1 등록 입력 검증과 저장 — 테스트로 확인

- **여섯 허용값:**
  - `WorkGroupValidator.VALUES`와 정규식은 정확히 여섯 값입니다.
  - JSON 역직렬화, Bean Validation, 서비스 저장, POST 201(standalone MockMvc) 모두 통과합니다.
- **누락·null·빈 문자열·공백·소문자·앞뒤 공백·허용값 외:**
  - Bean Validation에서 `workGroupId` 위반이 납니다.
  - POST는 400 `INVALID_JOB_POSTING`(field=workGroupId)이고, 서비스는 호출되지 않습니다.
  - 값은 보정 없이 그대로 읽힙니다(앞뒤 공백·소문자 유지 후 거절).
- **숫자·boolean·배열·객체:**
  - 역직렬화 단계에서 거절됩니다. POST는 400 `INVALID_REQUEST_BODY`입니다.
  - 작업군 수정 요청에서도 같습니다.
- **요청값 그대로 저장:** 저장된 공고에 요청한 작업군이 그대로 들어갑니다. `cropCode`·`workTypeCode`·좌표·작업지·시간대는 요청값을 유지하고, 같은 코드라도 요청 작업군이 저장됩니다(추론 없음).
- **서비스 직접 호출:** 잘못된 작업군은 `JobPostingException INVALID_WORK_GROUP`이고, 공고·일정 저장이 없습니다. `JobPosting.updateWorkGroup`도 같은 규칙으로 거절하고 기존 값을 유지합니다.

### 3.2 공고 조회 — 테스트로 확인

- **조회 결과:**
  - 고용주 본인 목록(`JobPostingQueryService.findMine`)은 저장된 값을 반환합니다.
  - 근로자 목록·상세(`WorkerJobPostingQueryService.list/detail`)도 같은 값을 반환합니다.
  - 기존 공고의 null은 null로 반환하고 JSON에 `"workGroupId":null`이 있습니다.
- **조회 중 저장 없음:** 공고·일정 저장 호출이 없고, 엔티티의 null도 그대로입니다.
- **개인정보 비노출:**
  - 직렬화 JSON에 고용주 loginId·비밀번호 해시·이름과 `employer` 키가 없습니다.
  - 기존 필드 목록 단언(`WorkerJobPostingApiTest`·`JobPostingQueryServiceTest` 등)은 `workGroupId` 하나만 추가된 형태로 통과했습니다.

### 3.3 작업군 수정 API의 권한·입력 — 테스트로 확인(standalone MockMvc·서비스 mock)

- **권한·공고:**
  - 고용주 회원 없음·근로자는 `AccessDeniedException`이고, 공고 잠금 조회가 없습니다. API는 403 `EMPLOYER_ROLE_REQUIRED`입니다.
  - 타인·없는 공고는 404 `JOB_POSTING_NOT_FOUND`이고, 일정 조회가 없습니다.
- **잘못된 요청:**
  - 공고 ID 0·음수는 400 `INVALID_REQUEST`(jobPostingId)입니다. 숫자가 아닌 경로·JSON이 아닌 Content-Type·깨진 JSON·빈 본문은 400 `INVALID_REQUEST_BODY`입니다.
  - 본문 Bean Validation: 작업군 오류는 `workGroupId`, `expectedSchedules` 누락·빈 목록은 `expectedSchedules`, 0·음수 ID·버전은 `expectedSchedules[0].workScheduleId`·`termsVersion` 필드로 400입니다. null 요소는 `expectedSchedules[0]…` 경로입니다.
  - 서비스 직접 호출: 빈 목록·null 목록·null 요소·ID/버전 null·0·음수·중복 ID는 400 `INVALID_EXPECTED_SCHEDULES`(expectedSchedules)입니다.
- **버전 확인:**
  - 일정 누락·다른 ID 추가·개수 초과·버전 불일치는 전체 409 `SCHEDULE_VERSION_CONFLICT`이고, 변경이 없습니다.
  - 모집 취소 일정을 목록에서 빼도 409입니다. 확인 목록은 공고 전체 일정 기준입니다.
- **오류 응답 형식:** 모든 오류 응답 JSON 키는 정확히 `code`·`message`·`field`입니다.
  - 서비스의 409 코드 6종과 404 메시지를 그대로 전달합니다.
  - 제약 위반·잠금 실패는 409 `WORK_GROUP_UPDATE_CONFLICT`이고, 제약 이름 등 원문은 노출되지 않습니다.
- standalone MockMvc는 principal을 직접 넣습니다. 따라서 실제 Security 체인의 익명 401·근로자 403·CSRF는 입증하지 않았습니다(7장).

### 3.4 실제 변경과 같은 내용 재요청 — 테스트로 확인(저장소 mock·고정 Clock)

- **조회 순서:** 회원 → 공고 잠금 조회(`findOwnedForUpdate`) → 일정 잠금 조회(`findAllForWorkGroupUpdate`) → 이력 저장 순서를 `inOrder`로 확인했습니다.
- **다른 작업군:**
  - `changed=true`와 새 값을 반환하고, 대상 일정 버전이 각각 +1 됩니다.
  - 일정 ID·상태·날짜·시각·작목 코드는 유지됩니다.
- **같은 작업군(최신 버전):** 200 `changed=false`입니다. 버전·이력 저장이 없고, 확정 근무가 있거나 이미 시작했어도 같습니다.
- **같은 작업군(오래된 버전):** `SCHEDULE_VERSION_CONFLICT`가 먼저 납니다.
- **상태와 범위:**
  - OPEN·PAUSED·CLOSED 날짜는 변경 대상이고 상태는 그대로입니다(모집 자동 재개 없음).
  - 서비스에는 지원·약정 저장소가 주입되지 않습니다. 따라서 지원 ID·약정은 이 서비스가 바꿀 수 없는 구조입니다(생성자 확인).
- **경계:**
  - 버전 상한(`Integer.MAX_VALUE`)은 409 `SCHEDULE_VERSION_EXHAUSTED`이고, 다른 날짜도 변경이 없습니다.
  - 시간대 null·빈 값·잘못된 값은 409 `TIME_ZONE_UNAVAILABLE`입니다.
- `@Transactional(isolation = READ_COMMITTED)` 선언을 확인했습니다. 실제 롤백은 확인하지 않았습니다.

### 3.5 확정 근무·상태·시작 시각 — 테스트로 확인

- **확정 근무:**
  - 실제 변경 시 한 날짜라도 점유 집계가 0보다 크면 409 `JOB_POSTING_ALREADY_CONFIRMED`이고, 저장이 없습니다. 모집 취소 날짜의 집계도 포함됩니다.
  - 점유 집계 SQL이 CANCELLED만 제외하고 조기 종료·완료를 포함한다는 점은 소스(`countOccupyingAssignments` 네이티브 쿼리)로만 확인했습니다. mock으로는 입증하지 않습니다.
- **시작 시각:**
  - 두 번째 날짜의 시작 시각과 정확히 같은 시각이나 과거 시작은 전체 409 `WORK_ALREADY_STARTED`입니다. 첫 날짜 버전도 그대로이고 이력 저장이 없습니다.
  - 시작 1마이크로초 전은 변경 가능합니다.
- **REMOVED 날짜:**
  - 버전 증가와 UPDATED가 없고, `changed=false`입니다. 이미 시작했어도 막지 않습니다.
  - 기준 이력이 없으면 BASELINE만 보관합니다.
  - 모든 날짜가 REMOVED이면 409 `WORK_GROUP_NOT_EDITABLE`입니다.

### 3.6 변경 이력과 재확인 — 테스트로 확인

- **이력 저장 순서:**
  - 변경 전 BASELINE을 일정마다 먼저 저장합니다(이전 작업군·기존 버전·actor null). 이어서 UPDATED를 저장합니다(새 작업군·증가 버전·변경자 10·고정 시각).
  - 저장 시점의 공고 값 기록으로, 모든 BASELINE이 공고 작업군 변경 전에 저장됐음을 확인했습니다.
- **기존 이력:** 이미 있는 버전 이력은 다시 만들지 않습니다(해당 일정 BASELINE 생략). 기존 null 작업군은 BASELINE에 null로 남습니다.
- **재확인·선정:**
  - 지원 버전은 바뀌지 않습니다(`appliedTermsVersion` 3 유지).
  - 버전이 오른 뒤 이전 버전만 확인한 지원자는 `CONDITION_RECONFIRMATION_REQUIRED`입니다. 최신 버전 재확인 기록이 있으면 선정됩니다.
- **조건 비교와 스냅샷:**
  - 조건 재확인 스냅샷(`SelectionTerms.snapshot`) JSON에 `workGroupId`가 있습니다. 기존 null도 키는 있습니다.
  - APP-04 매퍼: 작업군만 바뀐 경우 `changedFields`에 `workGroupId`가 들어갑니다. V16 이전 이력(null)은 최신 값으로 채우지 않고 확인 불가로 처리하며, 변경으로 단정하지 않습니다(`comparisonComplete=false`).
  - WORK-01: 같은 매퍼와 같은 조회 SQL(`MyApplicationQueryRepository.SELECT_ROW`)을 재사용합니다. 이는 소스로 확인했고, 기존 `WorkApplicantQueryServiceTest`·`WorkApplicantApiTest`가 통과했습니다.
- 기존 재확인 기록을 바꾸지 않는다는 점은 구조로만 확인했습니다. 작업군 수정 서비스에는 재확인 저장소가 없습니다.

### 3.7 신규 선정과 약정 작업군 — 테스트로 확인

- **신규 선정:**
  - 작업군 null·빈 값·소문자·허용값 외 공고의 신규 선정은 409 `WORK_GROUP_INCOMPLETE`입니다. 지원 상태 변화와 약정 저장이 없습니다.
  - 작업군이 있는 공고를 새로 확정하면 약정에 같은 값을 복사하고, 응답 `agreedWorkGroupId`도 같습니다.
  - 확정 뒤 공고 작업군을 바꿔도 약정 값은 유지됩니다.
- **기존 결과 재요청:**
  - 약정·공고 작업군이 모두 null이어도 정상 재요청은 기존 결과(`replayed=true`, `agreedWorkGroupId=null`)를 반환합니다.
  - 재요청 응답은 현재 공고 값이 아니라 저장된 약정 값을 반환합니다.
- **기존 정책:** 취소된 약정의 재요청은 작업군과 무관하게 `WORK_ASSIGNMENT_CANCELLED`입니다.

### 3.8 보험 상세·기존 약정 null 호환성 — 테스트로 확인(실제 `WorkAssignmentQueryService` + standalone 컨트롤러)

- **보험 상세:**
  - 실제 확정 생성자로 복사한 값을 반환합니다. 이후 공고를 다른 작업군으로 바꿔도 현재 공고 값은 응답에 나오지 않습니다.
  - 소유자 조회는 `findOwned(workerId, assignmentId)`이고, 결과가 없으면 404 `WORK_ASSIGNMENT_NOT_FOUND`입니다.
- **기존 약정 null:**
  - 다른 필수 약정 정보는 정상이고 작업군만 null인 가상 약정을 썼습니다. 실제 저장 데이터를 수정하지 않았습니다.
  - 응답은 200이고, JSON에 `"agreedWorkGroupId": null` 키가 있습니다. 기존 필드(작목·일급 등)도 유지됩니다.
  - 구분 확인: 작업군이 아니라 근무일이 빠진 기존 오류는 기존대로 503입니다.
- **demo 본인 약정 상세:** 같은 서비스 결과입니다. 보험 응답 JSON과 동일하고, null 키도 같습니다.
- standalone은 기본 `JsonMapper`를 씁니다. `src/main`에 Jackson null 제외 설정(`default-property-inclusion`·`NON_NULL`·`JsonInclude`)이 없음은 소스로만 확인했습니다.

### 3.9 farm-demo 화면과 시연 데이터

**테스트로 확인(Node, node:vm에서 페이지 스크립트 원문 실행, 가짜 DOM·fetch·Date·가짜 서버)**

- **쓰기 버튼:**
  - HTML 초기 상태에서 쓰기 버튼과 공고 선택이 비활성입니다.
  - 미로그인·근로자는 계정 확인 뒤에도 비활성이고, 눌러도 CSRF·POST·PUT이 없습니다.
  - 고용주는 공고 선택 전 수정 버튼이 비활성입니다.
- **시연 공고 준비:**
  - 여섯 작업군을 등록·수정 선택지로 제공합니다(빈 선택 + 6개).
  - 시연 공고 POST에 선택 작업군과 일정 2개가 들어갑니다. CSRF 헤더, JSON 형식, same-origin, no-store를 씁니다.
  - 201 뒤 내 공고를 재조회하고, 새 공고를 선택해 저장값을 표시합니다.
  - 한 번의 준비는 한 기준 시각으로 날짜를 계산합니다. 서울 자정 직전 기준에 다음 `new Date()`가 자정 이후여도 +7·+8일(12-07·12-08)입니다.
- **작업군 수정:**
  - 조회 당시 전체 일정 ID·버전(모집 취소 일정 포함)으로 PUT합니다. 쓰기 직전에 공고를 재조회해 버전을 바꾸지 않습니다(요청 순서 확인).
  - 성공 뒤 최신 값을 재조회합니다. 같은 작업군 재저장은 `changed=false`로 표시합니다.
  - 다른 창이 먼저 변경한 경우 오래된 버전 그대로 PUT하고, 409와 「내 공고 · 최신 버전 조회」 안내를 표시합니다. 최신 조회 뒤 다시 저장하면 성공합니다.
- **실패 처리:**
  - POST 500·PUT 409(확정 근무 포함)는 자동 재전송·재조회가 없습니다.
  - 처리 중에는 버튼이 잠기고, 다시 눌러도 POST는 1회입니다.
- **CSRF와 비밀값:**
  - CSRF 응답 이상(403·headerName 없음·형식 오류·빈 토큰·HTML 응답)이면 쓰기 요청이 없고, 다시 로그인 안내를 띄운 뒤 버튼 잠금을 풉니다.
  - 화면 전체에 CSRF 토큰·헤더 이름·세션 쿠키 값이 나오지 않고, `document.cookie`를 읽지 않습니다.

**테스트로 확인(Java)**

`AuthDemoPage`는 `@Profile("farm-demo")`입니다. `GET /demo/job-work-group`은 `text/html`·no-store로 번들 페이지를 반환합니다.

**소스로만 확인(문자열·diff)**

- 좌표 등록 demo에 필수 작업군 선택(여섯 값)과 요청 필드 `workGroupId`가 있습니다.
- 조건 비교 화면 3곳에 `['workGroupId','작업군']`이 있고, 로그인 메뉴에 링크가 있습니다. Node 테스트 안의 문자열 확인입니다.
- `SecurityConfig`의 permitAll은 `farm-demo` 블록 안에 있고, PUT 경로는 `hasRole("EMPLOYER")`입니다.
- demo 시연 데이터 준비 서비스 7곳이 공고 생성 요청에 `"OPEN_FIELD_HARVEST"`를 명시합니다. 약정 준비 SQL은 공고 값을 `agreed_work_group_id`로 복사하고, demo 조회 SQL 2곳은 `work_group_id is not null`로 새 시연 공고만 다시 씁니다.
  - 관련 기존 demo 준비 서비스 테스트 8개는 통과했지만, 작업군 값을 단언하지는 않습니다.
  - 새 시연 데이터는 null 호환성 사례로 쓰지 않았습니다. null 사례는 3.8의 가상 약정입니다.

### 3.10 마이그레이션 정적 확인 — 소스로만 확인(실제 MySQL 적용 아님)

- `git diff HEAD -- src/main/resources/db/migration`이 비어 있습니다. V1~V15는 변경이 없고, `V16__add_work_group.sql`만 미추적 신규 파일입니다.
- V16은 세 테이블에 `VARCHAR(40) … NULL`(ascii_bin) 컬럼을 추가합니다: `job_posting.work_group_id`, `work_schedule_revision.work_group_id`, `work_assignment.agreed_work_group_id`.
- 각 컬럼에 `IS NULL OR CAST(… AS BINARY) IN (여섯 값)` CHECK가 있습니다.
- UPDATE·INSERT 문이 없습니다. 기존 값을 추론하거나 현재 공고로 보완하지 않습니다.
- `FlywayMigrationTests`(통합, 미실행)의 기대값은 V16과 맞습니다.
  - 빈 DB: 16개 실행, 버전 1~16
  - V3 기준 DB: 13개 실행, 버전 1~16
  - 세 컬럼의 `varchar(40)`·nullable `YES` 단언이 추가됐습니다.
- SQL 문자열 확인은 실제 MySQL 적용·CHECK 동작·null 보존 성공을 뜻하지 않습니다.

## 4. 기존 테스트 기대값 변경

| 파일 | 변경 | 근거 |
| --- | --- | --- |
| `work/api/WorkSelectionApiTest.java` 100행 부근 | JSON 필드 목록 단언에 `agreedWorkGroupId`를 추가하고, 값이 null(테스트 입력값)인지 확인하는 단언 1줄을 추가 | 문서 `job-work-group-api.md` 「선정 응답: `agreedWorkGroupId`」. 응답 record에 의도적으로 필드가 추가됐습니다. |

- 기존 단언은 삭제하거나 약하게 바꾸지 않았습니다. 필드 목록의 정확 일치 단언은 그대로 두고, 확인 대상을 늘렸습니다.
- 1차 실행의 실패 원인은 「기존 테스트 기대값과 신규 계약의 차이」입니다. 운영 코드 결함이 아닙니다.
- 작업자가 미리 갱신한 기존 테스트 26개의 diff도 확인했습니다. 생성자 인자·필드 목록·Flyway 개수에 `workGroupId`를 반영한 변경이며, 단언 삭제나 완화는 보이지 않았습니다.

## 5. 결함

**확정 결함은 없습니다.** 이번 실행 범위에서 운영 코드가 요구 동작을 어긴 경우는 없었습니다. 따라서 `FIX_REQUEST.md`는 만들지 않았습니다.

**관찰 사항(결함 아님, 참고)**

1. **demo 화면의 CSRF 헤더 이름 검사:** `^[A-Za-z0-9-]+$` 형식만 봅니다. `Cookie`·`Origin` 같은 브라우저 금지 헤더 이름은 막지 않습니다. 서버가 정하는 값이고 기존 demo 화면들과 같은 방식이라 결함으로 보지 않았지만, 서버·프록시 오설정 때 원인과 다른 403 안내가 나올 수 있습니다.
2. **작업군 수정 API의 400 오류 코드가 경로마다 다릅니다:** 빈 목록·0 이하 ID 같은 Bean Validation 오류는 `INVALID_WORK_GROUP`(field로 구분)이고, 서비스의 중복 ID는 `INVALID_EXPECTED_SCHEDULES`입니다. 문서에는 상태 코드(400)만 있어 위반으로 보지 않았습니다. 클라이언트가 code로 분기한다면 정리가 필요합니다.
3. **V16 이전 약정의 표시 상태:** 기존 약정은 작업군 null 때문에 내 지원/지원자 상세의 `agreedConditions.unavailableFields`에 `workGroupId`가 들어갑니다. 따라서 표시 상태가 PARTIAL이 됩니다. 과거 값을 추측하지 않는다는 의도와 맞습니다.

## 6. 사용자 수동 확인(자동 테스트 결과와 별개)

- **사용자가 확인했다고 알려준 항목(farm-demo):**
  - 등록·조회·수정
  - 확정자 있는 공고의 수정 거절
  - 오래된 조회 버전의 409
- 이는 사용자 수동 확인 기록입니다. 검증자는 재실행하지 않았고 위 자동 테스트 수치에 포함하지 않았습니다.
- 기존 약정의 null 응답은 수동 확인 완료로 기록하지 않습니다. 이 항목의 근거는 3.8의 가상 객체 단위 테스트뿐입니다.

## 7. 미검증 범위

- **실제 DB:**
  - V16 실제 적용, CHECK 제약 동작, ascii_bin 비교, 기존 행 null 보존
  - 실제 INSERT 컬럼 값, `countOccupyingAssignments`·`findAllForWorkGroupUpdate`의 SQL 결과
- **동시성:** 공고 → 일정 잠금 순서의 실제 효과, 잠금 경합, 두 요청 동시 저장, 이력 유니크 제약 충돌, 중간 실패 시 트랜잭션 롤백. mock 기반 저장 호출 검사는 이것을 입증하지 않습니다.
- **Security·CSRF:**
  - 실제 Security 필터 체인(익명 401·근로자 403·EMPLOYER 경로 권한), CSRF 토큰 검증, 세션 쿠키
  - farm-demo 외 프로필에서 페이지·permitAll이 없는지에 대한 런타임 확인
- **Spring Boot 런타임:** 실제 구성 `JsonMapper`의 null 직렬화, `/error` 디스패치
- **브라우저:** 실제 브라우저 렌더링·레이아웃, 브라우저의 금지 헤더 처리, 서울 시간대 계산의 브라우저별 차이, 여러 탭의 실제 동작. Node 테스트는 가짜 DOM·가짜 서버입니다.
- **demo 시연 데이터:** 준비 서비스가 만든 공고·약정에 작업군이 들어가는 것은 소스로만 확인했습니다. 기존 fixture 테스트는 그 값을 단언하지 않습니다.
- **실행하지 않은 것:** 통합 테스트(`FlywayMigrationTests` 포함), 무필터 단위 테스트, 서버 실행, 실제 마이그레이션, Docker/Testcontainers
- **커버리지:** JaCoCo는 측정하지 않았습니다.

## 8. 테스트 중 수정·추가한 파일

**추가(Java 테스트 10개)**

- `src/test/java/com/wonday/farm/job/validation/WorkGroupValidatorTest.java`
- `src/test/java/com/wonday/farm/job/dto/WorkGroupRequestJsonTest.java`
- `src/test/java/com/wonday/farm/job/service/JobPostingWorkGroupServiceTest.java`
- `src/test/java/com/wonday/farm/job/service/WorkGroupUpdateServiceTest.java`
- `src/test/java/com/wonday/farm/job/api/WorkGroupUpdateApiTest.java`
- `src/test/java/com/wonday/farm/job/api/JobPostingWorkGroupApiTest.java`
- `src/test/java/com/wonday/farm/work/service/WorkSelectionWorkGroupTest.java`
- `src/test/java/com/wonday/farm/application/service/ApplicationConditionMapperWorkGroupTest.java`
- `src/test/java/com/wonday/farm/insurance/service/WorkAssignmentWorkGroupTest.java`
- `src/test/java/com/wonday/farm/demo/JobWorkGroupDemoPageTest.java`

**추가(검증 자료, 이 폴더)**

- `VERIFICATION_REPORT.md`(이 문서), `farm-job-work-group.test.mjs`
- `java-run1.txt`, `java-run1-failure.txt`, `java-run2-rerun.txt`, `node-run.txt`
- 로그는 원문 내용·결과를 유지하고 줄 끝 공백만 정리했습니다. 맨 위에 실행 정보, 맨 끝에 종료 코드를 덧붙였습니다.

**수정(기존 테스트 1개)**

- `src/test/java/com/wonday/farm/work/api/WorkSelectionApiTest.java`(4장)

**바꾸지 않은 것**

- 운영 코드, 작업자의 기존 변경, 의존성, 다른 검증 자료
- 실행 산출물 `farm-api/build/`는 Gradle이 갱신했습니다.
