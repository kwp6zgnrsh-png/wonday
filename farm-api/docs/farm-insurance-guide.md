# 농업 프런트의 보험 가입 안내 생략 연결

작성일: 2026-11-30
브랜치: farm-insurance-guide
작업 공간: C:\Users\HCB\Desktop\wonday
기준 main: 6f3242c (farm-apply PR #61 병합 및 재확인 P2 수정 포함)

## 실제 지원 성공과의 연결

별도 worktree의 변경을 백업·임시 보관하고 원래 wonday의 farm-insurance-guide로 옮겼다.
최신 main은 fast-forward로 반영했으며 팀원이 수정한 화면·기존 보험 가입·계약·보상·리워드 흐름을 유지한다.
FarmPostingDetail이 실제 APP-02 신규 접수 201 또는 동일 키 재확인 200 응답을 검증한 뒤 App의 onApplied에서 farmInsuranceGuide.begin()을 호출한다.
지원 전·실패·접수 결과 미확정 상태에서는 가입 상태를 조회하거나 보험 안내 창을 열지 않는다.
기존 모의 applyToJob 경로와 실제 지원 경로는 구분하며, 이번 연결은 실제 API 성공 콜백에 적용한다.
가입 여부 조회는 접수와 분리된 GET이다. 실패해도 이미 성공한 지원을 실패로 바꾸거나 다시 POST하지 않는다.

## 호출 흐름

user-web의 farmInsuranceStatusApi.ts
→ GET /api/farm/me/insurance-status (FARMSESSION)
→ 농업 InsuranceStatusApi → InsuranceStatusService (DB의 근로자 역할 확인)
→ InsuranceStatusClient (서버 전용 Bearer 토큰)
→ 보험 GET /api/internal/farm/workers/{workerId}/insurance-status

workerId는 농업 로그인 principal에서만 결정한다. 브라우저에 근로자 ID나 원격 서버 URL을 선택하는 공개 입력은 없다.
브라우저는 서비스 토큰을 받거나 보험 내부 경로를 호출하지 않는다. 보험 세션 쿠키도 필요 없다.
기존 보험→농업 토큰 FARM_API_SERVICE_TOKEN과 반대 방향인 FARM_TO_INSURANCE_SERVICE_TOKEN을 구분한다.

## 응답과 화면

| 응답 | 처리 |
| --- | --- |
| 200 {"status":"INSURED"} | 보험 가입 안내를 생략하고 지원 완료 안내 유지 |
| 200 {"status":"NOT_INSURED"} | 기존 지원 완료·보험 가입 안내 창 표시 |
| 200 {"status":"LINK_REQUIRED"} | 미가입으로 단정하지 않고 계정 연결 확인 안내 |
| 조회 오류·시간 초과·설정 누락 | 미가입으로 바꾸지 않고 가입 여부 확인 불가 안내 |

유효 계약·보장 시작 예정 계약의 판단은 보험 서버가 한다.
계약 목록·보장 기간·금액·회원 식별정보·브라우저 모의 가입 데이터로 다시 계산하지 않는다.

## API와 실패 처리

GET /api/me/insurance-status
- 근로자 본인 세션만 허용한다. 고용주·현재 DB에서 근로자가 아닌 회원은 403이다.
- 성공·컨트롤러 오류 응답은 Cache-Control: no-store다.
- 토큰 미설정·원격 401/403/500·알 수 없는 상태·잘못된 JSON·원격 연결 실패는 공개 API에서 503 INSURANCE_STATUS_UNAVAILABLE로 처리한다.
- 원격 오류 본문·헤더·예외 메시지는 브라우저나 로그에 전달하지 않는다.
- 원격 연결은 2초, 요청은 본문 수신까지 3초로 제한한다. 리다이렉트와 Cookie 전달을 사용하지 않는다.
- 원격 응답 본문은 4096바이트까지 받고, 세 가지 status 중 하나인 단일 JSON 객체만 허용한다.
- DB 저장·가입 상태 캐시·마이그레이션은 추가하지 않는다.

프런트:
- 본인 세션을 요청 전후 다시 확인한다.
- 화면·계정·다른 모달로 이동하거나 안내를 닫으면 이전 요청을 취소/무효화한다.
- 상태가 확인되기 전에 광고 창을 먼저 띄우지 않는다.
- 결과를 localStorage에 저장하지 않는다.
- 기존 보험 로그인·상품·농업 계정 연결 코드는 보존한다.

## 설정

농업 서버 설정:
FARM_INSURANCE_API_BASE_URL=http://127.0.0.1:8080
FARM_TO_INSURANCE_SERVICE_TOKEN=<보험 서버에 설정된 동일한 농업→보험 전용 값>

.env.example에는 이름과 빈 토큰 예시만 추가했다. 실제 .env와 운영 서버 설정은 변경하지 않았다.
주소는 보험 서버의 HTTP(S) 원점이다. /api/insurance 개발 프록시 주소를 넣지 않는다.
농업·보험은 서로 대응하는 환경의 DB와 계정 연결 정보를 사용해야 한다. 로컬 회원 ID를 운영 보험 회원과 임의로 섞어 검사하지 않는다.
토큰이 없더라도 농업 서버 시작은 가능하며, 조회할 때 503으로 처리한다.

원래 wonday에서 기존 농업 서버 실행 설정과 .env를 그대로 사용한다. 이 작업에서 실제 .env의 값은 읽거나 수정하지 않았다.
설정 이름만 추가했으므로 주소·토큰은 서버 담당자가 해당 환경의 보험 서버와 맞춰야 한다.

## 확인 방법

구현 에이전트는 실제 서버·DB·브라우저 확인을 실행하지 않았다. 이후 사용자가 로컬 실제 지원 뒤 가입·미가입·연결 필요·조회 실패 네 가지 분기를 직접 확인했다고 알려줬으며, 자동 단위 테스트와 구분한다.

1. 서버 담당자가 동일 환경의 보험 API 주소와 양쪽 전용 토큰을 설정한다.
2. 농업 서버를 일반 설정으로 실행하고 실제 프런트에서 직접 가입한 근로자 계정으로 로그인한다. 제거된 demo 로그인 경로는 사용하지 않는다.
3. 본인 세션으로 /api/me/insurance-status를 열어 JSON을 확인한다. 서버 토큰을 브라우저에 입력하지 않는다.
4. INSURED/NOT_INSURED/LINK_REQUIRED는 보험 서버의 실제 계정 연결·계약에 의해 결정된다.
5. 모의 가입 버튼이나 임의 DB 수정으로 실제 가입 판정을 대체하지 않는다.
6. 실제 공고 목록·상세에서 지원 가능한 날짜를 선택하고 지원한다. 시연 공고 준비 및 201·200·409 확인 절차는 user-web/docs/farm-apply-api.md를 참고한다.
7. Network에서 applications 201/200 뒤 me → insurance-status → me 순서의 가입 상태 조회를 확인한다. 지원 오류나 미확정 상태에는 이 조회가 시작되지 않아야 한다.
8. INSURED면 접수 결과만 유지하고 보험 안내를 생략한다. NOT_INSURED면 팀원의 기존 지원 완료·보험 안내 창을 표시한다. LINK_REQUIRED·503이면 접수 결과를 유지한 채 각각 연결 확인·조회 불가 문구를 표시한다.
9. 조회 중 다른 화면·계정으로 이동하거나 다른 모달을 열면 늦은 응답이 이전 화면의 안내를 다시 띄우지 않아야 한다.
10. 기존 안내 창의 내 지원 내역 확인 버튼은 팀원의 내 근무 화면 이동을 유지한다. 이 작업에서 APP-04 조회 연결을 추가하지는 않았다.

## 정적 검증

- 아래 빌드·정적 검사 결과는 원래 wonday의 최신 main 통합 코드 기준으로 기록한다.
- JDK 21: compileJava --offline --no-daemon 통과.
- user-web: npm run build 통과(500 kB 초과 청크 경고).
- App.tsx·farmInsuranceStatusApi.ts·useFarmInsuranceGuide.ts 대상 ESLint 통과.
- git diff --check 통과.
- 이전 farm-job-list main 통합 재검증 기록은 원래 위치에 보존했다.
- 빌드·컴파일은 테스트 실행이나 실제 서버 간 연동 검증을 대신하지 않는다.
- 구현 에이전트는 테스트·서버 실행·실제 API 호출·실제 DB 수정·커밋·푸시를 하지 않았다.
- 아래 별도 AI의 단위 테스트 결과와 사용자 수동 확인은 위 정적 검증과 구분한다.

## 단위 테스트 검증 결과

2026-11-30 별도 검증 AI가 기준 HEAD 6f3242c 위의 미커밋 구현을 검증했다. 2026-12-01 보고서·실행 로그·Java XML을 대조해 결과를 확인했으며 테스트를 재실행하지 않았다.

- Java 4개 클래스 98개 모두 통과(실패·오류·제외 0, 종료 코드 0).
- Node 5개 파일 113개 모두 통과(실패·제외 0, 종료 코드 0).
- Node는 신규 API·훅·App 테스트와 기존 farm-job-list-app·farm-login-app을 실행했다. 기존 테스트는 수정하지 않았다.
- 별도 FIX_REQUEST.md는 없으며, 보고서의 첫 Java 시험 실패는 빈 본문을 보내는 테스트 구동기 문제를 수정한 뒤 최종 실행에서 통과했다.
- [검증 보고서](../../user-web/docs/verification/2026-11-30-farm-insurance-guide/VERIFICATION_REPORT.md)와 같은 폴더의 실행 명령·출력을 참고한다. 과거 APP-02 결과와 합산하지 않는다.
- 관찰 사항: 프런트의 2xx·Content-Type·추가 필드 수용 범위가 서버 클라이언트보다 넓다. 이미 취소된 신호는 원래 중단 오류를 반환하고, 조회 후 세션 변경은 일반 조회 불가 문구로 처리한다.
- 실제 Security 체인·DB·서버 간 통신·프록시·실제 타이머·다중 탭·전체 테스트는 이번 자동 검증 범위가 아니다.

PR 준비 시 확인한 origin/main은 4e617ec이다. 기준 HEAD 이후 farm-api·user-web·.env.example 변경은 없으나 CI에 프런트 전체 테스트 실행이 추가됐다. 이번 보고서는 이 main을 브랜치에 병합한 뒤의 결과가 아니며, PR의 전체 CI 통과도 별도로 확인해야 한다.
