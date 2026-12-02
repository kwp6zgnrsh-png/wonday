# 검증 보고서: WORK-01 날짜별 지원자 목록·필터·상세·연락처 프런트 연결

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\Desktop\wonday`, 브랜치 `codex/farm-applicants`, HEAD `c77124f` + 미커밋·미스테이징 WORK-01 프런트 변경
근거 문서: `user-web/docs/farm-applicants-api.md`

## 1. 결론

- 지정한 11개 파일(신규 3, 직접 영향 기존 8)을 실행했다. 190개 실행, 190개 통과, 실패 0, skip 0, todo 0, 종료 코드 0이다.
- 운영 코드 결함은 찾지 못했다. 그래서 `FIX_REQUEST.md`는 만들지 않았다. 결함이 아닌 관찰 사항은 7절에 있다.
- 기존 테스트 1개의 기대값을 새 날짜별 조회 동작에 맞게 갱신했다(4.2). 테스트 도구 1곳을 보완했다(4.1).
- 이 결과는 모의 HTTP·jsdom 단위 테스트다. 실제 DB·서버, Spring Security 체인, 실제 브라우저의 포커스·탭 전환·bfcache, 운영 환경, GitHub CI는 검증하지 않았다.
- 이전 검증(고용주 조회·공고 등록·급여 계좌 등)의 결과와 합산하지 않는다.

## 2. 사전 확인 (예상과 일치)

| 항목 | 예상 | 실제 |
|---|---|---|
| 폴더 | `C:\Users\HCB\Desktop\wonday` | 같음(gitdir `.git`) |
| 브랜치 | codex/farm-applicants | 같음 |
| HEAD | c77124f | `c77124f Merge pull request #73 …` |
| 병합 대기 | 아님 | MERGE_HEAD 없음, 미해결 index 0 |
| 스테이징 | 0 | 0 |
| WORK-01 변경 | 미커밋 | 수정 6개, 신규 4개(아래) |
| 이전 미추적 기록 | 보존 | 그대로(삭제·스테이징 안 함) |

- 수정 6개: README, `App.tsx`, `Farm.css`, `FarmApplicationHistory.tsx`, `FarmEmployerPostingDetail.tsx`, `FarmWorkManagement.tsx`
- 신규 4개: `farm-applicants-api.md`, `FarmApplicants.tsx`, `farmApplicantApi.ts`, `useFarmApplicants.ts`

`git status`를 실행하면 기존 미추적 기록 폴더(`farm-api/docs/verification/2026-11-25-job-06-schedule-update/test-results-html/…`)에서 "Filename too long" 경고가 난다. 기존 기록의 경로 길이 문제이고 Git 상태와는 무관하다.

`user-web`에는 `.env*` 파일이 없다(이름만 확인). `src`에서 `import.meta.env`를 쓰는 곳도 없다.

## 3. 실행

명령과 시각은 `node-run1-command.txt`, 전체 로그는 `node-run1-output.txt`에 있다. 종료 코드는 0이다.

| 파일 | 구분 | 실행 | 통과 | 실패 | skip | todo |
|---|---|---:|---:|---:|---:|---:|
| `farm-applicants-api.test.mjs` | 신규 | 24 | 24 | 0 | 0 | 0 |
| `farm-applicants-screen.test.mjs` | 신규 | 36 | 36 | 0 | 0 | 0 |
| `farm-applicants-app.test.mjs` | 신규 | 6 | 6 | 0 | 0 | 0 |
| `farm-employer-app.test.mjs` | 기존, 1개 갱신 | 18 | 18 | 0 | 0 | 0 |
| `farm-app-history-app.test.mjs` | 기존 | 10 | 10 | 0 | 0 | 0 |
| `farm-app-history-screens.test.mjs` | 기존(ConditionPanel export 변경) | 24 | 24 | 0 | 0 | 0 |
| `farm-login-app.test.mjs` | 기존 | 14 | 14 | 0 | 0 | 0 |
| `farm-job-list-app.test.mjs` | 기존 | 10 | 10 | 0 | 0 | 0 |
| `farm-salary-app.test.mjs` | 기존 | 8 | 8 | 0 | 0 | 0 |
| `farm-insurance-guide-app.test.mjs` | 기존 | 18 | 18 | 0 | 0 | 0 |
| `insurance-auth-app.test.mjs` | 기존 | 22 | 22 | 0 | 0 | 0 |
| 이번 실행 합계 | | 190 | 190 | 0 | 0 | 0 |

**파일별로 센 방법:**

- 출력의 최상위 블록 이름을 각 파일의 describe·test 이름에 맞춰 셌다.
- `describe("상세")`는 api 파일과 employer-app 파일에 같은 이름으로 있어, 소스의 블록 개수(api 4, employer-app 3)로 나눴다.
- `insurance-auth-app`의 4개는 템플릿 이름 테스트라서 소스에서 확인해 해당 파일로 셌다.

**기존 파일을 고른 기준:**

- 고용주 화면(employer-app)
- 근로자 지원 내역(ConditionPanel export가 바뀐 history-screens와 history-app)
- App을 렌더링하는 로그인·근로자 공고·급여 계좌·보험 안내·보험 인증 화면

App 변경은 고용주 상세 key와 알림 안내 문구뿐이어서, 보험 청구·가입 등 다른 보험 App 테스트와 전체 테스트는 실행하지 않았다. 백엔드 테스트도 실행하지 않았다.

**기준선(`node-baseline-*`):**

- 검증자 테스트를 추가하기 전에 기존 8개를 실행했다. 124개 중 123개 통과, 실패 1, 종료 코드 1이었다.
- 실패한 것은 `farm-employer-app`의 "지원 현황 메뉴는 준비 중"이다. 새 동작 때문에 생긴 예상된 실패다(4.2).
- 기준선 124개 = 갱신 뒤 기존 8개의 합(18+10+24+14+10+8+18+22)으로 개수 변화가 없다.

## 4. 검증자 변경·추가 파일 (운영 코드는 변경하지 않음)

### 4.1 테스트 도구: `user-web/tests/farm-login-support.mjs`의 `viteServer()`

- **이전:** `createServer` 기본값. `user-web/.env*`와 셸의 `VITE_*`를 자동으로 읽는다.
- **이후:** `envDir: false`로 env 파일을 읽지 않는다. 테스트 프로세스의 `VITE_*` 값을 지우고, 테스트가 넘긴 가상 값만 쓴다.
- 요청한 테스트 격리 조건에 따른 보완이며, 기준선 실행 전에 했다. 이 폴더에는 env 파일과 env 사용 코드가 없어 다른 테스트 동작은 바뀌지 않는다.

### 4.2 기존 테스트 갱신: `farm-employer-app.test.mjs`

대상은 "내 공고: … 지원 현황 메뉴는 준비 중(0건 표시 안 함)"이고, 이름을 "… 지원 현황은 날짜 선택 진입(0건·모의 명단 표시 안 함)"으로 바꿨다.

- **이전 기대:** 지원 현황 버튼 비활성(`disabled=true`), 문구 "준비 중".
- **바꾼 기대:**
  - 버튼이 활성이고 문구는 "날짜 선택"이다.
  - 누르면 공고 선택 목록(`[가상] 사과 수확`)만 보인다.
  - 여러 날짜를 합친 모의 명단(`.farm-schedule-farm-day`), 모의 상태 필터(`.farm-management-status`), 공고·날짜 선택 전의 지원자 조회 요청이 없다.
  - 이후 등록 공고 메뉴로 돌아가 다른 농장 카드 검사를 이어 간다.
- **유지한 보호 단언:** 지도·농장 선택 목록, 서버 인원·모집 상태 카드, "0건" 표시 없음, 쓰기 요청 없음.

### 4.3 신규 파일

| 파일 | 내용 |
|---|---|
| `tests/farm-applicants-support.mjs` | 가상 목록·상세·조건·연락처 응답, URL 도우미 |
| `tests/farm-applicants-api.test.mjs` | 목록·상세·연락처 API 24 |
| `tests/farm-applicants-screen.test.mjs` | 명단·필터·페이지·상세·연락처·포커스 이탈 36 |
| `tests/farm-applicants-app.test.mjs` | App 진입 경로·계정 변경 6 |
| 이 폴더 | VERIFICATION_REPORT, OBSERVATIONS, node-baseline-*, node-run1-* |

### 4.4 격리 방식

- **HTTP:** 모든 요청은 `installFetch` 모의 함수로 처리한다. 모의하지 않은 경로는 599로 응답하고 기록만 하며 네트워크로 나가지 않는다.
- **포커스·가시성:** `document.hasFocus`와 `document.visibilityState`를 테스트에서 명시적으로 정의하고, 매 테스트 뒤 삭제해 복구한다.
  - 운영 코드의 `active()` 검사는 그대로 실행된다.
  - blur·focus·visibilitychange·pagehide·pageshow는 jsdom 이벤트로 보낸다.
- **클립보드:** `navigator.clipboard.writeText`를 기록용으로 모의했다. 호출 0회인지 단언한다.
- **매 테스트 뒤 공통 단언(화면 테스트):** 쓰기 요청 0, CSRF 요청 0, React 경고·오류 0.

### 4.5 검증자 테스트 오류(운영 결함 아님, 수정 완료)

- 화면 테스트 1건: 기본 필터가 PENDING인데 SELECTED 항목을 모의했다. 운영 코드의 필터·상태 일치 검증이 정상적으로 거절한 것이다. 선정 필터로 조회하도록 테스트를 고쳤다.
- 파일별 집계 스크립트가 같은 describe 이름을 구분하지 못했다. 소스 기준으로 바로잡았다(3절).

## 5. 중점 검증 대응

**1. 목록·필터·페이지(api·screen)**

- 기본 PENDING·20명, 필터 4종, 최대 100명, 커서를 쿼리로 전달
- 잘못된 조건·ID는 요청 없이 400
- 필터·조회 인원 변경과 '처음부터 새로 조회'는 커서 없이 조회
- 다음 페이지는 그 페이지로 이동(합치지 않음, '이번 페이지 n명')
- INVALID_CURSOR 안내 → 처음부터 복구
- 이전 조건의 늦은 응답(중단 무시) 무시
- 서버 순서 유지, 시간대 미확인 과거 시각은 원문과 안내로 표시
- 조회 중·실패·실제 빈 명단 구분
- 정원·확정·남은 자리와 이번 페이지 인원 구분
- 응답 검증: 공고·일정 ID, 날짜, 모집 상태, 남은 자리 관계, limit 초과, hasMore·커서 관계, 같은 커서 반복, 중복 지원·근로자 ID, 필터와 다른 상태, 마스킹 형식, 연락처 상태, 미선정 연락처 권한, 시각 형식, 조건 확인, 근무 상태, 회차, 비교 상태

**2. 상세·조건 비교(api·screen)**

- 선택한 applicationId 경로만 조회
- 이름·마스킹 번호·회차·지원 번호·지원일시·조건 버전·최신 조건 확인 일시
- 지원 당시·최신·확정 약정 조건 패널 구분, 변경 항목 강조, 비교 불가·부분 기록 안내
- 과거·약정의 null을 최신 값으로 채우지 않음(약정 일급, 약정에 현재 정원 없음)
- 완료일자·변경 발생 시각, 미선정 사유
- 404 → 다시 조회
- 상세의 임의 전체 번호를 저장하거나 표시하지 않음
- 기존 근로자 조건 비교 화면 테스트(history-screens 24) 통과

**3. 세션·연락처 권한(api·screen·app)**

- 목록·상세·연락처 모두 /me → GET → /me 순서
- 요청 전후 다른 고용주·근로자·로그아웃이면 자료를 반환하지 않음
- GET·same-origin·no-store·redirect error·JSON Accept, CSRF·본문 없음
- 200 이외·비JSON·깨진 JSON 처리
- 목록·상세 추가 필드 미복사(키 목록 고정)
- canViewContact=false면 버튼·요청 없음
- 연락처 API에서 다시 권한 확인
- CONTACT_ACCESS_DENIED는 세션 오류가 아니며 상세 재조회 안내 → 상세 다시 조회
- 연락처 401은 로그인 확인으로 전환
- 연락처 ID·번호 형식(숫자 10~11자리) 검증, 미등록·형식 이상은 null 안내
- 전체 번호가 URL·localStorage·sessionStorage·콘솔·클립보드·tel 링크에 남지 않음

**4. 포커스 이탈·늦은 연락처 응답(screen, 요청한 순서 각각 재현)**

| 순서 | 확인 |
|---|---|
| 클릭 → 최초 /me 대기 → blur → 늦은 성공 | 연락처 GET 없음, 번호 없음, 버튼 복구 |
| 연락처 GET 대기 → blur → 늦은 성공 | 요청 중단, 번호 미표시 |
| 연락처 응답 → 마지막 /me 대기 → blur → 늦은 성공 | 번호 미표시 |
| 표시 후 blur / visibilitychange(hidden) / pagehide | 같은 이벤트 처리 안에서 DOM의 번호 제거, focus·pageshow 뒤 자동 재조회 없음 |
| 다시 보기 | 활성 창에서 명시적으로 클릭해야 다시 조회 |
| 연락처 대기 중 상세 변경·날짜 변경·회원 변경·언마운트 | 늦은 응답이 번호를 표시하지 않음, 경고 없음 |
| 이전 요청 무효화 → 새 요청 진행 중 이전 응답 도착 | 이전 응답 미표시, 이전 finally가 새 요청의 진행 상태를 끄지 않음, 새 응답만 표시 |
| 비활성 창·숨김 문서에서 클릭 | 요청 없이 안내 |
| 빠른 중복 클릭 | 연락처 요청 1회 |

**5. 화면 결합(app·employer-app)**

- 내 공고 지도·농장 선택·공고 카드 유지
- 지원 현황 → 공고 → 상세의 근무일 → 지원자, 날짜별 모집 현황으로 돌아가기
- 카드 → 상세 → 둘째 근무일의 일정 ID로만 조회
- 서버 모드에서 모의 명단·모의 상태 필터 없음
- 다른 공고로 이동하면 이전 지원자·상세 제거
- 세션 실패 후 다른 고용주로 확인되면 이전 지원자 제거
- 근로자에게는 지원자 API 요청 없음
- 알림 메뉴는 안내만
- 선정 등 쓰기 버튼·요청 없음

## 6. 결함

없음. 운영 코드 결함을 재현한 테스트가 없어 `FIX_REQUEST.md`를 만들지 않았다.

## 7. 관찰 사항

자세한 내용은 `OBSERVATIONS.md`에 있다.

## 8. 보존 확인

| 항목 | 실행 전 | 실행 후 |
|---|---|---|
| HEAD | c77124f | c77124f |
| 브랜치 | codex/farm-applicants | 같음 |
| MERGE_HEAD | 없음 | 없음 |
| 스테이징 | 0 | 0 |
| `git ls-files -s` SHA-256 | c9d22915…72a2 | 같음 |
| 운영 코드 SHA-256(`user-web/src`, `farm-api/src/main`과 README·설명 문서, 464개) | 기록 | 모두 같음 |
| `git status` | 기록 | 검증자 테스트 4개·이 폴더 추가와 `farm-employer-app.test.mjs` 수정 외 변화 없음 |

- `farm-login-support.mjs` 수정은 비교 기록을 만들기 전에 했다(4.1).
- 기존 미추적 기록·보고서는 삭제하거나 스테이징하지 않았다.
- 다른 worktree(공고 등록 등)에는 접근하지 않았다.
- fetch·pull·브랜치 전환·병합·reset·stash·스테이징·커밋·푸시는 하지 않았다.
- 임시 파일(`tests/zz-*`)은 0개다.

## 9. 실행하지 않은 범위

- 전체 `npm test`, 백엔드 테스트, 통합·Testcontainers·E2E, 빌드·린트·타입 검사
- 실제 서버·DB·시연 데이터·이관 도구·카카오 API·키·`.env`
- 실제 브라우저의 포커스·탭 전환·bfcache, 설명 문서의 직접 확인 1~13단계(완료로 기록하지 않음)
- GitHub CI(이 결과는 로컬 실행 결과다)
