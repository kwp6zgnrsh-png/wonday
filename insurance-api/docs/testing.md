# insurance-api 테스트 실행과 작성 규칙

## 실행

| 명령 | 내용 |
|---|---|
| `./gradlew test` | 전체 테스트. CI가 실행한다. Docker 필요 |
| `./gradlew unitTest` | Docker·MySQL 없이 도는 빠른 테스트만 |
| `./gradlew integrationTest` | `@Tag("integration")` 테스트만 (Spring 컨텍스트, Testcontainers) |

옵션

- `-PtestForks=N`: 테스트 JVM 수. 기본은 CPU 절반(최대 3). JVM마다 MySQL 컨테이너가 하나씩 뜨므로 메모리가 부족하면 `1`로 줄인다.
- `-PmysqlTmpfs=false`: 테스트 MySQL 데이터를 메모리(tmpfs)에 두지 않는다. Docker 환경에서 MySQL이 뜨지 않을 때만 쓴다.
- 로컬에서 MySQL 컨테이너를 실행 사이에 재사용하려면 `~/.testcontainers.properties`에 `testcontainers.reuse.enable=true`를 추가한다. 컨테이너 시작 시간이 빠진다. 비정상 종료한 실행의 DB가 남을 수 있으니 가끔 `docker rm -f`로 정리한다.

## 왜 이렇게 되어 있나

통합 테스트 시간의 대부분은 테스트 본문이 아니라 **Spring 컨텍스트 기동**이다. 컨텍스트 하나를 띄울 때마다 새 DB를 만들고 Flyway 마이그레이션 전체를 다시 돌린다.
Spring은 설정이 완전히 같은 테스트 클래스끼리만 컨텍스트를 재사용한다. `properties`, `@MockitoBean`/`@MockitoSpyBean` 필드, `@Import`, `@DirtiesContext` 중 하나만 달라도 새 컨텍스트가 뜬다.

그래서 아래 규칙을 지킨다.

## 통합 테스트 작성 규칙

1. **공통 부모 클래스를 상속한다.** 클래스에 `@SpringBootTest`를 직접 붙이지 않는다.

   | 부모 | 용도 |
   |---|---|
   | `support.IntegrationTestSupport` | 기본. `@SpringBootTest` + MockMvc + `clock` spy |
   | `support.WonbankMockIntegrationTestSupport` | 원뱅킹 HTTP(`http`) mock, 연동 비활성 |
   | `support.WonbankEnabledIntegrationTestSupport` | 원뱅킹 연동 활성 + HTTP mock |
   | `platform.FarmIntegrationTestSupport` | 농업 클라이언트(`farm`, `salary`) mock, `farmProperties` spy |
   | `weather.WeatherIntegrationTestSupport` | 기상청 클라이언트(`provider`) mock, 기상 저장소 spy |
   | `assessment.AssessmentIntegrationTestSupport` | 기상 계산 빈(`AssessmentTestConfiguration`) + 일강수량 클라이언트 mock |
   | `claim.AdminPublicIntegrationTestSupport` | 공개 관리자 모드 활성 |

2. **시계는 `clock` spy를 쓴다.** `@MockitoBean Clock`이나 테스트 전용 `Clock` 빈을 만들지 않는다.
   - `when(clock.instant()).thenReturn(...)` 또는 `TestClocks.fix(clock, instant, zone)`
   - 테스트가 끝나면 자동으로 실제 시계로 돌아가므로 `@BeforeEach`에서 매번 고정한다.
3. **mock이 더 필요하면 클래스에 추가하기 전에 부모에 추가할 수 있는지 먼저 본다.** 같은 그룹의 다른 테스트가 실제 빈 동작에 의존하지 않으면 부모에 둔다. 실제 동작을 유지해야 하면 `@MockitoSpyBean`을 쓴다.
4. **공통 설정값은 `src/test/resources/application.properties`에 둔다.** 클래스의 `properties`에는 기본값과 다른 값만 적는다.
5. **`@DirtiesContext`는 쓰지 않는다.** DB는 테스트 클래스가 시작될 때 `DatabaseResetTestExecutionListener`가 컨텍스트 기동 직후 상태(마이그레이션 시드 포함, AUTO_INCREMENT 포함)로 되돌린다. 같은 클래스 안의 테스트끼리는 지금처럼 각자 `@BeforeEach`에서 정리하거나 `@Transactional`을 쓴다.
   - 예외: `@Primary` 실패 주입 빈처럼 다른 테스트와 공유하면 안 되는 고유 설정이 있는 클래스는 `@DirtiesContext(AFTER_CLASS)`로 끝난 뒤 정리한다. 어차피 공유되지 않으므로 메모리만 아낀다.
   - 테스트가 트리거·임시 테이블 같은 스키마 객체를 만들면 직접 지운다. 리셋은 데이터만 되돌린다.
6. **스키마 마이그레이션 자체를 검증하는 테스트는 Spring을 띄우지 않는다.** `TestDatabase.serverDataSource()`로 공유 MySQL에 접속해 임시 스키마에서 Flyway를 돌린다.
