# 맞춤 설정 main 통합 (2026-12-04)

- 작업 폴더: C:/Users/HCB/.codex/worktrees/farm-preferences/wonday
- 브랜치: codex/farm-preferences
- 시작 HEAD: 36021f9 (사용자가 커밋·푸시한 맞춤 설정)
- 병합 대상: origin/main 59461f9
- git merge --no-commit --no-ff로 통합. 자동 병합 성공, 미해결 충돌 없음. 병합 커밋 대기 상태를 유지한다.
- 맞춤 설정 API·MY 편집기·맞춤 목록·D-1~D-5 소스 연결을 정적으로 확인했다.
- 실제 농업 마이그레이션 파일: V1~V19 + V22, 총 20개. main에 V20·V21은 아직 없다.
- FlywayMigrationTests의 두 경로 기대값 20/17 및 버전 목록은 실제 파일과 일치하여 유지했다. 향후 V20만 통합하면 21/18, V20·V21 모두면 22/19라는 주석·문서를 보완했다. 기존 V18·V19·V22 검사도 유지한다.
- 다른 worktree의 파일은 복사·수정하지 않았다.
- 병합 후 테스트·컴파일·DB·Flyway 실행·커밋·푸시는 하지 않았다. 기존 통과 보고서를 병합 후 결과로 재사용하지 않는다.
