# 맞춤 D-1~D-4 수정 재검증 (2026-12-04)

- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-preferences\wonday`
- 브랜치: `codex/farm-preferences`
- HEAD: `fa3156f0`. MERGE_HEAD는 없습니다.
- 스테이징: 0개. 인덱스 해시 `e70a6cfc…`는 검증 전과 후가 같습니다.
- 커밋·푸시·스테이징 변경은 하지 않았습니다. 다른 작업 폴더는 건드리지 않았습니다.
- 수정 기록: `review-fixes/FIX_NOTES.md`. 처음 검증 기록 `initial/`은 그대로 두었습니다.

## 결론

- D-1, D-3, D-4는 해결됐습니다.
- D-2는 대부분 해결됐습니다. 다만 경계 1건이 남았습니다(D-5, P3).

## 실행 결과

각 파일을 따로 실행했고, 결과를 서로 더하지 않았습니다.

- 환경 변수: `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-preferences/d1-d4-recheck/.vite-cache-tmp` (끝난 뒤 지움), `FARM_TEST_VITE_CONFIG_LOADER=runner`
- 명령: user-web 폴더에서 `node --test tests/<파일>.test.mjs`

| 파일 | 실행 | 종료 코드 | 통과/전체 | skip | todo | 로그 |
|---|---|---|---|---|---|---|
| farm-preferences-hook | 1차 | 0 | 40/40 | 0 | 0 | logs/run1 |
| farm-preferences-hook | 2차 (파일은 그대로) | 0 | 40/40 | 0 | 0 | logs/run2 |
| farm-preferences-screen | 1차 (검사 추가 전) | 0 | 26/26 | 0 | 0 | logs/run1 |
| farm-preferences-screen | 2차 (검사 추가 후, 최종) | 0 | 30/30 | 0 | 0 | logs/run2 |
| farm-preferences-app | 1차 | 0 | 20/20 | 0 | 0 | logs/run1 |
| farm-preferences-app | 2차 (파일은 그대로) | 0 | 20/20 | 0 | 0 | logs/run2 |

처음 검증 때는 hook 39/40, app 15/20이었습니다. 그때 실패하던 검사의 기대값은 바뀌지 않았습니다. 이름만 `[회귀 D-n]`으로 바뀌었고, 이번에는 모두 통과합니다.

기타 검사:

- 타입 검사 `tsc --noEmit -p tsconfig.json`: 종료 코드 0 (logs/tsc.log)
- 린트 (`FarmServerPreferences.tsx`, `useFarmPreferences.ts`, `App.tsx`): 종료 코드 0, 오류 0, 경고 0 (logs/eslint.log)
- 문법 검사 `node --check`: 3개 파일 모두 종료 코드 0 (logs/node-check.log)

## 항목별 확인

| 항목 | 결과 | 근거 |
|---|---|---|
| D-1 맞춤 목록에 전체 공고의 오류 안내가 섞이지 않음 | 통과 | app [회귀 D-1] 3개 |
| D-1 맞춤 목록에 전체 공고의 '다음 공고'와 새로고침 버튼이 없음 | 통과 | app [회귀 D-1] 3개 |
| D-1 빈 설정에서 조건 없이 추가 조회하지 않음 | 통과 | app [회귀 D-1], "MY 맞춤 일자리: 빈 설정 …" |
| D-1 맞춤 목록 자체의 다음 페이지(같은 조건, page=1)는 그대로 동작 | 통과 | 기존 screen 검사 "다음 페이지는 같은 조건의 page=1 …". 같은 내용을 따로 시험해서도 확인함 (logs/probe/matched-next.log) |
| D-2 첫 키보드 진입: 조회가 늦게 끝나도 끝난 뒤 폼 안으로 이동 | 통과 | app [회귀 D-2], 이번에 추가한 검사 |
| D-2 조회 중 사용자가 밖으로 옮긴 초점은 가져오지 않음 | 통과 | 이번에 추가한 검사 |
| D-2 조회 중 창 blur 또는 pagehide → 초점 예약을 버림 | 통과 | 이번에 추가한 검사 2개 |
| D-2 세션 차단 확인 → 초점 예약을 버림 | 코드로만 확인 | `FarmServerPreferences.tsx` 27행. 테스트 화면에서는 로그인 복구를 흉내 낼 수 없었음 |
| D-2 조회 중 화면 숨김(visibilitychange만 발생) | **실패 (D-5)** | repro/focus-edges.test.mjs K5 |
| D-3 화면에 다시 들어온 첫 화면에서 세션 확인 전에 이전 조건이 안 보임 | 통과 | hook·app [회귀 D-3] |
| D-3 같은 회원 복구 때 초안·이전 성공·미확정이 남고, 자동 PUT 없음 | 통과 | hook "화면 이탈(비활성)은 저장을 중단 …", "PUT 401 …", app "같은 회원의 일시 401 …" |
| 다른 회원·역할 전환, 늦은 응답, 409·403 비교 실패, 이전 미확정, 찜, 페이지 보호 | 통과 | hook·app 기존 검사 (A→B→A, 복귀 3종, 409, 403, 찜, 고용주) |

### D-4 문서 대조 (코드를 실행하지 않고 읽어서 확인)

- 문서는 "맞춤 목록은 기존 공고 검색 API의 page/size·hasNext를 재사용"한다고 적었습니다. 실제 공고 API도 같습니다: 요청 `page`·`size` (`farmJobApi.ts` 136행), 응답 `page`·`size`·`hasNext` 검사 (139·150행). 맞춤 목록은 같은 `useFarmPostingList`에 `preferencesSearch`를 넘겨 이 API를 씁니다.
- 문서의 경로 `/api/me/job-preferences`는 서버 `PreferenceApi.java` 11행과 같습니다. 화면 코드가 부르는 `/api/farm/me/…`는 Vite 프록시(`vite.config` 18행)가 `/api/…`로 바꿔 서버에 보냅니다.
- 처음 검증 때 지적한 커서 설명은 문서에서 사라졌습니다.

## 결함

### D-5 (P3) 조회 중 화면이 숨겨졌다 돌아와도 초점 예약이 남음

- **재현:** `repro/focus-edges.test.mjs`의 K5 (logs/probe/focus-edges-2.log, 종료 코드 1)
  1. 키보드로 '맞춤 설정'을 연다.
  2. 조회가 끝나기 전에 화면이 숨겨졌다가(visibilityState hidden) 다시 보인다.
  3. 조회가 끝나면 초점이 폼 안으로 옮겨진다.
- **원인:** 편집기는 창 blur와 pagehide 때만 예약을 버립니다(21행). `visibilitychange`는 듣지 않습니다. 이력서 화면은 `visibilitychange`도 처리합니다.
- **영향:** 크다고 보기 어렵습니다. 대부분의 브라우저는 탭을 숨길 때 창 blur도 함께 보냅니다. 그러면 예약이 버려집니다(K3 통과). blur 없이 숨김만 일어나는 경우에만 문제가 됩니다. 실제 브라우저에서는 확인하지 않았습니다.
- 정식 테스트 파일에는 넣지 않고, 재현 파일에만 두었습니다.

## 추가한 검사

`farm-preferences-screen.test.mjs` 끝에 4개를 추가했습니다. 기존 검사와 기대값은 고치지 않았습니다. 원래 파일 사본은 `repro/farm-preferences-screen.before.mjs`에 있습니다.

1. `[회귀] 조회가 늦게 끝나도 첫 키보드 진입 초점은 폼 안으로`
2. `[회귀] 조회 중 사용자가 밖으로 옮긴 초점은 빼앗지 않음`
3. `[회귀] 조회 중 창 blur → 예약 폐기`
4. `[회귀] 조회 중 pagehide → 예약 폐기`

이 검사들은 App처럼 편집기를 열 때 훅이 켜지는 작은 화면(`Entry`)을 씁니다. 조회 응답은 일부러 늦춥니다.

## 한계

- 이 3개 파일만 실행했습니다. API 테스트, Java 테스트, 통합 테스트, 실제 브라우저는 실행하지 않았습니다.
- 운영 코드를 일부러 망가뜨려 테스트가 잡아내는지 보는 검사(변이 검사)는 하지 않았습니다.
- 세션 차단 뒤 초점 예약을 버리는 동작은 코드로만 확인했습니다.
- 새 알림·홈 작업 폴더의 사본은 건드리지 않았습니다.
- 공유 `node_modules/.vite`와 `.vite-temp`의 시각은 전과 후가 같습니다(10:18, 이전 작업에서 생긴 것).

## 전후 Git 상태

- `before/`와 `after/` 폴더에 브랜치, HEAD, 인덱스 해시, status, 파일 해시를 기록했습니다.
- 바뀐 파일은 `user-web/tests/farm-preferences-screen.test.mjs` 1개입니다(after/changed-files.txt). 원래부터 추적되지 않던 파일입니다. status 목록은 전과 후가 같습니다.
- 이 기록 폴더 `d1-d4-recheck/`가 새로 생겼습니다.
