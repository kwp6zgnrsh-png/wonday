# 관찰 사항: 모집 마감 PR 피드백 재검증 (2026-12-02)

확정 결함은 `FIX_REQUEST.md`의 F-1 하나다. 아래 항목은 결함으로 확정하지 않았다.

## O-1. 같은 키 TARGETS_CHANGED로 미확정을 해제하는 판단의 전제

- 서버 `RecruitmentCloseService.close`는 다음 순서로 처리한다.
  1. 고용주 잠금(`lockEmployer`)
  2. 공고·일정 조회
  3. 같은 키 영수증 조회
  4. REMOVED·상태 검사
  5. 명단 해시 비교(TARGETS_CHANGED)
- 따라서 원 요청이 이미 서버에서 커밋됐다면, 재확인은 영수증을 받는다. 커밋 중이라면 잠금 대기 뒤 영수증을 받는다.
- 남는 경우: 원 요청이 아직 서버에 도착하지 않은 상태(네트워크 지연)에서 재확인이 먼저 처리되는 경우다.
  - 재확인이 TARGETS_CHANGED를 받으면 프런트는 미확정을 해제한다.
  - 늦게 도착한 원 요청도 보통 같은 해시 불일치로 거절된다.
  - 명단이 원래 해시 상태로 정확히 되돌아가면 원 요청이 마감에 성공할 수 있다. 이론상 가능한 경우이며 단위 테스트로 재현하지 않았다.
- 이 경우에도 다음 새 키 요청은 CLOSED 상태 때문에 TARGETS_CHANGED를 받는다. 최신 조회에서는 '마감 상태 확인'이 보이므로 중복 마감은 생기지 않는다.

## O-2. 영수증 조회 뒤의 다른 409도 해당 키에 영수증이 없음을 뜻하지만, 미확정을 유지한다

- 영수증 조회 다음 단계의 거절: RECRUITMENT_CANCELLED, RECRUITMENT_CLOSE_NOT_ALLOWED, 명단 상태 불일치에 따른 WORK_STATE_CONFLICT
- 서버 순서상 이 거절들도 그 키의 미성공을 뜻한다.
- 요청서 정책("TARGETS_CHANGED 외 재확인 실패는 기존 미확정 보존")대로 프런트는 미확정을 유지한다. 검증자 보완 테스트 6건이 이를 확인했다.
- 예: 첫 POST 503 뒤 그 날짜가 모집 취소(REMOVED)되면, 그 날짜의 기록은 '같은 요청으로 마감 결과 확인'만 남는다. 이 확인은 계속 RECRUITMENT_CANCELLED를 받는다.
- 모집 취소된 날짜는 어차피 마감할 수 없어 실질 피해는 작다. 정책 판단은 작업 측 몫이다.

## O-3. focus만으로 세션을 확인하는 동안 열린 확인창은 숨겨졌다가, 확인 성공 뒤 다시 나타난다

- 근거: 코드 판독
- `show()`가 `blocked:true`로 바꾸면 `ready`가 false가 된다.
  - 확인창은 `confirmation&&actions.ready` 조건 때문에 렌더되지 않는다.
  - 모달 effect(deps `[confirmation, actions.ready]`)의 cleanup이 inert와 날짜 잠금을 해제한다.
  - `confirmation` 상태는 남는다.
- `/me` 200 뒤 같은 확인창(이전 preview)이 다시 나타난다.
- `ready`가 false인 동안 다른 날짜는 `begin`을 시작할 수 없다. 그래서 확인창 두 개가 동시에 생기는 경로는 찾지 못했다. POST도 자동으로 나가지 않는다.
- blur·pagehide·visibility hidden이 먼저 오면 패널의 `hide`가 확인창을 닫으므로 이 현상은 없다.

## O-4. 변이 G7(이탈 시 잠금 해제 누락)은 동등 변이다

- 이탈(`hide`) 때 잠금이 걸려 있는 경로는 두 가지다.
  - 조회 중: 중단된 `begin`의 `finally`가 잠금을 해제한다.
  - 확인창 열림: `setConfirmation(null)`에 따른 모달 effect cleanup이 잠금을 해제한다.
- 따라서 `hide`의 잠금 해제를 지워도 결과가 같다. 검출하지 못한 것은 테스트 부족이 아니라 중복 정리 때문이다.

## O-5. jsdom 포커스·inert 모의의 한계

- jsdom은 `inert`의 포커스·클릭 차단을 구현하지 않는다. 테스트는 다음만 확인한다.
  - inert 속성 부여
  - 패널의 focusin 처리(확인창 밖 포커스를 첫 버튼으로 되돌림)
  - keydown 이벤트로 모의한 Tab 처리
- 실제 브라우저의 Tab 순서, 스크린리더, inert 동작은 검증하지 않았다.

## O-6. 작업 측의 기존 테스트 기대값 변경(검증자 확인: 약화 아님)

| 파일 | 변경 | 판단 |
|---|---|---|
| hook | "재확인의 … 409가 선행 미확정을 지우지 않음" 목록에서 TARGETS_CHANGED 제거 | 수정 1의 새 계약에 맞춘 변경 |
| screen | 같은 의미의 단언을 TARGETS_CHANGED에서 IDEMPOTENCY_KEY_CONFLICT로 교체 | 수정 1의 새 계약에 맞춘 변경 |
| app | D-1 보완의 "확인 실패 중 날짜별 모집 현황 숨김"을 "날짜·지원자 조회 진입 유지, 마감만 차단"으로 교체 | 수정 2의 새 계약에 맞춘 변경 |

- 빠진 보호는 새 테스트와 변이 G1·G2·G3 검출로 대체된다.
- TARGETS_CHANGED 외 재확인 거절의 미확정 유지는 검증자 보완 6건으로 넓혔다.

## O-7. 이전 D-1 재검증(`../d1-recheck/`)의 상태

- 이전 세션이 끝나기 전에 실행 로그는 모두 남았다.
  - 6개 파일 99/99 통과, 변이 5종 검출, tsc·ESLint exit 0
  - `meta.txt`·`per-file-final/summary.txt`·`mutation-output.txt`에 있다.
- 최종 요약 문서는 작성되지 못한 채 커밋 `f99f589`에 포함됐다. 이번 작업에서는 그 폴더를 수정하지 않았다.
- 이번 수치와 합산하지 않는다.

## O-8. 테스트 파일 줄바꿈

- `farm-recruitment-close-app.test.mjs`는 CRLF 344줄과 LF 28줄이 섞여 있다. LF 28줄은 작업 측 추가분이다.
- hook·screen 테스트는 LF 위주이고 CRLF가 각 1줄 있다. 검증자 추가분은 각 파일의 다수 형식(LF)으로 넣었다.
- `git diff --check`는 통과했다. `core.autocrlf`가 다음 git 처리 때 정규화한다고 경고한다.

## O-9. 실패한 DOM 동등성 단언의 메모리 사용

- `assert.equal(document.activeElement, 요소)`가 실패하면, Node가 jsdom 요소를 출력하려다 "Array buffer allocation failed"로 수십 초 멈춘 적이 있다(검증자 초안).
- 검증자 테스트는 불리언 비교와 짧은 설명 문자열로 바꿨다.
- 작업 측 테스트의 같은 형태 단언은 이번 실행에서는 정상적으로 실패 메시지를 냈다.
