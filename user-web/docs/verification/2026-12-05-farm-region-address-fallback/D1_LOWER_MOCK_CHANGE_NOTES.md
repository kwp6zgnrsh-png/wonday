# P3·CI 재검증 D-1 반환 대역 수정 (2026-12-05)

## 확인한 실패

[p3-ci-recheck 보고서](p3-ci-recheck/RECHECK_REPORT.md)와 실패 로그를 대조했다.
영향 테스트 120건 중 4건, farm-api 전체 4,241건 중 같은 4건이 JobPostingSearchRulesTest의 Criteria 생성 단계에서 실패했다.
HibernateCriteriaBuilder.lower()의 실제 반환 타입은 JpaFunction인데 Expression 대역을 반환하도록 스텁하여 WrongTypeOfReturnValue가 발생했다.
Java 컴파일과 user-web 6,504건·lint·타입 검사·build는 통과한 기록이다.

## 변경

- JobPostingSearchRulesTest.Criteria.lowered의 선언과 Mockito 대역을 JpaFunction<String>에 맞췄다.
- lower 스텁·locate 검증·지역 OR 2회·두 코드 null·기존 일정 조건 검증은 그대로 유지한다.
- WorkerHomeCalendarTest의 이전 보완 줄 들여쓰기를 주변 탭 스타일에 맞췄다. 단언과 동작은 변경하지 않았다.
- 제품 코드·통합 테스트·웹 코드는 변경하지 않았다.
- 기존 실패 보고서와 로그는 보존했다.

## 다음 검증

수정 후 테스트·컴파일은 실행하지 않았다.
JobPostingSearchRulesTest를 포함한 영향 5클래스와 farm-api 전체 단위 테스트를 재검증해야 한다.
푸시 전 user-web 전체 테스트·lint·build도 요청한 검증 범위에 포함한다.
실제 DB·통합 테스트·다른 worktree·스테이징·커밋·푸시는 실행하지 않는다.
이전 실패/통과 기록을 이번 D-1 수정 후 결과로 간주하지 않는다.
