# I-1 main 통합 후 App 준비 보완 (2026-12-04)

- farm-preferences-app.test.mjs: MY가 함께 조회하는 GET /api/farm/me/resume에 미등록 이력서·version 0 응답을 추가했다.
- farm-resume-app.test.mjs: GET /api/farm/me/job-preferences에 미등록 조건·version 0, GET /api/farm/job-search/options에 빈 선택지 응답을 추가했다.
- latest-main-recheck/repro에서 통과한 사본의 동일한 mock 본문을 원본 두 파일에 반영했다. 검증 기록과 원본 재현 사본은 변경하지 않았다.
- afterEach의 예상 밖 요청 검사, 배경 요청 필터, 테스트 이름·기대값·검증 목적은 변경하지 않았다. 운영 코드도 변경하지 않았다.
- HEAD 36021f9 / MERGE_HEAD 27becf4 병합 대기와 인덱스를 유지했다. 테스트·DB·커밋·푸시·스테이징 변경 미실행. 다른 worktree 미수정.
- node --check 두 파일과 git diff --check를 확인했다. 사본의 이전 통과 결과를 수정 후 원본의 테스트 통과로 간주하지 않는다.
