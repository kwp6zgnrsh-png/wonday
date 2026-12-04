PR #140 최신 조건 비교·늦은 세션 응답 수정 재검증을 맡아줘.
작업 폴더: C:\Users\HCB\.codex\worktrees\farm-preferences\wonday
브랜치: codex/farm-preferences
main 59461f9 병합 커밋 대기 상태다. MERGE_HEAD·스테이징·인덱스를 전후 기록하고 유지해줘. 병합 완료·취소·git add 금지.
타입·린트와 farm-preferences-hook.test.mjs·farm-preferences-screen.test.mjs·farm-preferences-app.test.mjs 세 파일만 단위 재검증해줘.
409 → 같은 개수의 다른 최신 지역·품목·작업군 GET → 최신 값과 원래 초안 동시 표시 → 체크 전 추가 PUT 없음 → 체크 후 최신 버전 저장을 확인해줘. 선택지 실패에도 코드가 표시되는지 정적으로 대조해줘.
세션 응답 지연 → visible 상태 blur → 늦은 성공에도 숨김·맞춤 조회 없음 → focus 후 새 확인 대기 → 새 확인 성공 후에만 복구를 확인해줘. blur 중 진행 PUT 유지와 실제 이탈 중단, 초안·이전 성공·미확정·계정 변경 숨김은 유지해줘.
FARM_TEST_VITE_CACHE_DIR는 이 worktree 임시 폴더, FARM_TEST_VITE_CONFIG_LOADER=runner로 설정하고 공유 캐시를 바꾸지 마. 명령·종료코드·테스트 수·한계를 새 검증 폴더에 기록해줘.
다른 worktree·DB·통합 테스트·커밋·푸시·스테이징 변경 금지.
