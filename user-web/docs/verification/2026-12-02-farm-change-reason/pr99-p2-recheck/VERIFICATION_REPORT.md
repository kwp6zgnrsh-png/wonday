# PR #99 CHANGE-04 P2 두 건 수정 재검증 보고서

- 일자: 2026-12-02 / 검증자: Claude(단위 수준, jsdom·모의 fetch)
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-change-reason\wonday`, 브랜치 `codex/farm-change-reason`
- 대상 HEAD: `bd5a5cb`(feat: CHANGE-04 변경 결과 조회·사유 보완 API 프런트 연결). upstream `origin/codex/farm-change-reason`과 앞섬·뒤처짐 0/0
- 대상 수정: HEAD 위의 미커밋 변경(운영 코드 `FarmChangeReasonPanel.tsx`·`useFarmChangeReason.ts`, 문서 1, Codex 테스트 2)
- 이전 기록(r1-r2-t1-recheck의 319/319 등)은 수정 전 결과이며 이번 수치와 합산하지 않는다.

## 1. 결론

- P2-1(최신 기록 비교 실패 시 저장 차단)과 P2-2(미확정 저장의 최초 초안 복구)는 요구대로 동작한다. 결함은 발견하지 못했다.
- 최종 묶음(요청 6파일, `--test-concurrency=1`): **185/185 통과**, fail 0, cancelled 0, skipped 0, todo 0.
- tsc(`--noEmit --incremental false`) 0, ESLint `--no-cache`(변경 src 2 + 변경 테스트 3) 0, `git diff --check` 0.

## 2. 대상 파일 확인

요청한 6개 파일이 모두 같은 이름으로 있다.
- `farm-change-reason-api`, `-hook`, `-screen`, `-app`, `-regressions`, `-d1-d3-recheck`(.test.mjs)

## 3. 파일별 결과(단독 순차, per-file-final/)

| 파일 | 테스트 | 통과 | 실패 | 기준선(검증자 보강 전) |
|---|---|---|---|---|
| farm-change-reason-api | 63 | 63 | 0 | 63/63 |
| farm-change-reason-hook | 53 | 53 | 0 | 53/53 |
| farm-change-reason-screen | 26 | 26 | 0 | 26/26 |
| farm-change-reason-app | 11 | 11 | 0 | 11/11 |
| farm-change-reason-regressions | 4 | 4 | 0 | 4/4 |
| farm-change-reason-d1-d3-recheck | 28 | 28 | 0 | 22/22(검증자 +6) |
| **묶음** | **185** | **185** | **0** | 기준선 파일별 합 179 |

## 4. 필수 시나리오 결과

| 시나리오 | 결과 | 근거 |
|---|---|---|
| A. PUT 409·403 각각 → 비교 GET 500·통신 실패 → GET 200 | 충족. 작성 내용과 비교 버튼 유지, GET 성공 전 저장 버튼 비활성, form submit을 직접 발생시켜도 PUT 없음, GET 성공만으로 자동 저장 없음, 명시적 저장은 최신 버전(4)으로 전송. 403은 같은 고용주라 상세 유지 | Codex 화면 4조합·훅 2건, 검증자 App 2건(통신 실패와 500을 연속으로 확인) |
| B. 미확정 500 → 닫기 → 같은 요청 재확인 409 → GET 200(상위 버전·다른 내용) | 충족. 재확인 PUT은 원래 버전·본문 그대로. 이전 성공(v4)이 별도 보존된다. 편집기를 다시 열면 최신 기록은 비교 기준으로, 최초 사유·기상 세부·설명은 입력값으로 함께 보인다. 복구만으로 저장하지 않고, 명시적 저장만 최신 버전(6)과 최초 본문으로 PUT한다 | Codex 화면·훅, 검증자 App |
| C. 재확인 PUT보다 최신 GET이 먼저 버전 증가를 감지 | 충족. 미확정이 풀리고 재확인 버튼이 사라지며 자동 PUT은 없다. 편집기에서 최초 초안이 복구되고 명시적 저장만 최신 버전으로 PUT한다 | Codex 화면, 검증자 App |
| D. 기존 보호 회귀 | 충족. 이전 성공·미확정 이력 보존. 인증 차단·다른 고용주 확인 중 초안·개인정보 미노출. 같은 ID 근로자 화면에 초안·미확정 미노출. 원래 고용주로 복귀하면 새 GET 전에는 숨기고, 이후 미확정 이력 복구와 편집기에서만 초안 복구. 계정 전환·재인증·복귀 과정에서 임의 PUT·POST 없음. 저장 성공 뒤 호출 버튼 포커스 복원 유지 | Codex 훅, 기존 D-1~D-3·R-1·T-1 테스트, 검증자 App 2건 |

## 5. 코드 검토 요약

- 훅 원장에 `needsComparison`과 `draft`가 추가됐다.
  - PUT 409·403에서 `needsComparison`을 켠다. 최신 GET 성공 때만 끈다. GET 실패 경로는 이전 상태를 그대로 둔다.
  - `save()`는 재확인이 아닌 신규 저장에서 `needsComparison`이면 거부한다.
- 패널은 비교 시작 시 `compared`를 false로 내린다.
  - `canSave`에 `!needsComparison`이 추가됐다.
  - 비교 버튼 표시 조건에 `needsComparison || !compared`가 추가돼, 조회 실패 뒤에도 비교 경로가 남는다.
- `draft`는 PUT 준비 시 보관되고, 성공 또는 최신 GET에서 반영을 확인하면 정리된다.
  - 차단 중에는 `visible`과 `draftFor()`가 초안을 숨긴다.
  - `draftFor()`는 회원·역할 접두어와 차단 여부를 확인한다.
- 문서(`docs/farm-change-reason-api.md`, `PR99-P2-fix-notes.md`)가 코드와 일치한다.

## 6. 테스트 변경(검증자)

`tests/farm-change-reason-d1-d3-recheck.test.mjs` 끝에 describe "PR #99 P2 재검증 보강(App)" 6건을 추가했다. 기존 테스트와 기대값은 수정하지 않았다.

변경 이유: Codex 보강은 훅·화면 단위다. App 전체(실제 훅·D-1 403 분류·상세 연결)에서 같은 시나리오와 계정·역할 전환을 확인하려고 추가했다.

1·2. PUT 409·403(같은 고용주) → 비교 GET 통신 실패 → 500 → 200: 매 실패 뒤 작성 내용·비교 버튼 유지, 저장 비활성, 직접 submit에도 PUT 없음, 자동 저장 없음, 명시적 저장 v4, 저장 뒤 호출 버튼 포커스
3. 이전 성공 v4 → 미확정 500 → 재확인 409 → GET v6: 재확인 본문 동일, 이전 성공 보존, 편집기에 최신 기록과 최초 초안(사유·기상 세부·설명), 명시적 저장 v6
4. 미확정 500 → 최신 GET이 먼저 v4 감지: 재확인 버튼 없음, 자동 PUT 없음, 편집기 초안 복구, 명시적 저장 v4
5. 미확정 초안 → 상세 401 → 로그인 확인 결과 다른 고용주: 초안·개인정보·패널 미노출, PUT·POST 없음
6. 미확정 초안 → 같은 ID 근로자 → 원래 고용주: 근로자 화면 미노출, 새 GET 전 미노출, 복귀 뒤 미확정 이력 복구, 편집기 경로에서만 초안 복구, PUT·POST 없음

유지한 기존 기대값:
- D-1 403 분류, 이전 성공·미확정 보존, D-2 요청 수명, D-3 역할 분리, R-1 실제 상세 숨김, T-1 호출 버튼 포커스 단언(검증자 기존 22건)은 그대로이며 모두 통과했다.

## 7. 검증 전후 변경 파일

| 구분 | 검증 전(git status) | 검증 후 |
|---|---|---|
| 운영 코드 | ` M src/FarmChangeReasonPanel.tsx`, ` M src/useFarmChangeReason.ts` | 동일(src 해시 cmp 동일) |
| 문서 | ` M docs/farm-change-reason-api.md`, `?? docs/verification/…/PR99-P2-fix-notes.md` | 동일 |
| 테스트 | ` M tests/farm-change-reason-hook.test.mjs`, ` M tests/farm-change-reason-screen.test.mjs` | 동일 + ` M tests/farm-change-reason-d1-d3-recheck.test.mjs`(검증자 보강) |
| 기록 | — | `?? docs/verification/…/pr99-p2-recheck/`(이번 기록) |
| HEAD·스테이징·인덱스 | bd5a5cb·0·a9721473… | 동일 |
| 기존 검증 기록 134개 | — | 해시 cmp 동일(덮어쓰지 않음) |

## 8. 미검증 범위

- 모든 HTTP는 모의 fetch다. 실제 서버의 409·403 본문, CSRF, 세션, 실제 DB는 실행하지 않았다.
- 포커스, form submit 이벤트, blur·focus, inert는 jsdom 결과이며 실제 브라우저 결과가 아니다.
- 요청 6파일 외 테스트(지원자·선정·지원 이력 등), 전체 npm test, HTTP 통합 테스트, E2E, 변이 검사는 실행하지 않았다.
- 다른 worktree에는 접근하지 않았다. 의존성 설치·업데이트, 커밋·푸시·병합·스테이징도 하지 않았다.

상세: DEFECTS.md, OBSERVATIONS.md, commands.txt
