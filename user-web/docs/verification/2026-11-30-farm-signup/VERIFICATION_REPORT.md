# farm-signup 회원가입 API 연결 단위 테스트 검증 보고서

- 작성일: 2026-11-30
- 검증자: 독립 검증(운영 코드는 수정하지 않음)
- 이 폴더는 새로 만들었습니다. 기존 보고서(`../2026-11-30-farm-login/` 등)는 건드리지 않았습니다.

## 1. 작업 기준

- 저장소 `C:\Users\HCB\Desktop\wonday`, 실행 폴더 `C:\Users\HCB\Desktop\wonday\user-web`
- 브랜치: `farm-signup`(확인 후 진행)
- HEAD: `888616d` ("Merge pull request #48 …"). farm-login PR #47(M-1 수정 포함)이 이미 들어 있는 main 기준입니다.
- 적용되는 `AGENTS.md`: 저장소 안에 없습니다(검색 결과 0건).
- worktree:
  - `farm-proxy`(`C:\Users\HCB\.codex\worktrees\farm-signup\wonday`)와 `work-cancel`은 열거나 실행하지 않았습니다.
  - 이번 검증은 원래 폴더의 작업 파일 기준입니다.
- 검증 시작 시 user-web의 미커밋 구현(스테이징 없음):
  - 수정: `README.md`, `docs/farm-login-api.md`, `src/App.tsx`, `src/Farm.css`, `src/FarmLogin.tsx`, `src/FarmSignup.tsx`, `src/farmAuthApi.ts`
  - 신규: `docs/farm-signup-api.md`, `src/farmSignupForm.ts`
- fetch·pull·merge·브랜치 전환·커밋·푸시·PR 생성은 하지 않았습니다.

## 2. 추가·수정한 테스트 파일

| 파일 | 구분 | 내용 |
| --- | --- | --- |
| `tests/farm-signup-support.mjs` | 신규(도우미) | 가상 입력값, 회원가입 화면 조작, 체험 인증 65ms 간격 타이머 제어, 저장소·console 기록 |
| `tests/farm-signup-api.test.mjs` | 신규 | `signupFarm`(및 가입 뒤 `loginFarm`) |
| `tests/farm-signup-form.test.mjs` | 신규 | `readFarmSignup`, `formatSignupAccount`, `signupBanks` |
| `tests/farm-signup-screen.test.mjs` | 신규 | `FarmSignup` + `DemoSmsVerification` 화면 |
| `tests/farm-login-app.test.mjs` | 수정 | 기존 가입 차단 테스트 1건을 새 동작 기준 4건으로 갱신 |

- 공용 도우미 `tests/farm-login-support.mjs`는 바꾸지 않았습니다.
- 모든 테스트는 vite SSR로 실제 `src` 모듈을 불러와 실행합니다. 운영 로직을 복사한 가짜 코드나 소스 문자열 검사는 쓰지 않았습니다.
- 화면 테스트는 jsdom(설치된 26.1.0)과 React `act`를 씁니다. fetch는 모두 모의 함수이고 실제 네트워크로 나가지 않습니다.
  - 처리되지 않은 요청이 생기면 기록하고, 화면 테스트마다 0건임을 확인했습니다.
- 타이머는 제어 타이머를 썼고, 실제 15초나 자동 입력 시간을 기다리지 않았습니다.
  - 요청 시간 제한 15초 타이머: 기존 `installTimers`
  - 자동 체험 인증 65ms 간격 타이머: 신규 `installIntervals`
  - 인증번호 만료: `Date.now`를 테스트 안에서만 잠시 바꿨습니다.
- 계획한 세 파일 구성을 그대로 따랐습니다.

## 3. 기존 회원가입 차단 테스트 갱신

기존 「서버 연결 전 회원가입: 안내 표시·완료 버튼 비활성, 제출해도 인증 상태·로컬 회원 생성 없음」을 다음과 같이 바꿨습니다.

- **제거한 기대:** 준비 중 문구와 영구적인 제출 차단. 의도적으로 바뀐 기능입니다.
- **추가한 4건:**
  1. **「회원가입 API 연결 …」:** 유효한 입력 → CSRF → signup 201을 확인합니다.
     - 요청 순서는 `GET /me` → `GET /csrf` → `POST /signup`이고, login·/me 요청은 더 없습니다.
     - 로그인 화면으로 돌아가 아이디만 채워지고 비밀번호는 비어 있습니다. 가입 역할(고용주) 탭이 선택되고 완료 안내가 뜹니다.
     - 인증 상태가 생기지 않습니다.
     - 기존 브라우저 회원 키(`wonday-farm-members-v1`)와 로그인 플래그가 없고, 저장소에 아이디·비밀번호·식별번호·전화번호·계좌번호가 없습니다.
  2. **「가입 후 비밀번호 재입력 …」:** 다시 입력한 비밀번호로 기존 CSRF → login → /me 흐름을 탑니다. 프로필에는 가입 입력 이름이 아니라 `/me`의 이름·역할이 나옵니다. `nationalityType: FOREIGN` 응답도 받아들입니다.
  3. **「가입 실패(409)·응답 이상(201) …」:** 로그인 화면으로 전환하지 않고 가입 화면과 오류 안내를 유지합니다.
  4. **「잘못된 입력·미완료 체험 인증은 제출 차단 …」:**
     - 입력 단계가 끝나기 전에는 완료 버튼이 비활성입니다.
     - 번호를 바꿔 인증이 해제된 경우와 비밀번호 확인이 다른 경우 모두 CSRF·signup·인증 요청이 없고, 가입 화면이 유지됩니다.
     - 로컬 회원과 로그인 플래그가 생기지 않습니다.
- 저장소 미사용과 제출 차단 검증은 유지했습니다. 삭제하거나 약하게 만든 단언은 없습니다.
- 같은 파일의 나머지 로그인·복원·로그아웃·보험 분리 테스트 10건은 바꾸지 않았습니다.

## 4. 실행 명령과 종료 코드

### 4.1 정식 실행(1회)

```
Set-Location C:\Users\HCB\Desktop\wonday\user-web
node --test --test-reporter=spec tests/farm-signup-api.test.mjs tests/farm-signup-form.test.mjs tests/farm-signup-screen.test.mjs tests/farm-login-app.test.mjs
```

- 종료 코드: **0**. 로그는 `node-run.txt`입니다.
- 로그 정리: 원문의 내용과 결과는 그대로 두고 줄 끝 공백만 정리했습니다. 맨 위에 실행 정보 2줄, 맨 끝에 `exit=0`을 덧붙였습니다.

### 4.2 변경한 테스트 파일 lint(참고)

```
npm.cmd exec eslint -- tests/farm-signup-support.mjs tests/farm-signup-api.test.mjs tests/farm-signup-form.test.mjs tests/farm-signup-screen.test.mjs tests/farm-login-app.test.mjs --max-warnings 0
```

- 종료 코드 0. 로그는 `lint-run.txt`입니다.
- 다만 `eslint.config.js`의 규칙은 `**/*.{ts,tsx}`에만 적용되므로, `.mjs` 테스트 파일에는 실제로 적용된 규칙이 없습니다. 이 결과를 lint 검증 통과로 보지 마세요.

### 4.3 개발 중 실행(정식 결과 아님)

테스트를 작성하며 같은 파일들을 두 번 나눠 실행했습니다.

- form·api 파일: 64건 모두 통과
- screen·App 파일: 31건 모두 통과

수정할 테스트 코드 버그는 나오지 않았습니다. 작성 단계에서 자동 입력 테스트의 기대를 하나 고쳤습니다. 전화번호가 비어 있으면 브라우저 기본 검증(`required`)이 먼저 제출을 막으므로, 번호가 입력된 뒤 인증 전 차단을 확인하도록 바꿨습니다. 이 수치는 아래 결과에 합산하지 않았습니다.

## 5. 결과(정식 실행)

| 파일 | 실행 | 통과 | 실패 | 건너뜀 |
| --- | ---: | ---: | ---: | ---: |
| `farm-signup-api.test.mjs` | 37 | 37 | 0 | 0 |
| `farm-signup-form.test.mjs` | 27 | 27 | 0 | 0 |
| `farm-signup-screen.test.mjs` | 17 | 17 | 0 | 0 |
| `farm-login-app.test.mjs` | 14 | 14 | 0 | 0 |
| 전체 | 95 | 95 | 0 | 0 |

- 실행 요약 원문: `tests 95 · suites 18 · pass 95 · fail 0 · cancelled 0 · skipped 0 · todo 0`
- 파일별 수치는 각 파일의 describe 묶음별 통과 수를 합한 값입니다.
- App 파일 14건은 기존 10건과 갱신한 가입 테스트 4건입니다.

## 6. 검증 항목별 결과(실제 테스트 실행으로 확인)

### 6.1 입력값 → 서버 요청 변환 (form)

- 필드명 변환: `memberId → loginId`, `newPassword → password`, `memberName → name`, `memberPhone → phone`
  - 요청 키는 정확히 7개(`identityNumber`, `loginId`, `name`, `nationalityType`, `password`, `phone`, `role`)입니다.
  - `confirmPassword`·`smsVerified`·기존 화면 필드명은 들어가지 않습니다.
- 역할·국적: 근로자·고용주 → `WORKER`·`EMPLOYER`, 내국인·외국인 → `DOMESTIC`·`FOREIGN`. 4가지 조합을 확인했고, 빈 값과 알 수 없는 값은 거절합니다.
- 이름·아이디: 앞뒤 공백을 지우고, 필수이며, 100자까지 허용하고 101자는 거절합니다.
- 기존 체험 가입 제한을 새 계약으로 넣지 않았습니다. 2자·21자 아이디와 1자 비밀번호도 받아들입니다.
- 비밀번호:
  - trim하지 않고 원문을 유지합니다.
  - 빈 값·공백뿐인 값을 거절하고, 확인 불일치(앞뒤 공백 차이 포함)도 거절합니다.
  - UTF-8 72바이트까지 허용합니다(ASCII 72자, 한글 24자, 이모지 18자). 73바이트 이상은 거절합니다.
- 전화번호:
  - 하이픈·공백을 지운 뒤 숫자 10~11자리만 허용합니다.
  - 9자리·12자리, 문자, `+82`, 전각 숫자, 점 구분은 거절합니다.
- 식별번호:
  - 앞 6자리와 뒤 7자리를 이어 숫자 13자리로 만듭니다.
  - 길이 오류·문자·하이픈·공백·전각 숫자·빈 값은 거절합니다.
  - 존재하지 않는 날짜, 체크섬 불일치, 국적과 맞지 않는 뒷자리도 형식만 맞으면 그대로 전달합니다. 임의 규칙을 추가하지 않았습니다.
- 거절 안내에는 입력한 전화번호·식별번호·비밀번호가 들어가지 않습니다.

### 6.2 선택 계좌 (form·screen)

- 계좌 체크를 끄면 `salaryAccount`를 생략합니다.
  - FormData에 은행·번호·예금주 값이 남아 있어도 섞이지 않습니다(form).
  - 화면에서 입력했다가 체크를 해제해도 섞이지 않습니다(screen).
- 체크하면 은행·계좌번호(하이픈 제거)·예금주명(앞뒤 공백 제거) 세 키만 들어갑니다. 계좌 체험 인증번호는 요구하지 않습니다.
- 은행 코드:
  - 목록의 모든 코드는 숫자 3자리이고 그대로 전달됩니다.
  - 기타 금융기관은 직접 입력한 3자리 코드(`007`)를 앞자리 0까지 그대로 씁니다. 2·4자리, 문자, 전각 숫자, 공백 포함 코드는 거절합니다.
- 계좌번호:
  - 하이픈을 지운 ASCII 숫자 1~30자리를 허용하고, 앞자리 0을 유지합니다.
  - 빈 값, 하이픈만, 공백, 문자, 밑줄, 전각 숫자, 31자리(하이픈 섞인 31자리 포함)는 거절합니다.
- 예금주명: 필수이고, 앞뒤 공백을 지우며, 100자까지 허용하고 101자는 거절합니다.
- 부분 입력(은행만·번호만·예금주만)은 거절합니다.
  - 화면에서 예금주를 비운 경우는 브라우저 기본 검증(`required`)과 입력 헬퍼 중 어디에서 막히든 POST가 없음을 확인했습니다.
- 화면 잠금:
  - 은행 선택 전에는 계좌번호 입력이 비활성입니다(안내 「은행을 먼저 선택하세요」).
  - 은행 선택을 해제하거나 기타 코드가 3자리가 되기 전에도 다시 잠깁니다.
- 자동 하이픈:
  - 우리 4-3-6, 국민 6-2-6·3-2-4-3, 신한 3-3-6·3-2-6 형식을 확인했습니다.
  - 5개 은행 조건에서 30자리를 한 자리씩 입력하는 동안 숫자를 바꾸거나 빠뜨리지 않았습니다.
  - 대표 형식보다 긴 번호도 자르지 않고, 서버 허용 범위(1~30자리)로 전송합니다.
  - 형식을 모르는 은행·기타 코드·숫자 외 문자는 입력을 바꾸지 않습니다.

### 6.3 회원가입 API 클라이언트 (api)

- 요청 순서와 형식:
  - CSRF GET 다음 `POST /api/farm/auth/signup`을 보냅니다.
  - `Content-Type: application/json`, `Accept: application/json`과 CSRF 응답 `headerName`의 헤더를 씁니다. 사용자 정의 이름 `X-XSRF-CUSTOM`도 확인했습니다.
  - 두 요청 모두 `credentials: same-origin`, `cache: no-store`, `redirect: error`, 중단 신호를 씁니다.
- CSRF 단계가 실패하면 signup POST가 없습니다. 확인한 경우는 500·403·HTML 200·빈 토큰·이름 형식 오류입니다.
- D-1 차단이 가입 요청에도 적용됩니다. Origin·Referer·Cookie·Set-Cookie·Content-Type·Content-Length·Host·Authorization·Accept·Connection·Transfer-Encoding·Proxy-*·Sec-* 13개 이름 모두 POST가 없습니다.
- 성공 판정:
  - 유효한 201만 성공으로 처리합니다(WORKER·DOMESTIC, EMPLOYER·FOREIGN). 200·204는 성공이 아닙니다.
  - 201이지만 응답이 이상하면 가입 실패로 단정하지 않습니다. 「입력한 아이디로 로그인을 시도해 주세요」를 status 201로 안내하고, 재전송·자동 로그인은 없습니다(15가지).
  - 이상 응답으로 본 경우: id 0·음수·문자열·안전 정수 초과, loginId 다름·없음, 이름 공백·없음, 역할 다름·알 수 없음, 국적 다름·null, 배열, HTML, 깨진 JSON
- 오류 안내:
  - 400, 403, 아이디 중복 409, 식별정보 중복 409, 그 밖의 409, 503, 500을 상태별로 안내합니다. 두 중복 안내는 서로 다릅니다.
  - 서버 원문 메시지와 입력 개인정보는 안내에 들어가지 않습니다.
- POST 연결 실패와 15초 시간 제한(제어 타이머): 자동 재전송이 없고, 「서버의 가입 결과를 확인하지 못했어요. 입력한 아이디로 로그인해 본 뒤…」를 안내합니다.
- 호출자 중단: AbortError를 그대로 전달하고, 타이머를 정리합니다.
- 요청 본문과 CSRF 토큰을 console에 출력하지 않습니다(성공·실패).
- 가입 201 뒤 별도 `loginFarm`은 기존 CSRF → login → /me 흐름을 탑니다. `/me`의 역할과 `nationalityType`(DOMESTIC·FOREIGN)을 그대로 돌려줍니다.

### 6.4 회원가입 화면 (screen)

- 이용 유형(초기 역할)과 국적 선택을 유지합니다. 국적에 따라 식별번호 제목이 주민등록번호와 외국인등록번호로 바뀝니다.
- 단계는 이름 → 체험 인증 → 식별번호 → 아이디 → 비밀번호 → 확인 순서로 열립니다.
  - 번호만 입력하거나, 식별번호 앞자리만 넣거나, 비밀번호 확인이 다르면 다음 단계가 열리지 않습니다.
  - 마지막 단계 전에는 완료 버튼이 비활성입니다.
- 체험 인증:
  - 형식이 틀린 번호는 요청할 수 없습니다. 요청하면 「체험 인증번호 123456 · 유효시간 3분」이 표시됩니다.
  - 틀린 번호와 시간 만료(제어한 `Date.now`)에서는 오류가 뜨고 진행되지 않습니다.
  - 재요청하면 입력이 초기화되고, 123456을 넣으면 인증이 완료되어 다음 단계로 갑니다.
- 인증 뒤 번호를 바꾸면 인증이 해제되고, 「전화번호 체험 인증을 완료해 주세요」와 함께 POST가 없습니다. 새 번호로 다시 인증하면 그 번호로 제출됩니다.
- 자동 입력(내국인·외국인, 제어 타이머):
  - 이름 `김하루`, 아이디 `demo.` + 16진 8자, 앞자리 `000000`을 채웁니다. 뒷자리는 내국인 `1`·외국인 `5`로 시작하는 7자리이고, 비밀번호와 확인은 `Demo1234!`입니다.
  - 번호 입력 전에는 브라우저 기본 검증이 제출을 막습니다. 번호 입력 뒤 인증 완료 전에는 「체험 인증을 완료해 주세요」로 막히며, 두 경우 모두 POST가 없습니다.
  - 30틱 뒤 인증이 완료되면 타이머가 정리되고 제출할 수 있습니다. 본문은 자동 입력 값과 같습니다.
  - 도중에 언마운트해도 타이머가 정리됩니다.
- 처리 중:
  - 필드 묶음·제출·취소 버튼이 비활성이고, 문구는 「가입 처리 중…」, `aria-busy="true"`입니다.
  - 같은 순간의 두 번 제출과 버튼을 강제로 다시 켠 뒤의 재제출에도 CSRF와 signup POST는 각각 1회입니다.
- 유효성 오류(비밀번호 불일치, 계좌번호 공백·문자·31자리)는 안내만 하고 CSRF·POST가 없습니다.
- 실패와 재시도:
  - 409 아이디 중복은 안내만 하고, 입력값이나 서버 원문을 보여주지 않습니다.
  - 입력은 유지되고 잠금이 풀립니다. 아이디를 고쳐 다시 제출하면 성공합니다.
  - 201 응답 이상과 POST 연결 실패에서는 완료 콜백이 없고 확인 안내가 뜹니다.
- 언마운트:
  - CSRF 대기 중 언마운트하면 요청이 중단되고 signup POST가 없습니다.
  - POST 대기 중 언마운트하면 중단을 무시하고 늦게 도착한 201도 완료 콜백을 만들지 않습니다.
- 성공 뒤 저장소와 console:
  - 성공하면 폼이 초기화됩니다. localStorage와 sessionStorage는 모두 0건입니다.
  - 화면 테스트 전체에서 console 출력(log·info·warn·error·debug)은 0건입니다.

### 6.5 가입 후 로그인과 nationalityType (App·api)

- 가입 201 뒤에는 자동 로그인 POST가 없고, 가입 응답만으로 인증 상태를 만들지 않습니다.
- 로그인 화면에는 아이디만 채워지고 비밀번호는 비어 있습니다. 비밀번호를 다시 입력하면 기존 로그인 흐름으로 이어집니다.
- 로그인 뒤에는 `/me`의 회원 이름·역할을 씁니다.
- `DOMESTIC`·`FOREIGN`은 가입 요청 본문에 정확히 들어갑니다(App: FOREIGN, screen: 둘 다). 별도 로그인 뒤 `/me` 결과도 처리합니다.
  - api 테스트: 두 값 모두 `loginFarm`이 그대로 돌려줍니다.
  - App 테스트: FOREIGN 응답으로 로그인이 완료됩니다.
- 가입이 실패하면 로그인 성공처럼 화면을 전환하지 않습니다.
- 저장소: 회원·비밀번호·식별번호·계좌번호는 App 테스트에서, localStorage·sessionStorage 0건은 screen 테스트에서 확인했습니다.
- console: api 테스트와 screen 테스트에서 출력 0건입니다.

## 7. 결함

- 확정 결함은 없습니다. 이번 실행 범위에서 운영 코드가 기대 동작을 어긴 경우는 나오지 않았고, `FIX_REQUEST.md`는 만들지 않았습니다.
- 테스트 도구 문제와 운영 코드 결함 구분:
  - 정식 실행에서 테스트 도구 문제는 없었습니다.
  - 작성 단계의 자동 입력 기대 수정(4.3)은 테스트 기대를 브라우저 기본 검증 순서에 맞춘 것입니다. 운영 코드 결함이 아닙니다.
- 관찰 사항(결함 아님, 참고):
  1. 409인데 본문이 JSON이 아니면 「API 연결 설정을 확인해 주세요」로 안내됩니다. 서버 `SignupErrorHandler`는 409에 항상 JSON을 돌려주므로(소스 확인) 정상 구성에서는 나오지 않습니다.
  2. 201 응답 이상이나 POST 연결 실패 뒤에는 가입 화면에 남아 안내만 합니다. 로그인 화면으로 옮겨 아이디를 채워주지는 않습니다. 안내 문구는 요구대로이고, 이 상태에서 다시 제출하면 서버가 409로 중복을 알려줄 수 있습니다.
  3. 오류 안내 앞에 `HTTP 201 · `처럼 상태 코드가 붙습니다. 201이 오류처럼 보일 수 있지만 문구는 「가입 요청은 처리됐지만…」입니다.
  4. App은 `nationalityType`을 화면에 따로 표시하지 않습니다. 이번 확인 범위는 요청 전달과 `/me` 응답 수용까지입니다.

## 8. 실제 실행 확인과 소스 확인 구분

- **실제 테스트로 확인:** 6장 전체. 실제 `src` 모듈을 모의 fetch·jsdom으로 실행했습니다.
- **소스로만 확인(테스트 아님):**
  - 서버 계약 대조: `farm-api`의 `SignupRequest`·`SignupService`·`SalaryAccountValidator`·`IdentityNumber`·`SignupErrorHandler`
    - 아이디: 원문 길이 100 확인 후 trim
    - 이름: strip
    - 전화번호: 공백·하이픈 제거 후 10~11자리
    - 비밀번호: 72바이트 제한
    - 계좌: `[0-9-]{1,100}` → 숫자 1~30자리
    - 예금주: strip, 100자
    - 식별번호: 13자리
    - 409 코드: `LOGIN_ID_ALREADY_EXISTS`, `IDENTITY_ALREADY_EXISTS`
    - 클라이언트 검사가 이 계약보다 좁지 않음을 확인했습니다. 백엔드 테스트는 작성·실행하지 않았습니다.
  - 회원가입 관련 소스 5개(`FarmSignup.tsx`, `farmSignupForm.ts`, `farmAuthApi.ts`, `FarmLogin.tsx`, `DemoSmsVerification.tsx`)에 `console.`·`localStorage`·`sessionStorage` 사용이 없음(검색)
  - `App.tsx`가 가입 성공 시 아이디·역할만 넘기고 안내를 띄우는 연결(diff)
  - `FarmLogin.tsx`의 `defaultValue={initialLoginId}`(diff)
  - `Farm.css`의 가입 화면 스타일 추가(diff, 실제 표시는 미확인)

## 9. 사용자 수동 확인 기록(자동 테스트 결과와 별개)

- `docs/farm-signup-api.md`에 따르면, 2026-11-30 사용자가 원래 wonday에서 다음을 직접 확인했다고 보고했습니다.
  - 회원가입, 선택 계좌 저장, 가입 후 로그인, nationalityType 확인
- 이는 사용자 수동 확인 기록입니다. 검증자는 이를 재실행하지 않았고, 이번 95건 자동 테스트 결과에 포함하지 않았습니다.

## 10. 미검증 범위

- 모든 응답은 모의 fetch 결과입니다. 다음은 검증하지 않았습니다:
  - 실제 DB 저장, 식별번호·계좌 암호화, 트랜잭션 원자성. 「계좌 저장」은 올바른 `salaryAccount` 요청과 모의 성공·실패 응답 처리까지만 확인했습니다.
  - 실제 Security 체인, 서버 CSRF·세션 검증
  - 실제 쿠키 전달, Vite·배포 프록시 연결(`/api/farm/auth/signup` → 서버 `/api/auth/signup`)
- 전화번호 인증은 체험 기능입니다. 실제 문자 발송과 서버의 전화번호 소유 인증은 없으며, `smsVerified` 값은 화면 안의 제출 조건일 뿐입니다.
- 실제 브라우저 확인이 없습니다:
  - 레이아웃·CSS(가입 화면 스타일, 단계 애니메이션)
  - 계좌번호 입력 중 커서 위치(`requestAnimationFrame` 보정)
  - 브라우저 기본 검증 말풍선
  - jsdom 한계입니다.
- 자동 입력 아이디·뒷자리의 무작위성과 중복 가능성은 형식만 확인했습니다. 중복 여부는 서버 판단입니다.
- 보험 가입 중 근로자 로그인 흐름(`platformVisit`)은 기존처럼 미검증입니다.
- 다음은 실행하지 않았습니다:
  - 다른 로그인 테스트 파일(`farm-auth-api`·`farm-auth-hook`·`farm-login-screen`), npm 전체 테스트
  - 타입 검사, 운영 코드 lint, Gradle·백엔드 테스트, 통합·E2E, 실제 브라우저 자동화
  - 실제 서버·DB·Docker·이관 도구
- `.env`와 실제 비밀번호·토큰·키·쿠키는 읽거나 기록하지 않았습니다. 테스트 값은 모두 가상 값입니다.

## 11. 변경 파일 목록

- 테스트(추가): `tests/farm-signup-support.mjs`, `tests/farm-signup-api.test.mjs`, `tests/farm-signup-form.test.mjs`, `tests/farm-signup-screen.test.mjs`
- 테스트(수정): `tests/farm-login-app.test.mjs`
  - import 1줄과 가입 도우미 2개(`openSignup`, `signupThroughApp`)를 추가했습니다.
  - 가입 차단 테스트 1건을 4건으로 갱신했습니다.
- 결과(추가): `docs/verification/2026-11-30-farm-signup/VERIFICATION_REPORT.md`(이 문서), `node-run.txt`, `lint-run.txt`
- 로그를 만들 때 쓴 임시 원본 파일은 같은 폴더에서 삭제했습니다.
- 위 파일 외에는 바꾸지 않았습니다:
  - 운영 코드, 백엔드, CI, 프록시 설정, 의존성, 공용 도우미, 기존 보고서
  - farm-proxy·work-cancel worktree
- 커밋·푸시·PR 생성은 하지 않았습니다.
