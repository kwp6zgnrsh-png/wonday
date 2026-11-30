# CHANGE-04 변경 결과 조회·사유 보완 — 단위 테스트 검증 보고서

- 검증일: 2026-11-29
- 검증자: Claude (독립 검증, 운영 코드 미수정)
- 결론: 정식 API(입력·서비스·HTTP)에서는 결함을 찾지 못했다. farm-demo 시연 준비에서 결함 1건(D-1, 심각도 낮음)을 찾아 [FIX_REQUEST.md](FIX_REQUEST.md)에 기록했다.

> 이 결과는 선택한 단위 테스트 클래스와 Node 가짜 DOM 테스트의 결과다. 전체 CI 통과, 실제 DB 동시성·잠금·롤백·스냅샷, 실제 Security 필터 체인(세션·CSRF·401), 실제 브라우저 검증을 의미하지 않는다.
> CHANGE-03의 220·59·17개와 CSS 재검증 6개는 이번 결과와 합산하지 않는다.

## 1. 작업 위치·상태

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\Desktop\wonday` (Gradle: `farm-api`) |
| 브랜치 | `work-change-reason` (전환하지 않음) |
| HEAD | `02dcbcb` (Merge pull request #42 …) |
| AGENTS.md | 저장소 루트·`farm-api` 모두 없음 |
| 보조 worktree | `C:\Users\HCB\.codex\worktrees` 아래는 사용하지 않음 |

검증 시작 시점의 미커밋 운영 변경은 CHANGE-04 구현으로 판단했다. staging은 없었다. 이 변경은 손대지 않고 보존했다.

- 수정된 기존 파일: README.md, SecurityConfig.java, WorkChangeRepository.java, WorkAssignmentRepository.java, farm-login.html
- 새 파일(미추적): CHANGE-04 API·DTO·서비스·예외·검증 파일, `demo/changereason/` 4개, `farm-work-change-reason.html`, 규격 문서

**운영 코드 보존 확인 (검증 전후 동일)**
- 검증 전에 다음 파일 272개의 sha256을 기록했다: `src/main` 아래 269개, `build.gradle`, 규격 문서, README.
- 같은 시점에 `git diff`와 `git diff --cached`의 해시도 기록했다.
- 모든 실행이 끝난 뒤 다시 비교했고 둘 다 일치했다(`FILES_OK`, `DIFF_OK`). 운영 코드·HTML·마이그레이션·Gradle·CI는 변경되지 않았다.

## 2. 작성한 테스트 파일 (모두 신규·미커밋)

| 파일 (`farm-api/src/test/java/com/wonday/farm/` 기준) | 테스트 수 |
|---|---:|
| `change/validation/WorkChangeReasonInputTest.java` | 78 |
| `change/dto/WorkChangeReasonRequestJsonTest.java` | 24 |
| `change/service/WorkChangeReasonServiceTest.java` (Find 24 + Update 19 + 선언 1) | 44 |
| `change/api/WorkChangeReasonApiTest.java` | 37 |
| `demo/changereason/DemoWorkChangeReasonFixtureServiceTest.java` | 13 |
| `demo/changereason/DemoWorkChangeReasonApiTest.java` | 3 |
| `demo/changereason/WorkChangeReasonDemoPageTest.java` | 3 |
| `farm-api/docs/verification/2026-11-29-change-04-work-change-reason/work-change-reason-page.test.mjs` | 22 |

- 기존 테스트 파일은 수정하지 않았다.
- 테스트 수는 매개변수 테스트를 펼친 결과 XML의 testcase 수다.

## 3. 실행 명령 (Git Bash, `farm-api` 폴더)

공통 환경: `JAVA_HOME=/c/Users/HCB/Desktop/woori-workspace/00.sw/jdk-21.0.12.1+1`. 실행 전에 `build/test-results/unitTest`를 지워서 이번 실행으로 생성된 XML만 읽었다.

**신규 Java (7개 클래스를 각각 `--tests`로 지정, 와일드카드 없음)**
```
./gradlew.bat unitTest --tests "com.wonday.farm.change.validation.WorkChangeReasonInputTest" \
  --tests "com.wonday.farm.change.dto.WorkChangeReasonRequestJsonTest" \
  --tests "com.wonday.farm.change.service.WorkChangeReasonServiceTest" \
  --tests "com.wonday.farm.change.api.WorkChangeReasonApiTest" \
  --tests "com.wonday.farm.demo.changereason.DemoWorkChangeReasonFixtureServiceTest" \
  --tests "com.wonday.farm.demo.changereason.DemoWorkChangeReasonApiTest" \
  --tests "com.wonday.farm.demo.changereason.WorkChangeReasonDemoPageTest" --console=plain
```

**관련 기존 Java (별도 실행)**
```
./gradlew.bat unitTest --tests "com.wonday.farm.demo.earlyend.WorkEarlyEndDemoPageTest" \
  --tests "com.wonday.farm.demo.cancellation.WorkCancellationDemoPageTest" --console=plain
```

**Node (새 파일 하나만)**
```
node --test docs/verification/2026-11-29-change-04-work-change-reason/work-change-reason-page.test.mjs
```

**실제 실행 여부**
- 모든 Java 실행에서 `> Task :unitTest`가 실제로 실행됐다(UP-TO-DATE 아님).
- 관련 기존 Java 실행 전 `rm`은 셸 작업 폴더 문제로 "Device or resource busy" 경고를 냈다. 그래도 결과 폴더에는 이번 실행의 두 XML(timestamp `2026-11-29T10:03:35Z`)만 있었다. 직전 신규 실행의 timestamp는 10:03:20Z였으므로 새로 생성된 결과로 확인했다.

실행하지 않은 것: 전체 unitTest·test·fullTest·integrationTest·build/check, 커버리지 게이트, 기타 기존 Java·Node 테스트, Spring 컨텍스트·서버·브라우저·Docker·DB·H2, `.env`·암호화 키.

## 4. 결과 (실행별로 따로 기록, 합산하지 않음)

### 4.1 신규 Java — 1차 실행

| 클래스 | 실행 | 성공 | 실패 | 오류 | 건너뜀 |
|---|---:|---:|---:|---:|---:|
| WorkChangeReasonInputTest | 78 | 78 | 0 | 0 | 0 |
| WorkChangeReasonRequestJsonTest | 24 | 24 | 0 | 0 | 0 |
| WorkChangeReasonServiceTest | 44 | 43 | 1 | 0 | 0 |
| WorkChangeReasonApiTest | 37 | 37 | 0 | 0 | 0 |
| DemoWorkChangeReasonFixtureServiceTest | 13 | 12 | 1 | 0 | 0 |
| DemoWorkChangeReasonApiTest | 3 | 3 | 0 | 0 | 0 |
| WorkChangeReasonDemoPageTest | 3 | 3 | 0 | 0 | 0 |
| **합계** | **202** | **200** | **2** | **0** | **0** |

실패 원인은 두 가지로 성격이 다르다.

1. **검증자 테스트 결함:** `WorkChangeReasonServiceTest$Update.saveFailuresPropagate`
   - 첫 저장 실패 뒤에도 메모리 원본에는 revise된 사유(WIND)가 남아 있었다. 직접 생성한 서비스라 롤백이 없기 때문이다.
   - 그런데 테스트는 버전만 3으로 되돌렸다. 그래서 두 번째 요청이 "같은 내용 200"이 되어 예외가 나지 않았다.
   - 운영 코드 문제가 아니다. "mock 예외 뒤 메모리 엔티티가 복구된다고 기대하지 말 것"에 해당한다.
   - 수정: 첫 실패 뒤 메모리 원본이 버전 4로 남았음을 오히려 단언하도록 바꿨다. 다음 시도는 새로 읽은 원본(버전 3)으로 흉내 내도록 했다.
   - 기대값(예외 전파)은 낮추지 않았다.
2. **운영 결함 D-1:** `DemoWorkChangeReasonFixtureServiceTest.duplicatedCaseWithMissingOneIs503` (`java.lang.AssertionError: Expecting code to raise a throwable.`, 145행). 상세는 FIX_REQUEST.md에 있다.

### 4.2 신규 Java — 2차 실행 (테스트 결함 1건 수정 후 7개 클래스 재실행)

| 클래스 | 실행 | 성공 | 실패 | 오류 | 건너뜀 |
|---|---:|---:|---:|---:|---:|
| WorkChangeReasonInputTest | 78 | 78 | 0 | 0 | 0 |
| WorkChangeReasonRequestJsonTest | 24 | 24 | 0 | 0 | 0 |
| WorkChangeReasonServiceTest | 44 | 44 | 0 | 0 | 0 |
| WorkChangeReasonApiTest | 37 | 37 | 0 | 0 | 0 |
| DemoWorkChangeReasonFixtureServiceTest | 13 | 12 | **1** | 0 | 0 |
| DemoWorkChangeReasonApiTest | 3 | 3 | 0 | 0 | 0 |
| WorkChangeReasonDemoPageTest | 3 | 3 | 0 | 0 | 0 |
| **합계** | **202** | **201** | **1** | **0** | **0** |

- 남은 1건은 D-1이다. 기대값을 바꾸거나 비활성화하지 않았다. 그래서 Gradle 결과는 `BUILD FAILED` (`202 tests completed, 1 failed`)다.
- 결과 XML timestamp는 `2026-11-29T10:03:13Z ~ 10:03:21Z`다.

### 4.3 관련 기존 Java (1차, 별도 실행)

| 클래스 | 실행 | 성공 | 실패 | 오류 | 건너뜀 |
|---|---:|---:|---:|---:|---:|
| WorkEarlyEndDemoPageTest | 3 | 3 | 0 | 0 | 0 |
| WorkCancellationDemoPageTest | 3 | 3 | 0 | 0 | 0 |

- `BUILD SUCCESSFUL`이다.
- 새 `#change-reason-link`는 기존 링크 묶음과 다른 별도 CSS 규칙으로 추가됐다. 기존 두 테스트의 선택자 집합 검사는 이 경우에도 통과했다.

### 4.4 Node 화면 테스트

| 실행 | 실행 | 성공 | 실패 | 건너뜀 |
|---|---:|---:|---:|---:|
| 1차 | 22 | 21 | 1 | 0 |
| 2차 (수정 후) | 22 | 22 | 0 | 0 |

- 1차 실패는 검증자 하네스 결함이다.
  - 실패 테스트는 "로그인 메뉴"이고 오류는 `TypeError: form.querySelector is not a function`이었다.
  - 가짜 DOM 요소에서 `querySelector`를 빠뜨렸기 때문이다. `farm-login.html` 스크립트가 시작할 때 `form.querySelector('[type=submit]')`를 호출한다.
  - 가짜 요소에 이 메서드만 추가했고 단언은 바꾸지 않았다.

### 4.5 근거 XML

모두 `farm-api/build/test-results/unitTest/TEST-*.xml`이다. 1차·2차·기존 실행 사본을 세션 임시 폴더에 따로 보관해 비교했다. 각 testsuite 요소의 `tests`·`failures`·`errors`·`skipped` 값을 위 표에 그대로 옮겼다.

## 5. 확인한 내용 (요구 항목별)

### 5.1 입력·JSON

**ID와 버전**
- `1`과 `Long.MAX_VALUE`는 허용한다.
- 다음은 400 `INVALID_REQUEST`다: 누락, null, 빈 값, 0, 음수, 부호, 선행 0, 앞뒤 공백·탭·줄바꿈, 소수, 지수, `0x`, `Long.MAX_VALUE+1`, 20자리, 전각·아랍 숫자, `_`, `,`.

**본문 JSON 타입**
- 네 필드 모두 숫자·불리언·배열·객체를 문자열로 바꾸지 않고 거절한다(`JacksonException`, HTTP에서는 400).
- 명시적 null과 생략은 null로 읽는다.

**사유 조합**
- WEATHER는 RAIN/WIND/HEAT/OTHER 중 하나가 필수다. 누락, 빈 값, 소문자, 앞뒤 공백, 알 수 없는 값은 400이다.
- 비기상 사유는 기상 세부 사유를 생략하거나 null로 보낼 때만 허용한다. 빈 문자열을 포함해 값이 있으면 400이다.

**설명**
- 생략, null, 빈 값, 유니코드 공백뿐인 값(U+3000, NBSP, U+2003, U+2028 등)은 null이 된다.
- 앞뒤 공백만 제거하고 내부 공백·줄바꿈·탭은 유지한다.
- 정규화 후 500 코드 포인트까지 허용하고 501은 거절한다.
- 이모지 500개(UTF-16 1000)는 허용, 501개는 거절이다. ASCII 499자 + 이모지(UTF-16 501)는 허용이다.

**응답 JSON**
- 필드 15개가 정확히 나온다. `sourceVersion`은 JSON 문자열이다.
- 시각은 `+09:00` 오프셋 문자열이고 마이크로초를 보존한다.
- 휴게와 설명 null은 필드로 포함한다.

### 5.2 조회 서비스 (실제 `WorkChangeReasonService`, 저장소 mock)

- 고용주는 본인 공고, 근로자는 본인 근무만 200이다. 타인 공고, 타인 근무, 없는 근무는 같은 404 `WORK_ASSIGNMENT_NOT_FOUND`다.
- 역할은 `members.findById`로 읽은 DB 값을 기준으로 판단한다.
  - DB상 WORKER인 공고 고용주 ID는 404이고, DB상 EMPLOYER인 근무자 ID도 404다.
  - 회원이 없거나 역할 코드를 알 수 없으면(`ADMIN`) 403이며 근무 조회도 하지 않는다.
- 소유권을 통과한 뒤 근무 행이 없으면 404 근무, 변경이 없으면 404 `WORK_CHANGE_NOT_FOUND`다. 이 경우 쓰기, 잠금, 스트림 호출이 없다.
- 응답의 약정은 `WorkAssignment` 약정 복사본의 값이다. 서비스에는 공고 저장소 의존성이 없다.
- UTC 저장값은 GMT+9로 변환한다. 휴게가 없으면 두 값 모두 null이다.
- 다음과 같은 누락·해석 불가 값은 임의로 보완하지 않고 503이다.
  - 휴게 한쪽만 있음, 시간대 null·공백·잘못된 값
  - 시작·종료 null, 종료가 시작 이하, DST 공백 시각
  - 버전 0, 발생·기록·수정 시각 null
- 조회는 `streams`·`versions`와 상호작용하지 않는다. `findForUpdate`·`findByIdForUpdate`·save도 호출하지 않고 Clock도 읽지 않는다. 원본 버전, 수정 시각, 발행 순번도 그대로다.
- 트랜잭션 선언은 `readOnly=true`, `REPEATABLE_READ`다. 어노테이션 값만 확인했고 실제 스냅샷은 미검증이다.

### 5.3 보완 서비스

**호출 순서 (inOrder)**
- 회원 → 소유권 → `streams.ensureExists` → `streams.lockWorker` → `findByIdForUpdate` → `changes.findForUpdate` → Clock 1회 → `versions.saveAndFlush`

**거절 조건**
- 입력 오류는 회원·저장소 조회 전에 400이다.
- 근로자, 회원 없음, 알 수 없는 역할은 403이며 잠금이 없다.
- 타인 공고와 없는 근무는 잠금 전에 404다.
- 스트림 잠금이 없으면 근무 잠금 전에 503이다. 근무 잠금 행이 없으면 404, 변경이 없으면 404이며 새 기록을 만들지 않는다.

**버전 충돌**
- 버전 충돌은 내용 비교보다 먼저 검사한다.
- 오래된 버전으로 같은 본문을 보내도 409, 미래 버전도 409다. 잠금 조회는 거친 뒤 비교하며, Clock·revise·저장·순번 증가는 없다.

**같은 내용**
- 최신 버전에서 정규화 후 같은 내용이면 200이고 버전·수정 시각을 유지한다.
  - 저장값 앞뒤 공백, null과 생략, 공백뿐인 값도 같은 내용으로 본다.
- 이때 Clock·저장·순번 증가는 없다. `ensureExists`·`lockWorker`·`findForUpdate`는 호출된다(요청서 지시대로 "호출 없음"으로 기대하지 않음).

**실제 변경**
- 사유, 기상 세부 사유, 설명 중 하나만 달라도 실제 변경이다.
- 설명을 생략하면 기존 설명을 null로 삭제한다.
- `sourceVersion`이 1 증가한다. 수정 시각은 서버 UTC를 마이크로초로 절삭해 기록한다(`.999999999` → `.999999`).
- ID, 유형, effectiveAt, recordedAt, actorId, 약정은 유지한다.

**새 버전과 이전 버전**
- 새 `WorkChangeVersion`의 값: workerId, sequenceNo(마지막+1), changeId, sourceVersion, assignmentId, changeType, 사유 3항목, `eventTimeZone=GMT+9`, 최초 시각, updatedAt.
- 이전 버전 객체(v3)는 원본을 두 번 수정한 뒤에도 값이 바뀌지 않는다. 연속 보완은 별개 객체 두 개(버전 4·5, 순번 41·42)로 저장된다. delete 호출은 없다.

**기한 없음**
- 약정 종료 + 24시간을 한참 지난 2031년에도 오래된 EARLY_ENDED 기록을 보완할 수 있다. 실제 종료 시각은 유지된다.

**순차 요청**
- 같은 버전으로 보내면 첫 요청은 200(버전 4), 두 번째 같은 요청은 409다.
- 최신 버전 4로 같은 내용을 보내면 200이며 Clock 추가 호출과 버전 추가 저장이 없다.

**소진**
- `sourceVersion`이나 발행 순번이 `Long.MAX_VALUE`면 409 `WORK_CHANGE_VERSION_EXHAUSTED`다. Clock, 저장, 원본 수정은 없다.
- 같은 내용은 MAX 버전에서도 200이다. MAX−1에서는 마지막 한 번의 보완이 가능하다.

**예외 전파**
- 버전 저장 실패(무결성·DB 장애)와 잠금 실패는 그대로 전파된다.
- 실패 뒤 메모리 원본이 revise된 상태로 남는 것을 확인했다. 실제 롤백은 미검증이다.

**트랜잭션 선언**
- `READ_COMMITTED`이고 `readOnly=false`이며 `noRollbackFor`는 없다. 선언만 확인했다.

### 5.4 HTTP API (standalone MockMvc + 실제 컨트롤러·처리기·서비스, 저장소 mock)

**성공**
- GET·PUT 200, `Cache-Control: no-store`, JSON 15개 필드, 문자열 버전, `+09:00` 시각을 확인했다.
- null 설명·휴게, 근로자 본인 조회도 200이다.
- 같은 내용 PUT은 버전·수정 시각을 유지하고 새 버전을 저장하지 않는다. 설명을 생략하면 null로 실제 변경된다.

**요청에 없는 필드**
- 본문에 changeType·effectiveAt·recordedAt·changeId·assignmentId·sourceVersion·updatedAt을 넣어 보내도 원본의 유형, 발생·기록 시각, ID는 바뀌지 않는다.

**오류 응답**
- 400: 잘못된 경로 ID 8종(GET·PUT), 깨진·타입 오류 본문, 잘못된 버전·사유 조합 17종, 501 코드 포인트 설명. 입력 원문은 노출되지 않는다.
- 415: `text/plain`, form, Content-Type 누락은 415 `INVALID_REQUEST` JSON + no-store다. 회원 조회 전에 거절한다.
- 403
  - 근로자 PUT: `EMPLOYER_ROLE_REQUIRED`
  - 알 수 없는 역할 GET: `FARM_ROLE_REQUIRED`
  - 세션 주체 없음: GET·PUT 각각의 코드로 403
- 404: 타인 공고와 없는 근무는 같은 메시지, 변경 없음은 `WORK_CHANGE_NOT_FOUND`다. save 호출은 없다.
- 409: 오래된 버전(같은 본문 포함), 버전 소진, `DataIntegrityViolationException` → `WORK_STATE_CONFLICT`
- 503: `DataAccessResourceFailureException`·`QueryTimeoutException`·`CannotCreateTransactionException`·`TransactionTimedOutException`, 해석 불가 약정, 스트림 잠금 없음
- 500: 예상하지 못한 예외는 고정 메시지다.

**공통**
- 모든 오류 응답은 no-store이고, 본문은 `code`·`message` 두 필드뿐이다.
- 내부 SQL·접속 정보·비밀번호·전화번호·"Exception" 문자열·입력 원문이 노출되지 않는다.

### 5.5 SecurityConfig (정적 문자열 확인만)

- farm-demo 블록에만 다음 선언이 있고 중복은 없다.
  - `GET /demo/work-change-reason` permitAll
  - `POST /demo/api/work-change-reason/fixtures` hasRole EMPLOYER
- 공통 블록에서 denyAll 앞에 다음 선언이 있고 중복은 없다.
  - `GET /api/work-assignments/*/change` hasAnyRole EMPLOYER, WORKER
  - `PUT …/change/reason` hasRole EMPLOYER
- permitAll·hasAnyRole 완화, `ignoringRequestMatchers`, CSRF disable 문자열은 없다.
- 403 JSON 분기 문자열(EMPLOYER_ROLE_REQUIRED·FARM_ROLE_REQUIRED)과 경로 정규식이 있다.
- 실제 필터 체인 동작은 실행하지 않았다.

### 5.6 시연 준비 서비스 (실제 `DemoWorkChangeReasonFixtureService`, 저장소·기록기 mock)

**거절 조건**
- 고용주가 아니면(회원 없음, 근로자, ADMIN) 잠금 전에 403이다.
- demo-worker가 없거나 역할이 다르면 409 `DEMO_ACCOUNT_UNAVAILABLE`이다.
- 근로자 잠금이 없으면 503이며 Clock도 읽지 않는다.

**신규 준비 순서**
- 고용주 → demo-worker → 잠금 → Clock 1회 → 표식 조회 → 공고 → 일정 → … → 사례 조회
- 표식은 `[CHANGE-04 시연·고용주 10·근로자 123·2026-11-29]`이고 GMT+9다.

**생성 내용**
- 일정 3건: 기준일+1, −3, +2일. 시간은 09:00~17:00이다.
- 지원 3건은 demo-worker의 SELECTED다. 확정 근무 3건은 시작 24시간 전에 확정된다.
- 내부 기록 경로(`recordValidatedChange`) 호출은 다음 두 건뿐이다. NO_CHANGE에는 기록하지 않는다.
  - CANCELLED: effectiveAt null
  - EARLY_ENDED: `2026-11-26T14:00+09:00`, WEATHER/RAIN

**사례 날짜**
- 과거 조기 종료 사례는 기준 시각에 이미 "약정 종료 + 24시간"이 지났다. 취소 사례는 미래 근무다.

**재사용**
- 기존 공고를 재사용하면 생성 호출과 기록 호출이 모두 없다.
- 서비스 생성자에는 변경 원본·버전·스트림 저장소나 보완 서비스 의존성이 없다. 따라서 수정된 사유·버전·최초 시각을 초기화할 경로가 구조적으로 없다.
- 사용자가 정상 사례에 변경을 만들었으면 그 상태 그대로 표시한다.

**기준 날짜와 사례 분류**
- 자정 직후(UTC 11-28 15:30)의 기준 날짜는 GMT+9 11-29이다. Clock은 1회만 읽으므로, 두 번째 시각이 3일 뒤로 바뀌어도 같은 날짜 기준으로 응답한다.
- 사례는 근무일로 분류하므로 조회 순서와 무관하다. 정렬은 CANCELLED → EARLY_ENDED → NO_CHANGE다.
- 조회 범위는 `findCases(공고, 고용주, 근로자, 표식)` 인자와 SQL 조건 문자열로 확인했다. 쓰기 SQL은 없다.

**누락 판정**
- 2건, 0건, 매핑 불가 날짜는 503이다.
- **중복 + 누락 3건은 성공으로 반환되는 결함 D-1이다.**

**예외 전파와 회원 데이터**
- 기록기, 약정 저장, 공고 저장, 표식 조회 실패는 그대로 전파된다.
- 회원 저장소는 조회 2회만 한다. 회원 쓰기·비밀번호 경로는 없다.

**선언**
- 4개 클래스 모두 `@Profile("farm-demo")`이고, 준비 메서드는 `READ_COMMITTED`다. 선언만 확인했다.

**demo API (standalone)**
- 화면 GET은 HTML·no-store이고 준비 서비스를 호출하지 않는다.
- 준비 신규는 201, 재사용은 200이다(no-store, 응답 필드 확인).
- 실패 응답: 403, 409, 503(`WorkChangeReasonException`·`InsuranceApiException`·`DataAccessException`·`CannotCreateTransactionException`), 500. 세션 주체가 없으면 403이다. 내부 메시지는 노출되지 않는다.

### 5.7 화면 (Node 가짜 DOM, HTML의 실제 인라인 스크립트 실행)

가짜 계정은 스크립트 실행 전(초기 `/me` 전)에 정했다. 화면 로직을 복제하지 않고 HTML 원문 스크립트를 `vm`에서 실행했다.

**진입과 역할**
- 진입 시 `/me`를 1회만 호출한다.
- 고용주는 준비·조회 버튼만 활성화되고, 편집·저장·같은 내용·이전 버전 버튼은 비활성이다.
- 비로그인은 401 안내를 받고 모든 버튼이 비활성이다.
- 근로자는 준비·수정이 불가하다. 쓰기 버튼을 클릭해도 CSRF·PUT 요청이 없다. 본인 근무 ID 조회는 정식 GET 200이다.

**시연 준비와 사례 조회**
- 준비 순서: CSRF 발급 → `/me` 재확인 → POST(헤더 토큰, same-origin, no-store). 201은 새 공고, 200은 재사용이며 사례 3행을 표시한다.
- 사례를 선택하면 정식 `GET /api/work-assignments/7001/change`를 호출한다.
- 요약, 버전, 사유, 기상 세부 사유, 설명이 자동으로 채워진다. 보존 표 5항목은 모두 "유지"다.

**사유 저장**
- 실제 수정: `/me` → CSRF → `/me` → PUT → `/me` 순서다.
  - 본문에는 최신 버전 "1"이 자동으로 들어가고, 헤더에는 토큰과 JSON 형식이 들어간다.
  - 200 후 버전 2로 화면을 갱신하고, 보존 표는 "유지"이며 이전 버전 버튼이 활성화된다.
- 같은 내용 버튼은 편집 중인 값(OTHER·수정 설명) 대신 최신 서버 결과를 보낸다.
  - 200에서 "버전·최종 수정 시각·최초 값 모두 유지됨"을 표시하고, 이전 버전 버튼은 계속 비활성이다.
  - 서버가 버전·시각을 바꿔 응답하면 변경 감지 안내를 표시한다.
- 이전 버전 버튼은 보관한 옛 본문(버전 "1")을 그대로 보낸다.
  - 409 뒤에는 자동 재저장이 없고, 모든 쓰기 버튼이 잠긴다(클릭해도 PUT 없음).
  - 최신 조회 뒤 버전 2로 다시 저장할 수 있다.
- 409 뒤 최신 조회가 500이나 통신 오류로 실패하면 저장은 계속 차단된다.
- 설명 생략을 체크하면 본문에서 `reasonDetail` 키 자체가 빠진다. 응답의 null은 "없음 (null)"로 표시한다.
- 비기상 사유는 `weatherReasonCode: null`로 보낸다.

**사례별 결과와 보존 표**
- 과거 조기 종료 사례는 200이고 발생 시각이 보존된다.
- 응답의 발생 시각·유형이 바뀌면 보존 표에 "변경 감지"를 표시하고 오류 안내를 낸다.
- 변경 없음 사례는 404 `WORK_CHANGE_NOT_FOUND`이고 저장할 수 없다.

**오류 안내**
- 400은 편집을 유지해 다시 저장할 수 있다.
- 500은 최신 조회를 요구한다.
- 잘못된 ID 입력은 요청 없이 안내한다.
- 저장 중 통신 오류는 "결과를 확정할 수 없다, 자동 재전송하지 않는다"로 안내한다. PUT은 1회뿐이고 저장은 차단된다.

**CSRF와 계정 변경**
- CSRF 403이나 토큰 누락이면 PUT과 준비 POST를 중단한다.
- CSRF 발급 뒤 계정이 바뀌면 PUT 없이 사례·요약·버전·보존 표를 정리한다.
- 조회 대기 중 페이지를 벗어나면 정리 안내를 표시하고 사례·이력을 지운다. 요청 signal은 aborted 상태가 되고, 늦게 도착한 응답은 반영하지 않는다.

**보안 표시**
- 서버 설명의 `<img …>`는 문자 그대로 표시한다.
- CSRF 토큰은 화면 어디에도 나오지 않는다.
- innerHTML·outerHTML·insertAdjacentHTML·document.write·cookie·localStorage·sessionStorage·indexedDB·console 접근이 0건이다.
- 모든 요청은 `credentials: same-origin`, `redirect: error`다.

**로그인 메뉴 (`farm-login.html` 실행)**
- 사유 보완 링크는 고용주·근로자에게 표시되고 비로그인에게는 숨긴다.
- 취소·조기 종료 링크는 고용주에게만 표시한다.

## 6. 확인한 결함

| ID | 위치 | 내용 | 심각도 |
|---|---|---|---|
| D-1 | `DemoWorkChangeReasonFixtureService.response` | 사례 건수만 검사해서, 한 사례 중복 + 한 사례 누락인 3건을 준비 성공으로 반환한다. 화면도 비어 있지 않은지만 확인한다. | 낮음 (farm-demo 한정, 실제 업무 흐름상 발생 가능성 미확인) |

수정 제안과 재검증 방법은 [FIX_REQUEST.md](FIX_REQUEST.md)에 있다. 정식 API(조회·보완)에서는 결함을 찾지 못했다.

## 7. 정책 관찰 (결함 아님, 확인 요청)

- **O-1 (검사 순서)**
  - 보완 요청은 본문 검증을 역할·소유권 검사보다 먼저 한다. 근로자나 타인이 잘못된 본문을 보내면 403·404가 아니라 400이다.
  - 실제 운영에서는 Security의 `hasRole("EMPLOYER")`가 근로자를 먼저 막을 것으로 예상되지만, 실행으로 확인하지 않았다.
- **O-2 (알 수 없는 필드)**
  - 요청 본문의 알 수 없는 필드에 대한 처리(무시 또는 400)는 규격에 정의가 없다.
  - 테스트는 200·400 중 어느 쪽인지 고정하지 않고 "원본이 바뀌지 않음"만 확인했다. 기본 JsonMapper 기준이며 Boot 구성과 같은지는 미확인이다.
- **O-3 (같은 내용 요청의 쓰기 SQL)**
  - 같은 내용·버전 충돌·변경 없음(404) 요청에서도 `streams.ensureExists`(native insert … on duplicate key update)와 행 잠금이 실행된다. 규격의 잠금 순서와 일치한다.
  - 404·409에서 롤백되는지는 실제 DB로 확인하지 않았다.
- **O-4 (화면의 준비 응답 검사)**
  - 화면은 준비 응답의 `cases`가 비어 있지 않고 각 항목에 ID·scenario·label이 있는지만 확인한다. 세 사례가 모두 있는지는 확인하지 않는다(D-1과 관련).
- **O-5 (빈 기상 세부 사유 선택지)**
  - 화면의 기상 세부 사유 "선택하지 않음"은 빈 문자열 `""`을 보낸다. 서버는 이를 400으로 거절하며, 화면 문구("400 확인")와 같은 의도된 동작이다.
- **O-6 (실제 브라우저 비교 기준)**
  - 최초 값 보존 표의 기준은 화면에서 처음 조회한 값이다. 가짜 DOM에서는 확인했지만, 실제 브라우저의 뒤로 가기 캐시(pageshow persisted) 동작은 확인하지 않았다.

## 8. 미검증 범위

- 실제 MySQL의 다음 동작: 행 잠금·대기·교착, REPEATABLE READ 스냅샷, 트랜잭션 롤백, `ensureExists` native SQL, 유니크·FK 제약, 동시 보완 경합. 직접 생성한 서비스라 트랜잭션 프록시를 거치지 않았다.
- 실제 Security 필터 체인: 세션 쿠키, 익명 401, CSRF 403, `hasRole`/`hasAnyRole` 적용, 403 JSON 분기 실행, 세션 격리. SecurityConfig는 문자열만 확인했다.
- Boot 구성 JsonMapper와 HTTP 메시지 변환기. 테스트는 기본 JsonMapper와 standalone 변환기를 사용했다.
- farm-demo 프로필의 실제 활성화·비활성화(`@Profile` 선언만 확인), `DemoWorkChangeReasonRepository.findCases` SQL 실행, 재시작 후 시연 데이터 보존
- `WorkChangeRecorder.recordValidatedChange`의 실제 동작. 시연 테스트에서는 mock이었다.
- 실제 브라우저 렌더링, 접근성, 실제 fetch 중단, pageshow·pagehide 동작. 가짜 DOM·fetch 결과는 실제 브라우저·서버 검증이 아니다.
- 보험 서버 연동과 보험 변경 목록 API가 새 버전을 읽는지
- 전체 테스트·커버리지·CI

## 9. 변경된 파일 (이번 검증에서 작성)

- Java 테스트 7개(2절 표)
- `farm-api/docs/verification/2026-11-29-change-04-work-change-reason/work-change-reason-page.test.mjs`
- `farm-api/docs/verification/2026-11-29-change-04-work-change-reason/VERIFICATION_REPORT.md` (이 문서)
- `farm-api/docs/verification/2026-11-29-change-04-work-change-reason/FIX_REQUEST.md`

운영 코드, HTML, 마이그레이션, Gradle, CI, 기존 테스트는 수정하지 않았다. `git add`·커밋·푸시·병합·브랜치 전환·GitHub 쓰기도 하지 않았다.
