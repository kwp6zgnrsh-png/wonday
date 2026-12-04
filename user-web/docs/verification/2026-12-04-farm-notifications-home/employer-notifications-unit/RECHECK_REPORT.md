# 고용주 지원 알림 서버·프런트 단위 테스트 (2026-12-04, 세 검증 중 첫 번째)

## 결론

새 결함 1건을 찾았습니다(N-1, P2). 그 밖의 요청 항목은 모의·정적 확인 범위에서 통과했습니다.

- **N-1:** 읽음 PUT이 진행 중일 때 창에서 blur가 일어나고 그 뒤 PUT이 성공하면, 알림 화면이 다시 복구되지 않습니다. 페이지를 새로 고칠 때까지 그대로입니다.
- Java 단위 테스트는 새 테스트 43개와 기존 지원 테스트 48개가 모두 통과했습니다.
- 프런트 테스트 4개 파일 98개 중 96개가 통과했습니다. 실패한 2개는 모두 N-1을 재현하는 검사입니다.

운영 코드는 고치지 않았습니다. 실패한 검사도 기대값을 바꾸지 않고 그대로 두었습니다.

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

- 병합 완료·병합 취소·스테이징 변경·커밋·푸시는 하지 않았습니다.
- 기존 파일 중 바뀐 것은 없습니다(`after/changed-files.txt` 비어 있음).
- `git status`의 차이는 제가 새로 만든 미추적 파일 8개뿐입니다.
  - Java 3개: `farm-api/src/test/java/com/wonday/farm/notification/`의 `NotificationTestSupport.java`, `EmployerNotificationApiTest.java`, `EmployerNotificationEventsTest.java`
  - 프런트 5개: `user-web/tests/farm-employer-notifications-support.mjs`, `farm-employer-notifications-{api,hook,screen,app}.test.mjs`
- 공유 `node_modules/.vite`·`.vite-temp` 시각은 전후가 같습니다(10:18). `node_modules/.tmp`의 tsbuildinfo 시각도 tsc 실행 전후가 같습니다(`logs/tmp-before.txt`, `logs/tmp-after.txt`).
- Gradle 빌드 결과(`farm-api/build`, git 무시 대상)는 컴파일과 테스트 실행으로 갱신됐습니다.

## 1. 실행 결과

### Java (farm-api, JDK 21, `--offline --no-daemon`)

| 명령 | 종료 코드 | 전체 | 통과 | 실패 | 오류 | 생략 | 로그 |
|---|---|---|---|---|---|---|---|
| `compileJava compileTestJava` | 0 | - | - | - | - | - | logs/compile.log |
| `unitTest --tests EmployerNotificationApiTest --tests EmployerNotificationEventsTest` (1차) | 1 | 43 | 42 | 1 | 0 | 0 | logs/java-unit-run1.log |
| 같은 명령 (2차, 제 검사 문자열 수정 뒤) | 0 | 43 | 43 | 0 | 0 | 0 | logs/java-unit-run2.log, logs/java-results/ |
| `unitTest --tests JobApplicationServiceTest` (기존 지원 테스트) | 0 | 48 | 48 | 0 | 0 | 0 | logs/java-existing-apply.log, logs/java-results/ |

- **1차 실패의 원인은 제 테스트였습니다.** V23 SQL을 비교하려고 공백을 정리하는 과정에서 `)` 뒤의 공백도 지워졌습니다. 그래서 `varchar(160) not null`이라는 기대 문자열과 맞지 않았습니다. 기대 문자열을 정리된 형태(`varchar(160)not null`)로 고쳐 2차를 돌렸습니다. 확인하는 내용 자체는 줄이지 않았습니다.
- 기존 지원 테스트는 `JobApplicationServiceTest` 하나만 추가로 실행했습니다. 알림 setter가 붙은 클래스를 직접 만들어 쓰는 테스트라 영향이 있습니다. `JobApplicationApiTest`는 서비스를 mock으로 대신하므로 실행하지 않았습니다.
- 전체 `unitTest`, Flyway·통합 테스트는 실행하지 않았습니다.

### 프런트 (user-web, 파일마다 별도 프로세스)

환경 변수:

- `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-notifications-home/employer-notifications-unit/.vite-cache-tmp` (끝난 뒤 지움)
- `FARM_TEST_VITE_CONFIG_LOADER=runner`

| 명령 | 종료 코드 | 전체 | 통과 | 실패 | 취소 | 생략 | todo | 로그 |
|---|---|---|---|---|---|---|---|---|
| `node --check` (새 파일 5개) | 0 | - | - | - | - | - | - | logs/node-check.log |
| `node --test tests/farm-employer-notifications-api.test.mjs` | 0 | 47 | 47 | 0 | 0 | 0 | 0 | logs/run1/…-api.log |
| `node --test tests/farm-employer-notifications-hook.test.mjs` | 1 | 21 | 20 | 1 | 0 | 0 | 0 | logs/run1/…-hook.log |
| `node --test tests/farm-employer-notifications-screen.test.mjs` | 0 | 15 | 15 | 0 | 0 | 0 | 0 | logs/run1/…-screen.log |
| `node --test tests/farm-employer-notifications-app.test.mjs` | 1 | 15 | 14 | 1 | 0 | 0 | 0 | logs/run1/…-app.log |
| `tsc --noEmit -p tsconfig.app.json` | 0 | - | - | - | - | - | - | logs/tsc.log |
| `eslint` (farmNotificationApi.ts, useFarmNotifications.ts, FarmNotifications.tsx, App.tsx) | 0 (오류 0, 경고 0) | - | - | - | - | - | - | logs/eslint.log |

- 실패 2개는 모두 N-1 재현입니다.
- `logs/draft/`는 테스트를 작성하는 동안 돌린 기록입니다. 위 표의 결과에 넣지 않았습니다.
  - 작성 중 고친 것은 모두 제 픽스처·가정의 잘못이었습니다.
  - App 픽스처의 알림 ID를 오름차순으로 넣어서, 응답 검증이 정상적으로 거절했습니다.
  - hook 테스트에 UNREAD 처음부터 조회용 mock이 빠져 있었습니다.
  - "상세에서 뒤로" 버튼이 있다고 가정했지만 실제로는 없었습니다(관찰 O-1 참고).

## 2. 새 결함

### N-1 (P2) blur 중 읽음 성공 뒤 알림 훅이 영구히 멈춤

**재현** (hook·App 정식 검사가 실패, 대조 사본 `repro/blur-put-success-probe.test.mjs`, 로그 `logs/probe/blur-put-success-probe.log`):

1. 고용주 알림 목록이 열려 있습니다.
2. 읽지 않은 알림을 눌러 읽음 PUT이 진행 중입니다.
3. 창에서 blur가 일어납니다. 화면은 정상적으로 숨겨지고 PUT은 계속됩니다.
4. 숨긴 동안 PUT이 성공합니다. 자동 이동이 일어나지 않는 것은 정상입니다.
5. 창으로 돌아옵니다(focus).

**결과:** 알림 목록을 다시 조회하지 않고, 숨김 상태가 그대로 남습니다. 사본에서 아래 동작을 모두 해 봤지만 모두 `ready=false`이고 목록 GET이 0번이었습니다.

- focus
- pageshow
- visible로 바뀌는 visibilitychange
- `refresh()`
- 화면 비활성 뒤 다시 활성
- 다른 고용주 계정으로 전환

대조 검사로 같은 조건에서 PUT만 빼고 blur 뒤 focus를 하면, 정상적으로 다시 조회합니다(`ready=true`, GET 1번).

**원인 (코드를 읽어서 확인):** `useFarmNotifications.ts`의 조회 effect 구조 때문입니다.

- PUT 성공 처리에서 `setAttempt(n=>n+1)`을 부릅니다. 그러면 effect가 다시 실행됩니다.
- 이전 effect의 정리 함수가 focus·pageshow·pagehide·blur·visibilitychange 리스너를 모두 제거합니다.
- 새 effect는 `!foreground.current`일 때 일찍 return합니다. 그런데 이 경로에서는 리스너를 다시 등록하지 않습니다.
- `foreground.current`를 true로 되돌리는 곳은 그 리스너의 `show`뿐입니다.

그래서 한 번 이 상태에 들어가면 App이 살아 있는 동안 복구할 방법이 없습니다. 이 훅은 App 수명 동안 유지되고, 근로자 알림도 같은 훅을 씁니다.

**영향:** 고용주 하단 "이력서 알림", 상단 종 모양, MY 이력서 관리 화면이 "창으로 돌아오면 … 다시 확인해요" 안내만 보인 채 멈춥니다. 새로 고침해야 풀립니다. 알림을 누른 뒤 바로 다른 창으로 전환하는 흔한 동작으로 일어납니다. 데이터 손실은 없습니다. 근로자 경로는 이번 범위가 아니어서 실행하지 않았지만, 같은 코드 경로입니다.

**근거 검사:**

- hook: "일반 blur: 즉시 정보 숨김, 진행 PUT 유지, 늦은 성공은 자동 이동 불가(false), focus 재확인 뒤 성공 표시" — focus 뒤 `ready`가 false
- App: "읽음 진행 중 blur → 늦은 성공 → focus 복귀 시 알림을 다시 확인해 보여야 함" — 재조회 0번

## 3. 요청 항목 확인

| 항목 | 결과 | 근거 |
|---|---|---|
| 1. 새 날짜별 접수에만 알림. 이틀이면 2건, 같은 영수증 재요청이면 추가 없음 | 통과(mock) | Events `이틀 접수는 새 지원 ID마다 1건씩 2건…`, `같은 요청 키…재요청은 알림을 추가하지 않음`, `미선정 뒤 재지원은 새 회차 ID에만 알림` |
| 2. 소급 생성 없음, 실패 경로, 트랜잭션 참여·flush·사건 UNIQUE | 통과(mock·정적) | Events `실패 경로…알림 생성 없음`, `알림 저장 실패는…전파`, `apply는 @Transactional…`, Writer `JPA flush 뒤 INSERT 1회`, `ON DUPLICATE KEY…`, `소급 생성 없음`, `MANDATORY`, V23 정적 검사. 실제 DB 롤백·UNIQUE 위반은 검증하지 않았습니다. |
| 3. 본인·EMPLOYER·소유권, 다른 회원·근로자·로그아웃·역할 변경·위조 ID 차단 | 통과(mock) | Api `로그아웃…401`, `DB 역할이 근로자로 바뀐 회원…403`, `고용주 회원이 WORKER 역할로…403`, `위조·잘못된 알림 ID…400`, `다른 고용주의 알림…404`, 모든 SQL에 수신자 ID·역할 조건. 프런트 api·hook·App의 로그아웃·다른 회원·역할 변경 검사 |
| 4. 최신순·ALL/UNREAD·커서·건수·빈 결과·마지막 페이지·잘못된 응답, 실패를 0건으로 표시하지 않음 | 통과 | Api `Listing` 13개. 프런트 api 잘못된 응답 14종, hook `조회 실패…0으로 바꾸지 않음(null)` 3개, screen `건수 미확인(null)은 0이 아니라 —` |
| 5. 읽음 PUT의 CSRF·요청 전후 세션 확인·최초 readAt 보존, 전처리 실패 시 PUT 없음 | 통과 | 프런트 api `세션 → CSRF → 세션 → PUT → 세션`, `같은 알림 재요청은…최초 readAt`, `전처리 실패(…)는 PUT 없음` 5개. Java `coalesce로 최초 시각 유지`. 실제 CSRF 필터는 검증하지 않았습니다. |
| 6. 전송 후 오류·시간 초과·이탈의 미확정과 이전 성공을 따로 보존, 전처리 실패로 미확정 해제 없음, 자동 PUT 없음 | 통과 | api `전송 후 …` 7개·시간 초과·이탈, hook `전송 후 500 → 미확정 보존…`, `전송 후 20초 시간 초과`, App `읽음 500…자동 PUT 없음` |
| 7. blur는 정보만 숨기고 PUT 유지, 숨김·pagehide·이탈·계정 변경은 중단, 늦은 응답·늦은 자동 이동 차단 | **일부 실패 (N-1)** | 통과: hook pagehide·탭 숨김·계정 변경·늦은 목록 응답, App blur·pagehide·계정 3종, screen blur·pagehide·언마운트 뒤 이동 막음. 실패: blur 중 PUT 성공 뒤 focus 복구 |
| 8. 명시적으로 열고 읽음 성공 뒤 정확한 공고·날짜·지원 ID의 기존 상세로 이동, 조회·재진입만으로 쓰기 없음 | 통과 | App `읽지 않은 알림을 열면…지원 번호 101`, `이미 읽은 알림은 PUT 없이`, `상단 종 모양 진입`, `재진입…PUT 없음`, `MY 이력서 관리 진입`. App의 afterEach가 모든 테스트에서 읽음 PUT 외 쓰기 0건을 확인 |
| 9. 연락처·이력서·세부 사유를 새로 노출하지 않음 | 통과 | Writer `새로 노출하는 값은…연락처·이력서·사유 컬럼을 읽지 않음`, Api `Item` 필드 목록 고정, screen `응답에 섞여 온 연락처·이력서·사유 값은…노출하지 않음` |

## 4. V1~V23 정적 확인 (SQL·Flyway·DB는 실행하지 않음)

- **파일:** V1~V23이 하나씩, 중복·누락 없이 있습니다. Events `V1~V23이 중복·누락 없이` 검사가 classpath의 파일을 직접 셌습니다.
- **기존 마이그레이션:** main(MERGE_HEAD) 대비 V1~V22에 차이가 없습니다(`logs/migration-diff-vs-main.txt`). V23은 미추적 새 파일입니다.
- **Flyway 기대값:** 아래 값이 요청과 같고, 각 검사가 적용 버전 목록도 함께 확인합니다.
  - 신규 DB 23개
  - V3 이후 20개
  - V19 이후 4개
  - V21 이후 2개
  - V22 이후 1개
- **기존 검사 유지:** main 대비 `FlywayMigrationTests`에서 지워진 13줄은 모두 개수·버전 목록·메서드 이름을 V23에 맞춘 것입니다(`logs/flyway-test-diff-vs-main.txt`). 아래 검사는 모두 남아 있습니다.
  - V20 지원 취소 사유 CHECK 검사
  - V21 `assertEmptyResume`
  - V22 `assertEmptyPreferences`
- **V23 검사:** `assertEmptyNotifications`가 컬럼 9개와 빈 테이블을 확인합니다. 신규 DB·V19·V21·V22 경로 모두에서 부릅니다.
  - Flyway 테스트에는 사건 UNIQUE와 수신자 인덱스 검사가 없습니다(관찰 O-2).
  - 제 단위 테스트가 SQL 문장으로 UNIQUE(수신자·역할·사건 키), 목록·미읽음 인덱스, 역할 CHECK, 기존 데이터 INSERT 없음을 확인했습니다. 이것은 정적 확인이며 DB 적용 성공을 뜻하지 않습니다.

## 5. 관찰 (결함으로 보지 않음)

- **O-1 상세에서 알림으로 돌아가는 버튼 없음:** 알림으로 연 고용주 지원자 상세의 뒤로 버튼은 "← 날짜별 모집 현황으로"입니다. 알림으로 돌아가려면 하단 탭을 눌러야 합니다. `onBack={()=>nav("이력서 알림")}`은 공고를 못 불러왔을 때 나오는 "내 공고로 돌아가기" 버튼에만 연결돼 있습니다. 그런데 이 버튼은 실제로 이력서 알림으로 갑니다. 버튼 이름과 실제 이동이 다릅니다(코드를 읽어서 확인, 실행하지 않음).
- **O-2 Flyway 테스트 범위:** V23의 사건 UNIQUE·인덱스와 `title`·`worker_name`·`work_date` 컬럼은 Flyway 테스트가 확인하지 않습니다.
- **O-3 알림 주입 null 처리:** `JobApplicationService`는 `notifications != null`일 때만 알림을 만듭니다. 주입되지 않으면 조용히 건너뜁니다. setter가 `@Autowired(required=true)`라서 Spring 환경에서는 주입이 필수입니다. 이 점은 선언으로 확인했습니다.
- **O-4 PUT 뒤 계정 변경:** PUT이 200으로 끝났더라도 응답 뒤 세션 확인에서 계정이 바뀐 것으로 나오면, 그 오류는 미확정(outcomeUnknown)이 아니라 세션 변경으로 처리됩니다. 읽음은 같은 결과를 내는 요청이고, 다음 목록 조회에 readAt이 반영되므로 영향은 작다고 봤습니다(코드를 읽어서 확인, 직접 검사하지 않음).
- **O-5 커서 위조:** 커서는 서명 없는 Base64입니다. 그래도 회원·역할·필터에 묶여 있고, 모든 SQL이 수신자 조건을 걸기 때문에 위조해도 페이지 위치만 바뀝니다. 다른 고용주·다른 필터·근로자 역할의 커서가 거절되는 것을 확인했습니다.

## 한계

- 실제 DB·Flyway·SQL은 실행하지 않았습니다. INSERT…SELECT 결과, ON DUPLICATE KEY 동작, UNIQUE 위반, 트랜잭션 롤백은 확인하지 않았습니다. 호출 순서·예외 전파·선언만 확인했습니다.
- 실제 Spring Security 체인(익명 401·역할 403·CSRF 차단)은 실행하지 않았습니다. 설정 파일에 `/api/me/notifications` GET·PUT이 `hasAnyRole("WORKER","EMPLOYER")`로 되어 있는 것만 읽었습니다.
- 프런트는 jsdom과 모의 fetch로만 돌렸습니다. 실제 브라우저의 focus·blur 동작, vite 프록시(`/api/farm` → `/api`)는 확인하지 않았습니다.
- 근로자 알림 경로와 선정·마감·취소 등 다른 사건의 알림 생성은 이번 범위가 아닙니다(두 번째·세 번째 검증 대상).
- 각 파일은 1회만 정식 실행했습니다. 작성 중 실행 결과와 합산하지 않았습니다.
- 이 기록 폴더 `employer-notifications-unit/`이 새로 생겼습니다.
