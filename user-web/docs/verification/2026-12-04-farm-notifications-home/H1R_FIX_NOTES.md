# H-1R 홈 하단 중복 새로고침 수정

## 확인한 재검증 결과

unit-fix-recheck 보고서와 farm-job-list-app 최종 로그를 확인했다. 프런트 9개 파일 중 8개가 전부 통과했고 farm-job-list-app만 10/11로 한 건 실패했다. Java 컴파일 및 WorkCompletionServiceTest 41/41은 통과했다. N-1·H-2와 기존 테스트 불일치 2건은 해결됐으며, 아래는 남은 H-1R 수정이다.

## 수정

FarmServerHomeJobs의 FarmPostingQueryPages에 hideRefresh를 전달해 하단의 별도 목록 새로고침 버튼을 숨겼다. 툴바 아이콘의 현재 조건 목록·캘린더·찜 상태·건수 갱신은 그대로 유지한다. 다음 페이지·추가 조회 오류·마지막 페이지 안내도 유지한다.

- farm-home-tabs-screen: 세 분류와 목록/캘린더 보기에서 툴바 새로고침 하나만 표시하는 회귀 테스트 추가.
- farm-home-tabs-app: 기존 H-1 회귀 테스트에 하단 중복 버튼 없음 단언 추가. 공고 1회 재조회와 찜 건수 갱신 단언 유지.
- farm-home-tabs-screen의 H-2 지연 응답 모의: 같은 Response 재사용 대신 호출마다 새 500 Response 생성. 본문 유지·실패 안내·복구 기대값은 그대로다.
- 기존 farm-job-list-app의 실패 단언은 변경하지 않았다.

## 검증 및 Git 상태

테스트·실제 DB·통합 테스트·커밋·푸시는 실행하지 않았다. 변경 테스트의 node --check와 변경 내용의 공백 검사만 수행한다. 병합 대기 상태(HEAD fa3156f0, MERGE_HEAD ff38ff5c)와 기존 스테이징 615개는 유지한다. 다른 worktree는 읽거나 수정하지 않았다.

재검증 권장: tests/farm-job-list-app.test.mjs, tests/farm-home-tabs-screen.test.mjs, tests/farm-home-tabs-app.test.mjs 각 파일 전체. API·Java 소스는 이번 수정에서 변경하지 않았다.
