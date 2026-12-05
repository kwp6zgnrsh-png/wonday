# PR #151 Mockito 수정 M-1 보완 컴파일·정적 확인 보고서 (2026-12-05)

## 결론

- **컴파일 성공**: 현재 수정본으로 `compileJava`·`compileTestJava`를 실행했다. 종료 코드는 0이고 경고는 없다.
  - `compileTestJava`는 실제로 다시 컴파일됐다.
  - `WeatherObservationStorageTests$ClaimIntakeAnswer.class`가 새로 생성됐다.
  - `compileJava`는 운영 코드가 바뀌지 않아 UP-TO-DATE였다.
- 상위 폴더의 `COMPILE_REPORT.md`는 M-1 보완 전 코드의 결과다. 이번 결과와 합치지 않는다.
- **정적 확인**: 9개 항목과 기존 검증 6개 모두 의도대로다. 결함은 없다.
  - Spring Test 7.0.10 소스로 다음 두 가지를 확인했다.
    - `@TestBean` 계약
    - 기본 Answer가 테스트별 reset 대상에서 빠지는 점
  - 이 확인을 근거로, 스케줄러가 실행되는 중에 `pendingIds()`를 stubbing하던 경로는 이 파일에서 없어졌다고 판단한다.
- **실제 테스트와 DB 검증은 실행하지 않았다.**
  - 이 테스트는 MySQL이 필요한 `@SpringBootTest`다.
  - 따라서 `UnfinishedStubbingException`이 실제로 사라졌는지는 런타임 재검증이 필요하다.

## 작업 대상

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-public-list-focus\wonday` |
| 브랜치 | `codex/farm-public-list-focus` (요청과 일치, 원격과 같은 위치) |
| HEAD | `d66fddbda89168a2c63c25b4204845c0c10e15ce` |
| 병합 진행 상태 | 없음 |
| 스테이징 | 0 |
| 미커밋 변경 | `WeatherObservationStorageTests.java` (수정) |
| 추적 안 된 파일 | `insurance-api/docs/verification/2026-12-05-pr151-mockito-compile/` (이전 기록과 `M1_CHANGE_NOTES.md`) |

원본 diff는 `before/target.diff`에 보관했다.

## 실행 전 Gradle 설정 확인

다음 파일의 sha256이 직전 컴파일 기록(`../after/target-hashes.txt`)과 같다.

- `build.gradle`: `0797630c…`
- `settings.gradle`
- `gradle-wrapper.properties`

직전 확인과 마찬가지로 `compileJava`·`compileTestJava`에서 테스트, DB 초기화, 마이그레이션으로 이어지는 의존 관계는 없다.

- `test` 태스크는 설정만 한다.
- `migrateMemberIdentity`는 별도로 등록만 된 JavaExec다.
- Flyway Gradle 플러그인은 없다.
- `~/.gradle/init.d`도 없다.

## 실행

```
cd insurance-api
JAVA_HOME=C:/Users/HCB/Desktop/woori-workspace/00.sw/jdk-21.0.12.1+1 \
./gradlew.bat --offline --no-daemon --console=plain compileJava compileTestJava
```

| 항목 | 값 |
|---|---|
| JDK | Temurin 21.0.12.1+1 (`logs/jdk.txt`) |
| 태스크 | `compileJava` UP-TO-DATE, `processResources` UP-TO-DATE, `classes` UP-TO-DATE, `compileTestJava` 실행 |
| 결과 | `BUILD SUCCESSFUL in 12s` (1 executed, 2 up-to-date) |
| 종료 코드 | 0 |
| 경고·오류 | 없음 |

- 오프라인 캐시만으로 해결됐다. 다운로드나 설치는 없었고, 저장소 설정도 바꾸지 않았다.
- 컴파일 로그는 `logs/compile.txt`다. `.gitignore`의 `*.log`에 걸리지 않도록 `.txt`로 저장했다.

## 정적 확인

### 1. `@TestBean` 사용과 팩터리 반환 타입

- spring-test 7.0.10 jar의 `TestBean` 속성은 `value`, `name`, `methodName`, `contextName`, `enforceOverride`다(javap로 확인). 사용한 두 속성이 모두 있다.
- `TestBeanOverrideProcessor`(7.0.10 소스) 확인 결과
  - 65행: `enforceOverride=true`이면 `REPLACE` 전략이다. 즉 기존 빈이 반드시 있어야 하고 정확히 교체된다.
  - 151~153행: 팩터리는 `static`이어야 하고, 반환 타입이 필드 타입에 대입 가능해야 한다.
    - `claimEventsFixture()`는 인자 없는 `static` 메서드다.
    - 반환 타입이 필드와 같은 `PlatformClaimEvents`이므로 조건을 만족한다.
  - 접근 제한자(package-private)는 제약이 없다.
- 컴파일도 통과했다.

### 2. 기존 빈 정확한 교체, 스케줄러와 같은 대상

- `PlatformClaimEvents`는 `@Service`로 등록된 기존 빈이다. `REPLACE`가 이 빈을 교체한다.
- 교체 인스턴스는 `BeanOverrideBeanFactoryPostProcessor`(240행)에서 `registerSingleton`으로 등록된다.
  - 따라서 `ClaimIntakeScheduler`의 생성자 주입과 테스트 필드가 같은 싱글턴을 받는다.
- `registerSingleton`으로 등록된 객체는 트랜잭션 프록시로 감싸지지 않는다. 그래서 `AopTestUtils.getUltimateTargetObject`는 객체를 그대로 반환할 것이다.
  - 프록시로 감싸지는 경우에도 안전한 방어 코드다.

### 3. 고정 Answer가 스케줄러보다 먼저 설정되는가

- 팩터리가 `mock(PlatformClaimEvents.class, new ClaimIntakeAnswer())`로 만들 때 기본 Answer가 정해진다.
- 이 작업은 BeanFactoryPostProcessor 단계에서 일어나고, `@Scheduled` 작업이 시작되는 컨텍스트 refresh 완료보다 앞선다.
- 따라서 스케줄러가 처음 호출할 때부터 고정 응답이 적용된다.

### 4. 자동 mock reset으로 기본 Answer가 사라질 가능성

- `MockReset.get`(7.0.10 소스 107~117행)은 `ResetInvocationListener`가 붙은 mock에만 reset 전략을 돌려준다. 그 외에는 `NONE`이다.
- `ResetInvocationListener`는 `@MockitoBean`·`@MockitoSpyBean`이 만든 mock에만 붙는다.
- 팩터리에서 `Mockito.mock`으로 직접 만든 mock은 `NONE`이므로 `MockitoResetTestExecutionListener`가 reset하지 않는다.
- reset되더라도 생성 시 지정한 기본 Answer는 Mockito reset 뒤에도 유지된다. 지워지는 것은 stubbing과 호출 기록뿐이다.

### 5. `pendingIds()` 런타임 stubbing 제거

- 파일 안에 `when(...pendingIds())`, `doAnswer(...).when(...).pendingIds()`가 없다.
- `pendingIds`는 Answer 안의 메서드 이름 비교(63행)에만 남아 있다.
- `claimEvents`를 대상으로 하는 `when`·`doAnswer`·`reset`도 없다.

### 6. 캐시된 컨텍스트와 새 테스트 인스턴스의 관찰 참조

- 관찰 참조 `observation`은 Answer의 `final` 인스턴스 필드다. 이 Answer는 컨텍스트 안의 mock에 하나만 존재한다.
- `@BeforeEach`가 매번 다음을 한다.
  1. `mockingDetails(...).getMockCreationSettings().getDefaultAnswer()`로 같은 Answer를 꺼낸다.
  2. 그 `observation` 참조를 테스트 인스턴스 필드에 저장한다.
- 그래서 새 테스트 인스턴스도 캐시된 컨텍스트의 같은 참조를 쓴다.
- `isMock()`과 `isInstanceOf(ClaimIntakeAnswer.class)`를 단언하므로, 구성이 바뀌면 빨리 실패한다.
- 테스트는 `AtomicReference.set`으로 콜백만 바꾸고, mock 자체는 건드리지 않는다.

### 7. 콜백이 실제 호출에서만 실행되는가

- 콜백은 Answer 안에서 `pendingIds()`(인자 0개) 호출이 있을 때만 실행된다.
- 테스트는 콜백을 직접 `run()`하지 않는다.
- `pendingIds()`를 호출하는 운영 경로는 `ClaimIntakeScheduler.run()`(21행)뿐이다.
- 따라서 `claimCallback`은 원본 잠금 대기(`waiting=true`) 중 실제 접수 스케줄러가 호출할 때만 감소한다.

### 8. 정상 종료·예외 시 정리

- 테스트 본문의 중첩 `finally`(249행)가 콜백을 해제한다. `scheduled.get().get(10s)`이 예외를 던져도 해제된다.
- 추가된 `@AfterEach`(87~89행)가 모든 테스트 뒤에 다시 해제한다.
- 다음 `@BeforeEach`도 `set(null)`부터 한다.
- 따라서 다음 테스트로 콜백이 넘어가지 않는다.

### 9. `pendingIds` 외 메서드의 기본 응답

- 그 밖의 메서드는 `RETURNS_DEFAULTS`를 쓴다. `@MockitoBean`의 기본 Answer와 같다.
  - `pendingIdsForDate`, `remainingForDate`, `hasSnapshotWorkDate`, `withinCutoff`, `defer` 등
  - 값: 빈 컬렉션, `false`, `null` 등
- `pendingIds()`가 빈 목록을 돌려주는 것도 기존 `thenReturn(List.of())`와 같다.
- 이 파일의 다른 테스트는 `claimEvents`와의 상호작용을 검증(`verify`)하지 않는다.

## 기존 검증 목적 유지

| 기존 검증 | 현재 코드 | 판정 |
|---|---|---|
| 정규화 스케줄러와 기본 스케줄러가 별개 | `assertThat(context.getBean("taskScheduler")).isNotSameAs(scheduler)` | 유지 |
| 원본 잠금 대기 중 실제 접수 스케줄러 실행 | `claimCallback.await(5,SECONDS)` (콜백은 실제 `pendingIds()` 호출에서만 실행) | 유지 |
| 잠금 대기가 제한 시간 안에 종료 | `entered.await(5s)`, `scheduled.get().get(8s)`, finally `get(10s)` | 유지 |
| 실패 횟수 1, `WEATHER_OBSERVATION_LOCK_TIMEOUT` | 두 `assertThat` | 유지 |
| 실패 당시 관측 데이터 미저장 | `assertThat(count()).isZero()` | 유지 |
| 잠금 해제 후 재시도 성공 | `clock` 변경 뒤 `run()`, `count()==1` | 유지 |

- 대기 시간(5/5/8/10초)은 HEAD와 같다. 다른 테스트의 대기 시간(10/5/200ms/10초)도 같다.
- HEAD 대비 삭제된 줄은 다음 세 가지뿐이다.
  - `@MockitoBean` 필드 선언
  - `pendingIds` stubbing 2줄
  - 한 줄짜리 `finally`(중첩 `finally`로 확장)
- 단언 삭제·완화나 시간 연장은 없다.
- 충돌 표시는 없고, `git diff --check`는 종료 코드 0이다.

## 결함·관찰 사항

- **결함:** 없음(컴파일·정적 기준).
- **N-1. 이 mock은 이제 reset되지 않으므로 컨텍스트가 살아 있는 동안 호출 기록이 계속 쌓인다.**
  - 스케줄러가 0.1초마다 `pendingIds()`를 호출하므로, 기록이 초당 약 10건씩 늘어난다.
  - 테스트 실행 시간 범위에서는 메모리 영향이 작을 것으로 보인다.
  - 이 mock의 호출을 `verify`하는 곳이 없으므로 다음과 같은 개선 여지가 있다(수정하지 않음).
    - 기록을 남기지 않는 `withSettings().stubOnly().defaultAnswer(...)`
- **N-2. 이전 보고서의 M-2는 그대로 남아 있다.**
  - `WeatherDailyCollectionDatabaseTests.java` 48행은 여전히 `@MockitoBean`과 `when(claimEvents.pendingIds())`를 쓰고, 스케줄러는 0.1초로 켜져 있다.
  - 이번 변경 범위 밖이며, 같은 간헐 오류가 날 수 있다.
- **N-3. 이전 보고서의 M-3도 그대로다.**
  - `clock`과 `originals`(`@MockitoBean`·`@MockitoSpyBean`)는 여전히 테스트 중에 stubbing한다.
  - 다만 해당 시점에 이 객체들을 호출하는 스케줄러는 사실상 없다.
    - 정규화 스케줄러는 지연이 1시간이다.
    - 수동 날씨 작업은 `weather_manual_run`이 비어 있으면 아무것도 호출하지 않는다.
  - 그래서 위험이 낮아 보인다.

## 런타임 재검증이 필요한 부분 (미실행)

- `WeatherObservationStorageTests` 전체 실행. MySQL이 필요하며 CI 또는 테스트 DB 환경에서 돌려야 한다. 확인할 내용은 다음과 같다.
  - `@TestBean` 교체로 컨텍스트가 정상 기동하는지
    - `REPLACE` 대상 빈이 정확히 하나인지
    - 팩터리를 찾는지
  - `prepare()`의 `isMock()`·`ClaimIntakeAnswer` 단언이 통과하는지
  - `sourceLockWaitIsBoundedAndDoesNotDelayTheActualClaimIntakeSchedule`이 `UnfinishedStubbingException` 없이 통과하는지
  - 반복 실행에서도 간헐 실패가 없는지
- M-2 클래스의 안정성(별도 과제)

## 미실행 범위

- 단위 테스트, 통합 테스트, 전체 test, bootJar, 서버 기동
- 실제 DB 접속·생성·마이그레이션
- 다른 worktree 접근(지역 보완 창 worktree 포함 없음)

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256·스테이징 수 | 같음 (스테이징 0) |
| `git status --porcelain -uall` (이 폴더 제외) | 같음 |
| 추적 파일과 추적 안 된 비무시 파일 4,294개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일). 이전 검증 기록 포함 |
| 대상 파일 sha256 (테스트, `build.gradle`, `M1_CHANGE_NOTES.md`, `COMPILE_REPORT.md`) | 같음 |
| `git diff --check` | 종료 코드 0 |

- 검증 기록 외에 바뀐 파일은 없다.
- 무시 대상인 `insurance-api/build/`의 테스트 클래스만 다시 생성됐다.
- 제품 코드, 테스트, 기존 검증 기록(`COMPILE_REPORT.md`, `M1_CHANGE_NOTES.md`, 이전 `before/`·`after/`·`logs/`)은 수정하지 않았다.
- 브랜치 전환·병합·reset·clean·stash·스테이징·커밋·푸시는 하지 않았다.

## 생성한 파일 (`m1-recheck/` 안)

- `M1_RECHECK_REPORT.md`: 이 보고서
- `before/`
  - `git.txt`, `status.txt`, `hashes.txt`, `shared-cache.txt`, `target-hashes.txt`
  - `target.diff`: 원본 diff. 빈 문맥 줄의 공백 1칸은 patch 형식 보존을 위해 그대로 두었다.
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`(빈 파일), `shared-cache.txt`, `target-hashes.txt`
- `logs/`: `compile.cmd`, `compile.txt`, `jdk.txt`
