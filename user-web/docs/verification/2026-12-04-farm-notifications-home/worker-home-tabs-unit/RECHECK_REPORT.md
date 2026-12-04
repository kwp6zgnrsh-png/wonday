# 근로자 홈 전체·맞춤·지역별 탭 단위 테스트 (2026-12-04, 세 검증 중 두 번째)

## 결론

새 홈 탭 테스트는 모두 통과했습니다.

| 구분 | 결과 |
|---|---|
| Java 새 테스트 | 31/31 통과 |
| 관련 기존 Java 테스트(`JobPostingSearchRulesTest`) | 54/54 통과 |
| 프런트 새 테스트 | 65/65 통과 |

그러나 영향받는 기존 App 테스트 3개 파일에서 5개가 실패했습니다. 원인을 확인해 보니 운영 변경 때문입니다.

- **결함 H-1 (P2):** 근로자 홈의 기존 새로고침 아이콘과 툴바가 사라졌습니다. 새 "목록 새로고침"은 찜 건수를 다시 조회하지 않습니다. 실패 4개의 원인입니다.
- **결함 H-2 (P3):** blur 없이 focus만 일어났을 때 세션 확인이 일시적으로 실패(500)하면 홈 공고가 사라집니다. main의 기존 보장과 충돌합니다. 실패 1개의 원인입니다.
- **관찰 O-1:** `farm-login-app`의 `/me` 호출 수 검사가 1회 많아 실패했습니다. 새 홈의 세션 확인 1회 때문입니다. 설계상 예상되는 증가라서 기존 테스트의 계산식을 갱신해야 합니다.

운영 코드와 기존 테스트는 고치지 않았습니다. 실패한 기존 검사도 기대값을 바꾸지 않았습니다.

## 작업 폴더 상태 (전과 후 같음, 예상과도 같음)

| 항목 | 값 |
|---|---|
| 폴더 | `C:\Users\HCB\.codex\worktrees\farm-notifications-home\wonday` |
| 브랜치 | `codex/farm-notifications-home` |
| HEAD | `fa3156f0` |
| MERGE_HEAD | `ff38ff5c` (PR #140을 포함한 main, 병합 커밋 대기) |
| 미해결 충돌 | 0개 |
| 스테이징 | 615개 |
| 인덱스 해시 | `b53f71af…` |

- 시작 상태가 고용주 알림 검증이 끝난 뒤의 상태와 같습니다(status 비교 일치).
- 기존 파일은 바뀌지 않았습니다(`after/changed-files.txt` 비어 있음). 고용주 알림 테스트·helper·기록도 그대로입니다.
- `git status` 차이는 제가 새로 만든 미추적 파일 6개뿐입니다.
  - Java 2개: `farm-api/src/test/java/com/wonday/farm/job/service/WorkerHomeCalendarTest.java`, `.../job/api/WorkerHomeCalendarApiTest.java`
  - 프런트 4개: `user-web/tests/farm-home-tabs-support.mjs`, `farm-home-tabs-{api,screen,app}.test.mjs`
- 공유 `node_modules/.vite`·`.vite-temp`(10:18)와 `node_modules/.tmp`의 tsbuildinfo 시각은 전후가 같습니다.
- 병합 완료·취소·스테이징 변경·커밋·푸시는 하지 않았습니다.

## 1. 실행 결과

### Java (JDK 21, `--offline --no-daemon`)

| 명령 | 종료 코드 | 전체 | 통과 | 실패 | 오류 | 생략 | 로그 |
|---|---|---|---|---|---|---|---|
| `compileJava compileTestJava` | 0 | - | - | - | - | - | logs/compile.log |
| `unitTest --tests WorkerHomeCalendarTest --tests WorkerHomeCalendarApiTest --tests JobPostingSearchRulesTest` | 0 | 85 | 85 | 0 | 0 | 0 | logs/java-unit-run1.log, logs/java-results/ |

- 클래스별 결과: `WorkerHomeCalendarTest` 25, `WorkerHomeCalendarApiTest` 6, `JobPostingSearchRulesTest` 54.
- `JobPostingSearchRulesTest`를 함께 돌린 이유: 캘린더가 같은 후보 Specification(지역 OR·분류 간 AND·지역 없는 공고 처리)을 그대로 쓰기 때문입니다.
- 컴파일은 제 테스트 문법 오류 2건(복합 `var` 선언, AssertJ 타입) 때문에 두 번 실패했습니다. 고친 뒤 성공했습니다. 위 표는 마지막 실행입니다.

### 프런트 (user-web, 파일마다 별도 프로세스, `logs/run1/`)

환경 변수:

- `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-notifications-home/worker-home-tabs-unit/.vite-cache-tmp` (끝난 뒤 지움)
- `FARM_TEST_VITE_CONFIG_LOADER=runner`

| 파일 | 종료 코드 | 전체 | 통과 | 실패 | 취소 | 생략 | todo |
|---|---|---|---|---|---|---|---|
| `node --check` (새 파일 4개) | 0 | - | - | - | - | - | - |
| farm-home-tabs-api | 0 | 32 | 32 | 0 | 0 | 0 | 0 |
| farm-home-tabs-screen | 0 | 24 | 24 | 0 | 0 | 0 | 0 |
| farm-home-tabs-app | 0 | 9 | 9 | 0 | 0 | 0 | 0 |
| farm-job-list-app (기존) | 1 | 11 | 10 | 1 | 0 | 0 | 0 |
| farm-favorites-app (기존) | 1 | 146 | 143 | 3 | 0 | 0 | 0 |
| farm-login-app (기존) | 1 | 14 | 13 | 1 | 0 | 0 | 0 |
| `tsc --noEmit -p tsconfig.app.json` | 0 | - | - | - | - | - | - |
| `eslint` farmHomeApi.ts, FarmServerHomeJobs.tsx, FarmDiscovery.tsx, App.tsx | 0 (오류 0, 경고 0) | - | - | - | - | - | - |

- **기존 3개 파일 선정 이유:** 세 파일 모두 App에서 근로자 홈을 그립니다. 이제 이 홈에 `FarmServerHomeJobs`가 들어갑니다. 세 파일 모두 main(MERGE_HEAD)과 내용이 같습니다(`logs/existing-diff-*-vs-main.txt` 비어 있음).
- **작성 중 고친 제 검사:** `logs/draft/`의 App 테스트 1건은 찜 상태 조회 대상을 "홈 공고 ID만"으로 좁게 기대한 제 잘못이었습니다. App은 기본 목록 ID와 홈 ID의 합집합을 조회합니다. "표시한 공고가 포함되고 찜이 표시됨"으로 고쳤습니다.

## 2. 결함

### H-1 (P2) 근로자 홈의 새로고침 배치 변경, 새로고침이 찜 건수를 다시 조회하지 않음

**근거:**

- 원인 확인 사본 `repro/existing-failures-probe.test.mjs`의 P1(로그 `logs/probe/existing-failures-probe.log`) 결과:
  - `.farm-home-list-toolbar` 없음
  - `aria-label="목록 새로고침"` 아이콘 버튼 없음
  - 새 텍스트 버튼을 눌러도 찜 건수(`/api/farm/me/favorites/summary`) 조회가 1번에서 1번 그대로
- **원인(코드 대조):** `FarmDiscovery.tsx`의 `FarmHome`은 `serverJobsContent`가 있으면 기존 `FarmHomeJobs`를 통째로 대체합니다(`{serverJobsContent ?? <FarmHomeJobs … onRefresh=… />}`).
  - App이 넘기는 `onRefresh`(`farmPostingQuery.refresh(); farmFavoriteActions.refresh();`)와 툴바가 근로자 홈에서 더 이상 쓰이지 않습니다.
  - 새 버튼은 `query.refresh()`와 캘린더 재조회만 합니다.
- **영향받는 기존 검사(main과 같은 파일):**
  - farm-job-list-app "홈 새로고침 아이콘은 보기 방식 옆에 표시되고 목록을 다시 조회한다"
  - farm-favorites-app "홈 새로고침·MY 재진입은 건수를 다시 조회"
  - farm-favorites-app "[F-3 보강] 홈 성공: 제목으로 정확히 한 번만 이동…"
- **요청 항목과의 관계:** 1번 "기존 카드·찜·배치 유지"와 10번 "찜 … 건수 유지"에 어긋납니다.

### H-2 (P3) blur 없는 focus에서 세션 확인이 일시 실패하면 홈 공고가 사라짐

**근거:**

- 위 사본의 P2: 카드 2개 → 0개, "로그인 상태를 확인하지 못했어요." 표시.
- 기존 검사 farm-favorites-app "일시 세션 확인 실패·대기는 농업 본문을 비우지 않음"이 실패했습니다(홈 찜 버튼 없음).

**원인:** `FarmServerHomeJobs`는 모든 focus에서 `visit`을 올립니다. 그러면 세션을 다시 확인하는 동안과, 확인이 실패(500 포함)한 뒤에 본문을 숨깁니다.

**판단:** 새 안내 문서는 "창 이탈 시 결과를 가리고 복귀 때 재검증"을 요구합니다. 다만 main의 기존 테스트는 blur 없는 focus의 일시 실패에서 본문을 유지하라고 요구합니다. 두 요구가 충돌하므로 어느 쪽을 따를지 결정이 필요합니다. 더 안전한 쪽은 지금 동작이지만, 기존 보장을 바꾸는 것이라 결함으로 기록합니다.

## 3. 관찰

- **O-1 `/me` 호출 수 증가:** farm-login-app "재마운트…" 검사의 `/me` 호출 수가 기대 16에서 실제 17입니다. 사본 P3에서 근로자 홈 진입 때 `/me` 10번 중 1번이 `farmHomeApi`(홈 세션 확인)에서 나온 것을 호출 위치로 확인했습니다. 새 설계상 예상되는 증가이므로 기존 계산식에 홈 확인 1회를 반영해야 합니다(기존 테스트는 고치지 않았습니다).
- **O-2 지역 탭 첫 조회 중복:** 지역 탭에서 지역을 고르지 않으면 조건 없는 첫 페이지를 별도 query로 다시 조회합니다. 기본 목록과 같은 요청입니다. 요청한 "중복 없음"은 전체 탭 기준이라 결함으로 보지 않았습니다.
- **O-3 4096바이트 초과 오류 형식:** `getHomeCalendar`는 조건이 4096바이트를 넘으면 `try` 밖에서 일반 `Error`를 던집니다(`FarmJobApiError`가 아님). 화면에서는 이미 정규화된 저장 조건만 넘기므로 이 경로가 렌더에 닿지 않습니다. 화면 테스트에서 초과 안내와 렌더 정상 동작을 확인했습니다.
- **O-4 캘린더 API의 목록 전용 파라미터:** `/calendar`는 `dates`·`startTime`·`q`를 받아도 거절하지 않고 무시합니다(API 테스트로 확인).

## 4. 요청 항목 확인

| 항목 | 결과 | 근거 |
|---|---|---|
| 1. 세 탭·목록형/캘린더형 전환, 기존 카드·찜·배치 유지 | **일부 실패 (H-1)** | screen 탭·보기 전환·카드·찜·상세 검사는 통과. 기존 새로고침 배치가 바뀜 |
| 2. 전체 탭은 기존 query 재사용, 첫 페이지 중복 없음, 다음 페이지 버튼 1개 | 통과 | screen 처음·다음 페이지 검사, App "첫 페이지 GET 1회" |
| 3. 맞춤은 저장 조건만, 빈 조건은 안내, 분류 안 OR·분류 사이 AND | 통과 | screen 맞춤 3개, App 맞춤 탭. OR/AND는 `JobPostingSearchRulesTest`·캘린더 Specification 검사(mock Criteria) |
| 4. 지역 미선택은 전체, 표준 코드, 코드 없는 공고 제외, 맞춤·상세검색을 덮어쓰지 않음 | 통과(mock) | screen 지역 2개, App 지역 2개, API 정리 검사. 코드 없는 공고의 실제 제외는 SQL 조건 구성만 확인(`JobPostingSearchRulesTest`) |
| 5. 서버 월 집계, 첫 페이지를 전체 건수로 쓰지 않음, 날짜·공고 중복 제거 | 통과 | Java `dedupe`·`readsAllBatches`, screen "서버 월 집계 표시…" |
| 6. 서버 시각 기준 시작 전 OPEN, 정원이 찬 날짜 포함, 제외 조건, 월 경계·윤년·빈 달·잘못된 월 | 통과 | Java `fullCapacityIncluded`·`exclusions`·`dstGapAndOverlap`·`monthLength`(6)·`monthBoundary`·`invalidMonth`(11), api 월 길이·잘못된 월 |
| 7. 날짜 클릭은 같은 조건 + 날짜, 월·분류·지역 변경 시 날짜·페이지 초기화, 이달 전체·다음 페이지·재조회 | 통과 | screen 날짜 클릭·월 변경·분류 변경·지역·다음 페이지·새로고침 |
| 8. 4096바이트 초과 안내(렌더 오류 없음), 캘린더·목록 실패 구분, 실패를 0건으로 표시하지 않음 | 통과 | screen 4096 초과·실패 구분·잘못된 응답, api 잘못된 응답 9종·타임아웃 |
| 9. 세션 전후 확인, 계정·역할 변경, blur·숨김·복원, 늦은 이전 월·지역·회원 응답 차단 | 통과(H-2 별도) | api 세션 12개, screen blur·pagehide·탭 숨김·계정 3종·늦은 월·늦은 지역·blur 중 늦은 캘린더, App blur·계정 3종. 회원 전환은 App의 `key={farmMember.id}` 재마운트(코드 확인) |
| 10. 찜 상태·건수·상세 이동 유지, GET에 CSRF·쓰기 추가 없음 | **일부 실패 (H-1)** | 찜 상태·상세 이동은 통과. 모든 새 테스트 afterEach에서 쓰기 0·CSRF 0. 홈 새로고침의 찜 건수 재조회가 빠짐 |

## 5. V1~V23 정적 확인 (DB·Flyway·통합 테스트 미실행)

- **파일:** V1~V23이 23개, 연속입니다.
- **기존 마이그레이션:** main 대비 V1~V22 차이가 없습니다(`logs/migration-diff-vs-main.txt` 비어 있음).
- **Flyway 기대값:** `FlywayMigrationTests`의 `migrationsExecuted`가 23·20·4·2·1입니다(31·90·211·228·259행).
- **기존 검사 유지:** main 대비 지워진 13줄은 모두 개수·버전·이름을 V23에 맞춘 것입니다(`logs/flyway-test-diff-vs-main.txt`).
  - V20 사유 CHECK(`ck_application_not_selected_reason`)
  - V21 `assertEmptyResume`
  - V22 `assertEmptyPreferences`
  - V23 `assertEmptyNotifications`(컬럼·빈 테이블)
  - 위 검사가 신규·V3·V19·V21·V22 경로에 남아 있습니다.
- V23 SQL은 고용주 알림 검증 때와 같습니다(이번 검증 전후 해시 변화 없음).

## 한계

- 실제 DB·SQL·Flyway는 실행하지 않았습니다.
  - 지역 코드가 없는 공고의 실제 제외, EXISTS 결과, 실제 후보 순서는 확인하지 않았습니다.
  - Specification은 mock Criteria로 구성만 확인했습니다.
- 실제 Security 체인(`/api/job-postings/*` WORKER 권한), vite 프록시, 실제 브라우저 focus·blur는 확인하지 않았습니다.
- 화면 테스트의 "현재 달"은 실행 시각의 한국 날짜를 따릅니다. 테스트도 같은 계산을 씁니다.
- 일자리 화면의 지역별 지도·상세검색 UI는 대상이 아니어서 확인하지 않았습니다.
- 각 파일은 1회만 정식 실행했습니다(`logs/draft/`는 작성 중 기록이며 합산하지 않음).
- `repro/app-discovery.test.mjs`(App 배경 요청 조사)와 `repro/existing-failures-probe.test.mjs`(원인 확인)는 정식 테스트가 아닙니다.
- 이 기록 폴더 `worker-home-tabs-unit/`이 새로 생겼습니다.
