PR #139 이력서 재확인 성공 동작을 재검증해줘.
작업 폴더: C:\Users\HCB\.codex\worktrees\farm-resume\wonday
브랜치: codex/farm-resume
현재 HEAD·상태·인덱스를 기록하고 미커밋 수정을 보존해줘.
타입·린트와 farm-resume-screen.test.mjs·farm-resume-app.test.mjs 두 파일만 단위 재검증해줘. PUT 미확정 후 열린 편집기에서 retry 성공 → 접힘·키보드 포커스 복원, 대기 중 외부 포커스 유지, 실패 시 초안 유지, 닫고 재진입·숨김·세션 차단·언마운트 뒤 늦은 성공 차단을 확인해줘. 성공 상태 반영으로 재확인 버튼이 먼저 DOM에서 제거되는 순서도 확인해줘. 이전 성공·미확정·계정 변경 시 숨김 기대값은 유지해줘.
V20 배포 지적은 PR #133 선행 병합 및 main 통합 전까지 미해결로 기록해줘. DB·Flyway를 실행하거나 다른 브랜치를 병합하지 마.
FARM_TEST_VITE_CACHE_DIR는 이 worktree 임시 폴더, FARM_TEST_VITE_CONFIG_LOADER=runner로 설정하고 공유 캐시를 변경하지 마.
명령·종료코드·테스트 수·한계를 새 검증 폴더에 기록해줘. 다른 worktree·DB·통합 테스트·커밋·푸시·스테이징 변경 금지.
