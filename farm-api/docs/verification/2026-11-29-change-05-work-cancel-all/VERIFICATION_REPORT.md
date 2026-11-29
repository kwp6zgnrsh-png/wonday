# CHANGE-05 날짜 전체 작업 취소 — 단위 테스트 검증 보고서

- 검증일: 2026-11-29
- 검증자: Claude (독립 검증, 운영 코드 미수정)
- 결론: 운영 코드 수정이 필요한 결함은 찾지 못했다. 따라서 수정 요청(FIX_REQUEST.md)은 작성하지 않았다. 정책 확인이 필요한 관찰 사항은 6절에 있다.

> 이 결과는 선택한 단위 테스트 클래스와 Node 가짜 DOM 테스트의 결과다. 다음은 검증하지 않았다:
> - 실제 MySQL의 잠금 경합·교착·롤백·UNIQUE/CHECK 제약
> - 실제 Security 필터 체인(세션·CSRF·401)
> - 실제 브라우저
> - 전체 CI
>
> 이전 보고서(CHANGE-03·04)의 수치와 합산하지 않는다.
> 사용자가 farm-demo에서 수동으로 확인한 결과(전체 취소 200·동일 재요청 200·명단 변경 409)는 사용자 기록이며, 이번 자동 테스트 결과에 포함하지 않는다.

## 1. 작업 위치·상태

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\Desktop\wonday` (Gradle: `farm-api`) |
| 브랜치 | `work-cancel-all` (전환하지 않음) |
| HEAD | `dceb1b5` (Merge pull request #43 …) |
| AGENTS.md | 저장소 루트·`farm-api` 모두 없음 |
| staging | 없음 |

**검증 시작 시점의 기존 미커밋 변경** (CHANGE-05 구현, 모두 보존)
- 수정된 운영 파일
  - README.md, MyApplicationResponses, JobApplication, MyApplicationQueryRepository, ApplicationConditionMapper
  - SecurityConfig, WorkSchedule, WorkApplicantResponses, WorkApplicantQueryService, farm-login.html
- 개발 쪽이 수정한 기존 테스트 2개
  - ApplicationEntityTest: 허용 변경 메서드에 `rejectForWorkCancellation` 추가
  - FlywayMigrationTests: V14 반영
- 새 운영 파일: CHANGE-05 API·DTO·엔티티·예외·저장소·서비스, `demo/cancelall/` 4개, `farm-work-cancel-all.html`, V14 마이그레이션, 규격 문서

**보존 확인**
- 검증 전에 458개 파일의 sha256과 `git diff`·`git diff --cached` 해시를 기록했다. 대상은 `src/main`, `src/test`, `build.gradle`, 규격 문서, README다.
- 모든 실행이 끝난 뒤 다시 비교했고 둘 다 일치했다(`FILES_OK`, `DIFF_OK`).
- 운영 코드, HTML, 마이그레이션, Gradle, CI, 기존 테스트(개발 쪽이 수정한 2개 포함)는 바뀌지 않았다. 이번 검증은 새 파일만 추가했다.

## 2. 작성한 파일 (모두 신규·미커밋)

| 파일 (`farm-api/src/test/java/com/wonday/farm/` 기준) | 테스트 수 |
|---|---:|
| `change/testsupport/CancelAllWorld.java` (공용 가상 세계, 테스트 아님) | — |
| `change/validation/WorkCancellationAllInputTest.java` | 68 |
| `change/service/WorkCancellationAllCodecTest.java` | 15 |
| `change/service/WorkCancellationAllTargetsTest.java` | 11 |
| `change/service/WorkCancellationAllServiceTest.java` (Preview 3·FirstCancel 24·Replay 7·기타 2) | 36 |
| `change/api/WorkCancellationAllApiTest.java` | 39 |
| `change/entity/WorkCancellationAllEntityTest.java` | 10 |
| `application/service/NotSelectedReasonMappingTest.java` | 2 |
| `demo/cancelall/DemoWorkCancellationAllFixtureServiceTest.java` (Prepare 9·Roster 8·선언 1) | 18 |
| `demo/cancelall/DemoWorkCancellationAllApiTest.java` | 9 |
| `demo/cancelall/WorkCancelAllDemoPageTest.java` | 3 |
| `farm-api/docs/verification/2026-11-29-change-05-work-cancel-all/work-cancel-all-page.test.mjs` | 24 |

이 보고서(VERIFICATION_REPORT.md)도 새로 작성했다.

## 3. 실행 명령 (Git Bash, `farm-api` 폴더)

공통: `JAVA_HOME=/c/Users/HCB/Desktop/woori-workspace/00.sw/jdk-21.0.12.1+1`. 실행 전에 `build/test-results/unitTest`를 비웠다.

**신규 Java (클래스 10개를 각각 `--tests`로 지정, 와일드카드 없음)**
```
./gradlew.bat unitTest --tests "com.wonday.farm.change.validation.WorkCancellationAllInputTest" \
  --tests "com.wonday.farm.change.service.WorkCancellationAllCodecTest" \
  --tests "com.wonday.farm.change.service.WorkCancellationAllTargetsTest" \
  --tests "com.wonday.farm.change.service.WorkCancellationAllServiceTest" \
  --tests "com.wonday.farm.change.api.WorkCancellationAllApiTest" \
  --tests "com.wonday.farm.change.entity.WorkCancellationAllEntityTest" \
  --tests "com.wonday.farm.application.service.NotSelectedReasonMappingTest" \
  --tests "com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureServiceTest" \
  --tests "com.wonday.farm.demo.cancelall.DemoWorkCancellationAllApiTest" \
  --tests "com.wonday.farm.demo.cancelall.WorkCancelAllDemoPageTest" --console=plain
```

**관련 기존 Java (회귀 확인, 별도 실행)**
```
./gradlew.bat unitTest --tests "com.wonday.farm.application.entity.ApplicationEntityTest" \
  --tests "com.wonday.farm.job.entity.WorkScheduleCancelRecruitmentTest" \
  --tests "com.wonday.farm.application.service.ApplicationConditionMapperTest" \
  --tests "com.wonday.farm.work.service.WorkApplicantQueryServiceTest" \
  --tests "com.wonday.farm.demo.cancellation.WorkCancellationDemoPageTest" \
  --tests "com.wonday.farm.demo.earlyend.WorkEarlyEndDemoPageTest" \
  --tests "com.wonday.farm.demo.changereason.WorkChangeReasonDemoPageTest" --console=plain
```

선택 이유:
- ApplicationEntityTest: JobApplication에 메서드가 추가되고 개발 쪽이 기대값을 갱신했다.
- WorkScheduleCancelRecruitmentTest: WorkSchedule에 메서드가 추가됐다.
- ApplicationConditionMapperTest, WorkApplicantQueryServiceTest: `notSelectedReasonCode` 매핑이 바뀌었다.
- 화면 정적 테스트 3개: farm-login.html과 SecurityConfig가 바뀌었다.

**Node (새 파일 하나만)**
```
node --test docs/verification/2026-11-29-change-05-work-cancel-all/work-cancel-all-page.test.mjs
```

**실제 실행 여부**
- 테스트 실행 전에 `compileTestJava`만 두 번 실행해 컴파일 오류를 미리 확인했다. 이 단계에서는 테스트를 실행하지 않았다.
- 모든 Java 실행에서 `> Task :unitTest`가 실제로 실행됐다.
- 일부 실행 전 `rm`이 "Device or resource busy" 경고를 냈다. 그래도 결과 XML의 timestamp가 각 실행 시각(14:41~14:43Z)으로 새로 기록된 것을 확인했다.

**실행하지 않은 것**
- 전체 unitTest·test·integrationTest·fullTest·build/check, FlywayMigrationTests 등 통합 테스트, 커버리지 리포트
- Spring 컨텍스트·Testcontainers·MySQL·서버·브라우저
- 개발 DB·마이그레이션·이관 도구·`.env`·키
- 실제 시연 준비 API 호출

## 4. 결과 (실행별로 따로 기록, 합산하지 않음)

### 4.1 신규 Java

| 실행 | 실행 | 성공 | 실패 | 오류 | 건너뜀 | 비고 |
|---|---:|---:|---:|---:|---:|---|
| 1차 | 211 | 196 | 15 | 0 | 0 | 15건 모두 검증자 테스트 결함 (아래 설명) |
| 2차 | 211 | 210 | 1 | 0 | 0 | 같은 원인(호출 기록 혼입)의 남은 1건 |
| 3차 | 211 | 210 | 1 | 0 | 0 | 같은 테스트, 기록 정리 범위 부족 |
| 4차 | **211** | **211** | **0** | **0** | **0** | `BUILD SUCCESSFUL` |

4차 클래스별 결과: Input 68, Codec 15, Targets 11, Service 36, Api 39, Entity 10, Mapping 2, Fixture 18, DemoApi 9, Page 3. 모두 성공이다.

1차 실패 15건의 원인은 모두 검증자 테스트 코드였고, 운영 코드 결함은 아니다. 기대값은 낮추지 않았다.

1. **Fixture 13건 (Prepare 5 + Roster 8)**
   - 원인: 가짜 사례 조회 mock이 `Long` 객체를 `==`로 비교했다. 127보다 큰 ID가 같지 않은 것으로 처리돼 사례가 0건이 됐고, 서비스가 503을 반환했다.
   - 서비스는 누락을 503으로 처리했으므로 이는 오히려 올바른 동작이다.
   - 조치: `equals` 비교로 고쳤다.
2. **Service `referenceMismatch` 1건**
   - 원인: 이미 answer가 설정된 mock에 `given(mock.method(any()))`로 다시 설정해서, 기존 answer가 null 인자로 실행됐다.
   - 조치: `willReturn(...).given(mock)` 형태로 바꿨다.
3. **Service `lockOrder` 1건 (2·3차까지 이어짐)**
   - 원인 1: 변경 저장 2회를 1회로 기대했다. `times(2)`로 고쳤다.
   - 원인 2: 요청 본문을 만들 때 호출한 preview의 `findAssignments`·`members.findById` 기록이 순서 검증에 섞였다. 취소 실행 전에 이 두 mock의 호출 기록만 지우도록 했다(3차에서는 `targets`만 지워 실패, 4차에서 `members`도 추가).
   - 정렬·순서 기대값 자체는 그대로다.

### 4.2 관련 기존 Java (1차, 별도 실행)

| 클래스 | 실행 | 성공 | 실패 | 오류 | 건너뜀 |
|---|---:|---:|---:|---:|---:|
| ApplicationEntityTest | 7 | 7 | 0 | 0 | 0 |
| WorkScheduleCancelRecruitmentTest | 7 | 7 | 0 | 0 | 0 |
| ApplicationConditionMapperTest | 44 | 44 | 0 | 0 | 0 |
| WorkApplicantQueryServiceTest | 66 | 66 | 0 | 0 | 0 |
| WorkCancellationDemoPageTest | 3 | 3 | 0 | 0 | 0 |
| WorkEarlyEndDemoPageTest | 3 | 3 | 0 | 0 | 0 |
| WorkChangeReasonDemoPageTest | 3 | 3 | 0 | 0 | 0 |
| **합계 (이 실행만)** | **133** | **133** | **0** | **0** | **0** |

### 4.3 Node 화면 테스트 (1차)

| 실행 | 실행 | 성공 | 실패 | 건너뜀 |
|---|---:|---:|---:|---:|
| 1차 | 24 | 24 | 0 | 0 |

### 4.4 근거

- Java 결과는 `farm-api/build/test-results/unitTest/TEST-*.xml`의 testsuite 속성 `tests`·`failures`·`errors`·`skipped`를 기준으로 했다.
  - 1~4차와 기존 회귀 실행의 XML 사본은 세션 임시 폴더에 실행별로 보관했다.
  - 마지막 실행 결과 폴더에는 기존 회귀 XML만 남아 있다.
- Node 결과는 `node --test` 요약 출력(`tests 24 / pass 24 / fail 0`)을 기준으로 했다.

## 5. 검증한 정책

### 5.1 API·입력 (Input·Codec·Api 테스트)

**경로 ID**
- 1과 Long.MAX_VALUE는 허용한다.
- 다음은 400이다: 누락, 0, 음수, 부호, 선행 0, 공백, 소수, 지수, 문자열, 범위 초과, 전각 숫자, 0x 표기.
- 공고 ID·일정 ID 모두 GET·POST에서 확인했고, 이때 저장소는 호출되지 않는다.

**Idempotency-Key**
- 다음은 400이다: 누락, 공백, 길이 오류, UUID v1·v5, 잘못된 variant, 하이픈 없음, 중괄호, 앞뒤 공백, 쉼표 연결, 16진수 외 문자, 중복 헤더(다른 값·같은 값 2개).
- UUID v4의 대소문자는 소문자로 정규화한다. 대문자 키로 보낸 재요청도 같은 성공 기록을 찾는다.

**expectedTargetsVersion**
- 누락, 63·65자, 16진수 외 문자, 공백은 400이다.
- 대문자는 소문자로 정규화해 같은 값으로 처리한다.

**본문**
- 네 필드 모두 숫자·불리언·배열·객체를 문자열로 바꾸지 않고 400이다. null과 생략은 null로 읽는다.
- 깨진 JSON, 빈 본문, `null` 본문은 400이다. `text/plain`, form, Content-Type 누락은 415 `INVALID_REQUEST` JSON이다.

**사유와 설명**
- 사유는 허용 값만 받는다. 기상 사유이면 RAIN/WIND/HEAT/OTHER가 필수이고, 기상 외 사유이면 기상 세부 사유를 받지 않는다.
- 설명은 앞뒤 유니코드 공백만 제거한다. 빈 값·공백뿐인 값은 null이 된다.
- 정규화 후 500 코드 포인트까지 허용하고 501은 400이다. 이모지 500개, 한글 500자, 499자+이모지(UTF-16 501)의 경계를 확인했다.

**응답**
- 사전 조회와 최초 취소는 200, 필드 목록이 정확하고 `Cache-Control: no-store`다.
- 시각은 `+09:00` 마이크로초 문자열, sourceVersion은 문자열이다.
- 오류 응답 본문은 `code`·`message` 두 필드뿐이다. 다음이 노출되지 않는다: 내부 SQL·접속 정보·비밀번호·전화번호, "Exception" 문자열, 입력 원문, 요청 키.

**오류 상태 코드**

| HTTP | 확인한 경우 |
|---|---|
| 403 | 근로자, 세션 없음 |
| 404 | `JOB_POSTING_NOT_FOUND`, `WORK_SCHEDULE_NOT_FOUND` |
| 409 | TARGETS_CHANGED, IDEMPOTENCY_KEY_CONFLICT, RECRUITMENT_CANCELLED, WORK_ALREADY_STARTED, WORK_ALREADY_FINISHED, WORK_STATE_CONFLICT(상태 모순·무결성), WORK_CHANGE_SEQUENCE_EXHAUSTED |
| 503 | DB 장애, 일시 오류, 트랜잭션 생성 실패, 해석 불가 약정 |
| 500 | 예기치 못한 오류, 손상된 성공 기록 |

### 5.2 서비스 권한·취소 기준 (Service·Targets·Entity 테스트, 저장소 mock + 제어 Clock)

**권한과 모집 상태**
- DB의 현재 역할이 고용주인지 검사한다. 회원 없음, 근로자, 알 수 없는 역할은 잠금 전에 403이다.
- 타인 공고와 다른 공고의 일정은 404다.
- OPEN·PAUSED·CLOSED는 모두 허용하고 결과는 CLOSED가 된다. REMOVED는 새 요청이 409이며 잠금·쓰기·Clock 호출이 없다. REMOVED도 조회는 가능하다.

**시작 시각 기준**
- 약정 시작 1ns 전은 허용한다. 정확히 시작 시각, 1ns 후, 1시간 후는 전체 409이며 일정·대기자 상태와 쓰기가 바뀌지 않는다.
- 한 명만 시작했어도 전체 409다.
- 일정의 현재 예정 시각이 아니라 확정 근무의 약정 시각을 기준으로 한다. 양방향(일정은 미래·약정은 과거 → 409, 일정은 과거·약정은 미래 → 허용)을 확인했다.
- 조기 종료나 완료가 하나라도 있으면 전체 409이며 Clock·쓰기가 없다.

**기존 기록 보존**
- 기존 CANCELLED의 사유·설명·최초 시각·sourceVersion은 유지된다.
- 과거 회차(현재가 아닌 지원·근무)는 취소 대상과 집계에서 빠지고 상태도 유지된다.

**집계와 변경 대상**
- 정상 확정 2, 기존 취소 1, 대기 1, 기존 미선정 1이 섞인 경우 집계는 확정 2·취소 1·대기 1이다.
- 결과는 새 취소 2·기존 취소 1·미선정 1이다.
- 확정자가 없거나 전원 이미 취소돼도 200이며 새 취소는 0명이다. 보험 버전 저장은 없고 성공 기록은 저장된다.
- 현재 회차 PENDING만 NOT_SELECTED와 `WORK_CANCELLED`로 바뀐다. 기존 NOT_SELECTED(사유 null)와 과거 회차는 유지된다.
- 엔티티 메서드도 PENDING이 아닌 상태와 과거 회차를 거절한다.

**일정 상태**
- 성공하면 날짜는 CLOSED가 된다. 조건 버전(termsVersion)과 JOB-07 모집 취소 시각(`cancelledAt`)은 그대로다.
- `closeForWorkCancellation`은 REMOVED를 거절한다.

**사전 검증 후 저장**
- 다음 오류에서는 변경·버전·성공 기록 저장, 일정 상태 변경, 대기자 변경이 모두 일어나지 않는다: 명단 불일치, 종료·시작, 순번 소진, 해석 불가 시간대, 근무 참조 불일치, 스트림 잠금 실패.
- 저장 실패(변경·버전·성공 기록)는 예외가 그대로 전파되고, 이후 단계(성공 기록 저장)는 호출되지 않는다.
- **실제 DB 롤백은 mock으로 증명할 수 없어 미검증이다.**

### 5.3 명단 확인값 (Targets 테스트)

**변하지 않아야 하는 경우**
- 입력 순서를 뒤집어도 같은 명단이면 같은 값이다(64자 16진수).
- 기존 취소의 사유·설명·sourceVersion만 보완하면 값이 변하지 않는다.
- 과거 회차 상태가 바뀌어도 값이 변하지 않는다.

**바뀌어야 하는 경우**
- 지원 ID·근로자·회차·지원 상태
- 확정 근무 상태(취소·조기 종료·완료), 약정 시작 시각
- 확정자 수는 같고 구성원만 바뀐 경우(8002 → 8006)
- 대기자만 추가된 경우
- 일정의 상태·조건 버전·예정 시각·휴게

**모순·손상 데이터**
- 다음은 409 `WORK_STATE_CONFLICT`다: SELECTED인데 근무 없음, PENDING인데 근무 있음, 알 수 없는 지원 상태.
- 다음은 503이다: 과거 회차 혼입, 다른 일정의 지원, 같은 근로자 중복, 한 지원에 근무 2건, 완료 표시 불일치, 완료+변경 공존, 유형 없는 변경, 한 근무에 변경 2건.
- 정상 상태로 추측해 처리하지 않는다.

### 5.4 요청 재처리 (Service Replay·Api 테스트)

- 성공한 요청만 기록한다. 실패(409·400 등)에서는 성공 기록 저장이 없다.
- 같은 고용주·같은 키(대문자 포함)·정규화 후 같은 요청이면 최초 응답을 그대로 반환한다. 이때 새 변경·보험 버전·발행 순번·Clock 읽기가 없다.
- 최초 성공 뒤 대기자 추가, REMOVED 전환, 시작 시각 30일 경과, 사유 보완이 있어도 같은 요청은 최초 결과를 반환한다.
- 같은 키에 다음 중 하나라도 다르면 409 `IDEMPOTENCY_KEY_CONFLICT`다: 최신 명단 확인값, 사유, 기상 세부 사유, 설명(null 포함), 다른 일정.
- 키는 고용주별이다.
  - 다른 고용주가 같은 UUID를 보내면 그 고용주 기준으로만 성공 기록을 조회한다.
  - 첫 고용주의 기록을 돌려주지 않는다.
  - 성공 기록이 고용주별로 따로 저장된다.
- 재요청에서도 현재 역할과 공고 소유권을 검사한다. 역할을 잃으면 403, 소유권을 잃으면 404다.
- 보관·복원 시 ID·집계·상태·오프셋(+09:00·+05:30·Z)·마이크로초가 유지된다. 빈 items와 2,000건도 손실이 없다.
- 손상된 성공 기록은 200으로 반환하지 않는다. 깨진 JSON, `null`, 공고·일정 불일치, CLOSED가 아닌 상태, 건수와 items 불일치, 음수 집계, items 누락을 확인했고 API에서는 500이다.
- 재요청 3회 동안 삭제·갱신 호출이 없고 저장은 1회뿐이다. 자동 만료도 없다.

### 5.5 공통 시각·보험 변경 기록

- 모든 잠금을 확보한 뒤 Clock을 1회만 읽는다.
- 시작 비교는 절삭 전 시각으로 한다(1ns 경계). 저장은 마이크로초로 절삭한다(`23:59:59.999999999` → `.999999`).
- 새 취소마다 개인별 WorkChange(CANCELLED, actor=고용주, 공통 시각 3개, sourceVersion 1)와 보험 버전이 생긴다.
  - 보험 버전 항목: workerId, 발행 순번(근로자 스트림 마지막 값+1), changeId 연결, assignmentId, 시간대 GMT+9
- 결과 items와 newlyCancelledCount는 실제 새 취소(7001·7002)와 일치하고, changeId도 같다.
- 순번 소진은 409이며 쓰기와 상태 변경이 없다. 정확히 MAX까지는 허용된다.
- 잠금 호출 순서(mock inOrder): 고용주 확인 → 요청 잠금 → 공고 → 일정 → 성공 기록 조회 → 현재 지원 잠금 → 근무 참조 → 스트림(근로자 11·12·13 오름차순) → 근무 잠금 → 변경 잠금 → Clock → 변경 저장 → 버전 저장 → 성공 기록 저장
- **이 순서는 mock 호출 순서일 뿐이다. 실제 교착 방지나 동시 요청 직렬화를 검증한 것은 아니다.**

### 5.6 응답 매핑·엔티티

- APP-04 목록·상세와 WORK-01 지원자 목록·상세는 `notSelectedReasonCode`(`WORK_CANCELLED`)를 그대로 전달한다. 사유를 모르면 null이며 JSON에 null 필드로 나온다.
- 기존 호환 생성자는 null을 유지한다.
- 성공 기록 엔티티는 다음과 같다: `@Immutable`, 모든 컬럼 updatable=false·nullable=false, 응답 본문 LONGTEXT, 공개 변경 메서드 없음.
- DB CHECK·UNIQUE 제약은 실행하지 않았다.

### 5.7 데모 시연 준비 (DemoWorkCancellationAllFixtureService, mock)

**권한과 계정**
- 고용주가 아니면 잠금·생성 전에 403이다.
- demo-worker가 없거나 역할이 다르면 409 `DEMO_ACCOUNT_UNAVAILABLE`이다.
- 추가 시연 계정
  - 이미 있는 WORKER는 그대로 재사용하고, 비밀번호 해시를 덮어쓰거나 저장하지 않는다.
  - 역할이 다르면 409다.
  - 없으면 무작위 값을 암호화한 해시로 WORKER를 생성한다.

**사례 생성**
- 다섯 사례가 각각 한 번씩, 고정된 순서로 응답된다.
  - NORMAL: 지원 4·확정 3, 그중 기존 취소 1, 대기 1
  - TARGET_CHANGED: 지원 2·확정 1
  - EMPTY: 지원 0
  - ALL_CANCELLED: 확정 2·기존 취소 2
  - STARTED: 약정 시작이 기준 시각 이전, 확정은 시작 전
- 기존 취소는 내부 기록 경로 3건으로만 만들고, 선정 서비스는 호출하지 않는다.
- 사례 누락이나 오류는 정상 준비로 반환하지 않고 503이다. 확인한 경우: 0건, 4건, 4건+중복, 5건+중복, 4건+분류할 수 없는 날짜. 조회 순서를 뒤집은 정상 구성은 허용한다.

**기준 날짜와 순서**
- 자정 직후(UTC 15:30)에는 GMT+9 기준일 11-29를 1회 읽어 표식·일정·응답에 똑같이 쓴다. Clock이 3일 뒤로 바뀌어도 다시 읽지 않는다.
- 준비 순서: 고용주 → 요청 잠금 → Clock → demo-worker → 공고 → 일정 → 사례 조회

**새 세트 추가**
- 준비할 때마다 새 공고를 추가하고 표식 UUID가 다르다. 삭제 호출은 없다.
- 이전 취소·성공 기록은 서비스 의존성에 없어서 초기화할 경로가 없다.

**명단 변경 보조**
- 대기자 추가: 시연 근로자 4의 새 회차 PENDING을 만든다. 반복 호출은 중복 생성 없이 `changed=false`다. 과거 회차가 있으면 다음 회차로 만들고, 회차 값이 이상(음수·MAX)하면 503이다.
- 새 선정: 기존 `WorkSelectionService.select` 계약을 사용한다(고용주·공고·일정·지원 ID·현재 조건 버전). 재요청 결과면 `changed=false`다.
- 거절 조건
  - TARGET_CHANGED 이외 사례의 일정, 다른 공고의 일정: 404 `DEMO_FIXTURE_NOT_FOUND`
  - 타인 공고: 404
  - 표식 없음, 다른 고용주의 표식, 잘못된 날짜, 접미 공백, 다른 기능의 표식: 404
  - OPEN이 아닌 상태(CLOSED·PAUSED·REMOVED): 409 `DEMO_ROSTER_NOT_EDITABLE`
  - 시작 시각 이후: 409 `WORK_ALREADY_STARTED` (1초 전은 허용)
  - 시연 근로자 4 없음·역할 불일치: 409
- 순서: 고용주 → 요청 잠금 → 공고 → 일정 → Clock → 시연 근로자 → 지원 잠금

**선언과 데모 API**
- 4개 클래스 모두 `@Profile("farm-demo")`이고 READ_COMMITTED다. 사례 조회 SQL은 공고·고용주·표식 조건만 있고 쓰기 SQL은 없다.
- 데모 API(standalone)
  - 화면은 HTML·no-store이고, 준비는 201이다.
  - pending/selection은 200이며 select 플래그를 구분한다. 잘못된 ID는 400이다.
  - 오류 응답: 403, 404, 409, 선정 오류, 503, 500. 세션이 없으면 403이다.
  - 내부 메시지는 노출되지 않는다.

### 5.8 SecurityConfig (정적 문자열만)

- farm-demo 블록에만 다음 선언이 있고 중복은 없다.
  - `GET /demo/work-cancel-all` permitAll
  - 준비·pending·selection POST hasRole EMPLOYER
- 공통 블록에서 denyAll 앞에 다음 선언이 있다: 정식 preview GET과 취소 POST, 둘 다 hasRole EMPLOYER.
- permitAll, `ignoringRequestMatchers`, CSRF disable 문자열은 없다.
- 403 JSON 분기 문구와 경로 정규식이 있다.
- 실제 필터 체인은 실행하지 않았다.

### 5.9 화면 (Node 가짜 DOM, HTML 원문 스크립트 실행)

가짜 계정은 초기 `/me` 전에 정했다. select 기본값은 HTML의 첫 option과 같게 두었다. 확인한 24개 동작은 다음과 같다.

**로그인과 준비**
- 고용주로 로그인하면 준비 버튼만 활성화된다. 익명(401)·근로자는 모든 버튼이 비활성이고 CSRF·POST 요청이 없다.
- 준비 순서: CSRF → `/me` → POST(토큰 헤더). 다섯 사례를 표에 표시한다.
- 4건, 6건, 중복, 알 수 없는 사례, 잘못된 일정 ID 응답은 거절하고 자동으로 다시 준비하지 않는다.

**사전 조회**
- 날짜를 선택하면 정식 preview를 호출하고 인원·상태·확인값·명단을 표시한다.
- 명단 변경 버튼은 TARGET_CHANGED 사례에서만 보인다.

**전체 취소와 재요청**
- 전체 취소 순서: `/me` → CSRF → `/me` → POST → `/me`
  - 요청에는 토큰 헤더, UUID v4 키, JSON 형식이 들어가고, 본문에는 조회한 확인값과 정규화된 설명이 들어간다.
  - 200 집계를 표시하고, 성공 뒤에는 최신 명단을 확인할 때까지 새 취소를 잠근다.
- 동일 재요청은 최초 키·본문(확인값 포함)을 그대로 보낸다. 최신 명단 조회나 사유·설명 변경이 재요청 본문을 바꾸지 않는다. "최초 결과와 동일"로 안내한다.
- 응답 비교는 JSON 필드 순서와 무관하다(최상위·항목 모두 역순으로 바꿔 확인). 내용이 다르면 "확인 필요" 오류를 표시한다.
- 최신 명단을 확인한 뒤의 새 요청은 새 UUID와 최신 확인값을 쓴다.

**명단 변경 409**
- 대기자 추가나 새 선정 뒤에도 이전 확인값을 유지한다(자동 조회 없음). 이어서 취소하면 409다.
- 409 뒤에는 최신 명단을 확인할 때까지 취소가 잠긴다. 다시 눌러도 POST가 없고, 재전송 버튼도 비활성이다.
- 확인 후에는 새 키로 200이다. 새 선정을 반복하면 "이미 적용" 안내를 표시한다.

**결과 보존과 결과 불명**
- 보조 조회가 500이나 통신 오류로 실패해도 이미 받은 성공 결과·상태를 지우지 않는다. 동일 재요청도 가능하다.
- 다음 경우는 결과 불명 요청으로 보관한다: POST 통신 오류, 비JSON 200, 성공 형식 오류 200, 비JSON 502.
  - 새 취소·준비·재요청·조회가 잠기고 자동 재전송은 없다.
  - "그대로 재전송"은 같은 키·본문을 보낸다.
- CSRF 조회 실패(403, 빈 토큰, 통신 오류)는 POST를 보내지 않았으므로 결과 불명과 구분된다. 재전송 버튼은 비활성이고 취소는 다시 가능하다.

**중복 클릭·종료·계정 전환**
- 응답 대기 중 취소·재요청·준비를 다시 누르면 무시된다(POST 1회).
- 페이지 종료: 늦게 도착한 응답을 반영하지 않는다. 사례·명단·결과·키를 정리하고, 모든 버튼을 비활성화하며, 요청 signal이 aborted 상태가 된다.
- 다른 고용주로 전환하면 POST 없이 사례·명단·확인값을 정리한다. 근로자 세션으로 전환하면 결과·사례를 정리한다.

**오류 안내와 입력 처리**
- 시작 사례의 409는 최신 확인을 요구한다. 400은 확인값을 유지해 다시 보낼 수 있다.
- 기상 외 사유이면 `weatherReasonCode`를 null로, 공백 설명은 null로 보낸다. 501자는 요청 전에 막고, 이모지 500개는 허용한다.

**보안 표시와 기타**
- 서버 라벨의 HTML은 문자 그대로 표시한다. CSRF 토큰은 화면 어디에도 나오지 않는다.
- innerHTML, document.write, cookie, 웹 저장소, console 접근이 0건이다. 모든 요청은 same-origin·no-store다.
- `randomUUID`가 없으면 `getRandomValues`로 v4 형식을 만들고, 둘 다 없으면 요청 전에 오류를 표시한다.
- 로그인 메뉴(farm-login.html 실행): 전체 취소 링크는 기본 숨김이고 고용주에게만 보인다. CSS `display:block` 선택자 집합에 포함되며, 이 검사는 선택자 순서·인접 관계·마지막 `{`에 의존하지 않는다.

## 6. 결함과 관찰

**결함: 없음.** 운영 코드 수정 요청도 없다.

**관찰 (정책 확인 권장, 결함 아님)**
- **O-1 (404 코드 비대칭):** 타인 공고에 대한 사전 조회는 404 `WORK_SCHEDULE_NOT_FOUND`를 반환한다. 공고와 일정을 한 번에 조회하기 때문이다. 같은 경우 취소 POST는 404 `JOB_POSTING_NOT_FOUND`다. 둘 다 규격의 404이지만 코드가 다르다.
- **O-2 (이미 취소된 근로자의 스트림 잠금):** 확정 근무 참조가 있는 근로자는 이미 취소됐더라도 스트림 `ensureExists`·잠금 대상에 들어간다. 새 버전은 생기지 않는다. 불필요한 잠금 범위가 실제 DB에서 성능·경합에 영향을 주는지는 미검증이다.
- **O-3 (잘못된 준비 응답과 기존 표):** 화면은 잘못된 준비 응답을 거절하지만, 이전에 정상으로 준비한 사례 표는 지우지 않고 유지한다. 잘못된 사례를 성공으로 반영하지 않는다는 요구는 충족한다. CHANGE-04 D-1 수정 화면은 이 경우 표를 비운다.
- **O-4 (공백 정의 차이):** 화면의 설명 정리는 JavaScript `trim()`을 쓰고, 서버는 Java `isWhitespace`/`isSpaceChar`를 쓴다. 두 공백 정의가 일부 문자(예: U+FEFF)에서 다르다. 화면이 먼저 잘라서 보내므로 저장값 차이는 실제 영향이 작을 것으로 보이지만, 서버 기준과 화면 글자 수 표시가 다를 수 있다.
- **O-5 (본문 검증 순서):** 요청 키·본문 검증이 역할 검사보다 먼저다. 그래서 근로자가 잘못된 본문을 보내면 403이 아니라 400을 받는다. 실제 운영에서는 Security의 hasRole이 먼저 막을 것으로 예상하지만, 실행으로 확인하지 않았다.

## 7. 미검증 범위

- 실제 MySQL의 다음 동작: `ensureExists` native SQL, 비관적 잠금, 잠금 대기·교착 방지, 동시 첫 요청의 고용주 잠금 직렬화, 트랜잭션 롤백, REPEATABLE READ 스냅샷, V14의 CHECK·UNIQUE·FK·LONGTEXT
- JPQL·native 쿼리(현재 회차·소유자·정렬 조건)의 실제 실행 결과. mock은 조건을 흉내 낸 것일 뿐이다.
- 실제 Security 필터 체인: 세션, 익명 401, CSRF 403, hasRole, 403 JSON 분기 실행, 세션 격리
- Boot 구성 JsonMapper와 HTTP 메시지 변환기(테스트는 기본 JsonMapper·standalone 변환기), farm-demo 프로필의 실제 활성화
- `WorkChangeRecorder.recordValidatedChange`, `WorkSelectionService.select`, PasswordEncoder의 실제 동작(시연 테스트에서는 mock)
- 실제 브라우저: 렌더링, fetch 중단, pagehide, crypto. 가짜 DOM 결과는 실제 브라우저·서버 검증이 아니다.
- 실제 시연 준비 API 호출과 개발 DB 데이터(실행하지 않음)
- 전체 테스트, 통합 테스트(FlywayMigrationTests 포함), 커버리지, CI. 전체 90% 달성은 이번 완료 조건이 아니다.

## 8. 커밋 상태

`git add`·커밋·푸시·PR·병합·브랜치 전환은 하지 않았다.
