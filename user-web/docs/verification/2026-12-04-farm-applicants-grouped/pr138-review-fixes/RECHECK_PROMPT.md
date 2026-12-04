PR #138 페이지 경계 수정 재검증을 맡아줘.
작업 폴더: C:\Users\HCB\.codex\worktrees\farm-applicants-grouped\wonday
브랜치: codex/farm-applicants-grouped
먼저 브랜치·HEAD·상태를 기록하고 기존 미커밋 수정을 보존해줘.
Java 컴파일과 PostingApplicantGroupRepositoryDeclarationTest·PostingApplicantGroupServiceTest 두 클래스만 단위 재검증해줘. 최초 지원 번호 집계는 과거 회차까지, 상태 필터·날짜는 현재 회차만 적용되는지 확인해줘.
PostingApplicantGroupPagingIntegrationTest는 소스·컴파일만 확인하고 실행하지 마. 첫 페이지 후 같은 근로자의 회차 교체에도 다음 페이지에서 중복·누락이 없는 시나리오가 실제 저장소 SQL을 사용하는지 정적으로 대조해줘. 실제 DB 미실행 한계를 명시해줘.
기존 검사를 약화하거나 실패를 기대하도록 바꾸지 말고, 결과·명령·종료코드를 새 검증 폴더에 기록해줘.
다른 worktree·DB·통합 테스트 실행·커밋·푸시·스테이징 변경은 하지 마.
