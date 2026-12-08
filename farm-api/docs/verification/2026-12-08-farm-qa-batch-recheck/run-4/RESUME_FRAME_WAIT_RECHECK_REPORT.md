# 이력서 초점 프레임 대기 수정 재검증 보고서 (run-4)

- 시작: 2026-12-08 11:51:17 KST
- 검증 종료: 2026-12-08 11:54:30 KST
- 보고서 작성 완료: 2026-12-08 11:55:00 KST
- 총 소요: 약 3분 43초

- 작업 폴더: `C:\Users\HCB\Desktop\wonday`(실행 폴더 `user-web`), 브랜치 `main`, HEAD `30705ad039e9e85ee1f07746a97e94a05164337e`(기준과 일치)
- 수정 자료: `...\farm-qa-resume-frame-wait-2026-12-08\`의 `REVIEW-NOTES.txt`, `changes.json`(1개 파일). `apply_changes.py`는 실행하지 않았습니다.
- 실행 범위: 모의 fetch·jsdom 단위 테스트만 실행했습니다. 스크래치 사본은 이번에 사용하지 않았습니다.

## 1. 결론

**통과.**
- **단독 실행:** `farm-resume-app` 3회 순차 실행 모두 16/16 통과
- **전체 실행:** 162개 파일 6,492건 모두 통과. exit 0, 실패·취소·skip 0, 파일 단위 중단 0, 메모리 고갈 0
- run-1부터 이어진 농업 QA 일괄 수정의 user-web 테스트가 처음으로 전체 통과했습니다.

## 2. 해시·변경 대조

| 항목 | 결과 |
|---|---|
| `user-web/tests/farm-resume-app.test.mjs` 현재 | `956d03eb…ce678a5` = changes.json `afterSha256` = `staged/` |
| 수정 전 백업(`original/`) | `4c23ea51…dbbe86` = changes.json `beforeSha256` = run-3 당시 해시 |
| run-3 이후 바뀐 파일 | tracked diff 33개 중 이 파일 1개만 다름(`static/diff-vs-run3.txt`) |
| git status | run-3 실행 전과 같음 |
| 제품 코드 | 이번 변경 없음 |
| `.github`·`farm-api/ci`·`build.gradle` | HEAD 대비 diff 0줄 |

변경 내용(`static/resume-app-test.diff`):
- `waitForFocusFrame()` 추가: `act` 안에서 실제 `requestAnimationFrame`을 1회 기다립니다.
- 적용 위치:
  - 69행 R-3: `press()` 뒤
  - 저장 경로: `settle()` 뒤, 초점 단언 앞
- 고정 시간 지연, body 허용, 단언 삭제·skip은 없습니다.

대기 방식 검토: jsdom의 rAF 콜백은 등록 순서대로 실행됩니다. 따라서 App이 먼저 등록한 초점 복원 콜백은 테스트가 새로 등록한 콜백보다 먼저 실행됩니다. 실행 시간과 관계없이 순서가 보장되는 대기입니다.

## 3. 단독 테스트 3회 (순차)

| 회차 | 명령 | 시작 | 종료 코드 | tests | 통과 | 실패 | 취소 | skip | 소요(실측 / 러너) |
|---|---|---|---|---|---|---|---|---|---|
| 1 | `node --test tests/farm-resume-app.test.mjs` | 11:51:32 | 0 | 16 | 16 | 0 | 0 | 0 | 3.61초 / 3,463ms |
| 2 | 같음 | 11:51:36 | 0 | 16 | 16 | 0 | 0 | 0 | 3.41초 / 3,294ms |
| 3 | 같음 | 11:51:40 | 0 | 16 | 16 | 0 | 0 | 0 | 3.32초 / 3,178ms |

로그: `logs/01-resume-app-run1.log`, `02-…run2.log`, `03-…run3.log`, `logs/timing.txt`

### 중점 확인

87행 저장 경로 테스트는 3회 모두 마지막 단언까지 실행되어 통과했습니다(약 102~106ms). `node:test`는 단언을 순서대로 실행하므로, 아래 단언이 모두 실행돼 성립한 것입니다.

| 확인 항목 | 결과 | 근거 단언 |
|---|---|---|
| 저장 성공 후 보이는 MY 이력서 메뉴로 초점 복원 | 통과 | 메뉴 존재, `!closest("[hidden]")`, `document.activeElement === resumeMenu` |
| 숨겨진 수정 버튼이나 body에 초점이 남지 않음 | 통과 | 위 동일성 단언이 성립하면 body나 숨겨진 버튼일 수 없음 |
| PUT 1회 | 통과 | `puts().length === 1` |
| 편집 폼 닫힘 | 통과 | `panel().querySelector("form") === null` |
| 저장 직후 MY 지원 건수 재조회 없음 | 통과 | `summaryReads() === readsBeforeSave` |
| 기존 지원 건수 7건 유지 | 통과 | `metric()` 문구에 7 포함 |
| 실제 홈 이동 시 지원 건수 재조회 | 통과 | `nav("홈")` 뒤 `summaryReads() > readsBeforeSave` |
| 키보드로 닫은 뒤 같은 메뉴로 초점 복원 (69행 R-3) | 통과 | 닫기 버튼 제거, `activeElement === [data-profile-menu="resume"]` |

69행 R-3 테스트는 메뉴가 숨겨진 영역 밖에 있는지 따로 단언하지 않습니다. 그래도 초점 대상이 저장 경로 테스트와 같은 메뉴라서, 숨김 여부는 저장 경로 테스트가 확인합니다.

## 4. 전체 테스트 (1회)

| 명령 | 파일 수 | 종료 코드 | tests | suites | 통과 | 실패 | 취소 | skip | todo | 소요 |
|---|---|---|---|---|---|---|---|---|---|---|
| `node --test --test-concurrency=4 tests/*.test.mjs` | 162 | 0 | 6,492 | 542 | 6,492 | 0 | 0 | 0 | 0 | 154초 (11:51:49~11:54:23) |

- **파일 집합:** `package.json`의 `test` 스크립트는 `node --test tests/*.test.mjs`입니다. 같은 glob을 쓰고 동시 실행 수만 4로 제한했습니다. 파일 목록은 `logs/04-full-files.txt`에 있습니다.
- **중단·자원:** 파일 단위 중단(`test at tests…:1:1`) 0건, 메모리 고갈 메시지 0건
- **run-2와의 건수 대조:**
  - run-2는 6,200건이었고, 그중 5건은 파일 단위 중단을 1건씩 센 값입니다.
  - 중단된 5개 파일의 실제 테스트 297건을 더하면 6,200 − 5 + 297 = 6,492건으로 이번 집계와 일치합니다.
- **로그:** `logs/04-full-test.log`

## 5. 기존 결과와 구분 (이번에 실행하지 않음)

| 검사 | 이번 실행 | 기존 근거 |
|---|---|---|
| lint | 미실행 | 이번 변경은 테스트 파일 1개뿐이고 제품 코드는 run-2 이후 같습니다. run-2: `npm run lint` exit 0 |
| build | 미실행 | 같은 사유. run-2: `npm run build` exit 0 |
| Java compile·단위 테스트 | 미실행 | Java 파일은 run-1 이후 바뀌지 않았습니다. run-1: compile 성공, 88건 통과 |
| 스크래치 진단(run-2·run-3) | 사용 안 함 | 판정 근거로 쓰지 않았습니다. |

lint는 `eslint .`로 테스트 파일도 검사합니다. 이번에 바뀐 테스트 파일은 lint를 다시 실행하지 않았으므로 확인되지 않은 상태입니다.

## 6. 결함·미검증 범위

- **결함:** 없음
- **미검증:**
  - 바뀐 테스트 파일의 lint(5절)
  - App 수준 초점 테스트 공백(run-2 7절): 외부 맞춤 목록이나 MY 맞춤설정을 닫은 뒤의 초점, App rAF 단계에서 사용자가 옮긴 초점을 존중하는지
  - 탭 이동·최소화 중 진행 중인 선정 요청의 처리
  - 통합 테스트, 실제 DB, 실제 브라우저(금지 범위)

## 7. 정책·금지 사항 준수와 변경 상태

- **커버리지 임시 정책:** 변경·동기화하지 않았습니다. JaCoCo 재측정과 게이트 재활성화는 하지 않았습니다.
- **금지 사항:** 다른 worktree, 실제 DB, 통합 테스트, Docker·서버, pull/fetch/checkout/reset/clean/stash, 코드·테스트 수정, 원본 복원, 커밋·푸시 모두 하지 않았습니다.
- **실행 전후 비교:**
  - git status가 같습니다.
  - `git diff` 전체 SHA-256이 같습니다(`178fb066…e15560`, `before/`·`after/`).
  - 대상 테스트 파일 해시도 그대로입니다.
- **생성한 것:** 이 폴더(`run-4/`)뿐입니다. build를 실행하지 않아 `dist`도 바뀌지 않았습니다.
- **잔여 프로세스:** wonday 경로의 node 프로세스는 0개입니다.
- **기존 보고서:** run-1·run-2·run-3 보고서와 백업 폴더는 수정하지 않았습니다.
