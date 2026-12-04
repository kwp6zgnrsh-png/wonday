# PR #142 CI 실패·리뷰 2건 수정 재검증 (2026-12-04)

- 검증자: Claude. 테스트 실행과 검토만 했고, 운영 코드와 테스트 파일은 수정하지 않았습니다.
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-notifications-home\wonday`, 브랜치 `codex/farm-notifications-home`, HEAD `79c44d68`
- 다른 worktree는 수정하지 않았습니다.

## 1. 실행 결과

명령(`user-web`에서 적힌 순서대로, 파일마다 프로세스 1개, 이름 필터 없음):

```
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-notifications-home/wonday/user-web/docs/verification/2026-12-04-farm-notifications-home/pr142-recheck/.vite-cache-tmp FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/<파일>
```

| # | 파일 | 테스트 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 | 소요 |
|---|---|---|---|---|---|---|---|---|
| 1 | farm-applicants-app | 6 | 6 | 0 | 0 | 0 | 0 | 6.4초 |
| 2 | farm-worker-notifications-app | 11 | 11 | 0 | 0 | 0 | 0 | 4.6초 |
| 3 | farm-home-tabs-screen | 31 | 31 | 0 | 0 | 0 | 0 | 6.1초 |

- 로그: `logs/run1/<파일>.log`(마지막 줄에 종료 코드), 명령: `logs/run1/<파일>.cmd`
- 개인 Vite 캐시는 실행 뒤 삭제했습니다.
- 진단 프로브는 실행하지 않았습니다.
- 앞선 재검증 결과(`h1r-recheck/` 등)와는 합산하지 않습니다. 참고로 farm-worker-notifications-app은 이전 9개에서 11개로, farm-home-tabs-screen은 30개에서 31개로 늘었습니다.

## 2. 변경 내용 검토 (`git diff`, HEAD 79c44d68 기준)

### 운영 코드 2개

- **`src/app/App.tsx` 692행**
  - `openFarmJob` 첫 줄에 `setNotificationTarget(null)`이 추가됐습니다.
  - 공고 상세와 알림 대상이 동시에 활성화되지 않게 됩니다.
- **`src/domains/farm/components/FarmServerHomeJobs.tsx` 69행**
  - 보기 전환 버튼이 `setView(value); if (value === "목록형") setDate("")`로 바뀌었습니다.
  - 건수 문구가 `view === "캘린더형" && date`일 때만 날짜를 앞에 붙입니다.

### 테스트 3개

- **farm-applicants-app**
  - 과거 안내 문구를 기대하던 테스트 1개를 실제 고용주 알림 화면 검증으로 바꿨습니다.
  - 알림 목록·건수 응답을 명시적으로 모의합니다.
  - 확인 내용: 화면 표시, "읽지 않은 알림 0건", alert 없음(모의가 빠져서 오류 화면으로 통과하는 것을 막음), 두 GET 호출, 날짜별 지원자 조회 없음.
  - `afterEach`(쓰기 없음, CSRF 없음)는 그대로입니다.
- **farm-worker-notifications-app**
  - `[회귀 PR142-1]` 2개(미읽음, 읽음)를 추가했습니다.
  - 기존 9개 테스트와 `afterEach`(알림·지원 경로의 예상 밖 요청 없음, 읽음 외 쓰기 없음)는 그대로입니다.
- **farm-home-tabs-screen**
  - `[회귀 PR142-2]` 1개를 추가했습니다. 기존 30개는 그대로입니다.

기존 기대값, 정보 보호 단언, 예상 밖 요청·쓰기·CSRF 검사가 약화된 곳은 없습니다. 바뀐 기대값은 "과거 안내 화면" 하나뿐이고, 이는 알림 기능 도입으로 화면이 바뀐 데 따른 정당한 갱신입니다.

## 3. 중점 검증 결과

| 항목 | 결과 | 근거 |
|---|---|---|
| CI에서 실패한 알림 진입 테스트가 현재 화면에 맞게 통과 | 통과 | applicants-app "알림 메뉴는 알림 API를 조회하고…" |
| 누락된 모의를 오류 화면으로 통과시키지 않음 | 통과 | 알림 영역 안 `[role="alert"]` 없음, "읽지 않은 알림 0건" 표시를 단언 |
| 알림 → 지원 상세 → 원래 공고 GET → 실제 공고 상세 | 통과 (미읽음·읽음 두 경로) | PR142-1: `/api/farm/job-postings/10` 조회, `.farm-job-detail`에 공고 제목 표시 |
| 이전 지원 상세가 남지 않음 | 통과 | PR142-1: `.farm-application-detail`과 알림 화면 모두 없음 |
| 읽음 요청 횟수, 조회만으로 쓰기 없음 | 통과 | PR142-1: 미읽음 경로는 PUT 1회, 읽음 경로는 0회. afterEach의 읽음 외 쓰기 0 |
| 목록형 요청과 날짜 표시 일치 | 통과 | PR142-2: 목록형 요청은 저장 조건 + page·size만(dates 없음). 건수 문구에서 날짜 제거 |
| 캘린더 복귀 시 선택 해제, 월 전체 검색 | 통과 | PR142-2: 눌린 날짜 버튼 없음, `dates` = 해당 월 전체 날짜 |
| 계정 변경 시 정보 숨김, 늦은 응답 차단, 예상 밖 요청 검사 | 유지, 통과 | worker-app의 복귀 3종·pagehide·blur 테스트, home-tabs-screen의 H-2·blur·늦은 응답 테스트 |

## 4. 결함과 관찰

**결함: 없음.**

관찰:

- **P142-1. 공고 조회 실패 경로는 미실행**
  - "원래 공고 보기"에서 공고 조회가 실패하거나 지연되는 경우, 알림 대상이 유지되어 지원 상세에 그대로 머무는지는 이번 테스트에 없습니다.
  - `openFarmJob`은 조회 성공 콜백에서만 불리므로 소스상 유지됩니다(실행 확인 안 함).
- **P142-2. farm-applicants-app에는 예상 밖 요청 검사가 없음 (기존부터)**
  - 이 파일의 `afterEach`는 쓰기와 CSRF만 검사하고, 예상 밖 GET 목록은 검사하지 않습니다. 이번 변경으로 생긴 문제가 아니라 원래 그랬습니다.
  - 이번 테스트는 alert 없음과 건수 표시를 단언해 모의 누락을 잡도록 보완되어 있습니다.
- **P142-3. 검증자가 남긴 임시 캐시 (검증자 정리 누락)**
  - `docs/verification/2026-12-04-farm-notifications-home/worker-notifications-unit/.vite-cache-tmp/`(2.7MB, 미추적, 커밋 안 됨)는 앞서 근로자 알림 검증 때 검증자가 만든 개인 Vite 캐시입니다.
  - 당시 정리 명령이 다른 경로(`user-web/.vite-cache-tmp`)를 가리켜 삭제되지 않았습니다.
  - 이번에는 "기존 미추적 자료 보존" 지시에 따라 그대로 두었습니다. 지워도 되는 임시 파일입니다.

## 5. Git 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-notifications-home (origin 추적) | 같음 |
| HEAD | 79c44d68ac58… | 같음 |
| MERGE_HEAD | 없음 (병합 커밋 완료 상태) | 없음 |
| 스테이징 | 0개 | 0개 |
| 인덱스 해시 | 09b3d95f96ab… | 같음 |
| 미커밋 수정 | 5개(App.tsx, FarmServerHomeJobs.tsx, 테스트 3개) | 같음 |
| 미추적 | testing-prompts, PR142_FIX_NOTES.md, 위 임시 캐시 등 | 같음 |
| 파일 내용 해시 | 기록 | 변경 0개 (`after/changed-files.txt` 비어 있음) |
| 공유 `node_modules/.vite`·`.vite-temp` | 10:18:52 / 10:18:51 | 같음 |

- 추가한 것은 이 기록 폴더뿐입니다.
- git add, 브랜치 전환, merge, rebase, reset, stash, 커밋, 푸시, 의존성 변경은 하지 않았습니다.

## 6. 검증하지 않은 것

- farm-home-tabs-app 등 3개 외 테스트 파일. 수정 기록은 "여유가 있으면 home-tabs-app도"라고 권장했지만, 요청 범위가 3개 파일이라 실행하지 않았습니다. `openFarmJob`은 홈 카드 열기에도 쓰이므로 영향 범위에 들어갑니다.
- Java, 통합·전체 테스트, tsc, eslint
- 공고 조회 실패·지연 시의 알림 대상 유지(P142-1)
- 실제 브라우저, 서버
