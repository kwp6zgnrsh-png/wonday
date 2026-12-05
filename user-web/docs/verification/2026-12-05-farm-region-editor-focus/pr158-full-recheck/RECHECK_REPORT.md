# PR #158 CI 기대값·P2 모달 소유권 수정 재검증 (2026-12-05)

## 결론

| 단계 | 명령 | 결과 | 종료 코드 |
|---|---|---|---|
| 1. 영향 테스트 (hook) | `node --test tests/farm-job-server-search-hook.test.mjs` | 98/98 통과 | 0 |
| 1. 영향 테스트 (screen) | `node --test tests/farm-job-server-search-screen.test.mjs` | 143/143 통과 | 0 |
| 1. 영향 테스트 (App) | `node --test tests/farm-job-server-search-app.test.mjs` | 41/41 통과 | 0 |
| 2. 전체 단위 테스트 | `npm.cmd test` | 6,504/6,504 통과 (suites 542) | 0 |
| 3. lint | `npm.cmd run lint` | **실패: error 1, warning 1** | **1** |
| 4. 타입 검사·빌드 | `npm.cmd run build` | 통과 (청크 크기 경고만) | 0 |

- 단계 1의 수는 단계 2에 이미 포함돼 있다. 두 수를 더하지 않는다.
- 이번 PR158 수정(닫기 버튼, App 기대값 분리, 회귀 테스트)은 영향 테스트와 전체 테스트에서 모두 통과했다.
- **결함(CI 차단)**: lint 오류 1건이 있다(D-1).
  - 이번 PR158 수정분이 아니라, 같은 PR에 들어 있는 직전 커밋 `7f03bbf`(Alt+Tab 초안 유지)가 추가한 줄이다.
  - 그래도 CI의 `npm run lint`가 실패하므로 PR #158을 통과시키지 못한다.
- 이 결과는 jsdom과 모의 fetch를 쓴 단위 테스트, 정적 lint, 타입 검사·빌드다. Playwright, 실제 브라우저, 서버, DB 검증은 하지 않았다.

## 작업 대상과 병합 상태 (실행 전 확인, 요청서와 일치)

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-region-editor-focus\wonday` |
| 브랜치 | `codex/farm-region-editor-focus` |
| HEAD | `7f03bbfc70e513654fcf44ad72cf404e76ac56d3` |
| MERGE_HEAD | `f7ff747a818a6d6269dad1d4d42ef15fb811e0bd` (= `origin/main`) |
| MERGE_MODE | `no-ff` |
| 스테이징 | 180개 |
| 미해결 충돌 | 0 |
| 미스테이징 | 4개 |
| 추적 안 됨 | 이전 기록 `main-merge-recheck/` |

미스테이징 4개 파일은 다음과 같다.

- `FarmPostingRegionPanel.tsx`
- `farm-job-server-search-screen.test.mjs` (MM)
- `farm-job-server-search-app.test.mjs` (MM)
- `docs/farm-region-editor-focus.md`

## 실행 환경과 사전 확인

### 버전과 의존성

- Node v26.13.1, npm 11.20.0. CI의 `node-version: '26.13.1'`(ci-cd.yml 104행)과 같다.
- `user-web/node_modules`는 이 worktree의 일반 폴더다. junction·심볼릭 링크가 아니다(`LinkType` 비어 있음).
- 의존성은 설치·갱신하지 않았다.
- `package.json`·`package-lock.json`의 sha256은 실행 전후로 같다.

### 명령별 안전성

- `npm test`는 `node --test tests/*.test.mjs`(160개 파일)이다.
  - 서버·DB 관련 문자열을 검색해 확인했다.
    - `createServer`가 있는 6개 파일은 Vite의 `middlewareMode`만 쓴다. 포트를 열지 않는다.
    - `farm-job-server-search-batch-tool.test.mjs`는 `spawnSync`로 SQL 생성 도구를 OS 임시 폴더에서 실행한다. 만든 SQL은 글자로만 확인하고 DB에 실행하지 않는다.
  - Playwright(`tests/browser`, `tests/production`)는 `*.test.mjs` 패턴에 포함되지 않는다.
- `npm run lint`는 `eslint .`이다.
- `npm run build`는 `tsc -b && vite build`다.
  - tsconfig 두 파일 모두 `noEmit: true`다.
  - vite build는 `dist/`에만 출력한다.
- 실제 DB·서버·통합 테스트로 이어지는 명령은 없었다.

### 캐시 격리

- 테스트 실행 프로세스에만 다음을 지정했다.
  - `FARM_TEST_VITE_CACHE_DIR=<이 폴더>/.vite-cache-tmp`
  - `FARM_TEST_VITE_CONFIG_LOADER=runner`
- 두 변수의 지원 여부는 `tests/farm-login-support.mjs`의 `viteServer()`에서 확인했다.
- 임시 캐시는 실행 뒤 삭제했다.
- 로그에 자격 증명·`.env` 값은 출력되지 않았다.
  - 테스트 지원 코드가 `VITE_*` 셸 값을 지우고 `envDir:false`를 쓴다.

## 단계 1: 영향 테스트

| 파일 | 실행 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 |
|---|---|---|---|---|---|---|
| farm-job-server-search-hook.test.mjs | 98 | 98 | 0 | 0 | 0 | 0 |
| farm-job-server-search-screen.test.mjs | 143 | 143 | 0 | 0 | 0 | 0 |
| farm-job-server-search-app.test.mjs | 41 | 41 | 0 | 0 | 0 | 0 |

- 화면 테스트는 직전 기록(main-merge-recheck)의 140개에 `[PR158 P2]` 3건이 더해졌다.
- App 테스트의 변경 내용은 다음과 같다.
  - 기존 `for (const ev of ["blur", "pagehide"])` 1개 반복문(2개 사례)을 나눴다.
    - pagehide 사례는 같은 기대(PUT 중단, 창 닫힘, 미확정만 표시, "저장했어요" 없음)로 유지했다.
    - blur 사례는 `[PR158 CI]` 3건으로 대체했다.
  - 그 밖의 기존 테스트는 바뀌지 않았다.

### 중점 검증별 결과

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| 지역 인증만 반복 500, 작업군 인증은 성공 | 화면 "[PR158 P2] 지역 인증 반복 500·작업군 인증 성공…": 지역 `ME_URL`에 500을 1회씩 등록하고, "작업군 수정" 버튼 활성을 단언 | 통과 (관찰 O-2 참고) |
| 인증 실패 중 주소·선택값 숨긴 채 닫기 가능 | 같은 테스트의 `hidden()`(창 없음, 주소·이천시·41500 없음) 뒤 "보관한 지역 편집 닫기" | 통과 |
| 닫은 뒤 소유권 해제, 작업군 창 실제로 열림 | 같은 테스트: `!farmEmployerModalOwners.has(document)`, 포커스가 패널로 이동, 작업군 창 `dialogs()===1`(`aria-label="공고 작업군 수정"`) | 통과 |
| 늦은 지역 인증 성공이 창을 다시 열거나 겹치지 않음 | 같은 테스트: 늦은 성공 뒤에도 `dialogs()===1`, 지역 창 `null` | 통과 |
| 명시적으로 다시 열면 초안 복원, 재동의 요구 | 같은 테스트: Escape 뒤 트리거로 다시 열면 `district()===CHOICE`, 체크 해제, PUT 0 | 통과 |
| 숨긴 편집을 닫아도 승인된 PUT 유지, 배경 성공은 확인 전 숨김 | 화면 "[PR158 P2] 숨긴 편집 닫기는 승인된 PUT을 취소하지 않고…": `aborted===false`, 완료 뒤에도 "최근 저장 응답" 없음 → 재확인 뒤 표시, PUT 1회·본문 동일 | 통과 |
| 이전 성공·미확정·최초 본문 보존, 자동 PUT 없음 | 화면 "[PR158 P2] 미확정 편집을 숨긴 채 닫아도…": 재확인 뒤 창 0·PUT 1, 비교 열기로 초안 잠김, 재확인 버튼에서만 두 번째 PUT(본문 동일). App "[PR158 CI] blur 뒤 통신 결과 미확정도…" | 통과 |
| blur와 pagehide의 중단 정책 각각 검증 | App "pagehide → 중단·창 닫힘, 복귀 뒤 미확정만"(중단), App "[PR158 CI] blur 중 승인된 PUT 유지…"(유지·같은 고용주 복귀 뒤 성공), 훅·화면의 기존 pagehide/blur 테스트 | 통과 |
| 저장 전 초안 복구·재동의 (App 수준) | App "[PR158 CI] 저장 전 확인창의 blur는 초안을 복구하고 재동의 전 새 PUT 없음" | 통과 |
| 다른 회원·역할 변경·로그아웃에서 미복원 | 화면 "편집 중 창 전환 후 …" 3건, "저장 중 …" 3건, "[D-4 보강] 조회 중 변경 뒤 …" 3건, App의 기존 계정 변경 테스트 | 통과 |
| 모달 소유권·inert·포커스 정리 | 화면 공통 `afterEach`(언마운트 뒤 소유권 없음, `[inert]` 0개), 위 P2 테스트의 포커스 이동 | 통과 |
| 예상 밖 요청·콘솔 오류·스토리지·계정 보호 검사 유지 | 세 파일의 공통 `afterEach`는 이번 diff에 없다(바뀌지 않음). 모든 테스트 뒤 통과 | 유지 |

### 소스 확인 (`FarmPostingRegionPanel.tsx` 127~128행)

- "보관한 지역 편집 닫기"는 다음 조건을 모두 만족할 때만 표시된다.
  - `!away && mode && baseScope === identity && !actions.sessionError?.sessionChanged`
  - 즉 인증 대기·일반 실패 상태이고, 숨긴 편집이 같은 회원·공고 범위에 있을 때다. 인증 거절·계정 변경 때는 표시되지 않는다.
- 누르면 기존 `close()`를 부른 뒤 `panel.focus()`로 포커스를 옮긴다.
  - `close()`는 읽기 요청만 취소한다(`cancelRead`).
  - 모드·기준값을 비우고 자기 소유권만 삭제한다.
  - 훅의 장부(초안·성공·미확정·요청)와 쓰기 요청은 건드리지 않는다.

## 단계 2: 전체 단위 테스트 (`npm.cmd test`)

| 실행 | 통과 | 실패 | 취소 | 건너뜀 | todo | suites | 시간 | 종료 코드 |
|---|---|---|---|---|---|---|---|---|
| 6,504 | 6,504 | 0 | 0 | 0 | 0 | 542 | 약 128.7초 | 0 |

요청서가 구분해 달라고 한 항목의 결과는 다음과 같다.

- 다른 App 테스트에 남은 이전 blur 기대값: 실패가 없으므로 해당 사례는 없다.
- 누락된 API mock: 해당 없음. 각 파일의 예상 밖 요청 검사도 실패하지 않았다.
- 안내 문구·선택자 불일치: 해당 없음.

로그에 다음 경고가 있다. 테스트 실패는 아니다.

- React `Each child in a list should have a unique "key" prop` (`GlobalHome`) 1건. banking 관련 테스트 출력이다(관찰 O-3).
- Node `ExperimentalWarning: localStorage is not available because --localstorage-file was not provided`

## 단계 3: lint (`npm.cmd run lint`) — 실패

```
src/domains/farm/components/FarmPostingRegionPanel.tsx
  30:6   warning  React Hook useCallback has an unnecessary dependency: 'memberId' ...  react-hooks/exhaustive-deps
  50:63  error    Error: Calling setState synchronously within an effect can trigger cascading renders  react-hooks/set-state-in-effect
✖ 2 problems (1 error, 1 warning)
```

### D-1. `react-hooks/set-state-in-effect` 오류 (CI 차단 결함)

- **위치**: `user-web/src/domains/farm/components/FarmPostingRegionPanel.tsx` 50행

  ```tsx
  useEffect(() => { if (actions.sessionError?.sessionChanged) close(); }, [actions.sessionError, close]);
  ```

  - `close()`가 `setPreparing`, `setMode`, `setBase`, `setBaseScope`, `setConfirmed`를 effect 본문에서 동기적으로 호출한다.
- **출처**
  - 기준점 `009a3ee`와 `origin/main`의 이 파일에는 이 줄이 없다.
  - HEAD `7f03bbf`(fix: 검색 지역 보완 창의 Alt+Tab 초안 유지)가 추가했다.
  - 이번 미스테이징 수정(127~128행 닫기 버튼)과는 무관하다.
- **영향**: CI(ci-cd.yml 113~116행)는 `npm run test` 다음에 `npm run lint`를 실행한다. PR #158의 user-web 작업은 이 단계에서 실패한다.
- **재현**: 이 worktree의 `user-web`에서 `npm.cmd run lint`를 실행한다.
  - 기대값: 종료 코드 0
  - 실제 결과: 종료 코드 1, error 1건
- **수정 방향**(직접 수정하지 않음)
  - effect에서 `close()`를 부르지 않는 방향이 후보다.
    - 세션 변경 표시를 렌더 중 파생값으로 다룬다. 이미 모달은 `actions.ready`와 `baseScope`로 가려진다.
    - 또는 상태 정리를 세션 변경을 감지하는 쪽(훅의 `block`/이벤트 콜백)에서 처리한다.
  - 이 effect를 지우면 계정 변경 시 소유권 해제가 빠질 수 있다. 대체 방식이 소유권 해제를 유지하는지 계정 변경 테스트(화면 "편집 중 창 전환 후 …" 3건 등)로 확인해야 한다.

### W-1. `react-hooks/exhaustive-deps` 경고 (CI 비차단)

- **위치**: 같은 파일 30행. `close`의 `useCallback` 의존성 `[memberId, postingId]`에 본문에서 쓰지 않는 `memberId`가 있다.
- 이 줄도 `7f03bbf`에서 추가됐다.
- 회원이 바뀔 때 `close`의 정체성을 바꿔 `useLayoutEffect` 정리 함수로 닫게 하려는 의도로 보인다. 경고만 나오므로 lint 종료 코드에는 영향이 없다.
- D-1을 고칠 때 회원 변경 시 닫기를 명시적인 방식으로 함께 정리하는 것이 좋다.

## 단계 4: 타입 검사·빌드 (`npm.cmd run build`)

- `tsc -b` 오류 없음. `vite build`도 성공했다(`✓ built`). 종료 코드 0.
- 경고: `Some chunks are larger than 500 kB after minification`
  - `index-*.js` 1,707 kB(gzip 538 kB)
  - 이번 수정과 무관한 기존 번들 크기 경고다.

## 결함·환경 문제·관찰 사항

- **결함**
  - D-1(lint error, CI 차단). 출처는 `7f03bbf`다. 이번 PR158 수정분에는 결함이 없다.
- **환경 문제**: 없음. 설치·버전·캐시 관련 실패는 없었다.
- **관찰**
  - **W-1.** lint 경고(위 참고).
  - **O-1. 전체 테스트 중 이 worktree의 `user-web/node_modules/.vite`와 `.vite-temp`가 생겼다(16:54~16:56).**
    - 일부 테스트 파일(`farm-applicant-schedule`, `farm-employer-jobs`, `farm-registration`, `farm-salary-account`, `farm-search`, `farm-work-period`)이 `viteServer()` 도우미를 쓰지 않고 `createServer`를 직접 호출한다. 그래서 `FARM_TEST_VITE_CACHE_DIR`이 적용되지 않는다.
    - 이 `node_modules`는 이 worktree 전용 일반 폴더라 다른 worktree에는 영향이 없다.
  - **O-2. "지역 인증만 실패, 작업군 인증 성공"의 분리 방식.**
    - 두 기능이 같은 `/api/farm/auth/me`를 쓴다.
    - 테스트는 1회용 500 응답(`fx.on`)의 소비 순서로 지역 쪽만 실패시킨다.
    - 현재 순서에서는 통과하지만, 호출 순서가 바뀌면 의도와 다른 쪽이 실패할 수 있는 구조다.
  - **O-3.** 전체 테스트 출력에 React key 경고(`GlobalHome`) 1건이 있다. banking 화면이며 이번 수정과 무관하다.
  - **O-4. 이전 기록의 F-1·F-2 공백은 그대로다.**
    - F-1: 일반 blur 중 저장 재확인 GET
    - F-2: 저장 중 탭 숨김의 화면 동작
    - F-4(실제 브라우저의 이벤트 순서)도 여전히 실제 브라우저 검증이 필요하다.

## 실행하지 않은 범위

- CI의 다음 단계: `npm run test:browser`, `npm run test:banking-production` (Playwright·실제 브라우저·운영 빌드 검증)
- admin-web, won-banking-web, 백엔드 CI 작업
- 실제 DB·서버·통합 테스트
- lint 오류를 고친 뒤의 재실행

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256(`13c9356b…`)·스테이징 수 (`git.txt`) | 같음 |
| MERGE_HEAD, MERGE_MSG sha256, MERGE_MODE, 스테이징 diff sha256(`16d14044…`), 미스테이징 4·미해결 0 (`merge.txt`) | 같음 |
| 스테이징 목록 180줄 (`staged-name-status.txt`) | 같음 |
| 미스테이징 목록·미스테이징 diff sha256 | 같음 |
| `git status --porcelain -uall` (이 폴더 제외) | 같음 |
| 추적 파일과 추적 안 된 비무시 파일 4,358개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일). 이전 기록 포함 |
| 대상 파일 sha256 (`target-hashes.txt`) | 같음 |
| `git diff --check` / `git diff --cached --check` | 모두 종료 코드 0 |

대상 파일은 다음과 같다.

- 수정 4개 파일
- 훅 소스·훅 테스트
- `package.json`, `package-lock.json`
- 이전 보고서 3개

### 생성된 무시 파일 (커밋 대상 아님, 스테이징하지 않음)

| 경로 | 생성 원인 |
|---|---|
| `user-web/dist/` (약 7.9MB) | `vite build` |
| `user-web/node_modules/.tmp/tsconfig.app.tsbuildinfo`, `tsconfig.node.tsbuildinfo` | `tsc -b` |
| `user-web/node_modules/.vite/`, `.vite-temp/` | 전체 테스트의 일부 파일 (관찰 O-1) |
| 이 기록의 `logs/` | `.gitignore`의 `logs` 규칙 |

- 스테이징·스테이징 해제·병합 완료·병합 취소·브랜치 전환·reset·clean·stash·커밋·푸시는 하지 않았다.
- 다른 worktree는 건드리지 않았다.
- 제품 코드·테스트·기존 검증 기록은 수정하지 않았다.

## 생성한 파일 (`pr158-full-recheck/` 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`, `after/`
  - `git.txt`, `status.txt`, `shared-cache.txt`, `target-hashes.txt`
  - `merge.txt`, `staged-name-status.txt`, `unstaged-name-status.txt`, `unstaged-diff.sha256`
  - before에는 `hashes.txt`·`versions.txt`, after에는 `changed-files.txt`
- `logs/` (Git 무시 대상)
  - `step1-affected/`: 3개 파일의 `.cmd`, `.log`
  - `step2-full/`: `npm-test.cmd`, `npm-test.log`
  - `step3-lint/`: `lint.cmd`, `lint.log`
  - `step4-build/`: `build.cmd`, `build.log`
