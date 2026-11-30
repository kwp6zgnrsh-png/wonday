# React + TypeScript + Vite

This template provides a minimal setup to get React working in Vite with HMR and some ESLint rules.

Currently, two official plugins are available:

- [@vitejs/plugin-react](https://github.com/vitejs/vite-plugin-react/blob/main/packages/plugin-react) uses [Oxc](https://oxc.rs)
- [@vitejs/plugin-react-swc](https://github.com/vitejs/vite-plugin-react/blob/main/packages/plugin-react-swc) uses [SWC](https://swc.rs/)

## React Compiler

The React Compiler is not enabled on this template because of its impact on dev & build performances. To add it, see [this documentation](https://react.dev/learn/react-compiler/installation).

## Expanding the ESLint configuration

If you are developing a production application, we recommend updating the configuration to enable type-aware lint rules:

```js
export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      // Other configs...

      // Remove tseslint.configs.recommended and replace with this
      tseslint.configs.recommendedTypeChecked,
      // Alternatively, use this for stricter rules
      tseslint.configs.strictTypeChecked,
      // Optionally, add this for stylistic rules
      tseslint.configs.stylisticTypeChecked,

      // Other configs...
    ],
    languageOptions: {
      parserOptions: {
        project: ['./tsconfig.node.json', './tsconfig.app.json'],
        tsconfigRootDir: import.meta.dirname,
      },
      // other options...
    },
  },
])

```

You can also install [eslint-plugin-react-x](https://npmx.dev/package/eslint-plugin-react-x) and [eslint-plugin-react-dom](https://npmx.dev/package/eslint-plugin-react-dom) for React-specific lint rules:

```js
// eslint.config.js
import reactX from 'eslint-plugin-react-x'
import reactDom from 'eslint-plugin-react-dom'

export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      // Other configs...
      // Enable lint rules for React
      reactX.configs['recommended-typescript'],
      // Enable lint rules for React DOM
      reactDom.configs.recommended,
    ],
    languageOptions: {
      parserOptions: {
        project: ['./tsconfig.node.json', './tsconfig.app.json'],
        tsconfigRootDir: import.meta.dirname,
      },
      // other options...
    },
  },
])

```


## 농업 서버 로그인 연결

농업 로그인은 서버 세션·CSRF와 /me를 사용합니다. 개발 프록시는 /api/farm/...을 농업 서버의 /api/...으로 연결합니다.
기본 농업 서버는 http://127.0.0.1:8081이며 다른 포트는 FARM_API_TARGET 환경변수로 지정합니다.
기존 브라우저 체험 계정으로 인증하지 않습니다. 공고·지원·계좌 관리 화면의 서버 연결은 별도 단계입니다.
[실행·수동 확인·배포 프록시 안내](docs/farm-login-api.md)를 참고하세요.

농업 회원가입은 기존 단계별 입력·체험 문자 인증 화면을 유지하고 실제 가입 API에 JSON을 보냅니다.
선택 계좌를 함께 저장하며, 성공하면 아이디만 로그인 화면으로 넘깁니다. 자동 로그인은 하지 않습니다.
[회원가입 연결 안내](docs/farm-signup-api.md)를 참고하세요.

## 보험 서버 회원 인증 연결

보험 앱의 회원가입·로그인·로그인 상태 복원·로그아웃을 실제 보험 API로 연결합니다.

| 기능 | 웹 요청 | 처리 |
|---|---|---|
| 가입 | `POST /api/insurance/auth/signup` | 이름·아이디·비밀번호·내/외국인 구분 전송. 생성 후 로그인은 별도로 수행 |
| 로그인 | `GET /api/insurance/auth/csrf` → `POST /api/insurance/auth/login` → `GET /api/insurance/auth/me` | form-urlencoded 로그인 후 실제 세션 회원 확인 |
| 상태 복원 | `GET /api/insurance/auth/me` | 401은 미로그인, 서버 오류는 재확인 안내 |
| 로그아웃 | 새 CSRF 조회 → `POST /api/insurance/auth/logout` | 204 확인 후 화면 상태 초기화. 실패 시 회원 상태 유지 |

- 인증은 `INSURANCESESSION` 쿠키와 `/me` 응답을 사용합니다. 기존 `onday-ins-login`·체험 계정·표시 이름 저장값을 인증 근거로 사용하지 않습니다.
- 비밀번호·CSRF·회원 인증 상태는 웹 저장소에 쓰지 않습니다. MY와 홈의 이름은 서버 회원 응답을 사용합니다.
- 내국인 `DOMESTIC`, 외국인 `FOREIGN` 가입을 지원합니다. 관리자 계정은 고객용 MY 대신 근로자 계정 이용 안내를 표시합니다.
- 계약·청구·납입은 아직 시연 데이터입니다. 농업 계정 연동은 아래의 실제 보험 API를 사용합니다.
- 기존 농업 인증은 `/api/farm/auth`와 농업 서버 세션을 계속 사용합니다.

로컬 실행: 보험 서버를 실행한 뒤 `npm ci`, `npm run dev -- --host 127.0.0.1`을 실행합니다.
보험 서버 기본 주소는 `http://127.0.0.1:8080`이며 다른 주소는 `INSURANCE_API_TARGET` 환경변수로 지정할 수 있습니다. 이는 Vite 개발 프록시 설정이며 배포 서버에도 같은 경로의 역방향 프록시가 필요합니다.

검증: `npm test`, `npm run build`, `npm run lint`. 새 보험 테스트는 모의 HTTP 응답과 jsdom으로 인증 상태·UI 전환·중복 제출·오류·세션 복원을 확인합니다.

## 보험 상품 조회 연결

- 목록: `GET /api/insurance/products`, 상세: `GET /api/insurance/products/{productId}`. 기존 보험 개발 프록시를 사용하며 로그인 없이 조회합니다.
- 서버가 판매 중으로 반환한 상품만 표시합니다. 빈 목록·조회 오류·판매 종료(404)·로딩을 구분하고 오류 시 재시도를 제공합니다. 시연 상품을 대신 넣지 않습니다.
- 상세를 열 때마다 상품 ID로 재조회하여 최신 이름·약관·버전·판매 기간·작업군을 표시합니다. 판매 시각은 GMT+9로 표시하며 약관은 HTML 실행 없이 일반 텍스트로 렌더링합니다.
- `premiumTerms`에 정수 `amount`와 `currency: "KRW"`가 있는 경우만 원화 금액을 표시합니다. 다른 구조는 약관 확인으로 안내하며 납입 주기·보장 기간·지급률을 추정하지 않습니다. 세부 규칙 JSON의 계산·해석은 후속 규격 확정 범위입니다.
- 조회에는 15초 시간 제한과 `AbortController`를 적용합니다. 다른 앱·메뉴 이동이나 상세 닫기 후 도착한 응답은 화면을 바꾸지 않습니다.
- 상세 확인 후의 **상품 가입하기**는 실제 농업 계정 연동 단계로 이어집니다. 이후 계약 생성·결제는 아직 시연 화면입니다.

코드: `insuranceProductApi.ts`(응답 타입·HTTP 검증), `useInsuranceProductQuery.ts`(조회 상태·재시도·중단), `InsuranceProducts.tsx`(목록), `InsuranceProductDetail.tsx`(상세).
검증: `npm test`, `npm run build`, `npm run lint`. 상품 테스트는 실제 서버 계약에 맞춘 모의 HTTP 응답과 jsdom을 사용합니다. DB 스키마 변경이나 상품 초기 데이터 생성은 하지 않습니다.

## 농업 계정 연동·본인 확인 연결

- MY와 상품 가입 첫 단계에서 `GET /api/insurance/platform/link`로 서버의 연동·동의 상태를 조회합니다. 근로자 보험 세션만 사용하며 농업 앱 로그인은 연동의 근거로 사용하지 않습니다.
- 미연동·재동의 대상은 서버의 `requiredConsentVersion`에 동의하고 이름·전화번호·내외국인 구분·등록번호를 입력합니다. 보험 CSRF 조회 후 `POST /api/insurance/platform/link`로 전송합니다. 농업 서버 인증 토큰은 프론트에서 사용하지 않습니다.
- 등록번호는 제출 즉시 입력창에서 지우며 브라우저 저장소·부모 상태·로그에 남기지 않습니다. 서버 오류의 `message`를 노출하지 않고 고정 코드별 안내를 표시합니다.
- `CONSENT_VERSION_MISMATCH`는 이전 동의 버전 재제출을 막고 GET 재조회·명시적 재동의를 요구합니다. 오류·시간 초과 후 상태 재조회로 저장 여부를 확인할 수 있으며 자동 POST 재시도는 하지 않습니다.
- 기존 브라우저 연동 플래그와 타이머 기반 확인·간편 인증 체험을 제거했습니다. 실제 확인·현재 동의가 완료되어야 가입의 다음 단계로 이동하며 자동 입력은 동의·본인 확인을 수행하지 않습니다.
- 요청은 중복 제출을 차단하고 15초 시간 제한·화면 종료 시 중단을 적용합니다. 늦은 응답은 다른 앱·새 화면·다른 회원의 상태를 바꾸지 않습니다.
- 실제 계약 생성·급여계좌 조회·리워드 확인·철회는 이번 연결 범위에 포함하지 않습니다. 백엔드와 DB 스키마는 변경하지 않습니다.

주요 코드: `insurancePlatformLinkApi.ts`(요청·응답·오류 코드), `useInsurancePlatformLink.ts`(조회·제출·취소), `InsurancePlatformLink.tsx`(동의·내외국인 본인정보 입력).
검증: `npm test`, `npm run build`, `npm run lint`. 프론트 검증은 모의 HTTP 응답과 jsdom을 사용하며 실제 농업 서버와의 통신 검증은 별도입니다.


## 농업 공고 목록·상세 연결

근로자 홈·일자리 화면은 `/api/farm/job-postings` 목록·상세를 사용한다. 서버 검색과 실제 지원 접수 연결은 후속 범위다. [공고 조회 연결·직접 확인 순서](docs/farm-job-list-api.md)와 [합의한 서버 검색 기준](docs/farm-job-search-policy.md)을 참고한다.
