# P140-1 검증 후 최신 main 통합 (2026-12-04)

## 사전 재검증
p140-1-recheck의 보고서와 실제 로그를 대조했다. 훅 47/47, 화면 36/36, 실패·취소·생략·todo 0, 새 결함 없음. 이 결과는 이번 최신 main 통합 전 기준이다.

## 통합 상태
- 작업 폴더 C:/Users/HCB/.codex/worktrees/farm-preferences/wonday
- 브랜치 codex/farm-preferences, HEAD 36021f9 유지
- 이전 main 59461f9 병합 대기에서 PR #139 포함 main 27becf4 병합 대기로 갱신
- 커밋·푸시·병합 완료 없이 기존 스테이징을 유지하면서 최신 main 변경분만 git apply --3way --index로 통합했다.
- README와 FarmProfileJobs의 충돌을 양쪽 기능 보존 방식으로 해결했다. MY 이력서·맞춤 설정의 두 props 및 App 연결이 함께 남아 있다.
- FlywayMigrationTests는 최신 main의 V20·V21 검사와 V22 맞춤 설정 검사 모두를 보존했다.
- 실제 파일은 V1~V22 연속 22개. 신규 DB 22 / V3 이후 19 / V19 이후 3 / V21 이후 1 기대값.
- V18 기존 지역·좌표 보존, V19 찜, V20 사유 CHECK, V21 이력서 스키마·빈 테이블, V22 스키마·빈 테이블 검사를 유지했다.
- 기존 P140-1 소스·훅/화면 테스트 4개가 통합 전 백업과 바이트 단위 동일함을 확인했다. 검증 기록은 삭제/수정하지 않았다.
- 원본 인덱스·미커밋 파일·병합 메타데이터 백업: C:/Users/HCB/AppData/Local/Temp/codex-preferences-main-preserve-Tw82S7

## 검사와 한계
최신 통합 후 프런트 타입 검사, 변경 테스트 두 파일의 문법 검사, git diff --check 및 --cached --check 통과. 미해결 충돌·운영 코드 충돌 표식 없음. Java 컴파일·단위 테스트·통합 테스트·DB·Flyway·실제 브라우저는 이번 작업에서 실행하지 않았다. 다른 worktree는 수정하지 않았다.

자동 승인 검토가 일괄 read-tree 덮어쓰기 방식을 거절했으며 해당 작업은 실행되지 않았다. 이후 전체 초기화 대신 변경분 3방향 병합으로 완료했다.
