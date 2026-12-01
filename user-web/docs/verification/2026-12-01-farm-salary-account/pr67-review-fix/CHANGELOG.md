# PR #67 리뷰 보완과 main 충돌 해결

작성일: 2026-12-01
작업 폴더: C:\Users\HCB\Desktop\wonday
브랜치: codex/farm-salary-account
기준 HEAD: 6c41cfc
통합 main: c0f2a0c (APP-04 PR #64 병합)
상태: 병합 충돌 해결·코드/회귀 테스트 보완, 테스트 및 병합 커밋 미실행

## P2: pagehide 뒤 저장 전처리와 복원 재조회

useFarmSalaryAccount가 pagehide에서 요청을 중단하고 pending 연결을 즉시 해제한다. 숨겨진 페이지의 추가 저장·해제·조회도 차단한다. pageshow.persisted는 busy나 이전 작업의 finally를 기다리지 않고 새 GET을 예약한다. 카드의 중복 pageshow 조회는 제거했다.

페이지가 언마운트되지 않은 상태에서 CSRF 또는 마지막 /me를 늦게 200으로 완료해도 PUT이 없어야 한다. 복원이 먼저 처리돼도 최신 GET이 실행되고, 이미 전송한 PUT·DELETE의 늦은 응답이 새 조회 결과를 덮어쓰거나 쓰기를 재전송하지 않아야 한다. 카드·훅 회귀 테스트를 추가했다.

## P3: 기존 예금주 문자열 호환

기존 저장값의 GET 검증에 Java Character.isWhitespace 공백 목록을 사용한다. Java에서 공백이 아닌 U+00A0·U+2007·U+202F·U+FEFF만인 예금주도 기존 버전과 함께 읽는다. 빈 문자열과 Java 공백만인 값은 거절한다. 신규 입력의 trim 규칙은 유지한다.

U+00A0 예금주 GET 후 새 예금주로 교체하거나 조회 버전으로 해제하는 API·카드 회귀 검증을 추가했다. 서버·DB의 검증 정책이나 저장값은 변경하지 않았다.

## P3: 회원가입 409 본문 시간 초과

공통 인증 요청이 이미 받은 HTTP 거절 상태를 타임아웃 때문에 지우지 않도록 한다. 가입 409의 세부 코드를 읽지 못하면 일반 중복 안내와 409를 유지한다. POST 헤더를 받기 전 시간 초과의 결과 미확정 안내는 유지하며, 이미 받은 201도 가입 처리 응답으로 구분한다.

헤더 전 시간 초과·409 본문 시간 초과·201 본문 시간 초과·잘못된 409 본문을 구분하는 가입 API 회귀 테스트를 추가했다.

## main 충돌 해결

- README: 급여 계좌와 APP-04 두 절을 모두 유지.
- farm-insurance-guide-app: 계좌·APP-04 건수·지원 목록 모의 응답을 함께 유지.
- farm-login-app: 동적 회원 응답과 세 API의 모의 응답을 사용. /me 횟수는 기본 복원·공고 조회와 실제 계좌/지원 조회 수를 합산하며, 고용주가 근로자 API를 호출하지 않는 검사도 유지.
- 자동 병합된 App·FarmDiscovery에서 서버 계좌 카드와 APP-04 자식 화면을 함께 확인.
- salary-app, app-history-app, insurance-auth-app의 통합 후 새 조회 모의 응답을 보완. 기존 검증 목적과 단언은 유지.

기존 보고서 원본 26개는 C:\Users\HCB\AppData\Local\Temp\wonday-pr67-fix-20261201-iF7WIM에 원본 해시와 함께 백업했다. 관련 브랜치 전환 전 원본과 백업의 일치를 검증했고, 본문을 덮어쓰지 않았다.

## 재검증 대상

- tests/farm-salary-api.test.mjs
- tests/farm-salary-hook.test.mjs
- tests/farm-salary-card.test.mjs
- tests/farm-salary-app.test.mjs
- tests/farm-signup-api.test.mjs
- tests/farm-auth-api.test.mjs
- tests/farm-auth-hook.test.mjs
- tests/farm-login-app.test.mjs
- tests/farm-insurance-guide-app.test.mjs
- tests/farm-app-history-app.test.mjs
- tests/insurance-auth-app.test.mjs

타입·린트·문법 검사는 단위 테스트 실행 결과가 아니다. 기존 522개·22개 기록과 이번 수정 후 결과를 혼동하거나 합산하지 않는다. 실제 서버·DB·통합 테스트·커밋·푸시는 실행하지 않았다. main 통합은 MERGE_HEAD가 남은 커밋 전 상태다.

## 정적 확인 결과

- TypeScript 앱 타입 검사(noEmit) 통과.
- 변경 TS/TSX 6개 파일 ESLint 통과(기존 예금주 공백 처리는 코드 포인트 목록으로 정리).
- 변경 테스트 9개 파일의 문법 검사 통과. 테스트 본문은 실행하지 않았다.
- 작업 파일과 병합 준비 파일의 공백 검사 통과. 충돌 표시·미해결 index 항목 없음.
- 기존 보고서 26개는 백업과 본문이 동일함을 확인했다.
- HEAD는 6c41cfc, MERGE_HEAD는 c0f2a0c이며 병합 커밋은 만들지 않았다.
