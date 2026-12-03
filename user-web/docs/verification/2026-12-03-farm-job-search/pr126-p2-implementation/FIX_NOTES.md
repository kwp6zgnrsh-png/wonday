# PR #126 P2 두 건 수정

검토 head 45ea74161ebea1e372cb785da72fa9555694a483 기준 피드백을 반영했다.

## P2-1
GET을 유지하며 정리 후 브라우저 경로·최대 페이지를 포함한 4096바이트 크기 계약을 프런트·서버에 추가했다. 실제 수신 경로·쿼리도 검사한다. 화면은 초안을 유지하고 조건 축소를 안내하며 초과 요청을 보내지 않는다. 페이지는 서버 int 범위로 제한한다. 최대 복합 조건 거절·정확한 경계·1바이트 초과·한글 인코딩·MVC 오류 계약·요청 미전송 회귀 검사를 추가했다.

## P2-2
선택지 실패·대기에서 지역·품목만 잠그고 검색어·날짜·시간·작업군 검색을 허용한다. 인증 변경 시 검색 적용 차단은 유지한다. 기존 선택값은 제거하지 않는다. 화면·App에서 독립 조건이 실제 목록 요청으로 전달되는 회귀 검사를 추가했다. 예전 화면 검사의 전체 검색 잠금 기대값은 새 계약에 맞춰 변경했다.

## 실제 HTTP 확인용 소스
JobSearchRequestSizeHttpTest는 integration 태그이며 임베디드 Tomcat 8KB에서 최대 허용 조건·한도 초과를 실제 루프백 HTTP로 검사하도록 작성했다. 실제 앱 부팅·DB·Flyway·Security 필터는 사용하지 않는다. 이번에는 컴파일만 하며 실행하지 않는다. 운영 프록시와 임의로 큰 헤더의 경계는 별도 확인이 필요하다.

## 다음 단위 재검증
- JobPostingSearchSizeTest
- WorkerJobPostingSearchApiTest
- 프런트 farm-job-server-search-model·api·screen·app 테스트

기존 D-1~D-4·초안·이전 성공·미확정·정보 숨김 기대값을 유지한다. 테스트·통합 테스트·실제 DB·커밋·푸시는 실행하지 않았다. 다른 worktree는 수정하지 않았다.

## 정적 검사 결과
- Java compileJava·compileTestJava: BUILD SUCCESSFUL (테스트 미실행).
- 프런트 TypeScript noEmit·변경 소스 ESLint: 통과.
- 보완 테스트 4개 파일 node --check: 통과.
- git diff --check: 통과.
- 임베디드 Tomcat 테스트 소스에 deprecated API 사용 컴파일 참고가 있으나 컴파일은 통과했다. 실제 HTTP·통합 테스트는 실행하지 않았다.
