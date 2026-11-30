# 수정 요청 — farm-login (2026-11-30)

검증자는 운영 코드를 수정하지 않았습니다. 아래 결함은 재현 테스트가 남아 있으며, 수정 전까지 해당 테스트 1건은 실패합니다.

## D-1. 브라우저 금지 요청 헤더를 CSRF 헤더 이름으로 받아들임 (심각도: 낮음)

- 관련 파일: `user-web/src/farmAuthApi.ts`의 `csrfHeaders()` (헤더 이름 검사 96~99행)
- 재현 테스트: `user-web/tests/farm-auth-api.test.mjs` › 로그인 › 「브라우저 금지 요청 헤더(Fetch 표준의 Origin·Referer·Content-Length·Connection·Set-Cookie·Proxy-*·Sec-*)도 CSRF 헤더로 받지 않음」

### 재현 조건

1. 모의 `GET /api/farm/auth/csrf`가 200 `{"headerName":"Origin","token":"t"}`을 돌려줍니다. 다음 이름에서도 같은 결과입니다: `Referer`, `Content-Length`, `Connection`, `Set-Cookie`, `Proxy-Authorization`, `Sec-Fetch-Mode`, `Transfer-Encoding`.
2. `loginFarm("user01", "pw")`를 호출합니다. `logoutFarm()`도 같은 함수를 거칩니다.

### 기대값

- 이 이름들은 Fetch 표준의 금지 요청 헤더 이름이거나 `Proxy-`·`Sec-` 접두 헤더입니다.
- 따라서 기존 금지 목록(Cookie·Authorization·Host·Content-Type·Accept)과 같이 CSRF 응답 단계에서 거절해야 합니다.
- 결과는 `FarmAuthError("로그인 요청 확인 정보를 받지 못했어요…")`이고, 로그인·로그아웃 POST는 보내지 않아야 합니다.

### 실제값

- 8개 이름 모두 검사를 통과해 `POST /api/farm/auth/login`에 그 이름의 헤더로 토큰을 붙여 보냅니다.
- 실제 브라우저는 금지 헤더를 조용히 제거합니다. 그러면 서버는 CSRF 토큰을 받지 못해 403을 돌려줄 것이고, 사용자에게는 원인과 다른 「요청 확인에 실패했어요」가 표시됩니다. 이 부분은 추론이며, 실제 브라우저에서는 확인하지 않았습니다.

### 영향과 우선순위

- 헤더 이름은 서버(또는 프록시)가 정하는 값입니다. 정상 farm-api 구성에서는 `X-CSRF-TOKEN` 계열이므로 바로 문제가 되지는 않습니다.
- 서버나 프록시 설정 오류 시 원인을 잘못 안내하게 됩니다. 요청 기준에 "금지된 헤더 거절"이 있어 결함으로 보고합니다.

### 수정 제안 (택1)

- **차단 목록 확장:** 금지 목록에 Fetch 표준 금지 요청 헤더 이름을 넣고(`accept-charset`, `accept-encoding`, `access-control-request-headers`, `access-control-request-method`, `connection`, `content-length`, `cookie`, `cookie2`, `date`, `dnt`, `expect`, `host`, `keep-alive`, `origin`, `referer`, `set-cookie`, `te`, `trailer`, `transfer-encoding`, `upgrade`, `via`), `proxy-`·`sec-` 접두도 거절합니다.
- **허용 목록 방식:** 서버가 쓰는 이름(예: `X-CSRF-TOKEN`·`X-XSRF-TOKEN`)이나 `X-` 접두 이름만 허용합니다.

수정 뒤 위 재현 테스트를 그대로 실행하면 통과해야 합니다. 기대값은 바꾸지 마세요.
