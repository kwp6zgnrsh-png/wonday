# 고용주 개인별 근무 완료 프런트 연결 단위 검증 보고서

- 일자: 2026-12-02 / 검증자: Claude(단위 수준, jsdom·모의 fetch)
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-change-reason\wonday`, 브랜치 `codex/farm-work-completion`(폴더 이름과 브랜치 이름이 다름)
- 대상: HEAD `525d647`(main과 같음) 위의 미커밋 구현. 신규 src 3, 변경 src 6, README·Farm.css, 문서 1
- 결과는 모두 모의 HTTP·jsdom 결과다. 실제 서버·브라우저 결과가 아니다.

## 1. 결론

- 요구한 검증 항목 1~5는 대부분 충족한다. 결함 1건(D-1)을 찾았다.
- D-1: 완료 POST 대기 중 상세를 다시 조회하는 동안 blur 없이 `focus`가 오면, 전송된 POST가 중단되고 미확정으로 표시된다. 화면·App 재현 테스트 2건이 실패한다. 상세는 DEFECTS.md.
- 최종 묶음(15파일, `--test-concurrency=1`): **492건 중 490 통과, 실패 2(D-1 재현 2건)**, cancelled 0, skipped 0, todo 0.
- tsc 0, ESLint `--no-cache`(변경 src 9 + 신규 테스트 5) 0, `git diff --check` 0.
- 운영 코드는 수정하지 않았다(src 152개 해시 동일).

## 2. 파일별 결과(단독 순차, per-file/)

| 파일 | 구분 | 테스트 | 통과 | 실패 |
|---|---|---|---|---|
| farm-work-completion-api | 신규 | 62 | 62 | 0 |
| farm-work-completion-hook | 신규 | 51 | 51 | 0 |
| farm-work-completion-screen | 신규 | 40 | 39 | 1(D-1 재현) |
| farm-work-completion-app | 신규 | 18 | 17 | 1(D-1 재현) |
| farm-applicants-screen | 기존 | 54 | 54 | 0 |
| farm-applicants-app | 기존 | 6 | 6 | 0 |
| farm-selection-screen | 기존 | 50 | 50 | 0 |
| farm-selection-app | 기존 | 6 | 6 | 0 |
| farm-work-cancellation-screen | 기존 | 50 | 50 | 0 |
| farm-work-cancellation-app | 기존 | 17 | 17 | 0 |
| farm-early-end-screen | 기존 | 59 | 59 | 0 |
| farm-early-end-app | 기존 | 15 | 15 | 0 |
| farm-employer-app | 기존 | 18 | 18 | 0 |
| farm-work-cancel-all-app | 기존 | 26 | 26 | 0 |
| farm-recruitment-close-app | 기존 | 20 | 20 | 0 |
| **묶음** | | **492** | **490** | **2** |

- 묶음 수치는 묶음 실행 결과(bundle-meta.txt)다. 파일별 수치를 더한 값이 아니다(우연히 같음).
- 기존 11파일은 기대값을 바꾸지 않고 실행했고 모두 통과했다. 선정 이유는 commands.txt.

## 3. 요구 항목별 결과

| 항목 | 결과 | 근거 |
|---|---|---|
| 1. API·CSRF·응답 | 충족 | /me→CSRF→/me→본문 없는 POST→/me, same-origin·no-store·redirect=error·AbortSignal, 헤더는 Accept·CSRF만, 허용 헤더 이름(X-CSRF-TOKEN·X-XSRF-TOKEN, 대소문자 무관)과 공백·CR/LF 토큰 거절, CSRF·최종 확인 실패·중단 시 POST 없음, 응답 근무 ID·오프셋 일시 검증, 다른 ID·잘못된 200·201/204·5xx·통신 실패·20초 제한은 미확정, 본문을 못 읽어도 받은 거절 상태(409·403·404) 유지, 401·역할 403·같은 고용주 기본 403 구분, 화면·저장소·로그에 서버 원문·CSRF 값 없음 (api 62건, 화면·App afterEach) |
| 2. 같은 요청 재확인·미확정 | 충족 | 재확인은 같은 URL·본문 없음, 다른 completedAt은 성공 처리 안 함, 통신 실패→재확인 CSRF 500→/me 실패→재확인 200, 전처리 실패는 미확정 유지, 재조회·재인증·탭 복귀로 자동 POST 없음, 새 제출로 우회 불가, 409 세 코드와 404만 미확정 해제, 알 수 없는 409·400·415·500·기본 403은 유지, 확정 거절 뒤 다음 완료는 최신 GET + 새 확인창 (hook·screen) |
| 3. 이전 성공·재인증 | 충족 | 재확인 전처리 실패·POST 실패·이탈에도 최초 결과 유지. 재확인 401·역할 403 뒤 App '로그인 상태 확인'(같은 고용주)만으로 결과 복구, 추가 POST·focus 없음. 메모리 이력 없는 완료 상세도 첫 확인 401·403·전처리 실패 뒤 같은 방식으로 복구. 새 완료 첫 401은 재인증 + 새 확인창 필요. 다른 고용주·같은 ID 근로자·로그아웃이면 결과 숨김 (hook·screen·App) |
| 4. 계정·역할·요청 수명 | 충족(D-1 제외) | 다른 고용주·로그아웃·같은 ID 근로자에게 미노출. blur·visibilitychange·pagehide에서 확인창·결과 숨김. 복귀 확인 대기·실패(500·시간 제한)·성공 처리. 일시 실패는 완료 패널만 차단하고 지원자 상세·선정 영역 유지. 계정 변경·이탈 뒤 늦은 응답 무시. 전송 전 중단(rejected)과 전송 후 중단(미확정) 구분 (hook·App) |
| 5. 화면·재조회·포커스 | D-1 외 충족 | 최신 GET 뒤에만 확인창. 이름·근무일·약정 시각·시간대·약정 일급 150,000원(최신 모집값 아님)·급여 이체 아님 안내. 단말 시계 무관. 취소·조기 종료·미선정에는 완료 버튼 없음. 성공 뒤 상세·명단·내 공고 재조회. POST 중 상세 GET 성공·실패에도 같은 패널 DOM·신호 유지. 새로고침 뒤 서버 completedAt 표시. Tab·Shift+Tab 순환, Escape는 전송 없이 닫힘, 배경 inert, 호출 버튼·패널로 포커스 복귀, 사용자가 옮긴 포커스 유지. 완료·취소·조기 종료 확인창 동시 열림 없음(준비 GET 중 포함). 단 D-1 조합(상세 재조회 + blur 없는 focus)에서는 POST가 중단된다 (screen·App) |

## 4. 결함·관찰

- 결함: D-1 한 건(DEFECTS.md). 재현 테스트는 화면·App 각 1건이고 지금은 실패한다.
- 관찰: O-1~O-6(OBSERVATIONS.md). 409 뒤 /me 실패 시 코드가 사라짐(보수적), 기존 완료 결과 확인은 확인창 없이 POST, pageshow는 persisted일 때만 상세 재조회 등이다.

## 5. 테스트 추가 내역(검증자)

새 파일만 추가했다. 기존 테스트 파일과 기대값은 수정하지 않았다.

- `tests/farm-work-completion-support.mjs`: 공용 픽스처. 약정은 07:00~16:00, 150,000원으로, 최신 모집값(08:00~17:00, 120,000원)과 일부러 다르게 둔다.
- `tests/farm-work-completion-api.test.mjs`(62건): 요구 1의 요청 형식, 입력 검증, 세션·역할, CSRF 이상 10종, 중단·시간 제한, 응답 형식, 명확한 거절.
- `tests/farm-work-completion-hook.test.mjs`(51건): 요구 2~4. 중복 클릭, 근무별 분리, 미확정·재확인, 확정 거절 해제 기준, 이전 성공 보존, 재인증 복구, 계정 변경·이탈·복귀.
- `tests/farm-work-completion-screen.test.mjs`(40건): FarmApplicants에 선정·완료·취소·조기 종료 훅을 실제처럼 연결해 요구 5를 확인한다. D-1 재현 1건 포함.
- `tests/farm-work-completion-app.test.mjs`(18건): App 전체 경로. 재인증은 실제 '로그인 상태 확인'(farmAuth.refresh)으로 확인한다. D-1 재현 1건 포함.

## 6. 검증 전후 변경 파일

| 구분 | 검증 전 | 검증 후 |
|---|---|---|
| 운영 코드 | M 8개(App, Farm.css, FarmApplicantCancellation, FarmApplicantEarlyEnd, FarmApplicants, FarmEmployerPostingDetail, farmEmployerModalOwners, README), ?? 3개(신규 src) | 동일(src 152개 해시 동일) |
| 문서 | ?? docs/farm-work-completion-api.md | 동일 |
| 테스트 | 기존 116개 | 동일 + ?? 신규 5개(검증자) |
| 기록 | — | ?? 이 폴더 |
| HEAD·스테이징·인덱스 | 525d647·0·0f61dbd1… | 동일 |

## 7. 미검증 범위

- 모든 HTTP는 모의 fetch다. 실제 서버의 완료 판정(약정 종료 시각·서버 시각), CSRF, 세션, DB 잠금, 최초 completedAt 보존은 실행하지 않았다.
- 포커스, inert, Tab, blur·focus·pagehide·visibilitychange는 jsdom 결과다. 실제 브라우저에서 blur 없이 focus가 오는 빈도(D-1 영향)는 확인하지 않았다.
- 문서의 "근로자 내 근무 완료일자 재조회"는 근로자 화면이 이번 변경 대상이 아니라 실행하지 않았다.
- App에서 POST 진행 중 공고 재조회를 일으키는 사용자 경로를 찾지 못해, 성공 직후 재조회 지연으로 대신 확인했다(O-5).
- 15파일 외 테스트, 전체 npm test, HTTP 통합 테스트, E2E, 변이 검사는 실행하지 않았다. 다른 worktree에는 접근하지 않았다. 의존성 설치·커밋·푸시·병합·스테이징도 하지 않았다.

상세: DEFECTS.md, OBSERVATIONS.md, commands.txt, env.txt, per-file/, bundle-output.txt
