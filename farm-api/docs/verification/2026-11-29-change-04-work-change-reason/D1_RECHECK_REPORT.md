# CHANGE-04 D-1 수정 재검증 보고서

- 검증일: 2026-11-29
- 검증자: Claude (독립 검증, 운영 코드 미수정)
- 범위: `DemoWorkChangeReasonFixtureServiceTest` 1개 클래스와 `work-change-reason-page.test.mjs` 1개 파일
- 결론: **D-1 해결 확인.** 새 결함은 없다. 관찰 사항 2건은 5절에 있다.

> 이 보고서는 별도 재검증 기록이다. 같은 폴더의 `VERIFICATION_REPORT.md`·`FIX_REQUEST.md`는 수정하지 않았다.
> 이전 결과(신규 Java 202개, 관련 기존 6개, 화면 22개)와 이번 결과를 합산하지 않는다.
> 이번 결과는 선택한 단위 테스트와 가짜 DOM 테스트의 결과다. 전체 CI, 실제 DB, 실제 Security 체인, 실제 브라우저 검증이 아니다.

## 1. 작업 위치·상태

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\Desktop\wonday` (Gradle: `farm-api`) |
| 브랜치 | `work-change-reason` (전환하지 않음) |
| HEAD | `02dcbcb` |
| AGENTS.md | 저장소 루트·`farm-api` 모두 없음 |
| 보조 worktree | `C:\Users\HCB\.codex\worktrees` 아래는 사용하지 않음 |

- 직전 검증 때 기록한 운영 파일 해시 272개와 비교했다. 바뀐 파일은 요청서가 밝힌 세 파일뿐이었다.
  - `DemoWorkChangeReasonFixtureService.java`
  - `farm-work-change-reason.html`
  - `docs/change-04-work-change-reason-api.md`
- 예상하지 못한 변경은 없었다. staging도 없었다.
- 이번 검증 시작 때 다시 기록한 해시(파일 272개, `git diff`·`git diff --cached`)는 검증 후에도 그대로였다(`FILES_OK`, `DIFF_OK`). 운영 코드는 검증 전후로 유지됐다.

## 2. 수정 내용 소스 확인

**서버 (`DemoWorkChangeReasonFixtureService.response`)**
- 각 행을 근무일로 `TYPES` 중 하나로 분류한다. 분류할 수 없는 날짜는 기존처럼 503이다.
- 그 뒤 `rows.size() != 3 || distinct(scenario) != 3`이면 503 `SERVICE_UNAVAILABLE`이다.
- 모든 scenario가 세 값 중 하나이므로 "총 3건이면서 서로 다른 값 3개"는 "각 사례 정확히 1회"와 같다. 판정이 올바르다.
- 정렬은 판정 전에 하므로 조회 순서와 무관하다.
- `findCases` 쿼리는 바뀌지 않았다(해시 일치 범위 안).

**화면 (`farm-work-change-reason.html` 준비 처리)**
- 준비가 성공으로 처리되려면 다음 조건을 모두 만족해야 한다.
  - `cases.length === 3`
  - 각 항목에 assignmentId·label이 있고, scenario가 허용한 세 값 중 하나
  - `new Set(scenario).size === 3`
  - jobPostingId가 있음
- 하나라도 어긋나면 `state.cases`와 사례 표를 비우고 실패 안내를 표시한 뒤 예외를 던진다.
- 자동 재요청 코드는 없다.

**테스트**
- D-1을 재현하던 `duplicatedCaseWithMissingOneIs503`의 본문·단언은 직전 검증 때 작성한 그대로다. 수정하거나 비활성화하지 않았다.

## 3. 실행 명령 (Git Bash, `farm-api` 폴더)

```
rm -rf build/test-results/unitTest
export JAVA_HOME=/c/Users/HCB/Desktop/woori-workspace/00.sw/jdk-21.0.12.1+1
./gradlew.bat unitTest --tests "com.wonday.farm.demo.changereason.DemoWorkChangeReasonFixtureServiceTest" --console=plain

node --test docs/verification/2026-11-29-change-04-work-change-reason/work-change-reason-page.test.mjs
```

- Gradle에서 `> Task :unitTest`는 실제로 실행됐다(`4 actionable tasks: 2 executed, 2 up-to-date`).
- UP-TO-DATE였던 것은 `compileJava`·`compileTestJava`다. 개발 쪽에서 이미 compileJava를 실행해 둔 상태였다.
- 결과 폴더를 비우고 실행했으므로 결과 폴더에는 이번 실행의 XML 하나만 있다.
- 다른 테스트 클래스, 전체 테스트, build/check, 커버리지, 서버·DB·브라우저·Docker는 실행하지 않았다. `.env`·키도 읽지 않았다.

## 4. 결과

### 4.1 Java — 1차 실행 (재실행 없음)

| 클래스 | 실행 | 성공 | 실패 | 오류 | 건너뜀 |
|---|---:|---:|---:|---:|---:|
| `DemoWorkChangeReasonFixtureServiceTest` | 13 | 13 | 0 | 0 | 0 |

근거는 `build/test-results/unitTest/TEST-com.wonday.farm.demo.changereason.DemoWorkChangeReasonFixtureServiceTest.xml`이다(`tests="13" skipped="0" failures="0" errors="0"`, timestamp `2026-11-29T10:49:02Z`). `<failure>`·`<error>`는 0건이다. 13개는 모두 직전 검증 때 작성한 기존 테스트이고 이번에 추가한 Java 테스트는 없다.

| 요청 확인 항목 | 테스트 | 결과 |
|---|---|---|
| 총 3건이지만 중복+누락이면 503 | `duplicatedCaseWithMissingOneIs503` | 통과 (직전 검증에서는 실패하던 테스트) |
| 0건·2건·분류할 수 없는 날짜 거절 | `missingCasesAre503` | 통과 |
| 조회 순서가 달라도 정상 분류 | `classifiesByDate` | 통과 |
| 정상 신규 준비 | `createsFixture`, `pastEarlyEndIsBeyondInitialDeadline` | 통과 |
| 기존 준비 재사용 | `reusesExisting`, `reusedStatesKept` | 통과 |
| 사유·버전·최초 시각을 초기화하지 않음 | `reusesExisting`(생성·기록 호출 없음), `dependenciesAndDeclarations`(변경 원본·버전 저장소 의존성 없음) | 통과 |
| 기준 날짜 고정·자정 경계 | `basisDayFixedOnce` | 통과 |
| 권한·잠금·예외 전파·선언 | `employerOnly`, `demoWorkerUnavailable`, `lockUnavailable`, `failuresPropagate`, `dependenciesAndDeclarations` | 통과 |

### 4.2 Node 화면 테스트

| 실행 | 대상 | 실행 | 성공 | 실패 | 건너뜀 |
|---|---|---:|---:|---:|---:|
| 1차 | 기존 22개(수정된 HTML, 추가 전) | 22 | 22 | 0 | 0 |
| 2차 | 기존 22개 + 추가 4개 | 26 | 26 | 0 | 0 |

- 기존 22개 테스트의 본문은 바꾸지 않았다.
- 2차 실행의 26개 중 기존 테스트는 22개, 이번에 추가한 테스트는 4개다(모두 통과).
- 1차 결과(22)와 2차 결과(26)는 합산하지 않는다.

추가한 테스트 4개는 파일 끝 "D-1 재검증 추가 사례" 주석 아래에 있다. 모두 HTML 원문 스크립트를 실행하고, 가짜 계정은 초기 `/me` 전에 설정했다.

1. **정상 세 사례, 순서 바뀜:** NO_CHANGE → CANCELLED → EARLY_ENDED 순서로 응답해도 3행을 표시한다. "HTTP 201 · 새 공고 생성"이 나오고 오류 표시가 아니다.
2. **잘못된 응답 5종 거절:** 중복+누락 3건, 2건, 빈 목록, 알 수 없는 scenario(`COMPLETED`), 4건(중복 추가).
   - 각 응답 전에 정상 준비를 먼저 해서 사례 표를 3행으로 만들었다.
   - 확인한 것:
     - 이전 사례 표가 0행으로 제거되고 "이 사례 조회" 버튼도 없다.
     - fixture-status에 "누락·중복되었거나 올바르지 않습니다. 준비 성공으로 처리하지 않습니다"가 나오고, "새 공고 생성/기존 공고 재사용"은 나오지 않는다.
     - notice가 오류로 표시된다.
     - 대기 후에도 준비 POST는 2회(정상 1 + 잘못된 응답 1)뿐이다. 자동 재요청이 없다.
     - 준비 버튼은 다시 활성화돼 수동으로 재준비할 수 있다.
3. **준비 통신 오류:** POST는 1회뿐이고 "자동 재전송하지 않습니다" 안내가 나온다. 사례 표는 없다. 다시 누르면 1회만 재전송되고 정상 3행이 표시된다.
4. **잘못된 응답 뒤 기존 흐름 유지:** 정상으로 재준비한 뒤 사례 조회(버전 1) → 사유 보완 저장 → 버전 2로 기존 흐름이 이어진다. 저장 본문의 `expectedSourceVersion`은 "1"이다.

기존 22개 테스트도 함께 통과했다. 이들이 확인하는 동작:
- 조회, 보완, 같은 내용, 409, 이전 버전, 최초 값 비교, 설명 생략, 404·400·500·통신 오류
- CSRF 실패, 계정 변경, 페이지 이탈, textContent 표시, 로그인 메뉴

## 5. D-1 해결 여부와 추가 확인

- **D-1: 해결됐다.**
  - 서버는 중복+누락 3건을 503으로 거절한다(Java 단위 테스트).
  - 화면도 같은 응답을 준비 성공으로 반영하지 않는다(가짜 DOM 테스트).
- **새 결함: 없다.**

**관찰 (결함 아님)**
- **R-1 (안내 문구):** 잘못된 준비 응답을 받으면 화면이 던진 메시지("시연 사례 응답을 확인할 수 없습니다…")는 notice에 표시되지 않는다.
  - POST를 이미 보낸 뒤 실패해서 기존 공통 처리(`ctx.sent && !ctx.applied`)가 "처리 결과를 확정할 수 없습니다. 자동 재전송하지 않습니다…"를 표시하기 때문이다.
  - 구체적인 이유는 fixture-status에 표시된다. 같은 처리로 `needsReload`가 켜지므로, 이전에 조회하던 근무가 있으면 최신 조회 전까지 저장이 잠긴다(보수적 동작).
- **R-2 (오류 응답 시 표):** 준비 POST가 403·409·503 등 오류 상태로 응답하거나 통신 오류가 나면 이전 사례 표를 지우지 않는다. 표를 비우는 것은 200·201인데 사례 구성이 잘못된 경우뿐이다.
  - 요청서의 "잘못된 응답"을 200·201의 잘못된 구성으로 해석해 확인했다. 오류 상태에서 이전 표를 유지할지는 정책 확인 사항이다.

## 6. 변경 파일 (이번 재검증)

- 수정: `farm-api/docs/verification/2026-11-29-change-04-work-change-reason/work-change-reason-page.test.mjs`. 파일 끝에 테스트 4개와 도우미 4줄만 추가했고 기존 22개는 그대로다.
- 신규: `farm-api/docs/verification/2026-11-29-change-04-work-change-reason/D1_RECHECK_REPORT.md` (이 문서)
- 운영 Java·HTML·마이그레이션·Gradle·CI·Java 테스트·기존 보고서는 수정하지 않았다.
- `git add`·커밋·푸시·병합·브랜치 전환·GitHub 쓰기는 하지 않았다.

## 7. 한계 (미검증)

- 실제 MySQL에서 `findCases` SQL 실행, 회차가 다른 확정 근무가 실제로 생기는지, 트랜잭션 롤백, 근로자 잠금
- 실제 Security 체인(세션·CSRF·hasRole·401)과 farm-demo 프로필의 실제 활성화
- 실제 브라우저 렌더링·fetch 중단. 가짜 DOM·fetch 결과는 실제 브라우저·서버 검증이 아니다.
- 이번 범위 밖의 클래스(정식 조회·보완 API 등), 전체 테스트, 커버리지, CI
