# 맞춤 D-5 초점 예약 수정 재검증

작업 폴더: C:\Users\HCB\.codex\worktrees\farm-preferences\wonday
브랜치: codex/farm-preferences
현재 HEAD fa3156f0, 병합 진행 상태 없음, 스테이징 0개인 미커밋 작업입니다. 먼저 실제 폴더·브랜치·HEAD·MERGE_HEAD·인덱스·미커밋 상태를 확인·기록하고 보존하세요. 예상과 다르면 임의 전환·병합하지 말고 보고하세요.

실행할 파일 1개:
C:\Users\HCB\.codex\worktrees\farm-preferences\wonday\user-web\tests\farm-preferences-screen.test.mjs
user-web 폴더에서 node --test tests/farm-preferences-screen.test.mjs만 실행하세요.

수정: FarmServerPreferences.tsx의 초점 예약 정리에 document visibilitychange를 추가하고 hidden일 때만 예약을 버립니다. 기존 K5 재현을 [회귀 D-5]로 정식 파일에 옮겼습니다.

필수 확인:
1. 최초 키보드 진입은 세션·조회가 끝날 때 폼 안으로 이동.
2. blur/pagehide 없이 visibilitychange hidden→visible만 발생해도 이전 예약은 폐기되어 초점 이동이 없어야 함.
3. 숨김 중 늦은 조회가 완료돼도 복귀 후 사용자가 옮긴 초점을 빼앗지 않음.
4. 기존 외부 초점 이동·blur·pagehide·세션 차단·언마운트 보호 유지.
5. 기존 초안·이전 성공·미확정 표시 및 저장 차단·계정 변경 정보 숨김 화면 기대 유지.
6. 맞춤 목록 자체의 정상 페이지 조작과 빈 조건/조회 실패 구분도 이 파일의 기존 검사대로 유지.

기존 기대를 약화하거나 검사 삭제/생략으로 통과시키지 말고 운영 코드를 임의 수정하지 마세요. 결함은 재현과 근거로 보고하세요. 화면의 모의 범위만 검증하며 실제 훅·API·브라우저 계정 변경까지 검증했다고 적지 마세요.

지원되는 FARM_TEST_VITE_CACHE_DIR는 이 폴더 내부 전용 임시 경로로, FARM_TEST_VITE_CONFIG_LOADER는 runner로 지정하세요. 공유 node_modules·.vite·.vite-temp를 수정하지 마세요.

금지: 다른 테스트·전체 npm test·Java 테스트·통합/Playwright·실제 DB·MySQL·Flyway·실제 서버·외부 API·다른 worktree(이력서·지원자별·알림/홈 포함) 수정·브랜치 전환·병합·커밋·푸시·스테이징 변경.

새 기록: user-web/docs/verification/2026-12-04-farm-preferences/d5-recheck
명령·종료 코드·실제 테스트 수·통과/실패/취소/생략·검증 한계·변경 파일·전후 Git 상태를 기록하고 기존 보고서는 보존하세요. 과거 결과나 반복 실행 결과를 합산하지 마세요.
