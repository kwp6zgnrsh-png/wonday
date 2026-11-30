# WORK-05 일반 모집 마감 단위 테스트 검증 보고서

- 작성일: 2026-11-30
- 저장소: `C:\Users\HCB\Desktop\wonday` · 브랜치 `work-close` · HEAD `a4670fe`(PR #44 병합 커밋) · 대상 코드는 미커밋 상태
- 기준 문서: `farm-api/docs/work-05-recruitment-close-api.md`
- 검증자 역할: 테스트 작성·실행·보고만 했습니다. 운영 Java·HTML·SQL·Gradle·CI는 수정하지 않았습니다.

## 0. 요약

| 구분 | 결과 |
| --- | --- |
| 운영 결함 | **발견하지 못함** → `FIX_REQUEST.md` 작성하지 않음 |
| 신규 Java 최종(2차) | 240건 성공 / 실패 0 / 오류 0 / 스킵 0 |
| 관련 기존 Java 회귀(별도 실행) | 90건 성공 / 실패 0 / 오류 0 / 스킵 0 |
| 화면 Node(1차) | 25건 성공 / 실패 0 / 스킵 0 |
| 테스트 자체 결함 | 2건(컴파일 1·문자열 검사 1) — 운영 결함 아님, 기대값 완화 없음 |

사용자가 farm-demo에서 직접 확인한 마감·동일 재요청 200·명단 변경 409·마감 이력 보존 결과는 이 보고서의 자동 테스트 수치에 **포함하지 않았습니다**.
이전 보고서(CHANGE-03·04·05)의 수치와도 합산하지 않았습니다.

## 1. 실행 명령·클래스·화면 테스트 파일

모두 `C:\Users\HCB\Desktop\wonday\farm-api`에서 실행했습니다. JDK: `JAVA_HOME=C:\Users\HCB\Desktop\woori-workspace\00.sw\jdk-21.0.12.1+1`.

### 1.1 신규 WORK-05 단위 테스트 (정확한 클래스 10개)

```
.\gradlew.bat unitTest --tests "com.wonday.farm.work.validation.RecruitmentCloseInputTest" --tests "com.wonday.farm.work.dto.RecruitmentCloseJsonTest" --tests "com.wonday.farm.work.service.RecruitmentCloseTargetsTest" --tests "com.wonday.farm.work.service.RecruitmentCloseServiceTest" --tests "com.wonday.farm.work.api.RecruitmentCloseApiTest" --tests "com.wonday.farm.work.entity.RecruitmentCloseEntityTest" --tests "com.wonday.farm.demo.recruitmentclose.DemoRecruitmentCloseFixtureServiceTest" --tests "com.wonday.farm.demo.recruitmentclose.DemoRecruitmentCloseQueryServiceTest" --tests "com.wonday.farm.demo.recruitmentclose.DemoRecruitmentCloseApiTest" --tests "com.wonday.farm.demo.recruitmentclose.RecruitmentCloseDemoPageTest"
```

같은 명령을 세 번 호출했습니다. 첫 호출은 테스트 컴파일 오류로 테스트가 하나도 실행되지 않아 실행 횟수에 넣지 않았습니다(3절).

### 1.2 관련 기존 회귀 테스트 (정확한 클래스 9개, 별도 실행)

선택 근거: 이번 변경이 `WorkSchedule`(closeRecruitment 추가, 전체 취소·모집 취소 시 연결 해제), `JobApplication`(rejectForRecruitmentClose 추가), `SecurityConfig`, `farm-login.html`을 수정했고, 데모 준비가 CHANGE-05 생성기를 재사용하기 때문입니다.

```
.\gradlew.bat unitTest --tests "com.wonday.farm.application.entity.ApplicationEntityTest" --tests "com.wonday.farm.job.entity.WorkScheduleCancelRecruitmentTest" --tests "com.wonday.farm.change.entity.WorkCancellationAllEntityTest" --tests "com.wonday.farm.change.service.WorkCancellationAllServiceTest" --tests "com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureServiceTest" --tests "com.wonday.farm.demo.cancelall.WorkCancelAllDemoPageTest" --tests "com.wonday.farm.demo.cancellation.WorkCancellationDemoPageTest" --tests "com.wonday.farm.demo.earlyend.WorkEarlyEndDemoPageTest" --tests "com.wonday.farm.demo.changereason.WorkChangeReasonDemoPageTest"
```

`ApplicationEntityTest`는 개발 측이 이미 수정해 둔 미커밋 테스트이며 그대로 실행했습니다. `FlywayMigrationTests`(개발 측 수정, integration 태그)는 지시대로 실행하지 않았습니다.

### 1.3 화면 단위 테스트 (새 파일 1개만)

```
node --test docs/verification/2026-11-30-work-05-recruitment-close/recruitment-close-page.test.mjs
```

실행하지 않은 것: 전체 `test`, 필터 없는 `unitTest`, `integrationTest`, `fullTest`, build/check, 커버리지 리포트, FlywayMigrationTests, 기존 Node 화면 테스트, 서버·브라우저·Docker·실제 DB·시연 준비 API.

## 2. 실행별 결과 (합산하지 않음)

| 실행 | 시각(UTC) | 실행 | 성공 | 실패 | 오류 | 스킵 | 근거 |
| --- | --- | ---: | ---: | ---: | ---: | ---: | --- |
| 신규 Java 컴파일 시도 | — | 0 | — | — | — | — | 테스트 컴파일 오류로 미실행 |
| 신규 Java 1차 | 2026-11-30T00:39:59Z | 240 | 239 | 1 | 0 | 0 | `evidence/java-run1/` |
| 신규 Java 2차 | 2026-11-30T00:41:25Z | 240 | 240 | 0 | 0 | 0 | `evidence/java-run2/` |
| 기존 회귀 1차 | 2026-11-30T00:42:29Z | 90 | 90 | 0 | 0 | 0 | `evidence/java-regression1/` |
| Node 화면 1차 | 2026-11-30 | 25 | 25 | 0 | — | 0 | `evidence/node-run1.txt` |

실행마다 결과 XML을 바로 별도 폴더로 복사해 덮어쓰기·혼합을 막았습니다. 매 실행 후 `build/test-results/unitTest`에는 그 실행의 클래스 파일만 있었습니다.

### 2.1 신규 Java 2차 클래스별

| 클래스 | 건수 |
| --- | ---: |
| `work.validation.RecruitmentCloseInputTest` | 66 |
| `work.dto.RecruitmentCloseJsonTest` | 21 |
| `work.service.RecruitmentCloseTargetsTest` | 13 |
| `work.service.RecruitmentCloseServiceTest` (사전 조회 6·최초 마감 9·거절 8·이미 CLOSED 3·재전송 8·손상 기록 12·순서/예외 6) | 52 |
| `work.api.RecruitmentCloseApiTest` | 44 |
| `work.entity.RecruitmentCloseEntityTest` | 15 |
| `demo.recruitmentclose.DemoRecruitmentCloseFixtureServiceTest` | 5 |
| `demo.recruitmentclose.DemoRecruitmentCloseQueryServiceTest` | 9 |
| `demo.recruitmentclose.DemoRecruitmentCloseApiTest` | 12 |
| `demo.recruitmentclose.RecruitmentCloseDemoPageTest` | 3 |
| 합계(같은 실행 안의 클래스 합) | 240 |

### 2.2 기존 회귀 클래스별

ApplicationEntityTest 7 · WorkScheduleCancelRecruitmentTest 7 · WorkCancellationAllEntityTest 10 · WorkCancellationAllServiceTest 36(사전 확인 3·최초 전체 취소 24·요청 재처리 7·기타 2) · DemoWorkCancellationAllFixtureServiceTest 18(준비 9·명단 변경 8·선언 1) · 화면 정적 테스트 4개 각 3 = 90.

## 3. 테스트 작성 중 수정한 테스트 자체 문제 (운영 결함 아님)

| # | 위치 | 원인 | 조치 |
| --- | --- | --- | --- |
| T-1 | `DemoRecruitmentCloseFixtureServiceTest` 선언 검사 | `List<Class<?>>`에 `containsExactly(Class)`를 써서 제네릭 컴파일 오류. 테스트 미실행 | 클래스 이름 문자열 비교로 변경. 검사 내용 동일 |
| T-2 | `RecruitmentCloseDemoPageTest.security` (1차 실패 1건) | 금지 문자열 `recruitment-close").permitAll()`이 허용 대상인 화면 경로 `/demo/recruitment-close`의 permitAll과도 일치 | 금지 대상을 정식 API·데모 데이터 API 경로로 정확히 지정. 동시에 "permitAll은 화면 경로 1곳뿐"이라는 검사를 **추가**해 오히려 강화 |

- 실패 테스트를 삭제·제외하거나 기대값을 완화하지 않았습니다.
- Long ID 비교: 가짜 저장소 응답은 모두 `equals` 또는 `longValue()` 기본형 비교를 씁니다. 객체 `==` 비교는 쓰지 않았습니다.
- Long 캐시 범위(-128~127) 밖의 큰 ID(예: 고용주 700001·공고 700101·일정 700201·지원 900002)로 마감·재전송·이미 CLOSED 새 요청·이력 조회를 별도 확인했습니다. 운영 코드에서 boxed `==` 문제는 나타나지 않았습니다.
- 가짜 세계의 mock 응답 규칙은 `willReturn/willAnswer(...).given(mock)` 형태로 재정의했습니다. 기존 응답 규칙이 빈 인자로 실행되는 문제를 피하기 위해서입니다.

## 4. 검증한 정책

### 4.1 API·입력 (standalone MockMvc, 실제 컨트롤러·오류 처리기·서비스·코덱, 저장소만 mock)

- 사전 조회 200: 필드 집합, 문자열 근무일·상태, 64자 소문자 확인값, 확정·대기 인원, 지원 ID 오름차순 items, null 근무 ID. 이름·전화번호 필드 없음.
- 마감 200: 필드 집합, `closedAt`이 `+09:00` 마이크로초 문자열(`2026-12-05T12:04:05.123456+09:00`), 이력 ID, 확정·미선정 인원.
- 연결 없는 기존 CLOSED: `closureId`·`closedAt` 모두 JSON null.
- 경로 ID 거절(사전 조회·마감 양쪽): 0·음수·선행 0·소수·문자·long 범위 초과·앞뒤 공백·부호·지수 → 400.
- `Idempotency-Key` 거절: 누락·공백·잘못된 UUID·v4 아님·variant 오류·하이픈 없음·중복 헤더(같은 값 포함)·쉼표 결합 → 400.
- 유효한 대문자 UUID v4는 소문자로 저장합니다.
- 확인값 거절: 누락·null·길이·16진수 외 문자 → 400. 대문자는 소문자로 정규화합니다.
- 숫자·불리언·배열·객체 확인값은 문자열로 자동 변환하지 않고 400입니다(전용 역직렬화기 + 입력 검증 이중 확인).
- 빈 본문·`null`·깨진 JSON·배열 본문 → 400.
- 본문 형식 `text/plain`·form·형식 없음 → 415 전용 JSON(`INVALID_REQUEST`).
- 모든 성공·전용 오류에 `Cache-Control: no-store`가 붙습니다.
- 오류 본문은 `code`·`message` 두 필드뿐입니다. SQL·접속 정보·비밀번호·전화번호·예외 이름·입력 원문·요청 키가 나오지 않습니다.
- 오류 코드 매핑:
  - 무결성 예외 → 409 `WORK_STATE_CONFLICT`
  - DB 접속 장애·쿼리 시간 초과·트랜잭션 생성 실패 → 503
  - 예상하지 못한 예외·손상된 성공 기록 → 500(200 아님)
  - 404 `JOB_POSTING_NOT_FOUND`·`WORK_SCHEDULE_NOT_FOUND`
  - 409 `TARGETS_CHANGED`·`RECRUITMENT_CANCELLED`·`IDEMPOTENCY_KEY_CONFLICT`

### 4.2 일반 마감 서비스 (저장소 mock + 제어 가능한 Clock)

**권한·상태·시점**
- 현재 DB 역할이 고용주가 아니거나(근로자·관리자 코드·회원 없음) 그러면 AccessDenied이며, 요청 잠금·공고 조회 전에 멈춥니다.
- 본인 공고가 아니면 404 `JOB_POSTING_NOT_FOUND`, 그 공고의 일정이 아니면 404 `WORK_SCHEDULE_NOT_FOUND`입니다.
- OPEN·PAUSED에서 마감할 수 있고, 이력의 이전 상태가 각각 저장됩니다.
- 예정·약정 시작 정각 이후와 종료 이후에도 마감됩니다.
- 정원 미달·확정자 없음·지원자 없음·전원 기존 취소에서도 마감됩니다.
- 조기 종료·완료 근무가 섞여 있어도 마감되며, 해당 근무는 바뀌지 않고 확정 인원에 포함됩니다.
- REMOVED 새 요청은 409 `RECRUITMENT_CANCELLED`입니다. 명단 잠금·저장·시각 읽기 없음.
- 이미 CLOSED에 최신 확인값으로 새 키를 보내면 200이고, 이번 미선정은 0명, 기존 이력 ID·최초 시각이 반환됩니다.
- 오래된 확인값은 CLOSED여도 409입니다.

**변경 대상과 보존**
- 현재 회차 PENDING만 `NOT_SELECTED` + `RECRUITMENT_CLOSED` + 이력 ID가 됩니다.
- 그대로 유지되는 것:
  - 선정·기존 `WORK_CANCELLED` 미선정·과거 회차(PENDING 포함)
  - 지원 회차·접수 시각·지원 당시 버전
- 일정: `CLOSED`가 되고 현재 마감 ID가 연결됩니다. `termsVersion`·`cancelledAt`·시작 시각은 그대로입니다.
- 확정 근무 ID·약정 시각·약정 버전·일당·완료 정보, 기존 취소 기록의 종류·설명·sourceVersion은 그대로입니다.
- 서비스 생성자에 보험 스트림·개인 변경·버전 저장소가 없습니다. 개인별 WorkChange·보험 버전·순번을 만들 수 있는 경로가 구조적으로 없습니다.
- 명단 불일치·모순 명단·잠금 조회 실패·REMOVED에서는 이력·미선정·일정 변경·성공 기록이 하나도 저장되지 않습니다.

### 4.3 명단 확인값 (RecruitmentCloseTargets)

- 지원·근무·변경 목록 순서를 뒤집어도 같은 값입니다.
- 다음 변화는 감지합니다:
  - 구성원: 인원수가 같아도 근로자 교체, 지원 ID 교체, 근무 ID·변경 ID 교체
  - 지원: 대기자 추가, 새 선정(대기 → 선정 + 근무), 회차·지원 상태·미선정 사유·지원의 마감 연결 변화
  - 근무: 개인 취소·조기 종료·완료
  - 일정·공고: 일정 상태·조건 버전·시작 시각·현재 마감 연결, 공고 일당·작업지·정원
- 다음 변화는 감지하지 않습니다(의도대로): 기존 취소의 사유·설명 보완(`revise`), sourceVersion, 고용주 이름, 지원 접수 시각.
- 과거 회차는 명단에 넣지 않습니다. 재전송 경로에서 과거 회차를 바꿔도 결과가 같습니다.
- 모순 데이터는 정상으로 추측하지 않습니다:
  - 409 `WORK_STATE_CONFLICT`: SELECTED인데 근무 없음, PENDING·NOT_SELECTED인데 근무 있음, 알 수 없는 지원 상태
  - 503: 중복 지원, 같은 근로자의 현재 지원 2건, 다른 일정의 지원, 과거 회차 행 유입, 한 지원의 근무 2건, 소속 없는 근무·변경, 한 근무의 변경 2건, 완료와 변경이 함께 있음, 완료 정보 반쪽, 변경 종류 없음, ID 누락
- `confirmedCount`: 실제 근무 중 CANCELLED 제외, EARLY_ENDED·COMPLETED 포함. `pendingCount`: 현재 회차 PENDING 수.

### 4.4 요청 키·최초 결과 보관

- 성공 기록 조회는 고용주·정규화 키 기준입니다. 다른 고용주가 같은 UUID로 남긴 기록과 섞이지 않습니다.
- 같은 고용주·키·정규화 후 같은 요청(대문자 키·대문자 확인값 포함)이면 최초 응답이 그대로 옵니다.
  - Clock을 다시 읽지 않습니다.
  - 명단 잠금 조회, 이력 추가, 성공 기록 추가가 없습니다.
- 같은 키에 최신 확인값·다른 일정·다른 공고를 보내면 409 `IDEMPOTENCY_KEY_CONFLICT`입니다.
- 성공 후 명단 변경, REMOVED, 재개 가정(OPEN·연결 해제·새 대기자) 뒤에도 같은 요청은 최초 결과만 받습니다.
  - 다시 닫지 않으며, 일정 OPEN과 새 대기자 PENDING도 그대로입니다.
- 재전송에도 현재 DB 역할과 공고 소유권을 확인합니다. 근로자로 바뀌면 403, 소유권이 없으면 404이며, 성공 기록 조회 전에 멈춥니다.
- 이미 CLOSED의 새 키 요청은 성공 기록만 추가하고 마감 이력은 추가하지 않습니다.
- 성공 기록은 삭제·갱신 호출이 없습니다. 엔티티에 만료 필드·공개 변경 메서드가 없습니다.
- 보관·복원 결과는 ID·`+09:00` 마이크로초 시각·집계·null이 그대로이고, 큰 ID도 그대로입니다.
- 다음 성공 기록은 200으로 돌려주지 않고 예외가 됩니다(API에서는 500):
  - JSON 손상·빈 객체
  - 공고·일정 불일치, CLOSED 아님
  - 기록과 응답의 마감 ID 불일치
  - 마감 ID와 시각 중 한쪽만 있음, 마감 ID 0
  - 음수 집계
  - 연결 없는 CLOSED인데 미선정이 1 이상

### 4.5 마감 이력·엔티티

- 실제 전환마다 이력 1건이 생깁니다. 저장 값:
  - 고용주·공고·일정·이전 상태
  - 서버 시각: UTC 마이크로초. 나노초는 잘라서 보관합니다.
  - 당시 확정·미선정 인원
- 재개 가정 후 새 실제 마감은 새 이력(902)을 만듭니다. 이전 이력(901)의 시각과 기존 지원의 901 연결은 보존되고, 새 대기자는 902에 연결됩니다.
- `closeForWorkCancellation`(전체 취소)과 `cancelRecruitment`(모집 취소)는 일정의 현재 일반 마감 연결만 해제합니다. 지원의 이력 연결은 유지됩니다.
  - 기존 회귀 `WorkCancellationAllEntityTest`·`WorkScheduleCancelRecruitmentTest`도 통과했습니다.
- `rejectForRecruitmentClose`: 현재 회차 PENDING만 처리합니다. SELECTED·NOT_SELECTED·과거 회차·이력 ID 0 이하는 IllegalStateException이고 상태가 그대로입니다. 과거 회차가 된 뒤에도 연결은 유지됩니다.
- `closeRecruitment`: OPEN·PAUSED만 처리합니다. CLOSED·REMOVED·ID 0 이하는 거절하고 상태가 그대로입니다.
- `RecruitmentClosure` 생성자는 ID·이전 상태(OPEN·PAUSED만)·시각·음수 집계를 검사합니다.
- 마감 이력·성공 기록:
  - `@Immutable`이고, id 외 모든 컬럼이 `updatable=false`입니다.
  - getter 외 공개 메서드가 없습니다.
- 현재 일반 마감 연결이 실제 이력을 가리키지 않거나, 다른 일정·다른 고용주의 이력을 가리키면 503입니다. 성공 기록은 남지 않습니다.
- V15는 정적 문자열만 확인했습니다:
  - 세 테이블, 고용주·키 UNIQUE, 연결 열, RECRUITMENT_CLOSED·이전 상태 CHECK
  - 기존 데이터 INSERT·UPDATE·DELETE·DROP TABLE 없음

### 4.6 잠금 순서·저장 예외 (mock 호출 순서 기준)

- 호출 순서:
  1. 역할(`members.findById`)
  2. 요청 잠금 행 보장, 고용주 잠금
  3. 공고 `findOwnedForUpdate`, 일정 `findByIdAndJobPosting_Id`
  4. 성공 키 조회
  5. 현재 지원 → 확정 근무 → 개인 변경 `…ForUpdate`
  6. 이력 저장 → 성공 기록 저장
- 근무 조회 인자는 지원 ID 오름차순, 변경 조회 인자는 근무 ID 오름차순입니다.
- 마감 경로에서는 잠금 없는 조회를 쓰지 않습니다.
- 변경 잠금 조회 시점까지 Clock을 읽지 않았고(0회), 전체 1회만 읽습니다. 명단 비교 실패 시 Clock 0회입니다.
- 선언:
  - 잠금 조회 3개와 요청 잠금·공고·일정 조회는 `PESSIMISTIC_WRITE`이고, 사전 조회용 4개에는 잠금이 없습니다.
  - 현재 회차·ID 정렬 JPQL입니다.
  - 사전 조회는 `readOnly`·`REPEATABLE_READ`, 마감은 쓰기·`READ_COMMITTED`·`REQUIRED` 한 트랜잭션입니다.
- 저장 예외:
  - 이력 저장 실패: 예외가 전파되고 대기자·일정·성공 기록이 바뀌지 않습니다.
  - 이력 ID 없음: 503이고 같은 결과입니다.
  - 성공 기록 저장 실패: 예외가 전파되고 성공 응답으로 바뀌지 않습니다.
  - 잠금 조회 실패: 저장이 없습니다.

### 4.7 데모 시연 준비·저장 이력 조회

- 준비 어댑터:
  - 기존 생성기 결과의 다섯 사례를 순서·일정 ID·근무일·상태 그대로 전달하고, 라벨만 WORK-05 안내로 바꿉니다(CHANGE-05 표식 없음).
  - 거절(503): null 응답, 공고 ID 0, 사례 null·4개·6개, 중복, 알 수 없는 사례, 소문자 사례, null 항목, 일정 ID 0, 근무일 null.
  - 생성기 예외는 그대로 전파합니다. 재호출은 없습니다.
  - 명단 변경은 같은 인자(대기자 false·선정 true)로 위임하고 결과를 그대로 반환합니다.
  - 생성자·필드가 CHANGE-05 생성기 하나뿐이라, 준비가 일반 마감 서비스를 호출할 경로가 없습니다.
  - 데모 5종에 `@Profile("farm-demo")`가 선언되어 있습니다.
- 저장 이력 조회:
  - 마감 전: 이력 0건, 현재 연결 null.
  - 실제 마감 후: 이력 ID·처리 고용주·이전 상태·`+09:00` 최초 시각·당시 인원을 매핑합니다. 지원의 `RECRUITMENT_CLOSED`·마감 ID·기존 확정 근무 ID·상태도 나옵니다.
  - 동일 재요청·이미 CLOSED 새 요청 뒤에도 이력 1건이 그대로입니다.
  - 다른 고용주·공고·일정의 행은 섞이지 않습니다.
  - CLOSED인데 연결이 없거나 OPEN이면 현재 연결은 null입니다.
  - 잘못된 이력 행(ID·시각 없음, 고용주·공고·일정 불일치, 음수)과 현재 연결 불일치는 503입니다.
  - 권한 없음은 403, 소유 일정이 없으면 404, ID가 0 이하면 400이며, 이력 조회 전에 멈춥니다. 모순 명단은 409입니다.
  - 조회는 잠금 조회·저장·Clock 읽기 없이 동작하고, 지원·일정 상태도 바뀌지 않습니다.
- 데모 API(standalone):
  - 화면 GET 200 `text/html` no-store, 준비 201, 명단 변경·이력 200 no-store.
  - 경로 ID 오류는 400이고 서비스를 호출하지 않습니다.
  - 오류 매핑: 503·404(생성기)·403·DB 장애 503·500. 오류 본문은 비노출입니다.

### 4.8 화면 (가짜 DOM·mock fetch, `farm-recruitment-close.html` 원문 스크립트)

25개 테스트 이름은 `evidence/node-run1.txt`에 있습니다. 주요 확인:

- 계정:
  - 고용주 로그인 후에만 준비 버튼이 켜집니다.
  - 익명·근로자는 모든 버튼이 꺼져 있고, 눌러도 CSRF·POST가 나가지 않습니다.
- 준비 응답:
  - 다섯 사례 검증과 표시, 근무일·일정 ID 표시.
  - 잘못된 준비 응답 9종은 거절합니다. 이전 정상 사례 표와 선택 명단을 비우고, 자동 재준비는 없습니다. CHANGE-05의 O-3(이전 표 유지)과 달리 이번 화면은 비웁니다.
- 명단 확인: 확정·대기 인원, 상태, 확인값, 명단 표시.
- 마감 요청:
  - CSRF를 자동 조회해 토큰 헤더로 보냅니다.
  - 새 요청마다 UUID v4 새 키를 씁니다. randomUUID가 없으면 getRandomValues로 만들고, crypto가 없으면 POST 없이 안내합니다.
  - 정식 WORK-05 경로로 보내고, 본문은 확인값만 담습니다.
  - 200 응답의 이력 ID·시각·미선정 인원을 표시하고 이력을 자동으로 다시 조회합니다.
- 동일 재요청:
  - 최초 키·본문·이전 확인값을 그대로 보냅니다. 최신 조회 뒤에도 본문이 바뀌지 않습니다. CSRF 토큰은 매번 새로 받습니다.
  - 응답 비교는 필드 순서와 무관합니다. 키를 역순으로 바꾼 같은 값은 동일로, 값이 다르면 경고로 처리합니다.
- 명단 변경 409:
  - 대기자 추가·새 선정 후 이전 확인값으로 보내면 409입니다.
  - 409 뒤 최신 조회 전에는 눌러도 POST가 나가지 않고, 조회 후 새 키로 200입니다.
  - 이미 CLOSED에 새 요청을 보내면 미선정 0명·기존 이력 #901을 유지하고 이력 건수도 유지합니다.
- 이력 조회 실패:
  - 503·통신 오류·형식 오류 모두 마감 성공 응답을 유지하고 결과 불명으로 바꾸지 않습니다.
  - 직전 정상 이력 표와 지원 표를 보존하고 별도로 안내합니다.
- 결과 불명과 CSRF 실패 구분:
  - POST 통신 오류·읽을 수 없는 응답·형식 불일치 200은 결과 불명으로 처리합니다. 같은 키·본문을 보관하고 재전송 버튼만 켭니다. 자동 POST 재시도는 없습니다.
  - POST 전 CSRF 실패는 POST 없이 재전송 버튼을 끄고, 같은 명단으로 다시 마감할 수 있습니다.
  - 재전송 중 CSRF가 실패해도 보관한 요청은 유지됩니다.
- 중복 클릭·종료·계정 변경:
  - 응답 대기 중에는 버튼이 꺼지고, 다시 눌러도 POST는 1회입니다.
  - 페이지를 닫은 뒤 늦게 온 마감·명단 응답은 반영하지 않고, 명단·키·응답을 비웁니다.
  - 계정이 바뀌면 화면을 비우고 버튼을 끕니다. POST 응답 직후 계정이 바뀐 경우에도 결과를 표시하지 않습니다.
  - 다른 날짜를 고르면 비교 기준·키를 비우지만, 저장 이력은 다시 조회됩니다.
- 출력·보안:
  - 화면 출력은 textContent로만 합니다. `<img onerror>` 라벨도 글자로 표시되고 innerHTML·document.write를 쓰지 않습니다.
  - console·웹 저장소·document.cookie를 쓰지 않으며, CSRF 토큰이 화면에 나오지 않습니다.
- 로그인 메뉴:
  - 모집 마감 링크는 기본 숨김이고 고용주에게만 보입니다.
  - CSS `display:block` 검사는 선택자 순서·이웃 관계·마지막 `{` 위치에 의존하지 않습니다(Java 정적 테스트와 Node 모두).

#### 4.8.1 화면 테스트 감지력 확인 (참고, 정식 수치 아님)

운영 HTML은 수정하지 않았습니다. scratchpad의 테스트 사본에서 스크립트 문자열만 메모리에서 바꿔 4가지 변형을 실행했습니다.

| 변형 | 결과 |
| --- | --- |
| 응답 비교를 `JSON.stringify`로 교체(필드 순서 의존) | 1건 실패로 감지 |
| catch의 `uncertain=request;stale=true;` 제거 | 0건 실패. `beforeSend`가 POST 직전에 이미 `uncertain=request`를 설정하므로 사실상 동등한 변형 |
| 성공 후 `stale=true` 제거 | 2건 실패로 감지 |
| 재요청 시 새 키 사용으로 변경 | 4건 실패로 감지 |

## 5. 결함별 재현 입력·기대 결과·실제 결과

운영 결함은 발견하지 못했습니다. 그래서 재현 테스트와 `FIX_REQUEST.md`는 만들지 않았습니다.

### 5.1 결함은 아니지만 정책 확인을 권하는 관찰

| # | 관찰 | 근거 |
| --- | --- | --- |
| O-1 | 본문·키 검증이 역할 검사보다 먼저입니다. 근로자가 잘못된 본문을 보내면 403이 아니라 400을 받습니다. CHANGE-05의 O-5와 같은 구성입니다 | `RecruitmentCloseService.close` 70~73행 |
| O-2 | 이미 CLOSED이지만 일반 마감 연결이 없는 기존 일정에 PENDING 지원이 남아 있어도, 새 요청은 200·미선정 0명이고 PENDING을 그대로 둡니다. 문서의 "추가 변경하지 않는다"와 일치하지만, 기존 데이터에 대기 지원이 남을 수 있습니다 | `AlreadyClosed.legacyClosed` |
| O-3 | 모순 데이터의 응답 코드가 둘로 나뉩니다. 상태 모순은 409 `WORK_STATE_CONFLICT`, 중복·소속 불일치·완료 정보 반쪽 등은 503입니다. 문서 표(409 모순·503 해석 불가)와 일치합니다. 화면 안내 문구의 구분이 필요한지 확인을 권합니다 | `RecruitmentCloseTargetsTest` |
| O-4 | 화면에서 POST 응답을 받은 직후 `/api/auth/me` 확인이 통신 오류로 실패하면, 이미 응답을 받았어도 결과 불명으로 보관합니다. 같은 키 재전송은 최초 응답을 받으므로 안전한 쪽의 동작입니다 | `submit()`의 `await account()` |
| O-5 | 이미 CLOSED 새 요청의 `confirmedCount`는 현재 명단 기준입니다. 같은 응답의 `closureId`·`closedAt`은 최초 마감 이력의 값이라, 이력의 "당시 확정 인원"과 숫자가 다를 수 있습니다. 문서 정의와 일치합니다 | `AlreadyClosed.newKey` |

## 6. 운영 코드 수정 요청

없습니다(`FIX_REQUEST.md` 미작성). 위 O-1~O-5는 결함이 아니라 정책 확인 사항입니다.

## 7. 추가·수정한 파일

모두 신규이고 커밋하지 않았습니다. 운영 파일·기존 테스트는 수정하지 않았습니다.

- `farm-api/src/test/java/com/wonday/farm/work/testsupport/RecruitmentCloseWorld.java`: 공용 가상 세계(mock 저장소·메모리 명단·MutableClock·큰 ID 생성자)
- `farm-api/src/test/java/com/wonday/farm/work/validation/RecruitmentCloseInputTest.java`
- `farm-api/src/test/java/com/wonday/farm/work/dto/RecruitmentCloseJsonTest.java`
- `farm-api/src/test/java/com/wonday/farm/work/service/RecruitmentCloseTargetsTest.java`
- `farm-api/src/test/java/com/wonday/farm/work/service/RecruitmentCloseServiceTest.java`
- `farm-api/src/test/java/com/wonday/farm/work/api/RecruitmentCloseApiTest.java`
- `farm-api/src/test/java/com/wonday/farm/work/entity/RecruitmentCloseEntityTest.java`
- `farm-api/src/test/java/com/wonday/farm/demo/recruitmentclose/DemoRecruitmentCloseFixtureServiceTest.java`
- `farm-api/src/test/java/com/wonday/farm/demo/recruitmentclose/DemoRecruitmentCloseQueryServiceTest.java`
- `farm-api/src/test/java/com/wonday/farm/demo/recruitmentclose/DemoRecruitmentCloseApiTest.java`
- `farm-api/src/test/java/com/wonday/farm/demo/recruitmentclose/RecruitmentCloseDemoPageTest.java`
- `farm-api/docs/verification/2026-11-30-work-05-recruitment-close/recruitment-close-page.test.mjs`
- `farm-api/docs/verification/2026-11-30-work-05-recruitment-close/VERIFICATION_REPORT.md` (이 문서)
- `farm-api/docs/verification/2026-11-30-work-05-recruitment-close/evidence/` (`java-run1`·`java-run2`·`java-regression1` XML, `node-run1.txt`)

기존 미커밋 작업 보존:
- 검증 전 sha256 스냅샷(파일 33개 + `git diff` 해시)과 검증 후 값이 모두 같습니다(`FILES_OK`·`DIFF_OK`).
- 브랜치 `work-close`, HEAD `a4670fe`, 스테이징 0건입니다.

## 8. 검증하지 않은 범위

이번 결과는 단위 테스트 범위입니다. 통합·실제 환경 검증으로 표현하지 않습니다.

- **통합 테스트·실제 DB**: Spring 전체 컨텍스트·Testcontainers·실제 MySQL을 쓰지 않았습니다.
  - JPQL의 실제 결과(현재 회차·소유자 필터·정렬)는 mock으로 흉내 냈을 뿐입니다.
  - V15의 실제 적용, CHECK(`ck_application_recruitment_closure` 등)·FK·UNIQUE 동작, `on duplicate key update`도 확인하지 않았습니다.
  - FlywayMigrationTests는 실행하지 않았습니다.
- **잠금·동시성**: mock 호출 순서와 `@Lock` 선언만 확인했습니다. 실제 행 잠금 획득, 경합 시 대기·직렬화, 교착 방지, 같은 키 동시 요청의 UNIQUE 충돌 처리는 증명하지 않았습니다.
- **롤백**: 저장 예외가 전파되는 것과 이후 저장 단계가 수행되지 않는 것만 확인했습니다.
  - 성공 기록 저장 실패 시 이미 메모리에서 바뀐 지원·일정·이력이 실제로 롤백되는지는 DB 트랜잭션에 달려 있으며 검증하지 않았습니다.
  - `@Transactional`은 어노테이션 선언만 확인했습니다.
- **Security 체인**: 다음은 실제 필터 체인을 통과하지 않았습니다.
  - 익명 401, CSRF 403, `hasRole("EMPLOYER")`, 세션 격리
  - 전용 403 JSON 분기의 런타임 동작, farm-demo 프로필 활성화
  - standalone의 principal 없음 403은 컨트롤러 방어 코드의 결과이며, 실제 체인의 익명 401·CSRF 검증 성공을 뜻하지 않습니다.
  - SecurityConfig는 소스 문자열 위치만 확인했습니다.
- **Jackson 구성**: standalone MockMvc와 Codec 테스트는 기본 JsonMapper를 씁니다. Spring Boot가 구성한 JsonMapper 설정에서의 직렬화·역직렬화는 확인하지 않았습니다.
- **화면**: 가짜 DOM·가짜 서버 결과입니다. 실제 브라우저 렌더링·CSS 적용·실제 fetch·쿠키·실제 서버 응답은 확인하지 않았습니다.
- **데모 준비**: 실제 시연 준비 API를 호출하지 않았습니다. CHANGE-05 생성기 내부 동작은 기존 회귀 테스트(mock)로만 확인했으며, 실제 DB에 세트가 만들어지는지는 확인하지 않았습니다.
- **CI·전체 테스트·커버리지**: 실행하지 않았습니다.
- **사용자 수동 확인**: 사용자가 farm-demo에서 확인한 마감·동일 재요청 200·명단 변경 409·마감 이력 보존은 사용자 기록이며, 이 보고서의 자동 테스트 수치와 별개입니다.
