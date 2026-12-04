# PR #133 찜 가짜 응답(mock) 누락 수정 재검증 (2026-12-04)

## 결론

수정이 맞습니다. 테스트 27개가 모두 통과합니다. 수정 전 파일로 돌리면 27개가 모두 실패합니다. 찜 요청에 가짜 응답이 없어서입니다.

## 작업 폴더 상태 (전과 후 같음)

- 폴더: `C:\Users\HCB\.codex\worktrees\farm-application-withdrawal\wonday`
- 브랜치: `codex/farm-application-withdrawal`
- HEAD: `808c1d33`
- MERGE_HEAD: 없음
- 충돌 파일: 없음
- 스테이징: 0개. 인덱스 해시 `397c0f46…`는 전후가 같습니다.
- 커밋하지 않은 수정: `user-web/tests/farm-application-withdrawal-app.test.mjs` 1개. 다른 작업자가 고친 것이며, 저는 건드리지 않았습니다.
- 자세한 값은 `before/`, `after/` 폴더에 있습니다. 바뀐 파일은 없습니다(`after/changed-files.txt`가 비어 있음). status 목록도 전후가 같습니다.

## 수정 내용 확인

`git diff`로 보면 바뀐 줄은 공통 `beforeEach`에 추가된 3줄(설명 1줄 + 응답 2개)뿐입니다.

- `GET /api/farm/me/favorites/summary` → `{totalCount:0}`
- `GET /api/farm/me/favorites/status?postingIds=1` → 공고 1, 찜 안 함, version 0, 시각 null

함께 확인한 것:

- 예상 밖 요청을 잡는 `afterEach` 검사, 그리고 다른 기대값은 바뀌지 않았습니다.
- 모든 요청을 받아 주는 응답이나, 특정 요청을 검사에서 빼는 규칙은 추가되지 않았습니다.
- 기존 `SUMMARY_URL`은 지원 내역 요약(`/api/farm/me/applications/summary`)입니다. 새 찜 요약 주소와 다르므로 서로 덮어쓰지 않습니다.
- 주소는 운영 코드 `farmFavoriteApi.ts` 51행의 `/api/farm/me/favorites` 경로와 같습니다.

## 실행 결과

- 환경 변수:
  - `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-application-withdrawal/pr133-favorite-mock-recheck/.vite-cache-tmp` (끝나고 지움)
  - `FARM_TEST_VITE_CONFIG_LOADER=runner`
- 모든 명령은 user-web 폴더에서 실행했습니다.

| 명령 | 종료 코드 | 전체 | 통과 | 실패 | 취소 | 생략 | todo | 로그 |
|---|---|---|---|---|---|---|---|---|
| `node --check tests/farm-application-withdrawal-app.test.mjs` | 0 | - | - | - | - | - | - | logs/node-check.log |
| `node --test tests/farm-application-withdrawal-app.test.mjs` | 0 | 27 | 27 | 0 | 0 | 0 | 0 | logs/run1.log |
| 대조용: 수정 전(HEAD) 파일 `node --test repro/head-version.test.mjs` | 1 | 27 | 0 | 27 | 0 | 0 | 0 | logs/head-version.log |

- `git diff --check` (이 테스트 파일): 종료 코드 0. 줄 끝 공백 등 형식 문제가 없습니다.
- 대조 실행 로그에는 찜 요약 요청과 찜 상태 요청이 예상 밖 요청으로 각각 130번 나옵니다. 이번 수정이 정확히 이 두 요청을 채운다는 근거입니다.
- 대조용 파일은 HEAD 내용에서 import 경로만 바꾼 사본입니다.

통과한 기존 검사 중 요청에서 짚은 것:

- 지원 취소와 목록 재조회
- 같은 요청 재확인
- 미확정
- 다른 회원·로그아웃·고용주로 바뀔 때 숨김
- 409·500 처리
- 초점 보호(W-4, W-6, W-7)

## 한계

- 이 파일 1개만 실행했습니다. 다른 테스트 파일, 전체 npm test, Java·통합·Playwright는 실행하지 않았습니다.
- CI를 다시 돌리지 않았습니다. 이전 CI의 실패 28개와 취소 71개가 이번 수정으로 모두 풀리는지는 모릅니다. CI 재실행 결과로 확인해야 합니다.
- 공유 `node_modules/.vite`, `.vite-temp`의 시각은 전후가 같습니다(10:18).
- 이 기록 폴더 `pr133-favorite-mock-recheck/`가 새로 생겼습니다.
