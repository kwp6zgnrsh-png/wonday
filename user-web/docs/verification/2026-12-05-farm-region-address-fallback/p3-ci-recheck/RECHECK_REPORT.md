# 주소 기반 시·도 검색 P3·CI 보완 재검증 (2026-12-05)

## 결론

**미통과.** 새 결함 1건(D-1)을 확인했다. 테스트 대역의 결함이다.

- `compileJava`와 `compileTestJava`는 성공했다. 신규 통합 테스트도 컴파일되었다.
- 영향 단위 테스트(5개 클래스): 120개 중 116개 통과, 4개 실패.
  - 실패는 모두 `JobPostingSearchRulesTest`에서 발생했다.
- farm-api 전체 단위 테스트(`unitTest --rerun-tasks`): 4,241개 중 4,237개 통과, 4개 실패.
  - 같은 4개다. 다른 실패는 없다.
- user-web 전체 테스트는 6,504/6,504 통과했다. lint와 build(타입 검사 포함)도 통과했다.
- CI는 `./gradlew test`로 `unitTest`를 실행하므로 현재 상태로는 CI가 다시 실패한다.

이전 기록의 95/95·6,504/6,504는 보완 전 결과다. 이번 결과와 합산하지 않는다.

## 검증 대상

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\.codex\worktrees\farm-region-address-fallback\wonday` |
| 브랜치 | `codex/farm-region-address-fallback` |
| HEAD | `f1652a645584f5e196f9416114dbdc2f0758f9d8` (fix(farm): 지역 미등록 공고의 시도 주소 검색 보완) |
| 병합 대기 | 없음 |
| 스테이징 | 0건 |
| 인덱스 해시 | 전후 같음 |

HEAD 변경:
- 이전 검증 때 HEAD는 `ffe9cc2`였다. 그 뒤 커밋 `f1652a6`이 추가되었다.
- 이 커밋에는 최초 구현 7개 파일, O-1·O-2 보완, 이전 검증 기록이 들어 있다.
- 이전 검증 기록에는 Git 무시 대상인 `logs/` 파일 14개도 포함되어 있다.

미커밋 변경 7개 (이번 P3·CI 보완):

| 상태 | 파일 |
|---|---|
| M | `farm-api/.../job/service/LegacySearchRegion.java` |
| M | `farm-api/.../job/service/JobPostingSearchRulesTest.java` |
| M | `farm-api/.../job/service/LegacySearchRegionTest.java` |
| M | `farm-api/.../job/service/WorkerHomeCalendarTest.java` |
| M | `user-web/docs/farm-region-address-fallback.md` |
| ?? | `farm-api/.../job/service/LegacySearchRegionCollationIntegrationTest.java` |
| ?? | `user-web/docs/verification/2026-12-05-farm-region-address-fallback/P3_CI_CHANGE_NOTES.md` |

실행 환경:
- Temurin JDK 21.0.12.1 (`JAVA_HOME` 지정)
- Gradle 9.9.1 (`--no-daemon`)
- Node v26.13.1, npm 11.20.0
- user-web은 기존 `node_modules`를 그대로 사용했다. 설치나 갱신은 하지 않았다.

## 1. 정적 확인

### collate 적용 위치

통과.

- `LegacySearchRegion.java:43-44`는 `collate(cb.trim(workLocation), "utf8mb4_0900_bin")` 형태다. TRIM 결과에 collate를 적용한다.
- 이 `address` 표현식 하나를 동등 비교와 LIKE(`'이름 %'`)가 함께 사용한다.
- 코드 우선, 두 코드 모두 null 조건, 허용 이름 목록, 지역 OR, 다른 조건 AND는 그대로다.

### Hibernate 메서드와 Mockito 대역 호환성

부분 통과.

- `LegacySearchRegionTest`는 호환된다. `HibernateCriteriaBuilder` 대역을 쓰고, `trim`·`collate`가 `JpaFunction`을, 조건이 `JpaPredicate`를 반환한다.
- `requireBinaryAddress`는 trim 결과를 collate 없이 비교하면 실패한다.
  - 다만 trim과 collate를 모두 생략한 경우는 이 검사가 아니라 양끝 공백 입력 단언이 잡는다.
- `JobPostingSearchRulesTest`는 호환되지 않는다(D-1).
  - `cb`만 `HibernateCriteriaBuilder` 대역으로 바뀌었다.
  - `lower()` 스텁의 반환값은 여전히 일반 `Expression` 대역이다.

### 월간 집계 테스트

통과.

`WorkerHomeCalendarTest.candidateSpecification`은 다음 검증을 유지한다.
- 지역 `11`·`41110`
- 품목·작업군
- 2월 28일 전체 날짜

주소 관련 검증은 다음으로 바뀌었다.
- 예전: `workLocation`을 전혀 읽지 않아야 한다.
- 지금: `workLocation`을 1회 읽는다.
- 함께 확인하는 것
  - `isNull(province)`과 `isNull(district)`
  - `collate(..., "utf8mb4_0900_bin")`
  - `lower`·`locate` 호출 없음
  - `plannedEndAt` 없음
  - `plannedStartAt` 1회

"검색어·시간 조건 없음"이라는 원래 목적은 `lower`·`locate`·`plannedEndAt` 검사로 유지된다.

### 신규 통합 테스트

통과.

- `LegacySearchRegionCollationIntegrationTest`에 `@Tag("integration")`이 있다.
- `build.gradle`의 `unitTest`는 `excludeTags integrationTag, knownDefectTag`이다.
- 이번 단위 실행 결과 XML 388개에 이 클래스가 없다. 실행되지 않았다.
- 컴파일 산출물(`.class`)이 있어 `compileTestJava`에서 컴파일된 것을 확인했다.
- 작성 내용
  - `work_location`의 기본 정렬 규칙이 `utf8mb4_0900_ai_ci`인지 확인한다.
  - 일반 공백 주소 4개는 포함되어야 한다.
  - NBSP·전각 공백 주소 6개와 '광주 북구'는 제외되어야 한다.
  - 날짜 조건이 없을 때와 있을 때 두 경로를 비교한다.

### 문서

통과.

- `farm-region-address-fallback.md:14`에 collate 설명이 추가되었다.
- `P3_CI_CHANGE_NOTES.md`의 링크 2개는 외부 URL이다(Hibernate javadoc, MySQL 매뉴얼). 접속해서 확인하지는 않았다.
- 상대 링크는 없다.

## 2. Java 컴파일·영향 테스트

| 항목 | 값 |
|---|---|
| 명령 | `./gradlew.bat --no-daemon compileJava compileTestJava unitTest --tests "com.wonday.farm.job.service.LegacySearchRegionTest" --tests "com.wonday.farm.job.service.JobPostingSearchRulesTest" --tests "com.wonday.farm.job.service.JobPostingSearchPolicyTest" --tests "com.wonday.farm.job.service.WorkerJobPostingSearchServiceTest" --tests "com.wonday.farm.job.service.WorkerHomeCalendarTest"` |
| 결과 | `BUILD FAILED`, exit 1, 116초 |
| 컴파일 | `compileJava`·`compileTestJava` 성공 |
| 실패 단계 | `unitTest`: 120개 중 4개 실패 |

| 클래스 | 테스트 | 통과 | 실패 | 오류 | 건너뜀 |
|---|---|---|---|---|---|
| LegacySearchRegionTest | 28 | 28 | 0 | 0 | 0 |
| JobPostingSearchRulesTest | 54 | 50 | 4 | 0 | 0 |
| JobPostingSearchPolicyTest | 4 | 4 | 0 | 0 | 0 |
| WorkerJobPostingSearchServiceTest | 9 | 9 | 0 | 0 | 0 |
| WorkerHomeCalendarTest | 25 | 25 | 0 | 0 | 0 |
| 합계 | 120 | 116 | 4 | 0 | 0 |

- 로그: `logs/step2-affected/gradle.log`
- 실패 XML 사본: `logs/step2-affected/TEST-com.wonday.farm.job.service.JobPostingSearchRulesTest.xml`

## 3. farm-api 전체 단위 테스트

| 항목 | 값 |
|---|---|
| 명령 | `./gradlew.bat --no-daemon unitTest --rerun-tasks` |
| 결과 | `BUILD FAILED`, exit 1, 225초 |
| 실제 실행 여부 | `--rerun-tasks`로 `compileJava`·`processResources`·`compileTestJava`·`unitTest`가 모두 다시 실행되었다. 필터 실행 결과는 재사용되지 않았다. |
| 결과 파일 | 388개 클래스, 실행 시각 2026-12-05T11:20Z |
| 집계 | 4,241개 중 통과 4,237·실패 4·오류 0·건너뜀 0 |
| 실패 | 영향 실행과 같은 `JobPostingSearchRulesTest` 4개 |

- `integration`·`known-defect` 태그 제외 설정은 `build.gradle`에서 바꾸지 않았다.
- DB, Docker, Testcontainers, Flyway는 실행되지 않았다.
- 로그: `logs/step3-unit-all/gradle.log`
- 실패 XML 사본: `logs/step3-unit-all/TEST-com.wonday.farm.job.service.JobPostingSearchRulesTest.xml`
- 영향 실행의 실패 기록은 `step2-affected/`에 따로 보존했다.

## 4. user-web 전체 검증

| 순서 | 명령 | 결과 |
|---|---|---|
| 1 | `npm.cmd test` | 6,504개 중 통과 6,504·실패 0·취소 0·건너뜀 0·todo 0, 스위트 542, exit 0, 140초 |
| 2 | `npm.cmd run lint` | 오류·경고 없음, exit 0 |
| 3 | `npm.cmd run build` | `tsc -b`(타입 검사)와 `vite build` 성공, exit 0 |

- `npm.cmd test`는 이름 필터 없이 실행했다.
- 환경 변수로 `FARM_TEST_VITE_CACHE_DIR=<이 기록 폴더>/.vite-cache-tmp`와 `FARM_TEST_VITE_CONFIG_LOADER=runner`를 사용했다. 임시 캐시는 실행 후 삭제했다.
- build의 500 kB 초과 청크 경고는 기존과 같다.

## 결함

### D-1. JobPostingSearchRulesTest의 lower() 대역 반환 타입 불일치

- **파일·위치**
  - `farm-api/src/test/java/com/wonday/farm/job/service/JobPostingSearchRulesTest.java:209`: `final Expression<String> lowered = mock(Expression.class);`
  - 같은 파일 `:228`: `when(cb.lower(any())).thenReturn(lowered);`
  - 같은 파일 `:204`: `cb`가 `HibernateCriteriaBuilder` 대역으로 바뀌었다.
- **재현 조건**
  - 위 영향 테스트 명령이나 `unitTest`를 실행한다.
  - 공통 `Criteria` 대역 생성자를 쓰는 테스트 4개가 생성 단계에서 실패한다.
    - `regionsCropsGroups`
    - `scheduleExists`
    - `wordsUseLocate`
    - `unselectedAddsNothing`
- **예상 동작**
  - `lower()` 스텁이 `HibernateCriteriaBuilder.lower()`의 반환 타입인 `JpaFunction`과 호환되는 대역을 반환한다.
  - 4개 테스트가 실행되어 기존 단언을 검사한다. 여기에는 O-1의 `times(2)`, `isNull` 두 번, locate 3회 등이 포함된다.
- **실제 동작**
  - `org.mockito.exceptions.misusing.WrongTypeOfReturnValue` 예외가 난다. 메시지는 다음과 같다.
    - `Expression$MockitoMock... cannot be returned by lower()`
    - `lower() should return JpaFunction`
  - 단언에 도달하지 못하고 실패한다.
- **영향**
  - 이 4개 테스트의 검증 내용이 이번 실행에서 확인되지 않았다. 지역 OR 2회와 검색어 locate 구조가 여기에 해당한다.
  - `./gradlew test`(CI)가 실패한다.
  - 제품 코드 결함은 아니다. 대역의 반환 타입만 맞지 않는다.
- 수정하지 않았다.

## 관찰 사항

- **O-1:** `WorkerHomeCalendarTest`의 새 줄은 공백 8칸으로 들여쓰기되어 있다(259-267행). 같은 메서드의 기존 줄은 탭이다. 동작에는 영향이 없다.
- **O-2:** 커밋 `f1652a6`에 이전 검증 기록의 `logs/` 파일 14개가 들어 있다. 이 경로는 `user-web/.gitignore`의 `logs` 규칙 대상이므로 강제로 추가된 것으로 보인다. 이번 `p3-ci-recheck/logs/`는 무시 대상이며 스테이징하지 않았다.
- **O-3:** P3의 전제는 MySQL `utf8mb4_0900_ai_ci`에서 NBSP·전각 공백이 일반 공백과 같은 1차 가중치로 비교된다는 것이다. 이 전제와 수정 효과는 다음 항목을 실행하지 않아 확인하지 못했다.
  - Hibernate가 MySQL용 `COLLATE` 구문을 실제로 생성하는지
  - `utf8mb4_0900_bin`에서 LIKE·`=` 결과가 기대와 같은지
  - 신규 통합 테스트

## 정적 확인 (변경·증빙)

- `git diff --check`는 exit 0이고 출력이 없다.
- 신규 미추적 파일 2개(`LegacySearchRegionCollationIntegrationTest.java`, `P3_CI_CHANGE_NOTES.md`)에는 줄 끝 공백과 CR이 없고 마지막 줄바꿈이 있다.
- 이 폴더의 기록과 로그도 줄 끝 공백을 정리했다.
- 실행 전후 해시가 같은 것들:
  - 제품 코드 2개
  - 테스트 4개와 통합 테스트 1개
  - 문서, `P3_CI_CHANGE_NOTES.md`
  - package 파일 2개, `build.gradle`
  - 이전 기록 55개(`before/target-hashes.txt`, `before/prior-record-hashes.txt`)
- 이 기록을 제외한 저장소 파일에도 변경이 없다(`after/changed-files.txt`가 비어 있다).
- status, unstaged 목록, diff 해시, 인덱스 해시도 전후 같다.

### 생성물과 커밋 후보

생성물은 모두 `.gitignore` 대상이고 스테이징하지 않았다.

| 경로 | 상태 |
|---|---|
| `farm-api/build/`, `farm-api/.gradle/` | 갱신 |
| `user-web/dist/` | 갱신 |
| `user-web/node_modules/.vite`, `.vite-temp`, `.tmp` | 갱신 |
| 이 기록의 `logs/` | 새로 생성 |

커밋 후보:
- 미커밋 구현·테스트·문서 7개
- 이 폴더의 `RECHECK_REPORT.md`, `before/`, `after/`

## 기록 위치

이 폴더: `user-web/docs/verification/2026-12-05-farm-region-address-fallback/p3-ci-recheck/`

- `RECHECK_REPORT.md`: 이 보고서
- `before/`
  - Git 상태: `git.txt`, `status.txt`, `status-full.txt`, `unstaged-name-status.txt`, `diff-hash.txt`
  - 해시: `hashes.txt`, `target-hashes.txt`, `prior-record-hashes.txt`
  - 환경: `versions.txt`, `generated-dirs.txt`, `generated-mtimes.txt`, `shared-cache.txt`
- `after/`
  - Git 상태: `git.txt`, `status.txt`, `status-full.txt`, `unstaged-name-status.txt`, `diff-hash.txt`
  - 비교 결과: `changed-files.txt`(빈 파일)
  - 환경: `generated-dirs.txt`, `generated-mtimes.txt`, `shared-cache.txt`
- `logs/`: Git 무시 대상
  - `step2-affected/`: `gradle.cmd`, `gradle.log`, `java-version.txt`, 실패 XML 사본
  - `step3-unit-all/`: `gradle.cmd`, `gradle.log`, 실패 XML 사본
  - `step4-npm-test/`: `npm-test.cmd`, `npm-test.log`
  - `step4-lint/`: `lint.cmd`, `lint.log`
  - `step4-build/`: `build.cmd`, `build.log`
- 빌드 산출물 위치(복사하지 않음):
  - `farm-api/build/test-results/unitTest/`
  - `farm-api/build/reports/tests/unitTest/index.html`

## 검증하지 않은 것

- 실제 MySQL 정렬 규칙 비교 결과, Hibernate가 생성한 SQL(`COLLATE` 구문), 실행 계획
- 운영 동작
- 신규 통합 테스트와 기존 통합 테스트(`integrationTest`)
- Docker·Testcontainers·Flyway
- HTTP·브라우저·서버, Playwright
- D-1의 4개 테스트가 검증하려던 단언. 생성 단계에서 실패해 실행되지 않았다.
- 외부 참고 링크의 내용
- 다른 worktree, 원격 fetch, 스테이징·커밋·푸시
