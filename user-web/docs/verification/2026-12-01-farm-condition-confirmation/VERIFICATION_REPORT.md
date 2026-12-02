# 검증 보고서: 근로자 조건 재확인 API 프런트 연결

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-condition-confirmation\wonday`, 브랜치 `codex/farm-condition-confirmation`, HEAD `8936427` + 미커밋 구현

이 결과는 이번 실행만의 수다. 다른 기능·이전 검증 결과와 합산하지 않는다. 기준선 211개는 기존 테스트이며 신규 기능의 통과 결과가 아니다.

## 1. 시작 전 상태(요청과 일치)

| 항목 | 요청 | 실제 |
|---|---|---|
| 경로 | farm-condition-confirmation worktree | `C:/Users/HCB/.codex/worktrees/farm-condition-confirmation/wonday` |
| 브랜치 | codex/farm-condition-confirmation | 같음 |
| HEAD | 8936427(PR #76 병합 포함) | `89364273cd944a5a88bd110b128bd3c2d091f1ff` |
| 스테이징·병합 | — | 스테이징 0, 병합 대기 없음 |
| 미커밋 구현 | 보존 | 수정 4개(README·App·FarmApplicationHistory·useFarmApplicationHistory), 신규 4개(API·훅·패널·안내 문서) |
| env 파일 | — | `user-web/.env.example`만 있음(열지 않음) |

## 2. 실행 범위

신규(검증자 작성)

- `tests/farm-condition-confirmation-support.mjs`(픽스처, 단독 실행 안 됨)
- `tests/farm-condition-confirmation-api.test.mjs`
- `tests/farm-condition-confirmation-hook.test.mjs`
- `tests/farm-condition-confirmation-screen.test.mjs`
- `tests/farm-condition-confirmation-app.test.mjs`

영향 기존 테스트 6개와 선정 근거

| 파일 | 근거 |
|---|---|
| farm-app-history-api | 내 지원 조회 API. 패널이 같은 상세 타입·세션 오류 판정을 쓴다 |
| farm-app-history-hook | `useFarmApplicationHistory.ts`의 상세 조회가 직접 바뀌었다(숨김 제거·복귀 재조회) |
| farm-app-history-screens | `FarmApplicationHistory.tsx`가 바뀌었다(패널 연결, 확인일시 라벨, 준비 중 문구) |
| farm-app-history-app | App의 내 근무·MY 지원 내역 연결이 바뀌었다 |
| farm-applicants-screen | `FarmApplicants.tsx`가 바뀐 `FarmApplicationHistory.tsx`에서 `ConditionPanel`을 import한다. 확인일시 라벨 테스트가 있다 |
| farm-insurance-guide-app | App에서 내 근무 이동·조회 대기 중 로그아웃을 다룬다. 내 지원 목록을 모의한다 |

그 밖의 테스트·전체·통합·백엔드 테스트는 실행하지 않았다.

## 3. 실행 결과

명령·시각·종료 코드: `node-commands.txt`

### 3.1 기준선(신규 테스트 작성 전, 영향 기존 6개)

| 파일 | 실행 | 통과 |
|---|---:|---:|
| farm-app-history-api | 80 | 80 |
| farm-app-history-hook | 25 | 25 |
| farm-app-history-screens | 24 | 24 |
| farm-app-history-app | 10 | 10 |
| farm-applicants-screen | 54 | 54 |
| farm-insurance-guide-app | 18 | 18 |
| 합계 | 211 | 211 |

### 3.2 run1: 공식 실행(순차, `--test-concurrency=1`)

신규 기능 테스트

| 파일 | 실행 | 통과 | 실패 | 취소 | skip | todo |
|---|---:|---:|---:|---:|---:|---:|
| farm-condition-confirmation-api | 58 | 58 | 0 | 0 | 0 | 0 |
| farm-condition-confirmation-hook | 25 | 25 | 0 | 0 | 0 | 0 |
| farm-condition-confirmation-screen | 35 | 35 | 0 | 0 | 0 | 0 |
| farm-condition-confirmation-app | 8 | 8 | 0 | 0 | 0 | 0 |
| 신규 소계 | 126 | 126 | 0 | 0 | 0 | 0 |

영향 기존 테스트(기대값 변경 없음, 기준선과 같은 수)

| 파일 | 실행 | 통과 | 실패 |
|---|---:|---:|---:|
| farm-app-history-api | 80 | 80 | 0 |
| farm-app-history-hook | 25 | 25 | 0 |
| farm-app-history-screens | 24 | 24 | 0 |
| farm-app-history-app | 10 | 10 | 0 |
| farm-applicants-screen | 54 | 54 | 0 |
| farm-insurance-guide-app | 18 | 18 | 0 |
| 영향 소계 | 211 | 211 | 0 |

- 러너 요약: tests 337, pass 337, fail 0, cancelled 0, skipped 0, todo 0, 종료 코드 0.
- 같은 describe 이름("409·거절")이 api·hook 파일에 함께 있어 집계 스크립트가 섞었다. 출력 순서와 단독 실행 수로 api 58, hook 25로 보정했다.
- 반복문으로 만드는 테스트가 있어 실행 수가 소스의 `test(` 줄 수보다 많다.

### 3.3 run2: 안정성 확인

- 신규 4개만 순차로 다시 실행했다.
- tests 126, pass 126, fail 0, 종료 코드 0.
- run1과 합산하지 않는다.

## 4. 기존 테스트 변경

없다. 영향 기존 6개 파일의 해시는 실행 전후 같다. 기대값을 바꾸지 않았다.

## 5. 중점 확인 결과

| # | 요청 항목 | 결과 | 근거(파일) |
|---|---|---|---|
| 1 | /me → CSRF → /me → POST → /me, 허용 CSRF 헤더, 본문 termsVersion만, same-origin·no-store·redirect:error·20초·중단 | 통과 | api: 순서·onSent 위치, X-CSRF-TOKEN·X-XSRF-TOKEN, 그 밖의 이름·빈 토큰은 POST 전 거절, 요청 값 이상은 요청 없이 400, 20초 제한, 전송 전후 중단, 타이머 정리. screen: 확정 클릭 뒤 순서 |
| 1 | 다른 회원·고용주·비로그인 차단, 확인창·조회만으로 POST 없음 | 통과 | api: 전송 전 401·다른 근로자·같은 ID 고용주·두 번째 /me 변경은 POST 없음. screen·app: 확인창 열기는 공고 GET만, CSRF·POST 없음. app: 고용주는 지원 내역·재확인 요청 없음 |
| 2 | 200과 지원 ID·회차·버전·상태 검증, INITIAL_APPLICATION·RECONFIRMATION 구분 | 통과 | api: 정상 2종, 잘못된 성공 응답 17종과 비JSON·201은 미확정. screen: INITIAL_APPLICATION은 새 확인 시각 없이 표시 |
| 2 | 같은 버전 재확인은 서버의 최초 기록 유지 | 통과 | api: 같은 기록 ID·시각을 그대로 반환. hook: 같은 버전 재제출은 요청 없음 |
| 2 | 과거 재확인 시각을 최신 확인일시로 표시하지 않음 | 통과 | screen: '버전 1 조건 확인일시', '과거 조건 확인일시 (버전 미확인)', 최신과 같을 때만 '최신 조건 확인일시'. 기존 applicants-screen의 라벨 테스트도 통과 |
| 2 | 성공 뒤 새 조건 버전이면 새 확인창으로 다시 확인 | 통과 | hook: 버전 3 재제출. screen: 확인창 버전 3, 본문 [2, 3] |
| 3 | 지원 당시·최신 비교와 확인창 요약 | 통과 | screen: 비교 패널, 확인창의 제목·근무일·시간·일급·작업지·버전·'선정·자리 확보 아님' 안내 |
| 3 | PAUSED·정원 충족을 신규 지원 가능 여부와 혼동하지 않음 | 통과 | screen: PAUSED·남은 자리 0·canApply false에서도 확인창이 열림(변이 M14로 확인) |
| 3 | 과거 회차·선정된 건·마감·모집 취소·시작 후 제한 | 통과 | screen: 과거 회차·선정·지원 취소는 비활성·공고 조회 없음. CLOSED·REMOVED·시작 후·조건 확인 불가는 확인창 없이 안내 |
| 3 | 확인창 전 조회에서 버전 변경 시 최신 상세 확인 안내 | 통과 | screen: 공고 버전 3·일정 없음은 안내, '최신 상세 다시 조회'는 상세 재조회만 |
| 3 | 409 자동 재전송 없음, 최신 상세와 새 확인창을 거쳐야 새 버전 POST | 통과 | api: 409 코드 5종 안내·서버 원문 비노출. hook·screen: 자동 재전송 없음, 재조회만으로 POST 없음, 새 확인창 버전 3(변이 M16b로 확인) |
| 4 | 전송 후 통신 실패·5xx·타임아웃·잘못된 성공 응답은 미확정 | 통과 | api·hook·screen |
| 4 | 같은 지원 ID·최초 버전으로만 재확인, 상세 버전이 바뀌어도 유지 | 통과 | hook·screen·app: 상세 버전 3에서도 본문 버전 2(변이 M6로 확인) |
| 4 | 재확인 /me·CSRF 전처리 실패로 미확정·최초 전송 이력 유지, reset·새 확인 준비로 못 지움 | 통과 | hook: 전처리 실패 4종 각각에서 unresolved·everSent 유지, prepareNew false, reset 무효(변이 M5·M7로 확인) |
| 4 | 중복 클릭·진행 중 중복 방지 | 통과 | hook: 같은 틱 2회, 진행 중 다른 건·retry·prepareNew·reset. screen: 확인 버튼 연속 클릭 POST 1회 |
| 5 | POST 뒤 마지막 /me 실패 → 같은 회원 재인증 → 재진입 → 최초 버전으로 결과 확인 | 통과 | hook·screen·app(App의 '로그인 상태 확인' 실제 경로) |
| 5 | 과거 세션 오류로 재진입 때마다 다시 차단하지 않음, 재진입 뒤 새 세션 오류는 즉시 차단 | 통과 | screen: 재진입 상세 유지, 결과 확인 중 새 401은 내역 전체 재차단·이전 정보 비노출(변이 M1·M2·M3으로 확인) |
| 5 | 전송 전 세션 실패는 새 확인창을 거쳐 첫 POST, '결과 확인'으로 미전송 건 첫 POST 금지 | 통과 | hook·screen·app(변이 M4로 확인) |
| 5 | 다른 회원에게 이전 회원의 결과·미확정 안내 비노출 | 통과 | hook·screen·app |
| 6 | 상세 이탈·탭 숨김·pagehide 중 전처리가 끝나도 POST 없음 | 통과 | hook: 숨김·cancel. screen: 공고 조회 중·CSRF 대기 중 이탈, 공고 조회 중 pagehide |
| 6 | 이미 전송한 요청은 롤백으로 보지 않고 미확정, 늦은 응답이 덮지 않음 | 통과 | hook: POST 대기 중 pagehide·회원 null. screen: POST 대기 중 이탈 뒤 늦은 200 무시·재진입 시 미확정 |
| 6 | 상세 숨김 이벤트에서 즉시 제거, 복귀 뒤 세션 확인·새 상세 조회가 끝나야 표시 | 통과 | screen: 숨김 이벤트 안의 화면에 비교 조건·버전·재확인 영역 없음. 복귀 뒤 /me 확인과 새 조회 완료 전 비노출(변이 M15로 확인). 숨김 중 늦은 상세 비표시 |
| 6 | 기존 기간·필터·목록·상세·과거 회차·약정 표시 유지, 성공 뒤 상세 유지·목록 갱신 | 통과 | screen: 필터·과거 회차 버튼·약정 조건. screen·app: 성공 뒤 상세 유지와 목록 재조회. 기존 history 테스트 4개 파일 통과 |

변이 확인(저장소 밖 임시 사본, `mutation-output.txt`): 유효한 변이 16개(M1~M15, M16b)가 모두 1개 이상의 신규 테스트 실패로 검출됐다. 첫 M16은 무효 변이여서 판단에 쓰지 않았다(관찰 O-5).

## 6. 결함·관찰

- 운영 결함은 찾지 못했다. FIX_REQUEST와 todo 재현 테스트는 없다.
- 관찰 O-1~O-6과 검증자 실수는 `OBSERVATIONS.md`에 있다. 모두 결함이 아니다.
- 정책 결정이 필요한 관찰: O-1. 재확인 POST가 401/403으로 거절된 건은 재인증 뒤 '최초 버전으로 재확인 결과 확인' 버튼이 최초 버전으로 POST를 다시 보낸다. 선정 기능의 R-1과 같은 성격이다.

## 7. 보존

실행 전후를 비교했다.

- 운영 파일 474개(`user-web/src`, `farm-api/src/main`, `.github`)의 해시가 같다.
- 인덱스 해시 `efa052b1…2dad2`, HEAD `8936427`, 브랜치가 같고 스테이징은 0이다.
- `git status` 차이는 검증자의 신규 테스트 5개와 이 기록 폴더(모두 미추적)뿐이다.
- 기존 테스트·문서의 해시는 같다.
- 로그 3개와 신규 테스트 5개는 줄 끝 공백 0줄이다. 로그는 정리하지 않았다.
- 변이 확인과 관찰 프로브는 저장소 밖 임시 사본에서만 했다. 임시 프로브 파일은 지웠다.
- 하지 않은 것
  - 선정 worktree·다른 작업 폴더 접근·수정·실행. 연결된 node_modules의 Vite 캐시 갱신은 O-4
  - 실제 API·키·`.env*` 열람·서버·DB·마이그레이션
  - 통합·전체·백엔드 테스트
  - 브랜치 전환·병합·스테이징·커밋·푸시
  - node_modules 재설치

## 8. 격리

- 모든 HTTP는 `installFetch` 모의 함수다. 모의하지 않은 요청은 599로 응답하고 `unexpected`로 기록한다.
  - API·훅·화면 테스트는 `unexpected`가 비어 있어야 한다.
  - App 테스트는 무관한 배경 요청 2종(날씨, 보험 인증 /me)만 허용한다(O-3).
- Vite 서버는 공통 `viteServer()`의 `envDir:false`와 `VITE_*` 제거로 실행한다. 이 기능은 VITE 값을 쓰지 않는다.
- 문서 가시성은 테스트가 모의하고 `afterEach`에서 지운다.
- 화면·App 테스트는 브라우저 저장소에 재확인 기록이 남지 않는 것을 `afterEach`에서 확인한다.

## 9. 검증 범위 밖

- 모의 단위 테스트다. 다음은 검증하지 않았다.
  - 실제 서버 `ConditionConfirmationApi`(같은 결과 반환 규칙, 409 발생 조건), 프록시, Security 체인·CSRF, 세션 만료, DB
  - 실제 브라우저의 탭 전환·bfcache·포커스
- GitHub CI는 실행하지 않았다. 로컬 통과와 CI 통과는 다르다.
- tsc·ESLint는 작업 측 보고이며 이번에 다시 실행하지 않았다.
- 전체 새로고침 뒤 요청 기록 복원은 제공하지 않는 범위라 검증하지 않았다(안내 문서와 같음).
