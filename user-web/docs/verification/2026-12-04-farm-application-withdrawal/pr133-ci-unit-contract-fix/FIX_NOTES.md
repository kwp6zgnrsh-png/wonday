# PR #133 기존 단위 테스트 계약 갱신

- CI 기준 커밋: 507762c26dffd780dcbc414d627ad9993348db6e. compileTestJava는 통과했고 unitTest 4402개 중 4개가 실패했습니다.
- ApplicationEntityTest: 허용 변경 메서드 집합에 새 withdrawByWorker를 추가했습니다. 정확한 집합 비교는 유지합니다.
- MyApplicationsDemoPageTest: WORKER 전용 GET의 기존 목록·상세·history와 새 withdrawal을 함께 검증합니다. demo 프로필 한정·CSRF 예외 제외·403 JSON·의도하지 않은 경로 거절은 유지합니다.
- WorkSelectionDemoPageTest: 조건 재확인과 지원 취소가 같은 WORKER POST 규칙에 속하는 현 선언을 검증합니다. 선정 EMPLOYER·demo 역할 제한·permitAll 금지 검사는 유지합니다.
- WorkApplicantRepositoryDeclarationTest: WITHDRAWN의 NOT_SELECTED + WORKER_WITHDRAWN 조합 및 일반 NOT_SELECTED의 취소 사유 제외를 명시적으로 검사합니다. 현재 회차·고용주 범위·정렬·커서 경계·limit 단언은 유지합니다.
- 운영 코드·테스트 개수·기존 보안 기대값을 약화하지 않았습니다. 새 GET·POST 역할 선언 및 SQL 문자열은 현재 소스와 정적으로 대조했습니다. 공백 검사 통과.
- 테스트·컴파일·실제 DB·통합 테스트는 이번 수정 뒤 실행하지 않았습니다. 커밋·푸시·스테이징·다른 worktree 변경도 하지 않았습니다.
- 다음 검증 범위: 위 Java 단위 테스트 4개 및 필요한 테스트 컴파일. 실제 DB나 통합 테스트 실행은 제외합니다.
