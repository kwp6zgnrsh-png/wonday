# Alt+Tab 중 일반 공고 유지·찜/지원 잠금·복귀 자동 복구 재검증 (2026-12-04)

- 검증자: Claude. 운영 코드와 테스트 파일은 수정하지 않았습니다.
- 진단 프로브 1개를 이 기록 폴더(`repro/`)에만 추가했습니다.
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-public-list-focus\wonday`, 브랜치 `codex/farm-public-list-focus`, HEAD = 기준 main `d455b5b8`(변경은 미커밋)
- 다른 worktree는 수정하지 않았습니다.

## 1. 결론

- 6개 파일 중 5개는 모두 통과했습니다. `farm-job-screens`는 **55개 중 1개 실패**(종료 코드 1)입니다.
- 실패 원인은 **운영 코드 회귀(D-1)** 입니다. 지원 결과가 미확정인 상태에서 창으로 돌아오면 공고 상세를 다시 조회합니다.
  - 이 기존 테스트는 이번에 수정되지 않았고, 새 정책과 충돌하지도 않습니다. 따라서 기대값을 바꾸지 않았습니다.
- 일반 목록 유지, 개인정보 숨김, 찜 잠금, 자동 복구, 늦은 응답 차단은 테스트와 프로브에서 모두 확인했습니다.
- 검증자가 변경한 기대값: **없음.**

## 2. 실행 결과 (run1)

명령(`user-web`에서 적힌 순서대로, 파일마다 프로세스 1개, 이름 필터 없음):

```
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-public-list-focus/wonday/user-web/docs/verification/2026-12-04-farm-public-list-focus/unit-recheck/.vite-cache-tmp FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/<파일>
```

| # | 파일 | 테스트 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 |
|---|---|---|---|---|---|---|---|
| 1 | farm-home-tabs-screen | 34 | 34 | 0 | 0 | 0 | 0 |
| 2 | farm-favorites-hook | 85 | 85 | 0 | 0 | 0 | 0 |
| 3 | farm-favorites-screen | 29 | 29 | 0 | 0 | 0 | 0 |
| 4 | farm-job-screens | 55 | 54 | **1** | 0 | 0 | **1** |
| 5 | farm-home-tabs-app | 10 | 10 | 0 | 0 | 0 | 0 |
| 6 | farm-favorites-app | 146 | 146 | 0 | 0 | 0 | 0 |

- 로그: `logs/run1/<파일>.log`(마지막 줄에 종료 코드), 명령: `logs/run1/<파일>.cmd`
- 개인 Vite 캐시는 실행 뒤 삭제했습니다.

**진단 프로브** (`repro/home-public-probe.test.mjs`, 위 집계와 별개):

| 실행 | 테스트 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 |
|---|---|---|---|---|---|---|
| probe1 | 8 | 8 | 0 | 0 | 0 | 0 |

- 프로브는 `farm-home-tabs-screen`의 준비 코드(3~38행: 모의 fetch, `afterEach`의 예상 밖 요청·쓰기 없음·CSRF 없음 검사)를 그대로 복사하고 import 경로만 바꿨습니다.
- 그 위에 아래 4절의 P1~P3만 새로 작성했습니다.

## 3. 결함

### D-1 (P2): 지원 결과 미확정 중 창 복귀가 공고 상세를 다시 조회함

- **실패 테스트:** `tests/farm-job-screens.test.mjs` 412행 "결과 미확정(500): 날짜 변경·새 지원·일정 재조회 차단, '같은 요청으로 접수 확인' → 같은 키·본문, 201 표시"
- **실패 단언:** 426행 `assert.equal(detailGets(), 1, "창 복귀도 미확정 요청을 유지하고 상세를 재조회하지 않음")`. 실제 값은 2입니다.
- **재현:**
  1. `node --test tests/farm-job-screens.test.mjs`를 실행합니다.
  2. 테스트는 날짜 2개를 고른 뒤 지원 POST를 보내고, 서버가 500을 돌려줘 결과가 미확정 상태가 됩니다.
  3. 상세 GET은 1회입니다.
  4. 이어서 window `focus`가 발생하면 상세 GET이 2회가 됩니다.
- **원인:** `src/domains/farm/components/FarmPostingDetail.tsx` 62~67행 `refreshOnReturn`
  - 기존 조건은 `query.loading || !posting || pending || application.phase === "uncertain" || sessionError || hidden`이면 재조회하지 않았습니다.
  - 새 조건은 `!posting || pending || sessionError`뿐입니다. **`application.phase === "uncertain"`과 `query.loading` 검사가 빠졌습니다.**
- **영향:**
  - 미확정 지원이 있는 동안 복귀할 때마다 상세를 다시 조회합니다.
  - 재조회 중에는 `interactionReady`가 false가 됩니다(`!query.loading`). 그래서 "같은 요청으로 접수 확인" 영역이 잠시 숨겨지고, 일정 상태도 미확정 요청 이후 값으로 바뀔 수 있습니다.
  - 이는 "이전 미확정 기록은 삭제하지 않고 표시만 제한"이라는 요구와 기존 APP-02 미확정 보호 정책에서 벗어납니다.
  - POST 재전송은 없습니다(427·429행 통과).
  - `query.loading` 검사가 빠졌으므로 focus와 visibilitychange가 연달아 오면 재조회가 겹칠 수 있습니다. 이것은 실행으로 확인하지 않았습니다.
- **영향 파일:** `FarmPostingDetail.tsx`(원인), `tests/farm-job-screens.test.mjs`(검출)
- **수정 방향(참고):** `refreshOnReturn`에서 `setAway(false)`는 그대로 두고, 재조회 조건에 `application.phase === "uncertain"`과 `query.loading`을 되살리면 됩니다.

## 4. 중점 검증 결과

| 항목 | 결과 | 근거 |
|---|---|---|
| blur·지연 복귀 확인 중 일반 목록 유지 | 통과 | home-tabs-screen "blur: 일반 공고 유지…", "[복귀 회귀] 지연된 자동 확인 중…", P2(지역별) |
| 공개 목록 유지와 개인정보 숨김 동시 성립 | 통과 | "[복귀 회귀] 맞춤 목록·조건은 blur 중 숨기고…", pagehide·탭 숨김(맞춤), favorites-screen 창 이탈 안내(찜 건수 오류·제목 숨김) |
| 찜·지원 잠금이 실제로 요청을 막음 | 통과 | 목록 찜 버튼 disabled. P3: 잠긴 버튼 클릭에도 onFavorite 0회, 복귀 뒤 1회. job-screens: 이탈·복귀 조회 중 지원 버튼 disabled, 쓰기 요청 0 |
| 복귀 성공 시 수동 버튼 없이 자동 복구 | 통과 | 이탈 중·확인 중 "로그인 상태 확인" 버튼 없음, focus 뒤 찜 버튼 활성 |
| 복귀 500: 목록 유지·조작 잠금, 다음 성공으로 복구 | 통과 | "[복귀 회귀] 복귀 확인 500은…" |
| 401/403·다른 회원·역할 변경 시 이전 정보 숨김 | 통과 | 맞춤 탭 계정 변경 3종, 이탈 없는 focus 401/403/다른 회원(전체). **P1: 전체 목록형·캘린더형 × 로그아웃·다른 근로자·고용주 6가지(blur 뒤 복귀) 모두 숨김** |
| 늦은 세션 응답이 이탈 상태를 되돌리지 않음 | 통과 | home-tabs-screen "[회귀 H-2] 배경 확인 중 실제 blur…", favorites-hook "세션 확인 중 blur는 확인만 무효화…" |
| 진행 중 쓰기·이전 성공·미확정 보존, 포커스 보호 | 찜은 통과, **지원 미확정은 D-1** | favorites-hook 144·145행(blur 중 PUT 유지), favorites-app F-2~F-4 포커스 테스트, job-screens 성공 결과 숨김·복원. 미확정 상세 재조회는 실패 |
| 새로고침·페이지 처리·예상 밖 요청 검사 유지 | 유지 | 각 파일 `afterEach` 변경 없음, 위반 0 |
| 자동 PUT·지원 POST 없음 | 통과 | home-tabs-screen `afterEach` 쓰기 0, job-screens 새 테스트 2개(POST 수 그대로) |

## 5. 작성자의 테스트 수정 검토

`git diff` 기준으로 테스트 4개 파일을 검토했습니다.

- **정당한 기대값 갱신 (새 정책 반영)**
  - home-tabs-screen "blur:" 테스트: blur 뒤 카드가 사라진다는 기대를 카드 유지·찜 잠금·수동 버튼 없음으로 바꿨습니다.
  - "[회귀 H-2] 배경 확인 중 실제 blur": 기존 "카드 숨김"을 "카드 유지 + 늦은 성공에도 잠금 유지"로 바꿨습니다.
  - 두 경우 모두 늦은 응답 차단 검사는 유지됩니다.
- **범위가 옮겨진 테스트 (관찰 O-1)**
  - "복귀에서 로그아웃/다른 근로자/고용주 역할"과 "캘린더 응답 대기 중 blur" 테스트의 시작 탭이 전체에서 '맞춤 일자리'로 바뀌었습니다.
  - 그 결과 **일반(전체) 공고가 이탈 뒤 계정 변경 확인 시 숨겨지는지**가 원래 파일에서는 더 이상 검사되지 않습니다.
  - P1 프로브(6가지)로 현재 코드가 숨기는 것은 확인했습니다. 회귀 방지를 위해 원래 테스트 파일에도 전체 탭 사례를 남기기를 권장합니다.
- **새 테스트:** home-tabs-screen 3개, favorites-hook 1개, favorites-screen 1개, job-screens 2개가 추가됐습니다. 기존 단언을 약화한 곳은 없습니다.
- **수정되지 않은 기존 테스트:** job-screens 426행(D-1)은 작성자가 손대지 않았는데 실패합니다. 참고 문서의 "검증 상태"에 단위 테스트를 실행하지 않았다고 적혀 있어, 작성자 단계에서 발견되지 않은 것으로 보입니다.

## 6. 관찰

- **O-1.** 위 5절의 계정 변경 검사 범위 이동입니다. 현재 동작은 P1로 확인했습니다.
- **O-2. 찜 잠금 방식:** 목록 찜 잠금은 `disabled` 속성과 `FarmFavoriteButton`의 `if(disabled)return`으로 이중 차단됩니다.
- **O-3. 지원 상세의 세션 확인:** 지원 상세의 잠금 해제는 찜 세션(`FarmFavoriteContext.ready`)과 상세 재조회 완료에 의존합니다.
  - 찜 Context가 없는 화면에서는 상세 재조회 완료만으로 잠금이 풀립니다.
  - 단위 테스트는 Context 없이 렌더링하므로 이 조건만 확인했습니다. App에서 Context와 함께 동작하는 경우는 이번 6개 파일에서 직접 검사하지 않았습니다.

## 7. Git 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-public-list-focus | 같음 |
| HEAD | d455b5b879fe… (기준 main과 같음) | 같음 |
| MERGE_HEAD | 없음 | 없음 |
| 스테이징 | 0개 | 0개 |
| 인덱스 해시 | 209cce91cac0… | 같음 |
| 미커밋 수정 | 9개(운영 코드 5, 테스트 4) | 같음 |
| 미추적 | `docs/farm-public-list-focus.md` | 같음 + 이 기록 폴더 |
| 파일 내용 해시 | 기록 | 변경 0개 (`after/changed-files.txt` 비어 있음) |
| 공유 `node_modules/.vite`·`.vite-temp` | 10:18:52 / 10:18:51 | 같음 |

- 추가한 것은 이 기록 폴더(보고서, 로그, 스냅샷, 진단 프로브)뿐입니다.
- git add, 브랜치 전환, merge, rebase, reset, stash, 커밋, 푸시, 의존성 설치·변경은 하지 않았습니다.

## 8. 검증하지 않은 것

- 6개 외 테스트 파일, 전체 테스트, 통합 테스트, CI, tsc, eslint
- D-1 수정 뒤의 결과
- focus와 visibilitychange가 겹칠 때의 중복 상세 조회(D-1의 `query.loading` 부분)
- App에서 찜 Context와 함께 동작할 때 지원 상세 잠금이 풀리는 시점(O-3)
- 실제 브라우저의 Alt+Tab 이벤트 순서, 실제 서버·DB
