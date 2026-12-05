# PR #151 P2 두 건 수정 재검증 보고서 (2026-12-05)

## 결론

- `tests/farm-job-screens.test.mjs`를 전체 실행했다.
  - **65개 실행, 65개 통과**, 실패·취소·건너뜀 0, 종료 코드 0이다.
  - 기존 61개와 PR151 회귀 테스트 4개가 모두 통과했다.
- 이번 결과는 이 파일 하나의 결과다. 이전 기록의 61개 통과(main 통합 후)와 합산하지 않는다.
- 결함은 발견하지 못했다. 단순 관찰 사항 4건은 아래에 따로 적었다.
- 화면 단위 테스트다.
  - jsdom과 모의 fetch를 사용한다.
  - P2-1은 찜 Context에 `{ ready }` 값만 넣는다.
  - P2-2는 실제 `useFarmFavorites` 훅을 쓰되 서버는 모의다.
- 따라서 실제 App·브라우저·서버·DB 검증은 하지 않았다.

## 작업 대상

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-public-list-focus\wonday` |
| 브랜치 | `codex/farm-public-list-focus` |
| HEAD | `2de8cd357cb20b1c912fa5bf0999878b88f47530` (main 통합 병합 커밋) |
| 병합 진행 상태 | 없음 (`MERGE_HEAD` 없음) |
| 스테이징 | 0 |
| 미커밋 변경 | 수정: `src/domains/farm/components/FarmPostingDetail.tsx`(+15/−8), `tests/farm-job-screens.test.mjs`(+67) |
| 추적 안 됨 | `docs/farm-public-list-focus-pr151.md` |

Git 확인은 모두 `GIT_OPTIONAL_LOCKS=0`으로 읽기 전용 실행했다.

## 실행

```
cd user-web
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-public-list-focus/wonday/user-web/docs/verification/2026-12-04-farm-public-list-focus/pr151-p2-recheck/.vite-cache-tmp \
FARM_TEST_VITE_CONFIG_LOADER=runner \
node --test tests/farm-job-screens.test.mjs
```

| 파일 | 실행 | 통과 | 실패 | 취소 | 건너뜀 | todo | 종료 코드 | 시간 |
|---|---|---|---|---|---|---|---|---|
| farm-job-screens.test.mjs | 65 | 65 | 0 | 0 | 0 | 0 | 0 | 약 3.6초 |

- 이름 필터는 쓰지 않았다.
- 환경 변수는 실행 프로세스에만 지정했다.
- 임시 캐시는 이 폴더 안에 만들었고 실행 뒤 삭제했다.
- 다른 테스트·빌드·통합 테스트는 실행하지 않았다.
- 통과한 테스트 이름을 main-integration-recheck의 같은 파일 로그와 비교했다.
  - 사라진 테스트는 없다.
  - 새로 생긴 이름은 아래 4개뿐이다.
    - `[PR151 P2-1] 상세 확인이 먼저 끝나도 두 확인 전에는 개인별 지원 사유·선택 숨김`
    - `[PR151 P2-1] 세션 확인이 먼저 끝나도 두 확인 전에는 개인별 지원 사유·선택 숨김`
    - `[PR151 P2-2] 찜·상세 500 뒤 공고 다시 조회가 세션과 GET을 시작하고 지원은 확인 완료까지 잠금`
    - `[PR151 P2-2] 찜·상세 통신 오류 뒤 공고 다시 조회가 세션과 GET을 시작하고 지원은 확인 완료까지 잠금`

## 소스 확인 (`FarmPostingDetail.tsx`)

- **P2-1: 개인 상태를 보여 주는 조건**
  - 새 조건 `personalStateReady = interactionReady && !sessionError`가 생겼다.
  - `interactionReady`는 이탈 중이 아니고, 상세 조회 중이 아니며, 찜 세션이 준비된 상태를 뜻한다.
  - 이 조건이 거짓이면 다음을 숨긴다.
    - 선택 목록(`selectedSchedules`)과 그 건수
    - `aria-pressed`
    - 체크 표시 "✓"(대신 "−"를 표시)
    - 지원 가능 여부와 사유 문구(대신 "확인 완료 후 지원 가능 여부를 표시해요."를 표시)
    - 지원 버튼의 건수·접수 중 문구(대신 "확인 완료 후 지원할 수 있어요"를 표시)
  - 행의 `disabled`(`!row.canApply || blocked`)는 확인 전에는 `blocked`가 참이라 모든 행이 똑같이 잠긴다. 그래서 `canApply` 값이 `disabled`로 드러나지 않는다.
  - 제목, 날짜, 근무 시간, 휴게, 모집 상태, 확정 인원, 남은 자리는 그대로 표시한다.
- **P2-2: 읽기 복구 분리**
  - 오류 안내의 "공고 다시 조회"는 이제 기존 `review()`가 아니라 새 `retryDetail()`을 호출한다.
    - 기존 `review()`는 선택 초기화, `application.reset()`, 재조회를 함께 했다.
  - `retryDetail()`의 동작은 다음과 같다.
    - 이탈 중, 조회 중, 접수 중, 미확정, 세션 오류 상태에서는 아무것도 하지 않는다.
    - 찜 세션이 준비되지 않았으면 `favoriteSession.recheckSession()`을 호출한다.
    - 그 뒤 `query.retry()`를 호출한다.
  - 버튼은 `away`이거나 `query.loading`일 때도 비활성이다.
  - 거절(`rejected`) 뒤의 "최신 조건 확인하고 다시 선택" 버튼은 여전히 `review()`를 쓴다.
- **기존 동작**
  - `useFarmFavorites`의 `show()`는 이미 확인 중이면 새로 시작하지 않는다(`checking.current` 검사). 그래서 버튼을 눌러도 세션 확인이 중복으로 시작되지 않는다.
  - 상세 요청(`farmJobApi.ts`의 `request`)은 요청 전에 `requireWorker`로 `/api/farm/auth/me`를 먼저 확인한다. 그래서 P2-2 테스트에서 `/auth/me`가 실패하면 찜 확인과 상세 조회가 함께 실패한다.

## 검증 항목별 결과

| 항목 | 근거 | 결과 |
|---|---|---|
| 창 이탈·지연된 복귀 확인 중 실제 공개 일정 계속 표시 | P2-1 `hidden()`: 제목, 일정 3행, "2026-12-07 … 09:00 … 17:00" 확인. P2-2와 기존 테스트의 `assertDisplayedDetailLocked` | 통과 |
| 개인별 사유 2개·`aria-pressed`·선택 건수 숨김 | P2-1: "이미 지원한 날짜"·"이미 확정된 날짜"·"1개 날짜에 지원하기" 없음, 모든 행 `aria-pressed="false"`·disabled, 선택 건수 캡션 `hidden` | 통과 |
| 체크 표시 숨김 | 코드상 숨긴다. 테스트에 "✓" 단언은 없다 | 정적 확인만 (관찰 R-1) |
| 세션·상세 완료 순서를 바꿔도 둘 다 끝나기 전에는 비표시 | P2-1의 두 사례: 상세 먼저 완료 → `hidden()`, 세션 먼저 완료 → `hidden()` | 통과 |
| 같은 회원 확인 후 개인 상태·선택 복원 | P2-1: 사유 2개가 다시 표시되고 세 번째 행 `aria-pressed="true"` 복원 | 통과 |
| 다른 회원·인증 실패 시 이전 정보 비노출 | 기존 "[O-1 개인정보] 401·403", "[O-1 소유권] member·posting" 4개 테스트 | 통과 (이번 개인 사유 데이터를 쓰는 사례는 아님, 관찰 R-2) |
| 미확정 요청의 최초 키·본문과 이전 접수 결과 보존 | 기존 "[D-1] 미확정 지원은 찜 세션 복귀 확인 중에도…", "지원 성공 결과는 창 이탈 중 숨기고…" | 통과 |
| 복귀만으로 지원 POST·상세 GET 중복 없음 | 기존 "[D-1] focus·visible 연속 복귀…", P2-1·P2-2 `postCalls` 빈 배열 | 통과 |
| 찜·상세 500과 통신 오류 뒤 복구 버튼이 실제 세션 확인과 상세 GET 시작 | P2-2 두 사례: 버튼 활성, 누른 뒤 `favorites.sessionChecking === true`, auth 호출 증가, 상세 GET +1, `onCheckSession` 미호출(호출되면 실패) | 통과 |
| 상세만 먼저 도착하면 지원 버튼 계속 잠금 | P2-2: 상세 응답 뒤 `favorites.ready === false`, `assertDisplayedDetailLocked`, 지원 버튼을 눌러도 POST 없음, 세션 완료 뒤에만 행 활성 | 통과 |
| 예상 밖 요청 검사·정보 보호 기대값 유지 | 아래 "기대값·검사 유지" 참고 | 유지 |

### 기대값·검사 유지

- HEAD 대비 테스트 파일의 차이는 두 가지뿐이다. 바뀌거나 삭제된 기존 줄은 없다.
  - import 1줄 추가
  - 새 테스트 블록 추가(+67)
- 기존 테스트 61개의 이름이 모두 통과 목록에 남아 있다.
- 이 파일의 공통 `afterEach`에는 원래 예상 밖 요청 검사가 없었고, 이번에도 바뀌지 않았다.
  - P2-2는 테스트 안에서 `/api/farm/`의 예상 밖 요청이 없음을 따로 단언한다.

## 결함·관찰 사항

- **결함:** 없음.
- 관찰(단순 관찰, 수정 요구 아님):
  - **R-1. 체크 표시가 숨겨지는지 테스트에 직접 단언이 없다.**
    - 코드는 확인 전에 "−"를 표시한다.
    - 그러나 P2-1 `hidden()`은 "✓"를 검사하지 않는다. 현재 동작은 맞지만, 이 부분이 회귀해도 테스트가 잡지 못한다.
    - 대체 문구("확인 완료 후 지원 가능 여부를 표시해요.", "확인 완료 후 지원할 수 있어요")도 단언하지 않는다.
  - **R-2. 개인 사유 데이터로 다른 회원·인증 실패를 보는 사례가 없다.**
    - 다른 회원·401·403 시나리오는 기존 테스트가 일정 행 0개와 제목 없음으로 확인한다.
    - 다만 ALREADY_APPLIED·ALREADY_CONFIRMED 응답을 쓰는 사례는 없다.
  - **R-3. 찜 세션 확인만 실패하고 상세 조회는 성공하면, 상세 화면 안에 복구 버튼이 없다.**
    - `query.error`가 없으므로 "공고 다시 조회"가 표시되지 않는다.
    - 이 경우의 복구는 App의 `FarmFavoriteNotice`("찜 로그인 상태 확인")에 의존한다.
    - 이 경로는 이번 범위의 테스트로 확인하지 않았다(App 테스트 미실행).
  - **R-4. P2-2의 `fx.auth().length > authBefore` 단언은 단독으로는 약하다.**
    - 상세 요청 자체의 `/auth/me` 호출로도 참이 될 수 있다.
    - 다만 `favorites.sessionChecking === true`를 함께 단언하므로, 세션 재확인이 실제로 시작됐다는 근거로는 충분하다.

## 미검증 범위

- `farm-job-screens.test.mjs` 외 모든 테스트. 특히 다음은 실행하지 않았다.
  - App을 통한 상세·찜 안내 연결(`farm-favorites-app`, `farm-home-tabs-app` 등)
  - 찜 훅 단위 테스트
- 실제 App의 `FarmFavoriteContext.Provider`(App.tsx 937행) 아래에서의 동작
- 실제 브라우저의 focus·blur·visibilitychange 순서, 서버·DB·인증 연동
- 타입 검사·빌드
- 체크 표시 숨김과 R-3 경로. 코드만 읽어 확인했다.

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256·스테이징 수 | 같음 (스테이징 0) |
| `git status --porcelain` (이 기록 폴더 제외, 3줄) | 같음 |
| 추적 파일과 추적 안 된 비무시 파일 4,234개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일) |
| 공유 `node_modules/.vite`·`.vite-temp` 수정 시각 | 같음 (2026-12-04 10:18) |
| `git diff --check` | 종료 코드 0 |

- 검증 기록 외에 바뀐 파일은 없다.
  - 제품 코드, 테스트, `farm-public-list-focus-pr151.md`, 기존 검증 기록 모두 그대로다.
- 다른 worktree(`farm-region-editor-focus` 포함)에는 접근하지 않았다.
- 브랜치 전환·병합·reset·clean·stash·스테이징·커밋·푸시는 하지 않았다.

## 생성한 파일 (이 폴더 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`: `git.txt`, `status.txt`, `hashes.txt`, `shared-cache.txt`
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`(빈 파일), `shared-cache.txt`
- `logs/run1/`: `farm-job-screens.test.mjs.cmd`, `farm-job-screens.test.mjs.log`
