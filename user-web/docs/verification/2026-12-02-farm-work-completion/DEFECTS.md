# 개인별 근무 완료 프런트 연결 단위 검증: 결함

- 작성: 검증자(Claude), 2026-12-02
- 운영 코드는 수정하지 않았다. 아래 결함은 재현 테스트와 근거만 남긴다.
- 모든 결과는 jsdom·모의 fetch 기준이다. 실제 브라우저·서버에서는 확인하지 않았다.

## D-1 상세 재조회 중 blur 없는 focus가 진행 중인 완료 POST를 중단한다(심각도: 낮음~중간)

### 재현

- 화면: `tests/farm-work-completion-screen.test.mjs` › "결함 재현 D-1(검증자, 운영 코드 미수정)"
- App: `tests/farm-work-completion-app.test.mjs` › "결함 재현 D-1(App, 검증자, 운영 코드 미수정)"
- 순서
  1. 확인창에서 '근무 완료 확정' → 완료 POST 전송, 응답 대기
  2. '상세 새로 조회' → 지원자 상세 GET 대기(상세 데이터 없음)
  3. blur 없이 window `focus` 발생 → 완료 훅의 세션 확인(/me) 대기
- 기대: 전송된 POST 신호 유지, 응답 200이면 성공 표시
- 실제: POST 신호가 `aborted=true`가 되고, 패널은 "완료 처리됐을 수 있어요…", "완료 여부가 미확정이에요"를 표시한다. 서버가 완료했더라도 화면은 미확정으로 남는다.
- 두 재현 테스트 모두 실패한다(파일별·묶음 실행 모두).

### 원인(소스 판독)

- `FarmApplicantCompletion.tsx`의 `key`는 `applicant.assignment.assignmentId` 또는 `actions.states`의 저장 요청(`saved`)에서만 계산된다.
- 상세 GET 대기 중에는 `applicant`가 null이다. focus 세션 확인 대기 중에는 훅이 `ready=false`라서 `states`가 `{}`이다. 그래서 `key`가 null로 바뀐다.
- `useEffect(..., [cancel, key])`의 정리 함수가 이전 key로 `cancel(key)`를 호출해 진행 중 요청을 중단한다.
- 훅 단독에서는 focus만으로 POST를 중단하지 않는다. 훅 테스트 "blur 없이 focus만 와도 /me 확인(전송 중 요청은 중단하지 않음)"이 통과한다. 따라서 패널의 키 계산이 원인이다.
- 문서(`docs/farm-work-completion-api.md`)의 아래 설명과도 어긋난다.
  - "상세 로딩/실패로 완료 패널을 언마운트하지 않는다"
  - "GET 중 … 진행 중 완료 POST와 결과 패널은 보존한다"

### 영향

- 실제 브라우저에서는 window `focus`가 보통 `blur` 뒤에 온다. `blur`가 오면 POST는 원래 설계대로 중단되므로, 이 결함은 blur 없이 focus만 오는 경우에 한정된다(예: iframe·개발자 도구 등에서 포커스가 돌아오는 경우, 미확인).
- 결과는 오표시가 아니라 불필요한 미확정이다. 같은 근무 재확인으로 서버의 최초 결과를 다시 받을 수 있다. 중복 완료나 잘못된 성공 표시는 없다.
- 같은 형태의 key 계산과 `cancel(key)` 정리가 `FarmApplicantEarlyEnd.tsx`·`FarmApplicantCancellation.tsx`에도 있다. 그 패널들에서 같은 증상이 나는지는 이번 범위가 아니라 실행하지 않았다.

### 수정 제안(참고)

- 진행 중 작업의 key를 ref로 보관하고, 실제 이탈(언마운트·assignmentId 변경)에서만 `cancel`하도록 효과 의존성을 분리한다.
- 또는 세션 확인 대기 중 `states`를 숨기더라도 key 계산에는 훅 내부 원장의 요청(memberId 일치)을 쓰도록 노출을 분리한다.
