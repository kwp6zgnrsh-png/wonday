# APP-04 내 지원 목록·상세·과거 회차 조회

## 공통

- 농업 근로자 로그인 세션 `FARMSESSION`을 사용한다. workerId는 요청값이 아니라 principal에서 가져오고 현재 DB 역할도 확인한다.
- GET 조회이므로 CSRF 헤더는 필요 없다. 기존 로그인과 쓰기 API의 CSRF 정책은 변경하지 않는다.
- 성공 및 컨트롤러 오류 응답에 `Cache-Control: no-store`를 적용한다.
- 날짜는 YYYY-MM-DD, 기준을 아는 시각은 오프셋 ISO 8601(+09:00)을 사용한다.
- 공고/일정/지원/약정/변경/조건 이력을 한 REPEATABLE_READ 읽기 트랜잭션으로 조회한다. 다음 페이지 요청까지 한 스냅샷을 유지하는 것은 아니다.
- 신규 마이그레이션·테이블·환경변수는 없다. 기존 적용 마이그레이션과 저장 데이터는 수정하지 않는다.

## 1. 현재 회차 목록

```http
GET /api/me/applications?status=PENDING&limit=20
```

- status 기본 ALL. 허용: ALL, PENDING, CONFIRMED, NOT_SELECTED, CANCELLED, EARLY_ENDED, COMPLETED.
- limit 기본 20, 1~100. 날짜별 지원 한 건을 한 항목으로 센다.
- 지원 시각 내림차순, 같은 시각이면 지원 ID 내림차순. 현재 회차만 반환한다.
- 화면의 근무일·제목은 최신 모집값이다. 지원 당시 날짜는 상세의 appliedConditions에서 확인한다.
- 재지원하면 새 회차의 지원 시각으로 정렬한다. 상태 변경과 같은 키 재전송은 지원 시각을 바꾸지 않는다.

```json
{
  "items": [{
    "applicationId": 501,
    "applicationRound": 2,
    "current": true,
    "jobPostingId": 101,
    "title": "사과 수확 작업",
    "workScheduleId": 201,
    "workDate": "2026-12-10",
    "appliedAt": "2026-12-01T15:00:00+09:00",
    "legacyAppliedAt": null,
    "appliedTimeBasis": "UTC",
    "applicationStatus": "PENDING",
    "displayStatus": "PENDING",
    "cancellationType": null,
    "assignmentId": null,
    "completedAt": null,
    "appliedTermsVersion": 3,
    "latestTermsVersion": 4,
    "conditionComparisonStatus": "CHANGED"
  }],
  "nextCursor": "서버가 반환한 커서",
  "hasMore": true
}
```

다음 요청은 같은 status와 직전 nextCursor를 사용한다. 필터를 바꾸면 cursor를 생략한다.
더 없으면 nextCursor=null, hasMore=false이며, 결과가 없으면 items=[]로 200을 반환한다.

### 커서 검증과 변경 중 조회

커서는 계정·LIST/HISTORY·일정·필터·마지막 지원 ID를 담은 버전 지정 Base64URL 페이지 위치다.
클라이언트는 내용을 해석/생성하지 않고 그대로 전달한다. 서명된 인증 토큰이나 보험 변경 목록의 영속 커서는 아니다.
서버는 형식과 조회 범위를 확인하고, 앵커 행을 다시 본인 worker_id로 조회한다. 커서가 소유자 검사나 권한을 대신하지 않는다.

다른 계정·다른 필터·다른 일정 이력의 커서, 형식 오류나 없는/타인 앵커는 400 INVALID_CURSOR다.
목록 앵커가 이후 재지원으로 과거 회차가 되어도 경계 시각은 유지한다.
여러 요청 사이 상태가 바뀔 수 있으므로 고정된 목록 전체 스냅샷은 보장하지 않는다. 신규 지원은 목록 새로고침으로 확인한다.

### 기존 지원 시각

V12 이전 행은 applied_at_utc가 없을 수 있다. 이를 최신 공고 시간대나 서버 시간대로 추측해서 바꾸지 않는다.
이 경우 appliedAt=null, legacyAppliedAt=원본 현지 시각, appliedTimeBasis=LEGACY_LOCAL_UNKNOWN_ZONE을 반환한다.
정렬 경계는 UTC 값이 있으면 applied_at_utc, 없으면 원본 applied_at을 사용한다.
따라서 시간대가 없는 과거 행과 UTC 행 사이의 절대 시각 순서까지 복원했다고 볼 수 없다. 원본 데이터 보완은 별도 작업이다.

## 2. 상태 필터

저장된 applicationStatus와 조회용 displayStatus를 분리한다. 상태를 갱신하는 API가 아니다.

| 표시 | 판정 |
| --- | --- |
| CANCELLED / ASSIGNMENT_CANCELLED | 해당 확정 근무에 CANCELLED 기록 |
| EARLY_ENDED | 해당 확정 근무에 EARLY_ENDED 기록 |
| COMPLETED | 변경 기록이 없고 completed_at_utc가 저장됨 |
| CONFIRMED | 개인별 확정 근무가 있으며 위 종료 기록 없음 |
| CANCELLED / SCHEDULE_CANCELLED | 확정 근무가 없고 모집 날짜가 REMOVED |
| PENDING | 위 경우가 아니고 지원 상태 PENDING |
| NOT_SELECTED | 위 경우가 아니고 지원 상태 NOT_SELECTED |

예정 종료 시각만 지났다고 완료로 바꾸지 않는다. 모집 취소는 지원을 미선정으로 덮어쓰지 않는다.
SELECTED이지만 확정 근무가 없는 등 분류할 수 없는 기존 데이터는 UNKNOWN으로 ALL에 표시한다.
이를 정상 확정으로 추측하거나 저장하지 않는다. UNKNOWN 전용 필터는 제공하지 않는다.
과거 미선정 회차는 기본 목록의 NOT_SELECTED에 포함되지 않고 과거 이력으로 확인한다.

## 3. 상세

```http
GET /api/me/applications/501
```

현재·과거 회차 모두 본인 지원 ID로 상세를 조회한다. 없는 ID와 타인 ID는 동일한 404 APPLICATION_NOT_FOUND다.

응답은 applicationId/applicationRound/current/jobPostingId/title/workScheduleId,
applicationStatus/displayStatus/cancellationType, 지원 시각 정보, 버전 정보 및 다음 필드를 포함한다.

- appliedConditions: 지원 당시 조건
- latestConditions: 최신 모집 조건
- changedFields: 실제 비교 가능한 항목 중 값이 다른 필드
- unavailableComparisonFields: 비교할 수 없는 필드
- comparisonComplete: 모든 대상 필드를 비교할 수 있는지
- assignment: 확정 근무가 없으면 null. 있으면 assignmentId, confirmedAt, completedAt, agreedConditions, change

### 조건 표시

Conditions의 availability는 AVAILABLE / PARTIAL / UNAVAILABLE이며 termsVersion을 함께 반환한다.
조건 필드는 workDate, timeZone, workLocation, latitude, longitude, cropCode/cropName,
workTypeCode/workTypeName, description, headcount, dailyWage,
plannedStartAt/plannedEndAt/breakStartAt/breakEndAt, unavailableFields다.

- 지원 당시 버전과 일치하는 work_schedule_revision이 있으면 그 저장값을 사용한다.
- 과거 이력이 없지만 지원 버전이 최신 버전과 같으면 현재 동일 버전 조건을 사용한다.
- 버전이 없거나 다른 버전의 이력을 찾을 수 없으면 UNAVAILABLE로 반환하고 최신 조건으로 채우지 않는다.
- V6 이력에 없는 좌표·작업 내용은 null이며 unavailableFields에 명시한다. 변경 당시 좌표나 내용을 최신 공고에서 복사하지 않는다.
- 양쪽 휴게 시각이 null이고 누락 표시가 없으면 '휴게 없음'이다. 누락/변환 불가와 구분한다.
- 기존 시간대 누락·DST 모호 시각은 오프셋을 추측하지 않고 해당 필드를 unavailableFields로 표시한다.
- 작목·작업 유형 이름은 공통 코드 목록으로 해석한다. 모르는 코드는 원본 코드를 보존하고 이름만 null이다.

conditionComparisonStatus는 같은 버전 UNCHANGED, 다른 버전 CHANGED, 지원 버전 미확인 UNKNOWN이다.
버전이 달라도 일부 값은 같을 수 있다. changedFields=[]만 보고 '조건 동일'이라고 표시하면 안 된다.
comparisonComplete=true일 때만 모든 비교 항목이 동일한지 판정할 수 있다.

### 확정 약정

assignment.agreedConditions는 work_assignment에 저장된 날짜·시간대·작업지·좌표·작목·작업 유형·시간·휴게·일급만 반환한다.
현재 공고의 조건이나 좌표로 보완하지 않는다. 기존 약정 누락은 PARTIAL과 unavailableFields로 표시한다.
완료 시각이 없으면 completedAt=null이다. 취소·조기 종료 후에도 약정 상세를 제공한다.
change가 있으면 유형·사유·기상 사유·설명·실제 적용/최초 기록/수정 시각을 구분한다.

조회는 조건 동의나 재확인 완료가 아니다. 자동 취소·조건 변경 수락·재확인 기한 처리는 추가하지 않는다.

## 4. 과거 회차

```http
GET /api/me/applications/501/history?limit=20
```

기준 지원 501의 소유권을 먼저 확인하고, 같은 근로자·같은 일정의 is_current=0 행만 반환한다.
현재 지원 ID를 기준으로 호출해도 되고 본인의 과거 지원 ID로 호출해도 된다.
최근 회차(applicationRound 내림차순, 같은 회차면 ID 내림차순)이며 기본 20·최대 100의 별도 커서를 사용한다.
필터 파라미터는 제공하지 않는다.

```json
{
  "currentApplicationId": 501,
  "items": [],
  "nextCursor": null,
  "hasMore": false
}
```

items 항목은 목록과 같은 구조이며 current=false다. 과거 항목의 applicationId로 상세를 조회한다.

## 5. 오류

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | 양수가 아닌/형식이 틀린 ID, 잘못된 필터·limit, 알려진 파라미터 중복 |
| 400 | INVALID_CURSOR | 커서 형식·계정·조회 종류·일정·필터·앵커 오류 |
| 401 | 기존 세션 인증 처리 | 비로그인 |
| 403 | WORKER_ROLE_REQUIRED | 고용주 또는 로그인 후 DB 역할 변경 |
| 404 | APPLICATION_NOT_FOUND | 지원 없음 또는 타인의 지원 |
| 503 | SERVICE_UNAVAILABLE | DB/트랜잭션 조회 불가 |
| 500 | INTERNAL_SERVER_ERROR | 그 밖의 서버 오류 |

## 구현 및 확인 범위

테스트 실행·서버 실행·실제 DB 조회·마이그레이션 적용·커밋·푸시는 하지 않는다.
compileJava·compileTestJava --offline --no-daemon으로 소스 컴파일은 통과했다. 테스트를 실행한 결과는 아니며, 실제 SQL/projection/커서/조건 비교/보안 체인은 독립 검증 대상이다.

## 실제 프런트 연결을 위한 추가 조회 계약 (2026-12-01)

목록에 fromDate·toDate 검색을 추가하고 /api/me/applications/summary에서 상태·기간과 무관한 전체 현재 회차 건수를 반환한다. 목록·과거 회차의 cardSummary는 약정이 있으면 약정 조건, 없으면 최신 모집 조건을 반환하며 날짜 검색도 이 근무일을 사용한다. 기존 workDate 필드의 의미는 유지한다. 근무일 미확인 약정은 전체 기간에서만 조회한다. 기간은 커서 조회 범위에 포함한다.

응답 필드·검증·실행 절차는 [실제 프런트 연결 문서](../../user-web/docs/farm-app-history-api.md)를 참고한다. 취소·조건 재확인 쓰기는 추가하지 않으며 기존 DB·마이그레이션을 변경하지 않는다.
