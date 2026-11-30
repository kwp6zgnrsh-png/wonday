# farm-job-list 단위 테스트 검증 보고서

- 작성일: 2026-11-30
- 작업 폴더: `C:\Users\HCB\Desktop\wonday`
- 브랜치: `farm-job-list`(예상과 같음). HEAD: `d760285`. 브랜치 전환·변경 이동은 하지 않았다.
- 대상: 작업자의 미커밋 변경(운영 코드 7개 수정, 신규 6개, 문서 4개). 운영 코드·의존성은 수정하지 않았다.
- `C:\Users\HCB\.codex\worktrees\farm-insurance-guide\wonday`는 열거나 수정하지 않았다.
- 커밋·푸시·병합·PR은 하지 않았다. `.env`·비밀키·서버 토큰은 읽거나 출력하지 않았다.

## 1. 결론

- 운영 코드 결함은 확인되지 않았다. 그래서 `FIX_REQUEST.md`는 만들지 않았다.
- 기존 테스트 1개(`farm-login-app.test.mjs`의 재마운트 테스트)는 신규 계약 때문에 기대값을 갱신했다(5장).
- 결함은 아니지만 기록할 관찰 사항이 5건 있다(6장).

## 2. 실행 결과 (실행 간 합산하지 않음)

| 실행 | 대상 | 실행 | 성공 | 실패 | 제외 | 종료 코드 | 근거 |
|---|---|---:|---:|---:|---:|---:|---|
| Java 1차 | 18개 클래스(신규 1 + 영향 받은 기존 17) | 84 | 84 | 0 | 0 | 0 | `java-run1.txt`, `java-run1-results/`(XML 24개) |
| Node 1차 | 6개 파일(신규 5 + 영향 받은 기존 1) | 193 | 193 | 0 | 0 | 0 | `node-run1.txt` |

- 실패가 없어 재실행은 하지 않았다. 따라서 이번 보고서의 수치는 위 두 실행뿐이다.
- 기록 실행 전에 테스트 코드를 고치려고 개발 중 시험 실행을 했다(7장). 그 결과는 위 수치에 포함하지 않았다.

### Java 실행 명령 (farm-api 폴더, JDK 21)

`java-run1-command.txt`에 전체 명령을 그대로 저장했다. 형식은 다음과 같다.

```
./gradlew unitTest --tests com.wonday.farm.demo.AuthDemoPageTest --tests ... (18개) --offline --no-daemon
```

| 클래스 | 테스트 | 포함 이유 |
|---|---:|---|
| `demo.FarmJobListDemoPageTest` (신규) | 3 | 새 페이지 매핑·리소스·no-store·SecurityConfig 소스 검사 |
| `demo.AuthDemoPageTest` | 1 | 같은 컨트롤러 `AuthDemoPage` 수정 |
| `demo.JobLocationDemoPageTest` | 5 | `AuthDemoPage` 사용 |
| `demo.JobWorkGroupDemoPageTest` | 1 | `AuthDemoPage` 사용 |
| `demo.SalaryAccountDemoPageTest` | 3 | `AuthDemoPage`·`SecurityConfig.java` 소스 읽음 |
| `demo.SignupDemoPageTest` | 3 | `AuthDemoPage` 사용 |
| `SecurityConfig.java` 소스를 읽는 기존 demo 테스트 12개 | 68 | `SecurityConfig` 수정의 직접 영향 |

- 소스를 읽는 12개: WorkApplicants, DemoJobApplicationApi, MyApplications, WorkCancelAll, WorkCancellation, WorkChangeReason, DemoWorkCompletionApi, WorkEarlyEnd, InsuranceSalaryAccount, WorkerVerification, RecruitmentClose, WorkSelection.
- 18개 모두 `@Tag("integration")`·`@SpringBootTest`·Testcontainers가 없는 단위 테스트임을 확인했다.
- 기존 공고 API 전체 테스트, 무필터 unitTest, `test`·`fullTest`·통합 테스트는 실행하지 않았다.

### Node 실행 명령 (user-web 폴더)

```
node --test tests/farm-job-api.test.mjs tests/farm-job-query.test.mjs tests/farm-job-screens.test.mjs tests/farm-job-list-app.test.mjs tests/farm-login-app.test.mjs docs/verification/2026-11-30-farm-job-list/farm-job-list-demo-page.test.mjs
```

| 파일 | 테스트 | 대상 |
|---|---:|---|
| `tests/farm-job-api.test.mjs` (신규) | 94 | `farmJobApi.ts` |
| `tests/farm-job-query.test.mjs` (신규) | 22 | `useFarmJobQuery.ts` 목록 훅, `FarmPostingQueryState.tsx` |
| `tests/farm-job-screens.test.mjs` (신규) | 25 | `farmJobPresentation.ts`, `FarmPostingDetail.tsx`, `FarmCursorList.tsx`, `FarmDiscovery.tsx`·`FarmHomeJobs.tsx` 서버 모드 |
| `tests/farm-job-list-app.test.mjs` (신규) | 9 | `App.tsx` 근로자 홈·일자리·상세·찜 연결 |
| `tests/farm-login-app.test.mjs` (기존, 1개 갱신) | 14 | `App.tsx` 변경의 직접 영향 |
| `docs/verification/.../farm-job-list-demo-page.test.mjs` (신규) | 29 | `farm-job-list.html` 스크립트 |

- 공용 픽스처 `tests/farm-job-support.mjs`(신규)는 `*.test.mjs`가 아니라 단독으로 실행되지 않는다.
- 기존 `farm-login-support.mjs`·`farm-signup-support.mjs`의 모의 fetch·가짜 타이머·jsdom·vite SSR 로더를 재사용했고, 두 파일은 수정하지 않았다.
- 무필터 `npm test`는 실행하지 않았다. 빌드·tsc·ESLint 통과를 단위 테스트 통과로 대신하지 않았다(이번에 빌드·린트는 실행하지 않음).

## 3. 항목별 확인 내용

### 3.1 공고 조회 API (`farm-job-api.test.mjs`, 94개)

- 목록은 `GET /api/farm/job-postings?page=0&size=20`, 상세는 `GET /api/farm/job-postings/{id}`이다.
  - `credentials: same-origin`, `cache: no-store`, `redirect: error`, 본문 없음, 헤더는 `Accept`뿐이다.
  - CSRF 발급, 쓰기 요청, 토큰·쿠키·Authorization 헤더 전송이 없다.
- 호출 순서는 `/me` → 공고 → `/me`이다.
  - 요청 전 `/me`가 401, 다른 회원, 같은 ID의 고용주면 공고를 요청하지 않는다.
  - 응답 후 `/me`가 만료, 다른 근로자, 고용주로 바뀌면 받은 목록을 반환하지 않고 세션 오류로 거절한다.
- 잘못된 입력은 fetch 없이 거절한다: page −1·1.5·NaN, size 0·101·2.5, 공고 ID 0·음수·소수·문자열·2^53, 회원 ID 0·null.
- 응답 검증으로 거절하는 경우(목록 34종, 상세 15종):
  - ID·숫자: 정수가 아닌 ID, 정원 0, 소수 일급, 확정 인원 음수
  - 날짜·시간: 존재하지 않는 날짜, 형식 오류, 25시, 오프셋 포함 시각, 시작 날짜 ≠ workDate, 휴게 한쪽만 있음
  - 좌표: 범위 밖, 한쪽만 null, 문자열
  - 상태: 허용값 외 모집 상태, 조건 버전 0
  - 배열 구조: 중복 공고 ID, 중복 일정 ID, 모집 날짜 비어 있음·중복, 일정 수 ≠ 날짜 수, 날짜 집합 불일치
  - 페이지 정보: page·size 불일치, 항목 수 > size, hasNext=true인데 빈 목록
  - 지원 가능 상태의 모순: canApply=true인데 남은 자리 0 또는 사유 있음, canApply=false인데 사유 없음, PAUSED인데 canApply=true
- 기존 공고의 `workGroupId` null·누락은 조회되고 null로 정규화된다.
- 오류 처리:
  - 401·403은 세션 오류("로그인 상태 다시 확인")로, 404·400·500·503은 일반 오류로 구분한다.
  - 네트워크 오류, 비JSON, Content-Type 없는 200, 깨진 JSON, 15초 시간 초과는 모두 `FarmJobApiError`로 거절된다.
  - 시간 초과 시 공고 요청의 신호가 중단된다.
- 호출자가 응답 본문을 기다리는 중 중단하면 결과를 반환하지 않고 두 번째 `/me`도 보내지 않는다.

### 3.2 목록 조회 상태와 페이지 (`farm-job-query.test.mjs`, 22개)

- 상태: 비로그인·고용주(memberId null)는 idle이고 요청하지 않는다. 로딩, 성공, 빈 목록, 오류를 구분한다.
- 오류·빈 결과를 다른 공고로 대체하지 않는다. 시연 공고 미대체는 App 수준에서 확인했다(3.5).
- 다음 페이지:
  - 직전 성공 페이지+1로 요청하고 결과를 이어 붙인다.
  - 페이지 간 중복 ID는 한 번만, 원래 위치에 최신 값으로 둔다.
  - 진행 중 중복 호출은 1회만 요청하고, 버튼과 새로고침을 비활성화한다.
  - 실패하면(503·형식 오류) 기존 목록을 유지하고 안내한다. 재시도는 같은 page=1이다(건너뛰지 않음).
  - 인증·계정 변경 오류(401, 응답 후 다른 회원)는 기존 목록도 비운다.
  - hasNext=false이거나 첫 페이지가 오류면 추가 요청하지 않는다.
- 새로고침은 page=0부터 다시 읽고, 이전에 붙인 페이지는 버린다.
- 늦은 응답을 표시하지 않는 경우: 새로고침 후의 이전 첫 페이지(중단 무시 응답), 대기 중인 다음 페이지, 본문 대기 중 응답, 계정 A→B 전환, 로그아웃, unmount.
  - unmount 뒤에도 React 경고가 없다.
- 페이지 영역은 전체 서버 공고 수를 표시하지 않는다. 화면 문구는 "조회한 공고 N건"이다(3.5).

### 3.3 서버 응답의 화면 변환 (`farm-job-screens.test.mjs`)

- 제목·주소·일급·정원·작목·작업 유형은 서버 값이다. 이름이 null이면 코드를 그대로 쓴다.
- 좌표가 둘 다 있을 때만 `workplacePin`을 전달한다. 범위 검증은 API 단계에서 한다.
- 목록 카드의 시간은 "상세에서 확인"이다.
- 상세 요약은 날짜별 시간·휴게가 다르면 "날짜별 일정 확인"으로 표시한다. 모두 같을 때만 그 시간을 쓰고, 모두 휴게가 없으면 "휴게 없음"이다.
- 정원 충족·본인 지원 날짜도 모집 날짜에 남는다. 서버 모드 목록·홈에서 정원 찬 공고가 표시된다.
- 알 수 없는 사유는 "현재 지원할 수 없어요."로 표시하고 코드 원문을 노출하지 않는다.
  - 서버 소스의 `SCHEDULE_STATUS_UNAVAILABLE`·`APPLICATION_STATUS_UNAVAILABLE`도 여기에 해당한다.

### 3.4 상세 화면 (`farm-job-screens.test.mjs` 10개, `farm-job-list-app.test.mjs` 1개)

- 마운트하거나 카드를 클릭하면 상세 API를 새로 요청한다. App에서는 목록이 아닌 상세 응답의 제목이 표시된다.
- 로딩 안내를 보여준다. 404면 "공고 다시 조회"로 재요청하고, 성공하면 표시한다.
  - 500은 "공고 다시 조회", 401은 "로그인 상태 다시 확인"이다(세션 확인 콜백만 호출하고 재조회하지 않음).
- 공고 7→8 변경, 계정 1001→1002 변경 뒤 이전 응답이 늦게 와도 표시하지 않는다.
- 날짜별로 시작·종료·휴게(휴게 없음 포함)·모집 상태·확정 인원·남은 자리·시간대를 표시한다.
- 상태와 사유 표시를 확인했다: OPEN·PAUSED·CLOSED·REMOVED·시작 경과·정원 충족·이미 지원·이미 확정·알 수 없는 사유.
- canApply=false 날짜는 disabled이고, 눌러도 선택되지 않는다.
- "최신 일정 다시 조회"는 실제로 재요청한다.
  - 조건 버전(termsVersion)이 바뀌면 이전 선택이 선택 수에서 빠진다.
  - 재조회로 지원 불가가 된 날짜도 선택에서 빠진다.
- 찜 버튼은 유지된다(`aria-pressed` 표시, 클릭 시 콜백).
- 날짜 선택은 "N개 날짜 선택 · … 온라인 지원은 준비 중이에요"로만 표시한다.
  - 지원 완료·접수 완료 문구나 "지원하기" 버튼이 없다.
  - 쓰기 요청이 없고, `onday-works-v2`(모의 applyToJob 저장소)도 바뀌지 않는다.

### 3.5 기존 화면과 검색 범위

- **App** (`farm-job-list-app.test.mjs` 9개, 갱신한 `farm-login-app` 1개):
  - 근로자 홈에 서버 공고가 표시된다. 오류·빈 목록일 때 기존 브라우저 시연 공고 3개 제목이 나오지 않는다.
  - 일자리 탭으로 이동해도 재요청 없이 같은 결과를 쓴다. 홈의 "다음 공고 불러오기"는 page=1을 요청해 21건이 된다.
  - 고용주는 목록 API를 요청하지 않는다(일자리·내 공고, 재마운트).
- **서버 모드 화면**:
  - 일자리의 검색 메뉴 3개와 상세검색 fieldset이 비활성이고 준비 안내가 표시된다.
  - 검색어 필터가 있어도 받은 공고를 모두 표시한다. 맞춤·지역별 모드에서도 지역 지도나 맞춤 설정 대신 받은 목록을 쓴다.
  - 홈은 "전체 일자리" 외 분류가 비활성이다. "현재 조회한 공고 기준으로 표시해요"는 목록형·캘린더형 모두 표시된다.
  - 건수는 "조회한 공고 N건"·"조회한 모집 공고 N건"으로 표시한다.
  - 로딩 중(serverPending)에는 빈 결과 안내를 띄우지 않는다.
- **커서 목록**: `FarmCursorList remote`는 30개를 모두 표시한다. 로컬 모드는 기존대로 8개와 "다음 내역 불러오기"이다.
- **로컬 모드 유지**: 기존 문구("공고 N건"·"모집 공고"), 검색 필터, 메뉴 활성 상태가 그대로다.
- **찜**:
  - `wonday-server-farm-favorites-v1`에 회원 ID별로 저장한다.
  - 기존 `onday-farm-favorites`와 다른 회원의 찜은 적용하지 않고, 기존 저장소도 바꾸지 않는다.
  - 다른 근로자로 재접속하면 앞 회원의 찜을 표시하지 않는다.
- **보험**: 갱신한 `farm-login-app`에 보험 로그인 1개가 포함되어 통과했다.
  - 보험 상품·계정 연결 테스트 파일은 이번 범위 밖이라 실행하지 않았다. 그 대신 소스를 확인했다(4장).

### 3.6 시연 데이터 준비 페이지 (`farm-job-list-demo-page.test.mjs`, 29개)

`node:vm`에서 HTML의 인라인 스크립트 원문을 실행했다. document·fetch·Date·`crypto.randomUUID`는 가짜다. 실제 서버로 준비 요청을 보내지 않았다.

- **버튼 상태**: HTML 초기, 미로그인, 근로자, id가 문자열인 /me에서는 두 버튼이 비활성이다. 가짜 DOM에서 강제로 눌러도 CSRF·POST 요청이 없다.
- **정상 준비**:
  - 고용주면 이름·역할·회원 ID가 표시되고 버튼이 활성화된다.
  - 3개 준비는 CSRF 1회, `POST /api/job-postings` 3회다. same-origin·no-store·Content-Type·CSRF 헤더를 쓰고, 등록마다 그 전에 `/me`를 확인한다.
  - 25개 준비는 25회다. 제목 번호는 01~25이고, 결과에 공고 ID 25개와 제목, 진행 개수가 표시된다.
- **요청 본문**:
  - 키 12개가 정확하다.
  - 작목 `FC03030100030103`, 작업 `0003`, 작업군은 허용 6종 중 하나다. 주소·좌표 범위, 정원, 일급(120000+i×1000), `timeZone: GMT+9`를 포함한다.
  - 일정은 7일 뒤 09~17시(12~13시 휴게), 9일 뒤 10~15시(휴게 null)다.
- **중복 실행 방지**: 진행 중에는 두 버튼이 비활성이고, 중복 클릭으로 추가 준비가 없다. 진행 표시는 "1 / 3개 생성 완료" 형식이다.
- **기준 날짜**:
  - 서울 날짜 기준이다. UTC 15:30(서울 다음 날)이면 12-08·12-10이 된다.
  - 자정 경계(서울 23:59:59.5 시작, 이후 시각은 다음 날)에서도 25개 모두 12-07·12-09이고, 현재 시각은 1회만 읽는다.
  - 연말 경계도 맞다(서울 12-27 → 2027-01-03·05).
- **CSRF 응답 거절**: 403, 헤더 이름 없음, `Cookie`, `Authorization`, 공백 포함 이름, 빈 토큰, 숫자 토큰, HTML 응답이면 POST 없이 오류를 표시한다. `x-xsrf-token`(소문자)은 허용한다.
- **부분 실패**:
  - 3번째 등록이 500이면 자동 재시도하지 않는다. "현재까지 생성 2개"를 안내하고 결과에 2개를 표시하며, 롤백·취소 문구가 없다.
  - 첫 등록이 실패하면 0개로 안내한다.
- **계정 변경**: 1개 등록 후 다른 고용주·근로자·로그아웃으로 바뀌면 다음 등록을 중단하고 생성 1개를 안내한다. 두 번째 실행에서 계정이 바뀌어도 이전 고용주로 계속하지 않는다.
- **범위**: 쓰기 요청은 `POST /api/job-postings`뿐이다. 스크립트의 경로 문자열은 `/api/auth/me`·`/api/auth/csrf`·`/api/job-postings` 3개이고, PUT·PATCH·DELETE가 없다.
- **민감정보**: CSRF 토큰·세션 쿠키를 화면에 표시하지 않는다. console 출력이 없고, `document.cookie`를 읽지 않는다.

### 3.7 Java demo 경로 (`FarmJobListDemoPageTest`, 3개)

- `AuthDemoPage`는 `@Profile("farm-demo")`이다.
  - `farmJobListPage`는 `@GetMapping("/demo/farm-job-list")`, `text/html;charset=UTF-8`이다.
  - 직접 호출하면 200, `Cache-Control: no-store`, 같은 이름의 번들 리소스 `demo/farm-job-list.html`을 반환하고 내용을 확인했다.
- `farm-job-list`를 다루는 매핑은 GET 하나뿐이고 쓰기 매핑이 없다.
- **[소스 문자열 검사]** `SecurityConfig.java`:
  - `farm-job-list`를 포함한 줄은 `auth.requestMatchers(HttpMethod.GET, "/demo/farm-job-list").permitAll();` 하나이고, `farm-demo` 블록 안에 있다.
  - `/api/job-postings`를 permitAll로 여는 줄과 CSRF 예외 추가가 없다.
  - 이는 선언 확인일 뿐이며 실제 Security 체인·프로필별 동작을 입증하지 않는다.

## 4. 소스로만 확인한 내용 (테스트 실행 아님)

- 서버 DTO(`WorkerJobPostingsResponse`·`WorkerJobPostingResponse`)의 필드 이름·구조가 프런트 검증 계약과 일치한다.
- `WorkerJobPostingQueryService`의 사유 코드가 프런트 사유 표와 맞는다. 표에 없는 두 코드는 일반 안내로 표시된다(3.3).
- 서버는 OPEN이고 시작 전인 날짜가 있는 공고만 목록에 넣는다. 그래서 프런트의 "모집 날짜 비어 있음 거절"은 정상 응답과 충돌하지 않는다.
- `SecurityConfig`에서 근로자 목록·상세는 `GET /api/job-postings`, `/api/job-postings/*` `hasRole("WORKER")`, 공고 등록은 `POST /api/job-postings` `hasRole("EMPLOYER")`로 유지된다.
- 시연 본문의 작목·작업 코드(`FC03030100030103`·`0003`)는 기존 demo 준비 서비스 7곳이 쓰는 값과 같다. 작목 코드는 `reference/crop-codes.json`에 있다. `GMT+9`는 작업군 시연 페이지와 같은 값이다.
  - 실제 등록 API의 코드 카탈로그·Bean Validation을 통과하는지는 실행하지 않았다.
- 마이페이지의 지원·근무 내역(`myApplications`)은 여전히 브라우저 모의 `works` 기반이다. 실제 API에 연결된 것으로 판단하지 않는다.
- 보험 로그인·상품·계정 연결: `git diff` 기준으로 보험 관련 파일 변경이 없다. App.tsx의 보험 부분 변경은 `launchInsurance` 앞 공백 한 줄뿐이다.

## 5. 기존 테스트 기대값 변경

| 파일·테스트 | 변경 전 | 변경 후 | 근거 |
|---|---|---|---|
| `tests/farm-login-app.test.mjs` "재마운트(새로고침 해당)…" | 근로자 복원과 고용주 재마운트에서 인증 호출 `["GET /me","GET /me"]` | 근로자 화면의 공고 목록 요청과 전후 `/me` 2회를 모의하고, `/me` 4회를 기대. 공고 목록 요청은 근로자 1회뿐(고용주는 없음)이라는 단언을 추가 | `docs/farm-job-list-api.md`: "근로자 로그인 후 홈·일자리 목록을 실제 농업 서버의 공고로 표시", "각 공고 요청 전후 /me를 확인" |

- 갱신 전 같은 파일의 시험 실행 결과(14개 중 13 통과, 위 테스트 1개 실패)는 `trial-before-expectation-update-farm-login-app.txt`에 보관했다. 기록 실행 수치와 합산하지 않는다.
- 로그인 화면 미표시, 이름·역할 표시, login 요청 없음 같은 기존 단언은 지우거나 약하게 바꾸지 않았다.

## 6. 관찰 사항 (결함으로 분류하지 않음)

1. **시간 초과·깨진 JSON 안내 문구**
   - 현상: 15초 시간 초과와 깨진 JSON은 "농업 서버에 연결하지 못했어요"로 안내된다. 코드에 있는 "요청 시간이 초과됐어요" 분기는 두 번째 `/me` 이후 중단될 때만 도달한다.
   - 오류 상태와 재조회는 정상 동작하므로 결함으로 보지 않았다.
   - 관련 파일: `user-web/src/farmJobApi.ts`(`request`의 catch). 제안: 시간 초과와 형식 오류를 별도 문구로 구분.
2. **demo 페이지의 응답 검증**: 201 응답 본문에 `jobPostingId`가 없거나 숫자가 아니어도 생성 개수에 포함하고 그대로 표시한다. 제안: 정수 양수인지 확인한 뒤 성공으로 계산.
3. **상세 시각 검증 범위**: 상세 검증은 종료 > 시작, 휴게가 근무 시간 안인지를 확인하지 않는다. 서버가 등록 시 검증한다는 전제이며, 이번에는 실행하지 않았다.
4. **page 번호 방식의 한계**: 서버 목록이 offset 방식이라 페이지 사이에 새 공고가 생기면 항목이 밀린다. 중복은 프런트가 제거하지만 누락은 막을 수 없다.
   - 서버 설계 사항이고, 이번 범위(목록·상세 연결)의 결함은 아니다. 서버 검색 작업 때 커서 방식을 검토하면 좋다.
5. **찜 목록 범위**: 마이페이지의 "찜한 일자리"는 현재 조회한 공고 중의 찜만 표시한다. 문서의 후속 범위와 일치한다.

## 7. 개발 중 시험 실행 (기록 수치 아님)

테스트 코드를 고치기 위한 시험 실행에서 발견한 테스트 코드 버그는 다음과 같고, 모두 고친 뒤 기록 실행을 했다.

- 상세 찜 버튼 선택자를 잘못 썼다. 실제는 `.farm-detail-topline .farm-favorite-button`이다.
- CSRF 오류 문구 정규식에 마침표가 빠져 있었다.
- 정규식의 역슬래시가 셸 heredoc에서 사라져 구문 오류가 났다.
- 목록 훅 테스트 2개의 모의 응답 순서와 `/me` 회원을 바로잡았다.

한 번은 시험 출력 파일이 작업 폴더 밖(`C:\Users\HCB\Desktop\scratch-trial.txt`)에 만들어졌다. 내용은 테스트 출력뿐이었고 즉시 삭제했다.

## 8. 사용자 수동 확인과 자동 테스트의 구분

사용자가 farm-demo와 프런트에서 직접 확인했다고 알려준 항목은 다음과 같다. 이번 자동 테스트 수치에는 포함하지 않는다.

- 시연 공고 준비
- 목록·상세
- 날짜별 지원 가능 여부
- 다음 페이지

자동 테스트는 가짜 fetch·DOM·시간으로 같은 흐름의 코드 분기를 확인했을 뿐이며, 실제 서버·DB에서 확인한 것은 아니다.

## 9. 확인하지 못한 범위

- 실제 DB: 공고·일정 저장, 코드 카탈로그·Bean Validation 통과, 정원·지원 상태 집계 SQL
- 실제 Security 체인: 익명·근로자의 demo 페이지 GET 허용, 근로자 403·고용주 등록 권한, CSRF 검증, FARMSESSION 쿠키
- farm-demo 외 프로필에서 페이지가 실제로 비활성인지(빈 등록)
- Vite 프록시(`/api/farm/*` → 농업 서버)와 실제 HTTP 응답 형식(Jackson 직렬화된 BigDecimal 좌표·LocalDateTime)
- 실제 브라우저의 렌더링·지도·날씨·스크롤, 실제 시간대·자정 동작
- 동시성: 여러 탭, 서버 페이지 offset의 경합
- 운영 배포·운영 DB 시연 데이터(문서상 별도 요청 대상)
- 보험 상품·계정 연결 테스트 파일, 빌드·tsc·ESLint(이번에 실행하지 않음)

## 10. 수정·추가한 파일

추가:
- `user-web/tests/farm-job-support.mjs`
- `user-web/tests/farm-job-api.test.mjs`
- `user-web/tests/farm-job-query.test.mjs`
- `user-web/tests/farm-job-screens.test.mjs`
- `user-web/tests/farm-job-list-app.test.mjs`
- `farm-api/src/test/java/com/wonday/farm/demo/FarmJobListDemoPageTest.java`
- `user-web/docs/verification/2026-11-30-farm-job-list/` 아래:
  - `VERIFICATION_REPORT.md`
  - `farm-job-list-demo-page.test.mjs`
  - `java-run1-command.txt`, `java-run1.txt`, `java-run1-results/`(JUnit XML 24개)
  - `node-run1-command.txt`, `node-run1.txt`
  - `trial-before-expectation-update-farm-login-app.txt`

수정:
- `user-web/tests/farm-login-app.test.mjs`(재마운트 테스트 1개, 5장)

운영 코드·의존성·설정 파일은 수정하지 않았다.

## PR 준비 시 추가 확인

- 보고서와 Node 원본 출력·Java JUnit XML 24개의 합계를 대조했다. Node 193개, Java 84개 모두 성공이며 테스트를 다시 실행하지 않았다.
- 커밋의 공백 검사에 걸리지 않도록 java-run1.txt와 trial-before-expectation-update-farm-login-app.txt의 행 끝 공백만 제거했다. 실행 결과·실패 기록·본문은 유지했다.
- farm-api/scripts/demo/seed-farm-job-list.sql과 README.md는 별도 운영 전달용 자료다. 위 단위 테스트 대상이 아니며 DB에서 실행하거나 검증하지 않았다.
