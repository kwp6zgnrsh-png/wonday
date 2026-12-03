# PR #126 P2 두 건 재검증 (2026-12-03)

## 결론
P2-1(검색 주소 크기), P2-2(선택지 장애)는 단위 테스트 범위에서 해결됐다. 새 결함은 없다.
실제 HTTP 크기 경계는 확인하지 않았다. JobSearchRequestSizeHttpTest는 컴파일과 소스 확인만 했다.

## 결과
| 파일 | 받은 상태 | 최종(2회 동일) |
|---|---|---|
| JobPostingSearchSizeTest | 4/4 | 9/9 |
| WorkerJobPostingSearchApiTest | 15/15 | 20/20 |
| farm-job-server-search-model | 7/7 | 16/16 |
| farm-job-server-search-api | 73/73 | 85/85 |
| farm-job-server-search-screen | 114/114 | 131/131 |
| farm-job-server-search-app | 33/33 | 39/39 |

실행 횟수별 수는 합산하지 않는다. skip·todo 0.
작성 중 내 검사 1개가 실패했다(선택지 403). 같은 회원으로 확인되면 일반 실패로 처리하는 기존 동작을 잘못 가정한 것이라 고쳤다. logs/authoring은 고치기 전 기록이다.

## 명령
- 서버(farm-api): `gradlew --offline compileJava compileTestJava unitTest --rerun --tests *.JobPostingSearchSizeTest --tests *.WorkerJobPostingSearchApiTest`
- 프런트(user-web): `node --test tests/farm-job-server-search-<model|api|screen|app>.test.mjs` (파일별)
  - FARM_TEST_VITE_CACHE_DIR=pr126-p2-recheck/.vite-cache-tmp(삭제함), FARM_TEST_VITE_CONFIG_LOADER=runner
- `tsc -p tsconfig.app.json --noEmit --incremental false`: 통과
- ESLint --no-cache(farmJobApi.ts, FarmServerSearchControls.tsx, farmServerSearch.ts): 오류·경고 없음
- compileJava: UP-TO-DATE(기존 컴파일 결과가 현재 소스와 일치). compileTestJava: 검사 추가 뒤 실제 컴파일 성공.
- git diff --check: 통과. 로그의 줄 끝 공백 제거함.

## 추가로 확인한 것(모두 통과)
- 크기: 4096 허용·1바이트 초과 거절(영문·한글·특수문자·이모지·공백), 서버·화면의 특수문자 인코딩 길이 일치, 중복 정리 뒤 계산, 첫 쪽부터 마지막 쪽까지 한도 유지, 범위 밖 페이지 거절, 초과 때 인증·목록 요청 없음, 초안·이전 목록 유지, 줄인 뒤 재검색, 서버 400의 code·field, 조회 서비스 미호출.
- 선택지: 500·404·통신 오류·HTML·형식 오류·대기 때 지역·품목만 잠김, 기존 선택 유지, 다시 조회 뒤 복구와 품목 선택 표시, 다음 페이지에도 조건 유지, 401·계정 변경 때 버튼·Enter·초기화 차단.
- 기존 D-1~D-4와 정보 보호 검사 통과.

## 관찰(결함 아님)
- 선택지 장애 중 지역·품목은 하나씩 뺄 수 없다. 계약대로 잠기기 때문이다. 지역·품목이 많아 주소가 초과되면 "조건 초기화"나 다른 조건 축소, 선택지 재조회가 필요하다.
- 선택지 장애 중에는 이미 고른 품목의 이름·코드가 화면에 보이지 않는다(값은 유지·전송).
- 초과 안내는 조건을 줄여도 다음 "검색 적용" 전까지 남는다.
- 검색 조건이 없어도 실제 주소가 4096바이트를 넘으면 서버는 400을 준다.

## 미검증
실제 HTTP·Tomcat 8KB 경계, 운영 프록시, 실제 보안 필터, 큰 Cookie·헤더, DB·Flyway, 실제 브라우저, 통합·전체 테스트, hook·batch-tool 등 지정 밖 테스트.

## 전후 상태
브랜치 codex/farm-job-search, HEAD 45ea7416, 스테이징 0, index, git status, 공유 캐시 시각 동일.
바뀐 기존 파일은 위 테스트 6개뿐이며 기존 내용 뒤에만 추가했다.
