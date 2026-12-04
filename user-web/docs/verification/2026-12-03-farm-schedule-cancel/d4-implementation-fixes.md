# D-4 수정 (재검증 전)

2026-12-03, codex/farm-schedule-cancel.

기존 d3-o3-recheck/RECHECK_REPORT.md와 로그, D-3·O-3의 성공 기록은 수정하지 않았다.

D-4는 문자열 안내를 저장해 두어 재조회 뒤 버튼과 어긋나는 문제다.
직접 최신 조회로 얻은 preview와 그 조회를 시작한 부모 스냅샷을 보관한다.
부모의 공고 또는 서버 조회 시각이 새로 반영되면 새 부모 스냅샷을 사용한다.
안내·차단 이유·버튼 활성화는 동일한 scheduleCancellationGuidance/Blocked 판정을 사용한다.

최초 성공·미확정·요청 본문·관찰된 REMOVED 상태는 훅의 기존 기록을 유지한다.
부모 재조회·단순 세션 확인이 전송 중 POST를 중단하는 경로는 추가하지 않았다.
계정·역할 변경 숨김과 이탈 시 중단, 모달 소유권·포커스는 유지한다.

회귀 테스트:
기존 실패 4건을 [회귀 D-4]로 표시하되 기대값은 그대로다.
공고 내용이 같고 서버 조회 시각만 시작 이후로 변하는 경우를 1건 추가했다.

정적 확인: 전체 앱 tsc --noEmit --incremental false, 변경 패널 ESLint --no-cache,
화면 테스트 node --check 및 git diff --check 통과.
단위 테스트는 실행하지 않았다. 실제 DB·통합 테스트·스테이징·커밋·푸시 없음.

다음 재검증은 farm-schedule-cancellation-screen.test.mjs 및
farm-schedule-cancellation-app.test.mjs 두 파일만 대상으로 한다.
