# P3 주소 정렬 규칙·월간 집계 CI 보완 (2026-12-05)

## P3 수정

기존 주소 비교는 MySQL 기본 utf8mb4_0900_ai_ci 정렬 규칙을 그대로 사용했다.
TRIM만으로는 시도 이름 뒤의 NBSP와 전각 공백이 LIKE의 일반 공백과 다르게 취급된다고 보장할 수 없었다.
LegacySearchRegion의 TRIM 결과에 HibernateCriteriaBuilder.collate(..., "utf8mb4_0900_bin")를 적용한다.
동등 비교와 LIKE가 모두 이 표현식을 사용한다. 코드 우선·두 코드 null·명확한 주소·지역 OR·다른 조건 AND는 유지한다.

## CI 수정

WorkerHomeCalendarTest.candidateSpecification의 '주소 필드를 읽지 않음' 가정은 주소 보조 지역 검색 이후 맞지 않는다.
주소는 지역 조건에서 읽고 바이너리 정렬 규칙으로 비교하는지 검사한다.
기존 지역·품목·작업군·월 전체 날짜 검증은 유지하며 제목·설명·검색어 lower/locate와 종료 시각 조건이 추가되지 않는지 검사한다.
plannedStartAt은 기존 시작 하한 조건에 한 번만 사용한다.

## 회귀 보완

- LegacySearchRegionTest 대역은 Hibernate Criteria 반환 타입을 사용한다. collate 호출과 utf8mb4_0900_bin을 확인하고 주소 비교에서 이를 생략하면 실패한다.
- JobPostingSearchRulesTest와 월간 집계 테스트의 builder 대역도 Hibernate 타입에 맞춘다.
- LegacySearchRegionCollationIntegrationTest는 별도 integration 태그다. MySQL 8.4의 기본 ai_ci 컬럼에서 실제 Criteria를 실행해 일반 공백 주소 4개는 포함되고 NBSP·전각 공백 주소는 제외되는지 검사한다. 날짜 조건 유무 두 경로를 확인한다.
- 통합 테스트는 작성만 했으며 실행하지 않았다. 일반 unitTest에서는 integration 태그로 제외된다.

## 검증 상태

이번 보완 뒤 컴파일·단위 테스트·user-web 검사·통합 테스트·DB·서버는 실행하지 않았다.
이전 95/95와 6,504/6,504 결과는 보완 전 기록이며 이번 수정 후 통과 결과가 아니다.
검증 담당자는 Java 컴파일과 기존 4클래스 및 WorkerHomeCalendarTest를 포함한 farm-api 전체 단위 테스트를 확인한다.
푸시 전 user-web 전체 테스트·lint·build도 재검증한다. 통합 검증은 별도 승인 전 실행하지 않는다.
기존 검증 로그·보고서는 보존하며 커밋·푸시는 하지 않았다.

## 참고

- [Hibernate Criteria collate](https://docs.hibernate.org/orm/7.0/javadocs/org/hibernate/query/criteria/HibernateCriteriaBuilder.html)
- [MySQL 바이너리 정렬 규칙](https://dev.mysql.com/doc/refman/8.4/en/charset-binary-collations.html)
