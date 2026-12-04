# PR #133 찜 mock 누락 수정 재검증

작업 폴더: C:\Users\HCB\.codex\worktrees\farm-application-withdrawal\wonday
브랜치: codex/farm-application-withdrawal

현재 폴더·브랜치·HEAD·스테이징·미커밋 상태를 기록하고 보존하세요. user-web/tests/farm-application-withdrawal-app.test.mjs 1개만 재검증하세요. 공통 beforeEach에 찜 건수 0과 공고 1의 미찜(version 0, null 시각) 응답만 추가했습니다. 예기치 않은 요청 검사와 기존 지원 취소·동일 요청·미확정·계정 변경 숨김·포커스 보호 기대가 그대로 통과해야 합니다.

FARM_TEST_VITE_CACHE_DIR는 이 폴더 내부 전용 임시 폴더로, 지원되는 FARM_TEST_VITE_CONFIG_LOADER는 runner로 지정하고 공유 node_modules 캐시를 수정하지 마세요. 전체 npm test·Java 테스트·통합·Playwright·실제 DB·서버·다른 worktree·커밋·푸시·스테이징 변경은 금지합니다. 운영 코드는 임의 수정하지 말고 결함을 보고하세요. 명령·종료 코드·테스트 수·실패/취소/생략 및 한계·전후 Git 상태를 새 검증 폴더에 기록하세요.
