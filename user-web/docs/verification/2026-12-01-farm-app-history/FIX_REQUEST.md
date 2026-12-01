# FIX_REQUEST — APP-04 내 지원 내역 프런트 연결

- 작성일: 2026-12-01
- 작성자: Claude (독립 검증). 운영 코드는 수정하지 않았다.
- 기준: 브랜치 `codex/farm-history`, HEAD `bf9156b2ad90a5570c854ff46cab75e196a30001` 위의 미커밋 구현

## APP04-F01 — 약정 일급이 없으면 목록 카드 요약 생성 중 NullPointerException

| 항목 | 내용 |
|---|---|
| 심각도 | 낮음(잠재 결함). V1 스키마의 `work_assignment.agreed_daily_wage BIGINT NOT NULL`·`CHECK (agreed_daily_wage > 0)` 때문에 현재 DB 데이터로는 발생하지 않는다. 계약과 다른 매퍼 코드는 약정 일급을 nullable(`Long`)로 다룬다. |
| 파일·위치 | `farm-api/src/main/java/com/wonday/farm/application/service/ApplicationConditionMapper.java`의 `card(Row)`, `Long wage = agreed ? row.getAgreedDailyWage() : row.getDailyWage();` |
| 재현 테스트 | `ApplicationConditionMapperTest$KnownDefectAgreedWage.agreedWageMissing` (`@Tag("known-defect")`, unitTest에서 제외) |
| 재현 명령 | `./gradlew knownDefectTest --tests com.wonday.farm.application.service.ApplicationConditionMapperTest` (farm-api) |
| 실행 결과 | 1개 실행·1개 실패, `NullPointerException: Cannot invoke "java.lang.Long.longValue()" because the return value of "...Row.getAgreedDailyWage()" is null` (`java-known-defect-output.txt`) |

### 재현 순서
1. 확정 근무가 있는 조회 행(`assignmentId=700`)을 만든다.
2. `agreedDailyWage`만 null로 둔다(최신 모집 일급 `dailyWage=120000`은 있음).
3. `mapper.item(row)`를 호출한다.
4. 이 매퍼는 목록·과거 회차 응답 전체가 사용한다(`MyApplicationQueryService.list/history` → `mapper::item`).

### 기대 결과 (APP-04 구현 기준 "약정의 날짜·작업지·일급·시간·작업군 누락을 최신 값으로 채우지 않는다")
- 예외 없이 `cardSummary.source = "AGREED"`
- `dailyWage = null`
- `unavailableFields = ["dailyWage"]`
- `availability = "PARTIAL"`
- 최신 일급 120000으로 채우지 않음

### 실제 결과
- `NullPointerException`이 발생한다. API에서는 해당 페이지 전체가 500 `INTERNAL_SERVER_ERROR`가 되는 경로다(매퍼 단위로만 재현했다).

### 원인
- `row.getDailyWage()`의 반환형은 기본형 `long`(`MyApplicationQueryRepository.Row`)이다.
- 그래서 조건 연산식 `Long : long`의 결과형이 `long`으로 정해지고, 참 분기의 `Long` 값이 언박싱된다. 약정 일급이 null이면 대입 전에 NPE가 난다.
- 바로 아래의 `if (wage == null) missing.add("dailyWage")`는 약정 행에서는 도달하지 못한다.
- 같은 클래스의 상세 약정 변환(`row.getAgreedDailyWage()`를 그대로 전달)은 이 문제가 없다.

### 수정 제안
- 조건 연산식에서 언박싱이 일어나지 않게 한다. 예:
  ```java
  Long wage = agreed ? row.getAgreedDailyWage() : Long.valueOf(row.getDailyWage());
  ```
  또는 if/else로 분기한다.
- 수정 후 `knownDefectTest`로 위 재현 테스트가 통과하는지 확인한다. 그런 다음 `@Tag("known-defect")`를 제거하거나, 같은 단언을 일반 단위 테스트(`CardSummary.agreedMissingNotFilled`의 값 목록에 `agreedDailyWage` 추가)로 옮긴다.
- 재현 테스트의 단언은 약화하지 않는다.
