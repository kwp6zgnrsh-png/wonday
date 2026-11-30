# farm-login M-1 로그아웃 버튼 수정 재검증 보고서

- 작성일: 2026-11-30
- 대상 결함: `../main-integration-recheck/MAIN_INTEGRATION_RECHECK_REPORT.md`의 M-1
- 기존 보고서와 로그(`../VERIFICATION_REPORT.md`, `../FIX_REQUEST.md`, `../d1-recheck/`, `../main-integration-recheck/`)는 덮어쓰지 않았습니다.

## 1. 작업 경로·브랜치·HEAD와 미커밋 수정 상태

- 저장소: `C:\Users\HCB\Desktop\wonday`
- 실행 폴더: `C:\Users\HCB\Desktop\wonday\user-web`
- 브랜치: `farm-login`(확인 후 진행)
- HEAD: `d784f29` ("Merge branch 'main' into farm-login")
- user-web 미커밋 상태(실행 전 확인):
  - 수정: `src/FarmDiscovery.tsx` 1개(10줄 추가, 12줄 삭제). 스테이징은 없습니다.
  - 미추적: `docs/verification/2026-11-30-farm-login/main-integration-recheck/`(이전 재검증 자료)
- 이번 검증은 커밋이 아니라 현재 작업 파일을 기준으로 했습니다.
- fetch·pull·merge·브랜치 전환·커밋·푸시는 하지 않았고, farm-signup 작업 공간은 열거나 실행하지 않았습니다.

## 2. 실행 명령과 종료 코드

```
Set-Location C:\Users\HCB\Desktop\wonday\user-web
node --test --test-reporter=spec tests/farm-login-app.test.mjs
```

- 종료 코드: **0**
- Node v26.13.1. 실행은 1회만 했습니다.
- 로그 `node-run.txt`:
  - 출력 원문의 내용과 결과는 그대로이고, 줄 끝 공백만 정리했습니다.
  - 맨 위에 실행 정보 2줄, 맨 끝에 `exit=0`을 덧붙였습니다.

## 3. 결과 (이전 실행 11건 중 10건 통과와 합산하지 않음)

| 파일 | 실행 | 통과 | 실패 | 건너뜀 | 취소 |
| --- | ---: | ---: | ---: | ---: | ---: |
| `farm-login-app.test.mjs` M-1 재검증 1차 | 11 | 11 | 0 | 0 | 0 |

실행 요약 원문: `tests 11 · suites 4 · pass 11 · fail 0 · cancelled 0 · skipped 0 · todo 0`

## 4. M-1 재현 테스트 결과 (테스트로 확인)

테스트: `로그아웃` › 「프로필 로그아웃: CSRF → 서버 logout, 처리 중 버튼 잠금·중복 클릭 차단, 204 후 로그인 화면」 — **통과**

테스트 코드와 기대값은 바꾸지 않았습니다. 이전 실행에서 124행에서 멈췄던 테스트가 이번에는 끝까지 수행됐습니다.

| 확인 항목 | 테스트 단언 | 결과 |
| --- | --- | --- |
| logout 응답 대기 중 첫 번째(상단) 버튼 비활성화 | `logoutButton().disabled === true` | 통과 |
| 처리 중 문구 | `textContent === "로그아웃 중…"` | 통과 |
| 강제 재클릭(비활성 해제 후 클릭 포함)에도 logout POST 1회 | `POST /logout` 개수 1 | 통과 |
| logout 204 후 로그인 화면 | 로그인 입력 표시 | 통과 |
| logout 요청에 CSRF 헤더 전달 | `X-CSRF-TOKEN`이 모의 토큰과 같음 | 통과 |

- 「로그아웃 실패: 화면만 로그아웃하지 않고 회원 유지·오류 안내」도 통과했습니다.
  - 500 응답 뒤 로그인 화면으로 바뀌지 않고 회원 이름이 유지됩니다.
  - 「일시적으로 응답하지 못했어요」 안내가 표시되고 버튼이 다시 활성화됩니다.

## 5. 회귀 확인 (테스트로 확인)

같은 파일의 나머지 9건이 모두 통과했습니다.

- **기존 체험 로그인 제거(2건):** localStorage의 기존 플래그만으로 인증되지 않고, 고정 체험 계정은 서버가 401이면 통과하지 않습니다.
- **서버 회원 연결(4건):** 서버 역할·이름으로 화면 전환, 재마운트 시 `/me` 복원, 급여 계좌의 회원 ID별 분리, 고용주 공고 소유자 ID가 확인됐습니다.
- **다른 앱 이동·회원가입·보험(3건):**
  - 로그인 대기 중 보험 앱으로 이동해도 늦은 로그인 성공이 화면을 강제로 바꾸지 않습니다.
  - 회원가입은 준비 중 안내와 완료 버튼 비활성이 유지되고, 강제 제출해도 인증·로컬 회원 생성이 없습니다.
  - 보험 로그인은 농업 인증 요청 없이 기존처럼 저장됩니다.

## 6. 소스 확인 결과 (소스 읽기로만 확인)

`git diff -- src/FarmDiscovery.tsx`와 현재 파일 기준입니다. 테스트가 직접 세지 않는 항목이므로 소스 확인 결과로 구분합니다.

- **FarmProfile(211~281행) 로그아웃 버튼:** 상단 프로필 영역의 버튼(233~241행) **하나만** 남았습니다.
  - `className="farm-profile-logout"`, `disabled={logoutPending}`, `onClick={onLogout}`입니다.
  - `<FarmIcon name="logout" />` 아이콘이 유지됐습니다.
  - 문구는 `{logoutPending ? "로그아웃 중…" : "로그아웃"}`입니다.
  - `farm-profile-logout`은 파일 전체에서 이 한 곳에만 있습니다.
- **FarmProfile 배경 요소:** `<FarmCropBackground />`가 상단 영역(232행) **하나만** 남았습니다. 하단 「서비스 및 계정」 영역의 중복 배경과 버튼은 제거됐습니다.
- **다른 컴포넌트의 배경:** `FarmHome`의 `<FarmCropBackground />`(120행)와 함수 정의(86행)는 그대로입니다.
- **그 밖의 변경:** 하단 `farm-profile-links` 닫는 태그의 들여쓰기만 바로잡혔습니다. diff에 다른 변경은 없습니다.

## 7. 남은 결함

- 이번 실행 범위(`farm-login-app.test.mjs` 11건)와 소스 확인 범위에서는 남은 결함이 없습니다.
- M-1은 모의 응답·jsdom 기준으로 해소됐습니다.

## 8. 추가한 결과 파일

- `docs/verification/2026-11-30-farm-login/m1-recheck/M1_RECHECK_REPORT.md`(이 문서)
- `docs/verification/2026-11-30-farm-login/m1-recheck/node-run.txt`(실행 로그, 줄 끝 공백 정리)
- 로그를 만들 때 쓴 임시 원본 파일은 같은 폴더에서 삭제했습니다.
- 운영 코드·테스트 코드·기대값·의존성·기존 보고서는 바꾸지 않았습니다. 테스트를 추가하거나 제외하지 않았습니다.

## 9. 미검증 범위

- 모든 응답은 모의 fetch 결과입니다. 다음은 검증하지 않았습니다:
  - 실제 서버의 Security 체인, 세션, CSRF 검증
  - 실제 쿠키 전달, 배포 프록시, 실제 Vite 프록시 연결
- 실제 브라우저의 레이아웃·CSS(상단 버튼 위치, 처리 중 스타일, 배경 표시)는 확인하지 않았습니다. jsdom 한계입니다.
- 이번에는 `farm-login-app.test.mjs`만 실행했습니다. `farm-auth-api`·`farm-auth-hook`·`farm-login-screen` 테스트는 다시 실행하지 않았습니다. 이번 수정은 `FarmDiscovery.tsx`의 `FarmProfile` 렌더링만 바꿨지만, 해당 파일들의 이번 재실행 결과는 없습니다.
- 타입 검사·lint, npm 전체 테스트, Gradle, 통합·E2E, 실제 브라우저 자동화는 실행하지 않았습니다.
- `.env`와 실제 비밀번호·토큰·키·쿠키는 읽거나 기록하지 않았습니다.
