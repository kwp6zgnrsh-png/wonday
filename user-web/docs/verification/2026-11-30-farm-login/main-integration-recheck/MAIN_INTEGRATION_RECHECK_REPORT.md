# farm-login main 통합 후 로그인 단위 테스트 재검증 보고서

- 작성일: 2026-11-30
- 기존 보고서(`../VERIFICATION_REPORT.md`, `../FIX_REQUEST.md`, `../d1-recheck/`)는 덮어쓰지 않았습니다.

## 1. 작업 경로·브랜치·검증한 HEAD

- 저장소 `C:\Users\HCB\Desktop\wonday`, 실행 폴더 `C:\Users\HCB\Desktop\wonday\user-web`
- 브랜치: `farm-login`(확인 후 진행)
- 검증한 HEAD: `d784f29` ("Merge branch 'main' into farm-login")
- 최근 이력: `d784f29` → `e82f07f`(Merge main) → `e448026` → `cf2cc26`(feat: 농업 로그인에 서버 세션 인증 연결)
- 작업 상태:
  - user-web에는 미커밋 변경과 스테이징이 없었습니다.
  - 로그인 테스트 5개, 기존 검증 자료, jsdom 26.1.0 의존성은 모두 커밋에 들어 있습니다.
- 저장소 루트의 다른 미추적 파일(farm-api 문서 등)은 건드리지 않았습니다.
- fetch·pull·merge·브랜치 전환과 farm-signup 작업 공간 실행은 하지 않았습니다.

## 2. 실행 명령과 종료 코드

```
Set-Location C:\Users\HCB\Desktop\wonday\user-web
node --test --test-reporter=spec tests/farm-auth-api.test.mjs tests/farm-auth-hook.test.mjs tests/farm-login-screen.test.mjs tests/farm-login-app.test.mjs
```

- 종료 코드: **1**(실패 1건)
- 실행은 1회만 했습니다.
- 로그 `node-run.txt`: 출력 원문의 내용과 결과는 그대로이고, 줄 끝 공백만 정리했습니다. 맨 위에 실행 정보 2줄, 맨 끝에 `exit=1`을 덧붙였습니다.

## 3. 결과 (이전 58건 실행·D-1 재검증과 합산하지 않음)

| 파일 | 실행 | 통과 | 실패 | 건너뜀 |
| --- | ---: | ---: | ---: | ---: |
| `farm-auth-api.test.mjs` | 23 | 23 | 0 | 0 |
| `farm-auth-hook.test.mjs` | 14 | 14 | 0 | 0 |
| `farm-login-screen.test.mjs` | 10 | 10 | 0 | 0 |
| `farm-login-app.test.mjs` | 11 | 10 | 1 | 0 |
| 전체(이번 실행) | 58 | 57 | 1 | 0 |

파일별 수치는 각 파일의 describe 구성(6·4·3·4개 묶음)과 실패 위치로 나눴습니다. 전체 수치는 실행 요약(`tests 58 · pass 57 · fail 1 · skipped 0 · cancelled 0`)과 같습니다.

## 4. 중점 확인 결과

| 항목 | 결과 | 근거 테스트 |
| --- | --- | --- |
| 정상 로그인과 `/me` 회원·역할 확인 | 통과 | API 로그인 순서, 화면 onSuccess, App 「근로자 탭에서 고용주 계정 로그인」 |
| 재마운트 시 세션 복원 | 통과 | 훅·App 재마운트 |
| 서버 로그아웃(CSRF → logout 204), 실패 시 회원 유지 | 통과(실패 시 유지), 성공 흐름 테스트는 아래 결함으로 중단 | 훅 로그아웃, App 「로그아웃 실패」 |
| 로그아웃 버튼 위치 변경 후 처리 중 비활성화·「로그아웃 중…」 | **실패** | App 「프로필 로그아웃 … 처리 중 버튼 잠금」 |
| 처리 중 중복 요청 방지(훅 수준) | 통과 | 훅 「로그인 중 두 번째 … logout 무시」 |
| D-1 재현 테스트(기존 기대값 그대로) | 통과 | API 「브라우저 금지 요청 헤더 … 받지 않음」 |
| 정상 CSRF 헤더 전달·오류·시간 제한·중단 처리 | 통과 | API 전체 23건 |
| 기존 브라우저 로그인 플래그만으로 인증되지 않음 | 통과 | App 「localStorage의 기존 로그인 플래그…」 |
| 회원가입 준비 중 안내·완료 버튼 비활성화 | 통과 | App 「서버 연결 전 회원가입」 |
| 회원가입 폼 강제 제출 시 체험 가입으로 인증되지 않음 | 통과 | 같은 테스트(로컬 회원·로그인 플래그·인증 요청 없음) |
| 기존 보험 로그인·프록시 회귀 | 통과 | App 「보험 로그인 흐름은 농업 인증과 분리」, API 프록시 3건 |

## 5. 충돌 해결 관련 확인 결과

### 5.1 FarmDiscovery.tsx — 로그아웃 버튼 중복 (결함 M-1)

`git diff cf2cc26 HEAD -- src/FarmDiscovery.tsx` 기준으로 `FarmProfile`이 로그아웃 버튼을 **두 개** 렌더링합니다.

1. **상단 프로필 영역 버튼:** `<button type="button" className="farm-profile-logout" onClick={onLogout}>`(233행).
   - main 쪽에서 들어온 버튼입니다.
   - `disabled={logoutPending}`과 「로그아웃 중…」 문구가 없습니다.
2. **하단 「서비스 및 계정」 아래 버튼(273~279행):** `disabled={logoutPending}`과 처리 중 문구가 있는 기존 버튼입니다.
   - 바로 앞에 `<FarmCropBackground />`가 한 번 더 들어가, 배경 요소도 중복됐습니다.
   - 들여쓰기도 맞지 않아, 충돌 해결 중 남은 흔적으로 보입니다.

요청 설명의 "로그아웃 버튼을 프로필 상단으로 이동하고 logoutPending의 비활성화·처리 중 문구 유지"와 다릅니다. 상단 버튼에는 처리 중 상태가 연결되지 않았고, 기존 버튼도 제거되지 않았습니다.

### 5.2 그 밖의 통합 확인

- **Farm.css:** 인증 오류(`.farm-auth-error`)와 처리 중(`.farm-server-login` 비활성 입력·버튼) 스타일이 유지됐습니다(소스 확인). 회원가입 애니메이션과 실제 화면 표시는 단위 테스트 범위가 아니라 확인하지 않았습니다.
- **FarmSignup.tsx:** `submissionDisabledMessage` 안내 표시, 제출 조기 종료, 완료 버튼 비활성 조건이 유지됐습니다. 비활성 조건은 `submitting || !!submissionDisabledMessage || visibleStep < 6`입니다. App 회원가입 테스트가 통과했습니다.
- **farmAuthApi.ts:** D-1 차단(`isBlockedCsrfHeader`: 금지 헤더 목록 + `proxy-`·`sec-` 접두, 대소문자 무관)이 유지됐고, 재현 테스트가 통과했습니다.
- **App.tsx:** 로그인·복원·로그아웃 연결과 늦은 로그인 응답 처리, 보험 로그인 분리 테스트가 모두 통과했습니다.

## 6. 남은 결함과 재현 방법

### M-1. 상단 로그아웃 버튼이 처리 중에도 비활성화되지 않고, 로그아웃 버튼이 2개 렌더링됨

- **관련 파일:** `user-web/src/FarmDiscovery.tsx`
  - `FarmProfile` 233행(상단 버튼)
  - 272~279행(하단 버튼과 중복 `<FarmCropBackground />`)
- **재현 테스트:** `tests/farm-login-app.test.mjs` › 로그아웃 › 「프로필 로그아웃: CSRF → 서버 logout, 처리 중 버튼 잠금·중복 클릭 차단, 204 후 로그인 화면」
- **재현 조건:**
  1. 모의 `/me`가 200 WORKER입니다.
  2. 도농 앱 → MY 프로필을 엽니다.
  3. logout POST 응답이 대기 중인 상태로 첫 번째 `.farm-profile-logout`을 클릭합니다.
- **기대값:** 처리 중 버튼은 `disabled === true`이고 문구는 「로그아웃 중…」입니다. 작성자가 요청에 적은 유지 조건과도 같습니다.
- **실제값:** 문서 순서상 첫 버튼인 상단 버튼이 `disabled === false`입니다(124행 `false !== true`). 그래서 테스트가 이 지점에서 멈췄고, 같은 테스트 안의 중복 클릭·204 후 화면 확인 단계는 이번 실행에서 수행되지 않았습니다.
- **판단(기능 결함 / 테스트 불일치 구분):** 화면 변경 때문에 테스트가 맞지 않는 것이 아니라 기능 결함으로 판단합니다. 근거는 다음과 같습니다.
  - 요청서가 상단으로 옮긴 버튼에 "logoutPending의 비활성화·처리 중 문구를 유지"하라고 했는데, 상단 버튼에는 그 속성이 없습니다.
  - 버튼이 둘이고 배경 요소까지 중복된 것은 의도한 화면 변경으로 보기 어렵습니다.
  - 테스트는 위치와 관계없이 `.farm-profile-logout` 첫 요소를 사용하므로, 버튼이 하나로 정리되고 처리 중 상태가 연결되면 기대값을 바꾸지 않고도 통과할 수 있습니다.
- **영향:**
  - 처리 중에 상단 버튼이 계속 「로그아웃」으로 보이고 눌립니다.
  - 서버로 중복 POST가 나갈 가능성은 `useFarmAuth`의 진행 중 작업 차단으로 막혀 있습니다(훅 테스트 통과). 다만 App 수준에서 상단 버튼의 중복 클릭은 이번 실행에서 확인하지 못했습니다.
- **수정 제안:**
  - 하단 버튼과 중복 `<FarmCropBackground />`를 제거하고, 상단 버튼에 `disabled={logoutPending}`과 `{logoutPending ? "로그아웃 중…" : "로그아웃"}`을 연결합니다.
  - 수정 후 위 테스트를 기대값 변경 없이 다시 실행합니다.

다른 3개 파일과 App의 나머지 10건에서는 결함이 나오지 않았습니다.

## 7. 변경한 파일 목록

- 추가: `docs/verification/2026-11-30-farm-login/main-integration-recheck/MAIN_INTEGRATION_RECHECK_REPORT.md`(이 문서)
- 추가: `docs/verification/2026-11-30-farm-login/main-integration-recheck/node-run.txt`(실행 로그, 줄 끝 공백 정리)
- 위 두 파일 외에는 바꾸지 않았습니다:
  - 운영 코드, 테스트 코드, 기대값, 의존성, 기존 보고서
  - 로그를 만들 때 쓴 임시 원본 파일은 같은 폴더에서 삭제했습니다.
- 커밋·푸시·PR 수정은 하지 않았습니다.

## 8. 미검증 범위

- 모든 응답은 모의 fetch 결과이며, 다음은 검증하지 않았습니다:
  - 실제 Security 체인, 서버 세션·CSRF 검증
  - 실제 쿠키 전달, 브라우저의 금지 헤더 처리
  - 배포 프록시, 실제 Vite 프록시 연결
- 실제 브라우저의 레이아웃·CSS(Farm.css 스타일 적용, 회원가입 단계 애니메이션, 상단 버튼 위치)는 확인하지 않았습니다. jsdom 한계입니다.
- M-1 때문에 App 로그아웃 성공 테스트의 뒷부분(강제 재클릭 시 POST 1회, 204 후 로그인 화면)은 이번 실행에서 수행되지 않았습니다.
- 팀원의 회원가입 단계별 입력·체험 문자 인증·자동 입력 기능 자체는 이번 4개 파일의 범위가 아니라 검증하지 않았습니다. 실제 회원가입 API 연결은 farm-signup 작업 범위입니다.
- 보험 앱에서 근로자 로그인을 거쳐 보험 가입으로 돌아가는 App 흐름(`platformVisit`)은 기존과 같이 미검증입니다.
- 타입 검사·lint, npm 전체 테스트, Gradle, 통합·E2E는 실행하지 않았습니다.
