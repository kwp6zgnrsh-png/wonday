# 최신 main 통합 후 영향 테스트 재검증 보고서 (2026-12-05)

## 결론

- 지정한 6개 파일을 각각 별도 프로세스로 실행했다.
  - 모두 종료 코드 0이다.
  - 합계 310개 실행, 310개 통과이며 실패·취소·건너뜀은 0이다.
- 충돌 해결 확인
  - 병합된 `FarmFavoriteNotice.tsx`는 main 판에 브랜치의 `sessionAway` 안내 한 줄만 더한 형태다. 양쪽 안내 정책이 모두 남아 있다.
  - `hideChecking`은 이탈·확인 대기 안내만 숨긴다. 실제 확인 오류와 "찜 로그인 상태 확인" 버튼은 계속 표시된다.
- 결함은 발견하지 못했다. 관찰 사항 2건은 아래에 적었다.
- 실행 전후에 다음이 모두 같았다.
  - 소스
  - 인덱스(스테이징)
  - `MERGE_HEAD`·`MERGE_MSG`·`MERGE_MODE`
  - 공유 Vite 캐시
- 화면 테스트는 jsdom과 모의 fetch를 사용한다. App 테스트는 App을 jsdom에서 렌더링하고, 서버도 모의 fetch로 대신한다.
- 따라서 실제 브라우저·서버·DB 검증은 하지 않았다.

## 작업 대상

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-public-list-focus\wonday` |
| 브랜치 | `codex/farm-public-list-focus` |
| HEAD | `819ba8bc64dc0d747a193b409b83dc859d5d280c` |
| MERGE_HEAD | `009a3ee92c41bc44f5160f3d14a71af2ae81f110` (= `origin/main`) |
| MERGE_MODE | `no-ff` |
| 병합 기준점 | `d455b5b879fe2816029283d09fe4bf62b60a1256` |
| 스테이징 | 359개 파일 |
| 스테이징 외 상태 | 미스테이징 변경 0, 충돌 미해결 항목 0, 추적 안 된 파일 0 (이 기록 폴더 제외) |

### 병합 결과 분류

스테이징된 파일을 HEAD 판, main 판과 비교했다. 양쪽 어느 판과도 다른 파일은 4개뿐이며, 요청서의 통합 설명과 일치한다.

- `user-web/src/domains/farm/components/FarmFavoriteNotice.tsx` (충돌 해결)
- `user-web/tests/farm-favorites-screen.test.mjs`
- `user-web/tests/farm-job-screens.test.mjs`
- `user-web/docs/farm-public-list-focus.md`

나머지 파일은 HEAD 판이나 main 판과 바이트 단위로 같다.

- 브랜치의 핵심 파일은 main이 건드리지 않아 브랜치 판 그대로다.
  - `useFarmJobQuery.ts`, `useFarmFavorites.ts`
  - `FarmPostingDetail.tsx`, `FarmServerHomeJobs.tsx`, `FarmFavoriteButton.tsx`
- `farm-preferences-app.test.mjs`는 main 판과 같다.
- `farm-home-tabs-screen.test.mjs`는 HEAD 판과 같다.
- `farm-favorites-app.test.mjs`, `farm-home-tabs-app.test.mjs`는 세 판(HEAD, main, 기준점) 모두 같다.

## 실행

```
cd user-web
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-public-list-focus/wonday/user-web/docs/verification/2026-12-04-farm-public-list-focus/main-integration-recheck/.vite-cache-tmp \
FARM_TEST_VITE_CONFIG_LOADER=runner \
node --test tests/<파일>
```

- 파일마다 별도 프로세스로 순서대로 실행했고, 이름 필터는 쓰지 않았다.
- 환경 변수는 실행 프로세스에만 지정했다. 설정·의존성은 바꾸지 않았다.
- 임시 캐시는 실행 뒤 삭제했다.
- 다른 테스트·컴파일·빌드·통합 테스트는 실행하지 않았다.

| 파일 | 실행 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 | 시간 |
|---|---|---|---|---|---|---|---|
| farm-favorites-screen.test.mjs | 31 | 31 | 0 | 0 | 0 | 0 | 3.2초 |
| farm-job-screens.test.mjs | 61 | 61 | 0 | 0 | 0 | 0 | 4.5초 |
| farm-home-tabs-screen.test.mjs | 40 | 40 | 0 | 0 | 0 | 0 | 3.1초 |
| farm-favorites-app.test.mjs | 146 | 146 | 0 | 0 | 0 | 0 | 16.5초 |
| farm-home-tabs-app.test.mjs | 10 | 10 | 0 | 0 | 0 | 0 | 3.9초 |
| farm-preferences-app.test.mjs | 22 | 22 | 0 | 0 | 0 | 0 | 4.6초 |
| 합계 | 310 | 310 | 0 | 0 | 0 | | |

- 통합 전 결과(공고 상세 61개, 홈 탭 40개 등)는 이번 결과로 쓰거나 합산하지 않았다.
- 통과한 테스트 이름을 통합 전 기록과 비교했다. 사라지거나 새로 생긴 이름은 없다.
  - farm-job-screens: o1-o2-recheck의 61개와 같다.
  - farm-home-tabs-screen: d1-recheck의 40개와 같다.

## 충돌 해결 확인 (`FarmFavoriteNotice.tsx`)

main 판과 병합 판의 차이는 다음 한 줄뿐이다.

```tsx
if(actions.sessionAway)return hideChecking?null:<p className="farm-favorite-session-status" role="status">창으로 돌아오면 찜 상태를 자동 확인해요.</p>;
```

| 상태 (`ready=false`) | 기본 화면 | MY (`hideChecking=true`, App.tsx 1100행 `tab === "마이페이지"`) |
|---|---|---|
| 창 이탈 (`sessionAway`) | "창으로 돌아오면 찜 상태를 자동 확인해요." | 표시 없음 |
| 확인 대기 (오류 없음) | "찜 상태를 확인하고 있어요." | 표시 없음 |
| 확인 오류 (`sessionError`) | alert와 "찜 로그인 상태 확인" 버튼 | alert와 "찜 로그인 상태 확인" 버튼 (숨기지 않음) |
| 오류 뒤 재확인 중 (`sessionChecking`) | status와 버튼 (`aria-disabled`) | 같음 (main 판 동작 그대로) |

- 브랜치 쪽 정책(이탈 안내를 확인 대기와 구분)과 main 쪽 정책(MY에서 대기 안내 숨김)이 모두 남아 있다.
- `ready=true`일 때의 건수·상태 오류와 미확정 찜 안내는 세 판(기준점, HEAD, main) 모두 같고, `hideChecking`의 영향을 받지 않는다.

정규 테스트 근거는 다음과 같다(모두 통과).

- "[main 통합] MY 안내 숨김: 확인 대기에는…" / "…창 이탈에는…"
  - `hideChecking`일 때 화면 내용이 빈 문자열이다.
  - 오류로 바뀌면 alert 문구와 "찜 로그인 상태 확인" 버튼이 표시된다.
  - 이전 계정의 건수 오류와 개인 공고 제목은 표시되지 않는다.
- "창 이탈 안내는 실제 확인 대기·오류와 구분하고 개인정보·복구 버튼을 숨김"(기본 화면, 기존 테스트)

## 기능 보존 확인 (정규 테스트 기준)

| 조건 | 근거 파일·테스트 | 결과 |
|---|---|---|
| Alt+Tab 중 일반 공고 목록 유지 | farm-home-tabs-screen, farm-home-tabs-app | 통과 |
| 같은 회원·공고 상세 재조회 중 이전 내용 유지 | farm-job-screens "Alt+Tab 중 공개 공고 상세 유지…" 외 (`assertDisplayedDetailLocked`: 제목, 일정 2행, 지원 버튼 존재를 확인한 뒤 잠금 검사) | 통과 |
| 이탈·세션 확인·재조회 중 찜·지원 조작 잠금 | farm-job-screens D-1 테스트 2개, farm-favorites-screen, farm-favorites-app | 통과 |
| 맞춤·찜·지원 결과 등 개인정보 숨김 | farm-job-screens "지원 성공 결과는 창 이탈 중 숨기고…", "[O-1 개인정보] 401·403", farm-home-tabs-screen "[공개 목록 계정 보호]" 6개, farm-favorites-screen | 통과 |
| 같은 회원 확인 후 자동 복구 | farm-favorites-app, farm-home-tabs-app, farm-job-screens 복귀 조회 완료 뒤 지원 버튼 활성화 | 통과 |
| 인증 거절, 회원·역할 변경 시 이전 자료 비표시 | farm-job-screens "[O-1 개인정보]"·"[O-1 소유권]", farm-home-tabs-screen 계정 보호 6개 | 통과 |
| 미확정 지원의 최초 키·본문 보존, 명시적 재확인 때만 전송 | farm-job-screens "[D-1] 미확정 지원은 찜 세션 복귀 확인 중에도…" (두 번째 POST의 Idempotency-Key·본문이 첫 POST와 같음) | 통과 |
| 미확정 상태에서 자동 상세 GET·지원 POST 없음 | 같은 테스트(GET 1, POST 1 유지), 기존 D-1 테스트 | 통과 |
| 연속 복귀의 중복 상세 GET 방지 | farm-job-screens "[D-1] focus·visible 연속 복귀…" (GET 2회 유지, POST 없음) | 통과 |
| 늦은 응답 차단, 요청 수명 보호 | farm-job-screens "[O-1 소유권]" (`lateIgnoringAbort`), 홈 탭·찜 App 테스트 | 통과 |
| main의 MY·검색 변경과 회귀 검증 동시 통과 | farm-preferences-app (main 판), farm-job-screens 목록 서버 모드 | 통과 |

### 기대값·검사 약화 여부

- **farm-job-screens:** HEAD 대비 바뀐 단언은 1개다.
  - 674행의 검색 안내 문구 단언이 `assert.match`에서 `assert.doesNotMatch`로 바뀌었다.
  - 이 문구는 main에서 `FarmDiscovery.tsx`에서 삭제됐다(기준점 220행에 있었고, main 소스에는 없다).
  - main의 같은 테스트(666행)도 같은 `doesNotMatch` 단언으로 바뀌어 있다. 따라서 main의 의도된 변경을 반영한 것이며, 검사를 없앤 것이 아니다.
  - 나머지 차이는 HEAD에 없다. o1-o2-recheck 때 통과한 테스트 61개의 이름이 그대로 남아 있다.
- **farm-favorites-screen:** HEAD 대비 추가만 있다(2개 사례, 13줄). 삭제된 줄은 없다.
- **나머지 4개 파일:** HEAD 판이나 main 판과 바이트 단위로 같다.
- **예상 밖 요청 검사(`unexpected`):** 원래 있던 4개 파일(home-tabs-screen, favorites-app, home-tabs-app, preferences-app)에 그대로 남아 있다.
  - farm-job-screens와 farm-favorites-screen에는 원래 없었다.
  - farm-favorites-screen은 가짜 `actions` 객체로 렌더링하므로 fetch가 없다.

## 결함·관찰 사항

- **결함:** 없음.
- **M-1. MY에서 창 이탈 중에는 보존된 세션 변경 오류도 함께 숨겨진다.**
  - `useFarmFavorites.ts` 38행의 `mask`는 `away=true`로 바꾸면서 `sessionChanged` 오류를 유지한다.
  - 공지 컴포넌트는 `sessionAway`를 `sessionError`보다 먼저 확인한다. 그래서 MY에서는 이탈 중에 아무것도 표시하지 않는다. 기본 화면에서는 이탈 안내만 표시한다.
  - 이 우선순위는 통합 전 HEAD에도 있었다. 복귀 후 확인 단계에서 오류가 다시 표시되도록 설계된 것으로 보이지만, 이 조합을 다루는 정규 테스트는 없다.
  - 새 MY 테스트는 `sessionAway`를 false로 바꾼 뒤에 오류를 넣는다. 그래서 "이탈 중이면서 오류가 있는" 상태는 확인하지 않는다.
  - 요구사항("실제 확인 오류는 표시")을 이탈 중까지 포함해 해석할지는 작성자 판단이 필요하다.
- **M-2. MY에서 오류 뒤 재확인 중(`sessionError`와 `sessionChecking`이 함께 있는 상태)이면 "찜 상태를 확인하고 있어요." status가 계속 표시된다.**
  - main 판 동작 그대로이며, 이번 충돌 해결과는 무관하다.

## 미검증 범위

- 지정한 6개 외 테스트 전부. main이 바꾼 다음 테스트들은 실행하지 않았다.
  - `farm-job-list-app`, `farm-job-server-search-*`, `farm-preferences-screen`, `farm-resume-*`, `farm-salary-*`, `farm-region-map-ux`
  - `farm-crop-picker`, `farm-profile-scroll` (main에서 새로 추가)
  - `insurance-*`, `banking-integration`, 브라우저 spec
  - `farm-favorites-hook` (브랜치 변경 파일)
- 백엔드(farm-api·insurance-api)와 worker 변경. 컴파일·테스트 모두 실행하지 않았다.
- 실제 브라우저의 focus·blur·visibilitychange 순서, 서버·DB·인증 연동, 실제 MY 탭 화면 확인
- M-1 조합 상태(이탈 중이면서 세션 변경 오류). 코드만 읽어 확인했다.
- 병합 커밋 생성 이후 상태. 이번 검증은 커밋 전 인덱스 기준이다.

## 실행 전후 보존

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256·스테이징 수 (`git.txt`) | 같음 |
| MERGE_HEAD·MERGE_MSG sha256·MERGE_MODE·스테이징 diff sha256·미스테이징·충돌 미해결 수 (`merge.txt`) | 같음 |
| 스테이징 파일 목록 (`staged-name-status.txt`, 359줄) | 같음 |
| `git status --porcelain` (이 기록 폴더 제외) | 같음 |
| 추적·비무시 파일 4,208개 sha256 (`after/changed-files.txt`) | 빈 파일 (변경 없음) |
| 공유 `node_modules/.vite`·`.vite-temp` 수정 시각 | 같음 (2026-12-04 10:18) |
| `git diff --cached --check` | 종료 코드 0 |

- Git 명령은 `GIT_OPTIONAL_LOCKS=0`으로 실행해 인덱스를 갱신하지 않았다.
- git add·커밋·merge·rebase·reset·stash·checkout은 하지 않았다.
- 기존 검증 기록(unit-recheck·d1-recheck·o1-o2-recheck)은 수정하지 않았다.

## 생성한 파일 (이 폴더 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`
  - `git.txt`, `status.txt`, `hashes.txt`, `shared-cache.txt`
  - `merge.txt`, `staged-name-status.txt`
- `after/`
  - `git.txt`, `status.txt`, `changed-files.txt`(빈 파일), `shared-cache.txt`
  - `merge.txt`, `staged-name-status.txt`
- `logs/run1/`: 6개 파일 각각의 `<파일>.cmd`와 `<파일>.log`

실행 중 만든 `.vite-cache-tmp`는 실행 뒤 삭제했다. 이 기록 폴더는 추적되지 않은 상태로 남아 있으며, 스테이징하지 않았다.
