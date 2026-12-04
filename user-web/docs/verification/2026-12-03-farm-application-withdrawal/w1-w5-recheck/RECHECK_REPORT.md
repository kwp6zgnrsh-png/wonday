# 선정 전 지원 취소 W-1~W-5 재검증

## 결론
W-2~W-5는 단위 테스트에서 해결됐다. W-1은 SQL을 읽어 확인한 범위에서 해결됐고 실제 DB에는 적용하지 않았다. 낮은 심각도의 새 결함 W-6이 1건 있다(재현 검사 2개 실패로 남김).

## 결과 (실행별 수치이며 서로 더하지 않음)
| 대상 | 받은 상태 | 최종 |
|---|---|---|
| ApplicationWithdrawalServiceTest | 41/41 통과 | 41/41 통과 |
| ApplicationWithdrawalApiTest | 19/19 통과 | 19/19 통과 |
| api | 77/77 통과 | 95/95 통과 |
| screen | 33/33 통과 | 59개 중 57 통과, 2 실패(W-6) |
| app | 9/9 통과 | 14/14 통과 |

skip·todo 0. 추가: api 18, screen 26, app 5. 서버 테스트와 기존 검사·기대값은 바꾸지 않았다.
프런트 tsc(`--noEmit`) 통과. 서버 테스트 소스 컴파일 통과(UP-TO-DATE, FlywayMigrationTests.class가 현재 소스보다 나중에 생성됨).

## 명령
- 서버(farm-api): `gradlew --offline testClasses unitTest --rerun --tests *.ApplicationWithdrawalServiceTest --tests *.ApplicationWithdrawalApiTest`
- 프런트(user-web): `FARM_TEST_VITE_CACHE_DIR=<이 기록 폴더>/.vite-cache-tmp FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/farm-application-withdrawal-{api,screen,app}.test.mjs` (파일마다 따로)
- 타입: `tsc -p tsconfig.app.json --noEmit --incremental false`

## 결함 W-6 (낮음): 재조회 버튼이 사라지면 초점을 잃는다
1. 준비 조회가 실패하거나 취소 불가 안내가 나온다.
2. 초점을 "최신 지원 상세 다시 조회"에 두고 누른다.
3. 재조회가 성공하면 버튼이 사라진다.
- 기대: 초점이 패널 안에 남는다.
- 실제: 초점이 body로 빠져 키보드 사용자가 위치를 잃는다.
- 원인: `FarmApplicationWithdrawalPanel.tsx`는 POST(`send`) 뒤에만 초점을 복원한다. 재조회로 버튼이 사라지는 경로에는 복원이 없다.
- 제안: 사라진 버튼에 초점이 있었을 때만 패널로 옮긴다.
- 재현: screen 2개(`[재현 W-6]`).

## W-1 정적 확인
- V20은 `ck_application_not_selected_reason`만 교체한다. 기존 WORK_CANCELLED·RECRUITMENT_CLOSED, NOT_SELECTED 상태 조건, BINARY 비교를 보존하고 WORKER_WITHDRAWN만 더한다.
- 현재 파일 중 이 제약을 마지막으로 바꾼 것은 V15이며 V16·V17은 건드리지 않는다.
- 마감 연결 제약 `ck_application_recruitment_closure`는 그대로다. 연결이 없는 WORKER_WITHDRAWN은 이 조건을 만족한다.
- V1~V17 파일은 수정되지 않았다.
- FlywayMigrationTests는 허용, 잘못된 상태·사유 거절, 값 보존을 검사하도록 작성돼 있다. RECRUITMENT_CLOSED가 V20 뒤에도 저장되는지는 새 검사에 없다(관찰).

| 상황 | 파일 수 | 빈 DB 기대 실행 수 | V3에서 올릴 때 |
|---|---|---|---|
| 현재 브랜치(V1~V17, V20) | 18 | 18 (소스와 일치) | 15 (소스와 일치) |
| V18·V19 통합 뒤 | 20 | 20 | 17 |

통합 뒤에는 위 기대 개수 2곳과 버전 목록 2곳("18","19" 추가), 클래스 설명을 고쳐야 한다.
V20을 운영에 먼저 적용하면 안 된다. 설정에 outOfOrder가 없어 뒤늦은 V18·V19가 순서 문제로 막힌다. V18·V19 파일은 각각 검색·찜 worktree에 있다.

## 확인한 것
- W-2: 시간대 null + 취소 불가 이유 6종·기존 영수증 허용. 시간대 null + 취소 가능, 다른 형식은 거절.
- W-3: 409·400·404 뒤 재조회 버튼이 실제 상세를 다시 부르고 POST는 늘지 않는다.
- W-4: 실패·미확정·재확인 뒤 초점이 패널 안에 남고, 밖으로 옮긴 초점은 유지된다.
- W-5: 재조회 성공 때만 준비 오류가 사라진다. 실패하면 유지되고, 늦은 옛 응답이 되살리지 않는다.
- 기존 미확정·성공·동일 재요청·재지원·계정 변경 숨김 검사 통과.

## 관찰
- 거절 뒤 재조회에 성공해도 POST 거절 문구와 재조회 버튼은 남는다(서버가 실제로 거절한 기록이라 결함으로 보지 않음).

## 실행 전후
브랜치·HEAD(1f7a1b13)·스테이징 0·index 해시·git status·공유 `.vite`·`.vite-temp` 시각이 같다. 바뀐 파일은 프런트 테스트 3개뿐이다. 임시 캐시는 삭제했다. 자세한 값은 before/, after/.

## 미검증
실제 DB·Flyway 실행·서버·브라우저, 통합·전체 테스트, 다른 단위 테스트, ESLint.
