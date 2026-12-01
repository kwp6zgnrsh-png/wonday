# 급여 계좌 관리 프런트 연결 단위 테스트 검증

- 검증일: 2026-12-01
- 검증자: Claude (독립 검증, 운영 코드 미수정)
- 결론: **지정 7개 파일 236개 테스트 모두 통과(종료 코드 0). 운영 코드 결함 없음 → FIX_REQUEST.md 미작성.** 결함이 아닌 관찰 사항은 6장에 적었다.
- 이 결과는 mock·jsdom 단위 테스트 범위의 확인이며 실제 서버 연동 전체를 보장하지 않는다.
- 사용자 수동 시연은 이번에 생략했으며, 완료로 기록하지 않는다.

## 1. 작업 위치와 검증 대상

| 항목 | 값 |
|---|---|
| 작업 폴더(worktree) | `C:\Users\HCB\.codex\worktrees\farm-salary-account\wonday` |
| 브랜치 | `codex/farm-salary-account` (예상과 같음) |
| 기준 HEAD | `bf9156b2ad90a5570c854ff46cab75e196a30001` (보험 안내 PR #63 병합 main) |
| 스테이징 | 없음(시작·종료 모두) |

검증 대상(시작 시점, 검증 전후 동일):
- 수정: `user-web/src/App.tsx`(+4/−8), `user-web/src/FarmDiscovery.tsx`(+3/−2), `user-web/README.md`(+4)
- 신규: `user-web/src/farmSalaryAccountApi.ts`, `user-web/src/useFarmSalaryAccount.ts`, `user-web/src/FarmServerSalaryAccountCard.tsx`, `user-web/docs/farm-salary-account-api.md`

운영 코드가 그대로인지 확인한 방법:
- 종료 시 `git diff --stat`의 운영 파일 3개 수치가 시작 시와 같다.
- 신규 운영 파일 3개의 수정 시각(09:47–09:54)은 검증 시작 전이다.

다음은 읽거나 사용하지 않았다.
- 원래 작업 폴더 `C:\Users\HCB\Desktop\wonday`(APP-04 진행 중)는 이 검증에서 읽기·수정·실행·복사 대상으로 쓰지 않았다.
- 백엔드 코드, `.env`, 암호화 키, 토큰도 읽지 않았다.
- 문서 `farm-api/docs/salary-account-api.md`는 이번 검증에서 읽지 않았다. 계약은 요청서와 프런트 소스를 기준으로 했다.

## 2. 실행 명령과 결과

```
cd C:\Users\HCB\.codex\worktrees\farm-salary-account\wonday\user-web
node --test tests/farm-salary-api.test.mjs tests/farm-salary-hook.test.mjs tests/farm-salary-card.test.mjs tests/farm-salary-app.test.mjs tests/farm-login-app.test.mjs tests/farm-signup-form.test.mjs tests/farm-insurance-guide-app.test.mjs
```

- 증거: `node-run1-command.txt`(worktree·브랜치·HEAD·시각·종료 코드), `node-run1-output.txt`(전체 출력). 종료 코드 0.
- Node 요약: `tests 236 / suites 28 / pass 236 / fail 0 / cancelled 0 / skipped 0 / todo 0`
- 모든 HTTP는 기존 모의 fetch로, 시간 제한·화면 이동 타이머는 가짜 타이머로 처리했다. 실제 농업 서버·은행·보험 서버로 요청하지 않았다.
- npm test, 전체 테스트, Gradle은 실행하지 않았다.

| 파일 | 실행 | 성공 | 실패 | 제외 | 구분 |
|---|---:|---:|---:|---:|---|
| `farm-salary-api.test.mjs` | 118 | 118 | 0 | 0 | 신규 |
| `farm-salary-hook.test.mjs` | 26 | 26 | 0 | 0 | 신규 |
| `farm-salary-card.test.mjs` | 25 | 25 | 0 | 0 | 신규 |
| `farm-salary-app.test.mjs` | 8 | 8 | 0 | 0 | 신규 |
| `farm-login-app.test.mjs` | 14 | 14 | 0 | 0 | 기존, 2개 기대값 갱신 |
| `farm-signup-form.test.mjs` | 27 | 27 | 0 | 0 | 기존, 수정 없음 |
| `farm-insurance-guide-app.test.mjs` | 18 | 18 | 0 | 0 | 기존, mock 1줄 추가 |
| **합계** | **236** | **236** | **0** | **0** | |

파일별 개수는 최상위 describe 그룹(파일마다 고유한 이름)으로 나눴다.
- API: 42+20+17+18+21
- 훅: 2+3+2+9+2+8
- 카드: 6+11+8
- App: 3+3+2
- login: 2+4+2+6
- signup-form: 13+9+5
- 보험 안내: 7+5+3+3

이 수치는 APP-04(Java 247·Node 190)나 이전 보험 안내 검증 결과와 합산하지 않는다.

### 시험 실행 (집계 제외)

- **기존 3개 파일 진단 실행:** 59개 중 3개 실패. 원인은 모두 새 계약이다(3장).
- **카드 테스트 1회차:** 25개 중 1개 실패. 화면의 부정 안내 "급여 지급이나 은행 인증 완료를 의미하지 않아요"를 내 정규식이 '완료 표시'로 잘못 잡은 테스트 문제다. 그 문장을 확인한 뒤 나머지 텍스트만 검사하도록 고쳤다.
- **App 테스트 보완:** `localStorage.getItem = …` 대입은 jsdom에서 저장 항목으로 처리돼 읽기 기록이 비어 있었다. 그래서 "체험 키 읽기 없음" 단언이 공허하게 통과하던 것을 발견했다.
  - `Storage.prototype.getItem`을 감싸도록 고쳤다.
  - 기록 장치가 실제 읽기를 잡는지 확인하는 단언(`reads.length > 0`)을 추가했다.
- 운영 결함은 발견되지 않았다.

## 3. 갱신한 기존 테스트 (새 계약 반영)

| 파일·테스트 | 이전 기대 | 바꾼 기대·mock | 이유 |
|---|---|---|---|
| `farm-login-app` "재마운트(새로고침 해당)" | `/me` 정확히 4회 | `/me` 정확히 6회. 근로자 MY의 계좌 GET 전후 `/me` 응답 2개와 미등록 계좌 응답을 큐에 추가했다. 계좌 GET이 근로자 MY에서 1회뿐인지와 준비한 응답이 모두 쓰였는지(`pending()=[]`)를 추가 단언한다. | 근로자 MY가 실제 계좌 GET을 요청 전후 `/me`로 확인하며 조회한다. 로그인 복원, 이름·역할, 공고 목록 1회, 로그인 요청 없음 단언은 그대로다. |
| `farm-login-app` "체험 급여 계좌는 역할이 아니라 서버 회원 ID별로 분리" → "급여 계좌는 역할 키·체험 저장소가 아니라 서버 회원 세션의 계좌만 표시(체험 계좌 미이관)" | 회원 ID 키의 체험 계좌("회원키예금주"/5566)를 표시 | 역할 키와 회원 ID 키의 체험 계좌를 모두 표시하지 않는다. 서버 GET 계좌만 표시하고, 체험 저장값 변경과 PUT·DELETE 이관이 없다. | App이 `wonday-demo-salary-accounts` 사용을 제거하고 실제 계좌 카드로 바꿨다(요청서 8장). 역할 키 미표시 단언은 유지했다. |
| `farm-insurance-guide-app` beforeEach | (계좌 GET 모의 없음 → 599) | 계좌 GET 200 미등록 응답 추가 | 계좌 조회 실패 안내 `p.fine[role=status]`("추가 저장·해제 전에…")가 `guideNotice()` 선택자와 같아 "다른 탭 이동" 테스트가 실패했다. 보험 안내 단언은 변경하지 않았다. |

기존 체험용 `FarmSalaryAccountCard`·`farmSalaryAccount` 테스트 기대값은 바꾸지 않았다(`farm-salary-account.test.mjs`는 수정·실행하지 않았다). `farm-signup-form`은 수정 없이 통과했다.

## 4. 단위 테스트로 검증한 범위

### API `farmSalaryAccountApi.ts` (118)

**A. 조회(GET)**
- **요청:** 순서는 `/me` → GET → `/me`다. same-origin, no-store, redirect error, `Accept` 하나만 쓰고 CSRF와 본문은 없다.
- **정상 응답:**
  - 등록 계좌를 그대로 반환하고, 미등록(version 0)도 정상 처리한다.
  - 추가 필드(`accountNumber` 등)는 상태에 복사하지 않는다(키 5개).
  - 마스킹 `*`·`****`·`*6789`·별표 26개+4자리를 허용한다.
- **회원 ID:** 0, 음수, 소수, 문자열, null이면 요청 없이 401과 sessionChanged다.
- **세션:** 조회 전 `/me`가 만료·다른 근로자·고용주이면 계좌 요청을 하지 않는다. 조회 후 같은 경우에는 계좌를 반환하지 않는다.
- **잘못된 응답 20종을 거절하고 미등록으로 바꾸지 않는다(GET은 결과 미확정 아님):**
  - version 음수·소수·문자열·범위 밖
  - 은행 코드 2·4자리·숫자형
  - 마스킹 원문, 끝 3자리, 별표 27개
  - 빈 예금주, 101자 예금주
  - 등록인데 null 필드, 미등록인데 값이 있는 필드
- **조회 실패:** HTML·깨진 JSON·Content-Type 없음·404·500·503은 오류로 처리하고 서버 원문과 계좌번호를 노출하지 않는다. 401·403은 깨진 JSON이어도 status와 sessionChanged를 유지한다.

**B. 입력 정규화**
- 하이픈을 제거하고, 앞자리 0을 보존하며, 예금주 앞뒤 공백을 제거한다.
- 우리은행 대표 13자리와 무관하게 1자리·30자리를 허용한다.
- **계좌번호 거절(10종):** 빈 값, 하이픈만, 31자리, 문자, 공백, 마스킹 문자열, 전각 숫자, 유니코드 대시, 점, 101자
- **은행 코드 거절(6종):** 빈 값, 2·4자리, 문자, "custom", 앞 공백
- **예금주:** 공백만·101자는 거절하고, 앞뒤 공백을 제외한 100자는 허용한다.
- 잘못된 입력이면 요청 자체가 없다.

**C. CSRF**
- **순서:** `/me` → 새 CSRF → `/me` → PUT → `/me`이고, `X-CSRF-TOKEN` 헤더는 1개다.
- **허용:** 요청마다 새로 조회하며 `X-XSRF-TOKEN`도 허용한다.
- **쓰기 없이 거절하는 CSRF 응답 10종(결과 미확정 아님):** 헤더 이름 X-CSRF·Authorization·Cookie·Content-Type, 빈 토큰, 공백 토큰, LF·CR 포함 토큰, 이름 누락, 배열
- **CSRF 조회 실패:** 403·500·통신 실패이면 쓰기 요청이 없다.
- **CSRF 뒤 다른 회원:** 쓰기 요청 없이 sessionChanged다.
- **노출:** 토큰은 URL·저장소·오류 문구에 나오지 않는다.

**D. PUT·DELETE와 버전**
- **PUT:** 본문은 정규화된 은행·번호·예금주 + 조회 당시 version이고, Content-Type은 JSON이다. 성공하면 마스킹·version+1 상태를 반환한다.
- **DELETE:** `?version=N`만 보내고 본문과 Content-Type은 없다. 204만 성공이다.
- **version 6종:** 음수, 소수, 문자열, NaN, `MAX_SAFE_INTEGER`, 범위 밖이면 PUT·DELETE 모두 요청하지 않는다.
- **PUT 200이지만 응답이 맞지 않는 7종:** 미등록, 다른 은행, 다른 예금주, 다른 마스킹, 버전 동일, 버전 +2, 원문 마스킹이면 저장 완료로 처리하지 않고 결과 미확정으로 본다.
- **DELETE 200·202·201:** 성공이 아니며 결과 미확정이다.

**E. 오류와 결과 미확정**
- **PUT 응답별 처리(7종, status·code 보존, 서버 원문·계좌번호 미노출):**
  - 400·409: 결과 미확정 아님
  - 401·403: sessionChanged
  - 500·502·503: 결과 미확정
- **쓰기 전후 구분:** 쓰기 전 `/me` 통신 실패는 결과 미확정이 아니다. PUT·DELETE 전송 후 통신 실패, 15초 시간 초과(요청 중단), 본문 수신 멈춤, 깨진 JSON은 결과 미확정이며 재전송하지 않는다.
- **성공 응답 뒤 세션 확인 실패:** DELETE 204 뒤 `/me`가 다른 회원·401·통신 실패이면 `operationCompleted=true`(다른 회원·401은 sessionChanged도 표시)다. PUT 200 뒤 다른 회원이면 operationCompleted와 sessionChanged다.
- **정리:** 성공·실패 모두 타이머와 호출자 리스너를 정리하고, 호출자가 중단하면 요청을 중단한다. 저장소에 원문을 남기지 않는다.

### 훅 `useFarmSalaryAccount.ts` (26)
- **최초 조회:** 로딩 중에는 저장·해제가 false이고 요청이 없다. 미등록(version 0)과 조회 실패(error, account null, needsRefresh, 쓰기 불가)를 구분한다.
- **중복 클릭:** 같은 tick의 두 번째 저장은 즉시 false이고 PUT은 1회다.
- **버전:** PUT 성공 버전(4)을 다음 DELETE에 쓴다. DELETE 204 뒤 GET으로 최신 상태·버전을 반영하고 안내 문구를 보인다.
- **409(저장·해제 각각):**
  - blocked와 needsRefresh가 되고, 추가 저장·해제는 false이며 자동 재전송이 없다.
  - 최신 GET(version 6) 뒤에는 그 버전으로 다시 저장할 수 있다.
- **결과 미확정 6종(PUT 통신 실패·503·잘못된 성공, DELETE 통신 실패·500·200):** 추가 쓰기를 막고 최신 GET으로만 해소하며, 이전 쓰기를 재실행하지 않는다.
- **쓰기 전 실패(CSRF 500·헤더 이름 오류):** 잠그지 않으므로 사용자가 다시 저장할 수 있다.
- **쓰기 진행 중:** 최신 조회 요청은 false이고, 쓰기 신호는 유지되며 추가 GET이 없다.
- **해제 후 조회 실패:**
  - DELETE 204 → GET 503이면 "해제 성공 응답" 안내와 조회 오류를 함께 보인다.
  - account는 null(미등록·버전을 만들지 않음)이고 잠긴다. 재시도는 GET만이며 DELETE는 1회다.
  - DELETE 204 뒤 세션 확인 통신 실패도 같은 안내로 잠긴다.
- **회원·화면 변경:**
  - PUT 401·403, 쓰기 직전 계정 변경, 조회 401이면 계좌를 숨기고 sessionBlocked가 된다.
  - 회원이 바뀌면 이전 회원의 늦은 조회를 무시하고, 다시 조회 중에는 이전 계좌를 숨긴다.
  - 저장 중 언마운트하면 PUT을 중단하고 React 경고가 없다.
- **원문 보관:** 상태와 저장소에 계좌번호 원문이 없다.

### 카드 `FarmServerSalaryAccountCard.tsx` (25)
- **상태 표시:**
  - 조회 중에는 안내만 보이고 쓰기 버튼은 없으며 최신 조회는 비활성이다.
  - 미등록이면 "등록된 계좌가 없어요"와 등록 버튼만 있다.
  - 등록됨(가입 계좌 포함)이면 은행명·마스킹·예금주와 수정·해제 버튼이 보인다. 목록 밖 코드는 "은행 코드 999"로 표시한다.
  - 조회 실패면 오류·최신 조회 안내만 보이고 미등록으로 표시하지 않는다.
- **완료 표시 없음:** 실제 인증·지급 완료 문구가 없다(부정 안내만 있음). 체험 인증번호 입력이 없고 입력은 2개뿐이다.
- **편집기:**
  - 은행 선택 전에는 번호 입력이 비활성이다. 우리은행을 고르면 "0000-000-000000" 예시, 1~30자리 안내, 자동 하이픈이 적용된다.
  - 기타 은행은 코드 3자리를 입력해야 번호 입력이 활성화된다.
  - 은행 목록은 가입 화면의 `signupBanks`와 같고 "선택 안 함"·"기타"가 있다.
- **등록 계좌 수정:**
  - 번호란은 비어 있고 마스킹 문자열을 복사하지 않는다. 은행·예금주만 채우고 교체 안내를 보인다.
  - 새로 입력하는 번호는 전체 숫자로 표시한다.
- **저장:** 정규화한 PUT을 보내고, 편집기를 닫고, 마스킹 요약과 저장 안내를 보인다. 화면에 원문은 남지 않는다.
- **입력 오류와 취소:** 31자리는 화면 오류만 보이고 PUT이 없다. 취소하면 번호를 정리하고, 다시 열면 빈칸이다.
- **저장 중:** fieldset과 최신 조회가 잠기고 안내가 보이며, 전송 직후 번호를 정리한다.
- **페이지 이벤트:**
  - pagehide 때 번호·예금주·은행을 정리한다.
  - blur/focus와 persisted=false pageshow로는 조회하지 않는다. persisted=true pageshow에서만 1회 조회한다.
- **initiallyEditing:** 조회 후 바로 편집기를 보인다(번호 비활성).
- **클래스 재사용:** `farm-profile-section farm-salary-section`, `farm-salary-card`, `farm-salary-actions` primary·secondary, `farm-multi-select farm-bank-picker`, `farm-salary-fields`, `farm-account-verification`
- **해제:** "계좌 해제"만으로는 DELETE가 없고, 확인 그룹의 취소도 동작한다. "계좌 해제 확인" 뒤에만 DELETE를 보내고 미등록·안내를 표시한다.
- **409·결과 미확정 4종(저장 409, 저장 통신 실패, 해제 409, 해제 503):**
  - "아래는 이전 조회 정보예요"와 자동 재전송 없음 안내가 보이고, 편집기는 숨겨지며 수정·해제는 비활성이다.
  - 최신 조회가 실패하면 쓰기 버튼이 없다. 최신 조회가 성공한 뒤에만 다시 허용된다. 쓰기는 1회다.
- **해제 204 뒤 조회 실패:** 해제 성공 안내와 조회 오류를 구분하고, 미등록 단정이나 이전 계좌 표시가 없다.
- **세션:** 저장 401, 조회 단계 계정 변경이면 이전 계좌를 숨기고 "로그인 상태 확인" 콜백을 제공한다.
- **저장소:** 모든 테스트에서 브라우저 저장소가 비어 있다.

### App 연결 (`farm-salary-app`, 8)
- **조회:** 근로자는 MY 진입 전에는 조회가 없다. MY에서 계좌 GET 1회로 가입 때 저장한 계좌(우리은행·마스킹·예금주)를 표시한다.
- **고용주:** MY에서 계좌 API 호출과 카드가 없다.
- **체험 계좌:** `wonday-demo-salary-accounts`를 읽지 않는다. 읽기 기록 장치가 동작함을 함께 확인했다. 체험 계좌를 표시하지 않고, PUT 이관이 없으며, 저장값도 그대로다.
- **저장:** App에서 새 계좌를 저장하면 PUT은 1회이고, local·sessionStorage에 원문(하이픈 유무 모두)이 없다.
- **로그아웃·재접속:** 로그아웃하면 카드·이전 예금주·입력 번호가 사라진다. 다른 근로자로 재접속하면 그 회원 계좌만 보인다. 고용주로 재접속하면 카드와 추가 조회가 없다.
- **외부 진입:** 우리WON뱅킹 iframe의 같은 출처 메시지는 1.4초 이동(가짜 타이머) 뒤 농업 MY 편집기를 연 상태로 보여준다(번호 비활성, 쓰기 없음). 다른 출처 메시지는 무시한다.
- **기존 흐름:** 로그인·회원가입·보험 안내는 기존 3개 파일 59개 통과로 확인했다.

## 5. 소스로만 확인한 내용

- `App.tsx`에서 `useSaved("wonday-demo-salary-accounts")`와 체험 저장 콜백이 제거됐다. 근로자이고 인증 작업이 없을 때만 `FarmServerSalaryAccountCard key={회원 ID}`를 렌더링한다.
- `FarmDiscovery.tsx`의 `FarmProfile`은 `salaryAccountContent`가 있으면 그것을, 없으면 기존 체험 카드를 그대로 쓴다. 체험 카드 계약은 변경되지 않았다.
- `formatSignupAccount`는 대표 형식보다 긴 번호를 자르지 않고 원문을 유지한다(30자리 제한은 normalize가 담당).

## 6. 관찰 사항 (결함 아님)

1. **외부 진입 뒤 MY에 다시 들어가도 편집기가 열린다.** (소스 확인, 이번 변경 전부터 있던 동작)
   - `registerSalaryAccount`는 외부 진입 시 `true`가 된 뒤 다시 `false`로 돌아가지 않는다.
   - 그래서 이후 MY에 다시 들어갈 때마다 카드가 `initiallyEditing=true`로 마운트돼 편집기가 열리고 스크롤된다.
   - 기존 체험 카드도 같은 값을 썼다.
2. **쓰기 전 실패에도 입력한 번호가 지워진다.** 카드가 저장 버튼을 누르는 즉시 번호를 정리하므로, CSRF 실패처럼 서버에 저장되지 않은 실패에서도 번호를 다시 입력해야 한다. 원문을 남기지 않는 정책과 맞는 동작이다.
3. **응답 뒤 세션 확인이 실패해도 이전 계좌가 보인다.** DELETE 204나 PUT 200 뒤 `/me` 통신 실패(세션 변경 아님)이면 훅은 이전 계좌를 유지한 채 잠근다. 카드는 이를 "아래는 이전 조회 정보예요"로 표시한다. 최신인 것처럼 표시하지 않으며, 테스트로 409·결과 미확정 경로를 확인했다.
4. **예금주 100자 기준이 서버와 다를 수 있다.** 프런트는 JavaScript 문자열 길이(UTF-16)로 100자를 센다. 서버가 코드 포인트로 세는지는 백엔드를 읽지 않아 확인하지 않았다(이모지 등 보조 문자만 영향).

## 7. 미검증 범위

- 실제 Spring Security 체인: 세션, `hasRole("WORKER")`, CSRF 필터 검증
- 실제 DB: 계좌 암호화 저장, 버전 증가, 낙관적 잠금, 회원가입 계좌 연계
- 실제 서버 응답 형식·마스킹 규칙, 프록시(`/api/farm`), 실제 15초·1.4초 타이머
- 실제 브라우저(bfcache pageshow/pagehide, 자동완성), 여러 탭 동시 수정
- 실제 은행 계좌 인증·예금주 확인·급여 송금(기능 자체가 수행하지 않음)
- 사용자 수동 시연(이번에는 생략)
- 지정 외 테스트: `farm-salary-account.test.mjs`(체험 도우미), 다른 App·API 테스트, 빌드·린트

## 8. 추가·수정한 파일

신규(테스트):
- `user-web/tests/farm-salary-support.mjs` (공용 픽스처, 단독 실행 대상 아님)
- `user-web/tests/farm-salary-api.test.mjs`
- `user-web/tests/farm-salary-hook.test.mjs`
- `user-web/tests/farm-salary-card.test.mjs`
- `user-web/tests/farm-salary-app.test.mjs`

수정(기존 테스트, 3장 참조):
- `user-web/tests/farm-login-app.test.mjs` (+22/−7: 2개 테스트의 기대값·mock)
- `user-web/tests/farm-insurance-guide-app.test.mjs` (+4/−1: 계좌 GET 모의)

이 폴더의 기록:
- `VERIFICATION_REPORT.md`
- `node-run1-command.txt`, `node-run1-output.txt`

운영 코드·의존성·설정·문서는 수정하지 않았다. 브랜치 전환·git add·커밋·푸시는 하지 않았다. 원래 작업 폴더 `C:\Users\HCB\Desktop\wonday`는 건드리지 않았다.
