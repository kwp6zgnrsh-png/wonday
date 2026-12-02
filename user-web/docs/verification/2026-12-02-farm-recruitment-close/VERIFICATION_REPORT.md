# 검증 보고서: WORK-05 일반 모집 마감 프런트 연결 (2026-12-02)

- 작성: 독립 검증(Claude)
- 대상: `C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday`, 브랜치 `codex/farm-recruitment-close`
- HEAD: `6d02286a6b98cb60667cd91a411462928ea0d9a2`(기준 main 6d02286과 같음)에 미커밋 변경이 얹힌 상태
- 성격: 모의 fetch·React/jsdom 단위 테스트와 타입 검사·ESLint 결과다. 다음은 검증하지 않았다.
  - 실제 서버·DB·Security 체인·브라우저 통합
  - main 통합 후 검증
- 이 수치는 다른 검증 실행과 합산하지 않는다.

## 1. 결론

- **확정 결함 1건(D-1, `FIX_REQUEST.md`)**: 모집 마감 훅이 창 blur·focus 때 고용주 상세 전체를 숨긴다. 그 결과 다음 두 가지가 생긴다.
  - 진행 중인 기존 지원자 선정 POST가 중단된다.
  - 보던 지원자 상세 위치가 사라진다.
  - 기준 main의 App·상세 코드에서는 같은 테스트가 통과하므로 이번 변경으로 생긴 회귀다.
- 모집 마감 기능 자체: 요청서 중점 항목을 신규 테스트 149건으로 확인했고 모두 통과했다. 운영 로직 변이 13종도 모두 검출됐다.
- 기존 영향 테스트 44건은 기준선과 최종 실행 모두 통과했다. 이 44건에는 blur·focus 중 선정 경로를 다루는 테스트가 없어 D-1을 잡지 못한다.

## 2. 보존 확인

| 항목 | 실행 전(09:24:52) | 실행 후(09:46:57) |
|---|---|---|
| 브랜치·HEAD | codex/farm-recruitment-close · 6d02286 | 같음 |
| 스테이징 | 0 | 0 |
| index sha256 | `622d1846…269470` | 같음 |
| 운영 코드 해시(user-web/src, farm-api/src/main, 478개) | src-hashes-before.txt | src-hashes-after.txt와 `cmp` 동일 |
| `git diff --check` | — | 통과 |

- 커밋·푸시·병합·브랜치 전환은 하지 않았다.
- 서버·DB를 실행하지 않았고 실제 .env·키·토큰을 읽지 않았다.
- 조건 재확인 worktree와 다른 worktree에는 명령을 실행하지 않았다. `node_modules` 연결 대상은 테스트 실행 시 읽기만 했고, Vite 캐시는 이 worktree로 지정했다.

## 3. 타입 검사·ESLint

| 항목 | 명령 | 결과 |
|---|---|---|
| TypeScript | `tsc -p tsconfig.app.json --noEmit --incremental false` | exit 0, 출력 없음 |
| ESLint | 변경 소스 5개 + 신규 테스트 5개 + 변경 support 1개, `--no-cache` | exit 0, 출력 없음 |

ESLint 설정은 `ts`·`tsx`에만 규칙을 지정하므로, `.mjs` 테스트는 구문 확인 수준이다.

## 4. 테스트 결과(파일별 단독 실행, `per-file/summary.txt`)

### 4.1 신규 테스트

| 파일 | 테스트 | 통과 | 실패 | 취소 | skip | todo |
|---|---:|---:|---:|---:|---:|---:|
| farm-recruitment-close-api.test.mjs | 91 | 91 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-hook.test.mjs | 23 | 23 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-screen.test.mjs | 27 | 27 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-app.test.mjs | 10 | 8 | **2(D-1 재현)** | 0 | 0 | 0 |
| 신규 합계 | 151 | 149 | 2 | 0 | 0 | 0 |

순차 묶음 공식 실행(`node-new-final-output.txt`)도 151/149/2, exit 1로 같다.

### 4.2 기존 영향 테스트

| 파일 | 선정 이유 | 기준선 | 최종 |
|---|---|---|---|
| farm-employer-app.test.mjs | App으로 고용주 내 공고·공고 상세(`FarmEmployerPostingDetail`)를 렌더링한다. 상세에 패널과 `!ready` 분기가 추가됐다. pagehide·pageshow 사례를 포함한다. | 묶음 44 중 18 | 18/18 |
| farm-applicants-app.test.mjs | App 공고 상세 → '이 날짜 지원자 조회' 경로다. 상세의 조기 반환 영향을 받는다. | 6 | 6/6 |
| farm-selection-app.test.mjs | App 상세 → 지원자 상세 → 선정 경로다. App에 새 훅이 같은 고용주 조건으로 추가됐다. | 6 | 6/6 |
| farm-login-app.test.mjs | App 로그인·로그아웃·회원 전환이 `useFarmRecruitmentClose(memberId)` 입력을 바꾼다. | 14 | 14/14 |
| 기존 합계 | | 44/44, exit 0 | 44/44, exit 0 |

- 기준선은 신규 테스트 작성 전에 실행했다. Vite cacheDir 옵션은 추가한 뒤였다.
- 기존 테스트의 기대값과 모의 응답은 바꾸지 않았다. 변경한 것은 `farm-login-support.mjs`의 cacheDir 선택 옵션뿐이다.
- 실행하지 않은 기존 테스트:
  - App을 고용주로 렌더링하지만 공고 상세에 들어가지 않는 테스트(farm-job-create-app, farm-job-list-app, farm-salary-app, farm-app-history-app 등)
  - 전체 npm test

## 5. 중점 검증 대응

| 영역 | 확인한 내용 | 테스트 |
|---|---|---|
| 사전 조회·동의 | 요청 전후 /me, preview 공고·일정·근무일·상태·64자리 해시 | api "preview 조회" |
| | 대상 ID 중복(지원·근로자·근무), 상태 조합, 확정(취소 제외)·대기 합계, 잘못된 값 26종 거절 | api |
| | 확인창 열기·돌아가기·배경·Escape는 POST·CSRF 없음 | screen |
| | 명시적 확정에만 POST | screen, app |
| CSRF·키 | /me → CSRF → /me → POST → /me 순서 | api, screen |
| | X-CSRF-TOKEN·X-XSRF-TOKEN만 허용, 다른 이름·공백·403 → POST 없음 | api |
| | same-origin·no-store·redirect:error·signal·20초 제한 | api |
| | UUID v4 자동 생성, 본문은 expectedTargetsVersion만(섞인 ID·인원·시각 미전송) | api |
| | 재확인은 최초 키·본문, 명확한 실패 뒤 새 preview·새 키 | hook, screen, app |
| 정상·반복·상태 | 최초 200과 같은 키 재확인 200 | hook, screen |
| | 0명·정원 미달·PAUSED·단말 시각 2030 | api, screen |
| | CLOSED 기존 상태 확인(null 쌍·이력 있음) | api, screen |
| | REMOVED 새 마감 차단과 보관 키 재확인 | api, screen |
| | 재개·취소 뒤 과거 키는 당시 스냅샷으로 대조 | hook |
| | '요청 당시' 결과와 현재 상태 구분 | screen |
| | 성공 뒤 내 공고 재조회와 날짜 '마감' 표시 | app |
| 409 | TARGETS_CHANGED·WORK_STATE_CONFLICT·IDEMPOTENCY_KEY_CONFLICT·RECRUITMENT_CANCELLED 등 코드별 안내 | api, screen, app |
| | 자동 POST·자동 키 변경 없음, 새 preview·새 확인창·새 확인값으로만 다음 POST | api, screen, app |
| 미확정·성공 보존 | 통신 오류·5xx·잘못된 성공 응답 12종·성공 후 세션 실패 → 미확정 | api, hook |
| | 새 키로 우회 불가 | hook, screen |
| | 재확인의 /me·CSRF·401·403·409가 선행 미확정을 지우지 않음 | hook, screen |
| | 이전 성공을 lastSuccess로 보존하고, 새 요청의 미확정을 성공으로 덮지 않음 | hook, screen |
| | 최초 POST 401 → 재인증 뒤 새 명단 경로 | hook, screen, app |
| 이탈·계정 | 중복 클릭 1회, 여러 날짜 동시 쓰기 방지 | hook, screen |
| | 전처리 중 hidden·blur·pagehide·언마운트 → POST 없음 | hook, screen |
| | 늦은 /me·CSRF·preview·POST 응답 무시 | api, hook, screen |
| | 전송 뒤 이탈은 미확정 | hook, screen |
| | 복귀 시 /me만 호출, 자동 POST 없음 | hook, app |
| | 다른 회원·로그아웃에 이전 기록 미노출 | hook, screen, app |
| | 저장소·URL·로그에 키·확인값·토큰 없음 | 모든 신규 테스트 afterEach |

서버 계약 대조(소스만 읽음):
- 경로 `/api/job-postings/{id}/schedules/{id}/recruitment-close[/preview]`(프록시 `/api/farm`)
- 응답 필드, 확정 인원 산정(근무 있음·CANCELLED 제외), 대기는 PENDING
- `WorkChange.Type`(CANCELLED·EARLY_ENDED)과 COMPLETED
- UUID v4·64자리 hex 검사, 오류 코드
- CLOSED 재요청 시 null 이력, 같은 키 재요청 시 저장된 최초 응답 반환

위 항목에서 프런트 검증 규칙과의 불일치는 찾지 못했다.

## 6. 변이 확인(`mutation-output.txt`)

- 실행 위치: 저장소 밖 임시 사본. 작업 폴더 파일은 바꾸지 않았다.
- 변이 없는 기준 실행은 149/149 통과다. D-1 재현 2건은 이 실행에서 제외했다.
- 다음 운영 로직 변이 13종이 모두 신규 테스트 실패로 검출됐다.
  - lastSuccess 버림
  - 세션 차단 중 lastSuccess 노출
  - 재확인 실패가 미확정 해제
  - 미확정 중 새 키 허용
  - 본문에 인원 추가
  - 두 번째 /me 생략
  - 미선정 인원 대조 제거
  - 409를 미확정으로 분류
  - 확인창 없이 자동 제출
  - 전송 뒤 이탈을 미전송으로 처리
  - 숨김 시 확인창 유지
  - 근로자 중복 검사 제거
  - 회원 필터 제거
- 첫 변이 실행은 사본에 저장소 `shared/`가 없어 App 파일이 로드되지 않아 무효로 처리했다. 고친 재실행 결과만 보관했다.

## 7. 결함·관찰

- D-1(확정): `FIX_REQUEST.md`. 재현 기록은 `defect-d1/`에 있다.
- 관찰 O-1~O-6: `OBSERVATIONS.md`
  - O-1: 세션 차단된 거절 뒤 lastSuccess 비표시
  - O-2: 중단 뒤 CSRF 시도
  - O-3: focus만으로 상세 일시 차단
  - O-4: 403 분류
  - O-5: 실행 환경
  - O-6: 검증자 측 테스트 수정

## 8. 미검증 범위

- 실제 서버·DB·Security 체인의 응답과 잠금. 동시 마감, 명단 변경 경쟁을 포함한다.
- 실제 브라우저의 blur·focus·visibility·bfcache 발생 시점과 새로고침 이후 동작(계약상 키 복원 없음)
- App 수준의 로그아웃 버튼 경로. 계정 변경은 /me 응답 전환과 '로그인 상태 확인'으로만 확인했다.
- 지정 외 App 테스트와 전체 테스트, main 통합 후 상태
- D-1 수정 후 재검증(수정 전이므로 해당 없음)

## 9. 작성·변경한 파일

- 신규 테스트:
  - `user-web/tests/farm-recruitment-close-support.mjs`
  - `farm-recruitment-close-api.test.mjs`
  - `farm-recruitment-close-hook.test.mjs`
  - `farm-recruitment-close-screen.test.mjs`
  - `farm-recruitment-close-app.test.mjs`(D-1 재현 2건 포함)
- 변경 테스트 도우미: `user-web/tests/farm-login-support.mjs`
  - `viteServer`가 `FARM_TEST_VITE_CACHE_DIR`이 있으면 cacheDir로 쓰도록 했다.
  - 값이 없으면 이전과 같다. 기대값 변경은 없다.
- 기록(이 폴더):
  - VERIFICATION_REPORT.md, FIX_REQUEST.md, OBSERVATIONS.md, commands.txt
  - preserve-before·after.txt, src-hashes-before·after.txt
  - tsc-output.txt, eslint-output.txt
  - node-existing-baseline-*.txt, node-new-final-output.txt, node-existing-final-output.txt, node-final-meta.txt
  - per-file/, defect-d1/, mutation-output.txt, mutation-script.sh
- 운영 코드·계약 문서·README는 수정하지 않았다.
