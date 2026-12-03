# 날짜별 모집 취소 D-4 재검증 (2026-12-03)

판정: **보고된 D-4 사례(최신 확인 뒤 재조회)는 해결. 같은 종류의 문제가 다른 경로(준비 조회)에 남음 — D-5(낮음).**
D-5는 검증 기준 2를 만족하지 못하는 경우다.

- 브랜치 `codex/farm-schedule-cancel`, HEAD `c9edb333db0d336284c943ee6f8f0c7e93198d04`, 시작 시 staged 0 (`before/git.txt`, `before/status.txt`)

## 파일별 결과

서로 다른 실행을 합산하지 않았다.

| 파일 | 받은 상태 | 보강 후 최종 |
|---|---|---|
| farm-schedule-cancellation-screen | 96/96, exit 0 | 121/124, exit 1 (D-5 3건) |
| farm-schedule-cancellation-app | 41/41, exit 0 | 46/46, exit 0 |

정적 검사(tsc, 변경 패널 ESLint, 테스트 `node --check`): `logs/static.log`, 모두 exit 0.

## 명령 (user-web 폴더, `FARM_TEST_VITE_CACHE_DIR=<검증 전용 임시 폴더>`)

- `node --test tests/farm-schedule-cancellation-screen.test.mjs`
- `node --test tests/farm-schedule-cancellation-app.test.mjs`

로그: `logs/as-received`, `logs/final`. `logs/authoring`은 작성 중 실행이라 판정에서 제외. 로그의 줄 끝 공백은 저장할 때 지웠다.

## 기준별 확인

1. 가능 → 확정 근무·시작·REMOVED: 버튼·안내·이유가 함께 바뀜(화면·App).
2. 최신 확인 경로: 확정 근무가 사라지면 이전 안내 없음. **준비 조회 경로는 D-5.**
3. 같은 공고에서 조회 시각만 바뀜: 다시 판정. 확인창은 닫히고, 조회 중이던 늦은 응답은 무시.
4. 직접 조회 결과를 먼저 안내하고, 새 부모 스냅샷이 오면 그 상태로 계산. 부모 재조회가 실패해 같은 스냅샷이면 직접 조회 결과 유지. 여러 번 바뀌어도 매번 함께 갱신. 다른 날짜에는 영향 없음.
5. 이전 성공·미확정·최초 본문 유지, 자동 POST 없음. 기존 D-3·O-3 검사 통과.
6. 조회 시각만 바뀌는 재조회에서 POST 유지, 이탈 뒤 이전 안내 없음, 계정·역할 변경 시 숨김. 기존 모달·초점 검사 통과.

## 결함 D-5 (낮음) 준비 조회에서 막힌 이유가 재조회 뒤에도 남는다

- 순서: 화면에는 확정 근무 0명 → "이 날짜 모집 취소" → 최신 조회에서 확정 근무 1명이라 창이 열리지 않고 "확정 근무가 남아 있어 모집을 취소할 수 없어요" 표시 → 공고 재조회에서 확정 근무 0명.
- 기대: 버튼이 열리면 이전 이유가 사라진다.
- 실제: 버튼은 열렸는데 "취소할 수 없어요"가 남는다. 재조회에서 시작한 날짜가 되면 "이미 시작한 날짜"와 "확정 근무가 남아"가 함께 보인다.
- 원인: `FarmScheduleCancellationPanel.tsx` `load(button)`이 막힌 이유를 `setError(new FarmScheduleCancellationError(blocked))`로 저장한다. `observation`처럼 부모 스냅샷과 비교하지 않고, 부모 재조회에서 지우지도 않는다.
- 영향: 문구만 어긋난다. 다시 버튼을 누르거나 최신 확인을 하면 사라지며, 잘못된 POST는 없었다.
- 재현: screen 테스트 "[준비 조회]" 3건. 실패 상태로 남겼다.

## 관찰

- 부모의 새 스냅샷이 직접 조회보다 이른 시각이어도 그 스냅샷을 쓴다(코드로 확인). 기준 4의 설명과 맞아 결함으로 보지 않았다.

## 테스트 변경

screen 28개, app 5개를 끝에 더했다. 기존 테스트와 기대값은 바꾸지 않았다. 받은 상태 사본은 `before/*.mjs.txt`.

## 한계

실제 브라우저·서버·DB, 통합·E2E, 다른 테스트는 실행하지 않았다.

## 보존 확인

브랜치·HEAD·staged·Git index 해시·`git status`가 전후 같다. 시작 때 있던 파일 중 바뀐 것은 테스트 2개뿐이다(`after/changed-files.txt`). Vite 캐시(`.vite`)는 바뀌지 않았다. 다만 Vite가 설정 파일을 읽을 때 쓰는 이 폴더의 `node_modules/.vite-temp`는 수정 시각이 바뀌었다(이 브랜치의 도우미에는 이를 피하는 설정이 없다). 다른 worktree도 이 node_modules를 함께 쓴다.
