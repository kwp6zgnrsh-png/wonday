# farm-api 통합 테스트의 공통 격리 환경

## 작업 범위

- 작업 폴더: C:\Users\HCB\Desktop\wonday
- 브랜치: codex/farm-integration-isolation
- 기준 main: e408d011ab254cf0c15f8fc84a2c2a76c67d8d4e
- 업무 API·프런트·스키마·커버리지 기준을 유지한다. 운영 로그의 UNIQUE 중복 값 마스킹은 application.yaml의 콘솔/파일 패턴에 반영한다.
- 누적 격리 검증과 CI 분할 검증을 완료했다. 이번 커밋 준비에서는 문법 정적 검사만 추가했다.

## Spring 통합 테스트

기존 인증 2클래스, 공고 등록·롤백·주소 비교 3클래스, 내부 계좌 보안 2클래스를 FarmIntegrationTestSupport로 연결했다.
신규 Spring 통합 테스트는 같은 기반을 상속하고 integration 태그와 필요한 SpringBootTest 선언을 붙인다.

- spring.config.location은 test/resources/farm-integration-test.yaml만 읽도록 고정한다. 운영 application.yaml과 .env import를 사용하지 않는다.
- additional-location과 import는 비운다. 환경변수의 MYSQL_HOST·MYSQL_PASSWORD·운영 암호화 키 등을 치환하지 않는다.
- ServiceConnection이 없으면 localhost:1의 미사용 DB로 실패하며, 임의의 개발 DB로 연결하지 않는다.
- ContainerDataSourceGuard는 애플리케이션·JPA용 Hikari 빈의 JDBC URL을 열기 전에 검사한다. Spring Boot Flyway가 별도로 만드는 SimpleDriverDataSource는 ContainerFlywayMigrationStrategy가 실제 migrate() 직전에 검사한다. 두 경로 모두 실행 중 컨테이너의 정확한 호스트·임의 포트·farm_db가 아니면 거절한다.
- 데이터 정리 직전에는 실제 연결 메타데이터와 catalog도 다시 검사한다.
- 신원 AES/HMAC·급여 계좌 키는 공개된 서로 다른 32바이트 테스트 키다. 실제 키가 아니며 운영에 사용하면 안 된다.
- 신원 조회 모드는 기존 LEGACY를 유지한다. ENCRYPTED 시나리오는 하위 테스트에서 명시적으로 설정한다.
- 내부 보험 API 토큰은 기본 미설정이다. 기존 토큰 보안 테스트는 하위 TestPropertySource로 설정/미설정 시나리오를 유지한다.

## 외부 보험 상태 조회

실제 InsuranceStatusClient는 교체하지 않는다. DynamicPropertySource가 목적지를 LocalInsuranceStub의 127.0.0.1 임시 포트로 고정한다.
실제 보험 서버·운영 서비스 토큰은 사용하지 않는다.

- 기본 응답은 503이다. 테스트가 성공 응답을 자동으로 받는 일은 없다.
- 필요하면 LocalInsuranceStub.shared().reply(200, JSON본문)으로 시나리오를 설정한다.
- 허용 경로·GET·테스트 토큰을 검사한다. 다른 경로는 404, 다른 토큰은 401이다.
- 각 테스트 전후 응답·요청 경로 기록을 초기화한다. 토큰·쿠키·개인정보를 기록하지 않는다.
- 서버는 integration 실행 시 처음 필요할 때 시작하고 JVM 종료 시 정리한다. 파일을 읽거나 컴파일하는 것만으로 시작하지 않는다.

## 데이터 정리

MySQL 8.4 컨테이너는 JVM 내 공유하되 재사용·고정 호스트 포트·호스트 볼륨은 사용하지 않는다.
문자셋 utf8mb4, 정렬 규칙 utf8mb4_0900_ai_ci, 서버 시간대 +00:00을 지정한다.

Spring 리스너 순서는 3100으로, DirtiesContext 리스너(3000)보다 뒤이며 테스트 트랜잭션 리스너(4000)보다 앞이다. after 단계는 역순이므로 롤백 뒤·컨텍스트 폐기 전에 정리한다.
JUnit BeforeEach·AfterEach와 HTTP 요청이 완료된 뒤까지 비동기 작업을 남기지 않는다.
HTTP는 테스트의 롤백 트랜잭션과 다르므로 메서드 전후 공통 DELETE를 함께 적용한다.

- 연결·catalog·autoCommit 검사 후 farm_db의 업무 테이블을 정리한다. Flyway 이력·테이블 구조는 보존한다.
- 외래키 검사는 같은 연결에서 잠시 해제하고 finally에서 복원한다. 복원 실패 시 연결을 풀에서 폐기하며 원래 삭제 실패도 보존한다. SQLException뿐 아니라 RuntimeException·Error도 원래 예외로 유지하고 복원·폐기 실패는 suppressed로 남긴다. 실패를 무시하지 않는다.
- TRUNCATE·AUTO_INCREMENT 초기화·Flyway clean은 사용하지 않는다.
- 모든 통합 DB 클래스는 같은 ResourceLock을 사용한다. Gradle integrationTest도 단일 fork·JUnit 병렬 비활성으로 실행한다.
- 새로운 참조용 초기 데이터가 마이그레이션에 추가되면 삭제 대상 정책을 먼저 보완해야 한다.

FlywayMigrationTests와 PostingApplicantGroupPagingIntegrationTest는 별도 스키마를 사용한다.
MySqlTestDatabase.createSchema로 만든 UUID 스키마만 연결·삭제 대상으로 등록한다.
Flyway 테스트는 AfterEach, 페이지 SQL 테스트는 finally에서 소유한 스키마를 삭제한다. 메인 farm_db는 dropSchema로 삭제할 수 없다.

## 회귀 검증 인계

단위 테스트 IntegrationIsolationSupportTest는 실제 DB·Docker·Spring·HTTP 없이 URL 차단·정리 실패 시 FK 복원·이력 보존·키 설정을 확인한다.
통합 테스트 LocalInsuranceStubIntegrationTest는 loopback 모의 응답·토큰·경로를 확인한다.
FarmIntegrationEnvironmentTests는 설정·실제 컨테이너 연결·키와 이전 테스트의 커밋 데이터·모의 응답 초기화를 확인한다.
기존 테스트의 업무 단언은 유지했다.

현재 단위 4,264건·통합 707건, 감사 10건 및 단위 90%·통합 80% 게이트가 로컬에서 통과했다. 실행 범위·검증 한계는 [최종 검증 요약](verification/2026-12-07-farm-integration-release/README.md)을 참고한다.
다른 worktree·운영/기존 개발 DB를 검증 대상으로 사용하지 않는다.
fullTest의 단위 90%·통합 80% 기준은 그대로이며, 기능별 통합 시나리오 누락은 이번 환경 보완과 별도 작업이다.

## 설계 참고

- https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/test/context/transaction/TransactionalTestExecutionListener.html
- https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/test/context/DynamicPropertySource.html
