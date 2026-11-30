# WORK-05 일반 모집 마감 API

## 구현 기준과 범위

CHANGE-05 PR #44가 병합된 main a4670fe에서 work-close 브랜치를 만들었다.

일반 마감은 해당 날짜의 모집·새 선정을 끝내고 현재 회차의 남은 대기 지원을 미선정으로 정리한다.
기존 확정 근무·약정·완료·취소·조기 종료와 보험 변경 버전은 수정하지 않는다.

| 항목 | 기준 |
| --- | --- |
| 실제 마감 상태 | OPEN·PAUSED → CLOSED |
| 시점 | 예정 시작 전·이후 모두 허용 |
| 인원 | 정원 미달·확정자 없음·지원자 없음 모두 허용 |
| 처리 대상 | 현재 회차 PENDING만 NOT_SELECTED + RECRUITMENT_CLOSED |
| 기존 기록 | 과거 회차·기존 미선정·선정·개인별 변경·약정 보존 |
| 명단 변경 | 최신 확인값과 다르면 전체 409, 대기자만 변경돼도 포함 |
| 성공 재요청 | 같은 고용주·키·정규화된 요청이면 최초 200 응답 |
| 성공 키 충돌 | 같은 키·다른 공고/일정/확인값이면 409 |
| 이미 CLOSED의 새 요청 | 최신 명단 확인 후 200, 이번 미선정 0명, 추가 이력 없음 |
| REMOVED의 새 요청 | 409. 과거 성공 키의 동일 재요청은 최초 결과 200 |
| 성공 기록 | WORK-05 범위에서 고용주별 관리, 성공만 저장, 자동 만료 없음 |
| 조건 버전 | 마감 자체로 termsVersion 증가 없음 |
| 마감 이력 | 실제 전환마다 새 행. 재개 후 다시 마감할 경우 이전 이력 보존 |

이번 범위는 일반 마감이다. 모집 재개·일시중단 쓰기 API, user-web, 보험 앱 이동 WORK-06은 구현하지 않는다.
재개 기능이 추가되면 새 마감 요청은 새 확인값과 새 UUID를 사용한다. 과거 성공 키는 현재 모집을 다시 닫지 않는다.

## 1. 사전 명단 확인

GET /api/job-postings/{jobPostingId}/schedules/{workScheduleId}/recruitment-close/preview

고용주 세션과 DB의 현재 역할·소유권을 확인한다. GET은 CSRF가 필요 없고, 성공 요청 잠금·이력을 만들지 않는다.
REPEATABLE_READ 읽기 트랜잭션에서 일정·현재 지원·확정 근무·개인별 변경을 같은 스냅샷으로 조회한다.
CLOSED·REMOVED도 현재 명단을 확인할 수 있다. 마감 가능 여부는 POST에서 판단한다.

예시:

~~~json
{
  "jobPostingId": 10,
  "workScheduleId": 201,
  "workDate": "2026-12-02",
  "recruitmentStatus": "OPEN",
  "targetsVersion": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
  "confirmedCount": 2,
  "pendingCount": 1,
  "items": [
    {
      "applicationId": 501,
      "workerId": 123,
      "applicationRound": 1,
      "applicationStatus": "SELECTED",
      "assignmentId": 701,
      "workStatus": "CONFIRMED"
    }
  ]
}
~~~

items의 위 한 행은 형식 예시이며 실제 응답에는 해당 날짜 현재 회차 전체가 지원 ID 오름차순으로 포함된다.
이름·전화번호·주민번호는 반환하지 않는다.

- confirmedCount는 현재 회차의 실제 assignment 중 CANCELLED를 제외한 수다.
- EARLY_ENDED·COMPLETED도 확정 인원에 포함하고 일반 마감으로 바꾸지 않는다.
- pendingCount는 현재 회차 PENDING 수다. 대기자를 자동 선정하지 않는다.
- targetsVersion은 소문자 16진수 SHA-256 64자리 확인값이며 인증 토큰·termsVersion과 다르다.
- 구성원·회차·지원 상태·확정 근무 상태·관련 일정 조건을 포함한다. 인원수가 같아도 사람이 바뀌면 달라진다.
- 이름·전화번호 및 기존 취소의 사유·설명·sourceVersion 보완은 확인값에 넣지 않는다.
- 상태가 모순된 지원·근무는 정상 상태로 추측하지 않는다.

## 2. 모집 마감 요청

POST /api/job-postings/{jobPostingId}/schedules/{workScheduleId}/recruitment-close

필수 헤더:

~~~http
Content-Type: application/json
X-CSRF-TOKEN: 현재 세션에서 발급받은 토큰
Idempotency-Key: f47ac10b-58cc-4372-a567-0e02b2c3d479
~~~

~~~json
{
  "expectedTargetsVersion": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
}
~~~

위 확인값은 설명용이다. 실제 요청에는 방금 사전 조회한 targetsVersion을 그대로 넣는다.
고용주 ID·마감 시각·미선정 인원·마감 이력 ID는 요청에서 받지 않고 서버가 결정한다.

- ID는 선행 0 없는 양수 정수다.
- 요청 키는 정확히 한 개의 UUID v4 헤더만 허용하고 대소문자는 소문자로 정규화한다.
- 확인값도 64자리 16진수로 검사하고 소문자로 정규화한다.
- 숫자·배열·객체 등 비문자열 확인값은 자동 변환하지 않고 400으로 거절한다.
- 실패 후 내용을 수정해서 새 요청을 만들 때는 새 키를 사용한다.
- 응답을 받지 못해 성공 여부가 불명확하면 먼저 같은 키·본문으로 재전송한다.

최초 성공: 200 OK

~~~json
{
  "jobPostingId": 10,
  "workScheduleId": 201,
  "recruitmentStatus": "CLOSED",
  "closureId": 901,
  "closedAt": "2026-11-30T10:00:00.123456+09:00",
  "confirmedCount": 2,
  "notSelectedCount": 1
}
~~~

- closedAt은 잠금·명단 검사 후 서버가 처리한 시각이다. UTC 마이크로초로 저장하고 +09:00으로 반환한다.
- notSelectedCount는 이 요청으로 PENDING에서 바꾼 사람 수다. 기존 미선정·과거 회차는 포함하지 않는다.
- 실제 마감에서는 이력 ID와 시각을 함께 반환한다.
- 이미 CLOSED의 새 요청은 현재 명단 확인 후 이번 미선정 0명을 반환한다. 지원 상태·이력은 추가 변경하지 않는다.
- 현재 CLOSED에 일반 마감 연결이 없으면 closureId·closedAt은 모두 null이다.
- CHANGE-05 전체 취소로 닫을 때 현재 일반 마감 연결을 해제한다. 이전 일반 마감 이력 행과 지원의 연결은 삭제하지 않는다.

## 3. 요청 재처리

일반 마감 이력과 성공 요청 기록은 다른 데이터다.

- 실제 OPEN·PAUSED → CLOSED 전환은 recruitment_closure 한 건을 만든다.
- 성공한 새로운 요청 키마다 recruitment_close_receipt를 저장한다.
- 이미 CLOSED에서 새 키로 성공하면 성공 기록만 생기고 마감 이력은 추가되지 않는다.
- 같은 성공 키 재전송은 새 성공 기록도 추가하지 않는다.
- 재전송은 요청의 공고·일정·이전 확인값까지 같아야 한다.
- 같은 성공 키에 최신 확인값을 넣어 본문을 바꾸면 IDEMPOTENCY_KEY_CONFLICT다.
- 성공 기록을 찾으면 현재 명단·모집 상태·현재 시각으로 재판정하지 않는다.
- 현재 DB 역할과 소유권 검사는 재전송에도 적용한다.
- 모집 재개·모집 취소 이후에도 과거 성공 응답은 당시 결과다. 현재 상태 조회와 구분한다.

## 4. 잠금과 원자성

새 요청은 다음 순서로 처리한다.

1. 입력 정규화와 현재 고용주 역할 검사.
2. 고용주별 요청 잠금.
3. 소유 공고 → 일정 잠금.
4. 고용주별 성공 키 조회. 동일 요청이면 최초 응답 반환.
5. 새 요청의 모집 상태 검사.
6. 현재 지원 → 확정 근무 → 개인 변경을 ID 순서로 잠금.
7. 명단 확인값 비교. 다르면 변경 없이 409.
8. 실제 전환이면 마감 이력 생성, 현재 대기자 미선정과 이력 연결, 일정 CLOSED 처리.
9. 최초 응답과 성공 키를 같은 트랜잭션으로 저장.

지원·선정과 같은 공고 → 일정 → 지원 순서를 사용한다.
개인 취소·조기 종료·완료와는 같은 확정 근무 → 변경 행 순서를 사용한다.
일반 마감은 보험 스트림 잠금을 요청하거나 보험용 버전을 발행하지 않는다.
DB 실행·교착·롤백을 검증한 결과는 아니며, 위 내용은 구현 구성이다.

## 5. V15와 기존 데이터

V1~V14 파일은 수정하지 않는다.

- recruitment_closure: 실제 마감 전환의 불변 이력.
- recruitment_close_request_lock: 첫 요청부터 같은 고용주의 성공 키를 직렬화.
- recruitment_close_receipt: 고용주·키 UNIQUE, 요청 확인값과 최초 응답 보관.
- work_schedule.recruitment_closure_id: 현재 상태를 만든 일반 마감 연결. 기존 행은 NULL.
- application.recruitment_closure_id: 일반 마감으로 미선정된 지원과 이력 연결. 과거 회차로 넘어가도 유지.
- 미선정 사유 CHECK에 RECRUITMENT_CLOSED를 추가하고 일반 마감 사유와 이력 연결의 묶음을 검사.
- 기존 CLOSED의 시각·처리자·원인을 추측해 이력을 만들지 않는다.
- 기존 WORK_CANCELLED·NULL 사유와 회원·약정·개인별 변경은 유지한다.
- V15는 이번 작업에서 실제 DB에 적용하지 않았다.

## 6. 오류

~~~json
{
  "code": "TARGETS_CHANGED",
  "message": "지원자 명단이 변경되었습니다. 최신 명단을 확인한 뒤 다시 마감해 주세요."
}
~~~

| HTTP | 코드 | 조건 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | ID·UUID v4·중복 헤더·명단 확인값·JSON 입력 오류 |
| 401 | 기존 인증 응답 | 익명 요청 |
| 403 | EMPLOYER_ROLE_REQUIRED | 고용주 역할 아님 |
| 403 | 기존 CSRF 응답 | CSRF 검증 실패 |
| 404 | JOB_POSTING_NOT_FOUND | POST의 본인 공고 없음 |
| 404 | WORK_SCHEDULE_NOT_FOUND | 소유 일정 없음. 사전 조회의 소유 공고 불일치 포함 |
| 409 | TARGETS_CHANGED | 현재 명단 또는 관련 일정 조건 변경 |
| 409 | IDEMPOTENCY_KEY_CONFLICT | 성공 키에 다른 요청 |
| 409 | RECRUITMENT_CANCELLED | REMOVED에 새 요청 |
| 409 | RECRUITMENT_CLOSE_NOT_ALLOWED | 그 밖의 마감 불가 상태 |
| 409 | WORK_STATE_CONFLICT | 지원·근무 상태 모순 또는 DB 무결성 충돌 |
| 415 | INVALID_REQUEST | JSON 이외 본문 형식 |
| 500 | INTERNAL_SERVER_ERROR | 예상하지 못한 오류·손상된 성공 기록 |
| 503 | SERVICE_UNAVAILABLE | DB·트랜잭션 일시 장애 또는 해석 불가 데이터 |

성공과 API 전용 오류는 Cache-Control: no-store다. 입력 원문·DB 예외를 응답하지 않는다.

## 7. 확인 데이터와 검증 범위

앞서 만든 farm-demo 전체 취소 시연 세트도 일반 마감 API 확인에 사용할 수 있다.
POST /demo/api/work-cancel-all/fixtures로 새 세트를 준비하거나 기존 /demo/work-cancel-all 화면의 준비 버튼을 사용한다.
준비 자체가 일반 마감이나 전체 취소를 실행하지는 않는다.

- NORMAL: 확정 2명·기존 취소 1명·대기 1명 → 일반 마감은 확정 유지, 미선정 1명.
- TARGET_CHANGED: 사전 조회 후 기존 시연 대기자 추가/선정 보조 요청으로 명단을 바꾸면 이전 확인값으로 409.
- EMPTY: 200, 확정·미선정 0명, 실제 전환이므로 마감 이력 생성.
- ALL_CANCELLED: 200, 확정·미선정 0명, 기존 취소 이력 유지.
- STARTED: 근무 시작 후에도 200, 해당 확정 근무 유지.

시연 데이터는 기존과 같이 개발자의 명시적 준비 요청 때만 DB에 추가된다. 이번 구현에서는 준비 API를 호출하지 않았다.
일반 마감 전용 화면 /demo/recruitment-close의 버튼 순서는 아래 8절을 참고한다.

사용자 요청대로 테스트·서버·실제 DB·마이그레이션·커밋·푸시는 실행하지 않는다.
ApplicationEntityTest 허용 메서드와 FlywayMigrationTests의 버전·개수 기대값만 새 계약에 맞춰 갱신한다.
검증은 Java 컴파일과 정적 변경 확인에 한정하며, 단위·통합 테스트·실제 Security·동시성 검증으로 표현하지 않는다.


## 8. 일반 마감 전용 farm-demo

- 화면: /demo/recruitment-close
- 로그인 화면의 「일반 모집 마감 · 재요청 · 마감 이력 확인」 링크로 이동한다.
- 준비: POST /demo/api/recruitment-close/fixtures
- 대기자 추가: POST /demo/api/recruitment-close/fixtures/{jobPostingId}/schedules/{workScheduleId}/pending
- 새 선정: POST /demo/api/recruitment-close/fixtures/{jobPostingId}/schedules/{workScheduleId}/selection
- 저장 이력: GET /demo/api/recruitment-close/postings/{jobPostingId}/schedules/{workScheduleId}/history

모두 farm-demo 전용이다. 페이지는 로그인 전에도 열 수 있지만 데이터 API는 고용주 세션·현재 DB 역할·소유권을 확인한다.
POST는 기존 CSRF를 사용한다. 서버 전용 토큰이나 새 암호화 키는 필요 없다.
기존 세트 생성기를 재사용하므로 가상 공고의 제목은 CHANGE-05 표식을 유지한다.
데모 준비에는 기존 취소 상태를 만드는 가상 변경 기록이 포함되지만, 일반 마감 요청 자체는 보험 변경 기록을 생성하지 않는다.

### 8.1 준비와 기본 마감

1. IntelliJ의 기존 서버를 중지하고 변경된 코드로 farm-demo 프로필을 다시 실행한다. 기존 .env를 사용한다.
2. /demo/login에서 demo-employer 등 고용주로 로그인한다. 기존 demo-worker도 있어야 한다.
3. 「일반 모집 마감 · 재요청 · 마감 이력 확인」을 누른다.
4. 「새 모집 마감 시연 세트 준비」를 한 번 누른다. HTTP 201과 다섯 사례를 확인한다.
5. 첫 번째 「기본 마감 · 확정 2명 유지·대기 1명 미선정」 행의 「이 날짜 확인」을 누른다.
6. 2번 영역에서 확정 2명·대기 1명을 확인한다. 명단에는 이미 취소된 근무도 별도로 표시된다.
7. 5번 영역에서는 저장 이력 0건을 확인한다.
8. 「모집 마감 요청」을 누른다.
9. 4번 영역의 HTTP 200, 확정 2명 유지, 이번 미선정 1명, 마감 이력 ID와 closedAt을 확인한다.
10. 5번 영역에서 자동 재조회된 이력 1건을 확인한다.
11. 아래 지원 연결 표에서 대기자만 「미선정·모집 마감」으로 바뀌고 같은 마감 ID가 연결됐는지 확인한다.
12. 기존 선정자·기존 취소자의 확정 근무 ID와 상태는 유지돼야 한다.

### 8.2 동일 요청과 마감 이력 보존

1. 기본 마감 직후 「동일 요청 다시 보내기 · 200」을 누른다.
2. HTTP 200과 「최초 결과와 동일」 안내를 확인한다. 이번 미선정 인원도 최초 결과인 1명이다.
3. 5번 영역의 저장 이력은 계속 1건이며 이력 ID·최초 마감 시각·당시 인원이 그대로인지 확인한다.
4. 「저장된 마감 이력 다시 조회」를 눌러도 동일해야 한다. 실제 DB 조회이며 화면 응답을 단순 복사한 표가 아니다.
5. 「최신 명단 다시 확인」을 누르면 대기 0명으로 표시된다.
6. 다시 「동일 요청 다시 보내기 · 200」을 누르면 최초 키·이전 확인값을 보내 최초 미선정 1명 응답을 반환한다.
7. 최신 명단을 확인한 상태에서 「모집 마감 요청」을 누르면 새 키가 생성된다.
8. 이미 CLOSED이므로 HTTP 200·이번 미선정 0명이다. 마감 이력 ID·시각·건수는 유지한다.
9. 다른 날짜를 확인했다가 같은 날짜를 다시 선택해도 저장된 이력은 남아 있다. 다만 페이지의 최초 응답 비교 기준과 키는 선택 변경 시 비운다.

이 화면은 이미 구현된 일반 마감과 재요청의 이력 보존을 확인한다.
모집 재개 후 두 번째 마감 이력을 만드는 시나리오는 재개 API가 아직 없으므로 실행하지 않는다.

### 8.3 명단 변경 409

1. 「명단 변경 409」 행의 「이 날짜 확인」을 누른다.
2. 「시연 대기자 1명 추가」를 누른다. 화면은 이전 명단 확인값을 유지한다.
3. 최신 조회를 누르지 말고 「모집 마감 요청」을 누른다.
4. HTTP 409 TARGETS_CHANGED를 확인한다. 이 요청은 마감·미선정·이력을 저장하지 않는다.
5. 「저장된 마감 이력 다시 조회」로 이력 0건과 대기 상태 유지를 확인할 수 있다.
6. 「최신 명단 다시 확인」을 누른 뒤 「모집 마감 요청」을 누른다. 새 키·최신 확인값으로 200이 된다.
7. 새 확정자의 변경을 보려면 새 세트를 준비하고, 이 사례에서 대기자 추가 대신 「시연 근로자 새로 선정」을 누른다.

### 8.4 빈 명단·기존 취소·시작 이후

- 지원·확정 없음: 200, 확정·미선정 0명. 실제 OPEN → CLOSED이므로 마감 이력은 1건 생성한다.
- 전원 이미 취소: 200, 확정·미선정 0명. 기존 취소는 다시 처리하지 않는다.
- 시작 이후 마감: 200. 과거 시작 근무가 있어도 해당 확정 근무는 유지한다.

### 8.5 응답·계정·화면 상태

- CSRF·UUID v4 키·명단 확인값은 자동 처리한다.
- 성공 재요청은 첫 성공의 키·본문을 그대로 사용한다.
- 결과 불명 요청은 별도 보관하고 자동 POST 재시도 없이 동일 요청 재전송만 제공한다.
- 보조 이력 GET 실패는 이미 확인한 마감 POST를 실패나 결과 불명으로 바꾸지 않는다.
- 성공 응답과 마지막 정상 이력 표는 유지하고 이력 조회 실패를 별도로 안내한다.
- 409 뒤에는 최신 명단을 확인해야 새 마감 요청을 보낼 수 있다.
- 계정 변경·페이지 종료 시 명단·응답·키·비교 기준을 비우며 웹 저장소에 보관하지 않는다.
- 화면과 데이터 접근은 user-web에 추가하지 않았다.

## 9. 처리 파일 흐름

정식 요청:

SecurityConfig → RecruitmentCloseApi → RecruitmentCloseInput → RecruitmentCloseService

- RecruitmentCloseTargetsRepository와 RecruitmentCloseTargets: 현재 명단을 읽거나 잠그고 확인값·집계를 계산한다.
- JobApplication: 대기 지원에 RECRUITMENT_CLOSED와 마감 이력 ID를 기록한다.
- WorkSchedule: 상태를 CLOSED로 바꾸고 현재 일반 마감 ID를 연결한다. 조건 버전·확정 약정은 바꾸지 않는다.
- RecruitmentClosure와 RecruitmentClosureRepository: 실제 전환의 불변 이력을 저장한다.
- RecruitmentCloseReceiptRepository와 RecruitmentCloseCodec: 성공 키와 최초 응답을 보관·재사용한다.
- RecruitmentCloseErrorHandler: 전용 JSON 오류와 상태 코드를 반환한다.

데모 보조:

DemoRecruitmentCloseApi → DemoRecruitmentCloseFixtureService → 기존 DemoWorkCancellationAllFixtureService

저장 이력 조회:

DemoRecruitmentCloseApi → DemoRecruitmentCloseQueryService → DemoRecruitmentCloseRepository 및 현재 지원·근무 조회

이력 표는 실제 recruitment_closure 행과 현재 지원의 연결을 다시 읽는다.
동일 요청의 최초 JSON 응답은 recruitment_close_receipt에 따로 남아 있으므로, 성공 요청 횟수와 실제 마감 횟수를 구분한다.

이번 화면 추가의 검증은 Java 컴파일·JavaScript 문법·정적 변경 확인에 한정한다.
사용자 요청대로 테스트·서버·실제 DB·시연 준비 요청·커밋·푸시는 실행하지 않았다.
