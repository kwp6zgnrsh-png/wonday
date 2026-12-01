# 검증 보고서: 공고 등록 API·카카오 지도 위치 선택 연결

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-job-create\wonday`, 브랜치 `codex/farm-job-create`, HEAD `c77124f` + 미커밋·미스테이징 구현
근거 문서: `user-web/docs/farm-job-create-api.md`

## 1. 결론

- **프런트(17개 파일):** 296개 실행, 293개 통과, 실패 0, skip 0, todo 3, 종료 코드 0.
  - todo 3은 운영 결함 재현 테스트다(F01 2개, F02 1개).
  - 설계 실수로 실패한 검증자 테스트는 모두 고쳤다.
- **백엔드(19개 클래스):** 108개 실행, 106개 통과, 실패 2, 종료 코드 1.
  - 실패 2건은 이번 변경과 무관한 이 PC의 줄바꿈 환경 문제다(7.1 E-1). 신규 클래스 3개 13개는 모두 통과했다.
- **운영 결함 2건**을 `FIX_REQUEST.md`에 기록했다.
  - F01(중간): 201 성공 뒤 세션 확인이 실패하면 결과 확인 필요 표시가 사라지고 중복 등록이 가능해진다.
  - F02(낮음): 주소 검색 중 주소를 바꾸면 '검색 중' 표시가 남는다.
- 모의 HTTP·jsdom·직접 만든 모의 카카오 SDK와 Spring 컨텍스트 없는 단위 테스트다.
  - 다음은 검증하지 않았다: 실제 카카오 지도·SDK·주소 검색, 실제 DB 저장, Spring Security 체인의 401/403·경로 매칭, 실제 브라우저, 운영 배포, GitHub CI.
- 이 결과는 이전 고용주 조회 검증(Java 86, Node 184+todo 1, F01 재검증 66, main 통합 재검증 210)과 합산하지 않는다.

## 2. 사전 확인

| 항목 | 예상 | 실제 |
|---|---|---|
| 폴더 | farm-job-create worktree | `/c/Users/HCB/.codex/worktrees/farm-job-create/wonday` (gitdir `Desktop/wonday/.git/worktrees/wonday`) |
| 브랜치 | codex/farm-job-create | 같음 |
| HEAD | c77124f | `c77124f Merge pull request #73 …` |
| 병합 대기 | 아님 | MERGE_HEAD 없음, 미해결 index 0, 스테이징 0 |
| 변경 | 미커밋·미스테이징 | 수정 6개(아래), 신규 9개 |

수정된 추적 파일 6개:

- `.github/workflows/ci-cd.yml`
- `farm-api/.../auth/SecurityConfig.java`
- `farm-api/.../reference/AgriculturalCodeCatalog.java`
- `user-web/README.md`
- `user-web/src/App.tsx`
- `user-web/src/Farm.css`

신규 파일 9개:

- `JobPostingOptionsApi.java`
- `user-web/.env.example`
- `user-web/docs/farm-job-create-api.md`
- `FarmJobCreate.tsx`, `FarmWorkplacePicker.tsx`
- `farmJobCreateApi.ts`, `farmJobCreateModel.ts`, `farmKakaoMap.ts`
- `useFarmJobCreation.ts`

예상과 다른 점(Git 상태는 바꾸지 않았다):

- 요청 설명에 없던 `.github/workflows/ci-cd.yml` 수정이 있다. 프런트 빌드 단계에 `VITE_KAKAO_MAP_JAVASCRIPT_KEY: ${{ vars.VITE_KAKAO_MAP_JAVASCRIPT_KEY }}` 3줄을 추가했다. 설명 문서에는 적혀 있다.
- git 디렉터리에 이전 병합의 `AUTO_MERGE` 파일이 남아 있다. MERGE_HEAD가 없으므로 병합 대기 상태는 아니다.
- `user-web/.env.local`이 존재한다. **내용은 열지 않았다.** `.env.example`도 읽지 않았다.

## 3. 실행

### 3.1 프런트

명령은 `node-run1-command.txt`, 전체 로그는 `node-run1-output.txt`에 있다. 시작 16:35:49, 종료 코드 0. 파일별 개수는 출력의 최상위 블록 이름을 각 파일의 describe·test 이름에 맞춰 셌다. 반복문·템플릿 이름을 쓴 테스트는 소스에서 확인해 해당 파일로 셌다.

| 파일 | 구분 | 실행 | 통과 | 실패 | skip | todo |
|---|---|---:|---:|---:|---:|---:|
| `farm-job-create-model.test.mjs` | 신규 | 20 | 20 | 0 | 0 | 0 |
| `farm-job-create-api.test.mjs` | 신규 | 27 | 27 | 0 | 0 | 0 |
| `farm-job-create-hook.test.mjs` | 신규 | 17 | 17 | 0 | 0 | 0 |
| `farm-kakao-map.test.mjs` | 신규 | 31 | 30 | 0 | 0 | 1 (F02) |
| `farm-job-create-app.test.mjs` | 신규 | 19 | 17 | 0 | 0 | 2 (F01) |
| `farm-employer-app.test.mjs` | 기존, 1개 갱신 | 18 | 18 | 0 | 0 | 0 |
| `farm-login-app.test.mjs` | 기존 | 14 | 14 | 0 | 0 | 0 |
| `farm-job-list-app.test.mjs` | 기존 | 10 | 10 | 0 | 0 | 0 |
| `farm-app-history-app.test.mjs` | 기존 | 10 | 10 | 0 | 0 | 0 |
| `farm-salary-app.test.mjs` | 기존 | 8 | 8 | 0 | 0 | 0 |
| `farm-insurance-guide-app.test.mjs` | 기존 | 18 | 18 | 0 | 0 | 0 |
| `insurance-auth-app.test.mjs` | 기존 | 22 | 22 | 0 | 0 | 0 |
| `insurance-claim-app.test.mjs` | 기존 | 15 | 15 | 0 | 0 | 0 |
| `insurance-enrollment-app.test.mjs` | 기존 | 16 | 16 | 0 | 0 | 0 |
| `insurance-platform-app.test.mjs` | 기존 | 21 | 21 | 0 | 0 | 0 |
| `insurance-product-app.test.mjs` | 기존 | 9 | 9 | 0 | 0 | 0 |
| `insurance-salary-reward-app.test.mjs` | 기존 | 21 | 21 | 0 | 0 | 0 |
| 이번 실행 합계 | | 296 | 293 | 0 | 0 | 3 |

**기존 파일을 고른 기준:** `App.tsx`가 바뀌었으므로, App을 렌더링하는 기존 테스트 12개를 직접 영향 범위로 보고 모두 실행했다(`grep -l App.tsx tests/*.test.mjs`). App을 렌더링하지 않는 기존 테스트는 실행하지 않았다. 예를 들어 `farm-search`는 `farmSearch.ts`가 바뀌지 않았다.

**기준선(`node-baseline-*`):** 검증자 테스트를 추가하기 전에 같은 기존 12개를 실행했다. 182개 중 181개 통과, 실패 1, 종료 코드 1이었다. 실패는 `farm-employer-app`의 기존 "공고 등록 제출 → … 아직 저장되지 않았어요" 테스트 하나이고, 새 등록 계약 때문에 생긴 예상된 실패다(4.2). 실행 당시 콘솔에 찍힌 `exit=0`은 검증자 명령의 출력 실수다.

### 3.2 백엔드

명령은 `java-run1-command.txt`, 로그는 `java-run1-output.txt`, XML 요약은 `java-unitTest-xml-summary.txt`에 있다. `./gradlew unitTest --offline --rerun --tests …`로 19개 클래스만 실행했다. 종료 코드 1, 시작 16:22:18. 전체 unitTest·integrationTest는 실행하지 않았다.

| 클래스 | 구분 | 실행 | 통과 | 실패 |
|---|---|---:|---:|---:|
| `job.api.JobPostingOptionsApiTest` | 신규 | 6 | 6 | 0 |
| `reference.AgriculturalCodeCatalogOptionsTest` | 신규 | 5 | 5 | 0 |
| `auth.JobPostingOptionsSecurityDeclarationTest` | 신규 [소스 검사] | 2 | 2 | 0 |
| `reference.AgriculturalCodeCatalogTest` | 기존(카탈로그 변경) | 16 | 16 | 0 |
| `demo.FarmJobListDemoPageTest` | 기존(SecurityConfig 소스 검사) | 3 | 3 | 0 |
| `demo.SalaryAccountDemoPageTest` | 〃 | 3 | 3 | 0 |
| `demo.applicant.WorkApplicantsDemoPageTest` | 〃 | 3 | 2 | **1 (E-1)** |
| `demo.application.DemoJobApplicationApiTest` | 〃 | 13 | 13 | 0 |
| `demo.application.MyApplicationsDemoPageTest` | 〃 | 4 | 3 | **1 (E-1)** |
| `demo.cancelall.WorkCancelAllDemoPageTest` | 〃 | 3 | 3 | 0 |
| `demo.cancellation.WorkCancellationDemoPageTest` | 〃 | 3 | 3 | 0 |
| `demo.changereason.WorkChangeReasonDemoPageTest` | 〃 | 3 | 3 | 0 |
| `demo.completion.DemoWorkCompletionApiTest` | 〃 | 17 | 17 | 0 |
| `demo.earlyend.WorkEarlyEndDemoPageTest` | 〃 | 3 | 3 | 0 |
| `demo.insurance.InsuranceSalaryAccountDemoPageTest` | 〃 | 3 | 3 | 0 |
| `demo.insurance.WorkerVerificationDemoPageTest` | 〃 | 9 | 9 | 0 |
| `demo.recruitmentclose.RecruitmentCloseDemoPageTest` | 〃 | 3 | 3 | 0 |
| `demo.selection.WorkSelectionDemoPageTest` | 〃 | 4 | 4 | 0 |
| `insurance.status.InsuranceStatusConfigTest` | 〃 | 5 | 5 | 0 |
| 이번 실행 합계 | | 108 | 106 | 2 |

skip은 0이다. 중첩 클래스는 바깥 클래스에 합쳤다.

**고른 기준:**

- `SecurityConfig.java`를 소스로 읽는 단위 테스트 15개 전부(`grep -rl SecurityConfig.java src/test`)
- 바뀐 카탈로그의 기존 테스트 1개
- 신규 3개

다음은 실행하지 않았다.

- POST 등록 서비스·DTO는 바뀌지 않았으므로 `JobPostingApiTest` 등 등록 단위 테스트
- MySQL을 쓰는 `JobPostingHttpTests` 등 통합 테스트

## 4. 검증자 변경·추가 파일 (운영 코드는 변경하지 않음)

### 4.1 테스트 도구 변경: `user-web/tests/farm-login-support.mjs`의 `viteServer()`

- **이전:** `createServer` 기본값. Vite가 `user-web/.env`·`.env.local`을 자동으로 읽는다.
- **이후:** `envDir: false`로 env 파일을 읽지 않는다. 테스트 프로세스의 `VITE_*` 값도 지운 뒤, 테스트가 넘긴 가짜 값(`env` 인자)만 쓴다.
- **이유:** 이번 기능에서 `farmKakaoMap.ts`가 `import.meta.env.VITE_KAKAO_MAP_JAVASCRIPT_KEY`를 쓰기 시작했다. 그런데 `.env.local`이 존재한다. 그대로 두면 App을 렌더링하는 모든 테스트가 실제 키를 테스트 모듈에 불러오게 된다.
- **영향 범위:** `src`에서 `import.meta.env`를 쓰는 곳은 `farmKakaoMap.ts`뿐이다(`grep` 확인). 다른 테스트 동작은 바뀌지 않는다.
- 이 변경은 기준선 실행 전에 했다. 운영 결함이 아니라 테스트 도구 보완이다.

### 4.2 기존 테스트 갱신: `farm-employer-app.test.mjs`

대상은 "공고 등록 제출 → 저장 성공으로 표시하지 않음…"이고, 이름을 "공고 등록: 잘못된 입력·선택지 조회 실패는 …"로 바꿨다.

- **이전 기대:** 어떤 제출이든 "아직 저장되지 않았어요" 안내, POST 없음.
- **바꾼 기대:**
  1. 선택지 조회 실패(모의 없음, 599)면 양식이 잠기고 제출해도 쓰기 요청이 없다.
  2. 선택지가 정상이면 빈 양식 제출은 앱 검증 안내("공고 제목은 200자 이내로, 작업 내용은 필수…")를 보이고 쓰기 요청이 없다.
- **유지한 보호 단언:**
  - 쓰기 요청 0
  - localStorage 변경 없음(브라우저 공고 저장 없음)
  - "공고를 등록했어요"·"등록 완료" 같은 가짜 성공 표시 없음
- 정상 등록은 신규 `farm-job-create-app.test.mjs`에서 확인한다.

### 4.3 신규 파일

| 파일 | 내용 |
|---|---|
| `user-web/tests/farm-job-create-support.mjs` | 가상 선택지·폼·초안·201 응답, 직접 만든 모의 카카오 SDK(LatLng·Map·Marker·event·Geocoder·load), 가짜 키 |
| `user-web/tests/farm-job-create-model.test.mjs` | 등록 입력 변환 20 |
| `user-web/tests/farm-job-create-api.test.mjs` | 선택지 조회·등록 API 27 |
| `user-web/tests/farm-job-create-hook.test.mjs` | 등록 훅 17 |
| `user-web/tests/farm-kakao-map.test.mjs` | SDK 로더·위치 선택 31(todo 1) |
| `user-web/tests/farm-job-create-app.test.mjs` | App 등록 흐름 19(todo 2) |
| `farm-api/src/test/.../job/api/JobPostingOptionsApiTest.java` | 6 |
| `farm-api/src/test/.../reference/AgriculturalCodeCatalogOptionsTest.java` | 5 |
| `farm-api/src/test/.../auth/JobPostingOptionsSecurityDeclarationTest.java` | 2([소스 검사]) |
| 이 폴더의 보고서·로그 | VERIFICATION_REPORT, FIX_REQUEST, node-baseline-*, node-run1-*, java-run1-*, java-unitTest-xml-summary |

### 4.4 외부 요청 차단 방식

- **fetch:** 모든 fetch는 `installFetch` 모의 함수다. 모의하지 않은 경로는 599로 응답하고 기록만 한다.
- **지도 테스트:** `afterEach`에서 농업 서버 fetch가 0건인지 단언한다.
- **외부 스크립트:**
  - jsdom은 외부 자원을 읽지 않는 기본 설정이다.
  - 그와 별도로 지도·App 테스트는 `document.head.append`를 감싸 `https://` script를 문서에 붙이지 않고 기록만 한다.
  - App 테스트는 외부 script가 0개인지 단언한다.
- **지도 키:** 테스트에서 만든 `VerifierFakeKakaoKey000000000000`(32자 형식만 맞춤)뿐이다.

### 4.5 검증자 테스트 도구 오류(운영 결함 아님, 수정 완료)

- 훅 테스트 도우미가 `hook.submit()`의 Promise를 async 함수에서 그대로 반환했다. 그래서 지연 응답 테스트가 완료를 기다리며 멈췄다. 배열로 감싸 고쳤다.
- App 테스트에서 `requestSubmit()`이 브라우저 기본 검증(required)에 막혀 앱 검증 안내까지 가지 않았다. 해당 테스트는 기본 검증 결과(`checkValidity()===false`)를 단언하고, submit 이벤트를 직접 보내 앱 검증도 막는지 확인하도록 바꿨다.
- 확인용 임시 파일(`tests/zz-verifier-probe.test.mjs`)은 두 번 만들어 실행하고 지웠다(`tests/zz-*` 0개).

## 5. 요구사항별 확인 범위

**1. 서버 선택지 조회**

- api:
  - /me → options → /me 순서
  - same-origin·no-store·redirect error·JSON Accept
  - 200 이외 응답(401·403은 세션 문제)
  - 비JSON·깨진 JSON·배열 본문
  - 빈 목록·중복 코드·41자 코드·빈 이름·숫자 코드 거절과 40자 허용
  - 통신 오류 뒤 재조회, 15초 시간 초과, 호출자 중단
  - 응답 뒤 계정 변경 거절
- app:
  - 조회 중 잠금, 실패 → 다시 조회
  - 조회 중 계정 변경 → 로그인 확인
  - 이름에서 코드를 추정하지 않음(model)
  - 품목 검색 후에도 선택한 실제 코드 유지

**2. 등록 입력 변환(model 20)**

- 제목·내용·코드·작업군 6개 허용값
- 항목명 결합과 UTF-8 65535/65536 경계
- 현재 주소와 확정 주소의 연결
- 빈 좌표·비숫자·범위 초과, ±90·±180 경계
- 양의 정수와 안전 범위
- 날짜 검증·중복 정리
- 시작·종료 순서, 휴게 양쪽 생략·유효 구간
- GMT+9, JSON 숫자, 날짜별 일정
- 임의 필드(소유자 ID·모집 상태 등) 제거

**3. 등록 API·CSRF(api)**

- /me → CSRF → /me → POST → /me 순서와 POST 형식
- X-CSRF-TOKEN·X-XSRF-TOKEN만 허용
- 전송 직전 중단·onSend 안 중단·계정 변경 시 POST 없음
- 201 응답의 6개 필드 각각 어긋남 → 미확정
- 성공 후 세션 재확인(다른 계정·401·통신 오류)
- 400·401·403·404·409·415·422 거절과 5xx·200·202·204·302·통신 오류·20초 시간 초과 → 미확정, 재전송 없음
- 잘못된 초안은 요청 전 400
- 호출 뒤 초안을 바꿔도 전송 본문은 스냅숏
- 전송 뒤 중단해도 "취소"로 표시하지 않음

**4. 등록 훅·화면(hook 17, app 17)**

- 같은 틱 중복 submit
- 성공 → 내 공고 확인(재조회)·다른 공고 등록(빈 양식)
- 미확정 상태는 탭 이동·reset으로 풀리지 않음, 늦은 201 무시
- 계정 변경·로그아웃 시 이전 결과·입력 숨김
- 탭 이동·언마운트·pagehide 중 늦은 CSRF 성공에도 POST 없음
- pageshow(persisted) → 로그인 재확인·선택지 재조회, 미확정 유지
- localStorage 공고 저장 없음
- 근로자에게는 등록 화면·선택지 조회 없음
- 기존 App 테스트 12개(고용주 목록·급여 계좌·보험 등) 통과

**5. 카카오 지도(kakao 31)**

- 로더:
  - 키 미설정·형식 오류 안내
  - 성공(autoload=false·services, 타이머 정리)·실패·15초 시간 초과(늦은 onload 무시)·중복 로딩 공유·재시도
  - load 없음·예외·services 없음
- 검색:
  - Geocoder에 주소만 전달(size 30·page 1), 농업 fetch 0
  - 0건·실패·시간 초과
- 좌표:
  - 결과 선택 → 마커·중심 이동, y=위도·x=경도
  - 비숫자·지수·공백·범위 초과 거절, 7자리 반올림, 문자열이 아닌 x·y 제외
- 핀 조정:
  - 클릭·끌기 뒤 재확정 요구
  - 주소 변경 후 되돌려도 재사용 불가
  - 이전 주소의 늦은 응답 무시
  - 검색 결과 선택 전 클릭·핀 이동으로 위치가 생기지 않음(초기 중심 마커 숨김)
- 수명:
  - 비활성 시 클릭 무시·끌기 해제
  - pagehide·언마운트 시 늦은 콜백 무시, 이벤트·ResizeObserver 해제, relayout
- 현재 위치 API 호출 0
- 키 없는 빌드에서 안내·좌표 없음

**6. 백엔드**

- 현재 DB 역할 검사(근로자·회원 없음·알 수 없는 역할 거절), 선택지 반환, no-store, 매핑·인자
- 카탈로그 개수·중복 없음·이름 조회 호환·코드 문자열 정렬·사전 분리·수정 불가 목록
- SecurityConfig [소스 검사]: options EMPLOYER 규칙 한 줄이 WORKER 목록·상세 규칙보다 앞이고, permitAll·WORKER 허용 없음, 기존 POST·mine 규칙과 마지막 denyAll 유지

## 6. 결함 (운영 코드, `FIX_REQUEST.md`)

| ID | 심각도 | 요약 | 재현 |
|---|---|---|---|
| F01 | 중간 | 201 성공 뒤 `/me`가 401이면 세션 만료 안내만 보이고 '내 공고에서 등록 결과 확인'이 없다. 로그인 확인으로 같은 고용주가 확인되면 빈 새 양식이 열려 중복 등록이 가능하다. | app todo 2 |
| F02 | 낮음 | 주소 검색 중 주소를 바꾸면 '주소를 검색하고 있어요.'와 '주소 다시 검색' 문구가 다음 검색 전까지 남는다. | kakao todo 1 |

## 7. 관찰 사항 (결함 아님)

- **E-1. 백엔드 실패 2건의 원인은 로컬 줄바꿈 환경(이번 변경과 무관).**
  - 이 PC는 `core.autocrlf=true`다. `git ls-files --eol` 결과 SecurityConfig.java는 index가 LF, 작업 폴더가 CRLF다. 변경되지 않은 `Member.java`도 작업 폴더가 CRLF다.
  - `WorkApplicantsDemoPageTest`(56행)와 `MyApplicationsDemoPageTest`(62행)는 `"\n\t\t\t\t\t\t"`가 들어간 여러 줄 문자열을 찾는다.
  - CRLF 원본에서는 두 문자열이 모두 없다. CR을 지운 LF 버전과 HEAD 원본(LF)에서는 모두 있다(node로 확인).
  - HEAD 대비 SecurityConfig의 실제 차이는 options 한 줄 추가뿐이다.
  - 다른 기능의 테스트라서 바꾸지 않았다. 이 두 실패를 통과로 바꿔 표현하지 않는다. LF 체크아웃(예: CI)에서의 결과는 확인하지 않았다.
- **O-1.** 위치 선택 화면을 언마운트해도 주소 검색 15초 타이머는 끝까지 남는다. 실행돼도 화면 상태를 바꾸지 않는다(탐색 실행으로 확인).
- **O-2.** SecurityConfig의 추가 줄은 주변의 탭 들여쓰기와 달리 공백 들여쓰기다. 동작과는 무관하다.
- **O-3.** 공용 `viteServer()`가 원래 `.env.local`을 자동으로 읽는 구조였다(4.1에서 보완). 지도 키를 쓰는 다른 테스트를 추가할 때도 가짜 키를 `viteServer({ ... })`로 넘겨야 한다.
- **O-4.** `/api/job-postings/options`와 기존 `/api/job-postings/{id}` GET 매핑의 우선순위, 프록시(`/api/farm` → `/api`), Security 체인의 실제 401/403은 단위 테스트로 확인할 수 없다(통합 검증 대상).
- **O-5.** 일급 상한은 프런트가 `Number.MAX_SAFE_INTEGER`, 서버가 `Long`이다. 정원 상한은 양쪽 모두 2147483647로 같다.

## 8. 보존 확인

| 항목 | 실행 전 | 실행 후 |
|---|---|---|
| HEAD | c77124f | c77124f |
| MERGE_HEAD | 없음 | 없음 |
| 스테이징 | 0 | 0 |
| `git ls-files -s` SHA-256 | c9d22915…72a2 | 같음 |
| 운영 코드 SHA-256(`user-web/src`, `farm-api/src/main` 전체와 ci-cd.yml·README·설명 문서, 469개) | 기록 | 모두 같음 |
| `git status` | 기록 | 검증자 테스트·문서 추가와 `farm-employer-app.test.mjs`·`farm-login-support.mjs` 수정 외 변화 없음 |

- `farm-login-support.mjs` 수정은 이 비교 기록을 만들기 전에 했으므로 비교표의 변화 목록에는 나타나지 않는다. 4.1에 적었다.
- 공고 등록 worktree 밖의 원래 `Desktop\wonday` 작업 파일과 다른 worktree는 열거나 바꾸지 않았다. 이 worktree의 gitdir가 `Desktop\wonday\.git\worktrees\wonday`에 있어 git 명령이 그 메타데이터를 읽는 것은 제외한다.
- fetch·pull·브랜치 전환·병합·reset·stash·git add·커밋·푸시는 하지 않았다.
- `farm-api/build/`에 Gradle 테스트 산출물이 생겼다. 빌드 산출물 폴더이며 추적 대상이 아니다.

## 9. 실행하지 않은 범위

- 전체 `npm test`·전체 unitTest·통합·Testcontainers·E2E·빌드·린트·타입 검사
- 실제 카카오 SDK·지도·주소 검색, 실제 키, `.env`·`.env.local`·`.env.example`
- 실제 서버·DB·시연 데이터·이관 도구
- 실제 브라우저 화면과 설명 문서 '별도 공간 실행과 버튼별 확인' 1~17단계의 수동 절차(완료로 기록하지 않음)
- GitHub CI(이 결과는 로컬 실행 결과다)
