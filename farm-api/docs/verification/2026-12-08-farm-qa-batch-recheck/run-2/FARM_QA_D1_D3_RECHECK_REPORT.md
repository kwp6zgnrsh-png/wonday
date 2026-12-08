# 농업 QA D1·D2·D3 후속 수정 재검증 보고서 (run-2)

- 시작: 2026-12-08 11:32:54 KST
- 검증 종료: 2026-12-08 11:42:13 KST
- 보고서 작성 완료: 2026-12-08 11:43:22 KST
- 총 소요: 약 10분 28초

- 작업 폴더: `C:\Users\HCB\Desktop\wonday`, 브랜치 `main`, HEAD `30705ad039e9e85ee1f07746a97e94a05164337e`(기준과 일치)
- 후속 변경 자료: `...\farm-qa-recheck-fixes-2026-12-08\`의 `REPAIR-NOTES.txt`, `changes.json`(14개 파일). `apply_changes.py`는 실행하지 않았습니다.
- 도구: Node·npm(기존 `node_modules` 사용, `npm ci` 미실행)
- 실행 범위: 모의 fetch·jsdom 테스트, ESLint, `tsc -b && vite build`만 실행했습니다. Java, 통합 테스트, 실제 DB, Docker, 서버, 브라우저는 실행하지 않았습니다.

## 1. 결론

**조건부 통과. 기능 결함은 확인되지 않았고, 갱신되지 않은 테스트 기대값 1건 때문에 테스트 명령은 exit 1입니다.**

- D1·D2·D3는 모두 해결됐습니다. run-1에서 실패한 13건(D1 9건, D2 3건, D3 1건)과 기대값 갱신 대상 9건이 모두 통과합니다.
- 남은 실패는 `tests/farm-resume-app.test.mjs:87` 1건입니다.
  - 이번 D2 사양에 따라 초점이 "보이는 MY 메뉴 타일"로 가도록 바뀌었습니다.
  - 그런데 이 테스트는 여전히 숨겨진 '이력서 수정' 버튼을 기대합니다(3절).
  - 이 기대값을 고치기 전에는 CI의 `npm test`가 실패합니다.
- 전체 실행에서 중단된 5개 파일은 이 실패가 일으킨 메모리 고갈 때문이었습니다. 하나씩 다시 실행하니 모두 통과했습니다(297/297).
- lint와 build는 exit 0입니다.

## 2. 실행 결과

| 명령 | 종료 코드 | tests | 통과 | 실패 | 취소 | skip | 소요 |
|---|---|---|---|---|---|---|---|
| `node --test` 영향 17개 파일 | 1 | 816 (suite 73) | 815 | 1 | 0 | 0 | 81초 |
| `node --test tests/farm-resume-app.test.mjs` 단독 (재현 확인) | 1 | 16 | 15 | 1 | 0 | 0 | 35초 |
| `node --test --test-concurrency=4 tests/*.test.mjs` (162개 파일 전체) | 1 | 6,200 (suite 514) | 6,194 | 6 | 0 | 0 | 183초 |
| 중단된 5개 파일 단독 재실행 | 각 0 | 297 | 297 | 0 | 0 | 0 | 18초 |
| `npm run lint` (`eslint .`) | 0 | - | 메시지 없음 | - | - | - | 45초 |
| `npm run build` (`tsc -b && vite build`) | 0 | - | 성공 | - | - | - | 18초 |

- **영향 17개 파일:** 요청한 목록 그대로 실행했습니다. 명령은 `logs/01-affected.cmd`에 있습니다. 파일 단위 중단은 0건입니다.
- **전체 테스트:**
  - `package.json`의 `test` 스크립트(`node --test tests/*.test.mjs`)와 같은 파일 집합을 사용했습니다.
  - run-1에서 병렬 실행 중 자원이 고갈됐으므로 동시 실행 수를 4로 제한했습니다.
  - 162개 파일을 모두 포함했고, 테스트 삭제·skip·완화는 없습니다.
  - 6건의 실패 구성:
    - 기능 단언 실패 1건: `farm-resume-app.test.mjs:87`
    - 파일 단위 중단 5건: `farm-work-group-update-app/hook/model/screen`, `farm-work-period`
  - 5건이 중단될 때 로그에 `memory allocation of 108208 bytes failed`가 남았습니다. 같은 시각에 resume-app 87행이 실패 메시지를 만들며 67초 동안 메모리를 소모했습니다.
- **전체 실행 횟수:** 전체 실행은 한 번만 했습니다. 중단된 파일만 따로 다시 실행했습니다(`logs/crash-serial/`).
- **build 경고:** 500kB를 넘는 chunk 경고 1건은 기존 번들 크기 안내입니다.
- **로그:** `logs/timing.txt`, `01-affected.log`, `02-resume-app-isolated.log`, `03-full-test.log`, `04-lint.log`, `05-build.log`, `crash-serial/`

## 3. 남은 실패: `farm-resume-app.test.mjs:87`

- **테스트 이름:** "이력서 저장은 수정 버튼 초점을 복원하고 MY 지원 건수를 다시 조회하지 않음"
- **실패 단언:** 107행 `assert.equal(document.activeElement, byText(panel(), "button", "이력서 수정"))`
  - DOM 노드끼리 비교하다 실패하면, 실패 메시지를 만드는 과정에서 `RangeError: Array buffer allocation failed`가 발생합니다.
- **원인 진단:**
  - 스크래치 사본에서 해당 단언을 출력문으로 바꿔 실행했습니다(`analysis/resume-app-87-diagnosis.txt`). 저장소 파일은 바꾸지 않았습니다.
  - 저장 성공 후 MY 편집기가 닫히면 이력서 영역은 `[hidden]` 안에 들어갑니다.
  - 이때 초점은 보이는 MY 메뉴 타일(`data-profile-menu="resume"`)에 있습니다.
  - 기대값만 그 메뉴 타일로 바꾼 사본에서는 16/16이 통과했습니다. 뒤쪽 단언(지원 건수를 다시 조회하지 않음, 7 유지, 홈 이동 시 재조회)도 모두 통과했습니다.
- **분류: 테스트 기대값 미갱신(테스트 가정 오류)**
  - 요청서의 D2 사양은 "실제 MY에서는 보이는 메뉴 타일로 복원, 숨겨진 편집기로 초점 이동 금지"입니다.
  - 같은 파일 69행의 R-3 테스트는 이번에 메뉴 타일 기준으로 갱신됐습니다. 저장 경로 테스트(87행)만 갱신되지 않았습니다.
  - run-1에서 이 테스트가 통과한 것은 숨겨진 버튼에 초점이 가던 이전 동작 때문입니다.
- **최소 수정안(제가 수정하지 않았습니다):**
  - 107행의 기대값을 `container.querySelector('[data-profile-menu="resume"]')`로 바꿉니다. 테스트 이름도 사양에 맞게 바꿉니다.
  - DOM 노드 비교는 `assert.ok(a===b, "설명")` 형태로 하면, 실패해도 메모리가 고갈되지 않습니다.
- **후속 검증 범위:** 수정 후 `farm-resume-app` 단독 실행과 전체 `npm test`를 다시 실행합니다.

## 4. 소스·정적 확인

- **후속 14개 파일:**
  - 현재 파일, `staged/`, `changes.json`의 `afterSha256`이 모두 일치합니다(`static/hash-check.txt`).
  - 기존 파일 13개의 `beforeSha256`을 확인했습니다.
    - 7개는 최초 수정 결과의 해시와 같습니다.
    - 테스트 파일 6개는 HEAD와 같습니다(CRLF 기준). 이번에 처음 수정된 파일들입니다.
  - 새 파일은 `farm-applicant-resume-screen.test.mjs` 1개입니다.
- **최초 37개 중 후속 변경과 겹치지 않는 30개:** 모두 최초 수정 결과의 해시 그대로입니다. Java 7개 파일도 여기에 포함됩니다.
- **git 상태:** 수정 34개, 새로 추가된 소스·테스트 10개, 검증 문서입니다. 실행 전후로 같습니다.
- **변경 diff:** `static/followup-source.diff`, `static/followup-tests.diff`
- **CI·커버리지:** `.github`, `farm-api/ci`, `farm-api/build.gradle`의 HEAD 대비 diff는 0줄입니다(`static/ci-coverage-unchanged.txt`).
  - 임시 정책(PR에서는 통합 테스트·JaCoCo 생략, 게이트 임시 제외)은 그대로 두었고 동기화하지 않았습니다.
  - JaCoCo 재측정과 게이트 검증은 하지 않았습니다.

### 변경 내용 검토
- **D1:**
  - `useFarmApplicants.ts`에서 `blur` 숨김을 제거했습니다. 파일 내용이 HEAD와 같아졌습니다.
  - 이제 공통 훅은 `pagehide`·`visibilitychange(hidden)`에서만 숨기는데, 이것은 HEAD의 기존 동작입니다.
  - `FarmApplicantResume.tsx`는 패널 안에서 `blur`·`pagehide`·`visibilitychange(hidden)`가 오면 `opened=false`로 바꿉니다.
    - `opened`가 꺼지면 공통 훅의 owner가 바뀌어 진행 중인 요청이 abort됩니다.
    - 복귀해도 `enabled=false`라서 다시 조회하지 않습니다.
- **D2:**
  - `dismiss()`는 편집기 안 버튼에 초점이 있을 때만 복원 대상을 기록합니다.
  - 컴포넌트는 자신이 `[hidden]` 안에 있으면 초점을 주지 않습니다.
  - App의 `closeFarmProfileEditor`는 rAF에서 아래 경우에만 진입점 버튼에 초점을 줍니다: 초점이 닫힌 버튼에 그대로 있거나 body로 빠졌고, 문서가 보이는 상태일 때.
    - 진입점은 외부 진입이면 맞춤 목록의 설정 버튼, MY 진입이면 `data-profile-menu` 타일입니다.
- **D3:**
  - `farmProfileReturnToSource`가 켜져 있으면 `restoreFarmScreen()`(기존 탐색 이력 pop)을 사용합니다.
  - 꺼져 있으면 "지원한 일자리"(MY 개요)로 이동합니다.

## 5. 중점 항목별 근거 (이번 실행에서 통과한 테스트 기준)

| 항목 | 판정 | 근거 |
|---|---|---|
| 가. Alt+Tab 키가 아니라 blur·visibilitychange·pagehide로 동작 | 통과 | `farm-applicant-resume-screen`이 세 이벤트를 각각 발생시켜 확인합니다. 키 이벤트를 쓰는 코드는 없습니다. |
| 가. 이력서 본문을 창 이탈 시 숨김, 복귀 후 다시 누르기 전 자동 조회 없음 | 통과 | 위 테스트 3건: 복귀 후에도 조회 1회이고, 다시 누르면 2회입니다. |
| 가. 전체 연락처를 창 이탈 시 숨김, 늦은 응답 미표시 | 통과 | `farm-applicants-screen`의 blur 후 늦은 성공 3건, 창 비활성 상태의 클릭 차단 |
| 가. blur만으로 부모 목록·상세와 진행 중 선정 POST가 중단되지 않음 | 통과 | `farm-recruitment-close-app`의 "선정 POST 진행 중 창 blur…", "blur→focus 뒤 상세 위치 유지". run-1의 D1 9건도 모두 통과합니다. |
| 가. 이력서 조회 중 창 이탈 후 늦은 응답 미표시 | 통과 | `farm-applicant-resume-screen` "조회 중 창 이탈…": signal abort와 본문 미표시를 확인합니다. |
| 나. 응답 전후 계정 변경 시 이전 이력서 미표시, 세션 차단 | 통과 | `farm-applicant-resume-screen` "응답 전후 계정이 바뀌면…" |
| 나. 다른 지원자로 바꾸면 이전 이력서와 열린 상태 초기화 | 통과 | `farm-applicant-resume-screen` "다른 지원자로 전환하면…" |
| 나. 이전 계정의 초안·응답 차단, 권한 거절 유지 | 통과(기존 테스트) | 영향 파일의 기존 계정 전환 테스트. Java 권한 거절은 run-1 결과(6절) |
| 다. 창 전환 시 초안 유지 | 통과 | `farm-preferences-screen` "blur에서 즉시 숨김, focus 뒤 초안 보존…" |
| 다. 명시적 닫기의 폐기 확인: 취소하면 편집 유지, 승인하면 저장값으로 복귀 | 통과 | `farm-qa-navigation` "미저장 변경이 없으면…", `farm-schedule-update-screen` 174~176행(confirm false/true), 같은 파일의 "명시적 닫기 승인 후 초안을 버리고…" |
| 다. 저장 중 닫아도 보낸 요청을 중단하지 않고, 늦은 성공이 화면을 옮기지 않음 | 통과 | `farm-preferences-screen`: `signal.aborted===false`, `log==["close"]`, PUT 1회 |
| 다. 미확정 요청의 키·내용·재확인 정보 보존 | 통과(기존 테스트) | `farm-schedule-update-screen` 미확정 계열(최초 본문 재전송), `farm-recruitment-close-app` 새 키 테스트 |
| 라. 독립 편집기를 닫으면 수정 버튼으로 초점 복원 | 통과 | `farm-resume-screen`, `farm-preferences-screen`(run-1 D2 실패 2건이 통과) |
| 라. MY 편집기를 닫으면 보이는 메뉴 타일로 초점 복원 | 통과(이력서) | `farm-resume-app` 69행 R-3. 같은 동작이 87행 저장 경로에서도 확인됐지만 기대값이 갱신되지 않아 실패로 집계됩니다(3절). |
| 라. 사용자가 옮긴 초점은 빼앗지 않음 | 통과(컴포넌트 수준) | `farm-preferences-screen` 105·119행, `farm-resume-screen` 41행 |
| 라. 외부 맞춤 목록 → 설정 → 뒤로가기로 원래 목록 복귀 | 통과 | `farm-preferences-app` "일자리 맞춤 목록에서 연 관심 조건 설정의 뒤로가기…"(run-1 D3) |
| 라. 지원자 묶음·날짜 상세의 뒤로가기 유지 | 통과 | `farm-qa-navigation` "지원자 상세의 뒤로가기를…", 영향 파일 전체 통과 |
| 마. 시·분 표시, 편집하지 않은 초는 보존 | 통과 | `farm-schedule-update-screen` 213행 계열이 원래 초 단위를 기대값으로 사용합니다. `-app` 86행은 `22:00` |
| 마. 창 복귀 안내 제거, 잠금·오류 안내 유지 | 통과 | `farm-favorites-screen` 71행, `farm-home-tabs-screen` 132행(안내 없음과 함께 잠금·수동 확인 버튼 없음·복귀 재확인 단언 유지) |
| 마. 모집 취소 확인창의 인원 정보 중복 제거 | 통과 | `farm-schedule-cancellation-screen` 70행("확정 0명") |

## 6. Java (이번에 실행하지 않음, 기존 실행 근거)

- **기록 출처:** run-1(`../run-1/java/summary.txt`)
  - `compileJava compileTestJava` 성공
  - 영향 단위 테스트 7개 클래스: 88건 통과, 실패·skip 0
- **이번 확인:** Java 7개 파일(main 5개, test 2개)의 현재 해시가 run-1 당시 해시(최초 수정 결과)와 같습니다. 후속 changes.json에도 Java 파일은 없습니다.
- **판단:** 소스가 바뀌지 않아 다시 실행하지 않았습니다. 위 수치는 **이번 실행 결과가 아닙니다**.

## 7. 결함·관찰·미검증 범위

- **결함:** 없음
- **수정 필요:** 테스트 기대값 1건(3절)
- **관찰 1: D3 테스트 단언이 조건부입니다.**
  - `farm-preferences-app`의 D3 테스트는 `if(selected)`일 때만 선택된 탭을 단언합니다. 탭이 없어도 통과할 수 있습니다.
  - "원래 조건" 복귀는 맞춤 목록이 다시 보이는지로만 확인합니다.
- **관찰 2: 창 이탈 이벤트별 동작 차이**
  - 공통 훅은 `visibilitychange(hidden)`·`pagehide`가 오면 여전히 부모 지원자 자료를 숨기고 진행 중 조회를 abort합니다. 다른 탭 이동이나 최소화가 여기에 해당합니다.
  - 이것은 HEAD와 같은 기존 설계입니다.
  - 이번 사양은 "blur만으로 중단 금지"이므로 결함으로 보지 않았습니다.
  - 탭 이동이나 최소화 중에 진행 중인 선정 POST가 어떻게 되는지는 이번 영향 테스트가 직접 확인하지 않습니다.
- **미검증 1: App 수준의 일부 초점 동작**
  - 외부 맞춤 목록에서 닫은 뒤 설정 버튼으로 초점이 돌아오는지 확인하는 테스트가 없습니다.
  - MY 맞춤설정 편집기를 닫은 뒤 메뉴 타일로 초점이 가는지 확인하는 테스트가 없습니다.
  - App의 rAF 단계에서 사용자가 옮긴 초점을 존중하는지 확인하는 테스트가 없습니다.
- **미검증 2:** 통합 테스트, 실제 DB·보안 필터 체인, 실제 브라우저(실제 Alt+Tab·최소화)는 금지 범위라 실행하지 않았습니다.
- **미검증 3:** run-1에서 지적한 테스트 없는 코드(화면 위치 복원, 최근 본 공고의 계정 분리, 새 엔드포인트의 HTTP 수준 동작)는 이번 범위에서 새로 검증하지 않았습니다.

## 8. 변경 상태

- **실행 전후 비교:**
  - git status가 같습니다.
  - `git diff` 전체 SHA-256이 같습니다(`47f5bc9f…84b4eb`, `before/`, `after/`).
- **수정하지 않은 것:**
  - 제품 코드, 테스트, 패키지, run-1 보고서, 백업 폴더
  - `apply_changes.py` 미실행. 스테이징·커밋·푸시·GitHub 설정 변경 없음
- **생성한 것:**
  - 이 폴더(`run-2/`)
  - `user-web/dist`: build 결과물이며 `.gitignore` 대상입니다.
- **진단용 사본:**
  - 스크래치 폴더에만 만들었습니다. `node_modules` junction은 링크만 제거했고 원본은 그대로입니다.
- **잔여 프로세스:** 이번 검증이 띄운 node 프로세스는 남아 있지 않습니다. 남아 있는 2개는 다른 앱(Codex)의 프로세스입니다.
- **다른 worktree:** 접근하지 않았습니다.
