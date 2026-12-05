# CHANGE-01·02 시작 전 개인별 확정 근무 취소

## 범위와 요청 흐름

고용주가 본인 공고의 개인별 확정 근무 하나를 취소한다. 날짜 전체 모집 취소(JOB-07), 조기 종료(CHANGE-03), 사유 보완(CHANGE-04), 날짜 전체 작업 취소(CHANGE-05)와 구분한다.

`WorkCancellationApi` → `CancellationInput`·`WorkCancellationService` → `WorkChangeRecorder.cancelBeforeStart` → 기존 원본·보험 변경 버전 저장 → 응답 순서다.

- 역할은 세션뿐 아니라 현재 DB 회원 정보로 다시 확인한다.
- 타인 소유와 없는 근무는 모두 404다. 고용주 ID·근로자 ID·취소 시각을 요청으로 받지 않는다.
- 근로자 본인 취소·재확인 미응답 자동 취소는 이번 범위에 포함하지 않는다.

## 요청

```http
POST /api/work-assignments/7001/cancellation
Content-Type: application/json
X-CSRF-TOKEN: {로그인 후 새로 발급받은 토큰}
Cookie: FARMSESSION={고용주 로그인 세션}
```

```json
{
  "reasonCode": "WEATHER",
  "weatherReasonCode": "RAIN",
  "reasonDetail": "  강수로 작업을 취소합니다.  "
}
```

| 필드 | 규칙 |
|---|---|
| reasonCode | WEATHER / FARM_CIRCUMSTANCES / OTHER 중 필수 |
| weatherReasonCode | WEATHER면 RAIN / WIND / HEAT / OTHER 중 필수. 나머지 사유는 생략 또는 null |
| reasonDetail | 선택. 앞뒤 공백 제거 후 빈 값은 null. 유니코드 코드 포인트 최대 500개 |

설명의 중간 공백·줄바꿈은 보존하고 길이에 포함한다. 양 끝의 공백·탭·줄바꿈·유니코드 공백은 제거한다. 예를 들어 이모지 😀 500개는 Java UTF-16 길이 1,000이어도 500 코드 포인트이므로 허용하고, 501개는 400이다. 여러 코드 포인트를 조합한 이모지는 조합 수에 따라 여러 자로 계산한다. 설명이 길어도 임의로 잘라 저장하지 않는다.

각 필드는 JSON 문자열 또는 허용된 null만 받는다. 숫자·불리언·배열·객체의 문자열 자동 변환은 거절한다. 사유 코드는 명시된 대문자와 정확히 일치해야 한다.

## 취소 가능 시점과 재요청

- 신규 취소는 기존 취소·조기 종료·완료가 없는 확정 근무만 허용한다.
- 약정의 agreedStartAt·agreedTimeZone으로 시작 시각을 계산한다. 현재 공고의 수정된 시간으로 대체하지 않는다.
- 잠금 대기와 상태 조회가 끝난 서버 현재 시각이 약정 시작보다 전이어야 한다. 정확히 같은 시각부터 신규 취소는 409다.
- 모집 중·일시중단·마감 상태는 개인별 취소 가능 여부를 제한하지 않는다.
- 이미 취소되어 있으면 정규화한 사유·기상 세부 사유·설명을 모두 비교한다.
- 같으면 시작 시각 이후라도 200으로 기존 결과를 반환한다. 시계·버전·발행 순번을 갱신하지 않는다.
- 다르면 409 CANCELLATION_REASON_CONFLICT다. 이 API에서 기존 설명을 수정하거나 새 변경 버전을 만들지 않는다.
- 동일 내용 비교는 현재 저장된 취소 기록을 기준으로 한다. 후속 사유 보완에서 내용이 달라졌으면 이전 내용을 재전송해 덮어쓸 수 없다.
- 이전 회차의 취소 후 재지원했더라도 기존 확정 근무의 취소 결과는 그대로 유지한다.

## 성공 응답

최초 취소와 같은 내용 재요청 모두 200 OK, Cache-Control: no-store다.

```json
{
  "assignmentId": 7001,
  "changeId": 9001,
  "changeType": "CANCELLED",
  "reasonCode": "WEATHER",
  "weatherReasonCode": "RAIN",
  "reasonDetail": "강수로 작업을 취소합니다.",
  "effectiveAt": "2026-12-02T08:30:00+09:00",
  "recordedAt": "2026-12-02T08:30:00+09:00",
  "updatedAt": "2026-12-02T08:30:00+09:00",
  "sourceVersion": "1"
}
```

최초 취소의 세 시각은 동일한 서버 시각으로 저장한다. DB에는 UTC·마이크로초로 저장하고 약정 시간대의 오프셋으로 반환한다. GMT+9 약정이면 +09:00이다. 재요청은 변경 ID·사유·버전·시각을 새로 만들지 않고 저장된 결과를 읽는다.

지원 상태를 미선정으로 바꾸거나 확정 근무·약정을 삭제하지 않는다. 동일 날짜의 다른 사람도 변경하지 않는다. 지원·명단·내역 조회는 기존 work_change의 CANCELLED 집계를 사용한다. 취소했다고 모집 상태를 자동 재개하거나 근로자를 다시 선정하지 않는다.

## 실패 응답

```json
{
  "code": "CANCELLATION_REASON_CONFLICT",
  "message": "이미 기록된 취소 내용과 다릅니다. 사유 보완 기능을 이용해 주세요."
}
```

| HTTP | 코드 | 조건 |
|---|---|---|
| 400 | INVALID_REQUEST | 양수가 아닌 ID·잘못된 ID 형식, 본문 누락·형식 오류, 사유 조합 오류, 설명 500 코드 포인트 초과 |
| 401 | 기존 인증 응답 | 로그인 세션 없음 |
| 403 | EMPLOYER_ROLE_REQUIRED | 근로자 또는 현재 DB 역할이 고용주가 아님 |
| 403 | 기존 CSRF 응답 | CSRF 누락·오류 |
| 404 | WORK_ASSIGNMENT_NOT_FOUND | 근무 없음 또는 다른 고용주의 근무 |
| 409 | WORK_ALREADY_STARTED | 신규 취소 요청이 약정 시작 시각에 도달하거나 그 이후 |
| 409 | WORK_ALREADY_EARLY_ENDED | 기존 조기 종료 기록 있음 |
| 409 | WORK_ALREADY_COMPLETED | 기존 완료 기록 있음 |
| 409 | CANCELLATION_REASON_CONFLICT | 기존 취소와 정규화한 사유·세부 사유·설명이 다름 |
| 409 | WORK_STATE_CONFLICT | DB 무결성 충돌 |
| 415 | INVALID_REQUEST | JSON으로 읽을 수 없는 Content-Type |
| 503 | SERVICE_UNAVAILABLE | 필수 약정 시간대·시작 시각 해석 불가, DB 장애·잠금 시간 초과 등 |
| 500 | INTERNAL_SERVER_ERROR | 기타 내부 오류 |

경로 ID는 양수의 10진 숫자 문자열만 허용한다. 소수·부호·공백·지수 표기·범위 초과를 거절한다. 취소 API의 성공·컨트롤러 오류 응답에는 no-store를 적용하고, 인증·CSRF 오류는 기존 보안 체인 응답을 유지한다. 서버 전용 보험 Bearer 토큰은 고용주 세션·CSRF를 대신하지 않는다.

## 저장과 보험 주기 조회

WorkChangeRecorder.cancelBeforeStart가 정식 시작 전 취소와 동일 내용 재요청을 처리한다. 사유 보완의 reviseReason 경로는 유지하고, 간이화면 전용 미사용 저장 메서드는 제거했다.

1. 현재 고용주 역할·소유권을 확인한다.
2. 근로자의 보험 변경 스트림 행을 보장하고 잠근다.
3. 확정 근무 행 → 변경 행 순서로 잠근다.
4. 기존 완료·조기 종료·취소와 동일 내용 재요청을 검사한다.
5. 신규 취소의 약정 시작 시각을 검사한다.
6. work_change를 저장하고 발행 순번을 증가시켜 work_change_version을 함께 저장한다.

원본·버전·순번 증가는 같은 READ_COMMITTED 트랜잭션이다. 버전 저장이 실패하면 원본도 롤백되도록 구성했다. 완료는 같은 확정 근무 행을 잠그므로 취소와 완료가 함께 기록되지 않도록 구성했다. 동일 요청 재시도에는 새 버전이나 순번을 발행하지 않는다. 실제 MySQL 경합·롤백은 아직 실행 검증하지 않았다.

모든 사유의 변경 기록을 기존 보험 주기 조회에 제공한다. WEATHER라도 지급 여부를 농업 서버가 판정하지 않는다. 농장 사정·개인 사정의 제외와 위험 지수·보험금 계산·심사는 보험 서버의 역할이다. EVENT_OUTBOX·RabbitMQ·취소 푸시는 추가하지 않는다.

새 테이블·컬럼·마이그레이션은 필요하지 않다. 기존 적용된 마이그레이션과 과거 데이터를 변경하지 않는다. 시간대나 시작 시각이 누락된 기존 약정은 현재 공고로 보완하지 않고 신규 취소를 503으로 거절한다.

## 검증 범위

사용자 요청에 따라 테스트 실행·서버 실행·실제 DB 작업·커밋·푸시는 하지 않는다. `compileJava --offline --no-daemon --console=plain` 컴파일은 성공했고 diff 공백 검사도 통과했다. HTTP·Security·CSRF·실제 MySQL·동시 요청·보험 서버 상호 호출 검증은 별도로 필요하다. 과거 선정 기능의 테스트 통과 수치를 이 취소 API의 검증 결과로 사용하지 않는다.
