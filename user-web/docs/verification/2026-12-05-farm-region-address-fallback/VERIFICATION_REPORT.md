# 지역 코드 없는 기존 공고의 주소 기반 시·도 검색 검증 (2026-12-05)

## 결론

- **farm-api 컴파일·영향 단위 테스트:** 통과. `compileJava`와 `compileTestJava`가 성공했다. 4개 클래스 86개 테스트가 모두 통과했다(실패·오류·건너뜀 0).
- **user-web 전체 검증:** 실행하지 못했다. 이 worktree에 `user-web/node_modules`가 없다. 의존성 설치가 금지되어 `npm.cmd test`·`lint`·`build`(타입 검사 포함) 결과가 없다.
- **새 결함:** 없다. 관찰 사항은 5건이다.

## 검증 대상

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\.codex\worktrees\farm-region-address-fallback\wonday` |
| 브랜치 | `codex/farm-region-address-fallback` |
| HEAD | `ffe9cc20be2358b80f7029e22a676bd31b5f8cf9` (기준 main과 같음, 앞선 커밋 0개) |
| 병합·리베이스 대기 | 없음 |
| 스테이징 | 0건 |

미커밋 변경 7개 (+7/−4, 신규 3개):

| 상태 | 파일 |
|---|---|
| M | `farm-api/.../job/service/JobPostingSearch.java` |
| M | `farm-api/.../job/service/JobPostingSearchRulesTest.java` |
| M | `user-web/docs/farm-job-search-policy.md` |
| M | `user-web/docs/farm-job-server-search-api.md` |
| ?? | `farm-api/.../job/service/LegacySearchRegion.java` |
| ?? | `farm-api/.../job/service/LegacySearchRegionTest.java` |
| ?? | `user-web/docs/farm-region-address-fallback.md` |

실행 전후 비교:
- 다음 항목이 실행 전후로 같다.
  - 인덱스 해시
  - `git status`
  - unstaged 목록
  - diff 해시
  - 대상 7개 파일 해시
- 기록 폴더를 제외한 추적·미추적 파일 해시도 변경이 없다(`after/changed-files.txt`가 비어 있다).

## 1. 정적 확인

### 코드 우선과 '두 코드 모두 null' 조건

통과.

- 시·도(2자리) 선택은 `JobPostingSearch.java:80-81`에서 `provinceCode = r` 조건과 주소 보조 조건을 OR로 묶는다.
- 주소 보조 조건(`LegacySearchRegion.java:47`)은 `provinceCode IS NULL AND districtCode IS NULL`일 때만 참이 된다.
  - 코드가 있는 행은 코드로만 판정된다. 주소가 코드와 달라도 코드가 우선한다.
  - 코드가 일부만 있는 행에는 보조 검색이 적용되지 않는다.
- 시·군·구(5자리) 선택은 기존과 같이 `districtCode IN coveredDistricts(r)`이다. 주소는 사용하지 않는다.

### 주소 첫 단어의 경계

통과.

- `TRIM(workLocation) = 이름` 또는 `TRIM(workLocation) LIKE '이름 %'`만 사용한다(`LegacySearchRegion.java:40-46`).
- 그래서 다음 주소는 일치하지 않는다.
  - '경기도로', '경기농장': 이름 뒤에 공백이 없다.
  - 주소 중간에 시·도명이 나오는 경우: 접두어 비교라서 해당하지 않는다.
  - '경기도/서울특별시': 구분자 뒤에 공백이 없다.
- 이름에 `%`·`_` 문자가 없어서 LIKE 와일드카드가 섞일 위험은 없다.

### 허용 표기와 SearchRegionCatalog의 일관성

통과.

- `reference/search-regions.csv`의 시·도 코드 16개(11, 12, 26, 27, 28, 30, 31, 36, 41, 43, 44, 47, 48, 50, 51, 52)는 모두 `ALIASES` 키와 1:1로 대응한다.
- 정식 이름은 카탈로그에서 읽는다. 예: 12 = 전남광주통합특별시, 51 = 강원특별자치도.
- 카탈로그에 없는 코드는 `disjunction`(거짓)을 반환한다. 약칭만으로 지역을 되살리지 않는다.
- 문서에 적힌 약칭 16개와 이전 표기 5개(강원도·전라북도·제주도·전라남도·광주광역시)가 코드와 일치한다.
- '광주'는 어느 코드에도 연결되지 않는다.
- 약칭끼리 충돌하는 경우는 없다. 예: '전남'과 '전남광주통합특별시'는 공백 경계 때문에 서로 일치하지 않는다.
- 다른 곳에서도 지역을 필터링하는지 확인했다.
  - 목록, 월별 집계, 맞춤 설정은 모두 `JobPostingSearch.candidates()`를 거친다.
  - `provinceCode`를 직접 비교하는 다른 검색 경로는 없다. `PostingRegionApi`는 저장·조회용이다.

### LegacySearchRegionTest의 Criteria 대역

대체로 적절하다. 한계는 O-2에 적었다.

- 대역은 행 값(`provinceCode`·`districtCode`·`workLocation`·`cropCode`·`workGroupId`)을 기준으로 다음 연산을 실제 의미대로 평가한다.
  - `equal`, `isNull`, `in`
  - `like`: `'이름 %'`를 접두어 비교로 처리
  - `trim`
  - `and`·`or`: 배열 인자와 두 인자 형태 모두
- 평가하지 않은 조건을 만나면 `AssertionError`가 난다. 모델링하지 않은 연산이 섞이면 조용히 통과하지 않는다.
- `exists`(시작 전 OPEN 일정 하위 질의)는 참으로 고정되어 있다. 그래서 일정·정렬·페이지 조건은 이 테스트 범위 밖이다. 이 부분은 기존 `JobPostingSearchRulesTest`와 `WorkerJobPostingSearchServiceTest`가 검증한다.

### 문서

통과.

- `farm-job-search-policy.md:15`과 `farm-job-server-search-api.md:37`의 상대 링크 `farm-region-address-fallback.md`는 같은 폴더에 있다.
- 다음 설명이 코드와 일치한다.
  - 코드 우선
  - 두 코드 모두 null일 때만 보조 검색
  - 시·군·구는 주소로 추정하지 않음
  - 모호한 주소 제외
  - 저장·마이그레이션 없음
- 기존 문서의 "지역 필터가 있으면 제외된다"는 문장은 새 기준으로 바뀌었다. 정책 문서 15행과 모순되지 않는다.

## 2. farm-api 컴파일·영향 단위 테스트

실행 내용:
- 위치: `farm-api`
- 명령: `./gradlew.bat --no-daemon compileJava compileTestJava unitTest --tests "com.wonday.farm.job.service.LegacySearchRegionTest" --tests "com.wonday.farm.job.service.JobPostingSearchRulesTest" --tests "com.wonday.farm.job.service.JobPostingSearchPolicyTest" --tests "com.wonday.farm.job.service.WorkerJobPostingSearchServiceTest"`
- 환경
  - Temurin JDK 21.0.12.1 (IntelliJ 번들, `JAVA_HOME` 지정)
  - Gradle 9.9.1 (사용자 캐시에 이미 있는 배포본 사용, 다운로드 로그 없음)
  - `--no-daemon`
- 결과: `BUILD SUCCESSFUL`, exit 0, 158초

`unitTest`는 `integration`과 `known-defect` 태그를 제외한다. 4개 클래스는 모두 태그·SpringBootTest·Testcontainers가 없는 순수 단위 테스트다. Docker, Testcontainers, Flyway, DB는 실행되지 않았다.

| 클래스 | 테스트 | 통과 | 실패 | 오류 | 건너뜀 |
|---|---|---|---|---|---|
| LegacySearchRegionTest | 19 | 19 | 0 | 0 | 0 |
| JobPostingSearchRulesTest | 54 | 54 | 0 | 0 | 0 |
| JobPostingSearchPolicyTest | 4 | 4 | 0 | 0 | 0 |
| WorkerJobPostingSearchServiceTest | 9 | 9 | 0 | 0 | 0 |
| 합계 | 86 | 86 | 0 | 0 | 0 |

- 컴파일 경고는 기존 deprecated·unchecked 안내(`PreferenceApi.java`, `JobSearchRequestSizeHttpTest.java`)뿐이다. 변경 파일과는 관계없다.
- 결과 XML: `farm-api/build/test-results/unitTest/`
- HTML 보고서: `farm-api/build/reports/tests/unitTest/index.html` (복사하지 않음)

### 회귀 항목과 근거 테스트

`LegacySearchRegionTest`의 메서드 이름 기준이다.

| 회귀 항목 | 근거 | 결과 |
|---|---|---|
| 코드 없는 경기도 주소의 정식 이름·약칭 | `explicitGyeonggiAddress` 4건 | 통과 |
| 코드 없는 다른 시·도의 정식 이름 | `allCatalogProvinceNames…`: 카탈로그 16개 정식명 | 통과 |
| 이전 표기와 전남광주통합특별시 | `explicitHistoricalNames…` | 통과 |
| 코드와 주소가 다르면 코드 우선 | `savedCodesTakePriority…` 1~3번째 단언 | 통과 |
| 코드가 일부만 있는 행 제외 | `savedCodesTakePriority…` 4~5번째 단언 | 통과 |
| 모호한 주소·유사 접두어·중간 등장·빈 문자열 | `ambiguousOrDifferentAddressIsNotGuessed` 9건 | 통과 |
| null 주소 | `missingAddressIsNotMatched` | 통과 |
| 여러 지역 OR | `multipleProvincesAreOr…` 1~3번째 단언 | 통과 |
| 시·군·구 코드 검색, 일반시 하위 구 포함(41110→41111) | 같은 메서드 4~6번째 단언 | 통과 |
| 품목·작업군 조건을 우회하지 않음 | `addressFallbackDoesNotBypass…` (APPLE 참·PEAR 거짓) | 통과 |
| 지역 조건이 없으면 지역 미등록 공고 유지 | `allCatalogProvinceNames…` 마지막 단언 | 통과 |
| 조건 구조(`isNull` 두 번, 기존 IN·equal) | `JobPostingSearchRulesTest.regionsCropsGroups` | 통과 |

## 3. user-web 전체 검증

실행하지 않았다.

- `user-web/node_modules`가 실행 전후 모두 존재하지 않는다(`before/`·`after/generated-dirs.txt`).
- `npm.cmd test`·`lint`·`build`를 실행하려면 이 worktree에서 `npm ci`가 필요하다. `package-lock.json`은 있다.
- 의존성 설치와 다른 worktree의 `node_modules` 사용이 금지되어 진행하지 않았다.
- 따라서 다음 결과가 없다.
  - user-web 테스트 통과·실패·취소·건너뜀 수
  - lint
  - 타입 검사(`tsc -b`)
  - build
- 이번 user-web 변경은 문서 3개뿐이다. 다만 푸시 전 확인으로 남아 있다.

## 결함

없음.

## 관찰 사항

### O-1. 조건 개수 검증이 느슨해졌다

`JobPostingSearchRulesTest.java:255`에서 `cb.or(Predicate[])` 검증이 `times(1)`에서 `atLeastOnce()`로 바뀌었다.

- 이 테스트 입력(`11`, `41110`)에서는 바깥 지역 OR 1번과 주소 보조 OR 1번, 총 2번이 정확한 값이다.
- `atLeastOnce()`는 OR가 더 생기거나 빠지는 변화를 잡지 못한다.
- 의미 검증은 `LegacySearchRegionTest`가 하므로 회귀 위험은 낮다. 다만 기대값을 정확히 하려면 `times(2)`가 맞다.
- 수정하지 않았다.

### O-2. 대역의 trim이 SQL보다 넓다

`LegacySearchRegionTest`의 대역은 `trim`을 Java `String.trim()`으로 평가한다. 이 함수는 탭·줄바꿈 등 U+0020 이하 제어 문자를 모두 제거한다. 반면 JPA `cb.trim`이 만드는 SQL `TRIM`은 일반 공백만 제거한다.

- 현재 테스트 입력은 일반 공백만 쓰므로 결과에 영향은 없다.
- 앞에 탭이 있는 주소는 대역에서는 일치하고 DB에서는 불일치한다. 문서의 "탭을 공백으로 치환하지 않는다"는 기준은 DB 동작과 맞는다.
- 주소 중간의 NBSP·전각 공백도 `'이름 %'`와 일치하지 않는다. 이 경우를 다룬 테스트는 없다.

### O-3. 흔한 표기 일부는 정책상 제외된다

'서울시 강남구', '부산시', '세종시'처럼 흔히 쓰는 `○○시` 표기는 허용 목록에 없어 시·도 검색에서 빠진다.

- "명시적으로 허용한 약칭만" 기준에 따른 동작이라 결함은 아니다.
- 실제 데이터에 이런 표기가 얼마나 있는지는 확인하지 않았다.

### O-4. 실제 SQL 동작은 확인하지 않았다

`TRIM(work_location) = …` 또는 `LIKE '… %'`가 시·도마다 최대 3~4개 이름 × 2조건으로 OR 결합된다.

- 이 조건은 인덱스를 쓸 수 없다. 데이터가 많을 때 실행 계획과 성능은 확인하지 않았다.
- MySQL 정렬 규칙(예: `utf8mb4_0900_ai_ci`)에서 한글 비교와 LIKE 결과도 확인하지 않았다.

### O-5. 생성물

| 경로 | 상태 |
|---|---|
| `farm-api/build/` | 새로 생성, `.gitignore` 대상 |
| `farm-api/.gradle/` | 새로 생성, `.gitignore` 대상 |
| 이 기록의 `logs/` | 새로 생성, `user-web/.gitignore`의 `logs` 대상 |
| `~/.gradle` 사용자 공용 캐시 | 사용함 |

스테이징하지 않았다.

## 기록 위치

이 폴더: `user-web/docs/verification/2026-12-05-farm-region-address-fallback/`

- `VERIFICATION_REPORT.md`: 이 보고서
- `before/`, `after/`
  - `git.txt`, `status.txt`, `status-full.txt`, `unstaged-name-status.txt`, `diff-hash.txt`
  - `shared-cache.txt`, `generated-dirs.txt`
  - `before/hashes.txt`, `before/target-hashes.txt`, `after/changed-files.txt`
- `logs/step2-farm-api/`
  - `gradle.cmd`, `gradle.log`, `java-version.txt`
  - `.gitignore` 대상이다.

## 검증하지 않은 것

- 실제 SQL 생성 결과, MySQL 정렬 규칙, LIKE·TRIM 동작, 실행 계획
- 실제 DB와 기존 데이터의 주소 분포
- 통합 테스트(`integration` 태그), HTTP·브라우저·서버, Docker·Testcontainers·Flyway
- 운영 동작
- user-web 전체 테스트·lint·타입 검사·build (`node_modules` 없음)
- farm-api 전체 단위 테스트, 커버리지
- 다른 worktree, 원격 fetch, 스테이징·커밋·푸시
