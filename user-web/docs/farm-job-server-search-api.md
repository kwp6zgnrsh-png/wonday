# 공고 서버 검색·검색 지역 보완

## 작업과 배포

- 작업 폴더: C:\Users\HCB\.codex\worktrees\farm-job-search\wonday
- 브랜치: codex/farm-job-search
- 날짜별 모집 취소를 재검증하는 원래 wonday와 분리했다.
- 실제 DB·서버·외부 지도 API 및 테스트는 실행하지 않았다.
- V18은 기존 공고의 검색 지역을 null로 보존한다. 주소·좌표·일정 버전·약정·변경 이력을 추론 갱신하지 않는다.
- 적용 순서: V18 → 서버 → 프런트. 신규 등록은 지역 코드가 필수이므로 배포 전에 열린 구버전 등록 화면은 새로고침해야 한다. 조회 응답 기존 필드는 유지한다.

## 검색 계약

GET /api/farm/job-postings?page=0&size=20
선택 파라미터: regions, cropCodes, workGroupIds, dates(YYYY-MM-DD), startTime(HH:mm), endTime(HH:mm), q

배열은 반복 파라미터로 보낸다. 같은 항목은 OR, 항목 간은 AND이다. regions는 시도 2자리 또는 시군구 5자리 법정동 코드 접두부이다. 시도 전체가 있으면 그 하위 선택은 정리한다. 일반시 전체는 소속 일반구까지 포함한다.

서버 기준 시작 전 OPEN만 검색하며 정원 충족 공고도 검색한다. 날짜·시간은 같은 일정에서 일치해야 한다. 근무 전체가 입력한 범위에 포함되어야 하며 한쪽만 있으면 해당 경계만 적용한다. 종료 경계는 근무일 당일 기준이므로 익일 종료를 당일 종료로 오인하지 않는다. 시작 >= 종료는 400이다.

q는 Unicode 공백 정리·영문 소문자화·중복 단어 제거 후 코드 포인트 100자·10단어 제한이다. 모든 단어가 제목/작업 내용/주소 중 하나에 부분 일치해야 한다. 빈 검색어는 제한하지 않는다. LIKE 와일드카드가 아닌 리터럴 부분 문자열 조건을 사용한다.

정렬은 기존 ID 역순, 기본 20개·최대 100개이다. DB에서 후보 조건을 적용하고 저장 시간대·일정 조건을 서버에서 최종 판정한 뒤 일치 공고를 기준으로 페이지를 구성한다. 프런트에서 전체 페이지를 모아 검색하지 않는다.

목록의 recruitingWorkDates/recruitingSchedules는 조건에 맞는 날짜만 포함한다. 카드에 일치 날짜를 요약하고 근무시간은 ‘상세에서 확인’으로 유지한다. 상세 API는 전체 일정을 반환한다. 개인 맞춤 추천·찜 서버 저장·이력서 API는 이번 범위가 아니다.

## 지역 코드 출처와 보완

공식 원본: https://www.code.go.kr/stdcode/regCodeL.do
전체자료: https://www.code.go.kr/etc/codeFullDown.do (codeseId=법정동코드)
2026-12-03 수집, ‘존재’ 행의 시·도/시·군·구를 추출했다. 법정동 10자리 코드의 시도 2자리/시군구 5자리를 사용한다. 행정동 코드·통계 지역 코드와 혼용하지 않는다.
리소스: farm-api/src/main/resources/reference/search-regions.csv

코드 갱신은 공식 자료를 다시 검토한 별도 변경으로 수행한다. 폐지 코드를 현재 주소 문자열로 자동 변환하지 않는다. 목록은 서버의 GET /api/farm/job-search/options를 공유하므로 화면에서 코드를 재작성하지 않는다.

- 신규 등록: 기존 작업지/지도 선택을 유지하고, 검색 지역 선택과 고용주 확인을 추가한다.
- 기존 공고: 검색 지역이 null이어도 기본 목록·지원 등은 유지한다. 지역 필터가 있으면 제외된다.
- 고용주 공고 상세의 ‘검색 지역 확인·보완’에서 주소를 확인하고 지역만 별도 저장한다.
- GET/PUT /api/farm/job-postings/{postingId}/search-region
- PUT: expectedVersion, provinceCode, districtCode, confirmed:true
- 주소·좌표·공고 조건 버전·약정은 바꾸지 않는다. 검색 지역 전용 버전과 확인 시각·출처만 기록한다.
- 동일 지역이 이미 저장되어 있으면 현재 결과를 반환한다. 다른 선택의 버전 충돌은 409이다.
- 409/403 뒤 최신 비교 실패는 저장 차단과 초안을 보존한다. 미확정은 최초 본문으로만 사용자가 재확인하며 자동 PUT하지 않는다.
- GET의 현재 반영 확인과 실제 PUT 성공 응답은 구분한다. 이전 성공·충돌 초안은 보존한다.
- 회원/역할 변경 시 정보 숨김, 동일 회원 재인증 복구, 실제 이탈 시 중단, 포커스 세션 확인 중 PUT 유지 처리를 사용한다.

## 검토한 일괄 보완

farm-api/scripts/build-reviewed-search-region-sql.mjs는 검토 완료 JSON을 읽어 SQL을 출력할 뿐 DB에 연결하지 않는다.
공식 코드 쌍·양수 ID·기존 주소·예상 검색 지역 버전을 검사한다. 생성 SQL은 지역 미등록·주소/버전 일치 행에만 적용한다. 현재 지역이 있는 행이나 검토 후 변경된 행은 덮어쓰지 않는다. 반복 실행해도 이미 보완된 행은 건너뛴다.

node farm-api/scripts/build-reviewed-search-region-sql.mjs 검토완료.json 전달할.sql

직접 INSERT·추론 보완·자동 DB 실행은 하지 않는다. 실행 담당자는 행별 영향 건수를 확인한다.

## 검증 인계

테스트는 실행하지 않았다. 검색 파싱/동일 일정 날짜·시간/리터럴 단어/페이징, V18 null 보존과 등록 필수값, 지역 보완 권한/충돌/동일 재요청, 프런트 조건 변경 시 첫 페이지·오래된 응답 차단·정보 숨김·초안/미확정 복구를 재검증해야 한다.
공통 등록 픽스처와 Flyway 버전 기대값은 새 계약에 맞춰 보완한다. 기존 실패를 숨기거나 정보 보호 기대값을 약화하지 않는다.
단위 테스트는 지정 임시 FARM_TEST_VITE_CACHE_DIR로 실행해야 한다. node_modules는 기존 설치를 읽기 공유하며 다른 worktree의 캐시를 쓰지 않는다.

## 기반과 정적 확인

기반 main은 342d90f이다. 서버 compileJava·테스트 소스 compileTestJava, 프런트 TypeScript noEmit·incremental=false와 변경 소스 ESLint(no-cache), 새 테스트·생성 도구의 node --check 문법 검사 및 공백 검사를 수행한다. 테스트 소스 컴파일은 테스트 실행이 아니며 DB·보안 필터·실제 브라우저의 동작 통과를 뜻하지 않는다.

일괄 보완 입력 JSON의 각 항목은 reviewed:true, jobPostingId, expectedVersion, expectedWorkLocation, provinceCode, districtCode를 포함해야 한다. 예: [{"reviewed":true,"jobPostingId":123,"expectedVersion":0,"expectedWorkLocation":"담당자가 조회·확인한 기존 주소 원문","provinceCode":"41","districtCode":"41500"}]. 이 예시의 번호·주소는 실제 적용 값이 아니므로 검토한 값으로 바꿔야 한다.
