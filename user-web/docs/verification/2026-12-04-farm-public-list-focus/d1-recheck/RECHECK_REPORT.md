# D-1 수정 재검증: 미확정 지원 복귀 재조회·연속 복귀 중복 조회 (2026-12-04)

- 검증자: Claude. 제품 코드, 테스트, 기존 검증 기록은 수정하지 않았습니다. 이 `d1-recheck/` 폴더(보고서, 로그, 스냅샷, 진단 프로브)만 추가했습니다.
- 작업 경로: `C:\Users\HCB\.codex\worktrees\farm-public-list-focus\wonday` (실제 경로를 확인함)
- 브랜치: `codex/farm-public-list-focus`
- HEAD: `d455b5b879fe2816029283d09fe4bf62b60a1256` (기준 main과 같음, 변경은 미커밋)
- 스테이징 0개, MERGE_HEAD 없음
- 다른 worktree에는 접근하지 않았습니다.
- 이전 기록 `unit-recheck/`(D-1 발견 당시)와 이번 결과는 합산하지 않습니다.

## 1. 결론

- `farm-job-screens` **57/57**, `farm-home-tabs-screen` **40/40** 통과, 둘 다 종료 코드 0
- **D-1은 해결됐습니다.** 이전에 실패하던 412행 "결과 미확정(500)…" 테스트가 기대값 변경 없이 통과합니다(426행 상세 GET 1회).
- 요청한 추가 회귀 사례(D-1 2개, 공개 목록 계정 보호 6개)도 모두 통과했습니다.
- **결함: 없음.** 다만 관찰 사항이 2개 있습니다.
  - O-1: 복귀 상세 조회 중에는 공개 공고 내용이 잠시 사라집니다(기존 동작).
  - O-2: 그 때문에 새 단언 2개가 빈 목록에서 통과합니다.
- **범위 한계:** 찜 Context를 직접 넣은 화면 단위 테스트입니다. 실제 App, 브라우저, 서버 통합 검증이 아닙니다.

## 2. 미커밋 변경 범위

- 전체 미커밋: 9개 파일 +184/−36(운영 코드 5, 테스트 4)과 미추적 `docs/farm-public-list-focus.md`
- `unit-recheck/before/hashes.txt`와 비교하면, D-1 이후 바뀐 파일은 다음 4개뿐입니다(요청 설명과 일치):
  - `src/domains/farm/components/FarmPostingDetail.tsx`
  - `tests/farm-job-screens.test.mjs`
  - `tests/farm-home-tabs-screen.test.mjs`
  - `docs/farm-public-list-focus.md`
- 전체 상태: `before/status-full.txt`

### FarmPostingDetail.tsx 수정 검토

- `refreshOnReturn`
  - 숨김이 아니면 먼저 `setAway(false)`로 이탈 표시를 해제합니다.
  - 그다음 `query.loading || !posting || pending || application.phase === "uncertain" || sessionError || returnRefreshPending.current`이면 재조회하지 않습니다.
  - D-1 원인이던 `uncertain`·`query.loading` 조건이 복원됐습니다.
- `returnRefreshPending`(useRef)
  - 재조회를 시작할 때 동기적으로 true가 되어, 같은 틱에 오는 focus·pageshow·visibilitychange 중복을 막습니다.
  - `query.loading`이 false가 되면 효과에서 해제됩니다. 성공이든 오류든 해제되며, 이는 프로브 Q1·Q2로 확인했습니다.

## 3. 실행 명령과 결과

`user-web`에서 파일마다 별도 프로세스로 실행했고, 이름 필터는 쓰지 않았습니다. 캐시 설정은 실행 프로세스에만 적용했습니다.

```
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-public-list-focus/wonday/user-web/docs/verification/2026-12-04-farm-public-list-focus/d1-recheck/.vite-cache-tmp FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/<파일>
```

| 실행 | 파일 | 테스트 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 |
|---|---|---|---|---|---|---|---|
| run1 | farm-job-screens.test.mjs | 57 | 57 | 0 | 0 | 0 | 0 |
| run1 | farm-home-tabs-screen.test.mjs | 40 | 40 | 0 | 0 | 0 | 0 |

- 로그: `logs/run1/<파일>.log`(마지막 줄에 종료 코드), 명령: `logs/run1/<파일>.cmd`
- 개인 Vite 캐시(`d1-recheck/.vite-cache-tmp`)는 실행 뒤 삭제했습니다.
- 공유 `node_modules/.vite`(10:18:52)와 `.vite-temp`(10:18:51)의 시각은 바뀌지 않았습니다.

**진단 프로브** (`repro/detail-return-probe.test.mjs`, 위 집계와 별개):

| 실행 | 테스트 | 통과 | 실패 | 종료 코드 | 비고 |
|---|---|---|---|---|---|
| probe0-invalid-assertion | 3 | 0 | 3 | 1 | **무효.** 검증자의 예상 밖 요청 단언이 이 파일의 기존 날씨 모의 요청(open-meteo, 599로 기록만 함)까지 포함했고, Q2 기대도 잘못 세웠음. 이후 프로브 파일을 고쳤으므로 이 로그는 현재 파일 내용과 다름 |
| probe1 | 4 | 4 | 0 | 0 | 현재 프로브 파일 |

- 프로브는 `farm-job-screens`의 준비 코드(3~41행)를 import 경로만 바꿔 복사했습니다.
- 그 위에 Q1~Q4만 새로 작성했고, 날씨 요청을 뺀 예상 밖 요청 없음 단언을 추가했습니다.

## 4. 사례별 결과

| 사례 | 결과 | 근거 |
|---|---|---|
| **D-1 기존 실패 테스트** (412행, 기대값 변경 없음) | 통과 | 미확정 뒤 focus에도 상세 GET 1회, POST 1회. 날짜 클릭에도 자동 재전송 없음. "같은 요청으로 접수 확인"은 같은 키·본문으로 보내고 201 표시 |
| [D-1] 찜 세션 확인 대기 중 미확정 보존 | 통과 | 확인 대기(Context `ready:false`) 중 복구 버튼 숨김. focus·pageshow·visibilitychange 묶음에도 GET·POST 추가 없음. `ready:true` 뒤 버튼이 다시 표시되고 누르면 Idempotency-Key·본문이 첫 요청과 같음 |
| [D-1] 연속 복귀·조회 대기 중 추가 복귀 | 통과 | 세 이벤트 묶음에 GET은 1회만 추가(합계 2회). 대기 중 focus를 한 번 더 보내도 2회. 완료 뒤 지원 버튼 활성, POST 0 |
| Alt+Tab 중 상세 유지·지원 잠금 / 성공 결과 숨김·복원 | 통과 | 이탈 중 상세·일정 행 유지, 지원 버튼 비활성. 성공 결과는 이탈 중 숨김, 복귀 뒤 복원, POST 수 그대로 |
| [공개 목록 계정 보호] 전체 목록형·캘린더형 × 로그아웃·다른 근로자·고용주 역할 (6개) | 모두 통과 | 이탈 중 일반 공고 유지. 복귀 확인에서 계정 변경이 확인되면 카드와 달력 날짜 숨김, "로그인 상태 확인" 1회 |
| 기존 개인정보 보호·늦은 응답·예상 밖 요청 | 유지, 통과 | home-tabs-screen의 `[회귀 H-2]` 5개, `[복귀 회귀]` 3개, 맞춤 탭 계정 변경 3개, pagehide·탭 숨김. `afterEach`(예상 밖 요청 0, 쓰기 0, CSRF 없음)는 변경 없음 |
| 프로브 Q1: 조회 완료 뒤 다음 복귀 | 통과 | 두 번째 blur·focus에서 GET 3회. 이후 focus·pageshow 묶음은 정확히 1회만 추가(4회). 잠금이 해제됨 |
| 프로브 Q2: 복귀 조회 실패(500) 뒤 | 통과(동작 기록) | 오류 안내가 표시되고 일정 영역은 사라짐. 다음 복귀는 자동 재조회하지 않음(GET 2회 유지). 원인은 잠금이 아니라 실패 시 `data`가 비워져 기존 `!posting` 조건에 걸리기 때문이며, HEAD에도 같은 조건이 있었음. 사용자는 오류 안내의 버튼으로 다시 조회함 |
| 프로브 Q3: 미확정 + 반복 이탈·복귀(Context 없음) | 통과 | blur·focus 3회, pageshow, visibilitychange에도 GET·POST 추가 없음. 이탈 중 확인 버튼 숨김, 복귀 뒤 다시 표시 |
| 프로브 Q4: 복귀 조회 대기 중 화면 | 기록 | 이탈 전 일정 행 2개와 제목 → 이탈 중 2개 유지 → **복귀 조회 대기 중 0개, 제목 없음, "공고 상세를 불러오고 있어요."만 표시** (O-1) |

## 5. 결함과 관찰

**결함: 없음.** D-1은 해결됐습니다.

관찰:

- **O-1. 복귀 상세 조회 중에는 공개 공고 내용이 사라짐 (기존 동작, 요구 해석 필요)**
  - `useFarmPostingDetail.retry()`는 새 owner로 바꾸면서 `loading: visible === null`, `data: null`이 됩니다(`useFarmJobQuery.ts` 79~95행).
  - 그래서 성공적인 복귀 재조회 동안 일정 행과 제목이 화면에서 빠지고 로딩 안내만 남습니다(Q4).
  - 이탈 중(blur)에는 내용이 유지됩니다. HEAD에서도 focus 시 같은 재조회가 있었으므로 이번 수정이 만든 회귀는 아닙니다.
  - 다만 원래 요구의 "지원 상세: 공개 공고 내용은 유지"를 복귀 확인 중까지 포함해 해석하면 맞지 않습니다.
  - 재현: 상세를 연 상태에서 상세 GET을 지연시킨 뒤 blur → focus를 보내면 됩니다(probe1 Q4의 `PROBE-Q4` 로그 줄).
  - 영향 파일: `src/domains/farm/hooks/useFarmJobQuery.ts`, `src/domains/farm/components/FarmPostingDetail.tsx`
  - 수정 방향(참고): 재조회 중에는 이전 `data`를 유지하고 조작만 잠그는 방식
- **O-2. 새 단언 2개가 빈 목록에서 통과함**
  - O-1 때문에 조회 대기 중에는 일정 행과 지원 버튼이 없습니다.
  - `[D-1] focus·visible 연속 복귀…` 테스트의 `assert.ok(dateRows().every(r => r.disabled))`는 빈 배열이라 항상 참입니다.
  - "Alt+Tab 중 공개 공고 상세 유지…" 테스트의 `submit()?.disabled ?? true`도 버튼이 없으면 참이 됩니다.
  - 잠금 자체는 다른 단언(완료 뒤 활성, POST 0)으로 확인되지만, "조회 대기 중 일정은 보이되 잠김"을 증명하지는 않습니다.
  - 의도를 명확히 하려면 일정 행 수를 먼저 단언하거나(O-1을 유지 방식으로 바꿀 경우), 대기 중에는 행이 없다는 사실을 직접 단언하는 편이 좋습니다.
- **O-3. `farm-job-screens`에는 예상 밖 요청 검사가 없음 (기존부터)**
  - 이 파일의 `afterEach`는 `fx.unexpected`를 확인하지 않습니다. 날씨 요청이 599 모의로 기록되기 때문입니다.
  - 새 D-1 테스트들은 상세 GET 수와 POST 수를 직접 세므로 핵심 요청은 검사됩니다.
  - 프로브(Q1~Q4)에서는 날씨를 제외한 예상 밖 요청이 0건이었습니다.
- **O-4.** Context는 테스트에서 `{ ready }` 값만 넣었습니다. 실제 찜 세션 확인(`useFarmFavorites`)과 App 연결은 이번 범위에서 실행하지 않았습니다.

## 6. 소스·기존 기록 보존과 Git 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-public-list-focus | 같음 |
| HEAD | d455b5b879fe… | 같음 |
| 스테이징 | 0개 | 0개 |
| 인덱스 해시 | 209cce91cac0… | 같음 |
| 미커밋 수정 9개, 미추적 문서 1개와 검증 폴더 | 기록 | 같음 |
| 파일 내용 해시 | 기록 | 변경 0개 (`after/changed-files.txt` 비어 있음) |
| 공유 `node_modules/.vite`·`.vite-temp` | 10:18:52 / 10:18:51 | 같음 |

- 기존 검증 기록(`unit-recheck/` 등)에는 이번 작업 중 바뀐 파일이 없습니다(시각 비교).
- `git diff --check`: 종료 코드 0 (LF→CRLF 예고 경고만 있음)
- git add, 커밋, 푸시, 병합, 브랜치 변경, 의존성 설치·변경은 하지 않았습니다.

## 7. 검증하지 않은 것

- 지정한 2개 외 테스트(favorites-hook·screen·app, home-tabs-app 등), 전체·통합 테스트, 컴파일, 빌드
- 실제 App에서 찜 세션 확인과 지원 상세의 잠금 해제 시점, 실제 브라우저의 이벤트 순서
- 서버, DB, 실제 HTTP
- O-1을 바꾸는 경우의 결과

## 8. 생성한 파일

`user-web/docs/verification/2026-12-04-farm-public-list-focus/d1-recheck/` 안:

- `RECHECK_REPORT.md`
- `before/`: `git.txt`, `status.txt`, `status-full.txt`, `hashes.txt`, `shared-cache.txt`
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`, `shared-cache.txt`
- `logs/run1/`
  - `farm-job-screens.test.mjs.cmd`, `farm-job-screens.test.mjs.log`
  - `farm-home-tabs-screen.test.mjs.cmd`, `farm-home-tabs-screen.test.mjs.log`
- `logs/probe0-invalid-assertion/`: `detail-return-probe.cmd`, `detail-return-probe.log`
- `logs/probe1/`: `detail-return-probe.cmd`, `detail-return-probe.log`
- `repro/detail-return-probe.test.mjs`

모든 기록 파일의 줄 끝 공백과 마지막 빈 줄을 정리했습니다.
