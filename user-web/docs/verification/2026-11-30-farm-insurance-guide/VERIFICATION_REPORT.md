# 실제 지원 후 보험 안내 연결 단위 테스트 검증

- 검증일: 2026-11-30
- 검증자: Claude (독립 검증, 운영 코드 미수정)
- 결론: **Java 4개 클래스 98개, Node 5개 파일 113개 모두 통과(두 실행 모두 종료 코드 0). 운영 코드 결함 없음 → FIX_REQUEST.md 미작성.** 결함이 아닌 관찰 사항은 7장에 적었다.
- 이 결과는 이번 단위 테스트 범위에서 확인한 것이며, 실제 서버 연동 전체를 보장하지 않는다.

## 1. 작업 위치

| 항목 | 값 |
|---|---|
| 작업 폴더 | `C:\Users\HCB\Desktop\wonday` |
| 브랜치 | `farm-insurance-guide` (예상과 같음) |
| 기준 HEAD | `6f3242c61f5ea356922473406db55409f47a3919` (Merge pull request #61 farm-apply) |
| 검증 대상 | HEAD 위의 미커밋 변경 5개 + 미추적 구현 파일(아래) |

- 미커밋 변경: `.env.example`, `farm-api/.../auth/SecurityConfig.java`, `farm-api/src/main/resources/application.yaml`, `user-web/README.md`, `user-web/src/App.tsx`
- 미추적 구현: `farm-api/src/main/java/com/wonday/farm/insurance/status/`(6개), `user-web/src/farmInsuranceStatusApi.ts`, `user-web/src/useFarmInsuranceGuide.ts`, `farm-api/docs/farm-insurance-guide.md`
- `insurance-api/docs/farm-insurance-status-api.md`는 git 상태에 변경으로 나오지 않았다(이미 추적 중이며 변경 없음).
- 별도 worktree `C:\Users\HCB\.codex\worktrees\farm-insurance-guide\wonday`는 열거나 수정·실행하지 않았다.
- 실행 전후 운영 코드 diff(5 files, +24/−2)와 미추적 구현 파일은 그대로다.
- `.env`는 읽지 않았다. `.env.example`은 git diff로 추가된 한 줄(`FARM_INSURANCE_API_BASE_URL=...`)만 확인했다.

## 2. 실행 명령과 결과

### 2.1 백엔드 (farm-api)

```
cd C:\Users\HCB\Desktop\wonday\farm-api
./gradlew unitTest --tests com.wonday.farm.insurance.status.InsuranceStatusApiTest --tests com.wonday.farm.insurance.status.InsuranceStatusServiceTest --tests com.wonday.farm.insurance.status.InsuranceStatusClientTest --tests com.wonday.farm.insurance.status.InsuranceStatusConfigTest --rerun --console=plain
```

- 증거: `java-run1-command.txt`, `java-run1-output.txt`. 종료 코드 0, `BUILD SUCCESSFUL`.
- `--rerun`은 `unitTest` 태스크 하나만 최신 상태 판정을 무시하게 한다. 직전 시험 실행 때문에 UP-TO-DATE로 건너뛰는 것을 막으려고 썼다. 실행 대상은 `--tests`로 지정한 4개 클래스뿐이다(`--rerun-tasks` 아님).
- integrationTest·fullTest·전체 test는 실행하지 않았다.

| 클래스 | 실행 | 성공 | 실패 | 제외 |
|---|---:|---:|---:|---:|
| `InsuranceStatusApiTest` | 9 | 9 | 0 | 0 |
| `InsuranceStatusServiceTest` | 8 | 8 | 0 | 0 |
| `InsuranceStatusClientTest` (중첩 6개 합) | 76 | 76 | 0 | 0 |
| `InsuranceStatusConfigTest` | 5 | 5 | 0 | 0 |
| **합계** | **98** | **98** | **0** | **0** |

`InsuranceStatusClientTest`의 중첩 그룹별 개수: 요청 형식 3, 정상 응답 해석 6, 설정·입력 거절 22, 응답 계약 위반 36, 본문 4096바이트 제한 4, 통신 실패·시간 초과·인터럽트 5.

출처: `farm-api/build/test-results/unitTest/TEST-com.wonday.farm.insurance.status.*.xml`. HTML 보고서 위치는 `farm-api/build/reports/tests/unitTest/index.html`(문서로 복사하지 않음).

### 2.2 프런트 (user-web)

```
cd C:\Users\HCB\Desktop\wonday\user-web
node --test tests/farm-insurance-status-api.test.mjs tests/farm-insurance-guide-hook.test.mjs tests/farm-insurance-guide-app.test.mjs tests/farm-job-list-app.test.mjs tests/farm-login-app.test.mjs
```

- 증거: `node-run1-command.txt`, `node-run1-output.txt`. 종료 코드 0.
- Node 요약: `tests 113 / suites 18 / pass 113 / fail 0 / cancelled 0 / skipped 0 / todo 0`
- npm test나 전체 테스트는 실행하지 않았다.

| 파일 | 실행 | 성공 | 실패 | 제외 | 구분 |
|---|---:|---:|---:|---:|---|
| `farm-insurance-status-api.test.mjs` | 50 | 50 | 0 | 0 | 신규 |
| `farm-insurance-guide-hook.test.mjs` | 21 | 21 | 0 | 0 | 신규 |
| `farm-insurance-guide-app.test.mjs` | 18 | 18 | 0 | 0 | 신규 |
| `farm-job-list-app.test.mjs` | 10 | 10 | 0 | 0 | 기존, 수정 없음 |
| `farm-login-app.test.mjs` | 14 | 14 | 0 | 0 | 기존, 수정 없음 |
| **합계** | **113** | **113** | **0** | **0** | |

파일별 개수는 최상위 describe 그룹(파일마다 고유한 이름)으로 나눴다.
- API: 5+15+22+8
- 훅: 10+4+7
- App: 7+5+3+3
- job-list-app: 6+2+2
- login-app: 2+4+2+6

**기존 App 테스트 2개를 함께 실행한 이유**
- 두 파일은 이번에 변경된 `App.tsx`를 직접 렌더링한다. 변경 내용은 `onApplied`의 `begin()` 추가와 `modal`→`baseModal`·`setModal` 래핑이다.
- `farm-job-list-app`은 실제 지원 성공 → `onApplied` 경로를, `farm-login-app`은 로그인·역할·로그아웃·앱 전환을 다룬다.
- 두 파일 모두 수정 없이 통과했다. 기존 기대값 중 "성공 후 보험 조회 없음"처럼 이번 계약 때문에 바꿔야 할 단언은 없었다.
- 보험 App 테스트, `farm-apply-*`, `farm-job-screens`는 이번 변경 코드(`FarmPostingDetail`·`useFarmApplication`·`farmApplyApi`는 미변경)와 직접 관련이 적어 실행하지 않았다.

이번 수치는 이 실행만의 결과다. 이전 APP-02(187·128·175개) 등 과거 기록과 합산하지 않는다.

### 2.3 시험 실행 (집계 제외)

- **Java 시험 1회차:** 97/98 통과.
  - 실패 1건은 테스트 준비 문제였다. 가짜 응답 구동기가 빈 본문을 길이 0 `ByteBuffer`로 `onNext`에 넣었는데, JDK `ByteArraySubscriber`의 내부 assert가 이를 막았다. 실제 `HttpClient`는 빈 버퍼로 `onNext`하지 않는다.
  - 구동기를 길이 0 청크를 보내지 않도록 고쳤고(주석 기재), 단언은 바꾸지 않았다.
- **Java 시험 2회차:** 98/98 통과.
- **Node 시험 실행:** 신규 3개 파일을 하나씩 실행해 모두 통과했다.
- 이 출력들은 scratchpad에만 남겼고 위 집계에 넣지 않았다.

## 3. 백엔드 단위 테스트로 검증한 범위

### A. InsuranceStatusService (Mockito)
- 현재 DB 회원이 WORKER일 때만 principal과 같은 ID로 `client.find(id)`를 1회 호출하고, 세 상태를 그대로 반환한다.
- 회원 없음, 고용주, DB의 알 수 없는 역할 문자열(ADMIN)이면 `AccessDeniedException`이고 원격 호출은 없다.
- 회원 조회 DB 오류는 그대로 전파되고 원격 호출은 없다.
- 원격 실패(`InsuranceStatusException`)를 정상 상태로 바꾸지 않고 전파한다.

### B. InsuranceStatusApi (standalone MockMvc)
- INSURED, NOT_INSURED, LINK_REQUIRED 각각 200, `Cache-Control: no-store`, JSON, 본문 키는 `status` 하나다.
- 쿼리의 `memberId`·`workerId`는 무시하고 principal ID만 사용한다.
- 각 오류 응답은 no-store이고 `code`·`message` 두 키만 있다.
  - principal 없음: 401 `AUTHENTICATION_REQUIRED`, 서비스 호출 없음
  - 접근 거절: 403 `WORKER_ROLE_REQUIRED`
  - `InsuranceStatusException`·`DataAccessException`·`TransactionException`: 503 `INSURANCE_STATUS_UNAVAILABLE`
- 오류 본문에 가짜 토큰, `jdbc:`, 비밀번호 문자열, `Exception`, `Bearer`, 상태값이 없다.
- 주의: principal을 SecurityContext에 직접 넣은 standalone 결과다. 실제 Security 체인의 인증·hasRole·세션 격리 검증이 아니다.

### C. InsuranceStatusClient (가짜 HttpClient)
- **요청:**
  - URI가 정확히 `{base}/api/internal/farm/workers/7/insurance-status`이고 GET이다.
  - 헤더는 `Authorization: Bearer {농업→보험 가짜 토큰}`과 `Accept: application/json` 두 개뿐이다. Cookie와 반대 방향 가짜 토큰은 없다.
  - 요청 timeout은 3초이고, 끝 슬래시·https 주소도 같은 경로로 결합한다.
- **정상 해석:** 세 상태 각각을 해석하고, Content-Type의 대소문자·charset·공백 변형은 허용한다.
- **원격 호출 없이 거절하는 설정·입력:**
  - 토큰: null, 빈 값, 공백, 탭, 줄바꿈, DEL(0x7F), 비ASCII, 4097자. 4096자는 허용한다.
  - workerId: 0과 음수
  - 주소: 빈 값, scheme 없음, ftp, file, mailto, userinfo, query, fragment, 추가 경로(`/prefix`, `/api/`), host 없음, 공백 포함
- **응답 계약 위반 거절(36):**
  - 200 이외 12종(201, 204, 3xx, 4xx, 5xx)
  - 비JSON Content-Type 6종과 Content-Type 누락
  - 잘못된 본문 17종: 깨진 JSON, 배열, null, 문자열, 빈 객체, status의 null·숫자·불리언·객체, 소문자, 알 수 없는 값, 빈 문자열, 키 대소문자 다름, 추가 필드 2종
  - 모두 같은 공개 메시지의 `InsuranceStatusException`이고 cause가 없으며, 메시지에 토큰·원격 문자열이 없다. NOT_INSURED로 바뀌지 않는다.
- **본문 4096바이트 제한:** 실제 클라이언트가 넘긴 BodyHandler를 직접 구동했다.
  - 정확히 4096바이트는 허용하고 구독을 취소하지 않는다.
  - 4097바이트, 여러 청크 누적 초과, 큰 5xx 본문은 구독을 취소하고 거절한다.
- **통신 실패:** 연결 실패(failed future), `sendAsync` 즉시 예외, 본문 수신 중 오류는 모두 거절한다.
- **시간 초과:** `get(3, SECONDS)`에서 즉시 TimeoutException을 던지는 가짜 future를 썼다. `cancel(true)`가 1회 호출되고 거절된다(실제 대기 없이 2초 이내 완료).
- **인터럽트:** 대기 요청을 취소하고 호출 스레드의 인터럽트 상태를 복원한 뒤 거절한다.

### D. InsuranceStatusConfig와 설정
- **실객체 확인:** `HttpClient`의 connectTimeout은 2초, 리다이렉트는 NEVER이고, CookieHandler와 Authenticator는 없다.
- **리플렉션(정적):**
  - `@Bean("farmInsuranceStatusHttpClient")`와 클라이언트의 `@Qualifier`가 일치한다.
  - 클라이언트 `@Value`는 `farm.insurance-status.base-url`·`farm.insurance-status.service-token`이고, 반대 방향 `farm.insurance.service-token`은 쓰지 않는다.
  - API 매핑은 `/api/me/insurance-status`의 GET 하나뿐이다.
- **파일 문자열 확인(정적, source-only):**
  - `application.yaml`: `farm.insurance-status.service-token: ${FARM_TO_INSURANCE_SERVICE_TOKEN:}`와 `farm.insurance.service-token: ${FARM_API_SERVICE_TOKEN:}`가 분리되어 있고, 새 토큰 변수는 1회만 나온다.
  - `SecurityConfig.java`에 `.requestMatchers(HttpMethod.GET, "/api/me/insurance-status").hasRole("WORKER")` 선언이 1회 있다. 그보다 앞에 이 경로를 먼저 잡는 matcher가 없음도 소스로 확인했다.
- 이 정적 확인은 실제 Security 체인이나 Spring 설정 바인딩을 검증한 것이 아니다.

## 4. 프런트 단위 테스트로 검증한 범위

### farmInsuranceStatusApi.ts (50)
- **요청:**
  - 순서는 `/me` → `GET /api/farm/me/insurance-status` → `/me`다.
  - `method GET`, `credentials same-origin`, `cache no-store`, `redirect error`를 쓰고, 헤더는 `Accept` 하나뿐이다. 본문과 쿼리는 없다.
  - 요청에 Authorization, Bearer, 서비스 토큰 문자열, memberId, workerId가 없다.
- **응답:** 세 상태를 각각 반환하고 charset이 붙은 JSON도 허용한다.
- **근로자 ID:** 0, 음수, 소수, NaN, 안전 정수 초과, 문자열, null이면 요청 자체가 없다.
- **조회 전 `/me`:** 401, 다른 근로자, 고용주, 500, 통신 실패이면 보험 조회를 하지 않고 거절한다.
- **조회 후 `/me`:** 401, 다른 근로자, 고용주이면 받은 NOT_INSURED를 반환하지 않는다.
- **거절하는 응답:** 4xx·5xx 8종(상태코드 보존, 공개 문구 고정), text/html·Content-Type 없음·text/plain, 잘못된 본문 11종
- **중단과 시간 초과:**
  - 통신 실패는 status null로 거절한다.
  - 8초 시간 초과와 본문 수신 중 멈춤은 신호를 중단하고 거절한다.
  - 호출자 중단은 요청 신호를 중단하고, 이미 중단된 신호면 보험 요청이 없다.
- **정리와 저장:** 성공·실패 모두 8초 타이머와 호출자 abort 리스너(같은 함수)를 정리한다. localStorage·sessionStorage는 비어 있다.

### useFarmInsuranceGuide.ts (21)
- **조회 시작:** begin 전이나 memberId가 null이면 조회와 문구가 없다. begin 뒤 응답 전에는 "확인하고 있어요" 문구만 있고 안내 창은 없다.
- **상태별 표시:**
  - INSURED는 창과 문구가 없다.
  - NOT_INSURED일 때만 `showGuide`가 켜진다.
  - LINK_REQUIRED는 계정 연결 문구를 보인다.
  - 503, 통신 실패, 알 수 없는 status, 조회 후 세션 변경은 `ERROR`와 조회 불가 문구이며, 미가입으로 바꾸지 않는다.
- **재확인:** 다시 begin하면 이전 NOT_INSURED를 쓰지 않고 대기 문구를 보인 뒤 새 결과(INSURED)를 쓴다.
- **닫기:** dismiss는 표시를 제거한다. 대기 중 dismiss는 요청 신호를 중단하고, 늦은 NOT_INSURED·오류가 와도 다시 띄우지 않는다.
- **문맥·회원 변경:**
  - 결과 뒤 contextKey가 바뀌면 미노출이고, 원래 문맥으로 돌아와도 미노출이며 재조회하지 않는다.
  - 대기 중 문맥이 바뀌면 요청을 중단하고 늦은 응답을 무시한다.
  - 다른 회원이나 null로 바뀐 뒤 원래 회원으로 돌아와도 미노출이다.
- **늦은 응답:**
  - 이전 회원의 늦은 응답과 같은 회원의 이전 요청은 새 결과를 덮어쓰지 않는다.
  - 언마운트 뒤 늦은 응답은 요청을 중단하고 무시하며, React 오류 로그가 없다.
- **저장:** 브라우저 저장소에 저장하지 않는다.

### App 연결 (`farm-insurance-guide-app`, 18)
- **조회를 시작하지 않는 경우:** 공고·상세·날짜 선택만으로는 조회하지 않는다. 지원 400·409·통신 실패(미확정)·503(미확정)에도 조회·안내·문구가 없다.
- **201 성공:**
  - POST 뒤에 조회를 시작하고, 응답 전에는 광고 창 없이 대기 문구만 보인다.
  - NOT_INSURED면 기존 `FarmApplicationBanner`("WONDAY 보험 알아보기", "내 지원 내역 확인")가 뜬다.
  - 접수 결과 텍스트(지원 번호·회차·접수 시각)는 바뀌지 않고, POST는 1회다.
- **미확정 뒤 재확인 200:** 같은 Idempotency-Key로 보내고, 그때 조회를 시작한다.
- **상태별 결과:**
  - INSURED는 접수 결과를 유지하고 광고 창·모달·문구를 생략한다.
  - LINK_REQUIRED는 접수 결과를 유지하고 연결 문구를 보인다.
- **조회 실패(503·통신 실패):**
  - 접수 결과를 유지하고 조회 불가 문구를 보인다.
  - 지원 POST를 재전송하지 않고, 보험 조회를 자동 반복하지 않으며, 지원 결과 영역에 오류로 표시하지 않는다.
- **성공 후 재확인 200:** 보험 상태를 다시 조회하고 새 판정(NOT_INSURED → 안내 창)을 쓴다.
- **기존 안내 창 동작:**
  - 닫기 버튼으로 닫히고 다시 뜨지 않는다.
  - "WONDAY 보험 알아보기"는 보험 앱 상품 탭으로 이동한다.
  - "내 지원 내역 확인"은 내 근무 탭으로 이동하고, 모의 근무 내역 저장소(`onday-works-v2`)는 바뀌지 않는다.
- **화면 이동과 계정 변경:**
  - 대기 중 다른 탭으로 이동하면 요청을 중단하고, 늦은 NOT_INSURED를 무시하며, 돌아와도 미노출이다.
  - 대기 중 로그아웃하면 늦은 응답을 무시한다.
  - 성공 뒤 다른 회원 세션으로 재확인하면 접수 결과는 숨기고, POST는 없으며, 보험 조회도 추가로 하지 않는다.

## 5. 소스로만 확인한 내용 (실행 검증 아님)

- `App.tsx`의 `setModal` 래퍼는 다른 모달을 열거나 닫을 때 `dismiss()`를 먼저 호출한다. 훅의 contextKey에 `baseModal`·tab·detail·work·app·인증 작업이 포함된다. App에서 "다른 모달 열기" 경로를 직접 클릭한 테스트는 없고, 문맥 변경 무효화는 훅 테스트로만 확인했다.
- 기존 모의 지원 `applyToJob`은 서버 공고가 아닐 때만 `setModal("지원 완료")`를 직접 호출하고 보험 조회를 시작하지 않는다. 근로자 서버 모드 화면에서는 이 경로에 닿지 않아 App 테스트로 실행하지 못했다.
- `FarmPostingDetail`·`useFarmApplication`·`farmApplyApi`는 이번 diff에 없다. 기존 미확정 유지·세션 변경 시 결과 숨김 정책 자체는 바뀌지 않았다. App 수준의 숨김 유지는 위 App 테스트로 1건 확인했다.
- 문서(`farm-api/docs/farm-insurance-guide.md`, `insurance-api/docs/farm-insurance-status-api.md`)는 내용을 검증 대상으로 삼지 않았다.

## 6. 미검증 범위

- 실제 Spring Security 체인: 세션 인증, `hasRole("WORKER")`, CSRF, 세션 격리
- 실제 DB 회원 조회와 트랜잭션
- 실제 농업 서버 ↔ 보험 서버 HTTP 통신, 토큰 인증, 보험 서버 `/api/internal/farm/workers/{id}/insurance-status` 구현
- 프록시(`/api/farm` → 농업 서버) 경로 변환, 실제 브라우저, 여러 탭
- 실제 3초·8초 타이머 동작(가짜 타이머·가짜 future로만 확인)
- integrationTest·fullTest·전체 단위 테스트, 커버리지, 빌드, 린트
- 보험 App 테스트, `farm-apply-*`·`farm-job-screens` 등 이번 실행 외 테스트

## 7. 관찰 사항 (결함 아님)

1. **프런트의 응답 검사가 서버 쪽 클라이언트보다 느슨하다.** (소스로만 확인, 테스트 없음)
   - `response.ok`라서 200이 아닌 2xx(예: 201)도 통과한다.
   - Content-Type을 `includes("application/json")`로 검사해서 `application/jsonx` 같은 값도 통과한다.
   - 본문의 추가 필드를 허용한다.
   - 같은 출처의 농업 서버가 응답하므로 영향은 작고, 기존 프런트 API들과 같은 패턴이다. 서버 쪽 `InsuranceStatusClient`는 정확히 200, 정확한 Content-Type, 단일 필드만 허용한다.
2. **이미 중단된 호출자 신호에서는 다른 오류 타입이 나온다.** 이때 API는 `FarmInsuranceStatusError`가 아닌 원래 중단 오류를 다시 던진다. 훅은 중단된 요청의 결과를 무시하므로 화면 영향은 없다.
3. **조회 뒤 세션이 바뀌면 조회 불가 문구가 보인다.** 조회 후 `/me`가 다른 회원이면 훅은 `ERROR`(조회 불가 문구)를 표시한다. 미가입으로 바꾸지 않는다는 요구는 만족한다. 세션 변경 전용 안내는 없다.

## 8. 사용자 수동 확인 (자동 결과와 별개)

사용자가 로컬 실제 지원 뒤 직접 확인한 내용이다. 이번 자동 테스트 결과에 합산하거나 대체하지 않는다.
- 가입됨: 보험 안내 생략
- 미가입: 기존 보험 안내 창 표시
- 연결 필요: 계정 연결 확인 문구 표시
- 조회 실패: 접수 성공 유지, 조회 불가 문구 표시

## 9. 추가·수정한 파일

신규 테스트:
- `farm-api/src/test/java/com/wonday/farm/insurance/status/InsuranceStatusApiTest.java`
- `farm-api/src/test/java/com/wonday/farm/insurance/status/InsuranceStatusServiceTest.java`
- `farm-api/src/test/java/com/wonday/farm/insurance/status/InsuranceStatusClientTest.java`
- `farm-api/src/test/java/com/wonday/farm/insurance/status/InsuranceStatusConfigTest.java`
- `user-web/tests/farm-insurance-support.mjs` (공용 상수, 단독 실행 대상 아님)
- `user-web/tests/farm-insurance-status-api.test.mjs`
- `user-web/tests/farm-insurance-guide-hook.test.mjs`
- `user-web/tests/farm-insurance-guide-app.test.mjs`

검증 기록(이 폴더):
- `VERIFICATION_REPORT.md`
- `java-run1-command.txt`, `java-run1-output.txt`
- `node-run1-command.txt`, `node-run1-output.txt`

수정한 기존 파일: 없음. 운영 코드·기존 테스트·mock 도우미·설정·문서·의존성은 수정하지 않았고, 기존 검증 기록과 다른 기능의 미커밋 파일도 건드리지 않았다. git add·커밋·푸시는 하지 않았다.
