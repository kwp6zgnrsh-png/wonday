# 근로자 찜한 일자리 서버 연결

작업 폴더: C:\Users\HCB\.codex\worktrees\farm-job-favorites\wonday
브랜치: codex/farm-job-favorites
작업 시작 main: 1e9384a (origin/main fetch 후 생성)

## 화면 동작

홈·목록·상세의 기존 찜 버튼 배치를 유지하고 근로자 본인의 서버 상태를 사용한다.
MY → 찜한 일자리는 현재 불러온 공고 페이지와 독립적으로 서버 목록을 조회한다.
최근 찜한 순서로 20개씩 다음 페이지를 불러온다.
모집 종료 공고도 목록에 남는다. 일시중단·모집 상태 확인 불가는 마감과 구분한다.
지원 가능한지와 찜할 수 있는지는 별개이며, 최종 지원 판단은 기존 상세·지원 API가 한다.

홈·MY 찜 건수는 서버 전체 건수다. 실패/조회 중에는 0으로 표시하지 않는다.
홈 새로고침과 MY·다른 화면 재진입, 찜 변경 성공 시 최신 상태와 건수를 다시 읽는다.
MY 찜 목록에는 별도 새로 조회 버튼이 있다.
해제 성공으로 카드가 제거될 때 사용자가 포커스를 옮기지 않았다면 찜 목록 제목으로 연결한다.

이전 wonday-server-farm-favorites-v1 브라우저 자료를 읽어 이전하거나 삭제·덮어쓰지 않는다.
새 서버 찜은 비어 있는 상태부터 시작하며 서버에서 등록한 자료만 사용한다.
새 기능의 상태·요청 키·영수증·CSRF는 브라우저 저장소나 URL에 기록하지 않는다.

## API 계약

브라우저 /api/farm 접두사는 기존 프록시를 사용하며 서버에서는 /api 이다.

- GET /api/farm/me/favorites?limit=20&cursor=...
  - 최근 favoritedAt, id 역순의 서버 커서 목록.
  - {items:[{state,posting}],nextCursor,hasMore}.
  - 모집 마감 공고와 현재 공고 목록 밖의 공고도 반환한다.
- GET /api/farm/me/favorites/summary
  - {totalCount:0}.
- GET /api/farm/me/favorites/status?postingIds=1,2
  - 최대 100개 ID의 본인 상태를 조회한다. 프런트는 화면 ID를 나누어 요청한다.
  - 등록하지 않은 공고도 version 0, favorite false로 반환한다.
  - 존재하지 않는 공고는 available false로 구분한다.
- PUT /api/farm/me/favorites/{postingId}: 등록
- DELETE /api/farm/me/favorites/{postingId}: 해제
  - 두 쓰기 모두 JSON {expectedVersion:0}과 Idempotency-Key(UUID v4), CSRF 헤더 사용.
  - workerId, 임의 시각, 기타 필드는 받지 않는다.
  - 최초 및 동일 재요청 모두 HTTP 200으로 처리 당시 State를 반환한다.

State:
{
  "jobPostingId": 101,
  "available": true,
  "favorite": true,
  "version": 1,
  "favoritedAt": "2026-12-03T01:00:00.123456Z",
  "updatedAt": "2026-12-03T01:00:00.123456Z"
}

등록 상태가 실제 바뀔 때만 버전을 증가시킨다.
이미 등록한 공고를 다시 등록해도 최초 찜 시각과 순서가 바뀌지 않는다.
해제 뒤 재등록하면 최근 찜 시각으로 이동한다.
찜하지 않은 공고의 해제는 version 0의 안정된 결과를 보관하며 찜 행을 만들지 않는다.

근로자 세션·DB 역할과 CSRF를 검사한다.
근로자 요청 잠금 → 공고 잠금 뒤 현재 버전을 확인한다.
상태 변경과 영수증 저장은 같은 트랜잭션이다.
같은 키·다른 본문은 IDEMPOTENCY_KEY_CONFLICT로 거절한다.
기존 영수증을 현재 버전 검사보다 먼저 반환한다.

예: 등록 K1 → 해제 K2 → K1 재확인
K1의 등록 당시 결과를 반환하며 현재 해제 상태를 다시 등록하지 않는다.
프런트는 오래된 영수증으로 더 높은 버전의 현재 상태를 덮어쓰지 않고, 재확인 뒤 서버 상태를 다시 조회한다.

## 프런트 복구·정보 보호

쓰기: /me → CSRF → /me → PUT 또는 DELETE → /me.
실제 메서드·공고·버전·요청 키는 변경하지 않고 CSRF만 새로 받는다.
전송 뒤 통신 오류·5xx·잘못된 200·후속 세션 확인 실패는 미확정으로 처리한다.
선행 미확정은 재확인 전처리 실패로 해제하지 않는다.
미확정 중 새 토글은 차단하고 같은 키·본문 재확인만 제공한다.
FAVORITE_VERSION_CONFLICT 등 확정 가능한 거절은 최신 조회 후 사용자가 새로 선택해야 한다.
이전 성공 응답과 새 요청의 미확정을 따로 보존한다.
이미 성공한 같은 요청의 재확인 실패가 그 성공을 미확정으로 바꾸지는 않는다.
별개 요청이 인증 거절된 경우 이전 성공을 근거로 그 요청을 재전송하지 않는다.

단순 창 포커스 이동은 진행 중 쓰기를 유지한다.
문서 숨김·pagehide·실제 화면 이탈·회원 변경은 전처리/쓰기를 중단하고,
이미 전송됐을 수 있으면 최초 요청을 미확정으로 보존한다.
복귀 시 현재 회원을 확인한 뒤 상태·건수·필요한 목록을 새로 읽으며 자동 PUT/DELETE는 없다.
확인된 계정 변경·역할 변경·로그아웃에서는 찜 결과·건수·목록과 해당 농업 본문을 숨긴다.
일시적인 세션 확인 대기는 찜 영역을 잠그며 App 인증을 비워 다른 기능의 쓰기를 중단하지 않는다.
이전 회원의 늦은 조회/쓰기 응답은 새 회원의 자료와 세션을 바꾸지 않는다.

## 파일 흐름

서버:
favorite/FavoriteApi.java → FavoriteService.java → FavoriteRepository / FavoriteReceiptRepository.
Favorite / FavoriteReceipt는 현재 상태와 요청별 처리 영수증을 별도로 보관한다.
SecurityConfig.java는 기존 CSRF 보호를 유지한 WORKER 경로를 추가한다.

프런트:
app/App.tsx → useFarmFavorites.ts → farmFavoriteApi.ts.
FarmFavoriteContext는 기존 카드·상세의 FarmFavoriteButton에 서버 상태를 공급한다.
FarmServerFavorites는 MY 독립 목록·다음 페이지·종료 상태를 표시한다.
FarmFavoriteNotice는 오류·이전 성공·미확정 결과 재확인 경로를 제공한다.
FarmDiscovery / FarmHomeJobs의 기존 카드 배치와 나머지 기능은 유지한다.

## DB 변경과 병합·배포 순서

새 파일: V19__add_worker_job_favorites.sql.
worker_job_favorite와 worker_job_favorite_receipt 두 테이블만 추가한다.
기존 공고·근무·지원·약정·회원 자료를 UPDATE하거나 브라우저 찜을 이관하지 않는다.

동시에 검증 중인 검색·지역 코드 작업이 V18을 사용하므로 이 작업은 V19를 사용한다.
**검색 V18을 먼저 병합하고 이 브랜치에 반영한 뒤 V18 → V19 순서로 배포해야 한다.**
V19만 먼저 운영에 적용한 뒤 V18을 추가하면 Flyway가 낮은 버전을 놓칠 수 있다.
순서가 달라진다면 배포 전 아직 적용하지 않은 신규 마이그레이션 번호와 테스트를 조정한다.
기존에 적용한 마이그레이션 파일의 내용/번호를 변경하지 않는다.

현재 이 브랜치는 V1~V17 + V19이므로 Flyway 테스트 기대 실행 개수는 18,
V3 업그레이드 추가 개수는 15다. 검색 V18 통합 뒤에는 각각 19/16 및 적용 버전 목록을 반영한다.
FlywayMigrationTests는 소스만 갱신했고 실행하지 않았다.
실제 DB 적용은 이번 작업에 포함하지 않는다.

## 검증 및 다음 단위 테스트

테스트 실행·DB 접속·Flyway 실행·서버 기동·커밋·스테이징·푸시는 하지 않았다.
Java compileJava/compileTestJava, 전체 앱 타입 검사, 신규 코드 ESLint,
신규 테스트 및 수정 도우미의 node --check만 수행했다.

작성한 미실행 테스트:
- FavoriteServiceTest / FavoriteApiTest
- farm-favorites-api.test.mjs
- farm-favorites-hook.test.mjs
- farm-favorites-screen.test.mjs
- farm-favorites-app.test.mjs

다음 검증자는 위 범위부터 실행하고 기존 홈·목록·상세·인증 App 테스트의
찜 API 모의 응답과 인증 요청 기대 횟수를 기능 계약에 맞게 보완한다.
기능 코드를 고쳐 통과시키거나 인증·개인정보 기대값을 약화하지 않는다.

node_modules는 기존 설치를 읽는 junction이다.
Vite 검증 시 FARM_TEST_VITE_CACHE_DIR는 이 worktree의 임시 경로,
FARM_TEST_VITE_CONFIG_LOADER=runner를 사용해 공유 .vite/.vite-temp를 갱신하지 않는다.
runner 설정은 이 worktree의 테스트 도우미에만 조건부 추가했다.

실제 Security/CSRF 체인·MySQL 잠금/롤백/인덱스·Flyway 적용·실제 브라우저 동작은 미검증이다.
