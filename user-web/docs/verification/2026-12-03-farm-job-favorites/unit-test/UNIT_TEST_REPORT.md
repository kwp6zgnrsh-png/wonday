# 찜한 일자리 단위 테스트 보고서 (2026-12-03)

## 결론
- 새 결함은 2건이고 둘 다 심각도 낮음이다. 운영 코드는 고치지 않았다.
- 나머지 핵심 검증은 통과했다. V18·V19는 소스만 읽어 확인했다.
- 실행 횟수별 통과 수는 합산하지 않는다.

## 명령
- 서버(farm-api): `gradlew --offline testClasses unitTest --rerun --tests *.favorite.FavoriteServiceTest --tests *.favorite.FavoriteApiTest`
- 프런트(user-web): 파일마다 `node --test tests/<파일>.test.mjs`
  - `FARM_TEST_VITE_CACHE_DIR`=이 폴더 안 `.vite-cache-tmp`(실행 뒤 삭제), `FARM_TEST_VITE_CONFIG_LOADER=runner`
- 타입 검사: `tsc -p tsconfig.app.json --noEmit --incremental false` → 통과(받은 상태, 최종)
- Java 컴파일: 받은 상태의 compileJava·compileTestJava는 UP-TO-DATE, 검사 추가 뒤 테스트 소스는 실제 컴파일 성공

## 우선 대상
| 파일 | 받은 상태 | 최종(2회 동일) |
|---|---|---|
| FavoriteServiceTest | 9/9 | 35/35 |
| FavoriteApiTest | 3/3 | 11/11 |
| farm-favorites-api | 6/6 | 81/81 |
| farm-favorites-hook | 7/7 | 59개 중 57 통과, 2 실패(F-1) |
| farm-favorites-screen | 3/3 | 26/26 |
| farm-favorites-app | 1/1 | 14개 중 13 통과, 1 실패(F-2) |

## 추가로 실행한 기존 테스트
이유: App이 근로자 홈·목록·상세·MY에서 찜 건수·상태를 새로 조회하므로 호출 수와 모의 응답이 달라진다.

| 파일 | 받은 상태 | 최종(2회 동일) | 조치 |
|---|---|---|---|
| farm-job-list-app | 11개 중 9 통과, 2 실패 | 11/11 | 브라우저 저장 기대를 서버 저장 계약으로 변경. 회원 격리·기존 저장소 보존 검사는 유지 |
| farm-login-app | 14개 중 13 통과, 1 실패 | 14/14 | 찜 조회의 /me 횟수를 반영. 고용주 찜 요청 0회 검사 추가 |
| farm-app-history-app | 10개 중 9 통과, 1 실패 | 10/10 | 찜 모의 응답만 추가 |
| farm-condition-confirmation-app | 11개 중 1 통과, 10 실패 | 11/11 | 찜 모의 응답만 추가 |
| farm-job-screens | 52/52 | 52/52 | 없음 |
| farm-salary-app | 11/11 | 11/11 | 없음 |
| farm-insurance-guide-app | 18/18 | 18/18 | 없음 |
| farm-change-reason-app | 11/11 | 11/11 | 없음 |
| auth-bottom-navigation | 1/1 | 1/1 | 없음 |

skip·todo 0. 받은 상태의 실패 14건은 모두 예전 계약·모의 응답 부족이며 운영 코드 결함이 아니다.

## 결함
### F-1 (낮음) 재확인 때 경로 오류 404를 받으면 미확정이 풀림
1. PUT이 503이라 결과를 모르는 상태가 된다.
2. 같은 요청 재확인이 HTML 404 또는 코드 없는 404를 받는다.
3. 기대: 미확정 유지. 실제: 거절로 확정되어 새 토글이 열린다.
- 원인: `useFarmFavorites.ts` send()의 `failure.status===404`가 코드를 보지 않는다.
- 영향: 처음 요청이 실제로 저장됐어도 "거절"로 안내한다. 이후 최신 상태를 다시 조회하고 서버가 버전을 검사하므로 잘못 덮어쓰지는 않는다.
- 제안: `JOB_POSTING_NOT_FOUND` 코드가 있을 때만 확정. (코드 있는 404가 해제되는 검사는 통과)
- 재현: farm-favorites-hook `[재현 F-1]` 2개.

### F-2 (낮음) 재확인으로 카드와 안내가 사라지면 키보드 위치를 잃음
1. MY 찜 목록에서 해제 → 503 → 미확정.
2. "같은 요청으로 찜 결과 확인"을 키보드로 눌러 성공한다.
3. 기대: 목록 제목 등으로 이동. 실제: 포커스가 body로 빠진다.
- 원인: 포커스 이동이 카드의 찜 버튼(FarmFavoriteButton)에만 있고, FarmFavoriteNotice의 재확인 버튼에는 없다.
- 영향: 키보드·화면 낭독기 사용자가 처음부터 다시 이동해야 한다. 일반 해제는 정상(통과).
- 재현: farm-favorites-app `[재현 F-2]` 1개.

## 관찰 (소스 확인, 결함 검사로 만들지 않음)
- 버전 충돌 뒤 "최신 찜 상태 확인"에 성공해도 충돌 안내가 남는다. 같은 공고를 다시 선택해 성공해야 사라진다.
- 창 포커스만 나갔다 와도 MY 목록을 잠시 지우고 첫 페이지부터 다시 읽는다. 불러온 다음 페이지와 카드의 포커스가 사라진다.
- 상태 조회가 실패해도 버튼 문구는 "찜 상태 확인 중"이다. 실패 자체는 안내 영역에 나온다.
- 찜 쓰기 403은 CSRF 거절이어도 세션 변경으로 보고 농업 본문을 숨긴다.

## V18·V19 정적 확인
- 현재 V1~V17 + V19, 파일 18개. 기존 마이그레이션 변경 없음. V19는 두 테이블 생성만 한다.
- 검색 worktree(읽기만)에 V18, 지원 취소 worktree에 V20이 있다. 배포 순서는 V18 → V19 → V20.
- outOfOrder 설정이 없다. V19를 먼저 적용하면 나중에 넣은 V18은 순서 문제로 적용되지 않거나 검증에서 막힐 수 있다.
- Flyway 테스트 기대값 18/15는 현재 파일과 맞다. V18 통합 후 19/16, 버전 목록 2곳과 주석 수정 필요. V20까지면 20/17.
- FlywayMigrationTests는 컴파일만 했다.

## 실행 전후 상태
- 브랜치 codex/farm-job-favorites, HEAD 1e9384a3, 스테이징 0, index 해시, 공유 .vite·.vite-temp 시각 동일.
- 바뀐 기존 파일은 테스트 10개뿐: 찜 테스트 6개(뒤에 추가만, 기존 앞부분 해시 동일), 위 기존 App 테스트 4개(`evidence/existing-tests.diff`).
- before/hashes.txt에 없는 추적 제외 파일(빌드 결과 등)은 비교하지 않았다.

## 미검증
실제 MySQL(잠금·경합·롤백·인덱스), Flyway 실행, 실제 Security·CSRF 필터(선언은 소스로만 확인), 서버 기동, 실제 브라우저, 외부 API, 통합·전체 테스트, 위 표 밖의 테스트, ESLint.
