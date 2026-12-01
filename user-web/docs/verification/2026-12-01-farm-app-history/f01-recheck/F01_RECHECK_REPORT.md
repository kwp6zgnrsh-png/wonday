# APP04-F01 수정 후 ApplicationConditionMapperTest 재검증

- 검증일: 2026-12-01
- 검증자: Claude (독립 검증, 운영 코드·테스트 미수정)
- 결론: **`ApplicationConditionMapperTest` 62개 실행·62개 성공·실패 0·제외 0(종료 코드 0). APP04-F01 회귀 테스트가 일반 `unitTest`에서 실행되어 통과했다.**
- 이 결과는 매퍼 단위 테스트 범위의 확인이다. 현재 DB 스키마(`agreed_daily_wage BIGINT NOT NULL`)에서는 약정 일급 null이 생기지 않으므로, 이 재현은 실제 DB 장애가 아니다.

## 1. 작업 위치

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\Desktop\wonday` |
| 실행 폴더 | `C:\Users\HCB\Desktop\wonday\farm-api` |
| 브랜치 | `codex/farm-history` (예상과 같음) |
| 기준 HEAD | `bf9156b2ad90a5570c854ff46cab75e196a30001` |
| 검증 대상 | HEAD 위의 미커밋 APP-04 구현 + APP04-F01 수정 |
| 스테이징 | 없음 |

- 미커밋·미추적 상태는 그대로 두었고, 브랜치 전환·git add·커밋·푸시는 하지 않았다.
- 급여 계좌 worktree(`C:\Users\HCB\.codex\worktrees\farm-salary-account\wonday`)와 `.env`는 열지 않았다.

## 2. 확인한 수정 내용 (소스 확인)

- **운영 코드** `ApplicationConditionMapper.card()`:
  - 수정 후: `Long wage = agreed ? row.getAgreedDailyWage() : Long.valueOf(row.getDailyWage());`
  - 두 분기가 모두 `Long`이라 언박싱이 일어나지 않는다. 바로 아래 `if (wage == null) missing.add("dailyWage")`가 약정 행에도 적용된다.
  - 약정 분기는 `row.getAgreedDailyWage()` 그대로이며, 최신 모집 일급으로 대체하는 코드는 없다.
- **테스트** `ApplicationConditionMapperTest`:
  - 중첩 클래스가 `KnownDefectAgreedWage` → `AgreedWageRegression`으로 바뀌었다. DisplayName은 `[APP04-F01 회귀] 약정 일급 누락 시 카드 요약`이다.
  - `@Tag("known-defect")`가 제거됐다. 파일에 `known-defect`·`KnownDefect` 문자열은 0건이다.
  - 재현 단언 4개는 수정 전과 같다: `source = AGREED`, `dailyWage = null`, `unavailableFields`가 정확히 `["dailyWage"]`, `availability = PARTIAL`.

## 3. 실행 명령과 결과

```
cd C:\Users\HCB\Desktop\wonday\farm-api
./gradlew unitTest --tests com.wonday.farm.application.service.ApplicationConditionMapperTest --rerun --console=plain
```

- 요청서의 PowerShell 예시(`.\gradlew.bat ...`)와 같은 태스크·필터를 Git Bash의 `./gradlew`로 실행했다. JDK는 21(IntelliJ 번들 `jdk-21.0.12.1+1`)이다.
- 증거: `java-run1-command.txt`(브랜치·HEAD·시각·종료 코드), `java-run1-output.txt`(전체 로그). 종료 코드 0, `BUILD SUCCESSFUL`.
- 자동 컴파일 외에 다른 테스트 클래스는 실행하지 않았다.
  - `build/test-results/unitTest/`에는 이 클래스의 XML 8개만 생성됐다. 요약은 `unitTest-xml-summary.txt`에 있다.
- knownDefectTest·integrationTest·fullTest·전체 test·프런트 테스트는 실행하지 않았다.

| 중첩 그룹 | 실행 | 성공 | 실패 | 제외 |
|---|---:|---:|---:|---:|
| (클래스 최상위) | 1 | 1 | 0 | 0 |
| `Item` 목록 항목 | 14 | 14 | 0 | 0 |
| `Applied` 지원 당시 조건 선택 | 10 | 10 | 0 | 0 |
| `Agreed` 확정 약정 | 7 | 7 | 0 | 0 |
| `BreakAndZone` 휴게·시간대 | 10 | 10 | 0 | 0 |
| `Codes` 코드 이름 | 2 | 2 | 0 | 0 |
| `CardSummary` 목록 카드 요약 | 17 | 17 | 0 | 0 |
| `AgreedWageRegression` [APP04-F01 회귀] | 1 | 1 | 0 | 0 |
| **합계** | **62** | **62** | **0** | **0** |

예상 개수 62개(기존 일반 61개 + 회귀 1개)와 실제 실행 개수가 같다. 제외·건너뜀은 없다.

## 4. 회귀 테스트가 일반 unitTest에서 실행됐다는 근거

- **XML:** `unitTest` 태스크 결과 폴더에 `TEST-com.wonday.farm.application.service.ApplicationConditionMapperTest$AgreedWageRegression.xml`이 생성됐다(사본: `unitTest-AgreedWageRegression.xml`).
  - `tests="1" skipped="0" failures="0" errors="0"`
  - testcase 이름: `약정 일급 null → NPE 없이 cardSummary.dailyWage=null·unavailableFields=[dailyWage]·PARTIAL, 최신 일급(120000)으로 채우지 않음`
- **태스크 설정:** `unitTest`는 `excludeTags 'integration', 'known-defect'`로 설정돼 있다. 이 테스트가 실행됐다는 것은 known-defect 태그가 더는 붙어 있지 않다는 뜻이다.
- **로그:** 실행한 태스크는 `:unitTest`이고 knownDefectTest는 실행하지 않았다.

## 5. 수정 전·후 구분

| 구분 | 실행 | 대상 | 결과 | 기록 |
|---|---|---|---|---|
| 수정 전 (이전 검증) | `knownDefectTest --tests ...ApplicationConditionMapperTest` | `KnownDefectAgreedWage.agreedWageMissing` (known-defect) | 1개 중 1개 실패, `NullPointerException`(`getAgreedDailyWage()` null 언박싱), 종료 코드 1 | `../java-known-defect-output.txt` (덮어쓰지 않음) |
| 수정 후 (이번) | `unitTest --tests ...ApplicationConditionMapperTest --rerun` | `AgreedWageRegression.agreedWageMissing` (일반 단위) | 통과. 클래스 전체 62/62, 종료 코드 0 | `java-run1-output.txt`, `unitTest-AgreedWageRegression.xml` |

통과한 단언 기준으로 확인된 동작:
- 약정 일급 null에서 NPE가 발생하지 않는다.
- `cardSummary.source`는 `AGREED`이고 `dailyWage`는 null이다. 최신 모집 일급 120000으로 보완하지 않는다.
- `unavailableFields`는 정확히 `["dailyWage"]`이고 `availability`는 `PARTIAL`이다.

같은 클래스의 기존 테스트 61개도 모두 통과했다.
- 최신 모집(`Item`·`CardSummary.latest`)
- 확정 약정(`Agreed`·`CardSummary.agreed`)
- 지원 당시 조건 비교(`Applied`), 휴게·시간대(`BreakAndZone`), 코드명(`Codes`)
- 약정 항목 누락 8종(`CardSummary.agreedMissingNotFilled`)
- 완료·취소·조기 종료, 자정 통과

## 6. 미검증 범위

- 실제 MySQL 데이터와 스키마 제약 아래의 동작(현재 NOT NULL이라 재현 불가)
- API·서비스 수준의 목록 응답: 이번에는 매퍼 클래스만 실행했고 `MyApplicationApiTest`·`MyApplicationQueryServiceTest` 등은 실행하지 않았다.
- 통합 테스트, Security 체인, 실제 서버·브라우저
- 프런트 테스트
- 커버리지

이번 62개를 이전 Java 247개·Node 190개 기록과 합산하지 않는다.

## 7. 추가한 파일 (이 폴더만)

- `F01_RECHECK_REPORT.md`
- `java-run1-command.txt`, `java-run1-output.txt`
- `unitTest-AgreedWageRegression.xml` (build 결과 XML 사본, 1개 파일)
- `unitTest-xml-summary.txt` (이번 실행 XML 8개의 개수 요약)

기존 `VERIFICATION_REPORT.md`·`FIX_REQUEST.md`·수정 전 실패 로그는 수정하지 않았다. 운영 코드·테스트·태그는 수정하지 않았다.
