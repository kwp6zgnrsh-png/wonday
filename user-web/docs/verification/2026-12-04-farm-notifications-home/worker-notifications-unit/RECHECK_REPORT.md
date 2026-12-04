# 근로자 지원·근무 알림 단위 검증 (2026-12-04)

- 검증자: Claude (테스트 작성·실행만, 운영 코드 수정 없음)
- 위치: `C:\Users\HCB\.codex\worktrees\farm-notifications-home\wonday`
- 순서: 고용주 알림 → 홈 탭 → **이 검증**. 같은 폴더에서 차례로 실행했고 병렬 실행은 하지 않았습니다.
- 각 실행 결과는 따로 적었고 합산하지 않았습니다.

## 1. 작업 전후 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-notifications-home | 같음 |
| HEAD | fa3156f055cf… | 같음 |
| MERGE_HEAD | ff38ff5c39fc… | 같음 |
| 스테이징 | 615개, 충돌 0 | 같음 |
| 인덱스 해시 | b53f71af1266… | 같음 |
| 작업 트리 수정 파일 | 0 | 0 |
| 공유 `node_modules/.vite`·`.vite-temp` 시각 | 10:18:52 / 10:18:51 | 같음 |
| `node_modules/.tmp` (tsc 전후) | — | 변화 없음 |

- 상태 차이는 새 테스트 파일 7개(아래)뿐입니다.
- 앞선 두 검증의 테스트·helper·기록은 그대로 두었습니다.
- 개인 vite 캐시 폴더는 이 worktree 안에만 만들었고, 실행 뒤 삭제했습니다.

## 2. 새로 만든 테스트

- `farm-api/src/test/java/com/wonday/farm/notification/WorkerNotificationApiTest.java` (9개)
- `farm-api/src/test/java/com/wonday/farm/notification/WorkerNotificationEventsTest.java` (23개)
- `user-web/tests/farm-worker-notifications-support.mjs` (공용 픽스처, 단독 실행 안 됨)
- `user-web/tests/farm-worker-notifications-api.test.mjs`
- `user-web/tests/farm-worker-notifications-hook.test.mjs`
- `user-web/tests/farm-worker-notifications-screen.test.mjs`
- `user-web/tests/farm-worker-notifications-app.test.mjs`

`NotificationTestSupport` 같은 기존 테스트 파일은 고치지 않았습니다. 기존 테스트의 기대값도 바꾸지 않았습니다.

## 3. 실행 결과 (실행마다 따로 적음)

### Java

| 실행 | 대상 | 결과 | 기록 |
|---|---|---|---|
| compile | `compileJava compileTestJava` | 성공 | — |
| run1 | WorkerNotificationApiTest | 9/9 | logs/java-results-run1 |
| run1 | WorkerNotificationEventsTest | 23/23 | logs/java-results-run1 |
| existing-run1 | 영향받는 기존 업무 서비스 테스트 14개 클래스 | **521/522 (실패 1)** | logs/java-existing-results-run1 |

기존 테스트 14개 클래스의 결과 (모두 클래스 이름으로 지정해 실행):

| 클래스 | 결과 |
|---|---|
| WorkSelectionServiceTest | 38/38 |
| WorkSelectionWorkGroupTest | 12/12 |
| RecruitmentCloseServiceTest | 52/52 |
| WorkCancellationAllServiceTest | 36/36 |
| WorkScheduleUpdateServiceTest | 95/95 |
| WorkGroupUpdateServiceTest | 38/38 |
| WorkScheduleCancelServiceTest | 54/54 |
| WorkCompletionServiceTest | **40/41** |
| WorkChangeRecorderTest | 41/41 |
| WorkChangeRecorderCancellationTest | 47/47 |
| WorkChangeRecorderEarlyEndTest | 42/42 |
| WorkChangeRecorderCompletionTest | 11/11 |
| WorkCancellationServiceTest | 8/8 |
| WorkEarlyEndServiceTest | 7/7 |

### 프런트 (파일마다 프로세스 1개)

| 파일 | run1 | run2 |
|---|---|---|
| farm-worker-notifications-api | 41/41 | 41/41 |
| farm-worker-notifications-hook | **22/23** | **22/23** |
| farm-worker-notifications-screen | 12/12 | 12/12 |
| farm-worker-notifications-app | 7/9 | 9/9 |

- app run1의 실패 2건은 테스트 쪽 문제였습니다. 내 지원 목록 조회(`GET /api/farm/me/applications?status=ALL&limit=20`)의 모의 응답이 빠져 있었습니다. 모의만 추가했고 기대값과 예상 밖 요청 검사는 그대로입니다. 그 뒤 run2에서 네 파일을 모두 다시 돌렸습니다.
- `node --check` 5개 파일 통과.
- `tsc --noEmit -p tsconfig.app.json` 종료 코드 0.
- eslint(farmNotificationApi.ts, useFarmNotifications.ts, FarmNotifications.tsx, App.tsx) 종료 코드 0.

## 4. 발견한 문제

### N-1 (P2, 고용주 검증에서 이미 보고, 근로자 경로에서도 재현)

**증상**
- 읽음 PUT이 진행되는 동안 창이 일반 blur 되고, 그 PUT이 성공하는 경우입니다.
- 이때 `useFarmNotifications`는 `setAttempt`로 effect를 다시 실행합니다.
- 그런데 effect는 `!foreground.current`이면 바로 반환하므로 blur·focus 리스너를 다시 등록하지 않습니다.
- 그래서 focus가 와도 복구되지 않고, 새로고침 전까지 알림 화면이 "창으로 돌아오면…" 상태에 머뭅니다.

**재현**
- `farm-worker-notifications-hook` "일반 blur: … focus 재확인 뒤 성공 표시" (run1·run2 모두 실패).
- 87행 `hook.ready` 기대값은 true, 실제 false.

**영향**
- 요구사항 8번 "일반 blur는 요청을 유지"는 지켜집니다.
- 하지만 같은 회원이 돌아왔을 때 자동으로 복구되지 않습니다.
- 새 결함이 아니라 같은 결함 N-1입니다.

### E-1 (P3, 기존 테스트와 충돌)

**증상**
- `WorkCompletionServiceTest$Isolation_` "보험 변경 피드 의존성이 없다: 생성자 필드는 회원·근무·변경 저장소와 Clock뿐"이 실패합니다.
- 이 테스트는 main과 같은 내용입니다.
- 운영 코드에 `NotificationWriter notifications` 필드가 추가되어, 필드 집합을 정확히 비교하는 단언이 깨졌습니다.

**판단**
- 동작 결함이 아니라 계약 테스트와 맞지 않는 문제입니다.
- 원래 의도는 "보험 피드 의존 없음"이므로, 개발 측이 기대값을 바꿀지 또는 의존 방식을 다르게 할지 정해야 합니다.
- 검증자는 기존 테스트를 고치지 않았습니다.

## 5. 검증 항목별 결과

1. **새 성공에서만 생성 — 통과** (mock 확인)
   - 선정: `saveAndFlush` 뒤 `selected(501, 7001)` 1회. 같은 선정 재요청(기존 약정)·정원 마감·과거 회차는 0회.
   - 모집 마감: 현재 회차 PENDING(8004)만 `closed`. 선정·기존 미선정·과거 회차 7990은 0회. 같은 키 재요청·이미 CLOSED의 새 키도 0회.
   - 날짜 전체 취소: 대기자는 `cancelledPending(8004, "all:201")`, 확정 근무는 `assignmentChanged(7001/7002, false)`. 재요청은 0회.
   - 일정 조건 변경: `changed(11, 2)`. 같은 조건은 0회. 확정 근무가 있거나 버전이 충돌하면 0회.
   - 작업군 변경: 모집 중 날짜마다 새 버전으로 `changed`. REMOVED 날짜·같은 작업군은 0회.
   - 날짜 모집 취소: `cancelledSchedule(11, 1)`. REMOVED 재요청은 0회.
   - 개인 취소: `assignmentChanged(31, 77, false)`. 같은 내용 재요청·시작 뒤 요청은 0회.
   - 조기 종료: `assignmentChanged(31, 77, true)`. 같은 내용 재요청은 0회.
   - 완료: `completed(31)`. 종료 전 요청·이미 완료는 0회.
2. **근로자 알림을 만들지 않는 경로 — 통과** (정적 확인)
   - 지원 취소(ApplicationWithdrawalService)·조건 재확인(ConditionConfirmationService)에는 알림 작성기 필드가 없습니다.
   - 사유 보완(`reviseReason`)·`recordValidatedChange`는 `notifications.`를 호출하지 않습니다.
   - 본인 지원 접수(`applied`)는 고용주 수신 SQL뿐입니다.
   - 소급 생성이 없다는 점은 화면 안내 문구와 Writer에 일괄 생성 경로가 없다는 것으로만 확인했습니다.
3. **조건 변경 대상 — 통과** (가짜 JDBC)
   - `changed`·`cancelledSchedule`은 `work_schedule_id=? and is_current=1 and status='PENDING'`인 지원만 대상으로 합니다.
   - 수신자는 `app.worker_id`입니다.
   - 근무일은 `coalesce(a.agreed_work_date, s.work_date)`로 약정일을 우선합니다.
   - 키는 `terms:{일정}:{버전}:{지원}` 형식입니다.
4. **트랜잭션·flush·UNIQUE — mock·정적 확인만**
   - Writer는 `flush` 다음에 `insert`합니다. `on duplicate key update id=farm_notification.id`를 씁니다.
   - 알림 저장이 실패하면 선정이 실패로 전파됩니다.
   - V23에 `uq_farm_notification_event`·인덱스 2개가 있다는 것은 SQL 파일로 확인했습니다.
   - **실제 DB 롤백·UNIQUE 위반 동작은 검증하지 않았습니다.**
5. **본인 알림만 조회·읽음 — 통과**
   - 모든 SQL에 `recipient_id=? and recipient_role='WORKER'` 조건이 붙습니다.
   - 최신순이고, ALL/UNREAD·건수 조회가 됩니다.
   - 커서는 `WORKER:필터`에 묶입니다. 다른 근로자·고용주 역할·다른 필터의 커서는 거부됩니다.
   - 다른 근로자의 알림을 읽으려 하면 404입니다. 결과가 없으면 빈 목록입니다.
   - 근로자 항목의 `workerName`은 null입니다. 응답에 섞여 온 연락처·이력서·사유 값은 버리거나 화면에 보이지 않습니다.
6. **읽음 PUT — 통과**
   - 요청 순서는 세션 확인 → CSRF → 세션 확인 → PUT → 세션 확인입니다.
   - 전송 전 실패(CSRF, 세션 변경)에서는 PUT이 없고 미확정도 아닙니다.
   - 전송 후 500·응답 유실·깨진 응답·시간 초과·이탈은 미확정 처리됩니다. 404·400은 미확정이 아닙니다.
   - 같은 알림을 다시 보내면 최초 readAt을 그대로 받습니다.
   - 재확인 전처리에 실패해도 미확정은 유지되고, 이전 성공도 유지됩니다.
7. **재진입·재인증 — 부분 통과**
   - 같은 근로자가 blur→focus 하면 다시 조회하고 PUT은 없습니다.
   - 계정 변경·같은 ID의 역할 전환에서는 이전 목록·성공·미확정이 숨겨지고, 원래 계정으로 돌아오면 그 계정의 기록만 복원됩니다.
   - 단, PUT이 blur 중에 성공한 경우는 N-1 때문에 복구되지 않습니다.
8. **blur·pagehide·이탈 — 통과 (N-1 제외)**
   - 일반 blur는 PUT을 유지합니다.
   - pagehide·탭 숨김은 PUT을 중단합니다.
   - blur 뒤 늦게 온 GET 응답은 무시됩니다.
   - 늦게 성공한 PUT으로 자동 상세 이동이 일어나지 않습니다(화면·App 모두 확인).
9. **상세 이동 — 통과** (App)
   - 읽지 않은 알림은 PUT 성공 뒤에만 이동합니다. 해당 지원 ID(501)의 내 지원 상세를 조회하고 다른 지원(502)은 조회하지 않습니다.
   - 이미 읽은 알림은 PUT 없이 이동합니다.
   - "← 알림으로"로 돌아올 때 자동 PUT이 없습니다.
   - 열람만으로 일어나는 쓰기 요청은 없습니다(afterEach에서 읽음 PUT 외 모든 쓰기를 검사).
10. **기존 지원 취소·조건 재확인·변경 사유 연결 — 연결만 확인**
    - App이 알림에서 연 상세에도 기존 actions를 넘기는 것은 소스로 확인했습니다.
    - 각 동작과 요청 수명은 기존 해당 테스트가 담당하며, 이번 범위에서는 실행하지 않았습니다.

## 6. V20~V23 정적 확인 (실행하지 않음)

- 마이그레이션 파일은 V1~V23이 연속입니다.
- FlywayMigrationTests의 기대값은 23/20/4/2/1입니다(31·90·211·228·259행).
- V20 `ck_application_not_selected_reason` 검사, V21 worker_resume 컬럼, V22 worker_job_preferences 컬럼, V23 farm_notification 컬럼과 빈 테이블 검사가 그대로 있습니다.
- 관찰(이전 보고와 같음): Flyway 테스트는 V23의 UNIQUE와 인덱스를 단언하지 않습니다. SQL 파일에는 있습니다.
- DB·Flyway·통합 테스트는 실행하지 않았습니다.

## 7. 검증하지 않은 것

- 실제 MySQL의 롤백, UNIQUE 위반, ON DUPLICATE KEY 동작, INSERT…SELECT 결과, 잠금
- 실제 Spring Security 체인(익명 401·역할 403·CSRF 필터)
- 실제 브라우저 포커스·가시성 이벤트(jsdom 이벤트만 사용)
- 알림에서 연 상세에서 지원 취소·조건 재확인·변경 사유를 실제로 수행하는 흐름
- 전체 npm test·전체 unitTest·통합·브라우저 테스트(금지 범위)
- 실행을 주문한 기존 프런트 테스트(이번 범위에 포함되지 않음)

## 8. 기록 위치

- `logs/java-run1.log`, `logs/java-results-run1/` — 새 Java 테스트
- `logs/java-existing-run1.log`, `logs/java-existing-results-run1/` — 기존 서비스 테스트
- `logs/run1/`, `logs/run2/` — 프런트 실행 로그
- `logs/node-check.log`, `logs/tsc.log`, `logs/eslint.log`, `logs/tmp-before.txt`, `logs/tmp-after.txt`
- `before/`, `after/` — Git·캐시 스냅샷
