# PR #158 D-1 lint 수정 후 재검증 (2026-12-05)

## 결론

| 단계 | 명령 | 결과 | 종료 코드 |
|---|---|---|---|
| 1. 영향 테스트 (hook) | `node --test tests/farm-job-server-search-hook.test.mjs` | 98/98 통과 | 0 |
| 1. 영향 테스트 (screen) | `node --test tests/farm-job-server-search-screen.test.mjs` | 143/143 통과 | 0 |
| 1. 영향 테스트 (App) | `node --test tests/farm-job-server-search-app.test.mjs` | 41/41 통과 | 0 |
| 2. 전체 단위 테스트 | `npm.cmd test` | 6,504/6,504 통과 (suites 542) | 0 |
| 3. 전체 lint | `npm.cmd run lint` | **오류·경고 0건** | 0 |
| 4. 타입 검사·빌드 | `npm.cmd run build` | 통과 (기존 청크 크기 경고만) | 0 |

- D-1(`react-hooks/set-state-in-effect` 오류)과 W-1(`memberId` 불필요 의존성 경고)이 모두 해소됐다.
- 단계 1의 수는 단계 2에 포함돼 있다. 두 수를 더하지 않는다.
- 이전 `pr158-full-recheck` 결과(lint 실패)는 수정 전 코드의 결과다. 이번 결과와 합치지 않는다.
- **결함 없음.**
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
| 미스테이징 | 4개 (`FarmPostingRegionPanel.tsx`, 화면·App 테스트(MM), `docs/farm-region-editor-focus.md`) |
| 추적 안 됨 | 검증 기록 3개 폴더(`main-merge-recheck`, `pr158-full-recheck`, `pr158-lint-fix`) |

이전 전체 검증(`pr158-full-recheck/after/target-hashes.txt`)과 비교하면, 그 뒤로 바뀐 파일은 `FarmPostingRegionPanel.tsx` 하나뿐이다.

- sha256은 `41a7c6db…`다. `pr158-lint-fix/CHANGE_NOTES.md`에 적힌 값과 같다.
- 테스트 파일, 문서, `package.json`·`package-lock.json`은 바뀌지 않았다.
- 따라서 테스트 기대값도 바뀌지 않았다.

## D-1 수정 내용 확인 (`FarmPostingRegionPanel.tsx`, 인덱스 대비 미스테이징 diff)

이전 코드는 다음과 같았다.

```tsx
const close = useCallback(() => { ... }, [memberId, postingId]);
useLayoutEffect(() => () => close(), [sourceLoading, sourceToken, close]);
useEffect(() => { if (actions.sessionError?.sessionChanged) close(); }, [actions.sessionError, close]);
```

현재 코드는 다음과 같다(15행, 31행, 50행).

```tsx
const sessionChanged = actions.sessionError?.sessionChanged === true;
const close = useCallback(() => { ... }, [postingId]);
useLayoutEffect(() => () => close(), [sourceLoading, sourceToken, identity, sessionChanged, close]);
```

- effect 본문에서 `close()`를 부르던 경로가 없어졌다.
  - 이제 정리는 layout effect의 정리 함수에서만 실행된다.
  - 실행 시점은 원본 로딩·원본 토큰·회원/공고(`identity`)·인증 거절 여부가 바뀔 때다.
- `sessionChanged`는 boolean으로 정규화돼 있다.
  - 그래서 일반 대기(`null`)나 500 오류처럼 `sessionChanged`가 false인 상태 변화에서는 정리가 실행되지 않는다. 초안 유지 정책이 그대로다.
- 회원이 바뀌면 `identity`가 새 객체가 되므로 정리가 실행된다.
  - 그래서 `close`에서 쓰지 않던 `memberId` 의존성을 지워도 회원 변경 시 정리가 유지된다.
- `sessionChanged`가 true에서 false로 돌아갈 때도 정리 함수가 한 번 더 실행된다.
  - 이때는 편집 모드가 이미 비어 있어 표시에는 변화가 없다(관찰 O-2).
- 닫기 버튼(127~128행 부근)은 이전 검증 때와 같다.

## 실행 환경

- Node v26.13.1, npm 11.20.0. CI의 Node 26.13.1과 같다.
- `user-web/node_modules`는 이 worktree 전용 일반 폴더다(`LinkType` 비어 있음).
  - 설치·갱신은 하지 않았다.
  - 잠금 파일 sha256은 실행 전후로 같다.
- 명령의 안전성 확인은 직전 기록(`pr158-full-recheck`)과 같고, 설정 파일도 바뀌지 않았다.
  - `npm test`는 `node --test tests/*.test.mjs`다. 서버 포트, DB, Playwright는 쓰지 않는다.
  - `lint`는 `eslint .`이다.
  - `build`는 `tsc -b`(noEmit)와 `vite build`다.
- 테스트 실행 프로세스에만 다음을 지정했다. 임시 캐시는 실행 뒤 삭제했다.
  - `FARM_TEST_VITE_CACHE_DIR=<이 폴더>/.vite-cache-tmp`
  - `FARM_TEST_VITE_CONFIG_LOADER=runner`
- 자격 증명·`.env` 값은 로그에 출력되지 않았다.

## 단계 1: 영향 테스트

| 파일 | 실행 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 |
|---|---|---|---|---|---|---|
| farm-job-server-search-hook.test.mjs | 98 | 98 | 0 | 0 | 0 | 0 |
| farm-job-server-search-screen.test.mjs | 143 | 143 | 0 | 0 | 0 | 0 |
| farm-job-server-search-app.test.mjs | 41 | 41 | 0 | 0 | 0 | 0 |

### 중점 검증별 결과

| 확인 항목 | 근거 테스트 (기대값 변경 없음) | 결과 |
|---|---|---|
| D-1 오류·`memberId` 경고 해소 | 단계 3 lint: 오류·경고 0건 | 해소 |
| 일반 인증 대기·500에서 초안·편집 상태 보존 | 화면 "창 전환은 지역 선택을 보관하고…"(확인 대기 지연), "복귀 확인 500은 초안을 가린 채 보관하고 재확인 성공 뒤 복원", "[PR158 P2] 지역 인증 반복 500…"(500 반복 중 소유권 유지) | 통과 |
| 회원·공고 변경, 인증 거절 시 편집창·소유권 정리 | 화면 "편집 중 창 전환 후 다른 고용주/근로자 역할/로그아웃 확인은 …복원하지 않음" 3건(`!farmEmployerModalOwners.has`), "[D-4 보강] 조회 중 변경 뒤 … → 숨김·늦은 응답 무시·소유권 해제" 3건, "저장 중 …" 3건, App의 계정 변경 테스트 | 통과 |
| 인증 완료 전 개인정보 숨김 | 위 테스트들의 주소·지역 미표시 단언, 훅 "blur는 전송 중 PUT…"(`states` 비어 있음) | 통과 |
| 숨긴 편집 닫기 뒤 작업군 창 열림 | 화면 "[PR158 P2] 지역 인증 반복 500·작업군 인증 성공…" | 통과 |
| 늦은 인증 성공이 닫은 창을 다시 열지 않음 | 같은 테스트(늦은 성공 뒤 `dialogs()===1`, 지역 창 없음) | 통과 |
| 닫기·복귀 중 초안·이전 성공·미확정·최초 본문 보존 | "[PR158 P2] 숨긴 편집 닫기는 승인된 PUT을 취소하지 않고…", "[PR158 P2] 미확정 편집을 숨긴 채 닫아도…", App "[PR158 CI] …" 3건 | 통과 |
| blur는 PUT 유지, pagehide는 중단 | App "[PR158 CI] blur 중 승인된 PUT 유지…", App "pagehide → 중단·창 닫힘, 복귀 뒤 미확정만", 훅 "pagehide → 중단·숨김…", 훅 "blur는 전송 중 PUT과 최초 본문을 유지…" | 통과 |
| 사용자 조작 없는 PUT 재전송 없음 | "미확정 저장의 창 전환은 … 자동 PUT을 보내지 않음", 위 P2·CI 테스트의 PUT 횟수 단언 | 통과 |
| 모달 소유권·inert·포커스 정리 | 화면 공통 `afterEach`(언마운트 뒤 소유권 없음, `[inert]` 0개), P2 테스트의 패널 포커스 단언 | 통과 |
| 예상 밖 요청·콘솔 오류·스토리지·계정 보호 검사 | 세 파일의 공통 `afterEach`와 계정 보호 기대값. 이번에는 테스트 파일이 바뀌지 않았다 | 유지·통과 |

## 단계 2: 전체 단위 테스트 (`npm.cmd test`)

| 실행 | 통과 | 실패 | 취소 | 건너뜀 | todo | suites | 시간 | 종료 코드 |
|---|---|---|---|---|---|---|---|---|
| 6,504 | 6,504 | 0 | 0 | 0 | 0 | 542 | 약 295.7초 | 0 |

- 출력의 React key 경고(`GlobalHome`) 1건은 직전 기록과 같은 기존 경고다. 테스트 실패는 아니다.
- 실행 시간은 직전(약 128.7초)보다 길었다. 실패나 취소는 없었다(관찰 O-3).

## 단계 3: 전체 lint (`npm.cmd run lint`)

```
> user-web@0.0.0 lint
> eslint .
```

- 출력된 문제가 없고 종료 코드는 0이다.
- 직전 기록의 error 1건(D-1)과 warning 1건(W-1)이 모두 사라졌다.

## 단계 4: 타입 검사·빌드 (`npm.cmd run build`)

- `tsc -b` 오류 없음. `vite build` 성공(`✓ built`). 종료 코드 0.
- 기존 청크 크기 경고(`index-*.js` 1,707 kB, gzip 538 kB)만 있다.

## 결함·환경 문제·관찰 사항

- **결함:** 없음.
- **환경 문제:** 없음.
- **관찰**
  - **O-1. 직접 Vite를 만드는 테스트의 캐시**
    - 일부 테스트 파일이 `viteServer()` 도우미 대신 `createServer`를 직접 호출한다. 이들은 이번에도 이 worktree의 `user-web/node_modules/.vite`(17:05)와 `.vite-temp`(17:07)를 갱신했다.
    - 이 `node_modules`는 이 worktree 전용 일반 폴더다.
    - 다른 worktree(`farm-public-list-focus`)의 `node_modules/.vite`·`.vite-temp` 수정 시각은 2026-12-04 10:18 그대로다. 수정 시각을 읽기만 해서 확인했다.
  - **O-2. `sessionChanged`가 true→false로 돌아갈 때도 정리 함수가 실행된다.**
    - 해당 시점에는 이미 편집이 닫혀 있다.
    - 다만 그 사이 사용자가 새로 연 준비 조회가 있다면 `cancelRead`로 취소될 수 있다. 인증 거절 상태에서는 편집기를 열 수 없으므로 실제로 일어날 가능성은 낮아 보인다.
    - 이 경계를 직접 다루는 테스트는 없다.
  - **O-3.** 전체 테스트 시간이 직전보다 약 2.3배 길었다. 기기 부하 차이로 보이며, 실패나 시간 초과는 없었다.
  - **O-4. 이전 기록의 공백은 그대로다.**
    - F-1: 일반 blur 중 저장 재확인 GET
    - F-2: 저장 중 탭 숨김의 화면 동작
    - O-2(이전 보고서): 같은 `/auth/me`에 1회용 응답의 소비 순서로 지역·작업군 인증을 나누는 구조
    - 실제 브라우저의 이벤트 순서

## 실행하지 않은 범위

- CI의 `npm run test:browser`, `npm run test:banking-production` (Playwright·실제 브라우저·운영 빌드)
- admin-web, won-banking-web, 백엔드 CI 작업
- 실제 DB·서버·통합 테스트

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256(`13c9356b…`)·스테이징 수 | 같음 |
| MERGE_HEAD, MERGE_MSG sha256, MERGE_MODE, 스테이징 diff sha256(`16d14044…`), 미스테이징 4·미해결 0 | 같음 |
| 스테이징 목록 180줄 | 같음 |
| 미스테이징 목록·미스테이징 diff sha256 | 같음 |
| `git status --porcelain -uall` (이 폴더 제외) | 같음 |
| 추적 파일과 추적 안 된 비무시 파일 4,379개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일). 이전 기록 포함 |
| 대상 파일 sha256 (`target-hashes.txt`) | 같음 |
| `git diff --check` / `git diff --cached --check` | 모두 종료 코드 0 |

대상 파일은 다음과 같다.

- 패널, 훅, 테스트 3개, 문서
- `package.json`, `package-lock.json`
- 이전 보고서 4개, `CHANGE_NOTES.md`

### 생성·갱신된 무시 파일 (스테이징하지 않음)

| 경로 | 실행 전 → 후 수정 시각 | 원인 |
|---|---|---|
| `user-web/dist/` | 16:56 → 17:07 | `vite build` |
| `user-web/node_modules/.tmp/` (tsbuildinfo) | 16:56 → 16:56 (폴더 시각 동일, 내부 파일 갱신 가능) | `tsc -b` |
| `user-web/node_modules/.vite/` | 16:54 → 17:05 | 전체 테스트 일부 파일 (O-1) |
| `user-web/node_modules/.vite-temp/` | 16:56 → 17:07 | 전체 테스트 일부 파일 (O-1) |
| 이 기록의 `logs/` | 새로 생성 | `.gitignore`의 `logs` 규칙 |

- 스테이징·스테이징 해제·병합 완료·병합 취소·브랜치 전환·reset·clean·stash·커밋·푸시는 하지 않았다.
- 다른 worktree는 수정하지 않았다. 수정 시각만 읽기 전용으로 확인했다.
- 제품 코드·테스트·기존 검증 기록은 수정하지 않았다.

## 생성한 파일 (`pr158-lint-recheck/` 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`, `after/`
  - `git.txt`, `status.txt`, `shared-cache.txt`, `target-hashes.txt`
  - `merge.txt`, `staged-name-status.txt`, `unstaged-name-status.txt`, `unstaged-diff.sha256`, `generated-mtimes.txt`
  - before에는 `hashes.txt`·`versions.txt`, after에는 `changed-files.txt`
- `logs/` (Git 무시 대상)
  - `step1-affected/`: 3개 파일의 `.cmd`, `.log`
  - `step2-full/`: `npm-test.cmd`, `npm-test.log`
  - `step3-lint/`: `lint.cmd`, `lint.log`
  - `step4-build/`: `build.cmd`, `build.log`
