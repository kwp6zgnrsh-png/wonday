# 알림·홈 탭 단위 검증 결함 수정

## 확인한 결과

- 고용주 알림: 신규 Java 43/43, 기존 지원 서비스 48/48. 프런트 98개 중 96개 통과, N-1 재현 2개 실패.
- 근로자 홈: Java 85/85, 신규 프런트 65/65. 기존 App 3개 파일에서 5개 실패(H-1·H-2 및 로그인 요청 수 기대값).
- 근로자 알림: 신규 Java 32/32. 프런트 최종 API 41/41·훅 22/23·화면 12/12·App 9/9. 같은 N-1 재현 1개 실패. 기존 서비스 522개 중 의존성 선언 검사 E-1 한 건 실패.
- 각 보고서와 최종 로그를 확인한 수정 전 결과다. 수정 후 통과 결과로 사용하지 않는다.

## 수정

- N-1: 알림 effect가 백그라운드 조회를 생략하더라도 focus·pageshow·visibilitychange 복귀 리스너를 등록한다. 일반 blur는 읽음 PUT을 유지하고 숨김 중 성공의 자동 이동은 막는다. 실제 이탈·회원/역할 변경 중단과 성공·미확정 보존은 유지한다.
- H-1: 기존 새로고침 아이콘·목록 툴바·보기 아이콘·조회 건수 배치를 복원한다. 현재 조건 목록과 캘린더를 갱신하고 App에 찜 상태·건수 갱신도 요청한다. 기본 목록을 중복 갱신하지 않는다.
- H-2: 실제 blur·pagehide·탭 숨김 뒤에는 정보를 가리고 복귀 확인 전까지 유지한다. 이탈 없는 focus는 같은 조회 세대에서 재검증하고 대기·일시 오류에서는 기존 홈을 유지한다. 401/403·회원/역할 변경이 확인되면 숨긴다. 실제 blur가 발생하면 진행 중 세션 검사 결과를 무효화한다.
- 홈 O-1: farm-login-app의 엄격한 인증 호출 수 계산에 초기 홈 확인 1회를 추가한다. 역할 격리·기존 요청 순서 검사는 유지한다.
- 근로자 알림 E-1: WorkCompletionServiceTest의 정확한 허용 필드 집합에 NotificationWriter만 추가한다. 보험 피드 및 다른 임의 의존성은 허용하지 않는다.

## 회귀 테스트

- 고용주·근로자 notifications-hook의 기존 N-1 재현 검사를 회귀 이름으로 명시하고, 숨김 중 refresh에도 자료가 보이지 않으며 focus 후 GET·성공 복구와 PUT 1회를 확인하도록 보강했다.
- home-tabs-screen: H-2의 대기/500 유지, 복구, 401/403/다른 회원 숨김, 실제 blur 뒤 늦은 성공 차단 검사를 추가했다.
- home-tabs-app: 기존 툴바 배치와 새로고침의 목록·찜 건수 재조회 검사를 추가했다.
- 새 홈 화면 테스트의 새로고침 선택자를 복원한 아이콘의 aria-label에 맞췄다. 기존 검증 목적·예상 밖 요청 검사를 유지한다.

## 정적 검사 및 상태

- TypeScript noEmit, incremental false, composite false: 종료 코드 0.
- 변경 TS/TSX 3개 ESLint --no-cache: 종료 코드 0.
- 수정한 mjs 5개 node --check: 종료 코드 0.
- 테스트·실제 DB·통합 테스트·설치·커밋·푸시 실행 없음.
- codex/farm-notifications-home, HEAD fa3156f0, MERGE_HEAD ff38ff5c의 병합 대기 상태 보존. 기존 스테이징에 변경을 추가하지 않았다.
- 원래 검증 보고서는 수정하지 않았다. 다른 worktree는 수정하지 않았다.

## 재검증 범위 권장

1. 알림: farm-employer-notifications-hook/app, farm-worker-notifications-hook/app 테스트.
2. 홈: farm-home-tabs-screen/app, farm-job-list-app, farm-favorites-app, farm-login-app 테스트.
3. Java: WorkCompletionServiceTest 한 클래스(컴파일 포함).
4. 마이그레이션 V20~V23은 변경 없음. 실제 DB·통합 테스트 실행 금지.
