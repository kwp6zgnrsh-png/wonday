# 보험 MY 계좌의 원뱅킹 연결

보험 로그인 후 **MY → MY 계좌**에서 사용한다. 기존 계좌번호 저장 컴포넌트 `InsuranceAccountCard`는 보존하며, App은 새 `InsuranceBankingConnection`을 연다.

## 사용자 흐름

1. 보험의 은행 회원 연결과 등록 계좌 두 용도를 조회한다.
2. 은행 회원이 연결되지 않았다면 **은행 회원 연결하기**를 누른다. 보험 서버가 저장된 본인 정보로 원뱅킹 회원을 확인한다. 농업과 달리 이 경로에 1원 인증은 없다.
3. 연결된 원뱅킹 회원의 로그인 세션으로 계좌와 동의 목록을 읽는다. 은행 세션이 없으면 같은 화면에서 원뱅킹 로그인을 받는다.
4. **보험료 출금 계좌**와 **보험금 수령 계좌**에 각각 계좌를 선택하고 이용 동의 후 연결한다. 같은 계좌를 선택해도 동의 목적은 별개다.
5. 은행에 같은 회원 연결·계좌·서비스·목적의 유효한 동의가 있으면 재사용하고 없으면 생성한다. 보험 서버에는 accountRef·grantRef만 전달한다. 응답 유실 뒤 재시도할 때도 은행 동의를 먼저 조회한다.
6. 저장 후 보험 연결 목록을 다시 조회해 실제 등록 결과를 확인한다.

## 해제와 철회

- **보험 계좌 연결 해제**: 보험 서버의 해당 용도 설정만 해제한다. 원뱅킹 로그인 없이 사용할 수 있다.
- **동의 철회**: 원뱅킹에서 해당 이용 동의를 철회한다. 연결된 본인의 은행 로그인 세션이 필요하다. 만료된 동의도 목록에 표시해 철회 후 다시 연결할 수 있다.
- 두 동작 모두 확인을 거친다. 이미 시작된 거래는 결과 확인 후 반영될 수 있다.
- 계좌를 변경해도 이전 은행 동의는 자동 철회하지 않는다. 목록에서 직접 철회할 수 있다.

## 사용하는 API

| 서버 | 요청 | 역할 |
|---|---|---|
| 보험 | GET /api/banking/member-link | 회원 연결 조회 |
| 보험 | POST /api/banking/member-link | 회원 연결 |
| 보험 | GET /api/banking/accounts | 용도별 계좌 연결 조회 |
| 보험 | PUT /api/banking/accounts/{purpose} | 계좌 연결·변경 |
| 보험 | DELETE /api/banking/accounts/{purpose} | 보험 계좌 설정 해제 |
| 원뱅킹 | GET /api/auth/me | 연결된 은행 고객 확인 |
| 원뱅킹 | GET /api/accounts | 본인 계좌 선택 |
| 원뱅킹 | GET /api/account-grants | 기존 이용 동의 조회 |
| 원뱅킹 | POST /api/account-grants | 보험 서비스 동의 생성 |
| 원뱅킹 | DELETE /api/account-grants/{grantRef} | 은행 동의 철회 |

프론트 요청은 `/api/insurance/`와 `/api/wonbank/` 접두사를 사용한다. 로컬 Vite에 보험 banking 프록시를 추가했다. 배포 프록시도 `/api/insurance/banking/`을 보험의 `/api/banking/`으로 전달해야 한다.

보험 계정과 은행 고객이 일치하는지 쓰기 전에 다시 확인한다. 비밀번호·원문 계좌번호·식별번호를 브라우저 저장소에 저장하지 않는다. 이 화면에서는 보험료 출금이나 보험금 지급을 직접 실행하지 않는다.

## 검증

- `node --test tests/insurance-banking.test.mjs`
- `npm run lint`
- `npm run build`
- `tests/browser/insurance-banking.spec.mjs`: 320px·390px에서 회원 연결, 용도별 동의와 연결, 한 용도 해제 검증. API를 모의 응답으로 대체하며 실제 계좌나 거래는 변경하지 않는다.
