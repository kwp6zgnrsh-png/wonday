# 검증 보고서: 고용주 선정 API 프런트 연결

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-selection\wonday`, 브랜치 `codex/farm-selection`, HEAD `5393dcd` + 미커밋 구현

이 브랜치는 PR #75(`codex/farm-applicants`, 5393dcd) 기반이다. main 통합 후 검증이 아니다. 이 결과는 이번 실행만의 수이며, 다른 기능·이전 재검증 결과와 합산하지 않는다.

## 1. 시작 전 상태

| 항목 | 요청 | 실제 |
|---|---|---|
| 경로 | farm-selection worktree | `C:/Users/HCB/.codex/worktrees/farm-selection/wonday` |
| 브랜치 | codex/farm-selection | 같음 |
| HEAD | (PR #75 기반) | `5393dcd feat(farm): 날짜별 지원자 조회 API 연결` |
| 병합·스테이징 | — | 병합 대기 없음, 스테이징 0 |
| 미커밋 구현 | 보존 | 수정 5개(App·FarmApplicants·FarmEmployerPostingDetail·useFarmApplicants·README), 신규 4개(farmSelectionApi·useFarmSelection·FarmApplicantSelection·farm-selection-api.md) |
| env 파일 | — | `user-web/.env*` 없음 |

## 2. 실행 결과

명령·시각·종료 코드: `node-commands.txt`

### 2.1 기준선(검증자 테스트 작성 전, 영향 기존 4개)

| 파일 | 실행 | 통과 |
|---|---:|---:|
| farm-applicants-api.test.mjs | 24 | 24 |
| farm-applicants-screen.test.mjs | 36 | 36 |
| farm-applicants-app.test.mjs | 6 | 6 |
| farm-employer-app.test.mjs | 18 | 18 |
| 합계 | 84 | 84 |

### 2.2 공식 실행(신규 4개 + 영향 기존 4개)

| 파일 | 실행 | 통과 | todo(결함 재현) | 실패 |
|---|---:|---:|---:|---:|
| farm-selection-api.test.mjs (신규) | 47 | 47 | 0 | 0 |
| farm-selection-hook.test.mjs (신규) | 23 | 23 | 0 | 0 |
| farm-selection-screen.test.mjs (신규) | 34 | 32 | 2 | 0 |
| farm-selection-app.test.mjs (신규) | 5 | 4 | 1 | 0 |
| farm-applicants-api.test.mjs | 24 | 24 | 0 | 0 |
| farm-applicants-screen.test.mjs | 36 | 36 | 0 | 0 |
| farm-applicants-app.test.mjs | 6 | 6 | 0 | 0 |
| farm-employer-app.test.mjs | 18 | 18 | 0 | 0 |
| 합계 | 193 | 190 | 3 | 0 |

- 러너 요약: tests 193, pass 190, fail 0, cancelled 0, skipped 0, todo 3, 종료 코드 0.
- todo 3개는 FIX_REQUEST F01의 재현 테스트다. 실패 상태를 기록한 것이며 통과가 아니다.
- 기존 테스트 4개 파일은 기대값을 바꾸지 않았다. 수와 결과가 기준선과 같다.

## 3. 검증자가 만든·바꾼 파일

- 신규: `tests/farm-selection-support.mjs`(픽스처), `tests/farm-selection-api.test.mjs`, `tests/farm-selection-hook.test.mjs`, `tests/farm-selection-screen.test.mjs`, `tests/farm-selection-app.test.mjs`
- 기존 테스트 변경: 없음
- `tests/farm-login-support.mjs`의 `viteServer()`는 이 브랜치에 이미 `envDir:false`와 `VITE_*` 제거가 들어 있다(WORK-01 커밋). 그대로 사용했다.
- 기록: 이 폴더의 `VERIFICATION_REPORT.md`, `FIX_REQUEST.md`, `OBSERVATIONS.md`, `node-commands.txt`, 로그 3개

## 4. 중점 확인 결과

| # | 요청 항목 | 결과 | 근거(파일) |
|---|---|---|---|
| 1 | 상세 → 확인창(이름·근무일·시간·일급·조건 버전) → 명시적 확정 후 POST | 통과 | 화면: 확인창 내용·연락처 미포함. 확인창을 열기만 하면 /me·CSRF·POST 없음. 돌아가기·바깥 클릭·Escape로 닫힘 |
| 2 | /me → CSRF → /me → POST → /me, 허용 CSRF 헤더, 본문 termsVersion만 | 통과 | API: 순서, X-CSRF-TOKEN·X-XSRF-TOKEN 허용, 그 밖의 이름은 전송 전 거절, same-origin·no-store·redirect:error, 본문 `{termsVersion}`. 화면: 확정 클릭 뒤 순서 |
| 3 | 신규 201·기존 200, 약정 null 호환, 응답 ID·버전·시각 검증 | 통과 | API: 201 필수 필드, 200 null 허용·추정값 없음, 잘못된 응답 17종은 미확정. 화면: null은 "기록 확인 불가"로 표시 |
| 4 | 정상 재요청은 기존 결과 유지, 조기 종료·완료 구분, 취소 근무 재선정 차단 | 통과 | 훅: 성공 뒤 일반 제출 차단, 결과 확인은 최초 요청으로 200. 화면: 처리 당시 상태 조기 종료·완료, 취소 근무는 버튼 없이 안내 |
| 5 | 최신 조건 미확인·마감·시작·정원·버전 충돌 409 안내, 자동 재선정 금지 | 통과 | API: 409 코드 8종 안내, 미확정 아님. 훅·화면: 409 뒤 POST 1회 유지, '최신 상세·명단 다시 확인'은 재조회만 함. 화면 판정 6종(미확인·마감·정원·시작·미선정·작업군) |
| 6 | 전송 후 통신 실패·5xx·잘못된 성공 응답은 미확정, 같은 지원 ID·최초 버전으로만 재확인 | 통과 | API: 5xx·TypeError·20초 초과·중단·마지막 /me 실패. 훅·화면·App: 재확인 POST 경로·버전 1 유지(상세가 버전 2로 바뀐 뒤에도) |
| 7 | 미확정 재확인의 /me·CSRF 전처리 실패가 미확정을 해제하지 않음 | 통과 | 훅: /me 500, CSRF 500, 두 번째 /me 다른 고용주, /me 401 각각 |
| 8 | 중복 클릭·요청 전 이탈 시 불필요한 POST 차단 | 통과 | 훅: 같은 틱 2회, 진행 중 다른 건, 전처리 중 cancel. 화면: '선정 확정' 연속 클릭, /me 대기 중 목록 이동 |
| 9 | 전송 후 상세 이탈·탭 숨김·pagehide와 늦은 응답, 재진입 후 같은 건 재확인 | 부분 통과 | 일반 미확정(5xx·통신 실패·이탈)은 통과. 세션 차단이 함께 기록된 건은 재진입 불가(F01) |
| 10 | 계정 변경 시 이전 결과 비노출, 같은 회원 재인증으로 미확정 기록 유지 | 부분 통과 | 다른 고용주 비노출·재인증 뒤 미확정 유지(훅·화면·App)는 통과. 세션 차단 기록 건은 재인증 뒤에도 재확인 불가(F01) |
| 11 | 성공 후 상세 위치 유지, 상세·목록·정원·공고 집계 갱신 | 통과 | 화면: 상세 유지, 상세·목록 재조회, `onSelectionChanged`. App: 상세 유지, `/job-postings/mine` 재조회 |
| 12 | PR #75 탭 복귀·전체 연락처 보호 유지 | 통과 | 기존 applicants 테스트 전부 통과. 선정 화면에서도 확인: 숨김 이벤트 안 이름·마스킹 번호·확정 결과 제거, 세션 확인 대기 중 비노출, 전체 번호 제거·자동 재조회 없음·확인창에 번호 없음, blur 시 요청 없음 |

### 주의: 이 브랜치의 PR #75 보호 범위

- 이 worktree에는 PR #75 P2 수정 소스(`useFarmApplicants.ts`)가 복사돼 있다.
- 그러나 PR #75 재검증 때 추가된 회귀 테스트(원래 wonday의 미커밋 테스트)는 이 브랜치에 없다. 영향 테스트로 지정된 `farm-applicants-screen.test.mjs`는 커밋 `5393dcd` 기준 36개다.
- 12번은 위 기존 테스트와 `farm-selection-screen.test.mjs`의 PR #75 보호 테스트 3개로 확인했다. PR #75 재검증의 54개 화면 테스트 전체를 이 브랜치에서 다시 실행한 것은 아니다.
- PR #75 병합 뒤 영향 재검증이 필요하다.

## 5. 결함·관찰

- **확정 결함 F01(높음):** 세션 차단이 기록된 선정 건은 같은 회원으로 재인증해도 그 지원자 상세에 다시 들어갈 수 없다. 미확정 선정의 결과 확인 경로가 막힌다. 재현 테스트 3개(todo), 원인 확인, 재현 조건은 `FIX_REQUEST.md`에 있다.
- **관찰 O-1~O-8, T-1:** `OBSERVATIONS.md`에 있다. 모두 결함이 아니다.
- **테스트 작성 중 바로잡은 검증자 실수(운영 결함 아님)**
  - 미선정 상세 픽스처에 `canViewContact:true`를 넣었다. 파서 규칙상 미선정은 false다.
  - 취소 change 픽스처에 필수 필드가 빠져 있었다.
  - 확정 순서 단언에 목록·상세 조회의 `/me`가 섞였다. 확정 클릭 이후 앞 5개 호출로 한정하고 CSRF·POST 1회를 따로 단언했다.
  - 세션 차단 화면 버튼의 선택자가 class 기준이라 맞지 않았다. aria-label 기준으로 바꿨다.
  - 조건부(`if`)로만 단언하던 버전 변경 테스트를 실제 동작 단언으로 바꿨다.

## 6. 보존

실행 전후를 비교했다.

- 운영 파일 466개(`user-web/src`, `farm-api/src/main`, `.github`)의 해시가 같다.
- 인덱스 해시 `7e4cd3e4…d8cd`가 같다. HEAD `5393dcd`, 브랜치가 같고 스테이징은 0이다.
- `git status` 차이는 검증자의 신규 테스트 5개와 이 기록 폴더(모두 미추적)뿐이다.
- `git diff --check`는 출력이 없다. 신규 테스트 파일과 로그 3개에 줄 끝 공백이 없다.
- F01 원인 확인은 저장소 밖 임시 사본에서만 했다.
- 하지 않은 것
  - 원래 wonday·공고 등록 worktree 수정·테스트 실행. 연결된 node_modules의 Vite 캐시 갱신은 O-7에 적었다.
  - 실제 API·카카오·키·DB·서버 사용
  - 통합·전체 테스트
  - 브랜치 전환·병합·커밋·푸시

## 7. 격리

- 모든 HTTP는 `installFetch` 모의 함수다. 모의하지 않은 요청은 599로 응답하고 `unexpected`로 기록한다.
  - API·훅·화면 테스트는 `unexpected`가 비어 있어야 한다.
  - App 테스트는 무관한 배경 요청 3종(O-6)만 허용한다.
- Vite 서버는 `envDir:false`로 실행하고 `VITE_*`를 지운다. 이 기능은 VITE 값을 쓰지 않는다.
- 창 포커스(`document.hasFocus`)·가시성(`visibilityState`)은 테스트가 모의하고 `afterEach`에서 지운다. 운영 코드의 검사는 우회하지 않았다.
- 브라우저 저장소에 선정 기록이 남지 않는 것을 화면·App 테스트의 `afterEach`에서 확인했다.

## 8. 검증 범위 밖

- 모의 단위 테스트다. 실제 서버 `WorkSelectionApi`, Security 체인·CSRF, DB, 실제 브라우저 동작은 검증하지 않았다.
- 근로자 조건 재확인 API 연결은 이번 구현 범위가 아니어서 검증하지 않았다.
- GitHub CI는 실행하지 않았다. 로컬 통과와 CI 통과는 다르다.
- tsc·ESLint는 실행하지 않았다.
