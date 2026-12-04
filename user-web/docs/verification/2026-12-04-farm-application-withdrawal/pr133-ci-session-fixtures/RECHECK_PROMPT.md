PR #133 CI 중단 구간의 찜 App 모의 수정 내용을 재검증해줘.

작업 폴더: C:\Users\HCB\.codex\worktrees\farm-application-withdrawal\wonday
브랜치: codex/farm-application-withdrawal
기존 미커밋 수정·인덱스·HEAD를 전후 기록하고 유지해줘.

검증 범위는 다음 2개만이며 각각 별도 프로세스로 실행해줘:
- user-web/tests/farm-favorites-app.test.mjs
- user-web/tests/farm-application-withdrawal-app.test.mjs

focus 때 지원 취소·찜 훅이 같은 서버 세션 상태를 읽고 로그아웃·다른 회원·역할 변경이면 기존 찜·농업 자료가 숨겨지는지 확인해줘. 일시 500에서는 기존 본문과 진행 요청을 유지하되 찜 조작은 차단되고 정상 세션 복구 버튼으로 다시 사용 가능한지 확인해줘. 포커스·미확정·키·본문·이전 성공 보존과 예상 밖 요청 검사는 약화하지 마.
DOM 비교는 기대 참조를 바꾸지 않고 assert.ok(actual===expected 또는 !==)로 진단만 작게 만든 것인지 대조해줘.

FARM_TEST_VITE_CACHE_DIR를 이 worktree 임시 폴더로, FARM_TEST_VITE_CONFIG_LOADER=runner로 지정해줘. 공유 .vite 캐시는 건드리지 마. 테스트별 진행이 멈추면 마지막 테스트와 프로세스 오류를 보존하고, 원인을 확인하지 않은 채 통과로 기록하지 마.
명령·종료코드·실행 수·실패·취소·생략 및 한계를 새 검증 폴더에 기록해줘.

다른 worktree·실제 DB·통합 테스트·전체 npm test·커밋·푸시·스테이징 변경 금지. CI를 임의로 재실행하거나 설정 제한 시간을 늘리지 마.
