# CHANGE-05 날짜 전체 작업 취소

## 기준과 범위

CHANGE-04 PR #43이 병합된 main dceb1b5에서 work-cancel-all로 작업했다.
모집 중·일시중단·마감 날짜를 대상으로 현재 회차의 근무를 취소하고 대기 지원을 종료한다.
일반 모집 마감 WORK-05, 모집 재개, 근로자 본인 취소, 실제 서비스 화면은 별도 범위다.

- 현재 회차의 실제 확정 근무만 취소·집계한다. 과거 회차는 보존한다.
- 기존 CANCELLED는 사유·시각·버전을 유지한다.
- 정상 확정 근무는 모두 개인별 약정 시작 전이어야 한다.
- 시작·조기 종료·완료된 대상이 있으면 전체 409이며 일부만 처리하지 않는다.
- 지원 대기자만 바뀌어도 확인값이 달라져 전체 409다.
- 현재 지원 대기자만 NOT_SELECTED와 WORK_CANCELLED로 변경한다.
- 모집 상태는 CLOSED가 된다. JOB-07의 REMOVED와 구분한다.
- 확정 근무가 없거나 전원 취소 상태여도 200이며 새 취소는 0명이다.
- 개인별 신규 취소와 보험용 불변 버전은 실제 새로 취소한 근무에만 생성한다.

## 요청 흐름

SecurityConfig → WorkCancellationAllApi → WorkCancellationAllInput →
WorkCancellationAllService → WorkCancellationTargetsRepository와 기존 JPA 저장소 →
모집·지원 상태·개인 변경·보험 버전·성공 응답 저장.

WorkCancellationAllTargets는 현재 회차의 정렬된 명단과 상태를 같은 방식으로 계산한다.
사전 확인은 읽기 전용 REPEATABLE_READ 트랜잭션이다.
취소는 READ_COMMITTED 트랜잭션에서 최신 행을 잠가 검증한다.

## 1. 사전 확인

GET /api/job-postings/{jobPostingId}/schedules/{workScheduleId}/work-cancellations/preview

고용주 세션과 DB의 현재 역할·소유권을 검사한다. GET에 CSRF는 요구하지 않는다.
입력 ID는 선행 0 없는 양수 정수다. 다른 고용주의 공고·일정은 404다.
조회는 요청 잠금·보험 스트림·성공 기록을 생성하지 않는다.

200 예시의 확인값은 설명용이다. 실제 요청에는 실제 조회 응답의 값을 그대로 사용한다.

~~~json
{
  "jobPostingId": 101,
  "workScheduleId": 201,
  "workDate": "2026-12-01",
  "recruitmentStatus": "OPEN",
  "targetsVersion": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "confirmedCount": 2,
  "alreadyCancelledCount": 1,
  "pendingCount": 1,
  "items": [
    {"applicationId": 8001, "workerId": 11, "applicationRound": 2, "applicationStatus": "SELECTED", "assignmentId": 7001, "workStatus": "CONFIRMED"},
    {"applicationId": 8002, "workerId": 12, "applicationRound": 1, "applicationStatus": "SELECTED", "assignmentId": 7002, "workStatus": "CONFIRMED"},
    {"applicationId": 8003, "workerId": 13, "applicationRound": 1, "applicationStatus": "SELECTED", "assignmentId": 7003, "workStatus": "CANCELLED"},
    {"applicationId": 8004, "workerId": 14, "applicationRound": 1, "applicationStatus": "PENDING", "assignmentId": null, "workStatus": "PENDING"}
  ]
}
~~~

- items는 현재 회차의 지원을 ID 오름차순으로 제공하며 대기자·기존 미선정자도 포함한다.
- confirmedCount는 현재 정상 확정 근무, alreadyCancelledCount는 현재 취소된 근무, pendingCount는 현재 대기 지원 수다.
- 완료·조기 종료는 items에 해당 상태로 나타나며 신규 전체 취소를 허용하지 않는다.
- REMOVED도 조회 사실은 제공할 수 있지만 새 취소 요청은 409다.
- 지원 표시만 SELECTED이고 실제 근무가 없거나 상태 연결이 모순되면 임의 보정하지 않고 오류를 반환한다.

### 명단 확인값

targetsVersion은 서버가 계산한 64자리 SHA-256 지문이다. 인증 토큰이나 일정 termsVersion이 아니다.
고용주·공고·일정·조건 버전·날짜·모집 상태와 현재 회차 지원 ID·근로자·회차·상태,
실제 근무 ID·종료 상태·약정 시작 시각 등의 정보를 정해진 순서로 포함한다.
사유 설명만 보완된 기존 취소는 대상 명단 변경이 아니므로 설명·sourceVersion은 넣지 않는다.
같은 명단은 같은 값을 반환하며, 조회 시간 자체로 매번 바뀌거나 자동 만료되지 않는다.
실제 시작 시각 도달 여부는 실행에서 별도로 검사한다.

## 2. 전체 취소

POST /api/job-postings/{jobPostingId}/schedules/{workScheduleId}/work-cancellations

농업 세션·고용주 권한·유효한 농업 CSRF가 필요하다.
Idempotency-Key는 정확히 한 개의 UUID v4 헤더로 보낸다.
중복 헤더·쉼표 연결·누락·잘못된 UUID 버전은 400이다. UUID 대소문자는 동일하게 취급한다.

~~~http
Content-Type: application/json
Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000
X-CSRF-TOKEN: 실제 발급받은 토큰
~~~

~~~json
{
  "expectedTargetsVersion": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
  "reasonCode": "WEATHER",
  "weatherReasonCode": "RAIN",
  "reasonDetail": "강수로 해당 날짜 작업을 전체 취소합니다."
}
~~~

- expectedTargetsVersion은 실제 preview 결과의 64자리 지문 문자열이다.
- 본문은 문자열 필드만 받으며 숫자·불리언·배열을 문자열로 바꾸지 않는다.
- WEATHER이면 RAIN/WIND/HEAT/OTHER가 필수다. 다른 사유이면 기상 세부 사유는 생략/null이다.
- 설명은 앞뒤 유니코드 공백 제거 후 최대 500 코드 포인트다. 생략·빈 값은 null이다.
- 고용주·대상 ID 목록·취소 시각을 본문에서 받지 않는다.

### 200 응답

~~~json
{
  "jobPostingId": 101,
  "workScheduleId": 201,
  "recruitmentStatus": "CLOSED",
  "newlyCancelledCount": 2,
  "alreadyCancelledCount": 1,
  "notSelectedCount": 1,
  "items": [
    {
      "assignmentId": 7001, "changeId": 9001, "changeType": "CANCELLED", "sourceVersion": "1",
      "effectiveAt": "2026-12-01T07:00:00.123456+09:00",
      "recordedAt": "2026-12-01T07:00:00.123456+09:00",
      "updatedAt": "2026-12-01T07:00:00.123456+09:00"
    },
    {
      "assignmentId": 7002, "changeId": 9002, "changeType": "CANCELLED", "sourceVersion": "1",
      "effectiveAt": "2026-12-01T07:00:00.123456+09:00",
      "recordedAt": "2026-12-01T07:00:00.123456+09:00",
      "updatedAt": "2026-12-01T07:00:00.123456+09:00"
    }
  ]
}
~~~

- 최초·재요청 모두 200이다.
- items는 이번에 새로 취소한 근무만 ID 오름차순으로 반환한다.
- 이미 취소됐거나 확정 근무가 없으면 newlyCancelledCount 0과 빈 items를 반환한다.
- notSelectedCount는 이번에 PENDING에서 바뀐 지원 수다. 기존 미선정은 포함하지 않는다.
- 세 사건 시각은 동일한 서버 시점을 기존 UTC·마이크로초로 저장하고 약정 시간대 오프셋으로 응답한다.
- 신규 GMT+9 근무는 +09:00으로 제공한다. 과거 시간대를 현재 공고로 바꿔 채우지 않는다.

## 3. 재요청과 저장 순서

고용주별 요청 키로 성공 결과만 자동 만료 없이 보관한다.
같은 키·같은 내용은 최초 응답, 같은 키·다른 공고/일정/확인값/정규화 사유는 409다.
다른 고용주의 같은 UUID는 별개다. 실패 기록은 보관하지 않는다.
실패를 확인하고 명단·내용을 수정하면 새 키를 사용한다. 성공 여부가 불확실하면 같은 키·본문으로 재시도한다.

1. 요청 형식과 현재 고용주 역할을 확인한다.
2. 고용주 요청 잠금 → 본인 공고 → 해당 일정을 잠근다.
3. 성공 기록이 있으면 요청 지문을 검사하고 최초 응답을 반환한다.
   최신 명단·REMOVED 상태·시작 시각·보완된 사유로 응답을 재구성하지 않는다.
   권한·소유권 검사는 유지하며 Clock도 다시 읽지 않는다.
4. 새 요청은 모집 상태를 확인하고 현재 지원을 ID 순서로 잠근다.
5. 근무 엔티티를 먼저 읽어 캐시하지 않고 ID 참조만 조회해 근로자 스트림을 오름차순으로 모두 확보한다.
6. 근무·변경 원본을 ID 순서로 잠근 뒤 최신 명단 지문을 비교한다.
7. 불일치·조기 종료·완료가 있으면 전체 409다.
8. 모든 잠금 확보 후 서버 시각을 한 번 읽는다. 마이크로초로 자르기 전에 개인별 약정 시작과 비교한다.
9. 시작한 정상 확정 근무가 한 건이라도 있으면 전체 409다.
10. 신규 취소·불변 버전·발행 순번, 현재 대기자의 미선정 사유, CLOSED 상태와 성공 응답을 함께 저장한다.

성공 응답은 LONGTEXT로 보관해 많은 개별 결과를 TEXT 길이 때문에 잘라내지 않는다.
같은 성공 키에 최신 targetsVersion을 넣으면 최초 본문과 다르므로 409다.
과거 회차·기존 취소·원래 약정·조건 이력은 수정하지 않는다.

## 4. DB와 기존 조회 응답

신규 V14__add_work_cancellation_receipts.sql:
- application.not_selected_reason_code: nullable. 기존 사유는 추측하지 않고 NULL 보존.
- WORK_CANCELLED는 NOT_SELECTED일 때만 허용하는 CHECK.
- work_cancellation_request_lock: 고용주별 동시 첫 요청 직렬화.
- work_cancellation_receipt: 고용주+키 UNIQUE, 최초 성공 응답·요청 지문·UTC 시각.

기존 V1~V13은 수정하지 않았고 실제 DB에 V14를 적용하지 않았다.
APP-04와 WORK-01 목록·상세 응답에 nullable notSelectedReasonCode를 추가했다.
작업 전체 취소로 미선정된 경우 WORK_CANCELLED, 과거 사유를 모르는 경우 null이다.
기존 응답 생성자 호출을 유지하는 호환 생성자를 추가했다.
근로자의 미선정 필터와 고용주의 현재 회차·마스킹·연락처 권한 기준은 유지한다.

## 5. 오류

| HTTP | 코드 | 의미 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | ID·UUID v4·명단 확인값·사유·설명 형식 오류 |
| 401 | 기존 인증 처리 | 로그인 필요 |
| 403 | EMPLOYER_ROLE_REQUIRED / 기존 CSRF | 고용주 권한 또는 쓰기 CSRF 부족 |
| 404 | JOB_POSTING_NOT_FOUND / WORK_SCHEDULE_NOT_FOUND | 본인 공고·해당 일정 없음 |
| 409 | WORK_CANCELLATION_TARGETS_CHANGED | 확정자·대기자 등 명단/일정 조건 변경 |
| 409 | IDEMPOTENCY_KEY_CONFLICT | 성공한 키에 다른 요청 사용 |
| 409 | RECRUITMENT_CANCELLED / SCHEDULE_NOT_CANCELLABLE | 새 취소 불가 모집 상태 |
| 409 | WORK_ALREADY_STARTED | 시작 시각 경과한 정상 확정 근무 포함 |
| 409 | WORK_ALREADY_FINISHED | 조기 종료·완료된 근무 포함 |
| 409 | WORK_STATE_CONFLICT | 지원·근무 상태 모순 또는 저장 무결성 충돌 |
| 409 | WORK_CHANGE_SEQUENCE_EXHAUSTED | 발행 순번 범위 소진 |
| 415 | INVALID_REQUEST | JSON 본문 형식 필요 |
| 500 | INTERNAL_SERVER_ERROR | 예기치 못한 내부 오류·손상된 성공 기록 |
| 503 | SERVICE_UNAVAILABLE | DB 장애 또는 해석할 수 없는 약정 정보 |

성공과 전용 업무 오류는 Cache-Control: no-store를 사용한다.
401·CSRF 오류는 기존 Security 처리를 유지한다. 입력 원문·타인 소유 정보·DB 예외를 응답하지 않는다.

## 6. 검증 범위

사용자 요청에 따라 테스트·서버·DB·마이그레이션은 실행하지 않는다.
기존 ApplicationEntityTest의 허용 변경 메서드와 FlywayMigrationTests의 V14 목록·실행 개수만 현재 계약에 맞춰 갱신한다.
compileJava compileTestJava --offline --no-daemon --console=plain을 실행해 BUILD SUCCESSFUL을 확인했다. JUnit·통합 테스트 실행과는 별개다.
실제 MySQL 잠금 순서·동시 요청·롤백·스냅샷·제약, 전체 Security·세션·CSRF와 실제 HTTP는 후속 검증 대상이다.
이 구현만으로 일반 모집 마감 WORK-05·보험 앱 이동 WORK-06이 완료된 것은 아니다.


## 7. farm-demo 시연 화면

- 주소: /demo/work-cancel-all
- farm-demo 프로필에서만 화면·시연 데이터 API를 제공한다. user-web은 변경하지 않는다.
- 고용주 로그인 세션과 기존 CSRF를 사용한다. 서버 전용 Bearer 토큰·추가 키 설정은 필요 없다.
- 기존 demo-worker가 있어야 한다. 추가 가상 근로자는 고용주별로 준비하며 기존 회원의 비밀번호·개인정보는 변경하지 않는다.
- 준비할 때마다 별도 가상 공고와 다섯 일정을 추가한다. 이전 취소 이력·약정·성공 요청 기록을 초기화하지 않는다.
- V14는 소스에 추가된 상태다. 개발자가 서버를 재실행하면 기존 Flyway 설정에 따라 적용된다. 이번 구현 과정에서는 서버·DB·실제 준비 API를 실행하지 않았다.

### 7.1 실행과 시연 세트 준비

1. 기존 farm-demo 서버를 중지하고 변경된 코드로 다시 실행한다. 기존 .env 설정을 사용한다.
2. /demo/login에서 고용주로 로그인한다.
3. 「날짜 전체 작업 취소 · 재요청 · 명단 충돌 확인」 링크를 누른다. 직접 /demo/work-cancel-all로 열어도 된다.
4. 「새 전체 취소 시연 세트 준비」를 한 번 누른다.
5. HTTP 201과 다섯 시연 사례가 표시되는지 확인한다. 준비는 전체 취소를 실행하지 않는다.

| 사례 | 준비된 상태 | 확인할 결과 |
| --- | --- | --- |
| 기본 전체 취소 | 정상 확정 2명·기존 취소 1명·지원 대기 1명 | 새 취소 2명·기존 취소 1명·미선정 1명, CLOSED |
| 명단 변경 409 | 정상 확정 1명·지원 대기 1명 | 대기자 추가 또는 새 선정 후 이전 확인값으로 409 |
| 확정자 없음 | 지원·확정 근무 없음 | 200, 새 취소 0명 |
| 전원 이미 취소 | 기존 취소 2명 | 200, 새 취소 0명·기존 취소 2명 |
| 시작 시각 경과 | 전날 약정의 정상 확정 근무 1명 | 409 WORK_ALREADY_STARTED |

### 7.2 전체 취소와 동일 요청 200

1. 첫 번째 「기본 전체 취소」 행의 「이 날짜 확인」을 누른다.
2. 2번 영역의 정상 확정 2명·기존 취소 1명·지원 대기 1명을 확인한다.
3. 취소 사유를 고른다. 기본값은 기상·강수이고 상세 설명은 선택이다.
4. 「날짜 전체 취소 요청」을 누른다. CSRF·UUID v4 요청 키·expectedTargetsVersion은 자동 처리한다.
5. 4번 영역에서 HTTP 200, 새 취소 2명·기존 취소 1명·미선정 1명을 확인한다. 응답의 recruitmentStatus는 CLOSED다.
6. 「동일 요청 다시 보내기 · 200」을 누른다. 최초 결과와 동일하다는 안내를 확인한다. 새 취소 인원도 최초 결과인 2명으로 유지된다.
7. 「최신 명단 다시 확인」을 누르면 현재 명단은 정상 확정 0명·기존 취소 3명·대기 0명이다. 이는 최초 성공 응답과 다른 조회 시점이다.
8. 다시 「동일 요청 다시 보내기 · 200」을 눌러도 최초 성공 키·본문을 그대로 보내므로 첫 응답을 반환한다. 새 조회 확인값으로 본문을 바꿔 재전송하지 않는다.

### 7.3 지원 대기자만 바뀐 경우의 409

1. 「명단 변경 409」 행의 「이 날짜 확인」을 누른다.
2. 「시연 대기자 1명 추가」를 누른다.
3. 명단 변경 안내와 이전 확인값 유지 안내를 확인한다. 이 단계에서 최신 명단을 조회하지 않는다.
4. 「날짜 전체 취소 요청」을 누른다.
5. HTTP 409 TARGETS_CHANGED를 확인한다. 취소·미선정·모집 상태 변경은 저장되지 않는다.
6. 「최신 명단 다시 확인」을 눌러 대기자가 증가한 명단을 확인한다.
7. 「날짜 전체 취소 요청」을 다시 누른다. 새 요청 키가 자동 생성되며 HTTP 200으로 처리된다.

### 7.4 새 확정자가 생긴 경우의 409

1. 「새 전체 취소 시연 세트 준비」로 별도 사례를 준비한다.
2. 새 표의 「명단 변경 409」 행에서 「이 날짜 확인」을 누른다.
3. 「시연 근로자 새로 선정」을 누른다. 실제 선정 서비스를 이용해 가상 지원자 한 명을 선정한다.
4. 「최신 명단 다시 확인」을 누르기 전에 「날짜 전체 취소 요청」을 누른다.
5. HTTP 409 TARGETS_CHANGED를 확인한다.
6. 최신 명단을 다시 확인한 뒤 새 요청으로 취소하면 두 정상 확정 근무가 함께 취소된다.

### 7.5 결과 불명과 화면 정보 수명

- 통신 오류·해석 불가 응답 등으로 처리 결과를 확정하지 못하면 새 요청을 막고 「응답 불명 요청 그대로 재전송」을 제공한다.
- 이 버튼은 기존 키·본문을 그대로 재전송한다. 자동 POST 재시도는 하지 않는다.
- 요청 전 CSRF 조회가 실패한 경우에는 취소 POST를 보내지 않는다.
- 계정 전환·페이지 종료 시 화면의 시연 명단·결과·요청 키를 비운다. 키를 브라우저 저장소에 기록하지 않는다.
- 서버의 성공 기록은 별도로 DB에 남는다. 화면에서 동일 재요청을 확인하려면 페이지를 떠나기 전에 진행한다.
- 보조 조회 오류가 이미 받은 전체 취소 성공 응답을 지우지 않는다.

## 8. 처리 파일

정식 요청은 SecurityConfig → WorkCancellationAllApi → WorkCancellationAllInput → WorkCancellationAllService 순서로 처리한다.

- WorkCancellationAllTargets와 WorkCancellationTargetsRepository: 현재 회차 명단과 확정·취소 상태를 읽어 명단 확인값을 구성·비교한다.
- WorkSchedule·JobApplication·WorkChange: 날짜 마감, 지원 대기자의 미선정 사유, 새 개인별 취소를 저장한다.
- WorkChangeVersion·ChangeStream: 보험 조회에 필요한 개인별 변경 버전과 발행 순번을 함께 보존한다.
- WorkCancellationReceiptRepository·WorkCancellationAllCodec: 성공 요청의 키·내용 확인값·최초 응답을 저장하고 같은 요청에 돌려준다.
- WorkCancellationAllErrorHandler: 업무 오류를 상태 코드·JSON으로 변환한다.

시연 준비는 DemoWorkCancellationAllApi → DemoWorkCancellationAllFixtureService → DemoWorkCancellationAllRepository와 기존 JPA 저장소를 거친다.
명단 변경 보조 API는 해당 고용주의 전용 시연 표식과 날짜를 검증한다. 새 선정에는 기존 WorkSelectionService를 사용한다.
farm-work-cancel-all.html은 전체 취소·사전 조회에는 정식 API를 호출하고 준비·명단 변경만 데모 API를 호출한다.

이번 화면 추가의 확인 범위는 Java 컴파일·JavaScript 문법·변경 파일 정적 확인이다. 단위·통합 테스트, 서버 실행 및 실제 브라우저 시연은 실행하지 않았다.
