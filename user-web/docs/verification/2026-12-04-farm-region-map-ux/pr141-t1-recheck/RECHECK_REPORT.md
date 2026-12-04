# PR #141 T-1 테스트 가정 오류 수정 재검증 (2026-12-04)

- 검증자: Claude. 테스트 실행과 검토만 했고, 운영 코드와 테스트 파일은 수정하지 않았습니다.
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-region-map-ux\wonday`, 브랜치 `codex/farm-region-map-ux`
- 다른 worktree는 읽지도 수정하지도 않았습니다.

## 1. 이전 결과와 구분

| 구분 | 기록 | 결과 |
|---|---|---|
| 이전 (T-1 수정 전) | `pr141-ci-recheck/` | 20개 중 19 통과, 1 실패, 종료 코드 1 (76행 `detailReads.length > 0`) |
| **이번 (T-1 수정 후)** | 이 폴더 | **20개 중 20 통과, 종료 코드 0** |

두 결과는 합산하지 않습니다.

## 2. 실행

명령(`user-web`에서 파일 전체 실행, 이름 필터 없음):

```
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-region-map-ux/wonday/user-web/docs/verification/2026-12-04-farm-region-map-ux/pr141-t1-recheck/.vite-cache-tmp FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/farm-preferences-app.test.mjs
```

| 실행 | 테스트 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 | 소요 |
|---|---|---|---|---|---|---|---|
| run1 | 20 | 20 | 0 | 0 | 0 | 0 | 16.2초 |

- 로그: `logs/run1/farm-preferences-app.test.mjs.log`(마지막 줄에 종료 코드), 명령: `logs/run1/*.cmd`
- 개인 Vite 캐시는 실행 뒤 삭제했습니다.
- 이번에는 진단 프로브를 실행하지 않았습니다.

## 3. 테스트 수정 검토

`git diff` 기준으로 바뀐 것은 69행의 테스트 1개뿐입니다. `beforeEach`, `afterEach`(예상 밖 요청 검사), 다른 19개 테스트는 그대로입니다.

| 확인 항목 | 판단 |
|---|---|
| 새 GET 발생 여부에 기대지 않음 | 충족. 응답마다 고유 제목(`… 응답 N`)과 요청 조건을 기록하고, 화면 카드의 제목으로 출처 요청을 찾습니다. |
| 핵심 검사가 건너뛰어지지 않음 | 충족. `titles.length === 1` → `source` 존재 → `source.request`의 키 `["page","size"]`, `page=0` 순서로 반복문 없이 바로 단언합니다. 카드나 출처가 없으면 그 자리에서 실패합니다. |
| 저장 조건(41500·품목·작업군) 자동 적용 없음 | 충족. 출처 요청의 키가 정확히 `page`, `size`뿐이어야 하므로 `regions`, `cropCodes`, `workGroupIds`가 하나라도 있으면 실패합니다. |
| 시작 조건 | `saved(1, fields(["41500"]))`. 품목·작업군은 기본값으로 들어 있습니다(`farm-preferences-support.mjs` 6행). |
| 지도 검색 검증 유지 | 유지. 지도 표시, 폼 없음, 41 → 41110, page=0, 키는 `page`·`regions`·`size`, PUT 0회. 반복문 앞에 `mapReads.length >= 2` 단언이 있어 빈 반복이 아닙니다. |
| `assert.match(text(), /전체 공고/)` | 약화 아님. 원래도 기본 모의 응답의 카드 제목 "[가상] 전체 공고"와 맞춰 보는 단언이었습니다(28행). 근로자 일자리 화면에는 "전체 공고"라는 UI 문구가 없고, 고용주 홈 탭에만 있습니다(`FarmHomeJobs.tsx` 57행). 새 제목도 비조건 응답에만 "전체 공고"가 들어가므로 의미가 같습니다. |
| 기존 기대값·예상 밖 요청 검사 | 약화 없음. |

## 4. 결함과 관찰

**결함: 없음.**

관찰:

- **T1-1. 판별력은 소스로만 확인**
  - 이 테스트가 실제로 "저장 조건이 적용된 목록"을 잡아내는지는, 출처 요청의 키를 정확히 비교하는 구조로 확인했습니다.
  - 운영 코드를 바꿔 실패를 재현하는 실험은 하지 않았습니다(운영 코드 수정 금지).
- **T1-2. 맞춤 → 상세검색 전환 때 재사용되는 목록**
  - 이전 진단(`pr141-ci-recheck/` probe1)과 같이, 상세검색 화면은 일자리 탭에 처음 들어갈 때 받은 비조건 목록을 다시 씁니다.
  - 이번 테스트는 이 동작에서도 출처 요청을 찾아 검사하므로 문제없습니다.

## 5. Git 상태 (before/·after/)

| 항목 | 작업 전 | 작업 후 |
|---|---|---|
| 브랜치 | codex/farm-region-map-ux | 같음 |
| HEAD | 2059c6f795e8… | 같음 |
| MERGE_HEAD | 없음 | 없음 |
| 스테이징 | 0개 | 0개 |
| 인덱스 해시 | 18174f17c88c… | 같음 |
| 미커밋 수정 | `tests/farm-preferences-app.test.mjs` 1개 | 같음 |
| 미추적 | `PR141_CI_FIX_NOTES.md`, `pr141-ci-recheck/` 기록 등 | 같음 |
| 파일 내용 해시 | 기록 | 변경 0개 (`after/changed-files.txt` 비어 있음) |
| 공유 `node_modules/.vite`·`.vite-temp` | 10:18:52 / 10:18:51 | 같음 |

- 추가한 것은 이 기록 폴더뿐입니다.
- git add, 브랜치 전환, merge, rebase, reset, stash, 커밋, 푸시, 의존성 변경은 하지 않았습니다.

## 6. 검증하지 않은 것

- 다른 테스트 파일, 전체 테스트, 통합 테스트, 실제 CI 재실행
- 실제 브라우저, 서버, DB
- 저장 조건을 적용하도록 운영 코드를 바꿨을 때 이 테스트가 실패하는지에 대한 실행 확인(T1-1)
