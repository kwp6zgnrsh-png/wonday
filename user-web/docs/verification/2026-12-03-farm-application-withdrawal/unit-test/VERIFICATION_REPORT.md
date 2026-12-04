# 선정 전 지원 취소 단위 검증 (2026-12-03)

판정: **수정 필요.** 결함 5건(심각 1, 낮음 4). W-1 때문에 실제 DB에서는 지원 취소가 저장되지 않는다.

- 브랜치 `codex/farm-application-withdrawal`, HEAD `1f7a1b13e14227e3f8f67d49a039802c9e1e7794`, 시작 시 staged 0 (`before/`)

## 결과

서로 다른 실행을 합산하지 않았다.

| 서버 클래스 | 받은 상태 | 최종 |
|---|---|---|
| ApplicationWithdrawalServiceTest | 9/9 | 40/41 (W-1) |
| ApplicationWithdrawalApiTest | 4/4 | 19/19 |
| JobApplicationServiceTest | 48/48 | 48/48 |
| MyApplicationQueryServiceTest | 83/83 | 83/83 |
| WorkApplicantQueryServiceTest | 67/67 | 67/67 |

서버 실행은 받은 상태 exit 0, 최종 exit 1.

| 프런트 파일 | 받은 상태 | 최종 |
|---|---|---|
| farm-application-withdrawal-api | 6/6 | 76/77 (W-2) |
| farm-application-withdrawal-hook | 4/4 | 49/49 |
| farm-application-withdrawal-screen | 4/4 | 29/32 (W-3, W-4, W-5) |
| farm-application-withdrawal-app | 1/1 | 9/9 |
| farm-app-history-api | 80/80 | 80/80 |
| farm-app-history-hook | 25/25 | 25/25 |
| farm-app-history-screens | 22/24 (T-1) | 24/24 |
| farm-app-history-app | 실행 안 함 | 10/10 |
| farm-applicants-api | 24/24 | 24/24 |
| farm-applicants-screen | 54/54 | 54/54 |
| farm-applicants-app | 실행 안 함 | 6/6 |

실패가 있는 파일만 exit 1, 나머지는 exit 0. 타입 검사 exit 0(`logs/static.log`).
추가한 7개 파일의 이유: 내 지원 조회 훅·화면과 지원자 필터·표시가 직접 바뀌었다.

## 결함

### W-1 (심각) DB 규칙이 취소 사유를 막는다

- 순서: 근로자가 정상적으로 지원 취소 → 서버가 `NOT_SELECTED` + `WORKER_WITHDRAWN` 저장.
- 문제: V15의 `ck_application_not_selected_reason`은 `WORK_CANCELLED`, `RECRUITMENT_CLOSED`만 허용한다. 이후 V16·V17에도 변경이 없고 새 마이그레이션도 없다.
- 예상 결과: 저장이 거절되고 서버는 409 `APPLICATION_CONFLICT`를 보낸다. 화면은 이를 미확정으로 표시하며, 다시 확인해도 같은 거절이 되풀이된다.
- 안내 문서의 "스키마 변경이나 신규 Flyway 파일은 없다"와 맞지 않는다. 새 마이그레이션이 필요하다.
- 재현: `databaseReasonConstraintAllowsWorkerWithdrawn`. 마이그레이션 글자를 읽어 확인했으며 실제 DB에서는 실행하지 않았다.

### W-2 (낮음) 시간대가 없는 기존 공고에서 취소 불가 이유를 보여 주지 못한다

- 서버는 `timeZone: null`과 `WORK_TERMS_UNAVAILABLE`을 보낸다(`job_posting.time_zone`은 NULL 허용).
- 화면 API는 `timeZone`이 글자가 아니면 응답 전체를 오류로 처리한다. "서버에서 시작 시각을 확인할 수 없어요" 대신 "지원 취소 가능 여부를 확인하지 못했어요"가 나온다.
- 원인: `farmApplicationWithdrawalApi.ts`의 `typeof body.timeZone!=="string"`.
- 재현: api 테스트 "기존 기록에 timeZone가 없음".

### W-3 (낮음) 확정 뒤 409에서 최신 상세 재조회 버튼이 없다

- 안내 문서는 "정의된 409는 최신 상세 재조회로 안내한다"고 한다. 실제로는 이유만 나오고 재조회 버튼이 없으며 자동 재조회도 없다. 취소 버튼을 다시 눌러야 준비 조회로 이어진다.
- 원인: `FarmApplicationWithdrawalPanel.tsx`의 재조회 버튼이 `error`·`preview`만 보고 `entry.error`는 보지 않는다.
- 재현: screen 테스트 "확정 뒤 409(선정됨)".

### W-4 (낮음) 취소 결과가 미확정이면 키보드 초점이 사라진다

- 확정 뒤 503이면 초점이 문서 바깥(`body`)으로 빠진다. 성공했을 때만 패널로 되돌린다.
- 원인: 같은 파일 `send()`의 `if(result&&live.current)`.
- 재현: screen 테스트 "미확정이 된 뒤에도 초점이 패널 안에 남음".

### W-5 (낮음) 준비 조회 오류가 상세 재조회 성공 뒤에도 남는다

- 준비 조회 500 → 상세 재조회 성공 → "처리 결과를 확인하지 못했어요"가 그대로 보인다.
- 원인: 같은 파일의 `source` 변경 처리에서 `preview`는 비우지만 `error`는 비우지 않는다.
- 재현: screen 테스트 "준비 조회 오류는 상세 재조회 성공 뒤 남지 않음".

## 받은 상태의 테스트 문제 (기능 결함 아님)

- T-1 farm-app-history-screens 2건. 필터 테스트의 "취소"가 "지원 취소" 버튼을 먼저 찾아 실제 이름 "근무 취소"로 고쳤다. 상세 안내 문구는 새 문구로 바꾸고, "지원 취소" 버튼이 없는지는 새 필터 버튼이 섞이지 않게 상세 안에서 검사한다.

## 확인한 동작 (기준별)

1. PENDING·현재 회차·약정 없음·서버 시각 시작 전만 허용(시작 1마이크로초 전 허용, 시작 시각 거절), PAUSED 허용, 선정 우선 409. 잠금 순서는 mock 호출 기준.
2. 해당 지원의 상태와 사유만 변경, 접수 시각·조건 버전·회차·일정 보존.
3. 저장 값과 화면 표시(목록·상세) '지원 취소'. DB 허용 여부는 W-1.
4. 재지원은 새 ID·다음 회차, 이전 취소 재확인은 영향 없음.
5. CSRF, 전후 본인 확인, 본문 없는 POST, 같은 영수증. 손상된 영수증은 반환하지 않음. POST 본문의 값은 무시.
6. 통신 실패·잘못된 응답·알 수 없는 409는 미확정. 전처리 400·401·403·404·409·429·500으로 풀리지 않음. 자동 POST 없음.
7. 이전 성공 보존, 같은 회원 복구, 다른 회원·같은 ID 고용주·로그아웃에서 숨김과 늦은 응답 차단.
8. 포커스 이동·재조회 중 POST 유지, pagehide·숨김·이탈에서 중단하고 미확정 보존.
9. 명시적 확정, 연속 클릭 POST 1회, Tab·Escape, 성공 뒤 상세·목록 갱신. 예외는 W-3~W-5.

## 관찰 (결함으로 판정하지 않음)

- 취소 POST의 403은 모두 로그인 변경으로 보고 내 지원 화면을 가린다. 보안 토큰만 만료된 403도 같다.
- 준비 GET도 근로자 잠금과 쓰기 잠금을 사용한다. 동시 사용 성능은 통합 범위다.

## 명령

- 서버(farm-api, JDK 21): `./gradlew --offline unitTest --tests *.ApplicationWithdrawalServiceTest --tests *.ApplicationWithdrawalApiTest --tests *.JobApplicationServiceTest --tests *.MyApplicationQueryServiceTest --tests *.WorkApplicantQueryServiceTest`
- 프런트(user-web): `FARM_TEST_VITE_CACHE_DIR=<검증 전용 임시 폴더> FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/<파일>.test.mjs`를 파일마다 실행
- 타입 검사: `node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false`

로그: `logs/as-received`, `logs/server-as-received.log`, `logs/final`, `logs/server-final.log`. `logs/authoring`은 작성 중 실행이라 판정에서 제외했다. 그때 제 테스트 실수(모의 객체 설정, 화면 요소 비교, DB에서 비어 있을 수 없는 시작·종료 시각 검사 2건)를 고치거나 뺐다. 줄 끝 공백은 저장할 때 지웠다.

## 테스트 변경

- 서버 2개, 프런트 지원 취소 4개 파일 끝에 추가. 기존 검사는 그대로다. farm-app-history-screens는 T-1만 변경.
- `farm-login-support.mjs`: 환경 변수를 지정할 때만 Vite 설정 읽기 방식을 바꾸는 2줄 추가.

## 한계

실제 DB(제약·잠금·롤백), 필터 SQL, 보안 필터·CSRF 체인, 실제 브라우저, 통합·E2E·전체 테스트는 실행하지 않았다.

## 보존 확인

브랜치·HEAD·staged·Git index 해시가 전후 같다. 바뀐 기존 파일은 테스트 7개와 도우미 1개뿐이다(`after/changed-files.txt`). 공유 `.vite`는 전후 같다. `.vite-temp`의 수정 시각은 이 검증 사이에 실행한 원래 wonday의 D-4 테스트(17:36)에서 바뀌었고, 이 worktree의 테스트는 runner로 실행했다.
