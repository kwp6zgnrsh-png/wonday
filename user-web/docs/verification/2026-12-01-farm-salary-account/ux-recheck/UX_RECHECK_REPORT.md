# 급여 계좌 사용자 불편 보완 재검증 보고서

작성일: 2026-12-01
검증자: 독립 검증(Claude)
작업 폴더: C:\Users\HCB\Desktop\wonday (테스트 실행: user-web)
브랜치: codex/farm-salary-account
HEAD: bf9156b2ad90a5570c854ff46cab75e196a30001 (스테이징 0개, 미커밋 구현·테스트 상태 그대로 검증)
Node: v26.13.1

## 1. 결론

- 공식 결과(실행 2): 지정 14개 파일, 522개 테스트 모두 통과. 실패·취소·제외 0, 종료 코드 0.
- 운영 코드 결함: 없음. `FIX_REQUEST.md`는 작성하지 않았다.
- 실행 1은 테스트 코드의 import 누락 1건으로 1개 실패했다(종료 코드 1). 운영 코드 결함이 아니다(3장).
- 이전 보고서의 236개 통과는 이번 수정 전 결과이며, 이번 522개와 합산하지 않는다. 두 수치는 대상 파일 구성도 다르다.
- 모든 HTTP는 모의 응답, 화면은 jsdom, 시연 페이지는 node:vm의 가짜 DOM·fetch로 실행했다. 실제 서버·DB·시연 데이터 생성은 하지 않았다.

## 2. 파일별 결과 (실행 2)

| 파일 | 실행 | 통과 | 실패 | 제외 | 비고 |
|---|---:|---:|---:|---:|---|
| tests/farm-salary-api.test.mjs | 122 | 122 | 0 | 0 | 구현자 추가 4 포함 |
| tests/farm-salary-hook.test.mjs | 27 | 27 | 0 | 0 | 구현자 추가 1 포함 |
| tests/farm-salary-card.test.mjs | 41 | 41 | 0 | 0 | 구현자 추가 9, 검증자 추가 7 포함 |
| tests/farm-salary-app.test.mjs | 8 | 8 | 0 | 0 | 기존 1개 테스트에 재진입·재요청 단계 추가 |
| tests/farm-auth-api.test.mjs | 23 | 23 | 0 | 0 | 시간 초과 기대 문구 2곳 변경 |
| tests/farm-auth-hook.test.mjs | 14 | 14 | 0 | 0 | 시간 초과 기대 문구 1곳 변경 |
| tests/farm-login-screen.test.mjs | 12 | 12 | 0 | 0 | 구현자 추가 2 포함 |
| tests/farm-job-api.test.mjs | 94 | 94 | 0 | 0 | 기존 3개 테스트에 문구 단언 추가 |
| docs/verification/2026-11-30-farm-job-list/farm-job-list-demo-page.test.mjs | 39 | 39 | 0 | 0 | 구현자 추가 8, 검증자 추가 2 포함 |
| tests/farm-login-app.test.mjs | 14 | 14 | 0 | 0 | 이번 수정 없음 |
| tests/farm-insurance-guide-app.test.mjs | 18 | 18 | 0 | 0 | 이번 수정 없음 |
| tests/farm-signup-api.test.mjs | 37 | 37 | 0 | 0 | 이번 수정 없음 |
| tests/farm-job-query.test.mjs | 22 | 22 | 0 | 0 | 이번 수정 없음 |
| tests/farm-job-screens.test.mjs | 51 | 51 | 0 | 0 | 이번 수정 없음 |
| 합계(이번 실행 2) | 522 | 522 | 0 | 0 | |

spec 출력에는 파일 이름이 없어서, 각 파일의 최상위 describe 이름과 순서로 묶어 하위 테스트를 셌다. 같은 이름의 describe("로그아웃")는 farm-auth-api 2개와 farm-login-app 2개로 순서에 따라 분리했다. 합계 522는 러너의 `ℹ tests 522`와 일치한다.

## 3. 실행 기록

| 실행 | 명령 기록 | 로그 | 결과 | 종료 코드 |
|---|---|---|---|---:|
| 1 | node-run1-command.txt | node-run1-output.txt | 522 중 521 통과, 1 실패 | 1 |
| 2 (공식) | node-run2-command.txt | node-run2-output.txt | 522 중 522 통과 | 0 |

실행 1 실패 원인은 테스트 도구 문제다.

- 실패 테스트: farm-salary-api "CSRF 대기 동안 호출하지 않고, 마지막 세션 확인 후 PUT 직전에 한 번 호출".
- 오류: `ReferenceError: flush is not defined`.
- 구현자가 추가한 테스트가 `flush`를 쓰지만 import하지 않았다.
- 같은 테스트 안의 저장 요청이 끝나지 않은 채 남아, 러너가 unhandledRejection 경고도 함께 기록했다.
- 수정: 4행 import에 `flush`를 추가했다. 기대값과 단언은 바꾸지 않았다.
- 수정 후 해당 파일 단독 시험 실행에서 122개 통과를 확인한 뒤 14개 파일을 다시 실행했다.

## 4. 요구별 확인 범위

### 4.1 외부 계좌 등록 진입

| 요구 | 확인한 테스트 |
|---|---|
| 우리WON뱅킹의 등록 진입은 편집기를 한 번 연다 | salary-app: 같은 출처 MessageEvent → 1400ms 타이머 → MY 편집기 열림 |
| 진입 표시를 소비해도 현재 편집기는 유지 | salary-card: `onInitialEditConsumed` 1회 호출, `initiallyEditing=false`로 다시 렌더링해도 편집기 유지·재호출 없음 |
| 다른 화면을 거친 일반 MY 재진입에는 자동으로 열지 않음 | salary-app: 홈 → MY에서 번호 입력란 없음, "계좌 등록" 버튼 표시 |
| 새 외부 요청은 다시 편집기를 열 수 있음 | salary-app: 두 번째 메시지 → 편집기 다시 열림 |
| 다른 출처 메시지 무시 | salary-app: `https://evil.example` 출처 → 이동 타이머 없음 |

### 4.2 저장 전 실패와 번호 정리

| 요구 | 확인한 테스트 |
|---|---|
| 입력 검증 실패 시 입력 유지 | salary-card 기존: 31자리 → 화면 오류만, PUT 없음 |
| CSRF 실패 시 번호·은행·예금주 유지 | salary-card: CSRF 500, 허용 밖 헤더, CSRF 통신 실패 3종. 재입력 없이 재시도하면 PUT 1회 |
| 일시적인 /me 실패 시 입력 유지 | salary-card: 전처리 /me 통신 실패 → 번호 유지, PUT 없음 |
| 전처리 대기 중 입력 유지·중복 제출 차단 | salary-card(검증자 추가): CSRF 대기 중 두 번 더 제출해도 CSRF 요청 1회, PUT 1회 |
| 마지막 세션 확인 뒤 PUT 직전에 DOM·상태 번호 제거 | salary-card: 마지막 /me 대기 중에는 입력 유지, PUT 핸들러 시점에 DOM 값이 이미 빈칸 |
| | salary-api: CSRF 대기 중 알림 없음, 순서는 정리 → PUT |
| | salary-hook: 전처리 실패에는 알림 없음, 재시도 때 PUT 전에 1회 |
| 전송 후 실패·결과 미확정에도 번호 복원 안 함 | salary-card: PUT 400 후 빈칸 |
| | salary-card(검증자 추가): PUT 통신 실패(결과 미확정) → 편집기 숨김·쓰기 잠금, 최신 조회 뒤 다시 열어도 빈칸 |
| 계정 변경 시 입력 미유지 | salary-card: 전처리 중 다른 회원 → 입력·이전 계좌 숨김, PUT 없음 |
| | salary-api: 쓰기 직전 다른 회원이면 정리 알림 없이 sessionChanged로 거절 |
| 401·403 시 입력 미유지 | salary-card(검증자 추가): 첫 /me 401·403, CSRF 403, 마지막 /me 401 → 편집기 없음, 입력값 잔존 없음, PUT 없음, "로그인 상태 확인" 표시 |
| | salary-card 기존: 저장 응답 401 |
| 취소 시 입력 미유지 | salary-card 기존: 취소 후 다시 열면 번호 빈칸. 처리 중에는 fieldset 비활성으로 취소 버튼도 잠김 |
| 화면 이탈 뒤 늦은 응답으로 PUT 없음 | salary-card: CSRF 대기 중 언마운트 → 입력란 없음, 늦은 CSRF 200 뒤에도 PUT 없음 |
| pagehide 뒤 늦은 실패로 복원 안 함 | salary-card: CSRF 대기 중 pagehide → 번호·예금주 빈칸, 늦은 CSRF 500 뒤에도 빈칸 |
| 409·결과 미확정의 최신 조회 요구, 자동 재전송 금지 | salary-card 기존: 저장·해제 409 및 결과 미확정 4종. 최신 조회 실패로는 쓰기 재허용 안 함, 쓰기 총 1회 |
| | salary-hook 기존 409·결과 미확정 묶음 |
| 원문 계좌번호를 저장소·로그·조회 상태에 남기지 않음 | salary-card의 모든 테스트 afterEach: localStorage·sessionStorage 0, React 오류 로그 없음 |
| | salary-card(검증자 추가): 실패 → 성공 흐름의 콘솔 로그에 번호 원문·하이픈 형식·CSRF 토큰 없음 |
| | salary-api·hook 기존: 상태에 마스킹 필드만 보관 |
| | salary-app 기존: 저장 후 브라우저 저장소에 원문 없음 |

### 4.3 이전 API 연결 관찰 사항 보완

| 요구 | 확인한 테스트 |
|---|---|
| 근로자 전용 로그인 화면에 고용주로 로그인 → 로그아웃하고 다른 계정으로 로그인 가능 | login-screen: 버튼 표시 → 로그아웃 204 → 버튼 사라짐 → 근로자로 로그인 성공 |
| 로그아웃 처리 중 비활성·중복 차단·처리 중 문구 | login-screen: 두 번 클릭해도 POST /logout 1회, "로그아웃 중…", 버튼·로그인 제출 비활성 |
| 실패를 성공으로 표시하지 않음 | login-screen: 로그아웃 500 → 오류 안내, 버튼 유지, 성공 콜백 없음 |
| 인증 요청 시간 초과는 시간 초과로 안내 | auth-api: 응답 헤더 대기·본문 대기 15초 모두 "요청 시간이 초과됐어요" |
| | auth-hook: 최초 복원 시간 초과 |
| 공고 조회 시간 초과는 시간 초과로 안내 | job-api: 응답 대기·본문 대기 15초 |
| 공고의 깨진 JSON은 응답 형식 오류 | job-api: "공고 응답을 확인할 수 없어요", 이후 /me 재확인 없음 |
| 실제 통신 실패는 연결 실패 | job-api 기존: fetch TypeError → 연결 실패 안내 |
| 호출자 중단은 기존 동작 유지 | auth-api: 외부 신호 중단 시 AbortError(요청 중·본문 읽기 중·이미 중단) |
| | job-api: 본문 대기 중 중단 시 AbortError, 이미 중단된 신호면 요청 없음 |
| 시연 생성은 HTTP 201과 양의 안전 정수 ID일 때만 집계 | demo-page: 본문 없음, ID 누락, 문자열, 0, 음수, 소수, 안전 정수 초과 7종 |
| | demo-page(검증자 추가): HTTP 200·202에 유효 ID → 집계 제외 |
| 잘못된 응답이면 추가 생성 중단·기존 목록 확인 안내 | demo-page: POST 1회에서 중단, "기존 공고 목록을 먼저 확인", "현재까지 생성 0개", 버튼 잠금 해제 |
| 앞서 정상 확인한 결과 보존 | demo-page: 첫 번째 정상(501) 뒤 두 번째 잘못된 응답 → 결과 목록 [501], "현재까지 생성 1개" |

## 5. 검증자가 변경한 테스트

운영 코드는 수정하지 않았다. 실행 전후 운영 파일 9개의 SHA-256이 같다.
대상: 급여 3개, App, FarmDiscovery, FarmLogin, farmAuthApi, farmJobApi, farm-job-list.html.

| 파일 | 변경 | 이유 |
|---|---|---|
| tests/farm-salary-api.test.mjs | import에 `flush` 추가(1줄) | 구현자 추가 테스트의 ReferenceError. 기대값은 바꾸지 않음 |
| tests/farm-salary-card.test.mjs | describe "검증자 추가: 저장 전후 입력 처리 보완" 7개 추가 | 401·403, 중복 제출, 결과 미확정 시 미복원, 로그 원문 항목이 비어 있었음 |
| docs/.../farm-job-list-demo-page.test.mjs | describe "검증자 추가: 생성 응답 상태 코드" 2개 추가 | "HTTP 201일 때만" 조건 중 상태 코드 쪽이 비어 있었음 |

구현자가 바꾼 기존 기대값은 이번 계약 변경과 일치한다.

- auth-api·auth-hook의 시간 초과 문구: "연결하지 못했어요"에서 "요청 시간이 초과됐어요"로 바뀌었다.
- job-api: 문구 단언만 추가했다. 약화된 단언은 없다.

## 6. 결함은 아닌 관찰

1. CSRF 조회가 403이면 FarmAuthError(403)가 세션 변경으로 처리된다. 그래서 다른 CSRF 실패(500·헤더 오류·통신 실패)와 달리 입력을 유지하지 않고 로그인 상태 확인을 안내한다. "401·403은 입력 유지 대상이 아님" 요구와 일치한다.
2. 외부 진입 표시는 카드의 첫 effect에서 소비된다. 테스트에서는 은행 화면에서 MY로 이동하는 흐름만 확인했다. 이미 MY 카드가 열린 상태에서 새 외부 요청이 오는 경우는 화면 구조상 발생하지 않는 것으로 보이며 확인하지 않았다.
3. 실제 PUT 직전 정리와 fetch 호출은 같은 동기 구간에 있다. 브라우저가 실제로 그 사이에 화면을 그리지 않는다는 점은 jsdom에서 확인할 수 없다.

## 7. 실행하지 않은 범위

- 실제 농업 서버·Spring Security·CSRF 필터·세션 쿠키·DB 암호화 저장·버전 증가
- 실제 브라우저의 bfcache, pagehide 동작, 여러 탭 동시 수정, 실제 postMessage 출처
- 시연 페이지의 실제 공고 생성(가짜 DOM·fetch만 사용)
- 지정 14개 밖의 테스트(예: farm-signup-form 등), 통합·전체 테스트, 빌드, 린트, 커버리지
- 사용자 수동 시연: 수행하지 않았으며 완료로 기록하지 않는다

## 8. 보존

- 기존 VERIFICATION_REPORT.md, node-run1-command.txt, node-run1-output.txt(상위 폴더), UX_FOLLOWUP.md는 수정하지 않았다.
- APP-04 자료(2026-12-01-farm-app-history)와 다른 worktree는 수정하지 않았다. 이전 worktree의 테스트 파일은 비교 목적으로만 읽었다.
- git add·커밋·푸시·브랜치 전환은 하지 않았다.
