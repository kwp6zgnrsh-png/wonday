# farm-login D-1 수정 재검증 보고서

- 작성일: 2026-11-30
- 상위 보고서: `../VERIFICATION_REPORT.md`, `../FIX_REQUEST.md`(덮어쓰지 않음)

## 1. 작업 경로·브랜치·HEAD

- 저장소: `C:\Users\HCB\Desktop\wonday`
- 실행 폴더: `C:\Users\HCB\Desktop\wonday\user-web`
- 브랜치: `farm-login`(확인 후 진행), HEAD: `78869f1`
- 미커밋 상태:
  - 이전 검증 때와 같은 수정·신규 파일이 그대로 있고, 스테이징은 0건입니다.
  - 수정: `README.md`, `package.json`, `package-lock.json`, `App.tsx`, `Farm.css`, `FarmDiscovery.tsx`, `FarmSignup.tsx`, `vite.config.ts`
  - 신규: `docs/`, `FarmLogin.tsx`, `farmAuthApi.ts`, `useFarmAuth.ts`, 테스트 5개
- farm-signup 작업 공간은 열거나 실행하지 않았습니다.

## 2. 수정 내용 확인 (소스 읽기)

`src/farmAuthApi.ts`의 `csrfHeaders()`가 `isBlockedCsrfHeader()`를 사용합니다.

- 헤더 이름을 소문자로 바꾼 뒤, 다음 차단 목록에 있거나 `proxy-`·`sec-`로 시작하면 거절합니다:
  - accept, accept-charset, accept-encoding
  - access-control-request-headers, access-control-request-method
  - authorization, connection, content-length, content-type
  - cookie, cookie2, date, dnt, expect, host, keep-alive
  - origin, referer, set-cookie, te, trailer, transfer-encoding, upgrade, via
- 거절하면 기존과 같은 `FarmAuthError("로그인 요청 확인 정보를 받지 못했어요…")`가 납니다.
- 기존 이름 형식 검사(`^[A-Za-z][A-Za-z0-9-]*$`)와 토큰 검사는 그대로입니다.

## 3. 실행한 명령과 종료 코드

```
Set-Location C:\Users\HCB\Desktop\wonday\user-web
node --test --test-reporter=spec tests/farm-auth-api.test.mjs
```

- 종료 코드: **0**
- 실행 로그: `node-run.txt`(이 폴더). 셸 리다이렉션으로 저장했고 마지막 줄에 `exit=0`을 덧붙였습니다.
- Node v26.13.1. 실행은 1회만 했습니다.

## 4. 결과 (이전 실행과 합산하지 않음)

| 실행 | 실행 | 통과 | 실패 | 건너뜀 | 취소 |
| --- | ---: | ---: | ---: | ---: | ---: |
| `farm-auth-api.test.mjs` D-1 재검증 1차 | 23 | 23 | 0 | 0 | 0 |

이전 정식 실행(23건 중 22건 통과·1건 실패)은 상위 보고서의 기록이며, 이번 수치와 별개입니다.

## 5. 확인 사항별 결과

- **D-1 재현 테스트 통과(기존 기대값 그대로):**
  - 테스트: 「브라우저 금지 요청 헤더(Fetch 표준의 Origin·Referer·Content-Length·Connection·Set-Cookie·Proxy-*·Sec-*)도 CSRF 헤더로 받지 않음」
  - 기대값 `assert.deepEqual(accepted, [])`는 바꾸지 않았습니다.
  - 확인한 이름: `Origin`, `Referer`, `Content-Length`, `Connection`, `Set-Cookie`, `Proxy-Authorization`, `Sec-Fetch-Mode`, `Transfer-Encoding`. 모두 `POST /api/farm/auth/login` 없이 거절됐습니다.
- **잘못된 CSRF 헤더에서 POST 없음:** 형식 오류 이름과 Cookie·Authorization·Host·Content-Type·Accept(대소문자 혼합)를 검사하는 테스트도 통과했습니다. CSRF 조회 외 요청은 없었습니다.
- **정상 헤더 전달:** 사용자 정의 이름 `X-XSRF-CUSTOM`으로 토큰이 전달되는 테스트가 통과했습니다. 기본 이름 `X-CSRF-TOKEN`을 쓰는 로그인·로그아웃 테스트도 통과했습니다.
- **회귀 없음:** 다음 테스트가 모두 통과했습니다.
  - 공통 요청 옵션
  - 로그인 순서·본문 인코딩·204 후 `/me` 확인·실패 상태별 안내
  - 로그아웃 CSRF 재조회·204 확인
  - `/me` 응답 검증·오류 처리
  - 15초 제한·중단 신호·정리
  - 저장소·console 미사용
  - 개발 프록시 설정

## 6. 남은 결함과 미검증 범위

- 남은 결함: 이 파일 범위에서는 없습니다. D-1은 모의 응답 기준으로 해소됐습니다.
- 차단 목록 중 테스트로 직접 실행하지 않은 이름이 있습니다(`cookie2`, `date`, `dnt`, `expect`, `keep-alive`, `te`, `trailer`, `upgrade`, `via`, `accept-charset`, `accept-encoding`, `access-control-request-*`). 소스 목록으로만 확인했습니다. 테스트 추가 금지 지시에 따라 테스트를 추가하지 않았습니다.
- 모의 응답 기반 결과입니다. 다음은 검증하지 않았습니다:
  - 실제 브라우저의 금지 헤더 제거 동작
  - 서버의 Security 체인·세션·CSRF 검증
  - 실제 쿠키 전달, 배포 프록시
- 이번에는 `farm-auth-api.test.mjs` 하나만 실행했습니다. 훅·화면·App 테스트(`farm-auth-hook`, `farm-login-screen`, `farm-login-app`)는 다시 실행하지 않았습니다. 이번 수정은 `csrfHeaders()` 안의 검사만 바꿨지만, 해당 파일들의 재실행 결과는 없습니다.
- farm-signup 작업 공간에 적용했다는 같은 수정은 확인·실행하지 않았습니다.
- 통합·E2E·실제 브라우저·서버·DB·Docker·npm 전체 테스트·Gradle은 실행하지 않았습니다.

## 7. 변경 여부

- 테스트 코드: 변경하지 않았습니다(테스트 추가·기대값 변경·제외 없음).
- 운영 코드: 변경하지 않았습니다.
- 의존성: 추가·업데이트하지 않았습니다.
- 기존 `VERIFICATION_REPORT.md`·`FIX_REQUEST.md`: 덮어쓰지 않았습니다.
- 추가한 파일은 이 폴더의 `D1_RECHECK_REPORT.md`와 `node-run.txt` 두 개뿐입니다.
- 브랜치 전환·병합·커밋·푸시·PR 생성을 하지 않았습니다. `.env`·실제 비밀번호·토큰·키·쿠키도 읽거나 기록하지 않았습니다.
