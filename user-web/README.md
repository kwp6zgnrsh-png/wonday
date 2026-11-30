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
- 계약·농업 계정 연동·청구·납입은 아직 시연 데이터입니다. 해당 API 연결은 다음 기능 단위로 진행합니다.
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
- 상세 확인 후의 **상품 가입하기**는 기존 시연 가입 화면으로 이어집니다. 실제 계약 생성·결제 API는 아직 연결하지 않았습니다.

코드: `insuranceProductApi.ts`(응답 타입·HTTP 검증), `useInsuranceProductQuery.ts`(조회 상태·재시도·중단), `InsuranceProducts.tsx`(목록), `InsuranceProductDetail.tsx`(상세).
검증: `npm test`, `npm run build`, `npm run lint`. 상품 테스트는 실제 서버 계약에 맞춘 모의 HTTP 응답과 jsdom을 사용합니다. DB 스키마 변경이나 상품 초기 데이터 생성은 하지 않습니다.
