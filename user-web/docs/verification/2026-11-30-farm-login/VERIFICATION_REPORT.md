# farm-login 농업 로그인 연결 단위 테스트 검증 보고서

- 작성일: 2026-11-30
- 검증자 역할: 테스트 작성·실행·보고만 했습니다. 운영 코드(`src`·`vite.config.ts`·문서)는 수정하지 않았습니다.

## 0. 요약

| 구분 | 결과 |
| --- | --- |
| 정식 실행(4개 파일) | 58건 중 57건 통과, 1건 실패, 건너뜀 0 |
| 실패 1건 | 운영 결함 D-1 재현 테스트(낮음). `FIX_REQUEST.md` 작성 |
| 변경 파일 ESLint | 통과(경고 0) |
| 추가 의존성 | `jsdom` 26.1.0(devDependency, 정확한 버전 고정) |

작성자의 수동 확인(로그인 성공, `/me` 이름·역할, 새로고침 세션 복원, 로그아웃)은 작성자 기록이며 이 보고서의 자동 테스트 수치에 포함하지 않았습니다.

## 1. 확인한 작업 위치와 변경 상태

- 저장소 `C:\Users\HCB\Desktop\wonday`, 브랜치 `farm-login`, HEAD `78869f1`("fix: resolve banking effect and fast refresh lint errors")
- 적용되는 AGENTS.md: 저장소 안에서 찾지 못했습니다(`node_modules` 제외 검색).
- 검증 시작 시 user-web의 미커밋 변경(스테이징 0건):
  - 수정: `README.md`, `src/App.tsx`, `src/Farm.css`, `src/FarmDiscovery.tsx`, `src/FarmSignup.tsx`, `vite.config.ts`
  - 신규: `docs/farm-login-api.md`, `src/FarmLogin.tsx`, `src/farmAuthApi.ts`, `src/useFarmAuth.ts`
- 보존 확인:
  - 위 10개 파일의 sha256과 `git diff -- user-web` 해시를 시작 전에 저장했습니다.
  - 종료 후 다시 비교한 결과 모두 같습니다. 단, diff 비교에서는 이번에 바뀐 `package.json`·`package-lock.json`만 제외했습니다.
  - 브랜치·HEAD는 그대로이고 스테이징은 0건입니다.

## 2. 추가·수정한 파일과 의존성

### 2.1 신규 테스트 파일 (`user-web/tests/`)

| 파일 | 내용 | 건수 |
| --- | --- | ---: |
| `farm-login-support.mjs` | 공용 도우미: 모의 fetch, 제어 타이머, jsdom 전역, vite SSR 로더, DOM 조작. `*.test.mjs`가 아니라 단독 실행되지 않음 | — |
| `farm-auth-api.test.mjs` | API 클라이언트 + vite 프록시 설정 | 23 |
| `farm-auth-hook.test.mjs` | `useFarmAuth` 실제 훅 | 14 |
| `farm-login-screen.test.mjs` | `FarmLogin` 실제 화면 + 실제 훅 | 10 |
| `farm-login-app.test.mjs` | `App.tsx` 전체 렌더링 후 농업 로그인 연결 | 11 |

### 2.2 의존성 추가 (package.json·package-lock.json 변경)

- 명령: `npm.cmd install --save-dev --save-exact jsdom@26.1.0`
- 변경:
  - `package.json`의 devDependencies에 `"jsdom": "26.1.0"` 1줄이 추가됐습니다.
  - `package-lock.json`에는 jsdom과 하위 패키지 36개가 추가됐고, 기존 줄의 삭제·변경은 없습니다(+496줄).
- 이유:
  - 기존 `tests/`는 vite `ssrLoadModule`로 순수 함수만 검사했고, DOM 환경이 없었습니다. 저장소의 다른 프런트(admin-web 등)에도 jsdom·happy-dom·testing-library가 없었습니다.
  - 훅과 화면을 실제 코드로 실행하려면 `react-dom/client`가 요구하는 DOM이 필요해, DOM 구현 1개만 추가했습니다.
  - testing-library는 추가하지 않았습니다. React 19의 `act`와 DOM API를 직접 사용했습니다.
- npm audit 결과는 0 vulnerabilities였습니다. 설치 중 하위 패키지 `whatwg-encoding` 폐기 예정 경고가 있었습니다.

### 2.3 보고서 폴더 (`user-web/docs/verification/2026-11-30-farm-login/`)

- `VERIFICATION_REPORT.md`(이 문서), `FIX_REQUEST.md`
- `evidence/node-run1.txt`: 정식 실행 출력
- `evidence/eslint.txt`: ESLint 출력(비어 있음 = 문제 없음)

## 3. 실행한 정확한 명령

모두 `C:\Users\HCB\Desktop\wonday\user-web`에서 실행했습니다(Node v26.13.1).

```
node --test --test-reporter=spec tests/farm-auth-api.test.mjs tests/farm-auth-hook.test.mjs tests/farm-login-screen.test.mjs tests/farm-login-app.test.mjs
```

```
npx.cmd eslint --max-warnings 0 src/farmAuthApi.ts src/useFarmAuth.ts src/FarmLogin.tsx src/App.tsx src/FarmDiscovery.tsx src/FarmSignup.tsx vite.config.ts tests/farm-login-support.mjs tests/farm-auth-api.test.mjs tests/farm-auth-hook.test.mjs tests/farm-login-screen.test.mjs tests/farm-login-app.test.mjs
```

실행하지 않은 것:
- `npm.cmd test`(기존 전체 테스트), Gradle
- 통합·E2E 테스트, 실제 브라우저 자동화
- 실제 서버·DB·Docker, `npm run dev`
- `tsc -b`: 프로젝트 전체 타입 검사가 되므로 범위 확대를 피해 실행하지 않았습니다.

## 4. 실행별 결과 (합산하지 않음)

### 4.1 정식 실행

| 실행 | 실행 | 통과 | 실패 | 건너뜀 | 취소 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 4개 파일 1차 | 58 | 57 | 1 | 0 | 0 |

파일별 결과:
- API 23건 중 22건 통과·1건 실패(D-1)
- 훅 14건 모두 통과
- 화면 10건 모두 통과
- App 11건 모두 통과

### 4.2 작성 중 시험 실행 (파일 단위, 정식 수치 아님)

| 파일 | 시험 실행 | 결과 | 원인 |
| --- | --- | --- | --- |
| API | 1차 | 23건 중 21건 통과·2건 실패 | D-1(운영 결함), T-1(테스트 결함) |
| API | 2차 | 23건 중 22건 통과·1건 실패 | D-1 |
| 훅 | 1차 | 14건 모두 통과 | — |
| 화면 | 1차 | 10건 모두 통과 | — |
| App | 1차 | 11건 중 10건 통과·1건 실패 | T-2(테스트 결함) |
| App | 2차 | 11건 모두 통과 | — |

### 4.3 테스트 자체 결함 (운영 결함 아님, 기대값 완화 없음)

- **T-1:**
  - 원인: 가짜 타이머가 모든 `setTimeout`을 가로챘습니다. 그래서 vite 내부의 5ms 타이머까지 섞여 "타이머가 15초 1개"라는 검사가 실패했습니다.
  - 조치: 인증 요청의 15초 타이머만 가짜로 보관하고, 그 밖의 타이머는 실제 타이머로 넘기도록 도우미를 바꿨습니다. 15초 제한 검증 내용은 그대로입니다.
- **T-2:**
  - 원인: 보험 로그인 테스트의 "절대 주소 요청 없음" 검사가 너무 넓었습니다. 기존 날씨 위젯(`IphoneHomeWidgets.tsx`·`TodayWeather.tsx`의 Open-Meteo 요청)이 렌더링 중에 호출하는 것까지 실패로 잡았습니다.
  - 조치: 검사를 다음과 같이 바꿨습니다. 농업 인증 외 요청은 기존 날씨 위젯 주소뿐이어야 하고, 그 요청에 모두 모의 fetch가 응답했어야 합니다.
  - 이 요청들도 실제 네트워크로 나가지 않았습니다.

## 5. 사용한 검증 방식과 한계

- **모듈 로딩:** 기존 테스트와 같이 vite `createServer` + `ssrLoadModule`로 실제 `src`의 TS/TSX를 불러옵니다. 운영 코드를 복사하거나 다시 구현하지 않았습니다.
- **모의 fetch:**
  - `globalThis.fetch`를 교체해 경로·메서드별 응답을 정합니다.
  - 응답에는 Node의 실제 `Response`를 사용합니다. 본문 대기·지연·중단 무시 응답은 직접 만든 Promise로 제어합니다.
  - 등록하지 않은 경로에는 599를 돌려주고 기록만 하므로, 어떤 요청도 실제 네트워크로 나가지 않습니다.
- **제어 타이머:** 15초 `setTimeout`만 가짜로 보관하고 테스트가 `fire(15000)`으로 직접 실행합니다. 실제 15초는 기다리지 않습니다.
- **DOM:**
  - jsdom 26.1.0 + `react-dom/client` + React `act`로 훅·화면·App을 실제로 렌더링합니다.
  - 입력은 `value` 설정 + input 이벤트, 제출은 `form.requestSubmit()`, 클릭은 MouseEvent로 사용자 동작을 흉내 냅니다.
  - `matchMedia`, `scrollTo`, `scrollIntoView`, `IntersectionObserver`, `ResizeObserver`는 동작 없는 대체물입니다.
- **한계:**
  - jsdom은 실제 브라우저가 아닙니다. CSS 적용·레이아웃은 확인하지 않았습니다.
  - 브라우저의 쿠키 전송, 금지 헤더 제거, `redirect: "error"`의 실제 동작은 확인하지 않았습니다. 모의 fetch에 전달된 옵션 값만 확인했습니다.
  - 서버 응답은 모두 테스트가 정한 가짜 값이며, 실제 farm-api의 응답 형식과 같다는 보장은 아닙니다.
  - vite 프록시는 설정 파일을 불러와 `target` 값과 `rewrite`·`configure` 함수를 직접 호출해 확인했습니다. 실제 프록시 연결은 하지 않았습니다.

## 6. 검증한 항목

### 6.1 인증 API 클라이언트 (`farmAuthApi.ts`)

- 모든 요청이 `/api/farm/auth/` 아래입니다. `credentials: "same-origin"`, `cache: "no-store"`, `redirect: "error"`, `Accept: application/json`, 중단 신호가 적용됩니다.
- 로그인 순서는 CSRF GET → login POST → `/me` GET이고, 로그아웃은 CSRF GET → logout POST입니다.
- 로그인 본문:
  - `URLSearchParams`로 `loginId`·`password` 두 키만 보내고, `Content-Type`은 `application/x-www-form-urlencoded;charset=UTF-8`입니다.
  - `loginId`는 앞뒤 공백·탭·줄바꿈만 제거합니다.
  - 비밀번호는 앞뒤 공백까지 입력 그대로입니다. `& + = % 공백 한글 / ? #`이 `%26 %2B %3D %25 + %ED%95%9C %2F %3F %23`으로 인코딩되고, 되돌리면 입력과 같습니다.
- CSRF 토큰:
  - 응답의 `headerName`(예: 임의 이름 `X-XSRF-CUSTOM`)으로 전달됩니다. `/me`에는 CSRF 헤더가 붙지 않습니다.
  - CSRF가 500·403·401, HTML, null·배열, 토큰 누락·빈 값·비문자열, 헤더 이름 누락, 통신 오류일 때는 로그인 POST를 보내지 않습니다.
  - 잘못된 헤더 이름(공백, 숫자 시작, 밑줄, 콜론, 빈 값, 줄바꿈, 비문자열)과 Cookie·Authorization·Host·Content-Type·Accept(대소문자 무관)를 거절합니다.
  - 그 밖의 브라우저 금지 헤더는 거절하지 못합니다 → **D-1**.
- login 204만으로는 성공하지 않습니다. 뒤이은 `/me`가 401이거나, 잘못된 회원이거나, 500이면 실패입니다.
- login 401·403·404·500·503·200 응답에서는 `/me`를 조회하지 않고, 상태별 안내 문구를 냅니다.
- 로그아웃:
  - 호출마다 CSRF를 새로 받아 그 토큰을 씁니다. 1차·2차 토큰이 서로 다른 것을 확인했습니다.
  - 204만 성공이고, 200·401·403·500·통신 오류는 실패입니다. CSRF 실패 시 POST가 없습니다.

### 6.2 `/me` 응답과 오류 처리

- 200 응답:
  - WORKER·EMPLOYER와 DOMESTIC·FOREIGN·null을 처리합니다. `nationalityType`이 생략되면 null입니다.
  - 추가 필드(전화번호·loginId 등)는 버리고 네 필드만 돌려줍니다. `Content-Type`에 charset이 붙어도 처리합니다.
- 401은 오류가 아니라 미로그인(null)입니다.
- 다음 응답은 거절합니다:
  - ID: 0, 음수, 소수, 문자열, 2^53, 누락
  - 이름: 빈 값, 공백만, 숫자, 누락
  - 역할: ADMIN, 소문자, 누락
  - 국적: 알 수 없는 값, 숫자
  - 본문: 배열, null, 문자열, 숫자
- HTML, `Content-Type` 없음, 깨진 JSON, 204·201·400 응답은 성공으로 처리하지 않습니다.
- 오류 안내: 403 「요청 확인에 실패」, 404 「연결 경로를 확인」, 500·502 「일시적으로」, 네트워크 실패 「농업 서버에 연결하지 못했어요」.
- 15초 제한:
  - 응답 헤더 대기 중 15초가 지나면 요청이 중단되고 연결 오류가 납니다. 그 전에는 끝나지 않습니다.
  - 본문(`json()`)을 읽는 중에도 타이머가 유지되고, 15초 뒤 실패합니다.
- 외부 `AbortSignal`:
  - 요청 중 중단은 AbortError이고, 본문 읽기 중 중단도 실패로 처리됩니다.
  - 이미 중단된 신호로 로그인·로그아웃을 부르면 POST가 없습니다.
- 정리:
  - 성공·HTTP 실패·통신 실패·401 모두 종료 후 15초 타이머가 0개입니다.
  - 외부 신호 리스너는 추가 1회·제거 1회이고, 종료 후 외부 중단이 끝난 요청에 전파되지 않습니다.
  - 로그인의 3개 요청 모두 타이머가 정리됩니다.
- API 모듈은 localStorage·sessionStorage·console을 사용하지 않습니다(접근 감시로 확인).

### 6.3 로그인 상태 훅 (`useFarmAuth.ts`, 실제 실행)

- 처음 렌더링 상태는 `checking`·`restore`입니다.
- `/me` 결과에 따라 바뀝니다: 200이면 `authenticated`(서버 회원), 401이면 `anonymous`, 500이면 `error`(안내 문구 포함).
- 오류 뒤 `refresh()`를 부르면 `checking`으로 바뀌었다가 `authenticated`로 복구됩니다.
- 15초 무응답이면 제어 타이머로 `error`(연결 안내)가 됩니다.
- 중복 호출 차단:
  - 복원 중에는 login·logout·refresh가 요청을 보내지 않고 각각 `null`·`false`·`undefined`를 돌려줍니다.
  - 로그인 중의 두 번째 login·logout·refresh도 무시됩니다. 끝난 뒤에는 다시 호출할 수 있습니다.
- 로그인:
  - 실패(401)하면 `anonymous`이고 member는 null, 오류 안내가 남습니다.
  - 성공하면 서버 `/me` 회원을 저장·반환하고 이전 오류를 지웁니다.
  - 204 뒤 `/me`가 401이면 인증하지 않습니다.
- 로그아웃:
  - 처리 중에도 회원이 유지됩니다.
  - 실패(500)하면 `authenticated`와 기존 회원을 유지하고 오류를 안내합니다.
  - 성공하면 `anonymous`가 되고 member는 null입니다.
- 언마운트:
  - 복원 중에 언마운트하면 요청이 중단되고, 늦은 200 응답 뒤에도 렌더가 없습니다.
  - 로그인 중에 언마운트하면 요청이 중단되고 결과는 `null`이며, 이후 렌더가 없습니다.
- StrictMode:
  - effect가 두 번 실행되어 `/me`가 2회 호출되고, 첫 요청은 중단됩니다.
  - 중단을 무시하고 늦게 도착한 첫 요청의 200이 최신 401 결과를 덮지 않습니다.
  - cleanup 뒤에도 operation이 남지 않아 로그인할 수 있고, 두 번째 요청이 200이면 정상 복원됩니다.
- 재마운트(새로고침 해당) 시 `/me`로 다시 복원됩니다.

### 6.4 로그인 화면 (`FarmLogin.tsx` + 실제 훅)

- 아이디·비밀번호의 초기값·defaultValue가 비어 있습니다. `worker.demo`·`farmer.demo`·`onday2026`이 화면에 없습니다.
- 비밀번호 입력은 `type=password`이고 autocomplete 값이 올바릅니다.
- 세션 확인 중에는 입력·제출·역할 버튼·회원가입이 잠깁니다. 「로그인 상태 확인 중…」과 상태 안내를 표시하고 `aria-busy`가 켜집니다. 확인이 끝나면 잠금이 풀립니다.
- 폼 제출이 실제 CSRF → login → `/me` 요청으로 이어지고, 서버 회원으로 `onSuccess`가 불립니다. loginId 공백 제거와 비밀번호 원문 전송을 확인했습니다.
- 로그인 처리 중:
  - 입력·제출·역할 버튼이 잠기고 「로그인 중…」을 표시합니다.
  - 다시 제출하거나 역할을 클릭해도 추가 요청이나 역할 변경이 없습니다.
- 실패 시 비밀번호를 비우고, 아이디는 유지하며, 오류를 `role=alert`로 표시합니다. `onSuccess`는 불리지 않습니다.
  - 확인한 실패: 401, 연결 장애, CSRF 403. `worker.demo/onday2026` 입력도 서버가 실패하면 통과하지 않습니다.
- 고용주 탭을 선택한 뒤 서버가 WORKER로 응답하면 `onSuccess`에 WORKER 회원이 전달됩니다(서버 역할 기준).
- workerOnly:
  - 역할 탭과 회원가입이 숨겨집니다.
  - 고용주 응답이면 `onSuccess`가 없고 「근로자 계정으로 로그인해 주세요.」를 표시합니다. 근로자 응답이면 `onSuccess`입니다.
- 세션 확인 오류(503)이면 「로그인 상태 다시 확인」이 보입니다. 누르면 `/me`를 다시 조회하는 동안 잠기고, 복구되면 버튼과 오류가 사라집니다.

### 6.5 App 연결 (`App.tsx` 전체 렌더링)

- 기존 localStorage 값만으로는 인증되지 않습니다. `/me`가 401이면 로그인 화면입니다.
  - 넣어 둔 값: `onday-farm-login=true`, `wonday-farm-member-id`, `onday-role`, `wonday-farm-members-v1`
- 고정 계정(`worker.demo/onday2026`)은 서버가 401이면 로그인 화면에 머뭅니다.
- 근로자 탭에서 고용주 계정으로 로그인하면 로그인 화면이 끝납니다. MY 프로필에는 「고용주 계정」과 서버 이름 「가상 고용주님」이 표시되고, 고정 이름(이온농장)으로 대체되지 않습니다.
- 재마운트(새로고침 해당) 시 `/me` 200으로 복원됩니다. 자격 증명을 다시 입력하지 않고(login 요청 없음), 이름·역할이 표시됩니다.
- 체험 급여 계좌는 서버 회원 ID 키로만 표시됩니다. 기존 역할 키(`근로자`)의 계좌는 표시되지 않습니다.
- 공고 소유자 ID:
  - `employerJobs`는 서버 회원 ID와 같은 공고만 반환합니다.
  - 빈 ID나 다른 ID로 `farmer.demo` 데모 공고를 대체하지 않습니다.
  - 이 항목만 함수 단위 확인이고, App이 `employerId = 서버 회원 ID`를 넘기는 부분은 소스에서 확인했습니다.
- 프로필 로그아웃:
  - CSRF → 서버 logout(토큰 헤더)으로 이어집니다.
  - 처리 중에는 버튼이 비활성이고 「로그아웃 중…」입니다. 강제로 다시 클릭해도 POST는 1회입니다.
  - 204면 로그인 화면으로 돌아갑니다.
- 로그아웃 실패(500)면 회원·프로필을 유지하고 `role=alert`로 오류를 안내하며, 버튼이 다시 활성화됩니다.
- 로그인 응답 대기 중 보험 앱으로 이동한 경우:
  - 늦은 로그인 성공 뒤에도 보험 화면이 유지됩니다.
  - 농업 앱을 다시 열면 서버가 확인한 대로 인증 상태입니다.
- 회원가입:
  - 준비 중 안내가 나오고 「회원가입 완료」가 비활성입니다.
  - 폼을 강제로 제출해도 가입 화면이 유지되고, 로컬 회원·로그인 플래그가 만들어지지 않으며, 농업 인증 요청도 없습니다.
- 보험 로그인:
  - 보험 MY 로그인의 기본 계정은 기존 `haru.demo`입니다.
  - 제출하면 기존처럼 `onday-ins-login=true`가 저장되고, 농업 인증 요청은 추가되지 않습니다.
  - 실제 보험 API는 호출하지 않았습니다. 렌더링 중 요청은 날씨 위젯뿐이며 모의 fetch가 응답했습니다.

### 6.6 개발 프록시 (`vite.config.ts`, 설정 함수 직접 확인)

- `/api/farm/auth/me`, `csrf`, `login`, `logout`이 각각 `/api/auth/...`로 바뀝니다.
  - 쿼리 안의 `/api/farm/`은 바꾸지 않고, `/api/farmer/...`처럼 `/api/farm` 다음이 `/`가 아닌 경로도 바꾸지 않습니다.
- `FARM_API_TARGET`이 없거나 빈 값이면 `http://127.0.0.1:8081`, `http://127.0.0.1:18081`로 설정하면 그 주소를 씁니다.
- 기존 보험 프록시 10개 경로가 유지됩니다.
  - 각 경로의 대상 `http://127.0.0.1:8080`과 `rewrite` 결과가 같습니다.
  - contracts의 `Location` 헤더 재작성도 같습니다.
  - 농업 경로와 겹치지 않고, 프록시 키는 농업 1개 + 보험 10개뿐입니다.

## 7. 발견 결함

| # | 심각도 | 요약 | 관련 파일 |
| --- | --- | --- | --- |
| D-1 | 낮음 | CSRF 응답의 헤더 이름이 브라우저 금지 요청 헤더(Origin·Referer·Content-Length·Connection·Set-Cookie·Proxy-*·Sec-*·Transfer-Encoding)여도 거절하지 않고 로그인 POST를 보냄 | `src/farmAuthApi.ts` `csrfHeaders()` 96~99행 |

- 재현 조건: 모의 CSRF 응답 `{"headerName":"Origin","token":"t"}`을 준 뒤 `loginFarm("user01","pw")`를 부릅니다.
- 기대값: CSRF 단계에서 거절하고 POST를 보내지 않습니다.
- 실제값: 8개 이름 모두 `POST /api/farm/auth/login`을 보냅니다.
- 자세한 내용과 수정 제안은 `FIX_REQUEST.md`에 있습니다.

### 7.1 결함은 아니지만 확인을 권하는 관찰

- **O-1:** workerOnly(보험에서 근로자 확인) 화면에서 고용주 계정으로 로그인하면, 화면은 안내만 하고 보험 흐름에 들어가지 않습니다. 하지만 서버 세션과 훅 상태는 고용주로 로그인된 채 남고, 이 화면에는 로그아웃 수단이 없습니다. 의도한 정책인지 확인을 권합니다. App 수준의 보험 복귀 흐름 실행은 아래 미검증 항목입니다.
- **O-2:** 본문을 읽다가 15초가 지나면 「응답을 읽지 못했어요」가 표시되고, 헤더를 기다리다 지나면 「연결하지 못했어요」가 표시됩니다. 두 경우 모두 실패로는 올바르게 처리됩니다.
- **O-3:** 기존 브라우저 저장 키(`onday-farm-login`, `wonday-farm-members-v1`, `wonday-farm-member-id`, `onday-role`)는 더 이상 읽지 않습니다. 다만 삭제하지 않아 브라우저에 남습니다. 문서의 "자동 이관하지 않음"과 일치합니다.
- **O-4:** 프록시 키 `/api/farm/`는 인증 경로뿐 아니라 `/api/farm/` 아래 모든 경로를 농업 서버 `/api/...`로 보냅니다. 문서의 배포 예시와 같은 범위입니다.

## 8. 미검증 항목

- **브라우저·보안 체인:**
  - 실제 브라우저의 세션 쿠키(FARMSESSION) 저장·전송, SameSite·HttpOnly 동작
  - 실제 CSRF 검증과 서버의 Security 체인, `redirect: "error"`의 실제 거절, 금지 헤더 제거
  - 위 항목은 단위 테스트로 검증하지 않았습니다.
- **서버·DB·Docker:** 실제 farm-api 응답 형식은 사용하지 않았고, 모든 응답은 모의 값입니다. 배포 프록시(Nginx 등)도 확인하지 않았습니다.
- **실제 Vite 프록시:** 실제 HTTP 전달과 `FARM_API_TARGET` 변경 후 개발 서버 재시작은 확인하지 않았고, 설정 함수만 검사했습니다.
- **보험 화면에서 농업 근로자 로그인을 거쳐 보험 가입으로 돌아가는 App 흐름**(`platformVisit`):
  - App 수준에서는 실행하지 않았습니다. 가입 단계와 연결 화면 진입 조작이 필요해 이번 범위에서 제외했습니다.
  - 화면 수준의 workerOnly 동작과 `handleFarmLoginSuccess`의 분기는 소스로만 확인했습니다.
- **타입 검사:** `tsc -b`는 프로젝트 전체가 되어 실행하지 않았습니다. ESLint는 변경 파일과 신규 테스트만 실행했습니다.
- **CSS·레이아웃·접근성:** 실제 렌더링은 확인하지 않았습니다(jsdom 한계).
- **CI·통합·E2E·커버리지:** 실행하지 않았습니다.

## 9. 수행하지 않은 작업

- 커밋, 푸시, PR 생성, 브랜치 전환, main 병합을 하지 않았습니다.
- 통합 테스트, E2E, 실제 브라우저 자동화, 실제 농업·보험 서버, 실제 DB, Docker를 쓰지 않았습니다.
- 실제 로그인 요청을 보내지 않았습니다. 모든 fetch는 모의 함수입니다.
- `.env`와 실제 비밀번호·암호화 키·토큰·쿠키를 읽거나 기록하지 않았습니다. 테스트 값은 모두 가상 값입니다.
- 운영 코드와 보험 기능의 동작·API·프록시를 수정하지 않았습니다.
- 작성자의 수동 확인(로그인 성공, 이름·역할, 새로고침 복원, 로그아웃)은 이 자동 테스트 결과와 별개입니다.
