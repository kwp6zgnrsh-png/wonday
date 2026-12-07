# User Web

## 소스 디렉터리

`src` 최상위에는 `main.tsx` 진입점만 두고, 앱 구성과 기능 도메인을 구분합니다.

```text
src/
  main.tsx
  app/                  # App, 전체 화면 구성·가이드, 아이폰 홈 UI
  domains/
    farm/               # 농업 일자리·지원·근무·급여계좌
      api/
      assets/
      components/
      hooks/
      model/
      styles/
    insurance/          # 보험 인증·상품·가입·계약·청구·납부
      api/
      components/
      hooks/
      model/
    banking/            # WON뱅킹·WON글로벌·꿀머니·뱅킹 내 일자리
    weather/            # 날씨 화면·경기 지역 좌표
  shared/
    assets/             # 공용 글꼴·브랜드 이미지
    components/         # 공용 SMS·계좌 체험 인증
    styles/             # 전역 스타일
```

새 기능은 해당 도메인에 추가합니다. `api`는 서버 통신, `hooks`는 React 상태·조회 훅, `model`은 타입·데이터·표시 및 검증 로직, `components`는 화면 UI를 담습니다. 도메인 전용 이미지는 해당 도메인의 `assets`에 둡니다.

뱅킹 화면은 iframe 없이 `domains/banking`에서 직접 렌더링합니다. 테스트의 `/src/...` 모듈 경로와 이미지·CSS 참조도 이 구조를 사용합니다.

뱅킹 공통 컴포넌트·거래 내역·체험 데이터도 `src/domains/banking`에서 관리합니다. 기존 `vendor/won-banking-web`과 루트의 독립 `won-banking-web`은 제거했습니다. 뱅킹 화면은 `user-web`의 빌드·배포에 포함됩니다. 화면별 파일과 통합 기준은 [뱅킹 관리 안내](src/domains/banking/README.md)를 참고하세요.

## 실행과 검증

- 개발 서버: `npm run dev`
- 타입 검사 및 배포 빌드: `npm run build`
- 테스트: `npm test`
- 브라우저 회귀 테스트: `npx playwright install chromium` 후 `npm run test:browser`

브라우저 테스트는 360px·390px 모바일 화면의 꿀머니 마지막 항목·하단 시트와 PIN 입력 중 내부 키보드 조작·외부 툴바 Enter 동작을 확인합니다. Windows에 설치된 Chrome을 사용하려면 `PLAYWRIGHT_CHROME_PATH` 환경변수에 실행 파일의 절대 경로를 지정할 수 있습니다.

## Vite 참고

## 변경 결과 조회·사유 보완 연결

고용주 지원자 상세와 근로자 내 지원 상세에서 최신 취소·조기 종료 기록을 조회합니다. 고용주는 사유·기상 세부 사유·설명만 전체 교체하며 CSRF·변경 버전·409·결과 미확정·계정 변경 시 정보 숨김을 처리합니다. [처리 흐름과 검증 범위](docs/farm-change-reason-api.md)를 참고하세요.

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
| 로그인 | `GET /api/insurance/auth/csrf` → `POST /api/insurance/auth/login` → `GET /api/insurance/auth/me` | JSON 문자열 `loginId`·`password`와 CSRF 헤더로 로그인 후 실제 세션 회원 확인 |
| 상태 복원 | `GET /api/insurance/auth/me` | 401은 미로그인, 서버 오류는 재확인 안내 |
| 로그아웃 | 새 CSRF 조회 → `POST /api/insurance/auth/logout` | 204 확인 후 화면 상태 초기화. 실패 시 회원 상태 유지 |

- 인증은 `INSURANCESESSION` 쿠키와 `/me` 응답을 사용합니다. 기존 `onday-ins-login`·체험 계정·표시 이름 저장값을 인증 근거로 사용하지 않습니다.
- 비밀번호·CSRF·회원 인증 상태는 웹 저장소에 쓰지 않습니다. MY와 홈의 이름은 서버 회원 응답을 사용합니다.
- 계약·농업 연동·가입·리워드 요청에서 401이 확인되면 앱 인증과 이전 회원 문맥을 비우고 보험 로그인 화면으로 자동 전환합니다. 오류 본문이 늦어져도 401은 즉시 처리하며, 일반 서버 오류나 CSRF·권한 오류를 만료로 간주하지 않습니다. 취소된 이전 화면의 늦은 응답은 전환을 일으키지 않습니다.
- 가입 최종 단계의 상품·농업 연동 조회는 독립적으로 처리합니다. 상품 조회가 먼저 404·503으로 실패해도 연동 확인을 계속하고, 뒤이어 401이 오면 MY 로그인으로 전환합니다. 연동이 정상이면 상품 오류·재조회 안내를 유지하며, 화면 이탈 시 두 조회를 모두 취소합니다.
- 보험 서버는 세션 timeout을 따로 지정하지 않아 현재 Spring Boot 기본 30분(마지막 세션 사용 후)을 사용합니다. 배포 환경의 `SERVER_SERVLET_SESSION_TIMEOUT` 등으로 덮어쓸 수 있으며, 프론트는 고정 30분 타이머 대신 서버의 만료 응답으로 판단합니다.
- 내국인 `DOMESTIC`, 외국인 `FOREIGN` 가입을 지원합니다. 관리자 계정은 고객용 MY 대신 근로자 계정 이용 안내를 표시합니다.
- 농업 계정 연동·보험 가입·MY 계약 조회·보상 목록과 상세는 실제 보험 API를 사용합니다. 보험료 납입은 시연 데이터입니다.
- 기존 농업 인증은 `/api/farm/auth`와 농업 서버 세션을 계속 사용합니다.

로컬 실행: 보험 서버를 실행한 뒤 `npm ci`, `npm run dev -- --host 127.0.0.1`을 실행합니다.
보험 서버 기본 주소는 `http://127.0.0.1:8080`이며 다른 주소는 `INSURANCE_API_TARGET` 환경변수로 지정할 수 있습니다. 이는 Vite 개발 프록시 설정이며 배포 서버에도 같은 경로의 역방향 프록시가 필요합니다.

검증: `npm test`, `npm run build`, `npm run lint`. 새 보험 테스트는 모의 HTTP 응답과 jsdom으로 인증 상태·UI 전환·중복 제출·오류·세션 복원을 확인합니다.

## 보험 상품 조회 연결

- 목록: `GET /api/insurance/products`, 상세: `GET /api/insurance/products/{productId}`. 기존 보험 개발 프록시를 사용하며 로그인 없이 조회합니다.
- 서버가 판매 중으로 반환한 상품만 표시합니다. 빈 목록·조회 오류·판매 종료(404)·로딩을 구분하고 오류 시 재시도를 제공합니다. 시연 상품을 대신 넣지 않습니다.
- 상세를 열 때마다 상품 ID로 재조회하여 최신 이름·약관·버전·판매 기간·작업군을 표시합니다. 판매 시각은 GMT+9로 표시하며 약관은 HTML 실행 없이 일반 텍스트로 렌더링합니다.
- `premiumTerms.status=PENDING_PRICING`은 ‘산정 중’, 정수 `amount`와 `currency: "KRW"`가 있는 확정 금액은 원화로 표시합니다. 다른 구조는 약관 확인으로 안내합니다. 상품 요약의 `coveragePeriod=P1Y`와 상세의 `windowRule.coveragePeriod`가 일치해야 하며 단기·기간 누락 응답으로 연간 가입 화면을 열지 않습니다. 가입 안내는 서버가 판매 버전에서 반환한 기간을 사용합니다.
- 현재 개인정보 동의서 초안은 `farm-platform-v3-draft`로 제출합니다. 이전 v2 선택은 새 가입 동의로 재사용하지 않으며, MY의 기존 저장 기록 조회에서는 원래 버전과 선택값을 그대로 표시합니다. 실제 농업 계정 연동 동의 버전과는 별도입니다.
- 조회에는 15초 시간 제한과 `AbortController`를 적용합니다. 다른 앱·메뉴 이동이나 상세 닫기 후 도착한 응답은 화면을 바꾸지 않습니다.
- 상세 확인 후의 **상품 가입하기**는 실제 농업 계정 연동·약관 확인·계약 생성으로 이어집니다. 보험료 결제는 연결하지 않았습니다.

코드: `insuranceProductApi.ts`(응답 타입·HTTP 검증), `useInsuranceProductQuery.ts`(조회 상태·재시도·중단), `InsuranceProducts.tsx`(목록), `InsuranceProductDetail.tsx`(상세).
검증: `npm test`, `npm run build`, `npm run lint`. 상품 테스트는 실제 서버 계약에 맞춘 모의 HTTP 응답과 jsdom을 사용합니다. DB 스키마 변경이나 상품 초기 데이터 생성은 하지 않습니다.

## 농업 계정 연동·본인 확인 연결

- MY와 상품 가입 첫 단계에서 `GET /api/insurance/platform/link`로 서버의 연동·동의 상태를 조회합니다. 근로자 보험 세션만 사용하며 농업 앱 로그인은 연동의 근거로 사용하지 않습니다.
- 서버는 현재 연동 동의서의 `version/status/title/text`를 `consentDocument`로 함께 반환합니다. 실제 연동에는 이 문서를 표시하고 동의한 버전을 제출합니다. 문서가 없거나 요구 버전과 다르면 초안으로 대체하지 않고 재조회를 안내합니다. 회원가입에서 확인하는 초안과 기존 연동의 저장 버전·시각은 유지합니다.
- 미연동·재동의 대상은 서버의 `requiredConsentVersion`에 동의하고 이름·전화번호·내외국인 구분·등록번호를 입력합니다. 보험 CSRF 조회 후 `POST /api/insurance/platform/link`로 전송합니다. 농업 서버 인증 토큰은 프론트에서 사용하지 않습니다.
- 등록번호는 제출 즉시 입력창에서 지우며 브라우저 저장소·부모 상태·로그에 남기지 않습니다. 서버 오류의 `message`를 노출하지 않고 고정 코드별 안내를 표시합니다.
- `CONSENT_VERSION_MISMATCH`는 이전 동의 버전 재제출을 막고 GET 재조회·명시적 재동의를 요구합니다. 오류·시간 초과 후 상태 재조회로 저장 여부를 확인할 수 있으며 자동 POST 재시도는 하지 않습니다.
- 현재 버전에 동의한 기존 연결의 약관 자세히 보기는 열람 모드로 표시합니다. 동의 입력·검증 없이 하단 닫기/상단 닫기/Escape로 닫으며 연동 POST를 보내지 않습니다. 신규 연결·재동의와 회원가입용 초안에는 기존 동의 확인을 유지합니다.
- 기존 브라우저 연동 플래그와 타이머 기반 확인·간편 인증 체험을 제거했습니다. 실제 확인·현재 동의가 완료되어야 가입의 다음 단계로 이동하며 자동 입력은 동의·본인 확인을 수행하지 않습니다.
- 요청은 중복 제출을 차단하고 15초 시간 제한·화면 종료 시 중단을 적용합니다. 늦은 응답은 다른 앱·새 화면·다른 회원의 상태를 바꾸지 않습니다.
- 급여계좌 리워드 대상 확인은 아래 MY 연결을 사용합니다. 철회는 후속 범위입니다. 실제 계약 생성은 아래 가입 연결을 사용합니다. 연동 동의서 응답을 함께 제공하며 DB 스키마는 변경하지 않습니다.

주요 코드: `insurancePlatformLinkApi.ts`(요청·응답·오류 코드), `useInsurancePlatformLink.ts`(조회·제출·취소), `InsurancePlatformLink.tsx`(동의·내외국인 본인정보 입력).
검증: `npm test`, `npm run build`, `npm run lint`. 프론트 검증은 모의 HTTP 응답과 jsdom을 사용하며 실제 농업 서버와의 통신 검증은 별도입니다.

## 농업 공고 목록·상세 연결

근로자 홈·일자리 화면은 `/api/farm/job-postings` 목록·상세를 사용한다. 선택한 날짜는 APP-02 지원 API로 접수하며 CSRF·요청 키·조건 버전을 자동 처리한다. [실제 지원 연결·직접 확인 순서](docs/farm-apply-api.md)를 참고한다. 지역·품목·작업군·날짜·시간을 서버 검색에 적용한다. 검색 API는 검색어(q)를 지원하지만 현재 근로자 서버 검색 화면에는 검색어 입력란이 없다. [서버 검색·지역 보완 계약](docs/farm-job-server-search-api.md)을 참고한다. [공고 조회 연결·직접 확인 순서](docs/farm-job-list-api.md)와 [합의한 서버 검색 기준](docs/farm-job-search-policy.md)을 참고한다.

## 실제 보험 가입·MY 계약 조회

- 가입 흐름은 **연동 동의 → 본인 확인 완료 → 상품 약관·보험 가입**입니다. 타이머로 동의·본인정보를 자동 입력하거나 모의 계약을 생성하지 않습니다.
- 최종 단계에서 상품 상세와 농업 연동 상태를 다시 조회합니다. 최신 약관에 명시적으로 동의하고 이름·전화번호·등록번호를 재입력합니다. 이전 연동의 등록번호를 보관·자동 입력하지 않습니다.
- 보험 CSRF 조회 후 `POST /api/insurance/contracts`에 `productVersionId`, `termsAccepted`, `platformConsentAccepted`, `consentVersion`, `identity`를 보냅니다. 동의 버전은 최종 화면에서 확인한 `requiredConsentVersion`입니다. 보험 회원 ID·보험료·임의 보장 기간·지급 정보는 보내지 않습니다.
- 서버는 동의 버전을 원격 확인 전과 저장 트랜잭션 안에서 확인합니다. `409 CONSENT_VERSION_MISMATCH`이면 최신 상품·연동 상태를 다시 조회하고 체크 해제된 양식에서 새 버전에 직접 동의받습니다. 기존 연결의 동의 갱신도 같은 가입 트랜잭션에서 처리합니다.
- 201 응답의 계약 ID·상품 버전·보장 시각·상태를 확인한 후에만 가입 완료를 표시합니다. 보장 기간은 서버의 한국 시간 기준 1년 규칙과 응답값을 사용하며 30일·9,900원 예시 계약을 만들지 않습니다.
- MY와 홈 가입 건수는 `GET /api/insurance/contracts`로 현재 회원의 실제 계약을 조회합니다. 홈에 진입할 때 다시 조회하고 회원 변경 시 이전 조회를 폐기합니다. 조회 중·실패·0건을 구분하며 브라우저 모의 계약 수를 사용하지 않습니다. MY는 계약 번호·상품명·상태·GMT+9 보장 기간·가입 당시 약관을 표시합니다.
- 중복 제출·화면 종료 후 늦은 응답을 차단합니다. 등록번호는 제출 즉시 입력창에서 지우며 브라우저 저장소·부모 상태·로그에 남기지 않습니다.
- 400·정보 불일치 등 확정된 거부는 재입력·재동의 후 재시도합니다. 동의 버전 불일치를 제외한 409나 응답 시간 초과·서버 오류·잘못된 성공 응답은 계약 목록을 먼저 확인하게 하며 POST를 자동 재전송하지 않습니다. 로그인 만료 시 세션 재확인을 제공합니다.
- 보험료 결제·리워드 적용은 후속 범위입니다. 납입 시연과 실제 계약 생성을 구분하며, 보상 조회 연결은 아래를 참고하세요.

주요 코드: `insuranceContractApi.ts`(요청·응답 검증), `useInsuranceContractEnrollment.ts`(가입 제출·중복 및 미확정 결과 처리), `InsuranceEnrollment.tsx`(약관·본인정보 입력), `InsuranceContractList.tsx`(MY 계약 조회).
검증: `npm test`, `npm run build`, `npm run lint`는 모의 HTTP 응답·jsdom 기반입니다. 서버의 동의 버전 검증·롤백은 보험 API 테스트로 검증하며 DB 스키마 변경은 없습니다.

## 보상 목록·상세와 홈 진행 중 건수

- `GET /api/insurance/claims`로 현재 보험 회원의 목록을 조회합니다. 홈과 청구현황은 같은 조회 훅과 상태 분류를 사용하며 화면 진입마다 새로 조회합니다.
- 진행 중은 `REVIEWING`(심사 중)·`APPROVED`(승인·지급 대기)입니다. `PAID`·`REJECTED`는 각각 지급 완료·미지급으로 표시합니다. 미지원 상태는 상태 확인 필요로 분리하고 홈에도 확인이 필요한 건수를 표시합니다.
- 접수를 펼칠 때만 `GET /api/insurance/claims/{claimId}`로 상세를 조회합니다. 접수 근거, 접수 당시 근무 약정, 저장된 선정 관측소를 표시합니다. 날짜·시간은 GMT+9로 표시하며 위험지수·지급액을 임의 생성하지 않습니다.
- 관측소가 `null`이면 선정 결과 확인 대기로 안내합니다. 고객 상세의 `weatherStation`은 본인 접수 확인 후 조회하며 GET으로 관측소를 새로 선정하지 않습니다.
- 조회 중·실패·빈 목록·0건을 구분하고 수동 재조회·로그인 확인을 제공합니다. 15초 제한은 응답과 본문 읽기까지 적용합니다. 화면·접수·회원 변경 시 이전 요청을 취소하고 늦은 응답을 무시합니다.
- 보상 데이터는 브라우저 저장소에 저장하지 않으며 기존 `onday-claims-v3` 모의 내역을 읽거나 갱신하지 않습니다. 모의 접수·보완 자료 저장을 제거했습니다. 직접 접수는 준비 안내만 제공하며 실제 접수 생성 API는 호출하지 않습니다.
- 농업 취소 근무는 서버가 GMT+9 기준 매일 18시에 자동 접수 조건을 확인합니다. 대상 취소 시점은 근무 전날 00:00부터 근무 시작 직전까지입니다.

주요 코드: `insuranceClaimApi.ts`(응답 검증), `useInsuranceClaims.ts`(회원·화면별 조회 수명), `insuranceClaimPresentation.ts`(공통 상태 분류), `InsuranceClaimList.tsx`·`InsuranceClaimDetail.tsx`(화면), `InsuranceClaimCount.tsx`(홈 건수).
검증: 프론트 모의 HTTP 응답·jsdom 테스트와 빌드·lint, 보험 서버의 보상 API·소유권·관측소 조회 테스트. 실제 보험·농업 서버 간 통신 검증은 별도이며 DB 스키마 변경은 없습니다.

## MY 급여계좌 리워드 대상 확인

- 농업 계정 연결을 확인한 근로자에게 **리워드 대상 확인** 버튼을 제공합니다. MY 진입 시 자동 확인하거나 과거 판정 목록을 조회하지 않습니다.
- 버튼 클릭 시 보험 CSRF 조회 후 `POST /api/insurance/rewards/salary-account/checks`를 호출합니다. 세션 쿠키와 `Idempotency-Key: <UUID>`만 사용하며 회원 ID·계좌번호·혜택 금액을 보내지 않습니다.
- 은행 등록 여부와 대상 판정은 같은 응답을 표시합니다. 별도 급여계좌 GET과 판정 이력 GET은 호출하지 않습니다. 서버의 기존 판정 기록 기능은 유지합니다.
- `ELIGIBLE`은 대상, `INELIGIBLE`은 비대상, `UNAVAILABLE`은 확인 불가로 구분합니다. 등록 은행과 GMT+9 확인 시각을 표시하며 등록 은행·사유·판정이 모순된 응답은 성공으로 표시하지 않습니다. 지원하는 판정 규칙은 `salary-woori-v1`입니다.
- 결과는 확인 시각 기준입니다. 리워드 종류·금액·보험료 할인·지급을 적용하지 않으며 전체 이력 화면도 이번 범위에 포함하지 않습니다.
- 중복 클릭과 늦은 응답을 차단합니다. 정상 응답 후 새 확인은 새 UUID를 사용하고, 통신 실패·시간 초과 등 결과 미확정 요청은 사용자가 **요청 결과 다시 확인**을 누르면 같은 UUID로 복구합니다. POST 자동 재시도는 하지 않습니다.
- 인증 오류는 로그인 확인, 연결 오류는 연동 상태 재조회로 안내합니다. 회원·화면·농업 연결 변경 시 요청을 취소하고 이전 결과·요청 키를 폐기합니다. 판정 결과나 요청 키를 브라우저 저장소에 보관하지 않습니다.

주요 코드: `insuranceSalaryRewardApi.ts`(기존 API 호출·응답 검증), `useSalaryRewardCheck.ts`(확인 요청 수명·중복 및 결과 미확정 처리), `InsuranceSalaryReward.tsx`(대상 여부·은행·확인 시각).
검증: 모의 HTTP 응답·jsdom 테스트와 프론트 빌드·lint. 백엔드·DB 스키마·환경 설정은 변경하지 않으며 실제 농업 서버 통신 검증은 별도입니다.

## 실제 지원 후 보험 안내

실제 APP-02 접수 성공(201·200) 뒤 농업 본인 세션으로 보험 가입 상태를 확인합니다. 가입자는 기존 보험 안내 창을 생략하고, 미가입자에게만 표시합니다. 연결 필요·조회 실패는 미가입과 구분하며 접수 성공 결과를 유지합니다. 서버 전용 토큰과 확인 방법은 [보험 안내 연결 문서](../farm-api/docs/farm-insurance-guide.md)를 참고합니다.

## 근로자 급여 계좌 관리 연결

MY의 급여 수령 계좌는 기존 농업 계좌 API로 조회·등록·교체·해제합니다. 마스킹·CSRF·조회 버전·409·처리 결과 미확정 상태를 구분하며, 실제 은행 인증이나 송금을 실행하지 않습니다. [설정·처리 흐름·확인 방법](docs/farm-salary-account-api.md)을 참고합니다.

## 실제 내 지원 목록·상세·과거 회차

홈·MY의 날짜별 현재 회차 전체 건수와 내 근무·MY 목록을 APP-04에 연결했습니다. 전체 기간·상태·근무일 검색·서버 커서·조건 비교·약정·과거 회차를 조회합니다. 선정 전 지원 취소와 최신 조건 재확인은 내 근무의 지원 상세에서 별도 확인 절차를 거쳐 처리합니다. [조회·조건 비교·직접 확인 순서](docs/farm-app-history-api.md), [지원 취소](docs/farm-application-withdrawal-api.md), [조건 재확인](docs/farm-condition-confirmation-api.md)을 참고합니다.

## 고용주 홈·내 공고 실제 조회

고용주 홈·내 공고·상세·MY 집계를 기존 본인 공고 API에 연결했습니다. 시작 전 OPEN 날짜가 있는 공고를 모집 중으로 보고, 지원자와 현재 회차 지원 대기는 각 범위에서 같은 사람을 한 명으로 집계합니다. [조회 흐름·실행·직접 확인 순서](docs/farm-employer-jobs-api.md)를 참고합니다.

## 실제 공고 등록과 작업장 위치 선택

고용주 공고 등록을 기존 농업 API에 연결하고 카카오 주소 검색·지도 핀 확정 좌표를 함께 저장합니다. 경력·복리후생·교통 안내는 작업 내용에 포함합니다. [키 설정·처리 흐름·버튼별 확인 순서](docs/farm-job-create-api.md)를 참고합니다. 등록 후 본인 공고 조회로 이동할 수 있으며, 실제 지도에는 별도 JavaScript 키·도메인 등록이 필요합니다.

## 고용주 날짜별 지원자 조회 연결

내 공고·공고 상세에서 날짜를 골라 현재 회차 지원자 목록·필터·상세 조건 비교·연락처를 실제 WORK-01 API로 조회합니다. 같은 공고의 날짜별 지원을 사람별로 묶는 보기와 지원자 한 명씩 선정하는 기능도 연결했습니다. [날짜별 조회·권한](docs/farm-applicants-api.md), [지원자별 보기](docs/farm-posting-applicants-api.md), [선정 처리](docs/farm-selection-api.md)를 참고합니다.

## 근로자 최신 조건 재확인 연결

내 지원 상세의 조건 비교 아래에서 최신 조건을 명시적으로 확인합니다. CSRF·조건 버전·409·미확정 결과 재확인을 처리하며 선정이나 자리 확보로 표시하지 않습니다. [처리 흐름·실행·검증 범위](docs/farm-condition-confirmation-api.md)를 참고하세요.

## 고용주 지원자 선정 연결

날짜별 지원자 상세에서 한 명씩 선정하고 확인창·CSRF·조건 버전·결과 미확정을 처리합니다. [처리 흐름과 검증 범위](docs/farm-selection-api.md)를 참고하세요.

## 공고 등록 작업군 단일 선택

신규 등록은 작업형태 선택을 제거하고 작업군 6개만 선택합니다. 기존 공고·조건 이력·약정의 작업형태 값은 보존하며 새 기록은 null을 사용합니다. V17 DB 변경과 서버·보험 수신 호환을 포함합니다. [요청·보존·배포·검증 범위](docs/farm-work-group-only-api.md)를 참고하세요.

## 날짜별 일반 모집 마감 연결

고용주 공고 상세의 날짜별 모집 현황에서 최신 명단을 확인하고 모집을 마감합니다. 확정 근무는 유지하며 대기 지원만 미선정으로 정리합니다. CSRF·요청 키·명단 확인값·결과 미확정 재확인을 처리합니다. [처리 흐름·실행·확인 방법](docs/farm-recruitment-close-api.md)을 참고하세요.

## 개인별 조기 종료 기록 연결

고용주 지원자 상세의 약정 아래에서 실제 종료 시각과 사유를 기록합니다. 약정 시간대 변환·CSRF·동일 내용 재확인·미확정 보존·계정 변경 시 정보 숨김을 처리하며, 입력 기한 초과는 문의를 안내합니다. [처리 흐름·실행·검증 범위](docs/farm-early-end-api.md)를 참고하세요.

## 시작 전 개인별 확정 근무 취소 연결

고용주 지원자 상세의 약정 조건 아래에서 한 사람의 근무를 취소합니다. 최신 약정 확인·사유 입력·CSRF·동일 내용 재확인·결과 미확정·계정 변경 시 정보 숨김을 처리하며 다른 근로자와 모집 상태는 유지합니다. [처리 흐름·실행·검증 범위](docs/farm-work-cancellation-api.md)를 참고하세요.

## 날짜 전체 작업 취소 연결

고용주 공고 상세의 날짜별 모집 현황에서 CHANGE-05 날짜 전체 취소 API를 사용합니다. 사전 명단·사유 확인, CSRF·요청 키 자동 처리, 명단 충돌·미확정 재확인·계정 변경 시 정보 숨김을 처리합니다. 모집 마감과 달리 확정 근무까지 취소합니다. [처리 흐름·로컬 확인·검증 범위](docs/farm-cancel-all-api.md)를 참고하세요.

## 날짜·근무시간·휴게 수정 연결

고용주 날짜별 모집 현황에서 시작 전 일정의 날짜·근무시간·휴게를 수정합니다. 변경 후 시작도 서버 현재보다 미래여야 하며, CSRF·조건 버전·충돌 비교·초안·미확정 결과·계정 변경 시 정보 숨김을 처리합니다. [입력·서버 정책·복구·검증 범위](docs/farm-schedule-update-api.md)를 참고하세요.

## 고용주 개인별 근무 완료 연결

날짜별 지원자 상세의 약정 아래에서 기존 근무 완료 API를 사용합니다. 최신 약정 확인·CSRF·동일 근무 재요청·결과 미확정·계정 변경 시 정보 숨김을 처리하며 실제 급여 이체는 진행하지 않습니다. [파일 흐름·복구 기준·검증 범위](docs/farm-work-completion-api.md)를 참고하세요.

## 기존 공고 작업군 수정 연결

고용주 공고 상세에서 작업군 6개 중 하나로 공고 전체 작업군을 수정합니다. 전체 일정 버전·CSRF·충돌 비교·초안·미확정 복구·계정 변경 시 정보 숨김을 처리하고 기존 약정과 모집 상태를 보존합니다. [처리 흐름·복구·검증 범위](docs/farm-work-group-update-api.md)를 참고하세요.

## 선정 전 지원 취소 연결

근로자 내 지원 상세에서 현재 회차의 선정 전 지원을 취소합니다. 서버 시점·본인 소유·CSRF·동일 결과 재확인·미확정 보존을 처리하며 재지원은 새 회차로 남깁니다. [처리 흐름과 검증 범위](docs/farm-application-withdrawal-api.md)를 참고하세요.

## 근로자 찜한 일자리 서버 연결

홈·목록·상세 찜과 MY 목록·전체 건수를 서버에 연결합니다. 최근 찜 순서·마감 공고 보존·CSRF·동일 요청·미확정 복구·계정 변경 시 숨김을 처리합니다. [처리 흐름·V19 배포 순서·검증 범위](docs/farm-favorites-api.md)를 참고하세요.

## 날짜별 모집 취소 연결

고용주 공고 상세의 날짜별 모집 현황에서 시작 전·남은 확정 근무가 없는 날짜의 모집을 취소합니다. CSRF·조건 버전·동일 재요청·결과 미확정·계정 변경 시 정보 숨김을 처리하며 지원 이력을 보존합니다. [처리 흐름·서버 계약·검증 범위](docs/farm-schedule-cancellation-api.md)를 참고하세요.

## 공고 서버 검색·검색 지역 보완

근로자 일자리에서 지역·품목·작업군·날짜·시간을 서버로 검색합니다. 검색어(q)는 API에서 지원하며 현재 이 화면에는 입력란이 없습니다. 조건에 일치하는 날짜만 카드에 요약하고 상세의 전체 일정은 유지합니다. 신규 등록의 검색 지역 확인과 기존 고용주 공고의 지역 보완을 포함합니다. V18은 기존 지역을 null로 보존합니다. [검색 계약·지역 코드 출처·보완·배포·검증 범위](docs/farm-job-server-search-api.md)를 참고하세요.

## 맞춤 설정·맞춤 일자리 연결

근로자의 지역·품목·작업군을 서버에 저장하고 맞춤 목록을 기존 검색 API로 조회합니다. [흐름·복구·배포 순서](docs/farm-preferences-api.md)를 참고하세요.

## 본인 이력서 조회·저장

근로자 MY 이력서는 본인 전용 서버 API를 사용합니다. 빈 내용·차량 미입력·버전 비교·초안·미확정 복구를 지원하며 고용주 공개와 브라우저 자료 자동 이관은 하지 않습니다. [처리 흐름·배포·검증 범위](docs/farm-resume-api.md)를 참고하세요.

## 공고별 지원자별 보기

한 공고의 현재 회차를 사람별로 묶고 날짜를 누르면 기존 지원자 상세로 이동합니다. [조회·권한·필터·검증 범위](docs/farm-posting-applicants-api.md)를 참고하세요.

## 지원·근무 알림과 근로자 홈 탭

고용주 신규 지원 알림·근로자 지원/근무 변경 알림과 읽음 처리를 연결했습니다. 홈 맞춤·지역별 탭은 서버 검색과 월별 전체 집계를 사용합니다. [알림·V23](docs/farm-notifications-api.md), [홈 탭·검색](docs/farm-home-server-tabs-api.md)을 참고하세요.
