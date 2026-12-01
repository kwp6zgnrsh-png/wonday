# 고용주 선정 R1-D1 수정 재검증 (2026-12-01)

- 폴더: C:\Users\HCB\.codex\worktrees\farm-selection\wonday
- 브랜치: codex/farm-selection, HEAD 5393dcd + 미커밋 변경(기존 스테이징 26개 파일, index 해시 4643b4a… 전후 동일)
- 성격: 작업 브랜치 단독 재검증. main 통합 후 검증이 아니다. 이전 F01(71건)·R-1(128건·130건) 실행 수와 합산하지 않는다.
- 대상 수정: user-web/src/useFarmSelection.ts, user-web/tests/farm-selection-hook.test.mjs (R1-D1: r1-recheck/FIX_REQUEST.md)

## 실행 결과

| 파일 | 선언 기준 예상 | 기준선(전달받은 상태) | 최종(검증자 보완 후) |
| --- | --- | --- | --- |
| farm-selection-hook.test.mjs | 34 | 34 통과 | 36 통과 |
| farm-selection-screen.test.mjs | 40 | 40 통과 | 42 통과 |
| farm-selection-app.test.mjs | 6 | 6 통과 | 6 통과 |
| 합계 | 80 | 80 통과 | 84 통과 |

- 모든 실행 실패 0·skip 0·todo 0, exit 0. 3개 파일 묶음은 `--test-concurrency=1` 순차 실행(Vite 캐시 경합 방지). 명령·시각은 node-commands.txt.
- 기준선 80건은 예상과 일치한다(반복 생성 테스트 `for (const status of [401,403])` 포함 수). 최종 84건의 차이 4건은 아래 검증자 보완 테스트다(훅 2, 화면 401·403 반복 생성 2).
- R1-D1 재현 테스트 2건은 todo가 제거된 일반 테스트로 실행되어 통과했다(기준선·최종 모두 todo 0).

## 코드 확인(useFarmSelection.ts)

- 7·13줄: 내부 ledger에는 결과를 보존하고, 화면용 states는 sessionBlocked 기록의 result를 null로 가린다(visibleStates).
- 48줄: `freshConfirmationRequired = … || error.postRejected && !entry.unresolved && !entry.result` — 이전 성공이 있으면 켜지지 않는다.
- 49줄: 오류 시에도 result를 entry.result로 유지한다. 62줄 prepareNew는 내부 result가 있으면 거절한다.
- 57·64줄: reset·prepareNew의 상태 갱신도 visibleStates를 거친다.
- 17~18줄: cancel은 task.entry.result가 있으면 phase success·result를 유지한다.

## 검증자 보완 테스트(기존 기대값 수정 없음, 파일 끝에 추가)

- 훅 "R1-D1 재검증 보완: 다른 기록 정리·재확인 중단" 2건
  1. 차단된 성공 기록이 있을 때 다른 기록(404 거절)의 reset, 다른 기록(전송 전 세션 차단)의 prepareNew 후에도 차단된 결과가 null로 유지되고 성공 이력·fresh=false 유지, POST 없음.
  2. 진행 중 결과 재확인을 cancel(차단 전) → 성공 결과 유지·표시. 차단 후 진행 중 재확인을 탭 숨김으로 중단 → 이력 유지·결과 숨김, prepareNew 거절, 같은 건 재확인 200으로 표시 복구, 모든 POST 본문 termsVersion 1.
- 화면 "R1-D1 재검증 보완: 성공 뒤 재확인 POST 인증 거절 화면" 2건(401·403)
  - 기존 확정 결과 확인 성공 → 재확인 POST 거절 → 명단 전체 차단·지원자 정보 숨김·이전 receipt 미노출 → 로그아웃 렌더 빈 화면 → 같은 회원 재진입(최신 상세 버전 2)에서 "인증·권한 거절/최신 조건 확인창/최신 조건으로 다시 선정" 안내 없음, 결과 미노출, POST 없음, '같은 지원 건의 선정 결과 다시 확인' 버튼 유지 → 눌러 200이면 "기존 확정 결과를 확인했어요" 복구, 모든 POST termsVersion 1(최신 props 2 미사용).

## 중점 확인

| 항목 | 근거 | 판정 |
| --- | --- | --- |
| 201 성공 → 재확인 POST 401/403 뒤 이전 성공 유지 | 훅 R1-D1 2건(phase success) | 해결 |
| fresh=false, prepareNew로 성공 기록 삭제 불가 | 훅 R1-D1 2건, 보완 훅 2 | 해결 |
| 세션 차단 중 이전 receipt 미노출 | 훅 result null, 보완 화면 2건 | 확인 |
| 다른 회원·로그아웃에서 이전 회원 결과 미표시 | 훅 R1-D1(다른 회원 키 없음), 보완 화면(로그아웃 빈 화면) | 확인 |
| 같은 회원 재인증·재진입만으로 결과 노출·새 POST 없음 | 훅 R1-D1, 보완 화면 | 확인 |
| 재확인 POST 반복 401/403에도 이력 유지 | 훅 R1-D1(두 번째 거절 후 success) | 확인 |
| 같은 회원 재확인 성공 시 표시 복구 | 훅 R1-D1, 보완 훅 2, 보완 화면 | 확인 |
| 재확인은 최초 요청 버전 유지 | 훅 R1-D1(4건 모두 1), 보완 훅 2, 보완 화면(props 2에서도 1) | 확인 |
| 다른 기록의 reset·prepareNew가 차단 결과 재노출 안 함 | 보완 훅 1 | 확인 |
| 진행 중 재확인 이탈·중단이 성공 이력 유지 | 보완 훅 2 | 확인 |
| 최초 POST 401/403은 R-1 정책대로 최신 확인창 필요 | 기존 R-1 훅·화면·App 테스트 통과 | 유지 |
| 이전 미확정은 재확인 전처리 실패·401/403으로 해제 안 됨 | 기존 R-1 훅 테스트·기존 미확정 테스트 통과 | 유지 |
| F01 재인증 복구·새 세션 오류 재차단·늦은 응답 차단 | 기존 화면·훅 테스트 통과 | 유지 |
| 화면이 이전 성공을 '새 선정 필요'로 안내하지 않음 | 보완 화면 2건 | 확인 |

## 확정 결함

없음. R1-D1은 수정으로 해결됐다(재현 테스트 2건이 일반 테스트로 통과).

## 관찰

- 관찰 1: 훅의 states는 회원 구분 없이 모든 기록을 담는다(visibleStates는 세션 차단 기록의 result만 가림). 세션 차단되지 않은 이전 회원의 성공 기록도 states 객체에는 남아 있다. 현재 소비자는 FarmApplicantSelection.tsx 15줄 한 곳이며 현재 회원 키로만 조회하므로 화면에 노출되지 않는다. 기존 설계이며 이번 수정의 결함은 아니다. 앞으로 states를 순회하는 소비자가 생기면 회원 필터가 필요하다.
- 관찰 2: 세션 차단 중 내부 phase는 success로 남는다. 화면은 sessionBlocked 분기를 먼저 그리므로 문제없지만, phase만 보는 소비자가 생기면 차단 상태를 함께 확인해야 한다.

## 검증 한계

- 보완 테스트가 수정 전 코드에서 실패하는지는(운영 코드 수정 금지로) 확인하지 않았다. 코드 분석상 reset의 숨김 유지와 cancel의 이력 유지 단언이 수정 전 동작과 다르다.
- App 수준에서 성공 → 재확인 거절 → 재인증 경로는 테스트하지 않았다(훅·화면 수준만).
- 실제 서버·Security 체인의 401/403, 실제 브라우저 탭 전환·bfcache는 모의로만 확인했다. API 테스트·전체 테스트는 실행하지 않았다(요청 범위).

## 보존 확인

- 운영 코드(user-web/src) 해시 전후 동일, index 해시 동일(기존 스테이징 26개 유지, 새 스테이징 없음), 커밋·푸시·브랜치 전환·병합 없음
- 테스트 변경: farm-selection-hook.test.mjs·farm-selection-screen.test.mjs 끝에만 추가(기존 줄 수정 없음, CRLF 유지)
- 이전 F01·R-1 보고서·로그 미수정, 다른 worktree 미접근
