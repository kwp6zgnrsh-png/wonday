# PR #138 페이지 경계 수정 재검증 (2026-12-04)

## 결론

수정이 맞습니다. Java 컴파일과 단위 테스트 2개 클래스(20개)가 모두 통과했습니다. 새 결함은 없습니다.

실제 MySQL에서 확인하는 통합 테스트는 실행하지 않았습니다. 소스를 읽고 컴파일만 확인했습니다. 그래서 실제 DB에서 SQL이 의도대로 도는지는 아직 확인되지 않았습니다.

## 작업 폴더 상태 (전과 후 같음)

- 폴더: `C:\Users\HCB\.codex\worktrees\farm-applicants-grouped\wonday`
- 브랜치: `codex/farm-applicants-grouped`
- HEAD: `d3776588` (`feat(farm): 공고별 지원자별 조회 API와 프런트 연결`)
  - 앞선 g1-g3 재검증 때는 `fa3156f0`이었습니다. 그 사이에 다른 작업자가 커밋했습니다.
- MERGE_HEAD: 없음
- 스테이징: 0개. 인덱스 해시 `a7097ec2…`는 전후가 같습니다.
- 커밋하지 않은 수정(다른 작업자가 한 것이며 보존했습니다):
  - `PostingApplicantGroupRepository.java`
  - `PostingApplicantGroupRepositoryDeclarationTest.java`
  - `farm-posting-applicants-api.md`
  - 새 파일 `PostingApplicantGroupPagingIntegrationTest.java`
  - 새 폴더 `pr138-review-fixes/`
- 제가 바꾼 소스·테스트는 없습니다. `after/changed-files.txt`가 비어 있고, status 목록도 전후가 같습니다.
- 바뀐 것은 Gradle 빌드 폴더(`farm-api/build`, Git이 무시하는 폴더)뿐입니다.

## 실행 결과

- `JAVA_HOME=C:/Users/HCB/Desktop/woori-workspace/00.sw/jdk-21.0.12.1+1`
- 모든 명령은 farm-api 폴더에서 실행했습니다.

| 명령 | 종료 코드 | 결과 | 로그 |
|---|---|---|---|
| `./gradlew --no-daemon --offline --console=plain compileJava compileTestJava` | 0 | BUILD SUCCESSFUL. 통합 테스트 클래스도 컴파일됨 (`PostingApplicantGroupPagingIntegrationTest.class` 생성 확인) | logs/compile.log |
| `./gradlew --no-daemon --offline --console=plain unitTest --tests …RepositoryDeclarationTest --tests …ServiceTest` | 0 | BUILD SUCCESSFUL | logs/unit-test.log |

| 테스트 클래스 | 전체 | 통과 | 실패 | 오류 | 생략 |
|---|---|---|---|---|---|
| PostingApplicantGroupRepositoryDeclarationTest | 7 | 7 | 0 | 0 | 0 |
| PostingApplicantGroupServiceTest | 13 | 13 | 0 | 0 | 0 |

- 결과 XML 사본은 `test-results-xml/`에 있습니다.
- 통합 테스트(`@Tag("integration")`)는 `unitTest` 작업에서 빠지므로 실행되지 않았습니다.

## 기존 검사가 약해졌는지

- **선언 테스트:** 기존 검사 1개가 바뀌었고, 1개가 추가됐습니다.
  - 바뀐 검사 `groupQueryHasOneRowPerWorkerWithPagingOutsideStatus`는 기준값이 `min(app.id)`에서 `min(first_entry.first_application_id)`로 바뀌었습니다. 수정 내용을 그대로 따라간 것이고, 검사하는 범위는 줄지 않았습니다.
  - 예전처럼 `offset`이 없는지, 정렬과 `limit`이 맞는지도 계속 검사합니다.
  - 삭제되거나 실패를 기대하도록 바뀐 검사는 없습니다.
- **서비스 테스트:** 파일 자체가 바뀌지 않았습니다.

## 집계 범위 확인 (SQL을 읽어서 확인)

| 항목 | 결과 | 근거 |
|---|---|---|
| 최초 지원 번호는 과거 회차까지 포함 | 맞음 | `HISTORY`의 하위 쿼리에 `is_current` 조건이 없습니다. 같은 공고의 모든 지원 기록에서 근로자별 `min(history.id)`를 구합니다. 선언 테스트 `anchorIncludesHistoricalRoundsOfSamePostingAndWorker`가 이를 검사합니다. |
| 집계는 대상 공고 안에서만 | 맞음 | 하위 쿼리에 `history_schedule.job_posting_id = :postingId`가 있습니다. 연결 조건에도 `first_entry.job_posting_id = posting.id`가 있습니다. |
| 상태 필터는 현재 회차만 | 맞음 | `groups`의 `SCOPE`에 `app.is_current = 1`이 있습니다. 필터 `max(case when STATE = :filter …)`는 현재 회차 행만 봅니다. |
| 표시 날짜는 현재 회차만 | 맞음 | `rows` 쿼리는 이번에 바뀌지 않았고 `SCOPE`(`app.is_current = 1`)를 그대로 씁니다. `bothQueriesScopeOwnerPostingAndCurrentRound` 검사도 통과합니다. |
| 다음 페이지 커서가 새 기준 번호를 씀 | 맞음 | `PostingApplicantGroupService.java` 32행이 마지막 그룹의 `anchorId`로 커서를 만듭니다. 28행은 다시 그 값을 `afterId`로 넘깁니다. |

## 통합 테스트 소스 대조 (실행하지 않음)

`PostingApplicantGroupPagingIntegrationTest.reapplicationBetweenPagesKeepsFirstPostingWorkerAnchor`

**실제 저장소 SQL을 쓰는지:** 씁니다.

- `groups()` 도우미는 `PostingApplicantGroupRepository.groups`의 `@Query` 문자열을 리플렉션으로 직접 읽습니다. SQL을 따로 복사해 쓰지 않습니다.
- `:postingId`, `:employerId`, `:afterId`, `:fetchLimit`, `:filter` 값을 문자열로 바꿔 넣고 MySQL에서 실행합니다.
- `HISTORY` 안의 `:postingId`도 같이 바뀝니다. 이름이 겹치는 매개변수는 없습니다.

**시나리오:**

1. 근로자 3명(지원 ID 10, 29, 30)으로 첫 페이지 2명을 조회합니다. 기대값은 `[10, 29]`입니다.
2. 근로자 A가 재지원합니다. 지원 10을 `is_current=0`으로 바꾸고, 새 회차 지원 40을 `is_current=1`로 넣습니다.
3. 다음 페이지(afterId 29)를 조회합니다. 기대값은 `[30]`입니다. A가 다시 나오지 않으므로 중복이 없고, 30이 나오므로 누락이 없습니다.
   - 고치기 전 SQL이라면 A의 기준 번호가 40이 됩니다. 그러면 `[30, 40]`이 나와 A가 두 번 보입니다. 즉 이 테스트는 수정 전후를 구별합니다.
4. 전체 조회 결과는 `[10, 29, 30]`입니다. 기준 번호는 과거 회차의 10을 유지합니다.
5. 상태 필터를 확인합니다.
   - `NOT_SELECTED`는 비어 있습니다. 과거 회차의 상태는 쓰지 않는다는 뜻입니다.
   - `PENDING`은 `[10, 29, 30]`입니다. A의 현재 회차(40, 대기) 상태로 걸러진다는 뜻입니다.

**스키마와 맞는지 (정적 확인):**

- 같은 일정에 같은 근로자의 지원이 두 개 있어도 됩니다.
  - `uq_application_round`는 회차 번호가 1과 2로 다르면 허용합니다.
  - `uq_application_current`는 이전 행의 `is_current`를 0으로 먼저 바꾸므로 충돌하지 않습니다.
- 처음 넣는 행은 `application_round`와 `is_current`를 생략했습니다. 기본값(1, TRUE)이 V12에 있습니다.
- 사유 없는 `NOT_SELECTED`는 V14·V15의 CHECK 제약이 허용합니다.

**시나리오에 없는 것:**

- 날짜(`rows` 쿼리)는 통합 테스트에서 확인하지 않습니다.
- 다른 공고의 지원 기록이 기준 번호에 섞이지 않는지도 이 통합 테스트에는 없습니다. 선언 테스트가 SQL 문자열 수준에서만 확인합니다.

## 참고 (결함 아님)

배포 전에 발급된 커서는 형식이 같아서 오류 없이 해석됩니다. 하지만 그 커서에 담긴 숫자는 예전 기준(현재 회차의 최소 ID)입니다. 그래서 배포 직후 한 번은 중복이나 누락이 생길 수 있습니다. 수정 기록에도 "첫 페이지부터 다시 조회"가 적혀 있습니다.

## 한계

- 실제 DB(MySQL), Testcontainers, Flyway는 실행하지 않았습니다. 통합 테스트는 컴파일만 확인했습니다. 그래서 다음은 실행으로 확인되지 않았습니다.
  - SQL이 MySQL에서 문법 오류 없이 도는지
  - 통합 테스트가 실제로 통과하는지
  - `job_posting`, `work_schedule`, `member`의 필수 열이 테스트 INSERT와 맞는지
- 실행한 Java 테스트는 이 2개 클래스뿐입니다. 다른 단위 테스트, 프런트 테스트, CI는 실행하지 않았습니다.
- 운영 코드를 일부러 되돌려 테스트가 잡아내는지 보는 검사는 하지 않았습니다.
- 이 기록 폴더 `pr138-paging-recheck/`가 새로 생겼습니다.
