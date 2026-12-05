# 주소 기반 시·도 검색 O-1·O-2 보완 재검증 (2026-12-05)

## 결론

- 의존성 설치, Java 컴파일, 영향 단위 테스트, user-web 전체 테스트, lint, build(타입 검사 포함)가 모두 통과했다.
- Java 영향 단위 테스트는 4개 클래스 95/95로, 예상 합계 95와 일치한다.
- user-web 전체 테스트는 6,504/6,504다.
- 새 결함은 없다.
- 이 결과는 이번 실행만의 결과다. 최초 검증([../VERIFICATION_REPORT.md](../VERIFICATION_REPORT.md), 86/86)과 합산하지 않는다.

## 검증 대상

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\.codex\worktrees\farm-region-address-fallback\wonday` |
| 브랜치 | `codex/farm-region-address-fallback` |
| HEAD | `ffe9cc20be2358b80f7029e22a676bd31b5f8cf9` (기준 main과 같음) |
| 병합 대기 | 없음 (`MERGE_HEAD` 없음) |
| 스테이징 | 0건 |
| 인덱스 해시 | 전후 같음 |

미커밋 변경은 최초 검증과 같은 7개다.
- 수정(M) 4개: `JobPostingSearch.java`, `JobPostingSearchRulesTest.java`, 문서 2개
- 새 파일(??) 3개: `LegacySearchRegion.java`, `LegacySearchRegionTest.java`, `farm-region-address-fallback.md`
- 최초 검증 기록 폴더와 `O1_O2_CHANGE_NOTES.md`도 미추적 상태다.

최초 검증의 `before/target-hashes.txt`와 비교한 결과는 다음과 같다.
- 바뀐 파일은 `JobPostingSearchRulesTest.java`와 `LegacySearchRegionTest.java` 두 개다.
- 제품 코드 2개와 문서 3개는 같다. 변경 노트의 "제품 코드는 변경하지 않았다"와 일치한다.
- Gradle도 `compileJava`를 `UP-TO-DATE`로 처리했다.

## 테스트 보완 정적 확인

### O-1

`JobPostingSearchRulesTest.java:255`는 이제 `verify(c.cb, times(2)).or(any(Predicate[].class))`이다.
- 입력이 `11`과 `41110`이면 바깥 지역 OR 1회와 주소 보조 OR 1회가 생긴다. 2회가 정확한 값이다.
- `isNull(province)`와 `isNull(district)` 검증은 유지된다.

### O-2

`LegacySearchRegionTest.java:141-147`의 trim 대역은 이제 `replaceAll("^ +| +$", "")`이다. 양끝의 U+0020만 제거한다.

`LegacySearchRegionTest.java:41-46`에 다음 입력 9개가 추가되었다. 모두 경기도(41) 검색에서 불일치여야 한다.
- `\t경기도 이천시`, `\n경기도 이천시`
- `경기도\t이천시`, `경기도\n이천시`
- `\u00a0경기도 이천시`, `경기도\u00a0이천시`
- `\u3000경기도 이천시`, `경기도\u3000이천시`
- `경기도\t`

이 중 3개(`\t…`, `\n…`, `경기도\t`)는 예전 `String.trim()` 대역이었다면 일치로 잘못 판정됐을 입력이다. 그래서 대역 변경을 실제로 구분해 낸다.
- 나머지 6개는 예전 대역에서도 불일치였다. 이 입력들은 공백 정규화를 하지 않는다는 회귀 방지 역할을 한다.
- 문서(`farm-region-address-fallback.md:17`)의 "탭·구분자 등을 임의로 공백으로 치환하지 않는다"와도 일치한다.

다음 기존 단언은 그대로 유지된다.
- 일반 공백 주소 허용: 양끝 공백 `"  경기도 광주시 농장  "`
- 코드 우선
- 코드 일부만 있는 행 제외
- 모호한 주소 제외
- 시·군·구 코드 검색
- 다른 검색 조건 AND

## 실행 결과 (이번 실행만)

### 1. 의존성 설치

| 항목 | 값 |
|---|---|
| 위치 | `user-web` |
| 명령 | `npm.cmd ci` |
| 결과 | exit 0, 48초, 패키지 200개 추가 |
| 환경 | Node v26.13.1, npm 11.20.0 |

- npm 캐시는 사용자 기본 캐시(`AppData\Local\npm-cache`)를 사용했다. 캐시를 삭제하거나 정리하지 않았다.
- `package.json`과 `package-lock.json`의 해시는 실행 전후 같다.
- `npm install`, `npm update`, `npm audit fix`는 실행하지 않았다.
- 설치 로그에 다음 경고가 있다(관찰 O-B).
  - `whatwg-encoding@3.1.1` deprecated
  - 취약점 2건(low 1, critical 1)

### 2. Java 컴파일과 영향 단위 테스트

| 항목 | 값 |
|---|---|
| 위치 | `farm-api` |
| 명령 | `./gradlew.bat --no-daemon compileJava compileTestJava unitTest --tests "com.wonday.farm.job.service.LegacySearchRegionTest" --tests "com.wonday.farm.job.service.JobPostingSearchRulesTest" --tests "com.wonday.farm.job.service.JobPostingSearchPolicyTest" --tests "com.wonday.farm.job.service.WorkerJobPostingSearchServiceTest"` |
| 환경 | Temurin JDK 21.0.12.1 (`JAVA_HOME` 지정), Gradle 9.9.1 |
| 결과 | `BUILD SUCCESSFUL`, exit 0, 20초 |

- 실행된 태스크
  - `compileJava`: UP-TO-DATE (제품 코드 변경 없음)
  - `compileTestJava`: 다시 컴파일되었고 성공
  - `unitTest`: 실행
- `unitTest`는 `integration`과 `known-defect` 태그를 제외한다. Docker, Testcontainers, Flyway, DB는 실행되지 않았다.

| 클래스 | 테스트 | 통과 | 실패 | 오류 | 건너뜀 | 최초 검증 |
|---|---|---|---|---|---|---|
| LegacySearchRegionTest | 28 | 28 | 0 | 0 | 0 | 19 |
| JobPostingSearchRulesTest | 54 | 54 | 0 | 0 | 0 | 54 |
| JobPostingSearchPolicyTest | 4 | 4 | 0 | 0 | 0 | 4 |
| WorkerJobPostingSearchServiceTest | 9 | 9 | 0 | 0 | 0 | 9 |
| 합계 | 95 | 95 | 0 | 0 | 0 | 86 |

- `LegacySearchRegionTest`의 증가분 9건은 위 공백 입력 9개(`[1]`~`[9]`)와 정확히 대응한다.
- XML 실행 시각(2026-12-05T10:44Z)으로 이번 실행의 결과임을 확인했다.
- 결과 XML: `farm-api/build/test-results/unitTest/`
- HTML 보고서: `farm-api/build/reports/tests/unitTest/index.html` (복사하지 않음)

### 3. user-web 전체 검증

순서대로 실행했다.

| 순서 | 명령 | 결과 |
|---|---|---|
| 1 | `npm.cmd test` | 6,504개 중 통과 6,504·실패 0·취소 0·건너뜀 0·todo 0, 스위트 542, exit 0, 157초 |
| 2 | `npm.cmd run lint` | 오류·경고 없음, exit 0 |
| 3 | `npm.cmd run build` | `tsc -b`(타입 검사)와 `vite build` 성공, exit 0 |

- `npm.cmd test`
  - 실제 명령은 `node --test tests/*.test.mjs`이고 이름 필터는 없다.
  - 환경 변수로 `FARM_TEST_VITE_CACHE_DIR=<이 기록 폴더>/.vite-cache-tmp`와 `FARM_TEST_VITE_CONFIG_LOADER=runner`를 사용했다. 임시 캐시는 실행 후 삭제했다.
  - 직접 `createServer`를 쓰는 테스트는 이 worktree의 `node_modules/.vite`와 `.vite-temp`를 사용했다.
- `npm.cmd run build`
  - build 명령은 `tsc -b && vite build`다. 타입 오류가 있었다면 vite 단계 전에 실패했을 것이다.
  - 500 kB 초과 청크 경고가 있다. 기존과 같은 경고이고 실패가 아니다.

## 4. 정적 확인

- `git diff --check`는 exit 0이고 출력이 없다.
- 미추적 새 파일 5개에는 줄 끝 공백과 CR이 없고 마지막 줄바꿈이 있다.
  - `LegacySearchRegion.java`, `LegacySearchRegionTest.java`
  - `farm-region-address-fallback.md`, `O1_O2_CHANGE_NOTES.md`, `VERIFICATION_REPORT.md`
- 이 폴더의 새 기록과 로그도 줄 끝 공백을 정리했다.
- 상대 링크는 모두 존재한다.
  - `O1_O2_CHANGE_NOTES.md` → `VERIFICATION_REPORT.md`
  - 정책·서버 검색 문서 → `farm-region-address-fallback.md`
- 이 보고서의 `../VERIFICATION_REPORT.md` 링크도 같은 기준으로 존재한다.
- 기존 기록은 보존되었다. 최초 검증 폴더의 파일 22개는 이번 폴더를 제외하고 해시가 실행 전후 같다(`before/prior-record-hashes.txt`).
- 제품 코드, 테스트, 문서, package 파일 11개의 해시도 전후 같다(`before/target-hashes.txt`).
- 저장소 전체 비교에서도 기록 폴더를 제외하면 변경된 파일이 없다(`after/changed-files.txt`가 비어 있다).

### 생성물과 커밋 후보 구분

생성물은 모두 `.gitignore` 대상이고 스테이징하지 않았다.

| 경로 | 상태 |
|---|---|
| `user-web/node_modules/` | npm ci로 새로 생성 |
| `user-web/dist/` | build로 새로 생성 |
| `node_modules/.vite`, `.vite-temp`, `.tmp/*.tsbuildinfo` | 갱신 |
| `farm-api/build/`, `farm-api/.gradle/` | 최초 검증 때 생성, 이번에 갱신 |
| 두 기록 폴더의 `logs/` | 생성 |

커밋 후보는 다음과 같다.
- 구현 7개 파일
- `O1_O2_CHANGE_NOTES.md`
- 최초 검증 기록
- 이번 `o1-o2-recheck/`의 보고서·`before/`·`after/`

## 결함

없음.

## 관찰 사항

- **O-A (유지):** 최초 보고서의 O-3·O-4는 이번 범위 밖이라 그대로 남는다.
  - O-3: `○○시` 같은 흔한 약칭은 허용하지 않는다.
  - O-4: 실제 SQL 성능과 MySQL 정렬 규칙은 검증하지 않았다.
  - 이번 대역 수정은 SQL `TRIM` 기본 의미에 맞춘 단위 대역일 뿐이다. 실제 DB에서 TRIM·LIKE·`=`가 어떻게 동작하는지는 확인하지 않았다.
- **O-B:** `npm ci` 출력에 취약점 2건(low 1, critical 1)과 deprecated 경고 1건이 있다.
  - 이번 변경과 관계없는 기존 lock 파일 상태다.
  - `npm audit`과 `npm audit fix`는 실행하지 않았다. 세부 패키지는 확인하지 않았다.

## 기록 위치

이 폴더: `user-web/docs/verification/2026-12-05-farm-region-address-fallback/o1-o2-recheck/`

- `RECHECK_REPORT.md`: 이 보고서
- `before/`
  - Git 상태: `git.txt`, `status.txt`, `status-full.txt`, `unstaged-name-status.txt`, `diff-hash.txt`
  - 해시: `hashes.txt`, `target-hashes.txt`, `prior-record-hashes.txt`
  - 환경: `versions.txt`, `generated-dirs.txt`, `shared-cache.txt`
- `after/`
  - Git 상태: `git.txt`, `status.txt`, `status-full.txt`, `unstaged-name-status.txt`, `diff-hash.txt`
  - 비교 결과: `changed-files.txt`(빈 파일)
  - 환경: `generated-dirs.txt`, `generated-mtimes.txt`, `shared-cache.txt`
- `logs/`: Git 무시 대상
  - `step1-npm-ci/`: `npm-ci.cmd`, `npm-ci.log`
  - `step2-farm-api/`: `gradle.cmd`, `gradle.log`, `java-version.txt`
  - `step3-npm-test/`: `npm-test.cmd`, `npm-test.log`
  - `step3-lint/`: `lint.cmd`, `lint.log`
  - `step3-build/`: `build.cmd`, `build.log`

## 검증하지 않은 것

- 실제 SQL 생성 결과, MySQL 정렬 규칙과 TRIM·LIKE 동작, 실행 계획과 성능
- 실제 DB와 기존 데이터의 주소 분포, 운영 동작
- 통합 테스트, HTTP·브라우저·서버, Docker·Testcontainers·Flyway, Playwright
- farm-api 전체 단위 테스트, 커버리지
- `npm audit` 세부 내용
- 다른 worktree, 원격 fetch, 스테이징·커밋·푸시
