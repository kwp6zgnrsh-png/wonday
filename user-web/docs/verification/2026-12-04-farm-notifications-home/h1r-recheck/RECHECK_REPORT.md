# 알림·홈 H-1R 수정 재검증 (2026-12-04)

- 검증자: Claude. 테스트 실행과 검토만 했고, 운영 코드와 테스트 파일은 수정하지 않았습니다.
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-notifications-home\wonday`
- 다른 worktree는 수정하지 않았습니다.

## 1. 이전 결과와 구분

| 파일 | 이전 (`unit-fix-recheck/`, H-1R 수정 전) | **이번 (H-1R 수정 후)** |
|---|---|---|
| farm-job-list-app | 10/11, 종료 코드 1 (H-1R) | **11/11, 종료 코드 0** |
| farm-home-tabs-screen | 29/29 | **30/30** (H-1R 테스트 1개 추가) |
| farm-home-tabs-app | 10/10 | **10/10** (H-1 테스트에 단언 2개 추가) |

이전 결과와 이번 결과는 합산하지 않습니다.

## 2. 실행

명령(`user-web`에서 적힌 순서대로, 파일마다 프로세스 1개, 이름 필터 없음):

```
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-notifications-home/wonday/user-web/docs/verification/2026-12-04-farm-notifications-home/h1r-recheck/.vite-cache-tmp FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/<파일>
```

| # | 파일 | 테스트 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 | 소요 |
|---|---|---|---|---|---|---|---|---|
| 1 | farm-job-list-app | 11 | 11 | 0 | 0 | 0 | 0 | 10.6초 |
| 2 | farm-home-tabs-screen | 30 | 30 | 0 | 0 | 0 | 0 | 8.6초 |
| 3 | farm-home-tabs-app | 10 | 10 | 0 | 0 | 0 | 0 | 13.7초 |

- 로그: `logs/run1/<파일>.log`(마지막 줄에 종료 코드), 명령: `logs/run1/<파일>.cmd`
- 개인 Vite 캐시는 실행 뒤 삭제했습니다.

**진단 프로브** (`repro/`, 위 집계와 별개):

| 실행 | 파일 | 결과 | 종료 코드 | 목적 |
|---|---|---|---|---|
| probe1 | home-tabs-screen-probe (H-1R 테스트 1개, 이름 필터) | 1/1 | 0 | 하단 중복 버튼 없음 단언이 실제로 하단 영역을 검사하는지 확인 |

## 3. 변경 범위 확인

이전 재검증 시작 때의 파일 해시(`unit-fix-recheck/before/hashes.txt`)와 비교했습니다. 바뀐 파일은 다음 3개뿐입니다.

- **`src/domains/farm/components/FarmServerHomeJobs.tsx`**
  - 76행이 `<FarmPostingQueryPages query={query} hideRefresh/>`로 바뀌었습니다.
  - `hideRefresh`는 "목록 새로고침" 버튼 한 개만 숨깁니다. 다음 페이지 버튼, 추가 조회 오류 안내, "모두 확인했어요" 안내는 그대로입니다(`FarmPostingQueryState.tsx` 14~23행).
- **`tests/farm-home-tabs-app.test.mjs`**
  - `[회귀 H-1]`에 단언 2개가 추가됐습니다. 홈의 `aria-label="목록 새로고침"` 버튼이 정확히 1개인지, 하단 영역에 텍스트 새로고침 버튼이 없는지입니다.
  - 기존 단언(svg 아이콘, 보기 방식, 목록 정확히 +1, 찜 건수 증가)은 그대로입니다.
- **`tests/farm-home-tabs-screen.test.mjs`**
  - `[회귀 H-1R]` 테스트 1개가 추가됐습니다.
  - `[회귀 H-2]` 첫 테스트의 모의만 바뀌었습니다. 이전 보고서에서 지적한, 같은 Response를 여러 호출에 함께 넘기던 문제를 호출마다 새 500 Response를 만들도록 고쳤습니다. 단언(카드 유지, 실패 안내, 복구 뒤 안내 사라짐)은 그대로입니다.

그 밖에 `farm-job-list-app`의 실패하던 단언, 각 파일의 `afterEach`(예상 밖 요청, 쓰기 없음, CSRF 없음), 다른 테스트의 기대값은 바뀌지 않았습니다.

## 4. 중점 검증 결과

| 항목 | 결과 | 근거 |
|---|---|---|
| 툴바 새로고침 아이콘·보기 방식·조회 건수 배치 | 통과 | job-list-app "홈 새로고침 아이콘은 보기 방식 옆에…"(main과 같은 테스트), home-tabs-app `[회귀 H-1]` |
| 하단 페이지 영역에 중복 새로고침 없음 | 통과 | job-list-app 209행(이전 실패 지점), home-tabs-app·screen 새 단언 |
| 전체·맞춤·지역별 × 목록·캘린더에서도 같음 | 통과 | screen `[회귀 H-1R]` 6가지 조합. probe1로 6가지 모두 하단 영역이 실제로 있음을 확인 |
| 툴바 새로고침: 목록 정확히 +1, 찜 건수 갱신 | 통과 | home-tabs-app `[회귀 H-1]` |
| 다음 페이지·조회 오류 처리 유지 | 통과 | screen "다음 페이지 버튼은 1개…", "캘린더 실패와 목록 실패를 구분…". probe1에서 하단 영역에 "다음 공고 불러오기" 또는 "모두 확인했어요"가 표시됨 |
| H-2: 일시 오류에 본문 유지, 실제 이탈 뒤 숨김, 늦은 응답 차단 | 통과 | screen `[회귀 H-2]` 5개, 기존 blur·pagehide·탭 숨김·복귀 테스트 |
| 예상 밖 요청·쓰기 없음·CSRF 없음 검사 | 유지, 통과 | 각 파일 `afterEach`는 바뀌지 않았고 위반 0 |

## 5. 결함과 관찰

**결함: 없음.** H-1R은 해결됐습니다.

관찰:

- **H1R-1. 하단 영역 존재를 단언하지 않는 테스트**
  - `[회귀 H-1R]`과 `[회귀 H-1]`의 "하단 중복 버튼 없음" 단언은 `.farm-query-pages`가 없을 때도 통과하는 형태입니다.
  - probe1에서 6가지 조합 모두 하단 영역이 있었으므로 이번 실행에서는 빈 검사가 아니었습니다.
  - 앞으로 화면 구조가 바뀌면 빈 검사가 될 수 있으므로, 영역이 있는지를 먼저 단언하면 더 안전합니다(권장 사항일 뿐, 결함 아님).
- **H1R-2. 텍스트 버튼 갱신 범위**
  - 이전 보고서에서 "하단 텍스트 버튼은 목록만 갱신"한다고 적은 부분은 버튼이 숨겨지면서 더 이상 해당 사항이 없습니다.

## 6. Git 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-notifications-home | 같음 |
| HEAD | fa3156f055cf… | 같음 |
| MERGE_HEAD (병합 대기) | ff38ff5c39fc… | 같음 |
| 충돌 파일 | 0 | 0 |
| 스테이징 | 615개 | 같음 |
| 인덱스 해시 | b53f71af1266… | 같음 |
| 스테이징 외 수정 (` M` 1개, `MM` 2개) | 기록 | 같음 |
| 미추적 | 이전 기록 + `H1R_FIX_NOTES.md` | 같음 |
| 파일 내용 해시 | 기록 | 변경 0개 (`after/changed-files.txt` 비어 있음) |
| 공유 `node_modules/.vite`·`.vite-temp` | 10:18:52 / 10:18:51 | 같음 |

- 시작 상태는 요청에 적힌 값과 같았습니다.
- 추가한 것은 이 기록 폴더(보고서, 로그, 스냅샷, 진단 프로브)뿐입니다.
- git add, 브랜치 전환, merge, rebase, reset, stash, 병합 커밋, 일반 커밋, 푸시, 의존성 변경은 하지 않았습니다.

## 7. 검증하지 않은 것

- 이번에 수정된 범위 밖의 테스트 파일(알림 hook·App, favorites-app, login-app 등 이전 재검증 대상)의 재실행. 이번 수정은 해당 파일들의 대상 코드를 바꾸지 않았습니다(해시 비교).
- Java, 통합·전체 테스트, tsc, eslint
- 실제 브라우저의 툴바 배치와 화면 표시, 실제 서버
