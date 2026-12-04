# 알림·홈 탭 N-1·H-1·H-2·기존 테스트 불일치 수정 재검증 (2026-12-04)

- 검증자: Claude. 테스트 실행만 했고, 운영 코드와 테스트 파일은 수정하지 않았습니다.
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-notifications-home\wonday`
- 다른 worktree는 수정하지 않았습니다.
- 수정 전 결과(`employer-notifications-unit/`, `worker-home-tabs-unit/`, `worker-notifications-unit/`)와 이번 결과는 합산하지 않습니다. 6절 비교표는 비교만을 위한 것입니다.

## 1. 결론

- 9개 프런트 파일 가운데 8개는 전부 통과했습니다.
- **`farm-job-list-app` 1건이 여전히 실패합니다.** H-1 수정이 덜 끝났습니다(3절 H-1R).
- Java는 컴파일에 성공했고, WorkCompletionServiceTest는 41/41 통과했습니다.
- N-1, H-2, 로그인 요청 수, E-1은 해결된 것으로 확인했습니다.

## 2. 실행 결과 (수정 후)

### 프런트

명령(`user-web`에서 적힌 순서대로, 파일마다 프로세스 1개):

```
FARM_TEST_VITE_CACHE_DIR=<이 폴더>/.vite-cache-tmp FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/<파일>
```

| # | 파일 | 테스트 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 |
|---|---|---|---|---|---|---|---|
| 1 | farm-employer-notifications-hook | 21 | 21 | 0 | 0 | 0 | 0 |
| 2 | farm-employer-notifications-app | 15 | 15 | 0 | 0 | 0 | 0 |
| 3 | farm-worker-notifications-hook | 23 | 23 | 0 | 0 | 0 | 0 |
| 4 | farm-worker-notifications-app | 9 | 9 | 0 | 0 | 0 | 0 |
| 5 | farm-home-tabs-screen | 29 | 29 | 0 | 0 | 0 | 0 |
| 6 | farm-home-tabs-app | 10 | 10 | 0 | 0 | 0 | 0 |
| 7 | farm-job-list-app | 11 | **10** | **1** | 0 | 0 | **1** |
| 8 | farm-favorites-app | 146 | 146 | 0 | 0 | 0 | 0 |
| 9 | farm-login-app | 14 | 14 | 0 | 0 | 0 | 0 |

- 로그와 명령: `logs/run1/<파일>.log`(마지막 줄에 종료 코드), `logs/run1/<파일>.cmd`
- 개인 Vite 캐시는 실행 뒤 삭제했습니다.

### Java (PowerShell, `farm-api`, JAVA_HOME=jdk-21.0.12.1+1)

| 명령 | 결과 | 종료 코드 |
|---|---|---|
| `.\gradlew.bat --offline --no-daemon compileJava compileTestJava` | BUILD SUCCESSFUL | 0 |
| `.\gradlew.bat --offline --no-daemon unitTest --tests "com.wonday.farm.work.service.WorkCompletionServiceTest"` | 41개 중 통과 41, 실패 0, 건너뜀 0 | 0 |

- 기록: `logs/java/compile.log`, `logs/java/unitTest.log`, `logs/java/results/`
- 처음에는 Git Bash에서 `cmd //c gradlew.bat`로 호출했는데, 실행 위치 문제로 `gradlew.bat`을 찾지 못해 아무것도 실행되지 않았습니다(종료 코드 1). 검증자의 호출 방식 문제였고, 같은 명령을 PowerShell에서 다시 실행한 결과가 위 표입니다.

## 3. 결함

### H-1R (P3): 홈 목록 아래에 "목록 새로고침" 텍스트 버튼이 중복 표시됨 — H-1 수정 미완

- **실패 테스트:** `farm-job-list-app`의 "홈 새로고침 아이콘은 보기 방식 옆에 표시되고 목록을 다시 조회한다". main과 같은 기존 테스트입니다.
- **실패 단언:** 209행 `assert.ok(!byText(container, ".farm-query-pages button", "목록 새로고침"))`
- **수정 전과 비교:** 수정 전에는 207행(툴바 아이콘 없음)에서 실패했습니다. 이번에는 툴바 아이콘이 복원되어 207·208행은 통과하고, 그다음 단언에서 실패합니다.
- **원인:**
  - main의 App은 홈 목록의 페이지 영역을 `<FarmPostingQueryPages query={farmPostingQuery} hideRefresh />`로 그려, 텍스트 새로고침 버튼을 숨겼습니다.
  - 이번 브랜치의 `src/domains/farm/components/FarmServerHomeJobs.tsx:76`은 `<FarmPostingQueryPages query={query}/>`로 `hideRefresh` 없이 그립니다.
  - 그래서 툴바 아이콘과 별도로 페이지 영역(`.farm-query-pages`)에 "목록 새로고침" 텍스트 버튼이 생깁니다.
- **영향:**
  - 홈에 새로고침 컨트롤이 두 개 생깁니다.
  - 텍스트 버튼은 `query.refresh`만 부르므로, 툴바 아이콘과 달리 찜 상태·건수와 캘린더는 갱신하지 않습니다. 같은 이름의 컨트롤이 서로 다른 범위를 갱신하는 셈입니다(소스 확인).
- **재현:** `node --test tests/farm-job-list-app.test.mjs` 실행. 로그는 `logs/run1/farm-job-list-app.test.mjs.log`.
- **영향 파일:** `user-web/src/domains/farm/components/FarmServerHomeJobs.tsx`(76행)

## 4. 확인 사항별 결과

| 항목 | 결과 | 근거 |
|---|---|---|
| N-1 고용주·근로자 모두 복구 | 통과 | 두 hook 파일의 `[회귀 N-1]`: focus 뒤 목록 재조회, ready, 성공 기록 반영 |
| 숨김 중 refresh로 자료 비노출 | 통과 | 같은 테스트의 "숨김 중 refresh로 자료 복원 안 함" |
| PUT 1회, 복귀·재조회만으로 추가 쓰기 없음 | 통과 | `puts=1`. pagehide·탭 숨김·재인증 테스트. App afterEach의 쓰기 검사 |
| 기존 성공·미확정 보존, 계정·역할 변경 시 숨김 | 통과 | hook의 계정 변경·역할 전환·재조회 세션 오류 테스트, worker-app의 복귀 3종 |
| 홈 새로고침의 목록·찜 건수 갱신 | 통과 | home-tabs-app `[회귀 H-1]`: 목록 +1, 찜 summary 증가 |
| 홈 기존 배치 복원 | **부분** | 툴바 아이콘·보기 방식은 복원됨. 페이지 영역의 중복 텍스트 버튼 때문에 기존 테스트 실패(H-1R) |
| 전체 탭 기본 목록 중복 갱신 없음 | 통과 | home-tabs-app 첫 테스트(첫 페이지 GET 1회). H-1 테스트는 목록 정확히 +1 |
| H-2: 이탈 없는 focus의 대기·500에서 홈 유지 | 통과 | home-tabs-screen `[회귀 H-2]`, favorites-app 146/146(main 테스트 "일시 세션 확인 실패·대기는 농업 본문을 비우지 않음" 포함) |
| H-2: 401·403·다른 회원은 숨김, 실제 blur 뒤 늦은 성공은 비노출 | 통과 | home-tabs-screen `[회귀 H-2]` 4개 |
| 기존 포커스 검사 유지 | 통과 | favorites-app·login-app 전체 통과(기존 초점 관련 테스트 포함) |
| 로그인 요청 수(O-1) | 통과 | login-app 14/14 |
| E-1, 보험 피드 의존 금지 목적 유지 | 통과 | 정확한 집합 비교(`containsExactlyInAnyOrder`)는 그대로이고, `NotificationWriter`만 추가됨. 스트림·버전 저장소는 여전히 허용되지 않음 |

## 5. 테스트 변경 검토 (구현자 변경)

수정 전 파일 해시(`worker-home-tabs-unit/before/hashes.txt`, `worker-notifications-unit/before/hashes.txt`)와 비교했습니다.

- **바뀐 파일:**
  - farm-employer-notifications-hook, farm-worker-notifications-hook
  - farm-home-tabs-screen, farm-home-tabs-app
  - farm-login-app, WorkCompletionServiceTest
- **바뀌지 않은 파일:**
  - farm-employer-notifications-app, farm-job-list-app, farm-favorites-app
  - farm-worker-notifications-app(수정 시각이 검증 당시와 같음)
- **hook 두 파일:** N-1 테스트 이름에 `[회귀 N-1]`을 붙였습니다. 원래 단언(blur 숨김, PUT 유지, 늦은 성공 false, focus 뒤 ready·성공·pending 없음·PUT 1회)은 유지됐습니다. "숨김 중 refresh 비노출"과 "focus 뒤 목록 재조회" 단언이 추가되어 더 엄격해졌습니다. 두 파일의 나머지 부분은 근로자 전용 추가 테스트 2개를 빼면 서로 같습니다.
- **home-tabs-app:** 기존 8개 테스트와 `afterEach`(예상 밖 요청·쓰기·CSRF 검사)는 원본과 같고, `[회귀 H-1]` 1개가 추가됐습니다.
- **home-tabs-screen:** `[회귀 H-2]` 5개가 추가됐습니다. 수정 기록에 따르면 115행의 새로고침 선택자가 복원된 아이콘의 aria-label(`[aria-label="목록 새로고침"]`)로 바뀌었습니다. 이 파일은 수정 전 원본이 남아 있지 않아 행 단위로 비교하지는 못했습니다. 115행의 목적(캘린더와 목록 실패 구분)은 유지된 것으로 보입니다.
- **farm-login-app:** 근로자·고용주 인증 호출 수 계산에 `HOME_SESSION_CHECKS = 1`을 더했습니다. 다른 단언과 역할 격리 검사는 그대로입니다.
- **WorkCompletionServiceTest:** 허용 집합에 `NotificationWriter`만 추가됐고, 표시 이름도 그에 맞게 바뀌었습니다.

**관찰:** `[회귀 H-2]` 첫 테스트는 `deferred()`의 같은 Response를 여러 `/me` 호출에 함께 넘깁니다. 상태 코드만 판단하는 경로라 결과에는 영향이 없지만, 본문을 읽는 호출이 생기면 결과가 불안정해질 수 있습니다.

## 6. 수정 전 결과와 비교 (참고용, 합산 아님)

| 파일 | 수정 전 | 수정 후 |
|---|---|---|
| farm-employer-notifications-hook | 20/21 (N-1) | 21/21 |
| farm-employer-notifications-app | 14/15 | 15/15 |
| farm-worker-notifications-hook | 22/23 (N-1) | 23/23 |
| farm-worker-notifications-app | 9/9 | 9/9 |
| farm-home-tabs-screen | 24/24 | 29/29 (5개 추가) |
| farm-home-tabs-app | 9/9 | 10/10 (1개 추가) |
| farm-job-list-app | 10/11 (H-1) | **10/11 (H-1R)** |
| farm-favorites-app | 143/146 (H-1·H-2) | 146/146 |
| farm-login-app | 13/14 (O-1) | 14/14 |
| WorkCompletionServiceTest | 40/41 (E-1) | 41/41 |

## 7. Git 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-notifications-home | 같음 |
| HEAD | fa3156f055cf… | 같음 |
| MERGE_HEAD | ff38ff5c39fc… | 같음 |
| 스테이징 | 615개, 충돌 0 | 같음 |
| 인덱스 해시 | b53f71af1266… | 같음 |
| 스테이징 외 수정(`MM` 2개, ` M` 1개)·미추적 | 상태 목록 기록 | 같음 |
| 파일 내용 해시 | 기록 | 변경 0개 (`after/changed-files.txt` 비어 있음) |
| 공유 `node_modules/.vite`·`.vite-temp` | 10:18:52 / 10:18:51 | 같음 |

- `farm-api/build/`의 컴파일 산출물은 Git이 추적하지 않는 빌드 폴더에만 생겼습니다.
- git add, 브랜치 전환, merge, rebase, reset, stash, 커밋, 푸시, 의존성 설치는 하지 않았습니다.

## 8. 검증하지 않은 것

- 실제 브라우저의 포커스·가시성 이벤트, 실제 서버·DB
- 9개 외 프런트 파일(알림 api·screen, home-tabs-api, 다른 App 테스트), 다른 Java 클래스, 통합·전체 테스트
- tsc, eslint(이번 범위 밖, 구현 기록에는 통과로 적혀 있음)
- home-tabs-screen 115행 선택자 변경의 행 단위 원본 비교(원본 없음)
- H-1R의 텍스트 버튼이 찜·캘린더를 갱신하지 않는다는 점은 소스로만 확인했고 실행으로 확인하지 않았습니다.
