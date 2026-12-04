# PR #133 이후 main 통합 (2026-12-04)

- 작업 폴더: C:/Users/HCB/.codex/worktrees/farm-resume/wonday
- 브랜치: codex/farm-resume
- HEAD d886384, 병합 대상 origin/main e8aa46f (PR #133 병합)
- git merge --no-commit --no-ff로 통합. FlywayMigrationTests.java의 충돌을 양쪽 검사 보존 방식으로 해결했다.
- V1~V21 총 21개 / V3 이후 18개 / V19 이후 V20→V21 2개 기대값.
- 기존 V18 지역·V19 찜·V20 지원 취소 사유·V21 이력서 스키마와 기존 자료 보존 검사를 유지했다.
- V19부터 순차 적용하는 통합 테스트 소스 추가, 실제 실행 없음.
- 미커밋 FarmServerResume.tsx·farm-resume-screen.test.mjs 및 pr139-review-fixes·pr139-retry-recheck 검증 기록을 보존했다.
- 기존 PR139 재검증 보고서는 병합 전 결과이며 P139-1 결함이 보고돼 있다. 이번 작업은 main 통합·마이그레이션 기대값 범위로 해당 결함을 수정했다고 간주하지 않는다.
- 테스트·컴파일·DB·Flyway·커밋·푸시는 실행하지 않았다. 병합 커밋 대기 상태로 유지한다.
