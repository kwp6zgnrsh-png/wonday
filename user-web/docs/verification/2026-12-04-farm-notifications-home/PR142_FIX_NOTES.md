# PR #142 CI 및 리뷰 수정

## CI 실패
farm-applicants-app의 알림 진입 테스트가 과거 안내 전용 화면을 기대했다. 새 알림 API 목록·건수 응답을 명시적으로 모의하고 실제 고용주 알림 UI와 GET 호출을 확인하도록 변경했다. 알림 선택 전 날짜별 지원자 조회가 없고, 조회만으로 쓰기·CSRF 요청이 없다는 기존 단언을 유지한다. 누락된 모의를 오류 화면으로 통과시키지 않도록 alert 없음도 검사한다.

## P2: 알림 지원 상세 → 원래 공고
openFarmJob에서 notificationTarget을 해제해 공고 상세와 알림 대상이 동시에 활성화되지 않게 했다. 기존 회원·역할 검사 및 공고 API 조회 성공 이후의 콜백 흐름은 유지한다.
근로자 알림 App에 미읽음·이미 읽은 알림 두 경로의 회귀 테스트를 추가했다. 지원 상세에서 원래 공고 GET 성공 후 실제 공고 상세가 표시되고 이전 지원 상세는 제거되어야 한다. 추가 읽음 PUT·다른 쓰기 요청은 없어야 한다.

## P3: 목록형의 이전 날짜 표시
목록형 전환 시 date를 초기화하고 툴바 날짜 표시는 캘린더형에서만 사용한다. 홈 화면 테스트에 날짜 선택 → 목록형의 날짜 조건·문구 제거 → 캘린더 복귀의 선택 해제와 월 전체 검색 검사를 추가했다.

## 수정 후 정적 검사
- TypeScript --noEmit --incremental false --composite false: 통과.
- 변경 소스 2개 ESLint --no-cache: 통과.
- 변경 테스트 3개 node --check: 통과.
- git diff --check: 공백 오류 없음. LF→CRLF 예고 경고만 있음.
- 테스트·실제 DB·통합 테스트·커밋·푸시는 실행하지 않았다.
- codex/farm-notifications-home에서만 변경했다. 기존 HEAD 79c44d68 기준이며 스테이징은 변경하지 않았다.

## 재검증 권장
다음 3개 파일 전체:
- tests/farm-applicants-app.test.mjs
- tests/farm-worker-notifications-app.test.mjs
- tests/farm-home-tabs-screen.test.mjs

화면 전환 공통 콜백을 변경했으므로 여유가 있으면 tests/farm-home-tabs-app.test.mjs도 영향 범위로 재검증할 수 있다. 실제 DB·통합 테스트는 범위 밖이다.
