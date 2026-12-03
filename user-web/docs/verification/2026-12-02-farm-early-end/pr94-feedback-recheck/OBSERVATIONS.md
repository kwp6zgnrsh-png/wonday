# PR #94 피드백 재검증: 관찰 사항

- 작성: 검증자(Claude), 2026-12-02

## O-1 성공 응답이 진행 중 수동 상세 GET을 대체한다

- POST 대기 중 '상세 새로 조회'를 누르고 POST가 먼저 성공하면, 패널의 onChanged가 상세 자동 갱신을 새로 시작하고 앞선 수동 GET은 중단된다.
- 늦게 온 수동 GET 응답은 표시되지 않는다. 최신 상태를 보장하는 방향이라 결함으로 보지 않는다.
- 검증자 테스트는 자동 갱신 GET도 대기시켜 대기 구간을 관찰했다.

## O-2 미확정 재확인 성공 응답의 내용 대조

- 검증자 테스트 초안은 13:30을 입력하고, 모의 접수 응답은 실제 종료 시각을 14:00(05:00Z)으로 돌려주게 했다.
- 이 경우 HTTP 200이어도 화면이 "아직 확정되지 않았어요"를 유지했다. 응답이 최초 입력과 다르면 성공으로 단정하지 않는 보호 동작으로 보인다(시간 변환·API 범위라 이번에 따로 검증하지 않음).
- 테스트 입력을 14:00으로 맞춘 뒤 최초 시각·사유·본문 유지와 성공 표시를 확인했다.

## O-3 DOM 객체 비교 실패 시 메모리 오류와 실행 시간

- `assert.equal(element, null)`이 실패하면 `RangeError: Array buffer allocation failed`로 끝나 원인을 가리고, 테스트당 수십 초~2분이 걸린다.
- 기준선 6파일 단독 실행에 약 5분이 걸렸고 대부분 이 3건 때문이다.
- 검증자 보강 테스트는 같은 기대값을 `assert.ok(element === null, 설명)`으로 단언한다. 기존 테스트는 바꾸지 않았다.

## O-4 Codex App 테스트의 describe 위치

- `farm-early-end-app.test.mjs`의 새 describe는 파일의 `beforeEach`·`afterEach` 등록보다 앞에 있다.
- node:test는 테스트 실행 시점에 최상위 훅을 적용하므로 통과에는 문제가 없다(기준선 15/15). 다만 읽는 순서상 혼동될 수 있다.

## O-5 실행하지 않은 관련 테스트

- 시간 변환·API·훅 테스트(farm-early-end-api, -hook, 시간 관련)는 지시대로 재실행하지 않았다. 이번 수정 파일(FarmApplicants.tsx, 테스트 2개)과 직접 관련이 없다.
- FarmApplicants.tsx를 함께 쓰는 farm-applicant-schedule, farm-app-history-* 등은 범위 밖이라 실행하지 않았다. `.farm-applicant-detail` 구조에 의존하는 선택자가 있으면 E-2와 같은 불일치가 생길 수 있다.

## O-6 jsdom 검증과 실제 브라우저 검증의 구분

- 이번 결과는 모두 jsdom과 모의 fetch 결과다.
- React DOM 위치 유지, `document.activeElement` 포커스, pagehide·visibilitychange, inert는 jsdom 동작으로만 확인했다. 실제 브라우저의 포커스 링·스크린 리더 낭독·탭 전환 동작은 검증하지 않았다.
- 실제 서버의 CSRF·세션·권한 응답, 실제 DB는 실행하지 않았다. 실제 브라우저 E2E와 통합 테스트도 실행하지 않았다.
