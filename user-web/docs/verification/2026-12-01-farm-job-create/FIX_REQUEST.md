# FIX_REQUEST — 공고 등록 API·카카오 지도 선택 연결

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-job-create\wonday`, 브랜치 `codex/farm-job-create`, HEAD `c77124f` + 미커밋 구현
운영 코드는 수정하지 않았다. 재현 테스트는 node:test `todo`로 실행하며, 실행 결과의 `todo 3`이 아래 3개다.

## F01. 201 성공 뒤 세션 확인이 실패하면 '결과 확인 필요'가 사라져 중복 등록이 가능함

### 심각도

중간. 서버에는 이미 공고가 만들어졌는데, 사용자가 안내를 받지 못한 채 같은 공고를 다시 등록할 수 있다(중복 공고). 데이터 손상은 없다.

### 재현 조건

1. 고용주가 정상 입력으로 등록한다. POST `/api/farm/job-postings`가 201과 올바른 응답(공고 501)을 돌려준다.
2. 성공 직후 같은 고용주인지 다시 확인하는 `GET /me`가 401을 돌려준다(세션 만료·일시 오류).
3. 화면에는 "고용주 로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요. HTTP 401"과 '로그인 상태 확인' 버튼만 보인다. '내 공고에서 등록 결과 확인' 버튼은 없다.
4. '로그인 상태 확인'을 누르고 `/me`가 같은 고용주로 확인되면 빈 새 양식이 열린다. 바로 다시 등록할 수 있다.

### 원인(소스 기준)

- `farmJobCreateApi.ts`: 성공 뒤 `sameEmployer(memberId, signal, true)`가 실패하면 `outcomeUnknown=true`와 `sessionChanged=true`를 함께 가진 오류를 던진다. 메시지는 세션 안내 문구이며, 결과 미확정 문구(`unknownMessage`)가 아니다.
- `useFarmJobCreation.ts`의 `submit`: `problem.sessionChanged ? "blocked" : problem.outcomeUnknown ? "unknown" : "editing"`. 세션 변경을 먼저 보기 때문에 결과 미확정이 `blocked`로 바뀐다.
- `FarmJobCreate.tsx`: '내 공고에서 등록 결과 확인' 버튼은 `phase === "unknown"`일 때만 보인다.
- 훅 상태는 `memberId`로 만든 `owner` 객체에 묶여 있다. `farmAuth.refresh()`가 회원을 잠시 `null`로 바꿨다가 되돌리면 새 `owner`가 되어, 같은 고용주여도 이전 결과(차단·미확정)가 사라진다.

### 영향

- 문서(`user-web/docs/farm-job-create-api.md`)는 "POST 통신 오류·5xx·잘못된 성공 응답·성공 이후 세션 확인 실패는 결과 확인이 필요하다. 내 공고를 먼저 확인하도록 하고 새 제출을 막는다"고 정한다. 지금 동작은 이 중 '성공 이후 세션 확인 실패'에서 어긋난다.
- 같은 고용주가 다시 확인되는 순간 새 양식이 열려 중복 등록이 가능해진다.

### 기대 동작

- 성공 뒤 세션 확인 실패는 결과 미확정으로 표시한다.
  - 안내 문구: "다시 등록하지 말고 내 공고에서 먼저 확인"
  - '내 공고에서 등록 결과 확인' 버튼을 제공한다. 로그인 확인 버튼은 함께 둘 수 있다.
- 같은 고용주로 다시 확인돼도 내 공고 확인 전에는 새 등록 양식을 바로 열지 않는다.
- 실제로 다른 계정이 확인되면 이전 결과를 숨기는 기존 동작은 유지한다.
- 자동 재전송은 하지 않는다.

### 실패 테스트

`user-web/tests/farm-job-create-app.test.mjs`의 describe "결함 재현(FIX_REQUEST F01)" 아래 테스트 2개다.

| 테스트 | 현재 실패 |
|---|---|
| 201 뒤 세션 확인 실패 → 등록 결과 확인 필요 안내와 '내 공고에서 등록 결과 확인' 제공 | 안내가 `["고용주 로그인 계정이 변경됐거나 만료됐어요. 로그인 상태를 확인해 주세요.HTTP 401"]`뿐 |
| 201 뒤 세션 확인 실패 → 같은 고용주로 다시 확인돼도 내 공고 확인 전에는 새 등록을 열지 않음 | "새 등록 양식이 바로 열리면 안 됨" 단언 실패 |

수정 뒤 `todo` 옵션을 지워 일반 테스트로 고정한다. 기대값은 바꾸지 않는다.

```powershell
cd C:\Users\HCB\.codex\worktrees\farm-job-create\wonday\user-web
node --test tests/farm-job-create-app.test.mjs
```

### 수정 방향(참고)

- 훅에서 `outcomeUnknown`을 `sessionChanged`보다 먼저 판정하거나, '결과 미확정 + 로그인 확인 필요'를 따로 표시한다.
- 미확정 표시를 `owner` 객체가 아니라 회원 ID 기준으로 보관해, 같은 회원이 다시 확인돼도 내 공고 확인 전까지 유지한다.

## F02. 주소 검색 중 주소를 바꾸면 '주소를 검색하고 있어요.'가 다음 검색 전까지 남음

### 심각도

낮음. 잘못된 좌표나 등록은 생기지 않는다. 진행 중이 아닌데 진행 중으로 보이고, 버튼 문구가 "주소 다시 검색"으로 남는다.

### 재현 조건

1. 작업지 주소 검색을 누른다. Geocoder 응답을 기다리는 동안 상세 주소나 시·군을 바꾼다.
2. 이전 주소의 응답은 의도대로 무시된다.
3. 하지만 `role=status`의 "주소를 검색하고 있어요."가 계속 보이고, 다시 검색하기 전까지 사라지지 않는다.

### 원인(소스 기준)

`FarmWorkplacePicker.tsx`의 `search()`에서 `finally`가 `if (id === sequence.current) setBusy(false)`만 실행한다. 주소가 바뀌면 `owner` effect가 `sequence`를 올리므로 이전 검색은 `busy`를 끄지 않는다. 주소 변경 시 `busy`를 초기화하는 코드도 없다. `pageshow`에서만 `setBusy(false)`가 있다.

### 기대 동작

주소가 바뀌어 이전 검색을 무효화할 때 검색 중 표시를 끄고, 버튼 문구를 "작업지 주소 검색"으로 되돌린다. 늦은 응답을 무시하는 기존 동작은 유지한다.

### 실패 테스트

`user-web/tests/farm-kakao-map.test.mjs`의 describe "결함 재현(FIX_REQUEST F02)" → "검색 중 주소를 바꾸면 '검색 중' 표시가 남지 않음".

현재 실패: 상태 문구가 `["주소를 검색하고 있어요.","작업장 위치를 확정해 주세요. …"]`이다.
