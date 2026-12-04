# 지원자별 보기 G-1~G-3 수정 재검증 (2026-12-04)

- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-applicants-grouped\wonday`, 브랜치 `codex/farm-applicants-grouped`
- HEAD `fa3156f0`. MERGE_HEAD 없음. 스테이징 0개. 인덱스 해시 `754a1674…`는 전과 후가 같음.
- 커밋·푸시·스테이징 변경 없음. 다른 worktree는 건드리지 않음.
- 수정 기록: `review-fixes/FIX_NOTES.md` (10:51). 처음 검증 기록 `initial/`은 그대로 둠.

## 결론

G-1, G-2, G-3 모두 해결됐습니다. 새 결함은 없습니다.

## 실행 결과 (각 파일 따로 실행, 결과를 더하지 않음)

- 환경: `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-applicants-grouped/g1-g3-recheck/.vite-cache-tmp` (끝나고 지움), `FARM_TEST_VITE_CONFIG_LOADER=runner`
- 명령: user-web 폴더에서 `node --test tests/<파일>.test.mjs`

| 파일 | 실행 | 종료 코드 | 통과/전체 | skip | todo | 로그 |
|---|---|---|---|---|---|---|
| farm-posting-applicants-api | 1차 (보완 전) | 0 | 63/63 | 0 | 0 | logs/run1 |
| farm-posting-applicants-api | 2차 (보완 후, 최종) | 0 | 69/69 | 0 | 0 | logs/run2 |
| farm-posting-applicants-app | 1차 (보완 전) | 0 | 19/19 | 0 | 0 | logs/run1 |
| farm-posting-applicants-app | 2차 (보완 후, 최종) | 0 | 22/22 | 0 | 0 | logs/run2 |
| farm-applicants-screen | 1차 | 0 | 54/54 | 0 | 0 | logs/run1 |
| farm-applicants-screen | 2차 (바꾸지 않은 파일) | 0 | 54/54 | 0 | 0 | logs/run2 |

기타 검사:
- 타입 검사 `tsc --noEmit -p tsconfig.json`: 종료 코드 0 (logs/tsc.log)
- 변경 소스 6개 린트 (`FarmPostingApplicants.tsx`, `FarmEmployerPostingDetail.tsx`, `FarmApplicants.tsx`, `farmPostingApplicantsApi.ts`, `farmApplicantApi.ts`, `useFarmPostingApplicants.ts`): 종료 코드 0, 오류 0, 경고 0 (logs/eslint.log)
- 문법 검사 `node --check`: 3개 파일 모두 종료 코드 0 (logs/node-check.log)

## 항목별 확인

| 항목 | 결과 | 근거 |
|---|---|---|
| G-1 상세에 갔다 와도 필터 유지 | 통과 | 기존 [회귀 G-1] 검사 |
| G-1 pagehide 뒤 돌아와도 필터 유지, 돌아오기 전에는 자료 숨김 | 통과 | 기존 [회귀 G-1] 검사 |
| G-1 상세에 갔다 와도 조회 인원·다음 페이지 위치 유지 | 통과 | 이번에 추가한 검사 |
| G-1 같은 회원 복귀 때 숨긴 뒤 다시 조회 | 통과 | 기존 "blur 즉시 숨김" 검사 |
| G-1 로그아웃·다른 고용주·근로자로 복귀하면 자료 안 보임 | 통과 | 기존 "복귀에서 …" 검사 3개 |
| G-1 다른 회원·다른 공고에서는 초기화 | 코드로만 확인 | 아래 "한계" 참고 |
| G-2 NOT_SELECTED + WORKER_WITHDRAWN인데 근무 상태가 '미선정'이면 거절 | 통과 | 기존 [회귀 G-2] 검사 |
| G-2 WORKER_WITHDRAWN인데 근무 상태가 CANCELLED·PENDING·UNKNOWN이면 거절 | 통과 | 이번에 추가한 검사 |
| G-2 정상 지원 취소, 다른 사유의 미선정, 사유 없는 미선정은 통과 | 통과 | 이번에 추가한 검사 |
| G-3 지원자별 보기에서 연 상세: 문구 "← 지원자별 보기로", 누르면 지원자별 보기로 돌아감 | 통과 | 기존 [회귀 G-3] 검사 + 이번 검사 |
| G-3 날짜별로 연 상세: 문구 "← 날짜별 모집 현황으로", 누르면 날짜별 화면 (지원자별 보기를 다녀온 뒤에도) | 통과 | 이번에 추가한 검사 |
| 같은 회원 상세 재조회 때 선정 요청 유지, 실제로 떠나면 중단 | 통과 | 기존 검사 2개 (app 61·65행) |
| 사람 중복 제거, 모든 날짜 반환, 개인정보 버림, 현재 회차만 | 통과 | 기존 api 검사 |

G-2 확인: 서버 SQL(`PostingApplicantGroupRepository.java` 12행)은 NOT_SELECTED + WORKER_WITHDRAWN을 항상 WITHDRAWN으로 바꿉니다. 화면 쪽 검사(`farmPostingApplicantsApi.ts` 21행)는 이 규칙을 양방향으로 똑같이 확인합니다.

## 추가한 검사 (기존 검사와 기대값은 고치지 않음)

원래 파일 사본: `repro/farm-posting-applicants-app.before.mjs`, `repro/farm-posting-applicants-api.before.mjs`

- farm-posting-applicants-app (3개)
  - `[회귀] 조회 인원·다음 페이지가 상세 왕복 뒤에도 유지`
  - `[회귀] 지원자별 보기에서 연 상세의 뒤로 버튼 문구는 '지원자별 보기로'`
  - `[회귀] 날짜별로 연 상세는 기존 문구·동작 유지 (지원자별 보기를 다녀온 뒤에도)`
- farm-posting-applicants-api (6개)
  - `[회귀] 지원 취소 대응: 다른 사유의 미선정은 일반 미선정으로 통과`
  - `[회귀] 지원 취소 대응: 정상 지원 취소는 통과`
  - `[회귀] 지원 취소 대응: WORKER_WITHDRAWN인데 근무 상태 CANCELLED / PENDING / UNKNOWN 거절` (3개)
  - `[회귀] 지원 취소 대응: 미선정 사유 없는 일반 미선정 통과`

시험용 원본은 `repro/app-edges.test.mjs`, `repro/api-edges.test.mjs`에 있고, 실행 로그는 `logs/probe`에 있습니다.

## 한계

- **다른 공고로 바꿀 때 초기화:** 테스트로 확인하지 못했습니다. 시험(`repro/app-edges.test.mjs`의 P2)이 실패했는데, 화면 결함이 아니라 다른 공고 카드를 찾지 못해서입니다. 공고 상세를 연 상태에서는 공고 목록으로 돌아가는 버튼이 없습니다. 돌아가는 버튼은 공고를 못 찾았을 때만 보입니다.
  - 코드상으로는 초기화됩니다. `App.tsx` 1145행은 공고 상세를 회원 ID와 공고 ID로 구분하므로, 회원이나 공고가 바뀌면 상세가 새로 만들어집니다. 필터 상태도 이 상세 안에 있습니다.
- **다른 회원으로 바꿀 때 초기화:** 다시 로그인한 뒤 필터가 초기화되는지는 테스트하지 않았습니다. 이것도 위와 같은 코드로 보장됩니다.
- **실행하지 않은 것:** 이 3개 파일 말고는 실행하지 않았습니다. 서버(Java) 테스트, 통합 테스트, 실제 브라우저도 확인하지 않았습니다.
- **변이 검사:** 운영 코드를 일부러 망가뜨려 보는 검사는 하지 않았습니다.
- **공유 캐시:** `node_modules/.vite`와 `.vite-temp`의 시각은 전과 후가 같습니다 (10:18, 이전 작업에서 생긴 것).

## 전후 Git 상태

- `before/`와 `after/` 폴더에 브랜치, HEAD, 인덱스 해시, status, 파일 해시를 기록했습니다.
- 바뀐 파일은 테스트 파일 2개입니다 (`after/changed-files.txt`). `tests/farm-posting-applicants-api.test.mjs`와 `tests/farm-posting-applicants-app.test.mjs`이고, 둘 다 원래 추적되지 않던 파일입니다. status 목록은 전과 후가 같습니다.
- 이 기록 폴더 `g1-g3-recheck/`가 새로 생겼습니다.
