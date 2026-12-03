# D-1·D-2·D-3 재검증 (2026-12-03)

판정: **D-1·D-2·D-3 해결 확인. 새 결함 D-4(낮음) 1건.**

- 작업 폴더 `C:\Users\HCB\.codex\worktrees\farm-job-search\wonday`
- 브랜치 `codex/farm-job-search`, HEAD `342d90f423f0e7267fe453e44b3b206b899d33c0`, 시작 시 staged 0 (`before/git.txt`, `before/status.txt`)

## 파일별 결과

서로 다른 실행을 합산하지 않았다.

| 파일 | 받은 상태 | 보강 후 최종 |
|---|---|---|
| farm-job-server-search-hook | 62/62, exit 0 | 85/85, exit 0 |
| farm-job-server-search-screen | 56/56, exit 0 | 96/98, exit 1 (D-4 2건) |
| farm-job-server-search-app | 25/25, exit 0 | 29/29, exit 0 |

정적 검사: tsc, 변경 소스 3개 ESLint, 테스트 3개 `node --check`, `git diff --check`(추적 파일만) 모두 exit 0 (`logs/static.log`).

## 실행 명령 (user-web 폴더)

환경: `FARM_TEST_VITE_CACHE_DIR=<검증 전용 임시 폴더>`, `FARM_TEST_VITE_CONFIG_LOADER=runner`

- `node --test tests/farm-job-server-search-hook.test.mjs`
- `node --test tests/farm-job-server-search-screen.test.mjs`
- `node --test tests/farm-job-server-search-app.test.mjs`
- `node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false`
- `node node_modules/eslint/bin/eslint.js --no-cache <변경 소스 3개>`

로그: `logs/as-received`(받은 상태), `logs/final`(최종), `logs/authoring/1`(작성 중 실행, 판정 제외). 로그의 줄 끝 공백은 저장할 때 지웠다.

## 확인한 동작

- D-1: 재확인의 로그인 확인·보안 토큰이 404·409면 PUT 없이 미확정·최초 본문·초안·새 저장 차단 유지. 세 번 연속, PUT 직전 두 번째 로그인 확인, 20초 초과, 대기 중 이탈, 이전 성공이 있는 경우 포함.
- 실제 PUT 404·409는 거절로 처리하고 이전 성공을 보존. PUT 200 뒤 로그인 재확인이 404·409면 미확정 유지.
- D-2: 비교와 일반 열기가 같은 소유권 사용. 작업군 수정과 어느 쪽이 먼저여도 창 1개(화면·App). 조회 중 소유권이 바뀌거나 소유권 없는 창이 열려도 겹치지 않음.
- 편집기 안 비교 실패는 소유권 유지. 닫기·이탈·재조회·해제는 자기 소유권만 정리.
- D-3: 조회 중·실패·목록에 없음에서 코드 안내와 선택값 보존. 다시 조회하면 이름으로 바뀜.
- 진행 중 PUT 유지, 늦은 응답 차단, 이전 성공 보존, 계정·역할 변경 시 숨김. 초안 보존은 D-4만 예외.

## 결함 D-4 (낮음) 비교 조회 중 바꾼 지역 선택이 사라진다

- 순서: 409 뒤 열린 편집기에서 "최신 검색 지역과 비교" → 조회 중 시·군·구를 41500에서 41111로 변경 → 조회 완료.
- 기대: 마지막으로 고른 41111 유지.
- 실제(성공): 화면과 보관 초안이 41500으로 되돌아간다.
- 실제(실패): 화면은 41111이지만 보관 초안은 41500이다. 닫고 다시 비교하면 41500이 나온다.
- 원인: `useFarmPostingRegion.ts` `load()`가 조회 시작 때의 `before`로 상태를 덮어써, 조회 중 `remember()`가 저장한 초안을 지운다. `FarmPostingRegionPanel.tsx`의 지역 선택은 조회 중 잠기지 않는다.
- 영향: 확인 체크가 풀려 바로 저장되지는 않는다. 사용자가 알아채지 못하고 다시 확인하면 이전 지역을 저장할 수 있다.
- 재현: screen 테스트 끝의 "[초안 보강]" 2건. 실패 상태로 남겼다.

## 관찰 (결함으로 판정하지 않음)

- 다른 창이 소유 중일 때 비교 버튼을 누르면 안내 없이 아무 일도 일어나지 않는다.
- `FarmServerSearchControls.label()`은 세종처럼 시·도와 시·군·구 이름이 같으면 "세종특별자치시 세종특별자치시"로 표시한다(코드로 확인, 실행 검사 없음).

## 테스트 변경

hook 23개, screen 42개, app 4개를 더했다. 기존 테스트와 기대값은 바꾸지 않았다. 받은 상태 사본은 `before/`.

## 검증 한계

실제 브라우저·서버·DB·API, 통합·E2E, 다른 테스트 파일은 실행하지 않았다. 창 소유권은 작업군 수정 창과 가상 소유자로 확인했고, 다른 변경 창은 하나씩 실행하지 않았다. 공유 `node_modules`는 읽기만 했다.

## 보존 확인

브랜치·HEAD·staged·Git index 해시·`git status`가 전후 같다. 시작 때 있던 파일 중 바뀐 것은 테스트 3개뿐이다(`after/changed-files.txt`). 공유 `.vite`, `.vite-temp` 수정 시각도 같다. 검증 전용 캐시는 지웠다.
