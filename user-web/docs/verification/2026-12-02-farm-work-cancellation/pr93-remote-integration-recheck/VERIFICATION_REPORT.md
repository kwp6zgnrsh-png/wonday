# PR #93 원격 통합·문법 오류 수정 후 App 테스트 재검증 보고서

- 일자: 2026-12-02 / 검증자: Claude(단위 수준, jsdom·모의 fetch)
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-work-cancellation\wonday`, 브랜치 `codex/farm-work-cancellation`
- HEAD `3cb4420`(Merge branch 'main' into codex/farm-work-cancellation), upstream `origin/codex/farm-work-cancellation`과 앞섬·뒤처짐 0/0
- 미커밋 운영 코드 수정: `user-web/src/FarmEmployerPostingDetail.tsx` 1개(sha256 `fb041b65…`)
- **기존 288개 통과는 원격 통합 전 결과(pr93-r1-r2-recheck/)다. 이번 수치와 합산하지 않는다.**

## 1. 결론

- App 공통 로딩 오류가 해소됐다. 요청한 21개 App 테스트 파일이 모두 테스트 본문에 진입해 통과했다.
- 최종 묶음(21파일, `--test-concurrency=1`): **308/308 통과**, fail 0, cancelled 0, skipped 0, todo 0.
- 파일별 단독 실행도 21파일 모두 통과했다(파일별 합 308, 묶음과 별개 실행).
- tsc(`--noEmit --incremental false`) 0, ESLint `--no-cache`(FarmEmployerPostingDetail.tsx, App.tsx) 0, `git diff --check` 0.
- 새 실패가 없어 실패 분류 대상이 없다. 공통 로딩 오류·모의 응답 누락·DOM 선택자 변경·실제 동작 회귀 중 어느 것도 관찰되지 않았다.
- 검증자는 테스트와 운영 코드를 수정하지 않았다. 새 결함은 발견하지 못했다.

## 2. 보존 상태(전후 비교)

| 항목 | 전 | 후 |
|---|---|---|
| 경로·브랜치 | 위와 같음 | 동일 |
| HEAD | 3cb4420 | 동일 |
| 스테이징 | 0 | 0 |
| 인덱스 sha256 | f29c993b… | 동일 |
| 미커밋 변경 | ` M user-web/src/FarmEmployerPostingDetail.tsx` | 동일(기록 폴더만 추가) |
| src 해시(src-hashes-*) | — | cmp 동일 |
| tests 해시(tests-hashes-*) | — | cmp 동일(테스트 변경 없음) |
| 기존 기록 114개 해시 | — | cmp 동일 |

## 3. 파일별 결과(단독 순차, per-file-final/)

| 파일 | 결과 | 분야 |
|---|---|---|
| auth-bottom-navigation | 1/1 | 공통 |
| farm-app-history-app | 10/10 | 농업 |
| farm-applicants-app | 6/6 | 농업 |
| farm-cancel-all-pr91-recheck | 10/10 | 농업 |
| farm-condition-confirmation-app | 11/11 | 농업 |
| farm-employer-app | 18/18 | 농업 |
| farm-insurance-guide-app | 18/18 | 농업·보험 |
| farm-job-create-app | 22/22 | 농업 |
| farm-job-list-app | 11/11 | 농업 |
| farm-login-app | 14/14 | 농업 인증 |
| farm-recruitment-close-app | 20/20 | 농업 |
| farm-salary-app | 11/11 | 농업 |
| farm-selection-app | 6/6 | 농업 |
| farm-work-cancel-all-app | 26/26 | 농업 |
| farm-work-cancellation-app | 17/17 | 농업 |
| insurance-auth-app | 24/24 | 보험 |
| insurance-claim-app | 15/15 | 보험 |
| insurance-enrollment-app | 16/16 | 보험 |
| insurance-platform-app | 21/21 | 보험 |
| insurance-product-app | 10/10 | 보험 |
| insurance-salary-reward-app | 21/21 | 보험 |
| **묶음** | **308/308** | node-final-output.txt |

- 요청한 21개 파일명은 모두 실제로 있었다.
- 기준선(baseline/)은 같은 코드·테스트로 먼저 돌린 파일별 실행이며 결과가 같다. 최종 수치와 합산하지 않는다.
- 모든 출력에서 `Error when evaluating`, `Failed to load url`, `SyntaxError`, React `Warning:`이 검색되지 않았다.

## 4. 중점 확인

1. **App 공통 모듈 로딩**: 함수 내부 import 3줄이 제거됐고 상단 import(취소 패널·두 훅 타입 포함)가 유지됐다. `actionSessionError`·`actionBusy` 선언이 복구됐다. tsc·ESLint 오류가 없고, 농업·보험 App 21파일이 모두 본문에 진입했다.
2. **개인별 취소와 날짜 전체 취소 연결**
   - App.tsx가 `workCancellationActions`와 `workCancelAllActions`를 모두 `FarmEmployerPostingDetail`에 넘긴다.
   - 개인별 취소 actions는 `FarmApplicants`(지원자 상세)까지 전달되고(farm-work-cancellation-app 17/17), 날짜 전체 취소 패널은 날짜별 모집 현황에 유지된다(farm-work-cancel-all-app 26/26, pr91-recheck 10/10).
   - busy 합산: 모집 마감·전체 취소 패널은 세 기능의 busy를 합친 `actionBusy`를 받는다. 모집 마감 중 전체 취소 비활성, 전체 취소 중 모집 마감 비활성 테스트가 통과했다. 개인별 취소 진행 중 선정 영역 비활성도 유지된다.
   - 계정 변경 오류: 세 기능 중 `sessionChanged`인 오류를 먼저 고른다. 개인별 취소 POST 401, 전체 취소 POST 401, 모집 마감 POST 401에서 공고 상세 전체를 가리는 테스트가 각각 통과했다.
   - 요청 수명·미확정·성공 이력·정보 숨김 보호 테스트가 통과했다.
3. **인증·로그인 통합**: farm-login-app 14/14, auth-bottom-navigation 1/1. /me 횟수·역할·세션 복원·다른 회원 숨김 단언을 바꾸지 않은 채 통과했다. 가입 후 자동 로그인 정책 테스트도 main 쪽 내용 그대로 통과했다.
4. **보험 회귀**: 보험 App 6파일(107건)이 기대값 변경 없이 통과했다.

## 5. 코드 검토 요약(FarmEmployerPostingDetail.tsx 미커밋 수정)

- 두 병합 부모와 비교했다.
  - PR 쪽(9fcee88): 개인별 취소 오류 우선
  - main 쪽(1cfcab4): 전체 취소 오류 우선, busy는 마감과 전체 취소만 합산
- 수정본은 세 기능의 `sessionChanged` 오류를 순서대로 찾고, 없으면 기존처럼 모집 마감의 오류를 쓴다. busy는 세 기능을 모두 합친다. 두 부모의 의도를 모두 포함한다.
- 공고 전체를 가리는 화면은 `sessionChanged`일 때만 나온다. 일시 오류(`/me` 500)는 각 패널이 따로 처리한다(OBSERVATIONS O-1).

## 6. 모의 HTTP·jsdom 한계

- 모든 HTTP는 모의 fetch다. 실제 서버의 CSRF·세션·역할 응답, 실제 DB, 외부 API는 실행하지 않았다.
- 화면 전환, 포커스, inert, 창 focus/blur, pagehide는 jsdom 동작이며 실제 브라우저 결과가 아니다.
- 통합 테스트, 실제 브라우저 E2E, 전체 npm test, 개별 API·훅·화면 테스트, 변이 검사는 실행하지 않았다.
- 다른 worktree(CHANGE-04, PR #94)에는 접근하지 않았다. 원격 반영·병합·스테이징·커밋도 하지 않았다.

상세: DEFECTS.md, OBSERVATIONS.md, commands.txt
