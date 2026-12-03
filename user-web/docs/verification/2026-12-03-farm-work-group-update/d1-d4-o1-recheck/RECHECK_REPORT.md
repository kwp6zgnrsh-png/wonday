# 작업군 수정 D-1~D-4·O-1 재검증 (2026-12-03)

- 대상: 브랜치 codex/farm-work-group-update, HEAD d13327c + 미커밋 구현
- 결론: D-1~D-4와 O-1은 해결됨. 새 결함 D-5(낮음) 1건 발견.
- 모의 HTTP와 React/jsdom만 사용했다. 실제 브라우저·서버·DB·외부 API는 검증하지 않았다.

## 결과
받은 그대로 실행한 결과(요청 명령 전체: 종료 0, logs/requested-command.log):

| 파일 | 통과 | 실패 | 취소 | 건너뜀 | 종료 |
|---|---|---|---|---|---|
| hook | 91 | 0 | 0 | 0 | 0 |
| screen | 69 | 0 | 0 | 0 | 0 |
| app | 31 | 0 | 0 | 0 | 0 |

경계 검사를 추가한 뒤의 결과:

| 파일 | 통과 | 실패 | 취소 | 건너뜀 | 종료 |
|---|---|---|---|---|---|
| hook | 91 | 0 | 0 | 0 | 0 |
| screen | 79 | 1 | 0 | 0 | 1 |
| app | 36 | 1 | 0 | 0 | 1 |

두 표는 같은 테스트를 다시 실행한 것이므로 더하지 않는다. 실패 2개는 모두 D-5다.

파일별 명령(user-web): node --test --test-concurrency=1 --test-reporter=spec tests/farm-work-group-update-<hook|screen|app>.test.mjs
환경변수: FARM_TEST_VITE_CACHE_DIR=%TEMP%/farm-work-group-update-d1-d4-o1-recheck-vite

## 결함 D-5 (낮음, 운영 코드 미수정)
- 조건: "작업군 수정"을 눌러 최신 공고를 기다리는 중에 visibilitychange(visible)만 발생.
- 결과: 조회가 끝나도 창은 안 열리고, 창 소유권이 남는다. 작업군·일정 수정 창이 눌러도 열리지 않는다.
- 원인: 이번에 추가된 [actions.ready] 정리 함수의 close()가 sequence를 올린다. 그래서 begin()의 finally가 소유권을 지우지 않는다. 이 이벤트에서는 hideEditor도 실행되지 않는다.
- 코드를 비교하면 수정 전에는 이 경로에서 소유권이 풀렸다. 수정 전 코드로 다시 실행하지는 않았다.
- 실제 가능성: 보통 hidden이 먼저 와서 준비를 취소하므로 드물 것으로 본다. 창 전환(blur/focus)이 생기면 풀린다.
- 제안: 그 정리 함수에서도 자기 소유권을 해제한다.
- 재현: screen·app "준비 중 탭 표시 이벤트(visible)만 발생 …"

## 관찰
- O-2·O-3은 변경되지 않았고 이번 검증 대상이 아니다.

## 테스트 변경
- 받은 기존 기대값을 바꾸지 않았다. screen·app 파일 끝에 "재검증 보강"만 추가했다.
- 이유: 저장 실패와 재조회가 겹치는 경우, 닫은 뒤의 늦은 응답, 404 비교 과정의 화면, 준비 중 세션 확인, 앱의 pageshow 단독 발생 검사가 없었다.
- 받은 원본은 as-received/에 .txt로 보관했다.

## 미검증
- 실제 브라우저의 포커스·뒤로가기·탭 이벤트 순서, 서버·DB 동작
- 지정한 3개 파일 이외의 테스트, 통합·E2E·전체 테스트
