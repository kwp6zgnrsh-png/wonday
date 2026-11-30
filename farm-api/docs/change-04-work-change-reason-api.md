# CHANGE-04 변경 결과 조회와 사유 보완

## 구현 범위와 기준

- 기존 취소·조기 종료 기록의 최신 결과를 조회하고 사유만 보완한다.
- 고용주는 본인 공고, 근로자는 본인 근무만 조회한다. 수정은 본인 공고의 고용주만 가능하다.
- 사유·기상 세부 사유·설명은 전체 교체한다. 변경 유형·발생 시각·최초 기록 시각은 수정하지 않는다.
- 보완 기한은 없다. 조기 종료 최초 입력의 24시간 제한을 보완 요청에 적용하지 않는다.
- 과거 버전 조회 API와 보험 접수·심사·지급 상태에 따른 새 버전 처리 정책은 후속 범위다.
- 기존 V5의 원본·불변 버전·발행 순번·커서 테이블을 사용한다. 신규 마이그레이션은 없다.

## 처리 흐름

SecurityConfig의 세션·역할·CSRF → WorkChangeReasonApi →
WorkChangeReasonInput → WorkChangeReasonService → JPA Repository →
WorkChange.revise와 WorkChangeVersion 저장 → WorkChangeResultResponse.

기존 WorkChangeRecorder의 내부 저장·취소·조기 종료 동작은 변경하지 않는다.

## 1. 최신 변경 결과 조회

GET /api/work-assignments/{assignmentId}/change

로그인 세션을 사용하며 고용주·근로자 모두 현재 DB 역할과 소유 범위를 검사한다.
ID는 선행 0 없는 양수 정수 문자열이다. 조회는 같은 DB 스냅샷에서 약정과 최신 변경을 읽는다.
일정·현재 공고의 조건을 과거 약정 대신 제공하지 않는다.

200 예시:

~~~json
{
  "assignmentId": 7001,
  "agreedTimeZone": "GMT+9",
  "agreedStartAt": "2026-12-01T09:00:00+09:00",
  "agreedEndAt": "2026-12-01T17:00:00+09:00",
  "agreedBreakStartAt": "2026-12-01T12:00:00+09:00",
  "agreedBreakEndAt": "2026-12-01T13:00:00+09:00",
  "changeId": 9001,
  "changeType": "CANCELLED",
  "reasonCode": "WEATHER",
  "weatherReasonCode": "RAIN",
  "reasonDetail": "강수로 작업 취소",
  "effectiveAt": "2026-12-01T07:00:00+09:00",
  "recordedAt": "2026-12-01T07:00:00+09:00",
  "updatedAt": "2026-12-01T07:20:00+09:00",
  "sourceVersion": "3"
}
~~~

- 휴게가 없으면 휴게 시각은 둘 다 null이다.
- EARLY_ENDED의 effectiveAt은 실제 종료 시각, CANCELLED는 최초 취소 확정 시각이다.
- 사건 시각은 기존 UTC 저장값을 약정 시간대의 오프셋으로 변환한다. 신규 GMT+9 근무는 +09:00이다.
- 다른 사람의 근무와 없는 근무는 같은 404이다.
- 본인 근무에 아직 변경이 없으면 404 WORK_CHANGE_NOT_FOUND이며 빈 기록을 만들지 않는다.

## 2. 사유 전체 교체

PUT /api/work-assignments/{assignmentId}/change/reason

Content-Type: application/json, 농업 세션과 유효한 농업 CSRF 헤더가 필요하다.
조회와 동일한 응답 구조를 200으로 반환한다.

~~~json
{
  "expectedSourceVersion": "3",
  "reasonCode": "WEATHER",
  "weatherReasonCode": "WIND",
  "reasonDetail": "현장 확인 결과 강풍으로 작업 취소"
}
~~~

### 입력 검증

- expectedSourceVersion은 필수 문자열이며 선행 0 없는 1~Long.MAX_VALUE 범위의 양수다.
- reasonCode는 WEATHER / FARM_CIRCUMSTANCES / OTHER 중 하나다.
- WEATHER이면 weatherReasonCode에 RAIN / WIND / HEAT / OTHER 중 하나가 필수다.
- 기상 사유가 아니면 weatherReasonCode는 생략 또는 null이어야 한다.
- reasonDetail은 앞뒤 유니코드 공백을 제거한다. 중간 공백·줄바꿈은 보존한다.
- 설명은 생략·null·공백이면 null로 저장해 기존 설명을 삭제한다.
- 정규화 후 최대 500 유니코드 코드 포인트이며 초과하면 400이다.
- 모든 본문 필드는 JSON 문자열 또는 선택 필드의 null이다. 숫자·불리언·배열을 문자열로 바꾸지 않는다.
- 필수 필드 누락·알 수 없는 사유·잘못된 조합은 400이다.

### 버전과 재요청

1. 근로자 스트림 → 확정 근무 → 변경 원본 순서로 잠근다.
2. 잠근 최신 sourceVersion과 요청 expectedSourceVersion을 비교한다.
3. 다르면 본문이 같아도 409 WORK_CHANGE_VERSION_CONFLICT다.
4. 버전이 같고 정규화한 사유 세 항목이 모두 같으면 200으로 현재 결과를 반환한다.
   Clock 조회·원본 수정·불변 버전 INSERT·발행 순번 증가는 수행하지 않는다.
5. 버전이 같고 내용이 다르면 서버의 UTC 시각을 마이크로초 정밀도로 기록하고 sourceVersion을 1 증가시킨다.
6. 원본 수정·근로자 발행 순번 증가·새 불변 버전 INSERT를 같은 트랜잭션으로 처리한다.
7. 기존 changeId·assignmentId·changeType·effectiveAt·recordedAt·약정과 이전 버전 행을 유지한다.

수정 성공 후 예전 버전으로 같은 요청을 다시 보내면 409다.
최신 버전을 다시 조회한 뒤 같은 내용을 보내야 추가 변경 없는 200을 받는다.
사유를 FARM_CIRCUMSTANCES에서 WEATHER로 바꿨다고 보험금이나 재심사를 자동 확정하지 않는다.

### 409 예시

~~~json
{
  "code": "WORK_CHANGE_VERSION_CONFLICT",
  "message": "변경 기록이 수정되었습니다. 최신 내용을 확인한 뒤 다시 요청해 주세요."
}
~~~

## 상태 코드

| HTTP | 코드 | 의미 |
| --- | --- | --- |
| 200 | - | 최신 조회·수정 성공·최신 버전에서 내용 변경 없음 |
| 400 | INVALID_REQUEST | ID·문자열 버전·사유·설명 형식 오류 |
| 401 | 기존 인증 처리 | 농업 로그인 필요 |
| 403 | FARM_ROLE_REQUIRED / EMPLOYER_ROLE_REQUIRED | 현재 역할에 해당 작업 권한 없음 |
| 403 | 기존 CSRF 처리 | 쓰기 요청의 CSRF 누락·오류 |
| 404 | WORK_ASSIGNMENT_NOT_FOUND | 근무 없음 또는 해당 역할의 본인 근무가 아님 |
| 404 | WORK_CHANGE_NOT_FOUND | 근무 변경 기록 없음 |
| 409 | WORK_CHANGE_VERSION_CONFLICT | 오래된 조회 버전 |
| 409 | WORK_CHANGE_VERSION_EXHAUSTED | 변경 버전·발행 순번 범위 소진 |
| 409 | WORK_STATE_CONFLICT | 저장 중 무결성 충돌 |
| 415 | INVALID_REQUEST | application/json 본문 형식 필요 |
| 500 | INTERNAL_SERVER_ERROR | 예기치 못한 내부 오류 |
| 503 | SERVICE_UNAVAILABLE | DB 장애 또는 누락·해석 불가한 약정 정보 |

성공과 이 API의 업무 오류는 Cache-Control: no-store를 반환한다.
401·CSRF 오류는 기존 Spring Security 동작을 유지한다.
입력 원문·내부 DB 예외·다른 사람의 소유 정보를 오류 메시지에 포함하지 않는다.

## 보험 변경 목록과의 관계

- 기존 보험 주기 조회는 불변 버전을 읽는다.
- 보완으로 새 sourceVersion과 근로자 발행 순번이 생성되면 이전 커서 이후 조회에 포함된다.
- 같은 changeId + sourceVersion의 응답 내용은 덮어쓰지 않는다.
- 같은 내용의 저장은 새로운 보험 조회 항목을 만들지 않는다.
- 보험 접수 이후 새 버전에 대한 심사·지급 처리 규칙은 보험 담당 확인 사항이다.

## farm-demo 간이 화면과 시연 데이터

화면: /demo/work-change-reason
준비: POST /demo/api/work-change-reason/fixtures

화면·준비 API·시연 저장소·서비스는 farm-demo 프로필에서만 활성화된다.
실제 서비스 user-web과 보험 서버 토큰은 사용하지 않는다.
준비에는 고용주 세션·농업 CSRF가 필요하며, demo-worker가 근로자로 등록되어 있어야 한다.

### 준비하는 세 사례

| 사례 | 용도 |
| --- | --- |
| 취소 기록 | 조회·사유 보완·같은 내용 200·이전 버전 409 |
| 과거 조기 종료 | 최초 기록의 24시간 기한과 별개로 사유 보완에는 기한이 없음을 확인 |
| 변경 기록 없는 정상 확정 근무 | 조회 404 WORK_CHANGE_NOT_FOUND |

새 공고·일정·지원·약정·변경을 한 준비 트랜잭션에서 만든다.
전용 표식·고용주·demo-worker·요청 시작 때 고정한 GMT+9 날짜로 사례를 식별한다.
기존 공고 재사용 시 약정이나 수정한 사유를 되돌리지 않는다.
서버는 세 사례의 총 건수와 종류별 유일성을 확인하고, 누락·중복이면 503을 반환한다.
화면도 세 종류가 각각 한 번씩 있는지 확인해 잘못된 준비 응답을 사례 표에 반영하지 않는다.
새 준비는 201, 기존 준비는 200이며 정식 보완 API의 성공은 항상 200이다.
과거 변경은 내부 시연 기록 경로로 준비하며 사용자 취소·조기 종료의 신규 입력 검사를 변경하지 않는다.
시연 데이터는 서버 재시작으로 사라지지 않는다.

### 직접 확인 순서

1. 원래 C:\Users\HCB\Desktop\wonday의 work-change-reason 브랜치에서 farm-demo 서버를 재시작한다.
   기존 .env와 실행 설정을 그대로 사용하고, 예를 들어 18081 포트라면 브라우저에서
   http://localhost:18081/demo/login을 연다. 새 환경변수는 필요 없다.
2. demo-employer로 로그인한다. 로그인 화면에서
   「변경 결과 조회 · 사유 보완 · 버전 충돌 확인」 링크를 누른다.
   또는 http://localhost:18081/demo/work-change-reason을 직접 연다.
3. 「사유 보완 시연 데이터 준비」를 누른다. 준비 결과 201/200과 세 사례가 표시된다.
4. 「취소 기록 · 사유 보완·동일 내용·409」 행의 「이 사례 조회」를 누른다.
   정식 GET의 200, 약정 시간·사유·변경 버전·최초 시각을 확인한다.
5. 기상 세부 사유를 강풍으로 바꾸고 설명 끝에 새 문구를 붙인다.
   「사유 보완 저장 · 200 확인」을 누른다.
   현재 버전과 CSRF는 자동 전송되며 실제 변경이면 버전이 증가한다.
   재사용한 사례는 이미 강풍일 수 있으므로 설명도 실제로 바꾼다.
6. 「최초 값 보존 확인」 표의 변경 ID·유형·발생 시각·최초 기록 시각이 모두 유지되는지 확인한다.
7. 「같은 내용 저장 · 200 확인」을 누른다.
   이 버튼은 편집 중인 값 대신 최신 서버 결과를 최신 버전으로 전송한다.
   버전·최종 수정 시각·최초 값 유지 안내를 확인한다.
8. 「이전 버전 요청 다시 보내기 · 409 확인」을 누른다.
   5번의 성공 요청을 이전 expectedSourceVersion 그대로 보내 409를 확인한다.
   화면은 자동 재저장하지 않고 수정 버튼을 잠근다.
   「최신 변경 결과 조회」를 눌러 다시 저장 가능한 상태로 돌아온다.
9. 필요하면 「요청에서 설명을 생략해서 기존 설명 삭제」를 체크하고 저장한다.
   응답의 reasonDetail이 null인지 확인한다. 이미 null이었다면 같은 내용으로 처리된다.
10. 「과거 조기 종료 · 기한 없이 사유 보완」 행의 「이 사례 조회」를 누른다.
    설명을 실제로 바꾸고 저장해 200과 실제 종료 시각 보존을 확인한다.
11. 「변경 기록 없음 · 조회 404」 행의 「이 사례 조회」를 누른다.
    WORK_CHANGE_NOT_FOUND를 확인한다. 조회·보완으로 새 변경을 만드는 화면이 아니다.

### 두 창과 근로자 조회

- 같은 계정의 두 창에서 같은 근무를 조회하고 한 창에서 수정한다.
  다른 창에서 이전에 조회한 버전으로 저장하면 409다.
- 근로자 조회를 확인하려면 시연 근무 ID를 메모하고 로그인 화면에서 demo-worker로 계정을 전환한다.
  이 화면에 ID를 입력하고 「최신 변경 결과 조회」를 누른다.
  본인 변경은 200이며 시연 준비·사유 수정 버튼은 사용할 수 없다.
- 최초 시각 비교 표는 이 화면에서 해당 근무를 처음 조회한 값을 기준으로 한다.
  화면을 새로 열면 비교 기준을 새로 잡으며 과거 버전 목록을 읽는 것은 아니다.
- 실제 HTTP 상태·업무 오류·본문을 표시하되 CSRF 토큰·쿠키는 표시·저장하지 않는다.
- 계정 변경과 페이지 이탈 시 이전 계정의 사례·표시를 정리한다.
- 통신 오류로 저장 결과를 확정할 수 없으면 자동 재전송하지 않고 최신 조회를 요구한다.

## 검증 범위

운영 코드의 compileJava --offline --no-daemon --console=plain만 실행해 BUILD SUCCESSFUL을 확인했다.
테스트·Spring 컨텍스트·서버·DB를 실행한 결과는 아니다.
추가한 demo Java 코드의 compileJava도 성공했고, 새 화면과 로그인 화면은 node --check 문법 검사만 통과했다.
Node 화면 테스트나 브라우저 스크립트 실행은 하지 않았다.

사용자 요청에 따라 테스트는 작성하거나 실행하지 않는다.
실제 서버·DB·보험 서버를 실행하지 않으며 이관·커밋·푸시를 수행하지 않는다.
실제 MySQL 잠금 경합·롤백·스냅샷과 전체 Security·세션·CSRF·HTTP 직렬화는 후속 검증 대상이다.
과거 버전 조회 API는 이번 구현에 포함하지 않는다. 화면의 실제 브라우저·DB 실행 확인은 사용자가 후속으로 진행한다.
