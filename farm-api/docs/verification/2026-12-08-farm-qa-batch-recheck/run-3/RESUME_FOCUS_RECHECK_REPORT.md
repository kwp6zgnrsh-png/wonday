# 이력서 저장 후 초점 테스트 기대값 수정 재검증 보고서 (run-3)

- 시작: 2026-12-08 11:46:31 KST
- 검증 종료: 2026-12-08 11:47:44 KST
- 보고서 작성 완료: 2026-12-08 11:48:24 KST
- 총 소요: 약 1분 53초

- 작업 폴더: `C:\Users\HCB\Desktop\wonday`(실행 폴더 `user-web`), 브랜치 `main`, HEAD `30705ad039e9e85ee1f07746a97e94a05164337e`(기준과 일치)
- 수정 자료: `...\farm-qa-resume-focus-recheck-2026-12-08\`의 `REVIEW-NOTES.txt`, `changes.json`(1개 파일). `apply_changes.py`는 실행하지 않았습니다.
- 실행 범위: 모의 fetch·jsdom 단위 테스트 1개 파일만 실행했습니다.

## 1. 결론

**불통과. 단독 테스트가 실패해 전체 테스트는 실행하지 않았습니다.**

- `node --test tests/farm-resume-app.test.mjs`: 16건 중 15건 통과, 1건 실패(exit 1)
- 실패는 수정된 87행 테스트이며, 109행 초점 단언에서 멈췄습니다.
- **원인:** 테스트 대기 부족(테스트 결함). 제품 결함은 아닙니다.
  - 제품은 저장 후 다음 animation frame(rAF)에서 보이는 MY 이력서 메뉴로 초점을 옮깁니다.
  - 테스트는 그 frame이 실행되기 전에 단언합니다.
- **run-2 보고서 정정:** run-2는 "기대값만 메뉴 타일로 바꾼 사본에서는 16/16 통과"라고 적었습니다.
  - 그 사본에는 진단 출력 앞에 50ms 대기가 들어 있었습니다(run-2 `analysis/resume-app-87-diagnosis.txt`에는 이 대기가 적혀 있지 않습니다).
  - 따라서 그 결과는 "기대값만 바꾼" 상태의 근거가 아니었습니다.
  - 이번 실제 파일 실행으로 대기 없이는 실패한다는 것이 확인됐습니다. run-2 보고서는 지시에 따라 수정하지 않고, 여기에 정정을 남깁니다.

## 2. 해시·변경 대조

| 항목 | 결과 |
|---|---|
| `user-web/tests/farm-resume-app.test.mjs` 현재 | `4c23ea51…dbbe86` = changes.json `afterSha256` = `staged/` |
| 수정 전 백업(`original/`) | `b34cd766…5720` = changes.json `beforeSha256` = run-2 당시 해시 |
| run-2 이후 바뀐 파일 | tracked diff 33개 중 이 파일 1개만 다름(`static/diff-vs-run2.txt`) |
| 세 차례 수정 manifest의 최신 해시 44개 | 불일치 0 |
| 제품 코드 | 이번 변경 없음 |
| `.github`·`farm-api/ci`·`build.gradle` | HEAD 대비 diff 없음 |

변경 내용은 `static/resume-app-test.diff`에 있습니다. 바뀐 것은 테스트 이름과 107행 단언 1줄이며, 이 1줄이 단언 3개로 교체됐습니다.
- 메뉴 존재
- 숨겨진 조상 없음
- `document.activeElement === resumeMenu`

지원 건수 단언 3개(재조회 없음, 7 유지, 홈 이동 시 재조회)는 그대로이고, 삭제·skip·완화는 없습니다.

## 3. 실행 결과

| 명령 | 종료 코드 | tests | 통과 | 실패 | 취소 | skip | 소요 |
|---|---|---|---|---|---|---|---|
| `node --test tests/farm-resume-app.test.mjs` | 1 | 16 | 15 | 1 | 0 | 0 | 4초 (러너 3,152ms) |
| `node --test --test-concurrency=4 tests/*.test.mjs` | 미실행 | - | - | - | - | - | 단독 테스트 실패로 지시에 따라 중단 |

- **실패 지점:** `tests/farm-resume-app.test.mjs:109`
  - 테스트 이름: "이력서 저장은 보이는 MY 메뉴로 초점을 복원하고 지원 건수를 다시 조회하지 않음"
  - `AssertionError: 저장 후 보이는 MY 이력서 메뉴로 초점을 복원해야 함`(actual false)
- **이전 단언 통과:**
  - PUT 1회
  - 편집 폼 제거
  - 메뉴 존재(107행)
  - 숨겨진 조상 없음(108행)
- **실행되지 않은 단언:** 실패 이후의 지원 건수 단언 3개(110~113행)는 실제 파일에서 실행되지 않았습니다.
- **메모리:** 이번 실패는 `assert.ok` 형태라 메모리 고갈이 없었습니다(86ms에 실패). 파일 단위 중단도 없습니다.
- **로그:** `logs/01-resume-app.log`, `logs/timing.txt`

## 4. 원인 분석

진단은 스크래치 사본(`scratchpad/qa3`)에서만 했고, 저장소 파일은 바꾸지 않았습니다. 109행 단언은 그대로 두고, 그 앞에 출력문과 대기만 넣었습니다(`logs/02-diagnosis.txt`).

| 시점 | `document.activeElement` |
|---|---|
| 테스트의 `settle()` 직후 (109행 시점) | `BODY` (저장 버튼은 이미 DOM에서 제거됨) |
| `requestAnimationFrame` 1회 대기 후 | MY 메뉴 버튼 `data-profile-menu="resume"`, 숨겨진 조상 없음 |
| 50ms 추가 대기 후 | 같음 |

- **제품 동작:**
  - `App.tsx`의 `closeFarmProfileEditor`가 `requestAnimationFrame` 안에서 초점을 옮깁니다.
  - 한 frame 뒤에는 의도한 대상에 초점이 있습니다. D2 사양(보이는 MY 메뉴로 복원, 숨겨진 편집기로 이동 금지)과 맞습니다.
- **테스트의 대기 방식:**
  - `settle()`은 `flush(30)`, 즉 `setImmediate` 30회입니다(`farm-login-support.mjs:100`).
  - 실제 시간 경과를 기다리지 않아서, jsdom(`pretendToBeVisual`)의 rAF(약 16ms 주기)가 그 안에서 실행된다는 보장이 없습니다.
- **분류:** 테스트 결함(비동기 대기 부족)
  - 실패한 단언의 기대값 자체는 사양에 맞습니다.
  - 이 대기를 넣은 사본에서는 해당 테스트가 통과했습니다. 다만 이것은 진단 결과이며, 이번 검증의 통과 결과가 아닙니다.
- **최소 수정안(제가 수정하지 않았습니다):**
  - 저장 후 `await settle();` 다음, 초점 단언 앞에 한 frame 대기를 추가합니다.
    - 예: `await act(async()=>{await new Promise(r=>requestAnimationFrame(()=>r()));});`
  - 또는 일정 시간 안에 초점이 대상으로 옮겨지는지 반복 확인하는 보조 함수를 씁니다.
  - 기대값을 완화하거나 body를 허용하는 방식은 권하지 않습니다.
- **같은 위험이 있는 테스트:** 69행 R-3 테스트도 같은 rAF 초점 이동을 `press()`의 `settle()` 직후에 단언합니다.
  - 이번에는 통과했지만 실행 시간에 따라 결과가 달라질 수 있습니다.
  - 같은 방식으로 대기를 명시하는 것을 권합니다.
- **후속 검증 범위:**
  1. 수정 후 `node --test tests/farm-resume-app.test.mjs`를 실행합니다. 가능하면 여러 번 실행해 결과가 일정한지 확인합니다.
  2. 통과하면 `node --test --test-concurrency=4 tests/*.test.mjs`를 1회 실행합니다(162개 파일).

## 5. 기존 결과와 구분

| 검사 | 이번 실행 | 근거 |
|---|---|---|
| 전체 user-web 테스트 | 미실행 | 단독 테스트 실패. run-2 결과(6,200건 중 6,194건 통과, 기대값 1건 실패, 메모리 고갈로 중단된 5개 파일은 단독 재실행에서 297/297 통과)는 이번 결과가 아닙니다. |
| lint·build | 미실행 | 이번 변경은 테스트 파일 1개뿐이고 제품 코드는 run-2 이후 같습니다. run-2의 lint exit 0, build exit 0이 기존 근거입니다. |
| Java | 미실행 | Java 파일은 run-1 이후 바뀌지 않았습니다. run-1의 compile 성공과 88건 통과가 기존 근거입니다. |
| 스크래치 진단 | 진단용 | 판정에 쓰지 않았습니다. |

## 6. 결함·미검증 범위

- **제품 결함:** 없음
- **테스트 결함:** 87행 테스트의 rAF 대기 부족(4절)
- **미검증:**
  - 지원 건수 후속 단언 3개를 실제 파일에서 실행하지 못했습니다(3절).
  - 전체 테스트는 실행하지 않았습니다.
  - 통합 테스트, 실제 DB, 실제 브라우저는 금지 범위라 실행하지 않았습니다.

## 7. 정책·금지 사항 준수와 변경 상태

- **커버리지 임시 정책:** 변경·동기화하지 않았습니다. JaCoCo 재측정과 게이트 재활성화는 하지 않았습니다.
- **금지 사항:** 다른 worktree, 실제 DB, 통합 테스트, Docker·서버, pull/fetch/checkout/reset/clean/stash, 코드·테스트 수정, 원본 복원, 커밋·푸시 모두 하지 않았습니다.
- **실행 전후 비교:**
  - git status가 같습니다.
  - `git diff` 전체 SHA-256이 같습니다(`6230c9d1…eadb06`, `before/`·`after/`).
  - 대상 테스트 파일 해시도 그대로입니다.
- **생성한 것:**
  - 이 폴더(`run-3/`)
  - 스크래치 진단 사본: `node_modules` junction은 링크만 제거했고 원본은 그대로입니다(143개 항목).
- **기존 보고서:** run-1·run-2 보고서와 백업 폴더는 수정하지 않았습니다.
