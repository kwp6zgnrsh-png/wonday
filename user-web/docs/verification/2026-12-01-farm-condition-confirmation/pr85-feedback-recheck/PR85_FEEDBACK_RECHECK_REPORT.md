# 재검증 보고서: PR #85 피드백 3건 수정

작성일: 2026-12-02
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-condition-confirmation\wonday`, 브랜치 `codex/farm-condition-confirmation`, HEAD `6112a48` + 미커밋 수정

이 결과는 모의 HTTP·jsdom 단위 테스트와 Mockito·standalone MockMvc 단위 테스트, 컴파일·정적 검사만의 결과다. 다음은 검증하지 않았다.

- 실제 DB·Security 체인·브라우저 통합
- 최신 main 통합 후 상태

이전 337·126·143 결과와 합산하지 않는다. 이전 보고서·로그(`post-auth-recheck/` 포함)는 수정하지 않았다.

## 1. 시작 전 상태

| 항목 | 값 |
|---|---|
| 브랜치 | codex/farm-condition-confirmation |
| HEAD | `6112a480dbef195432d21c324cfb74af79a82925` |
| 스테이징 | 0(종료 후 0) |
| 인덱스 sha1 | `a09c4be1…f94`(종료 후 같음) |
| 미커밋 운영 변경 | WorkerJobPostingResponse.java, WorkerJobPostingQueryService.java, useFarmConditionConfirmation.ts, farmConditionConfirmationApi.ts, FarmConditionConfirmationPanel.tsx, farmJobApi.ts |
| 미커밋 테스트·문서 | WorkerJobPostingApiTest.java, WorkerJobPostingQueryServiceTest.java, farm-condition-confirmation-api/-hook/-screen.test.mjs, -support.mjs, farm-job-api.test.mjs, farm-condition-confirmation-api.md |

## 2. 컴파일·정적 검사

명령과 출력은 `commands.txt`에 있다.

| 항목 | 결과 |
|---|---|
| Gradle dry-run(`--offline compileJava compileTestJava`) | compileJava·processResources·classes·compileTestJava만. 테스트·Flyway·DB 작업 없음 |
| Gradle dry-run(지정 unitTest) | testClasses·unitTest만. integrationTest·knownDefectTest·jacoco 없음 |
| farm-api `--offline compileJava compileTestJava` | 성공(unchecked Note만) |
| user-web `tsc -b --noEmit` | 종료 코드 0, 출력 없음 |
| ESLint(변경 소스 4·테스트 5) | 종료 코드 0, 출력 없음 |

- 검증자가 이후 추가한 테스트에는 ESLint를 다시 돌리지 않았다.
- insurance-api 컴파일은 요청 범위가 아니어서 하지 않았다.

## 3. 테스트 결과

### 3.1 백엔드(`unitTest --tests`, 오프라인)

| 클래스 | 기준선(검증자 추가 전) | 최종 |
|---|---:|---:|
| WorkerJobPostingApiTest | 20/20 | 21/21 |
| WorkerJobPostingQueryServiceTest | 63/63 | 63/63 |

- skipped·failures·errors는 모두 0이다.
- 두 클래스는 태그가 없는 단위 테스트다(standalone MockMvc, mock 저장소, 고정 Clock).

### 3.2 프런트(순차 `--test-concurrency=1`)

| 파일 | 기준선 | 최종 | 실패 | 취소 | skip | todo |
|---|---:|---:|---:|---:|---:|---:|
| farm-condition-confirmation-api | 74 | 74 | 0 | 0 | 0 | 0 |
| farm-condition-confirmation-hook | 43 | 48 | 0 | 0 | 0 | 0 |
| farm-condition-confirmation-screen | 50 | 55 | 0 | 0 | 0 | 0 |
| farm-condition-confirmation-app | 10 | 11 | 0 | 0 | 0 | 0 |
| farm-job-api | 97 | 101 | 0 | 0 | 0 | 0 |
| 합계 | 274 | 289 | 0 | 0 | 0 | 0 |

- 기준선과 최종 모두 종료 코드 0이다.
- 중간 실행(App 보완 전 288)도 있다. 셋은 같은 테스트를 포함하므로 합산하지 않는다.

## 4. 테스트 변경 검토

### 4.1 작업 측 변경

- 백엔드
  - ApiTest: 기존 상세 JSON 테스트에 `beforeStart` 인자와 true 단언을 추가했다.
  - ServiceTest
    - 응답 구성요소 순서에 `beforeStart`를 추가했다.
    - 새 테스트 2개: 서버 시계 경계(직전 true, 같음·이후 false, PAUSED), 정원 충족·이미 지원과 시작을 혼동하지 않음
- 프런트(추가 위주)
  - api: WORK_STATE_CONFLICT 1개
  - hook: 마지막 성공 분리 4개
  - screen: 성공 버전·충돌·서버 시각 7개
  - job-api: beforeStart 파싱 3개
  - support: 공고 픽스처 기본값 `beforeStart:true`
- 기존 기대값 변경 1건: 화면 "근무 시작 시각이 지났으면 확인창 없이 시작 전까지만 안내"
  - 이전: 상세의 plannedStartAt(과거)과 단말 시각을 비교해 차단
  - 이후: 서버 `beforeStart=false`로 차단("서버가 근무 시작을 판단하면 …")
  - 근거: 수정 3의 새 계약(단말 Date.now로 막지 않음)
  - 판단
    - 차단 목적과 안내 문구 단언은 유지된다. 약화가 아니라 기준을 서버로 옮긴 것이다.
    - 단말 시각만으로 막지 않는지는 검증자 보완("단말 시계가 느려도 서버 beforeStart=false면 차단")과 작업 측 "단말 시계만 빨라도 … 허용"이 확인한다.

### 4.2 검증자 보완(추가만, CRLF 유지)

- WorkerJobPostingApiTest.Json: "상세 JSON: beforeStart=false도 키를 유지한 boolean false로 응답"
  - 기존 단언(`asBoolean()`)은 키가 없어도 false가 되므로, 키 존재와 boolean 타입을 따로 단언한다.
- hook "PR #85 재검증 보완(검증자)" 5개
  - 버전 3 POST 500의 미확정·재확인 버전 3·성공 뒤 lastSuccess 갱신
  - 버전 3 전송 전 /me 401의 숨김과 prepareNew 뒤 idle 보존
  - 다른 지원 건의 reset·prepareNew로 재노출 없음
  - 최초 WORK_STATE_CONFLICT의 reset 뒤 새 제출만 가능
  - 선행 미확정 뒤 충돌의 일반 제출 우회 불가
- screen "PR #85 재검증 보완(검증자)" 5개
  - 다른 회원·로그아웃 비노출
  - 버전 3 401 뒤 재진입만으로 POST·CSRF 없음·숨김 유지
  - 선행 미확정 뒤 충돌에서 최초 버전 유지·조회만
  - 단말 시계가 느려도 서버 false면 차단
  - PAUSED·정원 충족·이미 지원이어도 서버 true면 허용
- farm-job-api "서버 시작 상태 파싱 보완(검증자)" 4개: null·숫자 1·숫자 0 거절, 필드 누락 허용·추측 없음
- app "PR #85 재검증 보완(검증자)" 1개: App 수명 동안 버전 2 성공과 버전 3 충돌 분리

### 4.3 변이 확인(저장소 밖 임시 사본, `mutation-output.txt`)

운영 로직을 망가뜨린 12종이 모두 테스트 실패로 검출됐다.

| 변이 | 검출 |
|---|---|
| P1 새 제출이 lastSuccess를 버림 | hook·screen·app |
| P2 차단 중 lastSuccess 노출 | hook |
| P3 reset·prepareNew가 항상 기록 삭제 | hook·screen |
| P4 충돌이 선행 미확정을 해제 | hook·screen |
| P5 성공 때 lastSuccess 미갱신 | hook·screen |
| P6 단말 시각으로 시작 판단 | screen |
| P7 beforeStart 누락을 시작 전으로 간주 | screen |
| P8 파서의 beforeStart 타입 검사 제거 | job-api |
| P9 패널이 result만 표시 | screen·app |
| P10 WORK_STATE_CONFLICT를 미확정으로 분류 | api·hook·screen·app |
| P11 선행 미확정 충돌의 조회 버튼 제거 | screen |
| P12 현재 요청 버전·상태 표시 제거 | screen |

- Java 변이는 하지 않았다. 서버 경계는 작업 측 ServiceTest와 검증자 ApiTest로만 확인했다.

## 5. 피드백 3건 해결 여부

### 수정 1: 새 버전 요청이 이전 성공을 지우는 문제 → 해결

코드 근거(`useFarmConditionConfirmation.ts`)

- `lastSuccess:previous?.lastSuccess??null`(새 제출에도 유지)
- 성공 때 `lastSuccess:result`
- `clearCurrent`는 lastSuccess가 있으면 idle로 보존하고, 없으면 삭제
- `visibleStates`는 세션 차단 중 `result`·`lastSuccess`를 모두 null로 가린다

패널은 `확인 완료 버전 …`과 `현재 요청 버전 … · 상태`를 따로 표시한다.

테스트 근거

| 확인 내용 | 테스트 |
|---|---|
| 버전 3 실패·이탈에도 버전 2 성공 보존 | hook "버전 2 성공 뒤 버전 3 409/401/이탈에도 마지막 성공 보존" |
| 버전 3 미확정을 이전 성공으로 덮지 않음 | 검증자 hook "… POST 500 → 버전 3 미확정 …" |
| reset·prepareNew 뒤에도 성공 유지 | 위 hook과 검증자 hook "전송 전 /me 401 … prepareNew 뒤 idle로 버전 2 보존" |
| 화면에서 성공 버전과 새 요청 구분 | screen "이전 성공 버전 2와 실패한 새 요청 버전 3을 구분 …", "새 버전 전송 중 이탈 후에도 …" |
| App 수명 동안 유지 | 검증자 app |

### 수정 2: WORK_STATE_CONFLICT 분류 → 해결

코드 근거

- `messages`에 WORK_STATE_CONFLICT가 있어 최초 409는 `outcomeUnknown:false`인 명확한 충돌이다.
- 훅의 `unresolved` 조건에 `error.code==="WORK_STATE_CONFLICT"`를 넣어, 선행 미확정이 있으면 유지한다.
- 패널은 미확정+충돌일 때 조회 전용 '최신 상세 다시 조회'(onChanged만)를 보인다.

테스트 근거

| 확인 내용 | 테스트 |
|---|---|
| 최초 충돌은 미확정이 아님 | api "최초 POST의 서버 충돌은 결과 미확정이 아닌 최신 상태 조회 대상" |
| 조회·확인창만으로 POST 없음, 새 동의 뒤에만 POST | screen "최초 WORK_STATE_CONFLICT는 최신 상세 조회 후 새 동의만 허용" |
| 자동 재전송 없음, reset 뒤 새 제출 | 검증자 hook "최초 WORK_STATE_CONFLICT → 거절 …" |
| 선행 미확정 유지, 우회 불가 | hook "선행 미확정 뒤 WORK_STATE_CONFLICT는 최초 미확정을 지우지 않음", 검증자 hook(일반 제출 우회 불가) |
| 화면에서 최초 버전 2 결과 확인 유지, 조회만 | 검증자 screen |

### 수정 3: 단말 시계로 정상 재확인을 막는 문제 → 해결

코드 근거

- 서버: `beforeStart = startUnavailableReason(schedule, now) == null`(`WorkerJobPostingQueryService.java:110`). `now.isBefore(start)`이므로 시작 시각과 같으면 false다.
- 프런트 패널
  - `beforeStart===undefined`는 '서버의 근무 시작 상태를 확인할 수 없어요'
  - `!beforeStart`는 '근무 시작 전까지만'
  - `Date.now()` 비교는 제거됐다
- 파서는 누락을 허용하고 boolean이 아니면 거절한다.

테스트 근거

| 확인 내용 | 테스트 |
|---|---|
| 서버 시계 경계(직전 true, 같음·이후 false, PAUSED) | ServiceTest "beforeStartUsesServerClockAtExactBoundaryEvenForPausedSchedule" |
| 정원 충족·이미 지원과 시작 혼동 없음 | ServiceTest "fullCapacityAndExistingApplicationDoNotMeanWorkHasStarted" |
| JSON true 보존 | ApiTest detailJson |
| JSON false 보존(키·타입) | 검증자 ApiTest |
| 파서의 true·false 보존, 문자열 거절 | job-api |
| 파서의 null·숫자 거절, 누락 허용 | 검증자 job-api |
| 단말 시계가 빨라도 서버 true면 허용 | screen |
| 단말 시계가 느려도 서버 false면 차단 | 검증자 screen |
| 누락은 추측하지 않음 | screen "서버 시작 상태 미제공 …" |
| 조회 뒤 시작 도래는 POST 409 안내 | screen "조회 뒤 서버 시각이 시작에 도달하면 WORK_ALREADY_STARTED 안내" |
| PAUSED·정원·이미 지원이어도 허용 | 검증자 screen |

## 6. 기존 보호 유지

| 보호 | 결과 | 근거 |
|---|---|---|
| 계정 변경 숨김: 차단 중 result·lastSuccess 미표시, 로그아웃·다른 회원 비노출, 다른 기록 정리로 재노출 없음, 같은 회원 검증 경로에서만 표시, 재진입만으로 POST 없음 | 유지 | hook(401 경로·다른 기록), screen(401 숨김·prepareNew 뒤 표시), 검증자 screen 2개·hook 1개 |
| 선행 미확정: 최초 버전 재확인, reset·prepareNew·새 제출 우회 불가 | 유지 | 기존 hook·screen, PR #85 hook·검증자 보완 |
| POST 401/403 정책: 최초 거절은 최신 확인창, 선행 미확정·같은 요청 성공 이력은 따로 보호 | 유지 | 기존 "POST 인증 거절 …" 테스트 전부 통과 |
| CSRF·조건 버전·응답 검증, 확인창 없는 자동 제출 없음, 중복 클릭·이탈·늦은 응답, 성공 뒤 상세 유지·목록 갱신, 재인증 복구 | 유지 | 기존 api·hook·screen·app 테스트 전부 통과 |

## 7. 결함·관찰

- 운영 결함은 찾지 못했다. FIX_REQUEST와 todo는 없다.
- 관찰은 `OBSERVATIONS.md`에 있다.
  - 확인 완료 줄의 버전 중복 표기
  - 서버의 시간대·시작 시각 확인 불가도 `beforeStart=false`
  - 배포 순서
  - App 테스트의 임시 사본 로드 실패와 이전 O-5의 원인
  - Gradle 로그의 CR

## 8. 검증 범위 밖

- 실제 DB·Flyway·Security 체인·실제 서버 Clock·실제 브라우저
- 최신 main 통합 후 상태, GitHub CI
- insurance-api 컴파일, 전체·통합 테스트
- Java 변이 확인
- 검증자 보완 테스트에 대한 ESLint 재실행

## 9. 변경한 테스트·문서

- 테스트(추가만)
  - `farm-api/src/test/java/com/wonday/farm/job/api/WorkerJobPostingApiTest.java`(1개)
  - `user-web/tests/farm-condition-confirmation-hook.test.mjs`(5개)
  - `-screen.test.mjs`(5개)
  - `-app.test.mjs`(1개)
  - `farm-job-api.test.mjs`(4개)
- 문서: 이 폴더의 보고서·관찰·명령·로그
- 같은 날 `post-auth-recheck/POST_AUTH_RECHECK_REPORT.md`도 추가했다. 이전 재검증의 완료분·미완료분 기록이다.
- 운영 코드는 바꾸지 않았다. 운영 파일 654개의 해시가 실행 전후 같다.
