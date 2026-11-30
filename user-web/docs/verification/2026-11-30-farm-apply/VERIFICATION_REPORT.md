# APP-02 프런트 지원 API 연결 단위 테스트 검증 보고서

- 작성일: 2026-11-30
- 저장소: `C:\Users\HCB\Desktop\wonday`
- 브랜치: `farm-apply`(예상과 같음). HEAD: `be1b0bb`(구현 기준 main과 같음)
- 대상: HEAD 위의 미커밋 구현
  - 수정: `App.tsx`, `Farm.css`, `FarmPostingDetail.tsx`, `farmAuthApi.ts`, `README.md`, `docs/farm-job-list-api.md`
  - 신규(미추적): `farmApplyApi.ts`, `useFarmApplication.ts`, `docs/farm-apply-api.md`
- 운영 코드·의존성·설정은 수정하지 않았다. 브랜치 전환·병합·fetch·pull·rebase·커밋·푸시·PR은 하지 않았다.
- 이전 검증 기록 `2026-11-30-farm-job-list/main-integration-recheck/`는 수정하거나 이동하지 않았다.

## 1. 결론

- 지정한 5개 파일에서 187개가 실행돼 모두 통과했다.
- 운영 코드 결함은 확인되지 않아 `FIX_REQUEST.md`는 만들지 않았다.
- 기존 테스트 2개는 조회 전용 시절의 기대값이라 새 계약에 맞게 갱신했다(5장). 결함이 아니라 의도된 동작 변경 때문이다.
- 결함은 아니지만 기록할 관찰 사항이 4건 있다(6장).

## 2. 실행 결과

명령(user-web 폴더, 브랜치·HEAD는 `run1-command.txt`):

```
node --test tests/farm-apply-api.test.mjs tests/farm-apply-hook.test.mjs tests/farm-job-screens.test.mjs tests/farm-job-list-app.test.mjs tests/farm-login-app.test.mjs
```

| 파일 | 구분 | 실행 | 성공 | 실패 | 제외 |
|---|---|---:|---:|---:|---:|
| `tests/farm-apply-api.test.mjs` | 신규 | 101 | 101 | 0 | 0 |
| `tests/farm-apply-hook.test.mjs` | 신규 | 15 | 15 | 0 | 0 |
| `tests/farm-job-screens.test.mjs` | 갱신(1개 교체, 13개 추가) | 47 | 47 | 0 | 0 |
| `tests/farm-job-list-app.test.mjs` | 갱신(1개 교체, 1개 추가) | 10 | 10 | 0 | 0 |
| `tests/farm-login-app.test.mjs` | 변경 없음(App 회귀 확인) | 14 | 14 | 0 | 0 |
| **합계(기록 실행 1회)** | | **187** | **187** | **0** | **0** |

- 종료 코드는 0이다. 근거: `run1-output.txt`의 `tests 187 / pass 187 / fail 0 / skipped 0`, `exit=0`.
- 파일별 개수를 구한 방법:
  - spec 출력의 최상위 describe 그룹은 각각 한 파일에만 있다. 그룹마다 하위 테스트를 세어 파일별로 합했다. 최상위 단독 테스트는 0개였다.
- 기록 실행 전에 같은 5개 파일로 개발 시험 실행을 1회 했다(TAP, scratchpad). 187개 모두 통과했고, 테스트 코드 수정 없이 기록 실행으로 넘어갔다. 이 결과는 위 수치에 넣지 않았다.
- 재실행은 하지 않았다.
- 이전 Node 193개, Java 84개, P2 34개, main 통합 91개와 합산하지 않는다.
- 모든 HTTP는 기존 `installFetch` 모의를 썼다. 실제 농업·보험 서버에 요청하지 않았다.
- 재사용한 helper: `farm-login-support.mjs`(모의 fetch·jsdom·Vite SSR), `farm-job-support.mjs`, `farm-signup-support.mjs`의 `storageDump`·`captureConsole`. 세 파일은 수정하지 않았다.
- 새로 추가한 helper: `tests/farm-apply-support.mjs`(접수 응답 생성기, URL·UUID 상수, 20초·15초 가짜 타이머). `*.test.mjs`가 아니라 단독 실행되지 않는다.

## 3. 새로 검증한 항목

### 3.1 API (`farm-apply-api.test.mjs`, 101개)

- **요청 형식**:
  - 순서는 `/me` → CSRF → `/me`(POST 직전) → `POST /api/farm/job-postings/7/applications` → `/me`이다.
  - POST·same-origin·no-store·redirect=error를 쓴다.
  - 헤더는 Accept, Content-Type JSON, Idempotency-Key, CSRF 4개뿐이다.
- **본문**: `{schedules:[{workScheduleId, termsVersion}]}`만 보낸다.
  - 입력에 memberId·canApply 등이 섞여 있어도 제외된다.
  - 회원 ID는 URL·본문에 없다. 조건 버전은 받은 값 그대로 보낸다. 100개는 허용된다.
- **결과 객체**: 성공 결과와 하위 항목이 동결(freeze)되고, 서버 값이 그대로 담긴다. 200은 status 200으로 구분된다.
- **입력 거절**(16종, fetch 0회, 400·미확정 아님):
  - 회원 ID·공고 ID가 정수가 아님
  - 키가 v1·빈 값·variant 오류
  - 일정 0개·101개·중복, 조건 버전 0·문자열, 일정 ID 소수·null, schedules가 배열이 아님, 요청이 null
- **세션**:
  - 요청 전 `/me`가 401·다른 근로자·고용주면 CSRF·POST가 없고, 미확정으로 보지 않는다.
  - CSRF 조회 중 계정이 바뀌면(POST 직전 `/me`) POST가 없다.
  - 201 응답 뒤 `/me`가 다른 회원·401·고용주·네트워크 오류면 성공으로 반환하지 않는다(미확정·세션 오류).
- **CSRF**: 모의 fetch로 실제 `/api/farm/auth/csrf` 경로를 거쳐 기존 공통 검증과 지원 전용 허용목록을 함께 확인했다.
  - 아래 14종은 POST가 없고 미확정으로 보지 않는다.
    - 발급 403·500, 이름 없음, 빈 토큰·숫자 토큰, HTML, 깨진 JSON, 네트워크 오류
    - 공통 검증이 막는 이름: Cookie, Authorization, Content-Type, 공백 포함
    - 공통 검증은 통과하지만 지원 허용목록 밖인 이름: X-Custom-Token, Idempotency-Key
  - `x-xsrf-token`은 허용되고 그 이름으로 전송된다. CSRF는 요청마다 새로 조회한다.
- **요청 키**:
  - `createFarmApplyKey`는 UUID v4이고 20회 모두 다르다.
  - `randomUUID`가 없으면 `getRandomValues`로 v4·variant 비트를 맞춘다(0xff로 채운 경우 포함).
  - 둘 다 없으면 키를 만들지 않고 `FarmApplyError`를 낸다.
- **성공 응답 검증**: 아래 22종은 정상 접수로 처리하지 않는다(미확정, POST 1회).
  - 공고 ID 불일치, applications 없음
  - 일정 누락·추가·중복·미요청, 조건 버전 불일치
  - SELECTED·소문자 pending, 지원 ID 0·중복, 회차 0·문자열
  - 접수 시각: 오프셋 없음·존재하지 않는 날짜·초 없음·숫자
  - 깨진 JSON·비JSON·빈 본문 201, 202, 204
  - 반대로 Z·+09:00·소수 초와 응답 순서 차이는 허용된다.
- **확정된 거절**(14종): 정해진 안내만 쓰고 서버 message(HTML 포함)는 쓰지 않는다. 미확정이 아니다.
  - 409: SCHEDULE_TERMS_CHANGED·ALREADY_APPLIED·ALREADY_CONFIRMED·CAPACITY_FULL·RECRUITMENT_PAUSED/CLOSED/CANCELLED·SCHEDULE_STARTED·IDEMPOTENCY_KEY_CONFLICT·APPLICATION_ROUND_EXHAUSTED
  - 404: JOB_POSTING_NOT_FOUND·WORK_SCHEDULE_NOT_FOUND
  - 400·415: INVALID_REQUEST
  - 403(보안 확인 만료)은 세션 오류이면서 확정된 거절이다.
- **미확정**(같은 키 확인 대상): 서버 원문·HTML을 노출하지 않고, 자동 재전송하지 않는다.
  - 409 APPLICATION_CONFLICT·알 수 없는 코드·본문 없음, 500, 502 HTML, 503, 429, 400 알 수 없는 코드, POST 네트워크 오류
  - POST 대기 중 20초 시간 초과(신호 중단)
- **POST 전 실패와 POST 이후 미확정 구분**: CSRF 대기 중 20초 시간 초과는 POST 없이 미확정 아님으로 끝난다. 호출자가 중단하면 POST 신호도 중단된다. 성공 후 타이머는 정리된다.

### 3.2 훅 (`farm-apply-hook.test.mjs`, 15개)

- **중복 호출**: 동기로 두 번 호출해도 POST는 1회이고, 두 번째는 null이다. 진행 중에는 submitting이다.
- **스냅샷**:
  - 일정 ID 오름차순(103·101 → 101·103)으로 고정하고 조건 버전은 그대로 둔다.
  - 호출 뒤 원본 배열을 바꿔도 재확인 본문은 처음 그대로다.
- **미확정(500)**:
  - 새 지원과 reset이 막힌다.
  - retry는 같은 키·같은 본문으로 보내고, CSRF는 새로 받는다(csrf-1 → csrf-2). 200이 오면 success로 바뀐다.
  - 재확인도 실패하면 uncertain을 유지하고 같은 키를 쓰며, 자동 재전송은 없다.
- **성공 후 재확인 200**: 같은 키·본문으로 보내고 지원 ID·회차·최초 시각이 같다.
- **성공 유지**: 이미 확인된 성공은 재확인이 500·형식 오류로 실패해도 success와 기존 결과가 남는다.
- **409 SCHEDULE_TERMS_CHANGED**:
  - rejected가 되고 retry·submit이 막힌다(같은 키 재전송 없음).
  - reset 후 다시 지원하면 새 키와 새 조건 버전을 쓴다.
- **POST 전 실패**(CSRF 403)는 rejected이고 미확정이 아니다. 성공 후 reset하면 다음 지원은 새 키를 쓴다.
- **늦은 응답**: 계정 변경, 공고 변경, unmount 시 대기 POST가 중단된다. 늦은 성공이 와도 표시되지 않고 submit 결과는 null이다. 이전 공고의 결과와 키는 다른 공고에서 보이지 않는다.
- **보관 범위**: 키와 일정 스냅샷이 localStorage·sessionStorage·console에 남지 않는다.

### 3.3 상세 화면 (`farm-job-screens.test.mjs` 추가 13개 + 교체 1개)

- **교체한 기존 테스트**:
  - 선택 전 지원 버튼이 비활성이고 "지원할 날짜를 선택해 주세요"를 표시한다.
  - 선택하면 "1개 날짜에 지원하기"로 활성화되고, 선택만으로는 POST가 없다. 해제하면 다시 비활성이다. 모의 근무 내역도 없다.
- **신규 지원**:
  - 지원 버튼을 눌렀을 때만 POST하고, 본문은 오름차순과 조건 버전을 지킨다.
  - 201 뒤에는 "지원 접수 완료", 지원 번호·회차, 접수 시각(한국 시간), 날짜·"접수 당시 지원 대기", "최초 접수 결과…이후 선정·취소 상태는 지원 내역에서 확인" 안내를 표시한다.
  - 선정·확정으로 오해할 문구가 없다. 상세를 재조회하고, 완료 콜백은 1회(201)이며, 선택이 해제된다.
- **접수 결과 다시 확인**: 같은 키·본문으로 보내고, 200이면 "기존 접수 결과 확인"이며 지원 번호가 유지된다.
- **미확정(500)**:
  - 날짜·지원 버튼·"최신 일정 다시 조회"가 모두 비활성이고, 상세 재조회와 자동 재전송이 없다. 서버 원문도 표시하지 않는다.
  - "같은 요청으로 접수 확인"은 같은 키·본문으로 보내고, 201이면 완료를 표시한다.
- **조건 충돌 409**:
  - 정해진 안내와 "최신 조건 확인하고 다시 선택"을 보여주고, 같은 요청 확인 버튼은 없다.
  - 누르면 POST 없이 상세만 재조회하고, 선택과 안내가 해제된다.
  - 다시 선택해 지원하면 새 키와 최신 조건 버전(2)을 쓴다.
- **다른 확정 거절**: 이미 지원·정원 충족 409는 "최신 조건 확인하고 다시 선택", 공고 없음 404는 "최신 일정 확인하고 다시 선택"을 보여준다.
- **후속 조회 실패**: 접수 성공 뒤 상세 재조회가 500이어도 접수 성공 결과가 남는다.
- **중복 클릭**: 지원 버튼을 연속으로 눌러도 POST는 1회이고, "지원 접수 확인 중…"이 비활성으로 표시된다.
- **선택 제한**: 지원 불가 날짜는 선택되지 않는다. 101개 중 100개까지만 선택돼 100개를 전송하고, 101번째와 지원 불가 일정은 포함되지 않는다.
- **응답 후 계정 변경**: 접수 완료를 표시하지 않고, 완료 콜백도 없다. "로그인 상태 다시 확인"을 누르면 세션 확인 콜백이 호출된다.
- **unmount**: POST 대기 중 unmount되면 늦은 성공이 와도 완료 콜백이 없다.
- **보관 범위**: 요청 키가 브라우저 저장소에 남지 않는다.
- **기존 테스트 유지**: P2 날짜 표시 회귀 9개(변환 7, 상세 2)를 포함해 역할·오류·늦은 응답·찜·목록 서버 모드 테스트가 그대로 통과했다.

### 3.4 App (`farm-job-list-app.test.mjs` 교체 1개 + 추가 1개, `farm-login-app.test.mjs` 14개)

- **교체한 기존 테스트**:
  - 카드를 누르면 상세를 요청하고, 날짜 선택만으로는 POST·접수 완료가 없다.
  - 지원 버튼을 누르면 `POST /api/farm/job-postings/1/applications`가 1회 나가고, 본문은 일정 11·버전 1이다.
  - "지원 접수 완료·지원 번호 9001 · 1회차"와 "지원 접수를 완료했어요." 알림이 표시된다.
  - 목록과 상세를 각각 다시 조회하고, 모의 근무 내역(`onday-works-v2`)은 바뀌지 않는다.
- **추가한 테스트**: 접수 뒤 목록·상세 재조회가 모두 500이어도 접수 성공 결과가 남는다. 재확인 200이면 "기존 접수 결과 확인"과 "최초 접수 결과를 확인했어요." 알림을 표시하고, 같은 키를 쓴다.
- **기존 회귀**: 역할, 로그인, 고용주 목록 미요청, 다음 페이지, 회원별 찜(farm-job-list-app 8개)과 농업 로그인·세션 복원·로그아웃·보험 로그인 분리(farm-login-app 14개)가 그대로 통과했다.

## 4. 소스로만 확인한 내용

- 서버 `ApplicationErrorHandler`·`JobApplicationService`의 코드와 HTTP 상태가 프런트의 거절 목록과 맞는다.
  - `WORKER_ROLE_REQUIRED`는 403이라 프런트에서는 세션 오류로 처리된다.
  - `APPLICATION_CONFLICT` 409와 `INTERNAL_SERVER_ERROR` 500은 미확정으로 분류된다.
- 서버 `ApplyJobPostingResponse`의 필드(jobPostingId, applicationId, workScheduleId, applicationRound, status, appliedTermsVersion, 오프셋 포함 appliedAt)가 프런트 검증과 맞다.
- `farmAuthApi.ts`의 변경은 기존 `csrfHeaders`를 `getFarmCsrfHeaders`로 공개한 것뿐이다. 로그인·로그아웃·회원가입 흐름은 바뀌지 않았다(`farm-login-app` 14개 통과로 회귀도 확인).
- `App.tsx`의 변경은 `onApplied`에서 목록 새로고침과 알림을 하는 부분뿐이다. 보험 코드는 바뀌지 않았다.

## 5. 변경한 기존 테스트와 그 근거

| 파일·테스트 | 변경 전 기대 | 변경 후 기대 | 근거 |
|---|---|---|---|
| `farm-job-screens.test.mjs` "날짜 선택은 선택 표시만…" → "날짜 선택만으로는 POST·접수 완료 없음…" | "온라인 지원은 준비 중이에요" 표시, `지원하기` 버튼 없음, 쓰기 요청 없음, 지원 완료 문구 없음, 근무 내역 저장 없음 | 선택 전 지원 버튼 비활성, 선택 후 "1개 날짜에 지원하기" 활성, "최대 100개" 안내, 선택만으로 쓰기 요청 없음, 지원 완료 문구 없음, 해제 시 다시 비활성, 근무 내역 저장 없음 | `docs/farm-apply-api.md`: 실제 지원 버튼 연결, 1~100개 선택. "준비 중" 문구와 "버튼 없음"은 새 화면에 없어 기대값만 바꿨다. 나머지 단언은 유지·강화했다 |
| `farm-job-list-app.test.mjs` "카드 클릭 → … 지원 완료가 되지 않음" → "… 지원 버튼 → POST 201·접수 결과·목록 재조회…" | "온라인 지원은 준비 중이에요" 표시, 지원 완료 없음, 근무 내역 저장 없음, 쓰기 요청 없음 | 날짜 선택까지는 쓰기 요청·지원 완료 없음(유지). 이어서 지원 버튼 → 지원 POST 1회·본문·접수 결과·완료 알림·목록·상세 재조회, 근무 내역 저장 없음(유지) | 같은 문서: App이 성공한 접수 뒤 목록을 새로 읽고 완료 안내를 표시 |

- mock: 기존 helper는 바꾸지 않았다. 두 테스트에 CSRF와 지원 POST 모의 응답만 추가했다.
- 기존 단언을 지워서 통과시킨 것은 없다. 위 두 행의 "준비 중" 문구 단언만 새 화면에 맞춰 바뀌었다.
- 참고: "'최신 일정 다시 조회'는 실제 재요청, 조건 버전이 바뀌면 이전 선택은 유효하지 않음" 테스트는 그대로 통과한다.
  - 다만 새 구현은 재조회 버튼이 선택을 직접 비우므로(`review`), 이 테스트는 버전 키 비교만을 따로 증명하지 않는다.
  - 버전 변경 후 재선택하면 새 버전으로 전송되는 것은 3.3의 409 테스트가 확인한다.

## 6. 운영 코드 결함과 관찰 사항

운영 코드 결함: 없음.

관찰 사항(결함으로 분류하지 않음, 테스트로 단언하지 않은 소스 확인):

1. **POST가 401로 끝난 경우의 분류**
   - 현상: 응답 뒤 `/me`도 401이 되므로, 401 응답 분기에 도달하기 전에 "미확정·세션 오류"로 분류된다.
   - 영향: 화면에는 "로그인 상태 다시 확인"과 "같은 요청으로 접수 확인"이 함께 나온다. 같은 키로 확인하는 보수적인 처리라 접수 중복 위험은 없다.
   - 관련 파일: `farmApplyApi.ts`의 POST 후 `requireWorker`.
2. **접수 성공 뒤 상세 재조회가 세션 오류일 때**
   - 현상: 상세 재조회가 401·403·계정 변경이면 `!sessionError` 조건 때문에 접수 결과 영역이 숨겨진다.
   - 계정 변경일 때는 다른 계정에 결과를 보이지 않는 것이라 적절하다. 다만 같은 계정의 단순 세션 만료일 때도 숨겨진다.
   - 비세션 오류(500)에서 결과가 유지되는 것은 테스트로 확인했다.
3. **새로고침 후 키 복구 없음**: 요청 키를 화면 메모리에만 보관하므로 새로고침·화면 종료 뒤에는 같은 키로 확인할 수 없다. 문서에 명시된 범위라 결함이 아니다.
4. **여러 창 동시 지원**: 두 창에서 각각 새 키로 같은 날짜에 지원하는 경우는 서버의 중복 지원 검사가 최종 기준이다(문서 명시). 이번에는 검증하지 않았다.

## 7. 사용자 수동 확인 (자동 테스트와 별도)

사용자가 로컬 프런트에서 직접 확인했다고 알려준 항목이다. 이번 자동 테스트 수치에는 포함하지 않는다.

- 신규 지원 201
- 동일 요청 재확인 200
- 조건 버전 충돌 409
- 최신 조건 확인 후 재지원

## 8. 검증하지 못한 범위

- 실제 농업 서버·DB:
  - 접수 저장, Idempotency-Key 처리, 회차 증가
  - 조건 버전 비교, 정원·중복 검사, 트랜잭션·잠금
- 실제 Security 체인: CSRF 검증, FARMSESSION, 역할 403, Vite 프록시 경로
- 실제 브라우저: 렌더링, 접수 시각의 로캘 표시, 버튼 중복 클릭 타이밍, 개발자 도구에서의 경로 차단
- 여러 탭·여러 창의 동시 지원, 세션 확인과 POST 사이의 원자성
- 보험 안내 분기, 실제 지원 내역(APP-04) 조회 연결. 이번 범위 밖이다.
- 지정한 5개 외의 테스트, 빌드·tsc·ESLint, Java·보험 API 테스트, 커버리지

## 9. 추가·수정한 파일

추가:
- `user-web/tests/farm-apply-support.mjs`
- `user-web/tests/farm-apply-api.test.mjs`
- `user-web/tests/farm-apply-hook.test.mjs`
- `user-web/docs/verification/2026-11-30-farm-apply/`
  - `VERIFICATION_REPORT.md`
  - `run1-command.txt`(명령·브랜치·HEAD)
  - `run1-output.txt`(전체 출력·종료 코드)

수정:
- `user-web/tests/farm-job-screens.test.mjs`(import 추가, 테스트 1개 교체, describe "FarmPostingDetail 지원 접수 (APP-02)" 13개 추가)
- `user-web/tests/farm-job-list-app.test.mjs`(import 추가, 테스트 1개 교체, 1개 추가)

운영 코드, 의존성, 설정, 기존 helper(`farm-login-support.mjs`·`farm-job-support.mjs`·`farm-signup-support.mjs`), 기존 검증 기록은 수정하지 않았다.
