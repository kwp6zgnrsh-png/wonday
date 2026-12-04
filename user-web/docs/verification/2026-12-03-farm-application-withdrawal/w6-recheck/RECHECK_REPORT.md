# 지원 취소 W-6 재검증 (2026-12-03)
- 결론: W-6 해결. 새 결함 W-7 1건(낮음).
- 명령(user-web): `node --test tests/farm-application-withdrawal-screen.test.mjs`
  - FARM_TEST_VITE_CACHE_DIR=w6-recheck/.vite-cache-tmp(삭제함), FARM_TEST_VITE_CONFIG_LOADER=runner
- 받은 상태: 61/61 통과. 최종(2회 동일): 75개 중 74 통과, 1 실패(W-7). skip·todo 0.
- 검사 14개를 파일 뒤에만 추가했다. 작성 중 검사 1개는 내 가정이 틀려 고쳤다(취소 불가 안내의 버튼은 재조회 시작 때 바로 사라지고, 그때 초점이 패널로 간다). logs/authoring은 수정 전 기록이다.

## 확인한 것(통과)
준비 오류·취소 불가 각각: 성공 뒤 패널 초점, 다른 곳으로 옮긴 초점 유지, 비집중 호출, 실패 뒤 재시도, 다음 재조회가 초점을 다시 가져가지 않음, 문서 숨김·세션 차단 시 이동 없음, POST 추가 없음. 기존 검사 전부 통과.

## W-7 (낮음)
1. 준비 조회가 "이미 선정됨"(APPLICATION_ALREADY_SELECTED)을 알린다.
2. 재조회 버튼에 초점을 두고 누른다. 3. 새 상세가 선정 상태라 취소 패널 전체가 사라진다.
- 기대: 상세 화면 안의 다른 요소로 초점 이동. 실제: body로 빠짐.
- 원인: FarmApplicationWithdrawalPanel.tsx의 복원은 `root.current?.focus()`뿐인데, 이때 `show`가 false라 root가 없다.
- 영향: 키보드 사용자가 처음부터 다시 이동. 잘못된 취소 요청은 없음.
- 범위: 화면 테스트의 패널 단독 렌더링으로 확인했다. App에서는 실행하지 않았다.
- 제안: 패널이 사라질 때 상세 제목 등 바깥 요소로 옮긴다(상위 화면에서 처리).

## 관찰
대기 중 빈 곳을 눌러 초점을 푼 경우(body)와 버튼이 사라진 경우를 코드가 구분하지 못할 수 있다(실행하지 않음).

## 전후 상태
브랜치·HEAD 1f7a1b13·스테이징 0·index·git status·공유 캐시 시각 동일. 바뀐 파일은 화면 테스트 1개뿐(기존 부분은 바이트 동일).

## 미검증
App·API·서버 테스트, 실제 브라우저·서버·DB·Flyway, 통합·전체 테스트, 타입 검사, ESLint.
