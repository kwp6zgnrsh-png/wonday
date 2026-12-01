# 고용주 선정 R-1 수정 재검증 (2026-12-01)

- 폴더: C:\Users\HCB\.codex\worktrees\farm-selection\wonday
- 브랜치: codex/farm-selection, HEAD 5393dcd + 미커밋 구현·수정·테스트(기존 스테이징 26개 파일 포함, 그대로 보존)
- 성격: 작업 브랜치 단독 재검증. main 통합 후 검증이 아니다.
- 대상 수정: R1_FIX.md (farmSelectionApi.ts·useFarmSelection.ts·FarmApplicantSelection.tsx, 회귀 테스트 10개)

## 실행 결과

| 파일 | 예상 | 실제 | 결과 |
| --- | --- | --- | --- |
| farm-selection-api.test.mjs | 50 | 50 | 통과 50 |
| farm-selection-hook.test.mjs | 32 | 32 | 통과 32 |
| farm-selection-screen.test.mjs | 40 | 40 | 통과 40 |
| farm-selection-app.test.mjs | 6 | 6 | 통과 6 |
| 합계 | 128 | 128 | 128 통과, 실패·취소·건너뜀·todo 0 |

- 4개 파일 함께 실행 2회(기본 병렬, 순차) 모두 exit 0, 파일별 단독 실행 4회 모두 exit 0. 명령·시각은 node-commands.txt.
- 소스의 `test(` 선언 줄 수(25·27·30·6)가 실행 수보다 적은 것은 `for (const status of [401,403])` 같은 반복 생성 테스트 때문이며 실행 수는 선언 기준 예상과 일치한다.
- 이 128건은 R-1 수정 후 결과다. 기존 F01 재검증 71건(수정 전)과 합산하지 않는다. F01 보고서·실패 로그는 수정하지 않았다.

## 중점 확인

| 항목 | 근거 | 판정 |
| --- | --- | --- |
| POST 401/403을 본문 수신 실패·후속 /me 실패와 혼동하지 않음 | API R-1 테스트: 본문 읽기 0회, 호출 순서가 POST에서 끝남, postRejected=true·outcomeUnknown=false. 코드: 401/403 분기가 본문 파싱·same() 이전 | 확인 |
| 201 뒤 마지막 /me 401은 POST 거절이 아님 | API R-1 테스트: postRejected=false·outcomeUnknown=true. 코드상 훅은 freshConfirmationRequired=false, 화면은 '결과 다시 확인' 경로 | 확인 |
| 재인증만으로 자동 재전송 없음 | 훅: 재렌더 후 submit null, 화면·App: 재진입 후 POST 1건 유지 | 확인 |
| '결과 확인'으로 거절 요청 재전송 불가 | 훅 retry null, 화면·App에서 '선정 결과 다시 확인' 버튼 없음 | 확인 |
| 최신 버전 확인창에서 명시적 확정 후에만 새 POST | 화면·App: 확정 후 본문 [{termsVersion:1},{termsVersion:2}] | 확인 |
| 확인창 열기·돌아가기에서 POST 없음 | 화면: 열기 후 호출 수 불변, 돌아가기 후 POST 1건. 확인창의 닫기 경로(배경 클릭·Esc)는 같은 setConfirmation(null)로 POST 없음(코드 확인, 테스트 직접 대상은 돌아가기) | 확인 |
| 이전 미확정 → 재확인 POST 401/403에서 최초 버전·미확정 유지 | 훅 R-1 테스트(401·403): unresolved 유지, fresh=false, prepareNew false, reset 무효, 이후 POST 모두 termsVersion 1 | 확인(훅 단위) |
| F01 같은 회원 재인증·상세 재진입 복구 유지 | 기존 화면 테스트(전송 전 /me 401 → 재진입) 통과 | 확인 |
| 복구 뒤 새 세션 오류는 재차단·이전 회원 자료 숨김 | 기존 화면 테스트(복구 후 재차단·정보 숨김), 훅(다른 회원 키 미노출) 통과 | 확인 |
| 중복 클릭·이탈·늦은 응답·탭 복귀·성공 후 상세·집계 갱신 | 기존 테스트 전부 통과 | 확인 |

## 확정 결함

- 요청된 128건 범위에서는 실패한 테스트가 없다.
- R1-D1(관찰 O-1을 재현 테스트로 확정, 추가 확인): 성공 건의 결과 재확인 POST 401/403이 그 건을 '최신 확인창 재선정 대상'(freshConfirmationRequired=true)으로 바꾸고 성공 결과를 지운다.
  - 재현: farm-selection-hook.test.mjs 끝 "R-1 재검증 O-1" todo 2건(401·403). 두 건 모두 `freshConfirmationRequired` 실제 true / 기대 false로 실패. todo이므로 통과로 집계하지 않는다.
  - 추가 후 실행: 훅 34건(통과 32·todo 2), 4개 파일 130건(통과 128·todo 2·실패 0), 모두 exit 0. 출력 o1-hook-output.txt·o1-run-output.txt.
  - 수정 요청: FIX_REQUEST.md. 운영 코드는 수정하지 않았다.

## 관찰(확정 결함으로 집계하지 않음)

O-1. → R1-D1로 확정(위). 아래는 최초 코드 분석 기록이다. 성공 기록의 '기존 확정 결과 확인' POST가 401/403이면 성공 결과가 '거절'로 바뀌어 보일 수 있음
- 경로: 훅에 성공 결과(result)가 있는 건에서 '기존 확정 결과 확인'(actions.retry) → POST 401/403.
- 코드상 상태: entry.unresolved=false이므로 `freshConfirmationRequired = error.postRejected && !entry.unresolved` = true, sessionBlocked=true로 result는 null이 된다.
- 재인증 후 화면: "선정 요청이 인증·권한 검사에서 거절됐어요. 최신 조건의 확인창을 다시 거쳐 선정해 주세요." 문구와 '최신 조건으로 다시 선정' 버튼. 상세가 이미 확정(assignment/SELECTED)이면 reason "이미 확정된 근무예요."로 버튼은 비활성이라 중복 POST는 나가지 않는다. 하지만 이미 성공한 선정을 '거절'로 안내하는 문구가 함께 보인다.
- 상세가 아직 확정을 반영하지 못한 경우(조회 지연 등)에는 prepareNew가 허용되어(result가 null로 지워졌으므로) 새 확인창을 열 수 있다. 서버의 중복 선정 거절(409)에 의존하게 된다.
- 판단: R-1 정책의 "이전 미확정 보호"와 같은 취지로 "이전 성공 보호"(entry.result가 있으면 fresh로 바꾸지 않음)가 필요하다. 사용자 요청으로 허용된 4개 파일 중 훅 파일에 재현 테스트(todo)를 추가해 확정했다. 화면 수준 재현은 추가하지 않았다.

O-2. '재인증 전'에 '최신 조건으로 다시 선정'을 누를 수 없는 보장은 훅이 아니라 상위 화면의 명단 차단(onSessionBlocked → FarmApplicants 세션 차단)에 의존한다. prepareNew는 세션 재확인 여부를 직접 확인하지 않는다. 현재 화면·App 테스트에서 차단·재진입 흐름은 확인됐다.

## 검증 한계(미검증)

- "이전 미확정 → 재확인 POST 401/403" 경로는 훅 단위로만 테스트된다. 화면·App 수준(재진입 후 '결과 다시 확인' 버튼 유지·안내 문구)은 코드 분석으로만 확인했다.
- 최신 버전(2) 재선정 POST가 다시 401/403으로 거절되는 반복 경로는 테스트 대상이 아니다(코드상 같은 fresh 경로).
- 실제 서버·Security 체인의 401/403 응답 형식, 실제 브라우저 bfcache·탭 전환은 모의(jsdom·모의 fetch)로만 확인했다.
- 통합·전체 테스트, 다른 테스트 파일은 실행하지 않았다(요청 범위).

## 보존 확인

- 운영 소스·기존 기록 파일 해시 검증 전후 동일(이 폴더 r1-recheck만 새로 생성)
- 테스트 변경: farm-selection-hook.test.mjs 끝에 R1-D1 재현 todo 2건만 추가(기존 줄 수정 없음, CRLF 유지). 위 128건 표는 추가 전 결과다.
- index 해시 동일(기존 스테이징 26개 유지, 새 스테이징 없음), 커밋·푸시·브랜치 전환 없음
- 다른 worktree의 소스·설정·기록 미수정, 다른 worktree에서 테스트 미실행
- 로그: Node 출력 그대로 CRLF, 줄 끝 공백 0줄
