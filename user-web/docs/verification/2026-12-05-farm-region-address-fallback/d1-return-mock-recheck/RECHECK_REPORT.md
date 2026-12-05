# 주소 기반 시·도 검색 D-1 반환 대역 수정 재검증 (2026-12-05)

## 결론

**통과.** D-1이 해소되었고 새 결함은 없다.

| 검증 | 결과 |
|---|---|
| Java 컴파일 | 성공 |
| 영향 단위 테스트 | 5개 클래스 120/120 통과 |
| 이전 실패 4개 | 모두 단언까지 실행되어 통과 |
| farm-api 전체 단위 테스트(`unitTest --rerun-tasks`) | 4,241/4,241 통과 |
| user-web 전체 테스트 | 6,504/6,504 통과 |
| lint, build(타입 검사 포함) | 통과 |

이 결과는 이번 실행만의 결과다. 이전 기록과 합산하지 않는다.
- [p3-ci-recheck](../p3-ci-recheck/RECHECK_REPORT.md)의 실패 기록 120 중 116, 4,241 중 4,237
- 그 이전의 95/95와 6,504/6,504

## 검증 대상

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\.codex\worktrees\farm-region-address-fallback\wonday` |
| 브랜치 | `codex/farm-region-address-fallback` |
| HEAD | `f1652a645584f5e196f9416114dbdc2f0758f9d8` (p3-ci-recheck 때와 같음) |
| 병합 대기 | 없음 |
| 스테이징 | 0건 |
| 인덱스 해시 | 전후 같음 |

미커밋 변경은 8개다.
- 수정(M) 5개
  - `LegacySearchRegion.java`
  - `JobPostingSearchRulesTest.java`
  - `LegacySearchRegionTest.java`
  - `WorkerHomeCalendarTest.java`
  - `farm-region-address-fallback.md`
- 새 파일(??) 3개
  - `LegacySearchRegionCollationIntegrationTest.java`
  - `P3_CI_CHANGE_NOTES.md`
  - `D1_LOWER_MOCK_CHANGE_NOTES.md`
- 이전 기록 폴더 `p3-ci-recheck/`도 미추적 상태다.

p3-ci-recheck의 `before/target-hashes.txt`와 비교한 결과:
- 바뀐 파일은 `JobPostingSearchRulesTest.java`와 `WorkerHomeCalendarTest.java` 두 개다.
- 다음 파일은 같다.
  - 제품 코드 2개
  - `LegacySearchRegionTest.java`
  - 통합 테스트
  - 문서
  - package 파일
  - `build.gradle`
- 변경 노트의 "제품 코드·통합 테스트·웹 코드는 변경하지 않았다"와 일치한다.

실행 환경:
- Temurin JDK 21.0.12.1 (`JAVA_HOME` 지정)
- Gradle 9.9.1 (`--no-daemon`)
- Node v26.13.1, npm 11.20.0
- user-web은 이 worktree의 기존 `node_modules`를 사용했다. 설치나 갱신은 하지 않았다.

## 1. 정적 확인

### lowered 대역의 반환 타입

통과.

- `JobPostingSearchRulesTest.java:210`가 이제 `final org.hibernate.query.criteria.JpaFunction<String> lowered = mock(org.hibernate.query.criteria.JpaFunction.class);`이다.
- `HibernateCriteriaBuilder.lower()`의 반환 타입 `JpaFunction<String>`과 같다.
- `:228`의 `when(cb.lower(any())).thenReturn(lowered)` 스텁은 바뀌지 않았다.

### 이전 실패 4개가 단언까지 진행하는지

통과.

- `Criteria` 생성 단계의 예외 원인은 위 한 줄이었다. 그 외 테스트 본문은 diff에 나오지 않으므로 바뀌지 않았다.
- 이번 실행에서 4개 모두 실패나 오류 없이 끝났다.

### 삭제·skip·기대값 완화가 없는지

통과.

- `JobPostingSearchRulesTest`의 HEAD 대비 diff는 `cb` 대역 타입 1줄과 `lowered` 1줄뿐이다. `cb` 대역 타입은 p3-ci 보완 때 바뀐 것이다.
- `times(2)`, `isNull` 두 번, locate 3회, `never().like`, 일정 조건 단언은 그대로다.
- `WorkerHomeCalendarTest`는 p3-ci 때와 비교해 259-267행의 들여쓰기만 공백 8칸에서 탭으로 바뀌었다. 단언 내용은 같다. 이 덕분에 이전 관찰 O-1(들여쓰기 혼용)이 해소되었다.
- `import jakarta.persistence.criteria.Expression`은 266-267행에서 계속 쓰이므로 남는 import가 아니다.

### P3 바이너리 정렬 규칙과 월간 집계 검증

통과.

- `LegacySearchRegion.java`는 해시가 바뀌지 않았다.
  - TRIM 결과에 `collate(..., "utf8mb4_0900_bin")`을 적용한다.
  - 동등 비교와 LIKE 모두 이 표현식을 사용한다.
- `LegacySearchRegionTest`도 해시가 같다. collate를 생략하면 실패하는 검사를 그대로 유지한다.
- `WorkerHomeCalendarTest`는 다음 검증을 유지한다.
  - 지역·품목·작업군·2월 28일 전체 날짜
  - `workLocation` 1회 접근, `isNull` 두 번, collate
  - `lower`·`locate`·`plannedEndAt` 호출 없음
  - `plannedStartAt` 1회

### 통합 테스트 제외

통과.

- `LegacySearchRegionCollationIntegrationTest.java:24`에 `@Tag("integration")`이 있다.
- `build.gradle:66`은 `excludeTags integrationTag, knownDefectTag`이다.
- 이번 단위 실행 결과 XML 388개에 이 클래스는 없다. 실행되지 않았다.

## 2. Java 컴파일·영향 테스트

| 항목 | 값 |
|---|---|
| 명령 | `./gradlew.bat --no-daemon compileJava compileTestJava unitTest --tests "com.wonday.farm.job.service.LegacySearchRegionTest" --tests "com.wonday.farm.job.service.JobPostingSearchRulesTest" --tests "com.wonday.farm.job.service.JobPostingSearchPolicyTest" --tests "com.wonday.farm.job.service.WorkerJobPostingSearchServiceTest" --tests "com.wonday.farm.job.service.WorkerHomeCalendarTest"` |
| 결과 | `BUILD SUCCESSFUL`, exit 0, 29초 |

태스크별 처리:
- `compileJava`: UP-TO-DATE. 제품 코드 변경이 없다.
- `compileTestJava`: 다시 컴파일되었고 성공했다. 신규 통합 테스트도 함께 컴파일되었다.
- `unitTest`: 실행되었다. 결과 XML 실행 시각은 2026-12-05T11:33Z다.

| 클래스 | 테스트 | 통과 | 실패 | 오류 | 건너뜀 |
|---|---|---|---|---|---|
| LegacySearchRegionTest | 28 | 28 | 0 | 0 | 0 |
| JobPostingSearchRulesTest | 54 | 54 | 0 | 0 | 0 |
| JobPostingSearchPolicyTest | 4 | 4 | 0 | 0 | 0 |
| WorkerJobPostingSearchServiceTest | 9 | 9 | 0 | 0 | 0 |
| WorkerHomeCalendarTest | 25 | 25 | 0 | 0 | 0 |
| 합계 | 120 | 120 | 0 | 0 | 0 |

합계 120은 예상과 같다.

이전 실패 4개의 결과:

| 메서드 | 표시 이름 | 결과 |
|---|---|---|
| `regionsCropsGroups` | 지역은 시도 일치 또는 일반구를 포함한 시군구 목록 OR, 품목·작업군은 IN | 통과 |
| `scheduleExists` | 모집 중이며 시작 하한 이후인 일정이 있는 공고만 후보이고 날짜 조건은 같은 일정에 붙는다 | 통과 |
| `wordsUseLocate` | 검색어는 LIKE 없이 단어마다 제목·작업 내용·주소의 문자 위치 조건 OR로 만든다 | 통과 |
| `unselectedAddsNothing` | 선택하지 않은 항목은 조건을 만들지 않는다(지역이 없는 기존 공고도 후보) | 통과 |

## 3. farm-api 전체 단위 테스트

| 항목 | 값 |
|---|---|
| 명령 | `./gradlew.bat --no-daemon unitTest --rerun-tasks` |
| 결과 | `BUILD SUCCESSFUL`, exit 0, 305초 |
| 실제 실행 여부 | `--rerun-tasks`로 `compileJava`·`processResources`·`compileTestJava`·`unitTest`가 모두 다시 실행되었다. 필터 실행 결과는 재사용되지 않았다. |
| 결과 파일 | 388개 클래스, 실행 시각 2026-12-05T11:35Z~11:37Z |
| 집계 | 4,241개 중 통과 4,241·실패 0·오류 0·건너뜀 0 |

- 발견 수 4,241은 p3-ci-recheck 때와 같다.
- `integration`·`known-defect` 제외 설정은 바꾸지 않았다.
- 전체 `test`와 `integrationTest` 태스크는 실행하지 않았다.
- DB, Docker, Testcontainers, Flyway는 실행되지 않았다.

## 4. user-web 전체 검증

| 순서 | 명령 | 결과 |
|---|---|---|
| 1 | `npm.cmd test` | 6,504개 중 통과 6,504·실패 0·취소 0·건너뜀 0·todo 0, 스위트 542, exit 0, 188초 |
| 2 | `npm.cmd run lint` | 오류·경고 없음, exit 0 |
| 3 | `npm.cmd run build` | `tsc -b`(타입 검사)와 `vite build` 성공, exit 0 |

- `npm.cmd test`는 이름 필터 없이 실행했다.
- 환경 변수로 `FARM_TEST_VITE_CACHE_DIR=<이 기록 폴더>/.vite-cache-tmp`와 `FARM_TEST_VITE_CONFIG_LOADER=runner`를 사용했다. 임시 캐시는 실행 후 삭제했다.
- build의 500 kB 초과 청크 경고는 기존과 같다.

## 5. 변경·증빙 정적 확인

- `git diff --check`는 exit 0이고 출력이 없다.
- `D1_LOWER_MOCK_CHANGE_NOTES.md`
  - 줄 끝 공백과 CR이 없고 마지막 줄바꿈이 있다.
  - 상대 링크 `p3-ci-recheck/RECHECK_REPORT.md`는 존재한다.
- 이 폴더의 기록과 로그도 줄 끝 공백을 정리했다.
- 다음은 실행 전후 해시가 같다(`before/target-hashes.txt`, `before/prior-record-hashes.txt`).
  - 제품 코드 2개
  - 테스트 4개와 통합 테스트 1개
  - 문서와 변경 노트 2개
  - package 파일 2개, `build.gradle`
  - 이전 기록 91개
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
- 미커밋 구현·테스트·문서·변경 노트 8개
- `p3-ci-recheck/`와 이 폴더의 보고서·`before/`·`after/`

## 결함

없음. 이전 D-1(`lower()` 대역 반환 타입)은 해소되었다.

## 관찰 사항

- **O-A (유지):** p3-ci-recheck의 O-2가 그대로다. 커밋 `f1652a6`에 이전 검증 기록의 `logs/` 파일 14개가 `.gitignore`를 무시하고 강제로 추가되어 있다.
- **O-B (유지):** p3-ci-recheck의 O-3가 그대로다. 실제 MySQL에서 다음 항목은 실행으로 확인하지 않았다.
  - `utf8mb4_0900_ai_ci`가 NBSP·전각 공백을 일반 공백과 같게 보는지
  - Hibernate가 `COLLATE utf8mb4_0900_bin` 구문을 생성하는지
  - 바이너리 비교 결과
- **해소:** p3-ci-recheck의 O-1(들여쓰기 혼용)은 이번 수정으로 해소되었다.

## 기록 위치

이 폴더: `user-web/docs/verification/2026-12-05-farm-region-address-fallback/d1-return-mock-recheck/`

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
  - `step2-affected/`: `gradle.cmd`, `gradle.log`, `java-version.txt`
  - `step3-unit-all/`: `gradle.cmd`, `gradle.log`
  - `step4-npm-test/`: `npm-test.cmd`, `npm-test.log`
  - `step4-lint/`: `lint.cmd`, `lint.log`
  - `step4-build/`: `build.cmd`, `build.log`
- 빌드 산출물 위치(복사하지 않음):
  - `farm-api/build/test-results/unitTest/`
  - `farm-api/build/reports/tests/unitTest/index.html`

## 검증하지 않은 것

- 실제 MySQL 정렬 규칙 비교 결과, Hibernate가 생성한 SQL, 실행 계획
- 운영 동작
- 신규·기존 통합 테스트(`integrationTest`), 전체 `test` 태스크
- Docker·Testcontainers·Flyway
- HTTP·브라우저·서버, Playwright
- 커버리지
- 다른 worktree, 원격 fetch, 스테이징·커밋·푸시
