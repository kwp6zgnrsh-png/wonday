# W-1~W-5 수정 기록
- W-1: CHECK의 기존 사유를 보존하고 WORKER_WITHDRAWN을 허용하는 V20 및 Flyway 통합 테스트 소스를 보완했다.
- W-2: 취소 불가 응답의 legacy timeZone null을 허용한다. 취소 가능 응답의 null은 계속 거절한다.
- W-3: POST 거절 뒤 최신 상세 조회 버튼을 제공한다.
- W-4: 실패 뒤 패널 초점을 복원하되 사용자가 밖으로 옮긴 초점은 유지한다.
- W-5: 부모 상세 조회가 성공하면 이전 준비 조회 오류를 정리한다.
- 재현 검사를 회귀 검사로 명시하고 외부 포커스 유지 검사를 추가했다.

정적 확인: 프런트 TypeScript·변경 소스 ESLint 및 서버 compileTestJava 통과. 테스트·실제 DB 미실행. 수정 후 통과로 간주하지 않는다.
다음 검증: ApplicationWithdrawalServiceTest·ApplicationWithdrawalApiTest 및 withdrawal API·화면·App 단위 테스트. FlywayMigrationTests는 컴파일·정적 확인만 한다.
배포 전 검색 V18 → 찜 V19 → 지원 취소 V20 순서를 조율해야 한다. 이 브랜치에 없는 V18·V19를 병합한 뒤 Flyway 파일 목록과 기대 개수를 맞춘다. V20을 운영에 먼저 적용하지 않는다.