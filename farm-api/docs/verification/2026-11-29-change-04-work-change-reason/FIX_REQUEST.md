# CHANGE-04 수정 요청

- 작성: 2026-11-29, 독립 검증 (Claude)
- 대상 브랜치: `work-change-reason` (HEAD `02dcbcb` + 미커밋 CHANGE-04 변경)
- 운영 코드는 검증자가 수정하지 않았다. 아래 실패 테스트는 기대값을 낮추거나 비활성화하지 않고 그대로 두었다.

## D-1. 시연 준비가 "건수만 맞고 사례가 빠진" 결과를 성공으로 반환함 (심각도: 낮음, farm-demo 한정)

### 위치

`src/main/java/com/wonday/farm/demo/changereason/DemoWorkChangeReasonFixtureService.java`의 `response(...)`. 행을 사례로 분류한 뒤 `rows.size() != TYPES.size()`만 검사한다.

### 현상

조회 행이 3건이어도 같은 사례가 두 번 나오고 다른 사례가 빠지면 503이 아니라 준비 성공(201/200)을 반환한다. 예를 들어 CANCELLED 2건과 NO_CHANGE 1건이면 EARLY_ENDED가 없는데도 성공이다.

- 응답의 `cases`에는 "취소 기록" 행이 두 번 나오고 "과거 조기 종료" 행은 없다.
- 화면(`farm-work-change-reason.html`)도 `cases`가 비어 있지 않은지만 확인한다. 그래서 그대로 "새 공고 생성/기존 공고 재사용"으로 표시한다.
- 요청서의 확인 항목 "누락된 사례를 준비 성공으로 반환하지 않는지"에 어긋난다.

### 발생 가능성 (확인 범위)

- `DemoWorkChangeReasonRepository.findCases`는 공고·고용주·근로자·표식으로 거른다. `application.is_current`나 회차로는 거르지 않는다.
- V12 마이그레이션은 `uq_application_schedule_worker`를 제거하고 `(work_schedule_id, worker_id, application_round)` 유니크로 바꿨다. 그래서 DB 제약상으로는 같은 근로자가 같은 일정에 회차별 지원·확정 근무를 둘 이상 가질 수 있다.
- 실제 업무 흐름(취소 후 재지원·재선정 등)으로 이 시연 공고에 그런 행이 생길 수 있는지는 확인하지 않았다. mock 단위 테스트로 방어 로직의 빈틈만 확인했다.

### 실패 테스트

- 클래스: `com.wonday.farm.demo.changereason.DemoWorkChangeReasonFixtureServiceTest`
- 테스트: `duplicatedCaseWithMissingOneIs503` ("한 사례가 빠지고 다른 사례가 중복된 3건도 503")
- 실패: `java.lang.AssertionError: Expecting code to raise a throwable.` (`DemoWorkChangeReasonFixtureServiceTest.java:145`, `unavailable(...)` 도우미의 `assertThatThrownBy`)
- 입력: 근무 7001(CANCELLED 날짜, 변경 CANCELLED), 근무 7004(CANCELLED 날짜, 변경 없음), 근무 7003(NO_CHANGE 날짜)
- 기대: 503 `SERVICE_UNAVAILABLE`
- 실제: 예외 없이 `FixtureResponse` 반환

### 수정 제안

- 분류한 사례 집합이 `TYPES`와 정확히 같고 각 사례가 한 번씩만 있는지 검사한다. 예를 들어 다음 중 하나를 쓴다.
  - `rows.stream().map(FixtureCase::scenario).distinct().count() != TYPES.size()`
  - 사례별 개수 Map 검사
  - 조건을 만족하지 않으면 `WorkChangeReasonException.unavailable()`
- 필요하면 `findCases`가 현재 회차(`app.is_current`)만 읽도록 하는 것도 검토한다. 다만 기존 사례 재사용 정책에 영향이 없는지 확인이 필요하다.
- 화면에서도 `cases.length === 3`과 세 scenario가 모두 있는지 확인하면 이중 방어가 된다(선택 사항).

### 재검증 방법

```
.\gradlew.bat unitTest --tests "com.wonday.farm.demo.changereason.DemoWorkChangeReasonFixtureServiceTest" --console=plain
```

13개 모두 통과해야 한다. 기존 `missingCasesAre503`(2건·0건·매핑 불가 날짜)과 `classifiesByDate`(순서 무관 분류)도 계속 통과해야 한다.
