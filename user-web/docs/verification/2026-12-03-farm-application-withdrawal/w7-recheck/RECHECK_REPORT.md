# W-7 재검증 (2026-12-03)

## 결론
W-7 해결. 새 결함 없음. 관찰 1건.

## 실행
위치 user-web. 환경 변수는 FARM_TEST_VITE_CACHE_DIR=이 폴더의 .vite-cache-tmp(절대 경로, 종료 후 삭제), FARM_TEST_VITE_CONFIG_LOADER=runner.

    node --test tests/farm-application-withdrawal-screen.test.mjs
    node --test tests/farm-application-withdrawal-app.test.mjs

| 실행 | 화면 통과/전체 | App 통과/전체 | skip/todo |
|---|---|---|---|
| received(받은 상태) | 78/78 | 17/17 | 0 |
| authoring(임시 PROBE 1개 포함) | 103/103 | 27/27 | 0 |
| final-1 | 102/102 | 27/27 | 0 |
| final-2 | 102/102 | 27/27 | 0 |

실행 간 건수는 더하지 않는다. 화면 24개, App 10개를 파일 끝에만 추가했다. 받은 내용은 바이트까지 같다.

## 확인한 것
- w6-recheck 시작 때와 비교해 바뀐 기존 파일: FarmApplicationHistory.tsx, FarmApplicationWithdrawalPanel.tsx, 테스트 2개. 훅은 바뀌지 않았다.
- 선정 응답으로 패널이 사라지면 같은 상세 제목으로 정확히 한 번 이동(화면·실제 App).
- 패널이 남으면 W-6대로 패널에 남음. POST 거절 기록이 있으면 패널과 버튼 초점 유지.
- 옮긴 초점 유지. 외부로 옮겼다 풀어도 복원 없음. 마우스 호출 이동 없음.
- 이후 재조회·세션 확인이 초점을 다시 가져가지 않음. 재조회 실패 뒤 성공도 제목으로 연결.
- blur·pagehide·숨김·다른 지원·세션 차단·패널 해제·목록 이탈에서 예약 폐기.
- 다른 회원·로그아웃·고용주 확정 시 상세 숨김, 늦은 응답 차단.
- 재조회만으로 POST 추가 없음. 기존 기대값 전부 통과.

## 관찰
재조회 중 다른 요소로 가지 않고 초점만 풀면(빈 곳 클릭 등) 패널이 사라질 때 제목으로 이동한다. 임시 PROBE로 확인(authoring 로그: active H2). focusin이 없어 예약이 남는다. 브라우저가 초점을 푼 경우와 구분하지 못한다. 요청 기준(외부 요소로 이동 후 해제)에는 없는 경우라 결함으로 세지 않았다. PROBE는 삭제했다.

## 미검증
지정 외 테스트, 타입 검사, ESLint, 실제 브라우저·스크린리더, 서버·DB·Flyway·외부 API, 통합·전체 테스트.

## 실행 전후 상태
before/, after/ 참고. 브랜치·HEAD·스테이징 0·index·git status·공유 캐시 같음. 바뀐 기존 파일은 테스트 2개뿐.
git diff --check 종료 0(줄 끝 변환 안내 경고 2건만 있음, 공백 오류 없음). 기록·로그·테스트에 줄 끝 공백 없음.
