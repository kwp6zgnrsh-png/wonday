# APP-04 내 지원 내역 프런트 연결·서버 보완 단위 테스트 검증

- 검증일: 2026-12-01
- 검증자: Claude (독립 검증, 운영 코드 미수정)
- 결론:
  - Java 6개 클래스 247개 통과(종료 코드 0), Node 8개 파일 190개 통과(종료 코드 0).
  - 운영 코드 결함 1건(APP04-F01, 잠재·낮음)을 재현 테스트로 확인했다. `FIX_REQUEST.md`에 정리했다.
- 이 결과는 mock·jsdom 단위 테스트 범위의 확인이며 실제 서버 연동 전체를 보장하지 않는다.
- 사용자 수동 확인은 이번에 없었고, 수동 확인을 완료했다고 기록하지 않는다.

## 1. 작업 위치와 검증 대상

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\Desktop\wonday` |
| 브랜치 | `codex/farm-history` (예상과 같음) |
| 기준 HEAD | `bf9156b2ad90a5570c854ff46cab75e196a30001` (Merge pull request #63 farm-insurance-guide) |
| 스테이징 | 없음(시작·종료 모두) |

검증 대상(시작 시점의 미커밋·미추적 구현, 검증 전후 동일):
- 서버 수정:
  - `MyApplicationApi.java`(+11/−2)
  - `MyApplicationResponses.java`(+19/−2)
  - `MyApplicationQueryRepository.java`(+24)
  - `ApplicationConditionMapper.java`(+29/−2)
  - `MyApplicationQueryService.java`(+37/−6)
- 프런트 수정:
  - `App.tsx`(+86 변경)
  - `Farm.css`
  - `FarmDiscovery.tsx`
  - `FarmWorkPeriodFilter.tsx`
  - `farmWorkPeriod.ts`
- 프런트 신규: `FarmApplicationHistory.tsx`, `farmApplicationHistoryApi.ts`, `useFarmApplicationHistory.ts`
- 문서: `farm-api/docs/app-04-my-applications-api.md`(수정), `user-web/docs/farm-app-history-api.md`(신규), `user-web/README.md`(수정)

운영 코드가 그대로인지는 다음으로 확인했다.
- 종료 시 `git diff --stat -- farm-api/src/main user-web/src`가 시작 시와 같다(10 files, +168/−76).
- 미추적 구현 3개 파일의 수정 시각(09:27–09:32)은 검증 시작 전이다.

다른 worktree, `.env`, 이전 검증 기록은 열거나 수정하지 않았다.

## 2. 실행 명령과 결과

### 2.1 Java (farm-api)

```
cd C:\Users\HCB\Desktop\wonday\farm-api
./gradlew unitTest --tests com.wonday.farm.application.api.MyApplicationApiTest --tests com.wonday.farm.application.service.MyApplicationQueryServiceTest --tests com.wonday.farm.application.service.ApplicationConditionMapperTest --tests com.wonday.farm.application.service.ApplicationConditionMapperWorkGroupTest --tests com.wonday.farm.application.validation.ApplicationHistoryCursorTest --tests com.wonday.farm.application.repository.MyApplicationQueryRepositoryDeclarationTest --rerun --console=plain
```

- 증거: `java-run1-command.txt`, `java-run1-output.txt`. 종료 코드 0, `BUILD SUCCESSFUL`.
- `--rerun`은 `unitTest` 태스크 하나만 최신 상태 판정을 무시하게 한다. 직전 시험 실행 때문에 UP-TO-DATE로 건너뛰는 것을 막으려고 썼다. 실행 대상은 지정한 6개 클래스뿐이다.
- `@Tag("known-defect")` 테스트는 unitTest에서 제외된다.

| 클래스 | 실행 | 성공 | 실패 | 제외 | 기존 → 추가 |
|---|---:|---:|---:|---:|---|
| `MyApplicationApiTest` | 64 | 64 | 0 | 0 | 42 → +22 (`RangeSummary`) |
| `MyApplicationQueryServiceTest` | 82 | 82 | 0 | 0 | 54 → +28 (`RangeAndCount`) |
| `ApplicationConditionMapperTest` | 61 | 61 | 0 | 0 | 44 → +17 (`CardSummary`) |
| `ApplicationConditionMapperWorkGroupTest` | 7 | 7 | 0 | 0 | 5 → +2 |
| `ApplicationHistoryCursorTest` (`validation` 패키지) | 24 | 24 | 0 | 0 | 23 → +1 |
| `MyApplicationQueryRepositoryDeclarationTest` | 9 | 9 | 0 | 0 | 6 → +3 |
| **합계** | **247** | **247** | **0** | **0** | 174 → +73 |

- 출처: `farm-api/build/test-results/unitTest/TEST-com.wonday.farm.application.*.xml`, HTML `farm-api/build/reports/tests/unitTest/index.html`(문서로 복사하지 않음).
- "기존" 수치는 같은 6개 클래스를 테스트 추가 전 미커밋 구현 위에서 진단 실행한 결과(174/174 통과)다. 기록 실행은 아니며 합산하지 않는다.

### 2.2 Java known-defect 재현 (기록 실행과 분리)

```
./gradlew knownDefectTest --tests com.wonday.farm.application.service.ApplicationConditionMapperTest --console=plain
```

- 증거: `java-known-defect-command.txt`, `java-known-defect-output.txt`.
- 결과: 1개 실행·1개 실패(NPE)로 의도한 재현이다. 종료 코드 1, `BUILD FAILED`.
- 이 실행은 위 247개에 포함하지 않는다.
- 별도 실행 이유: 이번 기능 클래스(`ApplicationConditionMapperTest`) 안의 결함 재현 테스트를 실패 상태로 기록하려면 unitTest와 분리된 태스크가 필요하다.

### 2.3 Node (user-web)

```
cd C:\Users\HCB\Desktop\wonday\user-web
node --test tests/farm-app-history-api.test.mjs tests/farm-app-history-hook.test.mjs tests/farm-app-history-screens.test.mjs tests/farm-app-history-app.test.mjs tests/farm-work-period.test.mjs tests/farm-login-app.test.mjs tests/farm-job-list-app.test.mjs tests/farm-insurance-guide-app.test.mjs
```

- 증거: `node-run1-command.txt`, `node-run1-output.txt`. 종료 코드 0.
- Node 요약: `tests 190 / suites 29 / pass 190 / fail 0 / cancelled 0 / skipped 0 / todo 0`
- npm test나 전체 테스트는 실행하지 않았다.

| 파일 | 실행 | 성공 | 실패 | 제외 | 구분 |
|---|---:|---:|---:|---:|---|
| `farm-app-history-api.test.mjs` | 80 | 80 | 0 | 0 | 신규 |
| `farm-app-history-hook.test.mjs` | 25 | 25 | 0 | 0 | 신규 |
| `farm-app-history-screens.test.mjs` | 24 | 24 | 0 | 0 | 신규 |
| `farm-app-history-app.test.mjs` | 10 | 10 | 0 | 0 | 신규 |
| `farm-work-period.test.mjs` | 9 | 9 | 0 | 0 | 기존 6 + 추가 3 |
| `farm-login-app.test.mjs` | 14 | 14 | 0 | 0 | 기존, 1개 기대값 갱신 |
| `farm-job-list-app.test.mjs` | 10 | 10 | 0 | 0 | 기존, mock 1줄 추가 |
| `farm-insurance-guide-app.test.mjs` | 18 | 18 | 0 | 0 | 기존, mock 1줄 추가 |
| **합계** | **190** | **190** | **0** | **0** | |

파일별 개수는 최상위 describe 그룹(파일마다 고유한 이름)으로 나눴다. `farm-work-period`는 describe가 없어 최상위 test 9개다.
- API: 3+17+7+13+25+9+6
- 훅: 7+6+4+4+4
- 화면: 8+6+10
- App: 5+3+2
- 보험 안내: 7+5+3+3
- job-list: 6+2+2
- login: 2+4+2+6

이 수치를 이전 보험 안내 검증(Java 98·Node 113)이나 다른 기능 기록과 합산하지 않는다.

### 2.4 시험 실행 중 고친 테스트 문제 (집계 제외, 운영 코드 결함 아님)

- **Java 1회차:** 248개 중 4개 실패.
  - SQL 문자열 비교: 텍스트 블록 결합 위치의 `end)`·`end )` 공백 차이. 괄호 앞 공백만 정규화했다.
  - 기본형 `long getDailyWage()`에 null을 넣은 잘못된 입력. 다른 nullable 필드(`workLocation`)로 바꿨다.
  - 약정 일급 null로 인한 NPE 2건: 운영 결함 APP04-F01이다. `known-defect` 재현 테스트로 분리했고, 일반 테스트의 해당 값만 제외했다.
- **Java 2회차:** 247/247 통과.
- **Node 시험 실행:**
  - API 테스트에서 같은 `Response` 객체를 두 테스트가 재사용해 본문이 이미 소비된 문제를 테스트마다 새 응답 생성으로 고쳤다.
  - 화면 테스트의 시각 표기 기대값을 실제 한국어 형식("오후 5:00")으로 고쳤다.
  - 화면 테스트 상세 픽스처에서 "재확인 필요" 상태를 명시했다.
  - 운영 결함은 없었다.
- **farm-login-app 진단:** 기존 4개 파일을 수정 전에 진단 실행했다(48개 중 1개 실패: `/me` 고정 횟수). 원인은 아래 3장에 적었다.

## 3. 갱신한 기존 프런트 테스트 (새 계약 반영, 기존 단언 유지)

| 파일 | 이전 기대 | 바꾼 기대·mock | 이유 |
|---|---|---|---|
| `farm-login-app` "재마운트(새로고침 해당)" | `/me` 정확히 4회 | `/me` = 4 + (근로자 summary·지원 내역 목록 요청 수) × 2. 고용주 단계에서 두 API 요청 없음을 추가 단언. `/me`·summary·목록을 정상 응답으로 고정 | 근로자 홈·MY가 summary를 조회하고, MY 기본 화면 '지원한 일자리'가 실제 목록을 조회한다. 둘 다 요청 전후 `/me` 확인을 한다. 로그인 복원·역할 표시·공고 목록 1회·로그인 요청 없음 단언은 그대로다. |
| `farm-job-list-app` beforeEach | (summary 모의 없음 → 599) | summary 200 `{totalCount:0}` 추가 | 모의하지 않으면 summary 오류의 `[role=alert]` "다시 조회" 버튼이 "목록 서버 오류 → 다시 조회" 단언을 대신 만족시킬 수 있어, 단언의 의미를 유지하려고 추가했다. 단언 변경 없음. |
| `farm-insurance-guide-app` beforeEach | (summary 모의 없음) | summary 200 `{totalCount:0}` 추가 | summary 조회 중 문구도 `p.fine[role=status]`라 보험 안내 문구 단언(`guideNotice`)과 섞일 수 있다. 단언 변경 없음. |
| `farm-work-period` | 1일·7일·30일·직접 설정 | 3개 추가: 선택지 순서(전체 기간 포함), 전체 기간 = 빈 범위, 빈 범위는 상태만 적용(한쪽만 빈 범위는 빈 결과) | 전체 기간 추가. 기존 6개 단언은 그대로다. |

## 4. 서버 단위 테스트로 검증한 범위

### MyApplicationApiTest `RangeSummary` (standalone MockMvc + 실제 서비스·매퍼 + 저장소 mock)
- **기간 없는 기존 호출:** 날짜를 생략하면 `findCurrent`를 그대로 쓰고, Page 응답 키는 `items`·`nextCursor`·`hasMore`만 있다.
- **기간 조회:** `fromDate`·`toDate`를 주면 200·no-store이고 `findCurrentInRange(상태, limit+1, from, to)`를 호출한다.
- **400 `INVALID_REQUEST`(10종, 조회 없음):** 한쪽 누락, 빈 값, 역전, 2026-02-30, 한 자리 일, 시각 포함, 0000년
- **중복 파라미터:** `fromDate`·`toDate` 중복은 400이다.
- **400 `INVALID_CURSOR`:** 기간이 다르거나 기간이 없는 커서
- **역할:** 고용주는 날짜 오류보다 403이 먼저다.
- **cardSummary JSON:**
  - LATEST: 근무일 `YYYY-MM-DD`, 시각 `+09:00`, 코드명, 18개 키
  - AGREED: 기존 `item.workDate`는 최신 모집일을 유지하고, 카드 근무일은 약정일이다. 약정일이 없으면 카드 근무일은 null(PARTIAL)이다.
- **`GET /summary`:**
  - 200·no-store, 키는 `totalCount` 하나뿐이다. 0건과 3건을 확인했다.
  - 쿼리의 `workerId`·`memberId`·상태·기간을 무시하고 principal 본인으로 `countCurrent`를 호출한다.
  - 목록·기간·상세 조회는 호출하지 않는다.
- **summary 역할:** 고용주·모르는 역할·회원 없음·principal 없음은 403이고 저장소 조회가 없다.
- **summary 오류:** DataAccess·트랜잭션 오류는 503, 그 밖은 500, 회원 조회 DB 오류는 503이다. 내부 정보는 노출하지 않는다.

### MyApplicationQueryServiceTest `RangeAndCount` (저장소 mock)
- **전체 기간과 기간 조회 분기:** 날짜 생략(4인자·6인자 null)은 전체 기간 조회다. 두 날짜가 있으면 기간 조회이고, 같은 날 범위와 limit 100(→101)도 허용한다.
- **잘못된 날짜 16종:** 전각 숫자, `+` 부호, 앞 공백 등을 포함해 모두 `INVALID_REQUEST`이고 저장소 호출이 없다.
- **기존 검증 유지:** 기간이 있어도 상태·limit 검증은 그대로이고, 고용주는 날짜 오류보다 AccessDenied가 먼저다.
- **기간 다음 페이지:** 커서는 `ALL@2026-12-01@2026-12-31`에 묶인다. 2페이지는 앵커의 정렬 시각·ID 경계와 같은 기간으로 조회하고, 마지막 페이지의 커서는 null이다.
- **커서 거절 7종(목록 조회 없음):** 기간 변경 2종, 기간 없는 호출, 기간 없는 커서, 상태 변경, 다른 계정, HISTORY 종류
- **앵커:** 본인 지원이 아니면 `INVALID_CURSOR`다.
- **`count`:** `countCurrent` 값을 그대로 반환한다(0·1·37). 목록·기간·과거 조회는 호출하지 않는다. WORKER가 아니거나 회원이 없으면 AccessDenied다.

### ApplicationConditionMapperTest `CardSummary` · WorkGroup (실제 매퍼 + 가상 조회 행)
- **확정 없음(LATEST):** 최신 모집 근무일·작업지·작목/작업 코드와 이름·작업군·일급·시각(+09:00)을 쓰고 AVAILABLE이다.
- **확정 있음(AGREED):** 약정 값을 쓰고, 기존 `item.workDate`는 최신 모집일을 그대로 둔다.
- **약정 항목 누락 8종:** 근무일·작업지·작목·작업·작업군·시작·종료·시간대가 없으면 각 값은 null이고 `unavailableFields`에 들어가며 PARTIAL이다. 최신 모집 값으로 채우지 않는다. 일급 누락은 APP04-F01이다.
- **약정 값이 모두 비어도:** 일급 외 값이 모두 비어도 AGREED를 유지하고 LATEST로 바꾸지 않는다.
- **확정 없음에서 최신 값 누락:** 지원 당시 이력 값으로도 채우지 않는다.
- **완료·취소·조기 종료:** 모두 AGREED를 쓰고, 변경 유형·사유·기상 사유·실제 적용 시각과 completedAt을 보존한다.
- **자정 통과·24시간 초과:** 카드 근무일은 시작일이고 종료 날짜를 보존한다.
- **기존 필드:** 미선정 사유·조건 확인 정보는 그대로 유지한다.
- **작업군:** 약정 작업군을 쓰고, 약정 작업군이 없으면 공고 작업군으로 채우지 않는다. 확정 전에는 최신 공고 작업군을 쓰고, 공고 작업군이 없으면 확인 불가로 표시한다.

### ApplicationHistoryCursorTest
- 기간 커서는 같은 상태·기간이면 앵커를 반환한다.
- 기간·상태·계정·종류가 다르거나 기간 없는 커서이면 `INVALID_CURSOR`다.

### MyApplicationQueryRepositoryDeclarationTest (SQL 문자열 검사 — 실제 MySQL 실행 결과 아님)
- **`findCurrentInRange`:**
  - 본인·현재 회차·상태식·정렬 경계·limit은 `findCurrent`와 같고, SELECT·FROM 부분도 동일하다.
  - 카드 근무일식으로 `>= :fromDate`, `<= :toDate`를 비교해 양 끝 날짜를 포함한다.
  - 쓰기 문이 없다.
- **`CARD_WORK_DATE`:**
  - 정확히 `case when assignment.id is not null then assignment.agreed_work_date else schedule.work_date end`다.
  - `coalesce`·`ifnull`이 없어 누락 약정일을 모집일로 보완하지 않는다. 따라서 약정일이 null이면 비교 결과도 null이고, 근무일 미확인 내역은 기간 조회에서 빠진다.
- **`countCurrent`:**
  - 정확히 `select count(*) from application where worker_id = :workerId and is_current = 1`이다.
  - 상태·기간·커서·limit 조건이 없다.

## 5. 프런트 단위 테스트로 검증한 범위

### API (`farm-app-history-api`, 80)
- **요청:**
  - 순서는 `/me` → 조회 → `/me`다.
  - GET, same-origin, no-store, redirect error, `Accept` 헤더 하나만 쓴다.
  - 목록 쿼리 순서는 status·limit·fromDate·toDate·cursor이고, 회원 ID는 보내지 않는다.
  - summary·상세·과거 회차(커서 포함) URL을 확인했다.
- **요청 전 거절 17종(fetch 없음):** 회원 ID, limit(0·101·소수), 상태, 기간(한쪽, 역전, 없는 날짜, 한 자리, 0000년), 상세·과거 회차 ID
- **세션:**
  - 조회 전 `/me`가 401·다른 근로자·고용주이면 요청 없이 401이다.
  - 조회 후 같은 세 경우에는 받은 목록을 반환하지 않고 401이다.
  - `/me` 500은 상태를 보존한 일반 오류다.
- **오류 분류:**
  - 401은 JSON·깨진 JSON·HTML·빈 본문 모두, 403은 깨진 JSON에서도 상태와 로그인 안내를 유지한다.
  - 404, 400, `INVALID_CURSOR`, 503, 500은 상태·코드를 보존하고, 서버 원문 메시지는 노출하지 않는다.
  - 200인데 HTML·깨진 JSON·Content-Type 없음이면 거절한다.
- **목록 응답 거절 22종:** 구조, 101건, hasMore와 커서 불일치, 빈 커서, 257자 커서, 중복 ID, 과거 회차 혼입, 상태, 비교 상태, 조건 확인 누락, 날짜·시각 형식, 음수 일급, 배열 형식, LATEST·AGREED와 약정 불일치, cardSummary 없음, 가용성, ID 0, 버전 0
- **필터와 기간 검사:**
  - 상태 필터와 다른 항목, limit 초과는 거절한다.
  - 기간 조회에서 카드 근무일은 양 끝을 포함하고, 범위 밖이거나 미확인이면 거절한다.
- **전체 기간에서 허용하는 값:** UNKNOWN 상태, 근무일 미확인, 기존 지원 시각, 약정의 일부 누락. 기존 `workDate`와 카드 근무일은 따로 유지한다.
- **상세·과거 회차·건수:**
  - 상세는 ID 불일치·조건 형식·약정·변경 기록 오류를 거절하고, 약정·변경·nullable 휴게·좌표는 허용한다.
  - 과거 회차는 현재 회차가 섞이거나 `currentApplicationId` 형식이 틀리면 거절하고, null은 허용한다.
  - 건수는 음수·소수·문자열·누락·배열을 거절하고(0으로 바꾸지 않음), 실제 0건은 0으로 반환한다.
- **시간 제한과 중단:**
  - 응답 대기와 본문 수신 모두 15초 제한으로 중단한다.
  - 호출자가 중단하면 요청을 중단하고, 이미 중단된 신호면 요청하지 않는다.
  - 성공·실패 모두 타이머와 리스너를 정리한다.
- **저장:** 브라우저 저장소에 남기지 않는다.

### 훅 (`farm-app-history-hook`, 25)
- **첫 조회와 조건 변경:**
  - memberId가 null이면 요청하지 않는다. 첫 조회는 로딩 후 항목을 보여준다.
  - 상태·기간·개수를 바꾸면 커서 없이 첫 페이지를 다시 조회하고, 이전 목록과 hasMore는 즉시 숨긴다.
  - 이전 조건의 늦은 응답은 무시하고, refresh는 다시 조회한다.
- **다음 페이지:**
  - 커서로 이어 붙이고, 중복 지원 ID는 한 번만(최신 값으로) 남긴다. 중복 호출해도 요청은 1회다.
  - 실패하면 기존 목록을 유지하고 같은 커서로 재시도한다.
  - 같은 커서가 반복되는 응답은 붙이지 않고 오류로 처리한다.
  - 401이면 목록을 숨기고, 조건 변경 뒤 늦게 온 다음 페이지는 무시한다.
- **계정·종료·세션:** 첫 조회 403은 빈 목록이다. 계정 변경·로그아웃이면 이전 목록을 숨기고 이전 회원의 늦은 응답을 무시한다. 언마운트하면 요청을 중단한다.
- **과거 회차·상세:**
  - 과거 회차는 `currentApplicationId`와 다음 페이지를 목록과 독립적으로 다루고, 오류도 따로 표시한다.
  - 상세는 오류 후 refresh로 다시 조회하고, 다른 지원으로 바꾸면 이전 상세의 늦은 응답을 무시한다.
- **건수:** 조회 중(null·loading)과 실제 0건을 구분하고, 실패는 null과 error로 남는다(0이 아님). refresh, 위치 변경 시 재조회, 이전 회원의 늦은 건수 무시를 확인했다.

### 화면 (`farm-app-history-screens`, 24 — `FarmApplicationHistory` 직접 렌더링)
- **기본 진입과 필터:**
  - 기본값은 전체 기간·전체 상태·20건이고, 날짜 파라미터가 없으며 안내 문구가 보인다.
  - 상태 필터 7종을 각각 확인했다.
  - 기간: 지난 1·7·30일(오늘 포함), 예정 7일, 전체 기간으로 복귀하면 날짜 없음. 전체 기간에서 지난/예정을 누르면 30일로 바뀐다.
  - 직접 설정은 입력한 범위로 조회하고, 역전 범위는 오류 안내만 하고 요청하지 않는다.
  - 개수를 바꾸면 limit이 반영된다.
  - 다음 페이지 버튼은 이어 붙이고, 실패하면 목록을 유지한 채 "다시 조회"로 복구한다. 목록 503은 다시 조회, 401은 로그인 확인 콜백이다.
- **카드:**
  - LATEST와 AGREED의 출처·날짜·작업지·시간·작목·작업군·일급 표기를 확인했다. AGREED 카드는 기존 `item.workDate`가 아닌 카드 근무일을 쓴다.
  - "22:00–다음 날 06:00", "08:00–2일 뒤 09:00" 표기를 확인했다.
  - 근무일 미확인 카드도 전체 기간에서 표시되고, 각 항목은 "확인 필요"로 나오며 기존 workDate로 채우지 않는다.
  - 완료일자·취소 사유·조기 종료 시각·미선정 사유·UNKNOWN 표기를 확인했다.
  - 조건 변경은 재확인 필요와 재확인 완료로 구분되고, 비교 불가는 확인 필요로 표시된다.
- **상세:**
  - 지원 당시, 최신 모집, 확정 약정 조건 3묶음이 구분되고, 변경 항목·버전과 "조회만으로 동의 아님" 안내가 보인다. 취소·재확인 버튼은 없다.
  - 기록 누락은 "기록 확인 불가"로 표시하고 "휴게 없음"이나 "변경 없음"으로 단정하지 않는다. 실제 휴게가 없을 때만 "휴게 없음"이다.
- **과거 회차:** 펼칠 때만 조회하고, 과거 카드는 그 ID로 상세를 열며, "현재 회차 상세 보기"를 제공한다.
- **세션 변경:** 상세 401, 상세 조회 후 계정 변경, 과거 회차 401, 원래 공고 401이면 목록과 상세를 숨기고 로그인 확인만 보여준다.
- **원래 공고 보기:** 응답 전에는 이동하지 않고, 서버 공고 상세를 읽은 뒤 서버 공고 카드로 콜백한다.
- **쓰기 없음:** 모든 테스트에서 POST·PUT·DELETE가 없고, 모의 works 저장소도 바뀌지 않는다.

### App 연결 (`farm-app-history-app`, 10)
- **건수 표시:**
  - 홈과 MY가 summary의 같은 37건을 쓰고, 날짜별 현재 회차 기준 안내가 보인다.
  - 브라우저 모의 works(같은 공고 2일)를 건수나 목록에 합치지 않는다.
  - 조회 중과 실패는 "—건", 실제 0건은 "0건"이며, 실패하면 "다시 조회"로 복구한다.
  - 건수 401이면 근로자 화면 대신 로그인 확인을 보여준다.
  - 고용주는 summary와 목록을 요청하지 않는다.
- **건수 클릭과 내 근무:**
  - 홈 건수를 누르면 전체 기간·전체 상태·20건으로 조회한다. MY에서 상태를 바꾼 뒤 건수를 다시 누르면 초기화된다.
  - 내 근무 탭 → 목록 → 상세 → 원래 공고 보기는 서버 공고 상세를 조회한 뒤 기존 공고 화면(날짜 선택)으로 이동하고, 지원 POST는 없다.
- **APP-02와의 공존:**
  - 지원 201 뒤 미가입 보험 안내가 유지되고, 상세 화면에서는 건수를 조회하지 않으며, 홈에 돌아오면 새 건수를 조회한다.
  - 미확정 상태에서 같은 요청으로 재확인할 때 요청 키가 유지되고, 그동안 건수 조회는 없다.
- **쓰기 없음:** 모든 테스트에서 지원 내역 쓰기 요청이 없다.

## 6. 소스로만 확인한 내용·관찰 사항 (결함 아님)

1. **전체 건수와 전체 목록이 다를 수 있다.** (실제 DB로 확인 불가)
   - `countCurrent`는 `application`만 센다.
   - 목록은 `work_schedule`·`job_posting`을 inner join하고 `work_change`를 left join한다.
   - 따라서 일정·공고 행이 없는 현재 지원이나 확정 근무당 변경 기록이 여러 개인 경우 "홈·MY 건수"와 "전체 기간·전체 상태 목록의 총 개수"가 달라질 수 있다.
   - FK·유일성 제약으로 막히는지는 이번에 확인하지 않았다.
2. **같은 회원으로 확인돼도 지원 내역 화면이 오류로 남는다.**
   - 지원 내역 화면의 세션 오류(`sessionError`)는 "로그인 상태 확인"으로 같은 회원임이 확인돼도 해제되지 않는다.
   - 탭을 다시 진입하면(키 변경) 복구된다. 이전 자료를 숨긴다는 요구는 만족한다.
3. **`currentApplicationId`가 0이어도 통과한다.** 과거 회차 응답 검증은 null 또는 0 이상 정수를 허용한다(서버는 양수 ID만 만든다).
4. **건수 조회 401이면 화면 전체가 바뀐다.** 근로자 홈·MY에서 건수 조회가 401이면 화면 본문 전체가 로그인 확인으로 대체된다(의도된 설계로 보이며 테스트로 확인).
5. **외부 날씨 요청은 모의 fetch로만 기록됐다.** App 렌더링 시 기존 날씨 요청(open-meteo URL)이 있었지만 모의 fetch로 기록·중단됐을 뿐 실제 네트워크로 나가지 않았다. 이번 변경과 무관한 기존 동작이다.

## 7. 미검증 범위

- 실제 Spring Security 체인: 비로그인 401, `hasRole`, 세션·CSRF
- standalone MockMvc는 principal을 직접 넣은 결과다.
- 실제 MySQL 실행: 기간 검색 결과, 양 끝 날짜, 근무일 미확인 제외, 정렬·커서 경계, `count(*)` 집계, JOIN 중복, 인덱스
- 실제 농업 서버 HTTP, 프록시(`/api/farm`), 실제 브라우저, 여러 탭, 실제 15초 타이머
- 사용자 수동 시연(이번에는 생략)
- 지정 외 테스트: 보험 API·관리자·APP-02 독립 테스트 등. integrationTest·fullTest·전체 테스트·커버리지·빌드·린트도 실행하지 않았다.

## 8. 추가·수정한 파일

신규:
- `user-web/tests/farm-app-history-support.mjs` (공용 픽스처, 단독 실행 대상 아님)
- `user-web/tests/farm-app-history-api.test.mjs`
- `user-web/tests/farm-app-history-hook.test.mjs`
- `user-web/tests/farm-app-history-screens.test.mjs`
- `user-web/tests/farm-app-history-app.test.mjs`

수정(추가만, 기존 줄 삭제 0):
- `farm-api/src/test/java/com/wonday/farm/application/api/MyApplicationApiTest.java` (+156)
- `.../service/MyApplicationQueryServiceTest.java` (+126)
- `.../service/ApplicationConditionMapperTest.java` (+178, known-defect 재현 포함)
- `.../service/ApplicationConditionMapperWorkGroupTest.java` (+22)
- `.../validation/ApplicationHistoryCursorTest.java` (+15)
- `.../repository/MyApplicationQueryRepositoryDeclarationTest.java` (+37)
- `user-web/tests/farm-work-period.test.mjs` (+26)
- `user-web/tests/farm-job-list-app.test.mjs` (+3)

수정(기대값·mock 갱신, 3장 참조):
- `user-web/tests/farm-login-app.test.mjs` (+15/−5)
- `user-web/tests/farm-insurance-guide-app.test.mjs` (+4/−1, 문장 끝 `;` 위치 이동)

이 폴더의 기록:
- `VERIFICATION_REPORT.md`, `FIX_REQUEST.md`
- `java-run1-command.txt`, `java-run1-output.txt`
- `java-known-defect-command.txt`, `java-known-defect-output.txt`
- `node-run1-command.txt`, `node-run1-output.txt`

운영 코드·의존성·설정·문서는 수정하지 않았고, 브랜치 전환·git add·커밋·푸시는 하지 않았다.
