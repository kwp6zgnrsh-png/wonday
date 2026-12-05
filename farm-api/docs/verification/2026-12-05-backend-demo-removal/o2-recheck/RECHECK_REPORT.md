# O-2 미사용 메서드·관련 테스트 정리 재검증 (2026-12-05)

- 검증자: Claude. 제품 코드, 테스트, 문서는 수정하지 않았습니다. 이 `o2-recheck/` 폴더만 추가했습니다.
- 상위 폴더의 기존 검증 기록(`RECHECK_REPORT.md`, `logs/` 등)은 덮어쓰지 않았습니다.
- 작업 경로: `C:\Users\HCB\.codex\worktrees\farm-remove-backend-demo\wonday` (실제 경로를 확인함)
- 브랜치: `codex/farm-remove-backend-demo`
- HEAD: `ee767fe72777164db937d29be6d26b856a18d28f` ("refactor(farm): 백엔드 확인용 간이화면 제거". 앞선 demo 제거는 이 커밋에 반영됨)
- 스테이징 0개, MERGE_HEAD 없음
- 다른 worktree에는 접근하지 않았습니다.

## 1. 결론

- **컴파일 성공:** `compileJava`·`compileTestJava`, 강제 재컴파일(`--rerun-tasks`) 모두 종료 코드 0
- **단위 테스트:** 지정한 5개 클래스, 148개 테스트가 모두 통과했습니다(종료 코드 0).
- **참조:** `recordValidatedChange`의 호출·리플렉션·소스 문자열 참조는 실행 코드와 테스트에 남아 있지 않습니다.
- **삭제된 테스트:** 14개 메서드 모두 제거한 메서드 전용이었습니다.
- **정식 경로 검사:** 정식 취소·조기 종료·사유 보완의 검사는 약화되지 않았습니다(단위·정적 범위).
- **결함: 없음.**
- **관찰:** 활성 문서 3곳이 제거된 메서드를 여전히 "유지·호출"되는 것으로 설명합니다(O2-1). 검증 중 다른 작업자가 user-web 문서 2개를 수정했습니다(O2-3).
- **범위 한계:** 정식 API 유지는 단위·정적 확인 범위로만 보고합니다. 실제 HTTP, Security 필터, DB 검증은 하지 않았습니다.

## 2. 미커밋 변경 범위 (작업 전, `before/`)

| 파일 | 변경 |
|---|---|
| `src/main/.../change/service/WorkChangeRecorder.java` | +1/−30: `recordValidatedChange` 삭제, `cancelBeforeStart` 위 demo 주석 1줄 교체 |
| `src/test/.../WorkChangeRecorderTest.java` | 테스트 메서드 35개 → 21개 |
| `src/test/.../WorkChangeRecorderCompletionTest.java` | 10개 → 10개 (호출 경로 전환) |
| `src/test/.../notification/WorkerNotificationEventsTest.java` | 23개 → 23개 (검사 대상 목록 1개 축소) |
| `farm-api/docs/backend-demo-removal.md` | O-2 후속 정리와 미재검증 상태 기록 |

- 합계 5개 파일, +69/−235
- `cancelBeforeStart`·`endWork`·`reviseReason` 본문에는 diff가 없습니다.
- `SecurityConfig`, API 컨트롤러, DTO, 마이그레이션은 변경되지 않았습니다.

## 3. 실행 명령과 결과

모두 `farm-api`에서 실행했고, `JAVA_HOME=C:\Users\HCB\Desktop\woori-workspace\00.sw\jdk-21.0.12.1+1`입니다. 명령 원문은 `logs/*.cmd`, 출력은 `logs/*.log`(마지막 줄에 종료 코드)에 있습니다.

| 실행 | 명령 | 종료 코드 | 결과 |
|---|---|---|---|
| compile | `.\gradlew.bat --offline --no-daemon --console=plain compileJava compileTestJava` | 0 | 두 작업 모두 실제 컴파일됨 |
| compile-rerun | 위 명령 + `--rerun-tasks` | 0 | 강제 재컴파일 성공 |
| unit-run1 | `.\gradlew.bat --offline --no-daemon --console=plain unitTest --tests com.wonday.farm.change.service.WorkChangeRecorderTest --tests com.wonday.farm.change.service.WorkChangeRecorderCompletionTest --tests com.wonday.farm.notification.WorkerNotificationEventsTest --tests com.wonday.farm.change.service.WorkChangeRecorderCancellationTest --tests com.wonday.farm.change.service.WorkChangeRecorderEarlyEndTest` | 0 | 148/148 통과 |

- 전체 `unitTest`와 그 밖의 테스트 묶음은 실행하지 않았습니다.
- 앞선 기록의 48개 통과(O-2 이전)와는 합산하지 않습니다.

### 클래스별 건수 (JUnit XML: `test-results/unit-run1/`)

| 클래스 | 중첩 그룹(실행 수) | 실행 | 통과 | 실패 | 건너뜀 |
|---|---|---|---|---|---|
| WorkChangeRecorderTest | Ownership 6, ReasonValidation 10, Revision 9 | 25 | 25 | 0 | 0 |
| WorkChangeRecorderCompletionTest | 최초 변경 기록 7, 사유 정정 4 | 11 | 11 | 0 | 0 |
| WorkerNotificationEventsTest | 개인 근무 4, 날짜 전체 취소 2, 알림 없는 경로 3, 모집 마감 1, 일정 변경 3, 선정 4, 작업군 1, Writer 5 | 23 | 23 | 0 | 0 |
| WorkChangeRecorderCancellationTest | 권한·소유권 9, 동일 재요청 7, 시작 시각 21, 완료·조기 종료 충돌 3, 최초 저장 7 | 47 | 47 | 0 | 0 |
| WorkChangeRecorderEarlyEndTest | 권한·소유권 3, 입력 기한 6, 동일 재요청 7, 신규 기록 상태 6, 저장 6, 시작·종료 범위 14 | 42 | 42 | 0 | 0 |
| **합계** | | **148** | **148** | **0** | **0** |

오류도 0건입니다.

## 4. 중점 확인 결과

| 항목 | 결과 | 근거 |
|---|---|---|
| `recordValidatedChange` 호출·리플렉션·소스 문자열 참조 | 실행 코드·테스트에 없음 | `src/` 검색 0건. 이전에 리플렉션으로 참조하던 `usesReadCommittedTransaction`과, 소스 문자열로 참조하던 알림 테스트 항목이 모두 제거됨. 남은 언급은 문서뿐(O2-1)이며 검증 기록은 역사적 기록으로 제외 |
| 삭제한 테스트가 제거 메서드에만 해당 | 확인 | 삭제된 14개 = `FirstRecord` 10개 + `TypeAndEndTime` 4개. 모두 `recordValidatedChange`만 호출. `savedChange()` 도우미와 미사용 import만 함께 삭제 |
| 정식 취소·조기 종료의 완료 차단·저장 방지·잠금 순서·순번 보존 | 유지 | Completion 최초 변경 기록 7개가 `cancelBeforeStart`·`endWork`로 전환되어 통과. 확인 내용: 완료·반쪽 완료는 409 `WORK_ALREADY_COMPLETED`, 변경·버전 저장 없음, 순번 4 유지, 완료 판정이 기존 변경 조회보다 먼저(`findForUpdate` 호출 없음), 스트림 → 근무 행 → 변경 행 → 저장 순서, 미완료 취소는 저장·순번 5 |
| 동일 재요청·이력 보존 | 유지 | Cancellation·EarlyEnd의 동일 재요청 그룹 각 7개(변경 없는 파일) 통과 |
| 테스트 시계·약정 시간·입력이 정식 정책과 맞는지 | 맞음 | 아래 설명 |
| 사유 보완의 입력·소유권·불변 버전·순번 | 유지 | ReasonValidation 6개 메서드(10회 실행)가 `reviseReason`으로 전환. 사유 누락·비날씨 세부 사유 거절은 조회 전에 판정, 날씨 세부 사유, TEXT 65535바이트 경계 포함. Ownership 6개도 `reviseReason`으로 전환(없는 근무 404, 권한 거절 시 잠금 전 중단). Revision 9개는 diff 없이 통과(버전·최초 시각·순번·이전 이력·스트림/근무 누락 503) |
| 알림 발생·비발생 | 약화 없음 | 알림 테스트는 반복 목록에서 삭제된 메서드 1개만 빠짐. `reviseReason` 비발행 소스 검사와 정식 취소·조기 종료·완료 알림 4개는 그대로 통과 |
| 정식 API 경로·보안·요청·응답 계약 | 변경 없음 | `src/main` 변경은 `WorkChangeRecorder.java` 한 파일. 정식 메서드 3개 본문과 서명 diff 없음. `SecurityConfig`·API·DTO 미변경 |
| `git diff --check` | 종료 코드 0 | |

**시간 정책 확인 (CompletionTest):**
- 시계가 `2026-12-01T00:00:00.123456789Z`에서 `2026-11-29T22:00:00.123456789Z`(약정 시간대 GMT+9로 11-30 07:00)로 바뀌었습니다.
- 약정 근무일은 11-30이고 시작은 그보다 늦습니다(`InsuranceFixtures`). 따라서 `cancelBeforeStart`의 "시작 전에만 신규 취소" 조건을 만족해, 미완료 취소의 성공 경로(저장, 순번 5)가 실제로 실행됩니다.
- 기존 시계(12-01)는 시작 이후라서 정식 취소 경로에서는 `WORK_ALREADY_STARTED`가 되었을 것입니다. 시계 변경은 정식 정책에 맞춘 것입니다.
- 조기 종료 입력은 11-30 15:00+09:00입니다. 이 시각은 시계(07:00)보다 미래라 미완료 상태라면 시간 검사에서 거절될 값입니다.
  - 다만 이 테스트는 완료 상태에서만 이 값을 쓰고, `endWork`는 완료 여부를 시간 검사보다 먼저 판정합니다. 그래서 409 `WORK_ALREADY_COMPLETED`만 확인합니다(관찰 O2-2).
- `assertError`는 `WorkCancellationException`·`WorkEarlyEndException`·`InsuranceApiException`의 status와 code를 모두 그대로 비교합니다. 약화 아님.

## 5. 결함과 관찰

**결함: 없음.**

관찰:

- **O2-1. 활성 문서 3곳이 제거된 메서드를 현재 존재하는 것으로 설명함** (검증 기록 아님)
  - `farm-api/docs/change-01-02-work-cancellation-api.md` 104행: "기존 recordValidatedChange·reviseReason의 호출 규격은 유지한다."
  - `farm-api/docs/change-03-work-early-end-api.md` 144행: "기존 recordValidatedChange·reviseReason과 취소/완료 기반 코드는 유지한다."
  - `farm-api/docs/insurance-integration-api.md` 103행: "CHANGE 기능은 … `WorkChangeRecorder.recordValidatedChange`를 호출한다."
    - 현재 CHANGE 기능은 `cancelBeforeStart`·`endWork`를 사용합니다.
  - `backend-demo-removal.md`의 언급은 제거 기록이라 문제없습니다.
- **O2-2. 정식 경로의 일부 예외 사례는 이 5개 클래스에서 검사하지 않음** (이번 변경 이전부터)
  - 삭제된 `FirstRecord`는 데모 메서드에 대해 다음을 검사했습니다: 스트림 행 누락 503, 잠금 후 근무 행 소멸 503, READ_COMMITTED 선언.
  - 정식 `cancelBeforeStart`·`endWork`에 대해서는 이 5개 클래스에 같은 사례가 없습니다. Cancellation·EarlyEnd 테스트의 503 사례는 시간대·약정 시각 문제만 다룹니다.
  - READ_COMMITTED는 `WorkCancellationServiceTest`·`WorkEarlyEndServiceTest`가 리플렉션으로 검사하지만, 이번 범위 밖이라 실행하지 않았습니다(컴파일만 확인).
  - 이번 변경이 정식 경로의 검사를 줄인 것은 아니지만, 보강하면 좋은 지점입니다.
  - CompletionTest의 조기 종료 사례는 완료 상태에서만 실행되므로, 시간 정책상 유효한 미완료 조기 종료 경로는 이 클래스가 아니라 `WorkChangeRecorderEarlyEndTest`가 담당합니다.
- **O2-3. 검증 도중 다른 작업자가 문서 2개를 수정함**
  - `user-web/docs/farm-app-history-api.md`와 `user-web/docs/farm-signup-api.md`가 14:02:09~10에 미커밋 수정됐습니다.
    - 조건 비교 수동 절차 추가
    - 고용주 가입 계좌 통합 검증 항목 추가
  - 검증자는 user-web 파일을 쓰지 않았습니다.
  - 문서만 바뀌었으므로 이번 컴파일·테스트 대상 코드에는 영향이 없습니다. 검증 대상 5개 파일의 해시는 작업 전과 같습니다.
  - 이 두 문서의 내용은 검증하지 않았습니다.
  - 인덱스 파일 해시도 바뀌었지만 스테이징은 0개 그대로입니다.

## 6. Git 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-remove-backend-demo | 같음 |
| HEAD | ee767fe72777… | 같음 |
| 스테이징 | 0개 | 0개 |
| 인덱스 파일 해시 | 8d4418267ba8… | dcb3f0e1279… (스테이징 변화 없음, O2-3 참고) |
| 미커밋 수정 | 5개 | 5개 + 다른 작업자의 user-web 문서 2개(O2-3) |
| 미추적 | 이 기록 폴더 | 같음 |
| 파일 내용 해시 | 기록 | 다른 작업자의 문서 2개만 다름 (`after/changed-files.txt`) |

- Gradle 실행으로 Git이 무시하는 `farm-api/build/`가 다시 만들어졌습니다.
- git add, 커밋, 푸시, 병합, 브랜치 변경, 의존성 설치·업데이트, DB·Docker·서버 기동, 마이그레이션은 하지 않았습니다.

## 7. 검증하지 않은 것

- 전체 `unitTest`, 통합 테스트, 전체 테스트
- `WorkCancellationServiceTest`·`WorkEarlyEndServiceTest`·`WorkChangeReasonServiceTest` 등 지정 범위 밖의 테스트
- 실제 HTTP, Security 필터 체인, CSRF·세션, DB 행 잠금·커밋 순서·롤백·유니크 제약
- 정식 취소·조기 종료 경로의 스트림 누락·근무 행 소멸 503 사례(O2-2)
- O2-3에서 다른 작업자가 수정한 문서 2개의 내용

## 8. 생성한 파일

`farm-api/docs/verification/2026-12-05-backend-demo-removal/o2-recheck/` 안:

- `RECHECK_REPORT.md`
- `before/`: `git.txt`, `status.txt`, `status-full.txt`, `hashes.txt`
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`, `diffstat.txt`(작업 후 시점, O2-3의 문서 2개 포함)
- `logs/`
  - `compile.cmd`, `compile.log`
  - `compile-rerun.cmd`, `compile-rerun.log`
  - `unit-run1.cmd`, `unit-run1.log`
- `test-results/unit-run1/`: JUnit XML 24개

모든 기록 파일의 줄 끝 공백과 마지막 빈 줄을 정리했습니다.
