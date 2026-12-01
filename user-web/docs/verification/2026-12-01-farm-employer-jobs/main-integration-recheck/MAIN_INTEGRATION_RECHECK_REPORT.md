# main 통합 후 프런트 단위 테스트 재검증 보고서

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-employer-jobs\wonday`, 브랜치 `codex/farm-employer-jobs`, HEAD `766f62c`, MERGE_HEAD `bfcd13e`(병합 커밋 대기)
근거 문서: `../MAIN_INTEGRATION.md`(코드 작성 AI의 통합 기록)

상위 폴더의 기존 보고서·로그(`VERIFICATION_REPORT.md`, `FIX_REQUEST.md`, `F01_FIX.md`, `f01-recheck/`, `MAIN_INTEGRATION.md`)는 수정하지 않았다.

## 1. 결론

- 지정한 10개 파일의 최종 실행(run3)은 210개 실행, 210개 통과, 실패 0, skip 0, todo 0, 종료 코드 0이다.
- 테스트를 바꾸기 전 기준 실행(run1)도 210/210 통과했다.
- 다만 run1에서 고용주 경로 테스트 3개는 `/mine`을 모의하지 않아 **"내 공고를 불러오지 못했어요" 실패 화면 상태에서** 통과하고 있었다. 정상 조회 상태에서도 같은 보호가 성립하도록 모의 응답을 보완하고 단언을 추가했다(4절). 기존 단언은 하나도 삭제하거나 낮추지 않았다.
- 새 운영 코드 결함은 없다. FIX_REQUEST는 새로 쓰지 않았다.
- 모의 HTTP·jsdom 단위 테스트 결과다. 실제 DB·MySQL 집계, Security 체인, 실제 브라우저, GitHub CI는 검증하지 않았다.
- F01 재검증의 66개 통과는 main 통합 전 결과이며 이번 210개와 합산하지 않는다. 이번 210개 중 고용주 API·App 66개는 같은 파일을 통합 후 다시 실행한 것이다.

## 2. 사전 확인 (예상과 일치)

| 항목 | 예상 | 실제 |
|---|---|---|
| 작업 폴더 | farm-employer-jobs worktree | `/c/Users/HCB/.codex/worktrees/farm-employer-jobs/wonday` (gitdir `.git/worktrees/wonday5`) |
| 브랜치 | codex/farm-employer-jobs | 같음 |
| HEAD | 766f62c | `766f62c feat(farm): 고용주 공고 조회 및 모집 현황 집계 연결` |
| MERGE_HEAD | bfcd13e | `bfcd13e Merge pull request #72 ...` |
| 미해결 index 항목 | 0 | `git ls-files -u` 0줄, `--diff-filter=U` 0개 |
| 스테이징 | main 통합 파일 | 140개, 작업 트리 비스테이징 변경 0개 |
| MAIN_INTEGRATION.md | 별도 미커밋 | 추적되지 않음(`??`) |

### 2.1 충돌 해결 확인 (읽기만)

- `farm-login-app.test.mjs`
  - index 버전을 HEAD(고용주 쪽)·MERGE_HEAD(main 쪽)와 각각 비교했다. 양쪽 단언이 모두 남아 있다.
  - 고용주 쪽에서 남은 것: `/mine` 모의, `mineCalls >= 1`, `/mine` 외 job-postings는 근로자 목록 1회, 가입 후 로그인의 앞 6개 인증 순서와 이후 `/mine` 전후 `/me`만 허용.
  - main 쪽에서 남은 것: 급여 계좌 모의, `salaryCalls() === 1`, `fx.pending()` 비어 있음, 서버 계좌만 표시하고 체험 계좌는 이관하지 않음.
  - `/me` 기대값은 `4 + (workerHistoryCalls + salaryCalls() + mineCalls) × 2`로 세 조회를 모두 반영한다.
- `App.tsx`
  - HEAD 대비 차이는 다음뿐이다: 체험 계좌 `useSaved`·타입 import 제거, `FarmServerSalaryAccountCard`와 `consumeSalaryAccountRegistration` 추가, MY의 `salaryAccountContent`(근로자에게만) 연결.
  - 고용주 `FarmEmployerQueryNotice`·서버 요약 지표는 그대로 남아 있다.
- 고용주 전용 파일(`farmEmployerJobApi.ts`, `FarmEmployerPostingDetail.tsx` 등)과 고용주 테스트 4개는 HEAD와 같다.
  - F01 수정(`nullableText(v.timeZone)`, `timeZone === null && recruiting` 거절, "시간대 확인 필요")이 그대로 있다.
- 비교 기준: `git diff --cached HEAD`, `git diff --cached MERGE_HEAD`

## 3. 실행 결과

명령과 시각은 `node-commands.txt`, 전체 로그는 `node-run1-output.txt`·`node-run2-output.txt`·`node-run3-output.txt`에 있다.

| 실행 | 시점 | tests | pass | fail | skip | todo | 종료 코드 |
|---|---|---:|---:|---:|---:|---:|---:|
| run1 | 검증자 변경 전 | 210 | 210 | 0 | 0 | 0 | 0 |
| run2 | /mine 모의 보완 직후 | 210 | 210 | 0 | 0 | 0 | 0 |
| run3 (최종) | 단언 형식 수정 후 | 210 | 210 | 0 | 0 | 0 | 0 |

세 번은 같은 210개를 반복 실행한 것이므로 서로 합산하지 않는다.

### 3.1 run3 파일별 (출력의 최상위 블록을 각 파일의 describe·test 이름에 맞춰 셈)

| 파일 | 실행 | 통과 | 실패 | skip | todo |
|---|---:|---:|---:|---:|---:|
| `farm-employer-api.test.mjs` | 48 | 48 | 0 | 0 | 0 |
| `farm-employer-hook.test.mjs` | 11 | 11 | 0 | 0 | 0 |
| `farm-employer-app.test.mjs` | 18 | 18 | 0 | 0 | 0 |
| `farm-job-screens.test.mjs` | 51 | 51 | 0 | 0 | 0 |
| `farm-job-list-app.test.mjs` | 10 | 10 | 0 | 0 | 0 |
| `farm-login-app.test.mjs` | 14 | 14 | 0 | 0 | 0 |
| `farm-app-history-app.test.mjs` | 10 | 10 | 0 | 0 | 0 |
| `farm-salary-app.test.mjs` | 8 | 8 | 0 | 0 | 0 |
| `farm-insurance-guide-app.test.mjs` | 18 | 18 | 0 | 0 | 0 |
| `insurance-auth-app.test.mjs` | 22 | 22 | 0 | 0 | 0 |
| 이번 실행 합계 | 210 | 210 | 0 | 0 | 0 |

- `insurance-auth-app`의 22개 중 4개는 반복문과 템플릿 문자열로 이름을 만든다(202·230행). 그래서 이름 대조로는 18개만 연결되고, 남은 4개는 소스에서 확인해 이 파일로 셌다.
- run1·run2의 파일별 개수도 run3와 같다.

## 4. 검증자가 변경한 테스트 (운영 코드는 변경하지 않음)

새 조회 계약에 필요한 모의 응답 보완이다. 이전 기대값과 기존 단언은 모두 그대로 두고, 단언만 추가했다. 두 파일은 스테이징하지 않았다(`git status`에서 `MM`, `AM`).

| 파일 | 테스트 | 이전 상태 | 변경 | 유지한 보호 단언 |
|---|---|---|---|---|
| `farm-salary-app.test.mjs` | 고용주 MY에는 근로자 계좌 관리 API 호출·카드 없음 | `/mine` 미모의 → 599 → 고용주 화면이 "내 공고를 불러오지 못했어요" 상태 | `/mine` 빈 응답 모의. 추가 단언: `/mine` 조회 1회 이상, 실패 안내 없음 | 계좌 요청 0건, 계좌 카드 없음 |
| `farm-salary-app.test.mjs` | 근로자 → 고용주 역할 변경 재접속 시 근로자 계좌 카드·조회 없음 | 고용주 단계가 위와 같은 실패 상태 | `/mine` 빈 응답 모의. 추가 단언: **근로자 단계 `/mine` 0건**, 고용주 단계 정상 조회·실패 안내 없음 | 고용주 카드 없음, 계좌 GET 1회 |
| `farm-app-history-app.test.mjs` | 고용주는 지원 건수·지원 내역 API를 요청하지 않음 | 위와 같은 실패 상태 | `/mine` 빈 응답 모의. 추가 단언: `/mine` 조회 1회 이상, 실패 안내 없음 | summary 0회, 지원 내역 목록 0건 |

- **변경 이유:** 이전 상태에서는 "고용주는 근로자 API를 부르지 않는다"는 보호가 내 공고 조회 실패 화면에서만 확인됐다. 중점 확인 2의 "고용주 공고 조회 실패 안내가 다른 화면 단언과 섞이지 않도록"에 해당한다.
- **변형 확인:** 원본 두 파일에서 `/mine` 모의 줄만 뺀 임시 사본을 실행했다(check3, 로그 `mutation-check3-output.txt`). 세 테스트 모두 `내 공고 조회 실패 안내 없음` 단언에서 실패했고, 실제 값은 `'내 공고를 불러오지 못했어요. 다시 조회해 주세요.다시 조회'`였다. 따라서 추가한 단언이 실패 상태를 잡는다. 임시 사본은 삭제했다(`tests/zz-*` 0개).
- **테스트 도구 오류(검증자, 운영 결함 아님):**
  - 처음 쓴 단언은 `assert.equal(DOM요소, null)`이었다. 실패하면 jsdom 요소 전체를 출력하려다 `RangeError: Array buffer allocation failed`로 끝났다(check1·check2 로그, 무효).
  - `?.textContent ?? null` 비교로 고친 뒤 check3와 run3를 실행했다. 정상 경로에서는 두 형식 모두 통과했다(run2·run3).

## 5. 중점 확인 대응

### 5.1 고용주 조회 (프런트 단위 테스트가 확인하는 범위)

| 항목 | 확인한 테스트 | 범위 |
|---|---|---|
| 서버 집계 사용, 하위 합산으로 상위 인원을 만들지 않음 | app "홈 집계는 서버 요약(지원자 3명, 공고 합 4명 아님)…", "MY 집계…서버 요약"; api 응답 관계 검증 21개 | 프런트가 서버 값을 그대로 표시하고 관계가 어긋나면 거절하는 것까지 |
| 모집 여부는 서버 `recruiting` 사용 | app "모집 중 필터는 서버 recruiting만 사용(브라우저 시계로 재계산하지 않음)" | 프런트 |
| 상세 재조회 | app "카드 → 상세 진입 시 재조회…", "상세 재조회 중에는 이전 카드 자료를 상세로 표시하지 않고…" | 프런트 |
| null 시간대 공고 동시 표시·상세 안내·잘못된 모집 여부 거절 | app "null 시간대 공고와 정상 공고를 함께 표시하고 상세에 확인 필요 안내"; api "F01 회귀…", "F01: null 시간대의 모집 중 true 응답은 계속 거절" | 프런트 |
| 계정 변경·화면 이탈·페이지 복원 보호 | hook 11개 전체; app "근로자로 재접속…", "다른 고용주로 재접속…", "pagehide 뒤 늦은 응답 무시, pageshow(persisted)에서 재조회" | jsdom 이벤트 모의 |

아래 항목은 **서버 판정·SQL 규칙**이다. 이번 요청에서 백엔드 테스트 실행이 금지되어 다시 확인하지 않았다.

- 시작 전 OPEN 날짜가 하나라도 있으면 모집 중이고, 정원이 차도 포함한다.
- 지원자는 모든 회차와 상태에서 중복을 제거한다.
- 대기는 현재 회차의 표시 상태가 PENDING인 경우이며, 조건 재확인이 필요한 사람도 포함한다.

main 통합 전 Java 86개 실행(`../VERIFICATION_REPORT.md`)이 모의 저장소와 SQL 문자열 선언으로 확인한 기록이 있을 뿐이다. 통합 후 결과로 재해석하지 않으며, 실제 MySQL 집계는 한 번도 검증하지 않았다. 프런트 테스트는 서버가 준 값을 다시 계산하지 않고 표시한다는 것만 확인한다.

### 5.2 main 기능과의 결합

| 항목 | 확인한 테스트 |
|---|---|
| 근로자 MY의 실제 급여 계좌 카드 | salary-app 8개, login-app "급여 계좌는 역할 키·체험 저장소가 아니라 서버 회원 세션의 계좌만 표시" |
| 고용주는 근로자 계좌·APP-04 API를 호출하지 않음 | salary-app 고용주 2개, history-app "고용주는 지원 건수·지원 내역 API를 요청하지 않음"(정상 조회 상태로 보강), login-app 재마운트 테스트 |
| 근로자는 고용주 mine API를 호출하지 않음 | app "근로자로 재접속 → /mine 요청 없음…", salary-app 역할 변경 테스트의 근로자 단계 `/mine` 0건(이번 추가) |
| 로그인·세션 복원·서버 역할·/me 호출 수 | login-app 14개(재마운트 `/me` = 4 + (APP-04 + 계좌 + mine) × 2, 가입 후 로그인 앞 6개 인증 순서 고정, 준비 응답 소진) |
| 근로자 공고·지원 내역, 보험 인증·안내 | job-screens 51, job-list-app 10, history-app 10, insurance-guide-app 18, insurance-auth-app 22. 이번 실행에서 기대값을 바꾸지 않았다. |
| 외부 계좌 등록 진입 | salary-app "외부 화면에서 계좌 등록 진입(initiallyEditing)" 2개 |

## 6. 결함

새 운영 코드 결함은 없다.

## 7. 관찰 사항 (결함 아님)

- **M-1. 실패 상태에서 통과하던 고용주 테스트 3개.** 4절에서 보완했다. 통합 기록의 "준비 응답 소진" 단언은 `fx.pending()`, 즉 `on` 대기열만 본다. 모의하지 않은 요청(599, `fx.unexpected`)은 대부분의 App 테스트에서 단언하지 않는다. 예외는 `insurance-auth-app` 289행의 `/api/farm/` 한정 단언이다. 그래서 이런 상태는 다른 파일에도 남아 있을 수 있다.
- **M-2. 실패 상태로 남겨 둔 로그인 테스트.** `farm-login-app` "근로자 탭에서 고용주 계정 로그인…"도 `/mine`을 모의하지 않는다. 단언은 `.farm-profile` 안의 역할·이름뿐이다. 실패 안내(`.farm-employer-query`)는 프로필 밖에 그려져 단언과 섞이지 않는다. 그래서 이번에는 바꾸지 않았다. 고용주 화면이 정상 조회 상태인지는 이 테스트가 확인하지 않는다.
- **M-3. 대응 기록이 짧아진 주석.** 충돌 해결 과정에서 재마운트 테스트 주석의 이전/이후 기대값 서술(APP-04·farm-employer-jobs 갱신 이력)이 짧은 "통합" 설명으로 바뀌었다. 단언은 양쪽 내용을 모두 담고 있다. 이전 기대값 기록은 `../VERIFICATION_REPORT.md`와 main 쪽 검증 기록에 남아 있다.
- **M-4. 통합 기록의 정적 검사.** MAIN_INTEGRATION.md의 정적 검사(tsc, ESLint, `node --check`, `git diff --check`)는 이번에 다시 실행하지 않았다.
- **이전 관찰 O-1~O-4와 R-1~R-3.** 이번 실행으로 바뀐 근거가 없다.

## 8. 보존 확인

| 항목 | 실행 전 | 실행 후 |
|---|---|---|
| HEAD | 766f62c | 766f62c |
| MERGE_HEAD | bfcd13e | bfcd13e |
| 미해결 index 항목 | 0 | 0 |
| `git ls-files -s` SHA-256 | b31311c5…e783c41d | 같음 |
| `git diff --cached --name-status` SHA-256 (140개) | d5c8a457…92d76967 | 같음 |
| 운영 코드 SHA-256 (`user-web/src`, `farm-api/src/main`, `insurance-api/src/main`, `admin-web/src` 686개 파일) | 기록 | 모두 같음 |
| `user-web/tests/*.mjs` | 기록 | 4절의 두 파일만 다르고 나머지는 같음 |

참고: 사전 확인 중 index 지문을 얻으려고 `git write-tree`를 한 번 실행했다. 이 명령은 index·참조·작업 트리를 바꾸지 않지만, 객체 저장소에 트리 객체(`fe6d68de…`)를 하나 쓴다. 이후 지문 비교는 객체를 쓰지 않는 `git ls-files -s`로 했다.

git add·merge --continue·merge --abort·커밋·푸시·fetch·pull·reset·stash·브랜치 전환은 하지 않았다. 공고 등록 worktree와 원래 `Desktop\wonday` 작업 파일에는 접근하지 않았다. 이 worktree의 gitdir가 `Desktop\wonday\.git\worktrees\wonday5`에 있어 git 명령이 그곳의 메타데이터를 읽는 것은 제외한다.

## 9. 실행하지 않은 범위

- 통합·전체·E2E 테스트, `npm test` 전체, 백엔드(Java) 테스트, 빌드, 린트, 타입 검사
- 실제 서버·DB·시연 데이터·이관 도구·카카오 지도, `.env`·키·토큰
- 실제 브라우저 화면과 수동 시연(완료로 기록하지 않음)
- GitHub CI(이 결과는 로컬 단위 테스트 결과다)

## 10. 이 폴더의 파일

| 파일 | 내용 |
|---|---|
| `MAIN_INTEGRATION_RECHECK_REPORT.md` | 이 보고서 |
| `node-commands.txt` | 실행 명령·시각·종료 코드 |
| `node-run1-output.txt`, `node-run2-output.txt`, `node-run3-output.txt` | 10개 파일 전체 로그(run3가 최종) |
| `mutation-check-output.txt`, `mutation-check2-output.txt` | 무효 변형 확인 로그. 검증자 단언 형식 때문에 메모리 부족으로 끝났다. |
| `mutation-check3-output.txt` | 유효한 변형 확인 로그(의도한 실패 3건) |
