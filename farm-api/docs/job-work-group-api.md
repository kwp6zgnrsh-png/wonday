# 작업군 저장·수정과 확정 약정

## 적용 범위

- 작업 폴더: `C:\Users\HCB\Desktop\wonday`, 브랜치: `job-work-group`.
- 신규 공고 등록, 고용주 본인 공고 목록, 근로자 공고 목록·상세에 `workGroupId`를 추가한다.
- 작목·작업 코드로 추론하지 않고 아래 여섯 문자열만 받는다. 공백 제거·대소문자 보정도 하지 않는다.
- 공통 일급·장소 변경이나 확정자의 변경 동의 API는 이번 범위에 포함하지 않는다.
- 날짜·시간 수정 API와 작업군 수정 API를 구분한다. 작업군은 아래 전용 PUT으로만 바꾼다.

| 값 | 의미 |
| --- | --- |
| OPEN_FIELD_HARVEST | 노지 수확 |
| OPEN_FIELD_TRANSPLANTING | 노지 정식 |
| OPEN_FIELD_PESTICIDE_SPRAYING | 노지 농약 살포 |
| FACILITY_HARVEST | 시설 수확 |
| FACILITY_TRANSPLANTING | 시설 정식 |
| FACILITY_PESTICIDE_SPRAYING | 시설 농약 살포 |

## 등록과 조회

기존 `POST /api/job-postings` 요청에 `"workGroupId": "OPEN_FIELD_HARVEST"`를 추가한다.
누락·null·빈 문자열·여백·허용값 외 입력은 400이다. 숫자·배열 등 문자열 외 JSON 값도 거절한다.
`cropCode`, `workTypeCode`와 기존 필드는 유지한다.

다음 조회 응답의 공고 객체에 `workGroupId`가 추가된다. 기존 공고는 null일 수 있다.

- `GET /api/job-postings/mine`
- `GET /api/job-postings`
- `GET /api/job-postings/{jobPostingId}`

## 작업군 전용 수정

`PUT /api/job-postings/{jobPostingId}/work-group`

고용주 본인 세션과 기존 CSRF 헤더를 사용한다. 다른 고용주의 공고는 404, 근로자는 403, 익명은 기존 보안 규칙의 401이다.
조회한 **공고 전체 일정**의 ID·버전을 보낸다. 모집 취소(REMOVED)된 일정도 확인 목록에는 포함한다.

```json
{
  "workGroupId": "FACILITY_HARVEST",
  "expectedSchedules": [
    { "workScheduleId": 101, "termsVersion": 2 },
    { "workScheduleId": 102, "termsVersion": 1 }
  ]
}
```

실제 변경 성공은 200이다.

```json
{
  "jobPostingId": 10,
  "workGroupId": "FACILITY_HARVEST",
  "changed": true,
  "schedules": [
    { "workScheduleId": 101, "termsVersion": 3, "changed": true },
    { "workScheduleId": 102, "termsVersion": 2, "changed": true }
  ]
}
```

- 일정 목록 누락·추가·버전 불일치는 전체 409 `SCHEDULE_VERSION_CONFLICT`다. 중복 ID·잘못된 양수·빈 목록은 400이다.
- 최신 버전에서 같은 작업군을 다시 보내면 200, `changed=false`다. 버전과 이력을 추가하지 않는다.
- 실제 변경 시 취소되지 않은 확정 약정이 한 건이라도 남아 있으면 409 `JOB_POSTING_ALREADY_CONFIRMED`다. 기존 점유 집계와 동일하게 CANCELLED만 제외한다. 조기 종료·완료 기록도 이 집계에 포함된다.
- OPEN·PAUSED·CLOSED인 날짜를 대상으로 한다. 과거 조건 변경을 막기 위해 이 중 하나라도 이미 시작했다면 전체 409 `WORK_ALREADY_STARTED`다.
- REMOVED 날짜는 과거 기준 이력을 보존하고 버전은 증가시키지 않는다. 수정 대상 날짜가 하나도 없으면 409 `WORK_GROUP_NOT_EDITABLE`다.
- 시간대가 없거나 잘못됐으면 409 `TIME_ZONE_UNAVAILABLE`, 버전 상한이면 409 `SCHEDULE_VERSION_EXHAUSTED`다.
- 모집 상태와 지원·약정 ID는 유지한다. 작업군 수정이 모집을 자동 재개하지 않는다.

공고 → 일정 ID 오름차순으로 잠근다. 작업군을 바꾸기 전에 기존 버전의 BASELINE(없을 때만)을 보관하고, 변경 대상 날짜의 버전을 각각 1 올린 뒤 UPDATED를 저장한다.
공고 변경·버전·이력은 하나의 트랜잭션이다. 중간 실패 시 전체 롤백한다.

## 지원자 재확인과 확정 약정

작업군 변경 후 지원 당시 버전과 최신 버전이 달라지므로 기존 APP-04·WORK-01의 재확인 표시가 활성화된다.
조건 비교에는 `workGroupId`를 추가하고, 조건 재확인 스냅샷에도 저장한다.
근로자가 최신 조건을 확인한 뒤 기존 `POST /api/me/applications/{applicationId}/condition-confirmation`을 호출해야 새 선정이 가능하다.
CLOSED는 기존 재확인·선정 정책대로 거절하므로, 해당 날짜를 재개하는 흐름이 별도로 필요하다.

신규 선정에서는 작업군이 없으면 409 `WORK_GROUP_INCOMPLETE`다. 기존 공고의 작업군을 먼저 보완해야 한다.
기존 확정 결과의 재요청은 작업군 null이어도 기존 결과를 반환한다.
확정 시 `work_assignment.agreed_work_group_id`에 공고 값을 복사하고 이후에는 변경하지 않는다.

다음 응답은 현재 공고를 참조해 과거 값을 추측하지 않는다.

- 선정 응답: `agreedWorkGroupId`.
- 보험용 확정 근무 상세 `GET /api/internal/insurance/workers/{workerId}/work-assignments/{assignmentId}`: `agreedWorkGroupId`.
- 같은 서비스를 사용하는 farm-demo 본인 약정 상세: `agreedWorkGroupId`.
- 내 지원/고용주 지원자 상세의 `assignment.agreedConditions.workGroupId`: 저장된 약정 작업군.

## DB와 기존 자료

신규 V16만 추가한다. 이미 적용된 V1~V15는 수정하지 않는다.

| 테이블 | 컬럼 |
| --- | --- |
| job_posting | work_group_id |
| work_schedule_revision | work_group_id |
| work_assignment | agreed_work_group_id |

세 컬럼은 nullable VARCHAR(40)이며 여섯 허용값 CHECK를 둔다.
기존 행은 null 그대로 보존한다. 현재 공고값이나 작목·작업 코드로 소급 갱신하는 UPDATE는 없다.
기존 확정 근무의 보험 상세도 `agreedWorkGroupId: null`로 조회된다.

## farm-demo 확인 순서

서버를 `farm-demo` 프로필로 다시 실행하면 V16이 적용된다. 이 작업 중 서버·DB·마이그레이션은 실행하지 않았다.

1. `/demo/login`에서 고용주로 로그인한다.
2. **작업군 등록 · 수정 · 조건 버전 확인** 링크를 누른다. 직접 경로는 `/demo/job-work-group`다.
3. **등록할 작업군**에서 **노지 수확**을 선택한다.
4. **시연 공고 새로 만들기**를 누른다. 201과 새 공고 ID를 확인한다. 7·8일 뒤 일정 두 개가 준비된다.
5. **2. 내 공고와 조건 조회**의 JSON에서 `workGroupId`와 두 일정의 버전을 확인한다.
6. **새 작업군**에서 **시설 수확**을 고르고 **작업군 수정**을 누른다. 200, changed=true와 각각 1 증가한 버전을 확인한다.
7. 그대로 **작업군 수정**을 다시 누른다. 200, changed=false와 버전 유지를 확인한다.
8. 같은 화면을 다른 탭에서도 연다. 양쪽에서 **내 공고 · 최신 버전 조회** 후 같은 공고를 선택한다.
9. A 탭에서 다른 작업군으로 변경한다. B 탭에서도 값을 바꾸고 저장한다. B의 409를 확인한다.
10. B에서 **내 공고 · 최신 버전 조회**를 누르고 내용을 확인한 뒤 다시 저장한다.

확정자 거절 확인: 기존 선정 화면에서 확정 근무가 있는 본인 공고를 만든 뒤 이 화면의 목록에서 골라 다른 작업군으로 저장하면 409다.
작업군 null의 기존 공고는 새 확정 전에 이 화면에서 보완한다. 기존 확정 약정 null은 근로자로 로그인한 뒤 기존 좌표/약정 demo 상세의 JSON에서도 확인할 수 있다.
시연 공고는 버튼을 누를 때 새로 저장되며 재실행해도 자동 초기화되지 않는다.

## 검증 기록과 남은 검증

- 2026-11-30: JDK 21에서 compileJava·compileTestJava --offline --no-daemon 성공. 테스트 태스크는 실행하지 않았다.
- 변경된 demo HTML 6개 스크립트의 구문 분석 성공. 화면 동작을 실행 검증한 결과는 아니다.
- 단위·통합 테스트, 서버 실행, 실제 DB 확인·이관은 수행하지 않는다.
- 실제 MySQL V16 적용·CHECK·null 보존, 잠금 경합·롤백, Security·CSRF 체인은 후속 검증 대상이다.
- 신규 필수 입력 및 새 응답 성분에 맞춰 기존 요청 샘플·생성자·마이그레이션 기대값을 갱신했다. 테스트 통과를 의미하지 않는다.
