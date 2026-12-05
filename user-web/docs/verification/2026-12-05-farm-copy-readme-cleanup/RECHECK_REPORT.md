# 오래된 농업 안내 문구·README 정리 재검증 (2026-12-05)

## 결론

| 단계 | 명령 | 결과 | 종료 코드 |
|---|---|---|---|
| 1. 영향 테스트 | `node --test tests/farm-applicants-screen.test.mjs` | 54/54 통과 | 0 |
| 1. 영향 테스트 | `node --test tests/farm-applicants-app.test.mjs` | 6/6 통과 | 0 |
| 1. 영향 테스트 | `node --test tests/farm-job-screens.test.mjs` | **64/65, 실패 1** | **1** |
| 2. 전체 단위 테스트 | `npm.cmd test` | **6,503/6,504, 실패 1** (suites 542) | **1** |
| 3. 전체 lint | `npm.cmd run lint` | 문제 0건 | 0 |
| 4. 타입 검사·빌드 | `npm.cmd run build` | 통과 (기존 청크 크기 경고만) | 0 |

- 단계 1의 수는 단계 2에 포함돼 있다. 단계 2의 실패 1건은 단계 1의 실패와 같은 테스트다. 두 수를 더하지 않는다.
- **결함**은 2건이다.
  - **D-1**: 지원 접수 영수증 문구를 바꿨는데 `farm-job-screens.test.mjs`의 기대값을 갱신하지 않아 테스트가 실패한다. CI의 `npm run test`를 막는다.
  - **D-2**: README가 "검색어는 서버 검색에 적용한다"고 쓰지만, 현재 근로자 서버 검색 화면에는 검색어 입력이 없다. 문서가 실제 화면보다 더 많이 연결된 것처럼 설명한다.
- 그 밖의 README 설명·링크와 화면 문구 변경은 현재 구현과 맞는다.
- 화면 구조·이벤트·API·상태 전이는 바뀌지 않았다.
- 이 결과는 jsdom과 모의 fetch를 쓴 단위 테스트, 정적 lint, 타입 검사·빌드다. Playwright, 실제 브라우저, 서버, DB 검증은 하지 않았다.

## 작업 대상 (실행 전 확인)

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-region-editor-focus\wonday` |
| 브랜치 | `codex/farm-region-editor-focus` (원격 추적 브랜치와 같은 위치) |
| HEAD | `51a0b75c8ca1246ef03c6649e7177e92eb5dc90f` (merge: 최신 main 통합 및 지역 편집 복구 보완) |
| `origin/main` | `ffe9cc20be2358b80f7029e22a676bd31b5f8cf9` (HEAD를 포함함. PR #158 병합 완료와 일치) |
| 병합 진행 상태 | 없음 (`MERGE_HEAD` 없음) |
| 스테이징 | 0 |
| 미스테이징 | 4개 (`user-web/README.md`, `FarmPostingDetail.tsx`, `FarmApplicants.tsx`, `farm-applicants-screen.test.mjs`) |
| 추적 안 된 파일 | 없음 (이 기록 제외) |

- 변경량은 +8/−8이다. 각 파일에서 문구가 든 줄만 바뀌었다(README 5줄, 나머지 각 1줄).
- 최초 검증 당시 원본 diff는 로컬 `before/target.diff`에 저장했다. PR의 P3 지적을 보완하면서 당시 원본을 손실 없이 [JSON 증빙](before/target-diff.json)으로 보존했다. 저장소에서 검토할 원본 증빙은 이 JSON이며, 현재 코드에서 새로 생성한 diff가 아니다.

## 실행 환경

- Node v26.13.1, npm 11.20.0. CI의 Node 26.13.1과 같다.
- `user-web/node_modules`는 이 worktree 전용 일반 폴더다(`LinkType` 비어 있음).
  - 설치·갱신은 하지 않았다.
  - `package.json`·`package-lock.json` sha256은 실행 전후로 같다.
- 명령의 안전성은 직전 기록(`2026-12-05-farm-region-editor-focus/pr158-full-recheck`)에서 확인했다. 설정 파일 해시도 그때와 같다.
  - `npm test`는 `node --test tests/*.test.mjs`다. 포트를 열지 않는 Vite middleware와 OS 임시 폴더만 쓴다. DB, 서버, Playwright는 쓰지 않는다.
  - `lint`는 `eslint .`이다.
  - `build`는 `tsc -b`(noEmit)와 `vite build`다.
- 테스트 실행 프로세스에만 다음을 지정했다. 임시 캐시는 실행 뒤 삭제했다.
  - `FARM_TEST_VITE_CACHE_DIR=<이 폴더>/.vite-cache-tmp`
  - `FARM_TEST_VITE_CONFIG_LOADER=runner`
- 자격 증명·`.env` 값은 로그에 출력되지 않았다.

## 문구·README 정적 확인

### 화면 문구

| 파일·행 | 변경 | 확인 결과 |
|---|---|---|
| `FarmPostingDetail.tsx` 165행 (지원 접수 영수증) | "…지원 내역에서 확인해야 해요. 지원 내역 화면의 서버 연결은 준비 중이에요." → "…내 근무의 지원 상세에서 확인해 주세요." | "이 내용은 최초 접수 결과예요"라는 구분은 유지된다. "내 근무" 탭과 지원 상세(`FarmApplicationHistory.tsx` 173~208행)는 실제로 있다. 영수증의 다른 내용(접수 시각·회차, 선정 상태로 오해할 표시 금지)은 바뀌지 않았다 |
| `FarmApplicants.tsx` 110행, 선정 가능 분기 | "근로자 조건 재확인 요청 연결은 후속으로 제공해요" → "조건 재확인은 근로자가 내 지원 상세에서 직접 진행해요" | 조건 재확인 패널(`FarmConditionConfirmationPanel`)은 근로자 지원 상세에 연결돼 있다(App.tsx 1197·1406행의 `confirmationActions`). 역할 구분이 맞다. 고용주는 선정, 근로자는 조건 재확인이다 |
| `FarmApplicants.tsx` 110행, 조회 전용 분기 | "선정과 조건 재확인 요청은 아직 연결하지 않았어요" → "이 화면은 조회만 제공해요. 조건 재확인은 근로자가 내 지원 상세에서 직접 진행해요." | "조회만 제공" 문구를 유지한다. 조건 분기(`completionActions‖earlyEndActions‖workCancellationActions`, `selectionActions`)는 바뀌지 않아 쓰기 버튼이 추가되지 않았다 |

### README 설명과 링크

- 링크된 문서 12개가 모두 `user-web/docs/`에 있다. 각 문서의 제목도 설명과 맞는다.
  - farm-job-server-search-api, farm-job-list-api, farm-job-search-policy, farm-apply-api
  - farm-app-history-api, farm-application-withdrawal-api, farm-condition-confirmation-api
  - farm-employer-jobs-api, farm-job-create-api
  - farm-applicants-api, farm-posting-applicants-api, farm-selection-api

| README 설명 | 코드 확인 | 판정 |
|---|---|---|
| 지역·품목·작업군·날짜·시간은 서버 검색에 적용 | `FarmServerSearchControls`(App.tsx 1389행)에 지역·품목·작업군·근무일·시간 입력이 있다. `farmServerSearch.ts`가 이 값을 쿼리 파라미터로 보낸다 | 일치 |
| **검색어**는 서버 검색에 적용 | `farmServerSearch.ts` 12행은 `q`를 보낼 수 있다. 하지만 근로자 서버 모드에서 보이는 `FarmServerSearchControls`에는 검색어 입력이 없다(`q`·"검색어" 0건). `FarmDiscovery.tsx` 221행은 서버 모드에서 이 컨트롤만 표시한다. App은 `appliedServerSearch`를 이 컨트롤의 `onApply`로만 설정한다 | **불일치 (D-2)** |
| 선정 전 지원 취소, 최신 조건 재확인은 내 근무의 지원 상세에서 처리 | `FarmApplicationHistory.tsx` 195·208행에 두 패널이 있고, App.tsx 1197·1406행이 실제 action을 넘긴다 | 일치 |
| 같은 공고의 날짜별 지원을 사람별로 묶는 보기 | `FarmEmployerPostingDetail.tsx` 20행이 `FarmPostingApplicants`(`farmPostingApplicantsApi`)를 쓴다 | 일치 |
| 지원자 한 명씩 선정 | `FarmApplicants.tsx`의 `FarmApplicantSelection`(`farmSelectionApi`)과 App의 `selectionActions` | 일치 |
| 공고 등록 후 본인 공고 조회로 이동 가능 | `FarmJobCreate.tsx` 47·61행의 "내 공고에서 등록 결과 확인"·"내 공고 확인" 버튼 | 일치 |
| 고용주 조회 문서 링크 설명 변경 ("별도 worktree 실행·기존 시연 데이터 확인 순서" → "조회 흐름·실행·직접 확인 순서") | 링크 대상은 같고, 문구만 일반화했다 | 문제 없음 |

## 단계 1: 영향 테스트

| 파일 | 실행 | 통과 | 실패 | 취소 | 건너뜀 | 종료 코드 |
|---|---|---|---|---|---|---|
| farm-applicants-screen.test.mjs | 54 | 54 | 0 | 0 | 0 | 0 |
| farm-applicants-app.test.mjs | 6 | 6 | 0 | 0 | 0 | 0 |
| farm-job-screens.test.mjs | 65 | 64 | 1 | 0 | 0 | 1 |

- `farm-applicants-screen.test.mjs` 253~254행의 조회 전용 테스트는 계속 같은 것을 확인한다.
  - 쓰기 버튼(선정하기·선정 처리·미선정 처리·재확인 요청·지원 취소)이 없다(253행, 바뀌지 않음).
  - 안내 문장이 새 문구와 정확히 같다(254행).
  - 기존 기대값은 "아직 연결하지 않았어요"라는 일부 문장 일치였다. 새 기대값은 문장 전체(마침표 포함)를 맞춰 보므로 더 엄격하다. 검증 목적은 약해지지 않았다.
- 전화번호 숨김, 예상 밖 요청, 계정 보호 검사는 이번 diff에 없다(바뀌지 않음). 위 두 파일에서 모두 통과했다.

## 단계 2: 전체 단위 테스트 (`npm.cmd test`)

| 실행 | 통과 | 실패 | 취소 | 건너뜀 | todo | suites | 시간 | 종료 코드 |
|---|---|---|---|---|---|---|---|---|
| 6,504 | 6,503 | 1 | 0 | 0 | 0 | 542 | 약 126.9초 | 1 |

- 실패는 단계 1과 같은 테스트 1건뿐이다(D-1).
- 다른 테스트에 남은 옛 문구 기대값을 검색했다("서버 연결은 준비 중", "후속으로 제공", "아직 연결하지 않았어요", "지원 내역에서 확인"). 남은 것은 D-1의 1곳뿐이다. `src`에는 옛 문구가 남아 있지 않다.
- `farm-job-list-app.test.mjs` 155행의 "최초 접수 결과를 확인했어요"는 다른 문구(토스트)다. 이번 변경과 무관하며 통과했다.

## 단계 3·4: lint·build

- lint: `eslint .` 출력 문제 없음, 종료 코드 0
- build: `tsc -b` 오류 없음, `vite build` 성공, 종료 코드 0
  - 기존 청크 크기 경고(`index-*.js` 1,707 kB, gzip 538 kB)만 있다.

## 결함

### D-1. 영수증 안내 문구 변경 후 테스트 기대값 미갱신 (CI 차단)

- **위치**: `user-web/tests/farm-job-screens.test.mjs`
  - 테스트 시작: 381행 `FarmPostingDetail 지원 접수 (APP-02)`
  - 사례: `선택 후 지원 버튼을 눌렀을 때만 POST(오름차순·조건 버전), 201 → 지원 접수 완료·지원 번호·회차·접수 시각, 상세 재조회·완료 콜백`
  - 실패 단언: 398행
- **재현**: `user-web`에서 `node --test tests/farm-job-screens.test.mjs`(또는 `npm.cmd test`)를 실행한다.
- **기대값**(테스트): `/최초 접수 결과예요\. 이후 선정·취소 상태는 지원 내역에서 확인/`
- **실제 결과**(`FarmPostingDetail.tsx` 165행): "이 내용은 최초 접수 결과예요. 이후 선정·취소 상태는 내 근무의 지원 상세에서 확인해 주세요."
- **원인**: 요청서는 "기존 조회 전용 테스트의 안내 문장 기대값만 갱신"했다고 적었다. 하지만 영수증 문구를 바꾸면서, 이 문구를 검사하는 `farm-job-screens.test.mjs`는 갱신하지 않았다.
- **영향**: CI의 `npm run test`가 실패한다.
- **수정 방향**(직접 수정하지 않음)
  - 398행의 기대값을 새 문구로 바꾼다. 예: `/최초 접수 결과예요\. 이후 선정·취소 상태는 내 근무의 지원 상세에서 확인/`
  - 같은 테스트의 "현재 선정 상태로 오해할 표시 없음" 단언(399행)은 유지한다.

### D-2. README의 서버 검색어 설명이 현재 화면과 불일치 (문서 결함)

- **위치**: `user-web/README.md` 190행
  - "지역·품목·작업군·날짜·시간·검색어는 서버 검색에 적용한다."
- **근거**
  - API 모델(`farmServerSearch.ts` 12·26~28행)은 `q`를 지원한다.
  - 하지만 근로자 서버 모드에서 쓰는 `FarmServerSearchControls.tsx`에는 검색어 입력이 없다.
  - App(384~387행)도 서버 검색 값을 이 컨트롤의 적용 결과나 지역 지도 선택으로만 만든다.
  - 직전 main 통합 때 main이 검색어 입력을 서버 검색 패널에서 없앴다. 그래서 테스트도 `show({ q })`로 값을 직접 넣는다.
  - 비서버 모드의 `FarmSearchControls`에는 "검색어" 입력이 있다. 하지만 이것은 로컬 필터이고, 근로자 서버 검색에는 쓰이지 않는다.
- **영향**: 요청서의 "실제 미구현 기능까지 연결 완료로 잘못 표현하지 않았는가"에 해당한다. 사용자가 화면에서 검색어로 서버 검색을 할 수 없는데, README는 할 수 있다고 안내한다.
- **수정 방향**(직접 수정하지 않음) 두 가지 중 하나다.
  - "검색어"를 빼고 "지역·품목·작업군·날짜·시간"만 적는다.
  - "API는 검색어(q)를 지원하지만 현재 화면에는 검색어 입력이 없다"고 구분해 적는다.

## 환경 문제·관찰 사항

- **환경 문제:** 없음.
- **관찰**
  - **O-1. 직접 Vite를 만드는 테스트의 캐시**
    - 일부 테스트 파일(`createServer` 직접 호출)이 이 worktree의 `user-web/node_modules/.vite`(17:28)와 `.vite-temp`(17:29)를 갱신했다.
    - 이 worktree 전용 폴더다. 다른 worktree(`farm-public-list-focus`)의 `node_modules/.vite` 수정 시각은 2026-12-04 10:18 그대로다(시각만 읽어 확인).
  - **O-2. 조회 전용 분기 문구가 App에서 실제로 보이는지는 확인하지 않았다.** `FarmApplicants`의 조회 전용 분기는 action이 하나도 없을 때만 나온다. 현재 App은 선정 등 action을 넘기므로 이 분기는 주로 단위 테스트에서 보일 것으로 보인다.
  - **O-3.** 브랜치 HEAD `51a0b75`는 `origin/main`(`ffe9cc2`)에 포함돼 있다. 이 worktree는 main보다 뒤에 있다. 이번 문구 정리를 커밋할 때 최신 main 기준 여부는 작성자가 판단해야 한다.

## 실행하지 않은 범위

- CI의 `npm run test:browser`, `npm run test:banking-production` (Playwright·실제 브라우저·운영 빌드)
- admin-web, won-banking-web, 백엔드 CI 작업
- 실제 App 화면에서의 문구 확인, 실제 서버·DB·통합 테스트
- D-1·D-2 수정 뒤의 재실행

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256(`e1d4d036…`)·스테이징 수 0 | 같음 |
| 미스테이징 목록 4줄·미스테이징 diff sha256 | 같음 |
| `git status --porcelain -uall` (이 폴더 제외) | 같음 |
| 추적 파일과 추적 안 된 비무시 파일 4,429개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일) |
| 대상 파일 sha256 (수정 4개, 영향 테스트 2개, `package.json`, `package-lock.json`) | 같음 |
| `git diff --check` | 종료 코드 0 |
| 병합 상태 | 실행 전후 모두 진행 중인 병합 없음 |

### 생성·갱신된 무시 파일 (스테이징하지 않음)

| 경로 | 실행 전 → 후 수정 시각 | 원인 |
|---|---|---|
| `user-web/dist/` | 17:07 → 17:29 | `vite build` |
| `user-web/node_modules/.tmp/` | 16:56 → 16:56 (폴더 시각, 내부 tsbuildinfo 갱신 가능) | `tsc -b` |
| `user-web/node_modules/.vite/` | 17:05 → 17:28 | 전체 테스트 일부 파일 (O-1) |
| `user-web/node_modules/.vite-temp/` | 17:07 → 17:29 | 전체 테스트 일부 파일 (O-1) |
| 이 기록의 `logs/` | 새로 생성 | `.gitignore`의 `logs` 규칙 |

- 브랜치 전환·main 통합·reset·clean·stash·스테이징·커밋·푸시는 하지 않았다.
- 다른 worktree는 수정하지 않았다.
- 제품 코드·테스트·기존 검증 기록은 수정하지 않았다.

## 생성한 파일 (이 폴더 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`
  - `git.txt`, `status.txt`, `hashes.txt`, `shared-cache.txt`
  - `target-hashes.txt`, `unstaged-name-status.txt`, `unstaged-diff.sha256`
  - [target-diff.json](before/target-diff.json): P3 보완 시 추가한 최초 검증 원본 증빙. 원본의 빈 문맥 줄 공백·줄바꿈·마지막 줄을 그대로 보존했다. 로컬 원본 `target.diff` 대신 이 JSON을 저장소 증빙으로 제공한다.
  - `versions.txt`, `generated-mtimes.txt`
- `after/`
  - `git.txt`, `status.txt`, `changed-files.txt`(빈 파일), `shared-cache.txt`
  - `target-hashes.txt`, `unstaged-name-status.txt`, `unstaged-diff.sha256`, `generated-mtimes.txt`
- `logs/` (Git 무시 대상)
  - `step1-affected/`: 3개 파일의 `.cmd`, `.log`
  - `step2-full/`: `npm-test.cmd`, `npm-test.log`
  - `step3-lint/`: `lint.cmd`, `lint.log`
  - `step4-build/`: `build.cmd`, `build.log`

## P3 원본 diff 증빙 보완 (2026-12-05)

- [원본 JSON](before/target-diff.json)의 `diffLines`를 빈 문자열로 결합하고 UTF-8로 인코딩하면 최초 원본 바이트가 복원된다. 원본의 공백과 줄바꿈을 제거하거나 정규화하지 않는다.
- 복원한 바이트의 SHA-256은 `9dbd4cda39b2eb266aaa498c175d2372ea44c13bbdc6127b894c241357f474a3`이며, 당시 [해시 기록](before/unstaged-diff.sha256)과 같다.
- JSON 왕복 복원 결과와 로컬 원본의 바이트·해시 일치, 보고서의 증빙 경로를 정적으로 확인했다. 위 최초 검증 결과와 이후 재검증 결과는 변경하지 않았다.
- 이번 보완에서는 제품 코드 변경·테스트 실행·실제 DB 접근·스테이징·커밋·푸시를 하지 않았다.
