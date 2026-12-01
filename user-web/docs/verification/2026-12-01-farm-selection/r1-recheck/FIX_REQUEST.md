# FIX_REQUEST — R-1 재검증 R1-D1 (2026-12-01)

## 결함
이미 성공한 선정 건에서 '기존 확정 결과 확인'(actions.retry) POST만 401/403으로 거절되면, 훅이 그 건을 "인증 거절로 최신 조건 확인창을 다시 거쳐야 하는 건"(freshConfirmationRequired=true)으로 바꾸고 성공 결과(result)를 지운다.

- 위치: user-web/src/useFarmSelection.ts
  `const freshConfirmationRequired=entry.freshConfirmationRequired||error.postRejected&&!entry.unresolved;`
  이전 미확정(entry.unresolved)은 보호하지만 이전 성공(entry.result)은 고려하지 않는다.
- 결과 상태: phase="success"→(sessionBlocked) result=null, everSent=true, freshConfirmationRequired=true → prepareNew 조건을 모두 통과한다.

## 재현
- 테스트: user-web/tests/farm-selection-hook.test.mjs 끝의 describe "R-1 재검증 O-1: 성공 뒤 결과 재확인 POST 인증 거절" (401·403 두 건, `todo`)
- 절차: 201 성공 → 같은 건 retry → POST 401/403
- 실제: `entry().freshConfirmationRequired` = true (기대 false), 401·403 모두 같은 지점에서 실패
- 전제 단언(성공 결과 보관, 재확인 POST 1건 추가)은 통과했다. 뒤따르는 prepareNew=false 단언은 앞 단언 실패로 실행되지 않았으며, 코드상 현재 true를 반환한다.
- 출력: o1-hook-output.txt

## 영향
- 재인증 후 화면에 "선정 요청이 인증·권한 검사에서 거절됐어요. 최신 조건의 확인창을 다시 거쳐 선정해 주세요."가 표시된다. 실제로는 이미 선정에 성공한 건이다. '기존 확정 결과 확인' 버튼도 사라진다.
- 최신 상세가 확정(assignment/SELECTED)을 반영하면 reason "이미 확정된 근무예요."로 재선정 버튼이 비활성이라 중복 POST는 나가지 않는다.
- 상세가 아직 확정을 반영하지 못하면 prepareNew로 기록을 지우고 새 선정 확인창을 열 수 있다. 이 경우 중복 선정 방지는 서버(409)에만 의존한다.

## 요청
- 이전 성공 결과가 있는 건(entry.result 존재 또는 phase success)의 재확인 POST 인증 거절은 freshConfirmationRequired로 바꾸지 않는다(이전 미확정 보호와 같은 취지).
- 재인증 후에는 '같은 지원 건의 선정 결과 다시 확인'(최초 요청 retry) 경로를 유지하고, prepareNew로 이전 성공 기록을 지울 수 없게 한다.
- 성공 결과를 재인증 후에도 보여줄지(sessionBlocked 동안 result를 비우는 기존 정책 유지 여부)는 정책 판단이 필요하다. 회원 전환 시 이전 회원 자료를 숨기는 F01 보호는 약화하지 않는다.
- 수정 후 위 todo 2건의 `todo` 옵션을 제거해 일반 테스트로 통과시키고, 화면 수준(재진입 후 문구·버튼) 회귀 테스트 추가를 권장한다.
