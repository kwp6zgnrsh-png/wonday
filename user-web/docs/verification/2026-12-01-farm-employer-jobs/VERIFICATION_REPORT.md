# 고용주 홈·내 공고·상세·집계 실제 API 연결 단위 테스트 검증 보고서

작성일: 2026-12-01
검증자: 독립 검증(Claude)
작업 폴더: C:\Users\HCB\.codex\worktrees\farm-employer-jobs\wonday
브랜치: codex/farm-employer-jobs (요청과 일치)
HEAD: f98572dbd837bee4e0ebb95e54a87f32392522f6. 구현은 미커밋이며 스테이징 0개.
대상 변경(구현 측):
- 백엔드 4개: MyJobPostingApi, MyJobPostingsResponse, WorkScheduleRepository, JobPostingQueryService
- 프런트 수정 6개: App, FarmDiscovery, FarmHomeJobs, FarmWorkManagement, Farm.css, README
- 프런트 신규 5개: farmEmployerJobApi, useFarmEmployerJobs, farmEmployerJobPresentation, FarmEmployerPostingDetail, 문서

원래 `C:\Users\HCB\Desktop\wonday`와 다른 worktree는 읽거나 변경하지 않았다.

## 1. 결론

| 구분 | 실행 | 통과 | 실패 | 제외 | todo | 종료 코드 |
|---|---:|---:|---:|---:|---:|---:|
| 백엔드 8개 클래스 | 86 | 86 | 0 | 0 | - | 0 |
| 프런트 9개 파일 | 185 | 184 | 0 | 0 | 1 | 0 |

- 운영 코드 결함 1건(F01)을 [FIX_REQUEST.md](FIX_REQUEST.md)로 보고했다.
  - 서버는 기존 공고의 null 시간대를 그대로 응답한다.
  - 프런트 응답 검증은 그 공고 하나 때문에 고용주 내 공고 전체를 형식 오류로 거절한다.
  - 재현 테스트는 node:test `todo`로 실행했다. 위 `todo 1`이 그것이며 현재 실패 상태다.
- 위 수치는 이번 기능 범위 결과다. 다른 기능의 기존 결과와 합산하지 않는다.
- 모든 결과는 모의 저장소와 모의 HTTP를 쓰는 단위 테스트다. 다음은 검증하지 않았다(7장): 실제 MySQL 집계 쿼리 실행, Spring Security 체인, 실제 브라우저 동작.

## 2. 파일별 결과

### 2.1 백엔드 (`./gradlew unitTest --tests …` 8개 클래스, task-only `--rerun`)

| 클래스 | 실행 | 통과 | 실패 | 제외 | 구분 |
|---|---:|---:|---:|---:|---|
| JobPostingQueryServiceTest | 24 | 24 | 0 | 0 | 기존, 2개 갱신 |
| JobPostingQueryServiceMissingCountsTest | 1 | 1 | 0 | 0 | 기존, 수정 없음 |
| JobLocationQueryTest | 7 | 7 | 0 | 0 | 기존, 1개 갱신 |
| JobPostingWorkGroupServiceTest | 16 | 16 | 0 | 0 | 기존, 수정 없음 |
| MyJobPostingApiTest | 3 | 3 | 0 | 0 | 기존, 1개 갱신 |
| ApplicationRoundQueryDeclarationTest | 3 | 3 | 0 | 0 | 기존, 수정 없음 |
| JobPostingQueryServiceAggregationTest | 25 | 25 | 0 | 0 | 검증자 신규 |
| EmployerJobAggregationQueryDeclarationTest | 7 | 7 | 0 | 0 | 검증자 신규 |
| 합계 | 86 | 86 | 0 | 0 | |

클래스별 개수는 `build/test-results/unitTest` XML 17개(중첩 클래스 포함)를 합산했다. 원문은 java-unitTest-xml-summary.txt에 있다.

### 2.2 프런트 (`node --test` 9개 파일)

| 파일 | 실행 | 통과 | 실패 | 제외 | todo | 구분 |
|---|---:|---:|---:|---:|---:|---|
| tests/farm-employer-api.test.mjs | 47 | 46 | 0 | 0 | 1 | 검증자 신규(F01 재현 포함) |
| tests/farm-employer-hook.test.mjs | 11 | 11 | 0 | 0 | 0 | 검증자 신규 |
| tests/farm-employer-app.test.mjs | 17 | 17 | 0 | 0 | 0 | 검증자 신규 |
| tests/farm-employer-jobs.test.mjs | 3 | 3 | 0 | 0 | 0 | 기존, 수정 없음 |
| tests/farm-job-screens.test.mjs | 51 | 51 | 0 | 0 | 0 | 기존, 수정 없음 |
| tests/farm-job-list-app.test.mjs | 10 | 10 | 0 | 0 | 0 | 기존, 1개 갱신 |
| tests/farm-login-app.test.mjs | 14 | 14 | 0 | 0 | 0 | 기존, 2개 갱신 |
| tests/farm-app-history-app.test.mjs | 10 | 10 | 0 | 0 | 0 | 기존, 수정 없음 |
| tests/insurance-auth-app.test.mjs | 22 | 22 | 0 | 0 | 0 | 기존, 수정 없음 |
| 합계 | 185 | 184 | 0 | 0 | 1 | |

- spec 출력에는 파일 이름이 없어서, 최상위 describe 블록을 각 파일의 describe 이름과 대조해 셌다.
- farm-employer-jobs와 insurance-auth-app은 describe 없이 최상위 test만 있다(각 3개, 22개).
- 합계는 러너의 `ℹ tests 185`와 같다.

## 3. 실행 전 기준선과 기존 테스트 갱신

### 3.1 기준선

구현 상태 그대로, 테스트를 바꾸지 않고 진단 실행했다. 이 로그는 기록 폴더에 넣지 않았으며 결과만 적는다.

| 구분 | 결과 | 실패 원인 |
|---|---|---|
| 백엔드 기존 6개 클래스 | 54개 중 4개 실패 | 모두 이번 응답·호출 계약 변경 때문 |
| 프런트 기존 6개 파일 | 110개 중 3개 실패 | 모두 고용주 화면의 새 `/mine` 조회 때문 |

### 3.2 갱신한 기존 테스트

모두 새 실제 API 계약에 필요한 부분만 바꿨다. 보호 단언은 그대로이거나 더 넓혔다. 파일 안 주석에도 같은 내용을 남겼다.

| 테스트 | 이전 기대 | 바꾼 기대 | 이유 |
|---|---|---|---|
| MyJobPostingApiTest.passesSessionMemberIdToServiceAndReturnsItsResult | 반환값이 서비스 결과와 같은 객체 | 200, 본문이 같은 객체, `Cache-Control: no-store`. 세션 ID 전달·추가 호출 없음 단언은 유지 | 컨트롤러가 ResponseEntity를 반환 |
| JobPostingQueryServiceTest.usesSessionMemberIdForPostingsSchedulesAndCounts | 조회 4개 뒤 추가 호출 없음 | 집계 조회 3개도 세션 회원 ID로만 호출, 그 밖의 호출 없음 | 집계 쿼리 3개 추가. 소유자 범위 검사가 넓어짐 |
| JobPostingQueryServiceTest.queryDoesNotSaveOrDeleteAnything | 조회 4개 | 읽기 전용 조회 7개, save·delete 없음 | 위와 같음 |
| JobLocationQueryTest.Mine.json | Posting record 필드 13개 정확히 | 기존 13개의 이름·순서 유지 + 집계 필드 5개 | 응답 필드 추가. 기존 필드 보존을 계속 확인 |
| farm-job-list-app "고용주에게는 근로자 전용 목록 API를 요청하지 않음" | `/api/farm/job-postings*` 요청 0건 | `/mine`을 뺀 근로자 목록·상세 요청 0건, 고용주는 `/mine` GET만 | 고용주 화면이 본인 공고 API를 조회 |
| farm-login-app 재마운트 | `/me` = 4 + 근로자 조회 수 × 2, job-postings는 근로자 목록 1회 | 고용주 `/mine` 수 × 2를 더함. `/mine`을 뺀 job-postings는 1회 그대로, 고용주 근로자 API 미호출 유지 | 고용주 `/mine` 전후 `/me` 확인 |
| farm-login-app 가입 후 재로그인 | 인증 요청 정확히 6개 | 앞 6개 순서 그대로, 뒤에는 `/mine` 수 × 2의 GET `/me`만 | 고용주 로그인 직후 홈 조회 |

실행 순서는 기준선 → 테스트 갱신·추가 → 시험 실행 → 공식 1회 실행이다.

### 3.3 시험 실행 중 고친 검증자 테스트 문제

- **hook 계정 변경 테스트:** 늦은 응답을 이전 회원이 아니라 새 회원의 요청에 걸던 설계 오류를 고쳤다. 두 테스트로 나눴다.
- **api 호출자 중단 테스트:** "본문 읽기 중 중단은 AbortError"라는 내 가정이 실제와 달랐다. 요구 계약이 아니므로 "거절·결과 없음·시간 초과 안내 아님"만 고정하고 관찰 O-1로 기록했다. 헤더 대기 중 중단은 AbortError로 별도 확인했다.
- **App 내 공고 테스트:** 내 공고 화면의 기본 상태(지역 지도와 농장 선택)를 잘못 가정했다. 농장을 선택한 뒤 카드를 확인하도록 고쳤다.
  - 이를 위해 임시 디버그 파일 `tests/zz-verifier-debug.test.mjs`를 잠시 만들어 화면 텍스트를 확인했고, 바로 삭제했다.

## 4. 백엔드 확인 범위

### 4.1 모집 중 (JobPostingQueryServiceAggregationTest, 고정 Clock)

| 정책 | 결과 |
|---|---|
| 시작 = 현재 시각 | 모집 중 아님 |
| 1ns 뒤 시작 | 모집 중 |
| 1µs 전 시작 | 모집 중 아님 |
| 저장 시간대 사용 | 같은 현지 시각이어도 GMT+9와 UTC에서 결과가 다름 |
| 시작 전 PAUSED·CLOSED·REMOVED | 모집 중 아님 |
| 정원 충족(남은 0)인 시작 전 OPEN | 모집 중 |
| 빈 시간대·공백·Mars/Base·GMT+99·소문자 seoul | 예외 없이 모집 중 아님 |
| null 시간대 | 모집 중 아님, timeZone null 유지 |
| 시작 시각 null | 모집 중 아님 |
| 일광절약 공백·중복 시각 | 모집 중 아님 |
| 같은 시간대의 일반 시각 | 모집 중 |
| 공고 모집 여부 | 날짜 중 하나라도 모집 중이면 모집 중 |
| 요약의 모집 중 수 | 공고 단위 개수 |

### 4.2 집계·범위

- **하위 합 금지:** 공고와 고용주 인원은 각 범위 저장소 결과를 그대로 쓴다. 날짜 합 3인 경우 공고는 2명, 고용주 전체도 2명이다.
- **대기 계산:** 대기는 대기 집계 결과를 쓴다. 지원 5, 확정 1인데 대기가 2인 경우로 확인했다.
- **기본값:** 집계 누락과 총계 null은 0으로 응답한다.
- **소유자·역할:**
  - 저장소 7개 호출 모두 세션 회원 ID로만 실행되고, 그 밖의 호출은 없다.
  - 현재 역할이 근로자로 바뀌었으면 거절하고, 공고·집계·Clock을 조회하지 않는다.
- **빈 목록:** 요약 0, asOf는 서버 시각(UTC 오프셋)이며 일정·집계 쿼리를 실행하지 않는다.
- **기준 시각:** 한 조회에서 Clock을 한 번만 읽는다. 두 번째 이후 읽기는 1시간 늦은 시각을 주도록 만든 Clock으로 확인했다.
- **코드 이름:** 작목·작업 유형 이름은 코드 목록에서 변환하고 코드는 유지한다. 없는 코드는 null이다.
- **호환성:**
  - 기존 3인자 서비스 생성자와 1인자 응답 생성자가 동작한다.
  - 기존 지원자·확정 인원·남은 정원 정책은 그대로다(기존 FieldMapping·CountsAndRemainingSlots 테스트 통과).
- **Cache-Control:** `ResponseEntity` 헤더 no-store를 확인했다. 실제 HTTP 응답 헤더와 Security 필터 이후 결과는 확인하지 않았다.

### 4.3 SQL 선언 (EmployerJobAggregationQueryDeclarationTest, 문자열 검사만)

- 세 집계 쿼리 모두 native이고 `where posting.employer_id = :employerId` 조건이 있으며, 개인정보 컬럼은 없다.
- 지원자는 `count(distinct app.worker_id)`이고 is_current로 거르지 않는다(모든 회차·상태).
- 대기는 `count(distinct case when app.is_current = 1 and (DISPLAY_STATUS) = 'PENDING' then app.worker_id end)`다.
- DISPLAY_STATUS는 다음을 PENDING보다 먼저 판정한다. PAUSED·CLOSED는 다루지 않으므로 PAUSED의 현재 대기는 포함된다.
  - 근무 생성(취소·조기 종료·완료·확정)
  - REMOVED 날짜(취소로 처리)
- SELECTED 표식만 있는 지원은 PENDING으로 바꾸지 않는다.
- FROM은 표시 상태가 쓰는 별칭(app·schedule·assignment·change_record)을 모두 LEFT JOIN한다.
- 범위별 그룹은 날짜 `schedule.id`(일정 없는 행 제외), 공고 `posting.id`, 고용주 전체는 그룹 없음이다.
- 기존 날짜별 지원자·확정 쿼리는 변경되지 않았다.

## 5. 프런트 확인 범위

### 5.1 API (farm-employer-api)

- **요청:**
  - 순서는 `/me` → GET `/api/farm/job-postings/mine` → `/me`다.
  - 옵션: same-origin, no-store, redirect=error, Accept만.
  - 없는 것: CSRF, 본문, 고용주 ID 파라미터.
- **응답 복사:** 정해진 필드만 상태에 복사한다(추가 필드·전화번호 미복사).
- **허용하는 응답:**
  - 상위 인원이 하위 합보다 작은 응답(중복 제거된 결과)
  - 다음 날·여러 날 종료 시각, 시작·종료 null, 휴게 없음
  - 일정 없는 공고, 좌표·작업군·코드 이름 null
  - 빈 목록과 집계 0
- **세션 오류:**
  - 요청 전후 `/me`가 근로자이거나 다른 고용주이면 세션 오류다. 응답 후 불일치이면 결과를 반환하지 않는다.
  - 요청 전 401, 잘못된 회원 ID는 요청하지 않는다.
- **HTTP 오류:**
  - 401·403은 세션 오류, 404·500·503은 상태를 보존하고, 204는 성공이 아니다.
  - 비JSON·깨진 JSON은 형식 오류, 통신 실패는 일반 조회 실패로 구분한다.
- **관계 검증 21종:** 어긋나면 응답 전체를 거절하고 `/me` 재확인을 하지 않는다.
- **시간 제한:**
  - 헤더 대기와 본문 대기 15초는 시간 초과 안내로 끝나고, 타이머를 정리한다.
  - 헤더 대기 중 호출자 중단은 AbortError, 이미 중단된 신호는 요청하지 않는다.

### 5.2 훅 (farm-employer-hook)

| 상황 | 동작 |
|---|---|
| memberId null(근로자·로그아웃) | 요청 없음 |
| 조회 중·성공 0건·실패 | 서로 구분하고, 실패를 0건으로 바꾸지 않음. refresh로 재조회 |
| 회원 변경 | 이전 고용주 자료를 즉시 숨김 |
| 이전 회원의 늦은 응답(중단 무시) | 새 결과를 덮지 않음 |
| 로그아웃·근로자 전환 | 자료를 숨기고 추가 요청 없음 |
| contextKey 변경(화면·상세 진입) | 재조회. 이전 자료로 대체하지 않음 |
| 언마운트 | 요청을 중단하고, 늦은 응답에 React 경고 없음 |
| pagehide | 요청을 중단하고 늦은 응답을 무시. 숨김 중 refresh는 요청하지 않음 |
| pageshow(persisted) | 재조회 |
| pageshow(persisted=false) | 조회 없음 |
| 이탈 직후 복원 | 이전 요청의 늦은 응답이 새 결과를 덮지 않음 |

### 5.3 App (farm-employer-app)

- **홈 집계·카드:**
  - 홈 집계는 서버 요약을 쓴다. 지원자는 3명(공고 합 4명 아님), 지원 대기는 1명이다.
  - 카드는 공고별 서버 인원과 조회 기준 시각을 보여준다.
  - 브라우저 시연 공고로 대체하지 않으며, 쓰기·CSRF·근로자 목록 API가 없다.
- **조회 상태:** 조회 중에는 '—'로 표시하고 0건 안내가 없다.
  - 실패 시 오류와 '다시 조회'를 보여주고 0건으로 바꾸지 않는다. 재조회에 성공하면 표시한다.
  - 실제 0건은 0과 빈 목록 안내로 표시한다.
- **모집 중 필터:** 서버 recruiting만 사용한다.
  - 2020년 날짜라도 서버가 모집 중이라고 하면 남긴다.
  - 2099년 OPEN이라도 서버가 아니라고 하면 뺀다.
  - 전체 공고에서는 둘 다 유지한다.
- **목록:** 다음 내역은 6건 중 4건 → 6건이며 추가 요청이 없다. 캘린더형 전체는 등록된 근무일 달력이다.
- **내 공고:**
  - 지역 지도와 농장 선택 배치를 유지한다. 농장별로 등록 공고 수와 모집 중 수를 표시한다.
  - 카드는 서버 인원과 "N일 모집" 또는 "모집 중인 날짜 없음"을 표시한다.
  - 지원 현황 메뉴는 비활성("준비 중")이며 0건으로 표시하지 않는다.
- **MY:** 등록 공고·모집 중·지원 대기는 서버 요약이고, 실패하면 '—'로 표시한다.
- **상세:**
  - 진입하면 재조회하고, 날짜별 지원자·대기·확정·남은 정원을 보여준다.
  - 근무 시각은 "22:00–다음 날 06:00"처럼, 휴게가 없으면 "무급 휴게 없음"으로 표시한다.
  - 재조회 중에는 이전 카드 자료를 상세로 보여주지 않는다. 없어진 공고는 목록 확인을 안내한다.
  - 시작 시각 null은 '시각 확인 필요'로 표시하고 모집 중이 아니다.
- **계정·수명:**
  - 근로자로 재접속하면 `/mine` 요청이 없고 이전 고용주 공고를 표시하지 않는다.
  - 다른 고용주로 재접속하면 그 회원의 응답만 표시한다.
  - pagehide 후 pageshow(persisted)면 재조회한다.
- **공고 등록:** 제출해도 POST와 브라우저 저장이 없고 저장 성공으로 표시하지 않는다("아직 저장되지 않았어요").

### 5.4 기존 영향 테스트

- 근로자 공고 목록·상세·찜·지원 접수(farm-job-list-app, farm-job-screens)
- APP-04 지원 내역(farm-app-history-app)
- 보험 인증과 앱 간 격리(insurance-auth-app)
- 농업 로그인·가입(farm-login-app)
- 기존 고용주 유틸(farm-employer-jobs)

위 검증 목적은 그대로 통과했다. 갱신 내역은 3.2에 있다.

## 6. 결함과 관찰

### 결함

F01은 [FIX_REQUEST.md](FIX_REQUEST.md)에 있다. 기존 공고의 timeZone null 하나로 고용주 내 공고 전체가 형식 오류가 된다. 재현 테스트가 있다.

### 관찰(결함 아님)

| 번호 | 내용 | 확인 방법 |
|---|---|---|
| O-1 | 본문 읽기 중 호출자가 중단하면 API가 AbortError가 아니라 형식 오류(FarmEmployerJobError)로 거절한다. 훅은 중단된 요청 결과를 무시하므로 화면 영향은 없다. 헤더 대기 중 중단은 AbortError다. | 실행 확인 |
| O-2 | 고용주 조회의 contextKey에 탭과 상세 ID가 들어 있어, 탭을 옮길 때마다 `/me`·`/mine`·`/me` 3회 요청이 생긴다. 상세 재조회 요구를 위한 설계로 보이며, 요청량만 기록한다. | 실행 확인 |
| O-3 | 홈 캘린더의 처음 달은 FarmHome이 마운트될 때 한 번 계산된다. 조회 전에 마운트되면 오늘 달로 고정되고, 응답 후 첫 등록 근무일 달로 옮겨 가지 않을 수 있다. | 소스 확인, 실행 확인 안 함 |
| O-4 | 프런트 검증은 공고 하나의 형식 문제로 목록 전체를 거절하는 엄격한 방식이다. F01이 실제 사례다. 근무일과 시작 시각 날짜가 다른 기존 자료 등 다른 기존 데이터의 예외 여부는 확인하지 않았다. | 소스·실행 일부 |

## 7. 실행·검증하지 않은 범위

- 실제 MySQL에서 새 native 집계 쿼리의 실행 결과
  - 여러 work_change 행에 의한 JOIN 중복, DISTINCT·is_current·표시 상태 판정, REPEATABLE_READ 동작
- Spring Security 체인(로그인·역할 401/403), 실제 프록시 라우팅, 실제 HTTP의 Cache-Control
- 실제 브라우저의 bfcache·pagehide·pageshow, 지도·날씨 렌더링, 여러 탭
- 통합 테스트, Testcontainers, E2E, 전체 unitTest, 전체 npm test, 빌드, 린트
- 실제 서버·개발 DB·시연 데이터(/demo/work-applicants 등)·이관 도구
- 설명 문서의 사용자 직접 확인 절차: 수행하지 않았으며 완료로 기록하지 않는다

## 8. 검증자 변경 파일

운영 코드는 수정하지 않았다.

- 실행 전후 `farm-api/src/main`과 `user-web/src` 전체의 SHA-256이 같다.
- 스테이징은 0개 그대로다.
- 브랜치 전환·커밋·푸시는 하지 않았다.

| 파일 | 변경 |
|---|---|
| farm-api/src/test/java/com/wonday/farm/job/service/JobPostingQueryServiceAggregationTest.java | 신규 25개 |
| farm-api/src/test/java/com/wonday/farm/job/repository/EmployerJobAggregationQueryDeclarationTest.java | 신규 7개 |
| farm-api/src/test/java/com/wonday/farm/job/service/JobPostingQueryServiceTest.java | 2개 갱신(3.2) |
| farm-api/src/test/java/com/wonday/farm/job/service/JobLocationQueryTest.java | 1개 갱신(3.2) |
| farm-api/src/test/java/com/wonday/farm/job/api/MyJobPostingApiTest.java | 1개 갱신(3.2) |
| user-web/tests/farm-employer-support.mjs | 신규 픽스처 |
| user-web/tests/farm-employer-api.test.mjs | 신규 47개(F01 todo 포함) |
| user-web/tests/farm-employer-hook.test.mjs | 신규 11개 |
| user-web/tests/farm-employer-app.test.mjs | 신규 17개 |
| user-web/tests/farm-job-list-app.test.mjs | 1개 갱신(3.2) |
| user-web/tests/farm-login-app.test.mjs | 2개 갱신(3.2) |

## 9. 기록 파일

- java-run1-command.txt, java-run1-output.txt, java-unitTest-xml-summary.txt
- node-run1-command.txt, node-run1-output.txt
- FIX_REQUEST.md
