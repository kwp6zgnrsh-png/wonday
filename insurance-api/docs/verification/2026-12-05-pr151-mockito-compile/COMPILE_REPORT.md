# PR #151 insurance-api Mockito 오류 수정 컴파일·정적 확인 보고서 (2026-12-05)

## 결론

- `compileJava`와 `compileTestJava`가 **성공**했다. 종료 코드는 0이고 컴파일 경고는 없다.
- **실제 테스트와 DB 검증은 실행하지 않았다.**
  - 대상 테스트는 MySQL이 필요한 `@SpringBootTest`다.
  - 따라서 `UnfinishedStubbingException`이 해소됐는지는 실행해 보기 전에는 단정할 수 없다.
- 정적 확인 결과
  - 요청서의 8개 항목은 모두 의도대로 반영됐다.
    - 테스트 도중 프록시를 거쳐 다시 stubbing하던 경로가 제거됐다.
    - 실제 스케줄러 호출을 관찰하는 구조로 바뀌었다.
    - 콜백 정리가 들어갔다.
    - 기존 검증 6개가 유지된다.
  - 확정 결함은 없다.
  - 다만 **같은 경쟁 조건이 `@BeforeEach`에 남아 있을 가능성**(관찰 M-1)과 같은 패턴을 쓰는 다른 테스트 클래스(M-2)가 있다. 실행 재검증이 필요하다.

## 작업 대상

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-public-list-focus\wonday` |
| 브랜치 | `codex/farm-public-list-focus` (요청과 일치, 원격 추적 브랜치와 같은 위치) |
| HEAD | `d66fddbda89168a2c63c25b4204845c0c10e15ce` (원격 브랜치 병합 커밋) |
| 병합 진행 상태 | 없음 (`MERGE_HEAD` 없음) |
| 스테이징 | 0 |
| 미커밋 변경 | `insurance-api/src/test/java/com/wonday/insurance/weather/WeatherObservationStorageTests.java` 1개(+16/−3)뿐 |

원본 diff는 `before/target.diff`에 보관했다.

## 실행 전 Gradle 설정 확인

- `insurance-api/build.gradle`의 구성은 다음과 같다.
  - `java`, Spring Boot, dependency-management 플러그인만 쓴다. Flyway Gradle 플러그인은 없다.
  - `test` 태스크 설정과 별도 `migrateMemberIdentity`(JavaExec) 등록만 있다.
    - `migrateMemberIdentity`는 `classes`에 의존하지만, `compileJava`·`compileTestJava`가 이 태스크를 의존하지는 않는다.
- `compileJava`·`compileTestJava`에서 테스트 실행, DB 초기화, 마이그레이션으로 이어지는 의존 관계는 없다.
- `~/.gradle/init.d`는 없다. 초기화 스크립트가 끼어들 여지도 없다.

## 실행

```
cd insurance-api
JAVA_HOME=C:/Users/HCB/Desktop/woori-workspace/00.sw/jdk-21.0.12.1+1 \
./gradlew.bat --offline --no-daemon --console=plain compileJava compileTestJava
```

| 항목 | 값 |
|---|---|
| 실행된 태스크 | `compileJava`, `processResources`, `classes`, `compileTestJava` (3 actionable, 3 executed) |
| 결과 | `BUILD SUCCESSFUL in 3m 24s` |
| 종료 코드 | 0 |
| 경고·오류 | 없음 (`logs/compile.log`에 warning·error 없음) |

- 요청 명령에 두 옵션을 더했다.
  - `--offline`: 외부 저장소 접근을 막는다.
  - `--console=plain`: 로그를 읽기 쉽게 한다.
- 실행한 태스크는 요청과 같다. 테스트·bootJar·서버 기동은 하지 않았다.
- `build.gradle`의 툴체인(Java 21)에 맞춰 JDK 21을 지정했다.

## 정적 확인

### 1. `AopTestUtils` 반환 타입과 mock 대상 타입

- `PlatformClaimEvents`의 `pendingIds()`(76~77행) 등에 `@Transactional`이 붙어 있다.
  - 그래서 `@MockitoBean`으로 만든 mock이 트랜잭션 프록시로 감싸져 주입된다.
- `AopTestUtils.getUltimateTargetObject(claimEvents)`는 제네릭 `<T> T`를 반환한다.
  - `PlatformClaimEvents claimEventsMock`에 대입하므로 타입이 맞는다.
  - 프록시를 모두 벗긴 Mockito mock을 얻는다.
- 컴파일 성공으로 타입 오류가 없음을 확인했다.
- 실제로 반환 객체가 mock인지는 실행해야 확인된다(`mockingDetails(...).isMock()` 단언은 없다).

### 2. 프록시 경유 stubbing과 테스트 도중 재설정 제거

- 다음 두 곳의 stubbing이 모두 없어졌다.
  - `@BeforeEach`의 `when(claimEvents.pendingIds())`: 프록시를 거쳐 실제 호출하던 방식
  - 테스트 본문(이전 198행)의 `doAnswer(...).when(claimEvents).pendingIds()`
- 파일 안에서 `pendingIds` stubbing은 `@BeforeEach`의 `doAnswer(...).when(claimEventsMock).pendingIds()` 한 곳(66행)뿐이다.

### 3. 관찰 콜백의 스레드 간 전달

- `AtomicReference<Runnable>`이라 스케줄러 스레드에서 안전하게 읽을 수 있다.
- 콜백이 쓰는 `waiting`(`AtomicBoolean`)과 `claimCallback`(`CountDownLatch`)도 스레드 안전하다.

### 4. 종료·예외 시 정리

- 콜백은 바깥 `finally` 안쪽의 `finally`에서 `set(null)`된다.
  - 그래서 `scheduled.get().get(10s)`이 예외를 던져도 해제된다.
- `@BeforeEach`도 매번 `set(null)`부터 한다.
- `@MockitoBean`의 기본 reset(테스트 후)으로 `Answer`는 제거되고, 다음 `prepare()`에서 다시 설정된다.
- 콜백 필드는 인스턴스 필드다. JUnit 기본(메서드마다 새 인스턴스)에서는 다른 테스트와 공유되지 않는다.

### 5. 실제 스케줄러 호출 관찰

- 콜백은 `pendingIds()`의 `Answer` 안에서만 실행된다. 테스트가 직접 `run()`하지 않는다.
- `pendingIds()`를 호출하는 곳은 `ClaimIntakeScheduler.run()`(21행)이다.
  - 이 클래스는 `insurance.claim-intake.enabled=true`, `delay-ms=100`으로 기본 `taskScheduler`에서 실행된다.
- `claimCallback`은 정규화 작업이 원본 잠금을 기다리는 동안(`waiting=true`) 실제 접수 스케줄러가 `pendingIds()`를 호출할 때만 내려간다.
- 따라서 검증을 우회하지 않는다.

### 6. 기존 검증 유지

| 기존 검증 | 유지 여부 |
|---|---|
| 정규화 스케줄러와 기본 스케줄러가 별개 | `assertThat(context.getBean("taskScheduler")).isNotSameAs(scheduler)` 유지 |
| 원본 잠금 대기 중 접수 스케줄러 실행 | `claimCallback.await(5s)` 유지 (관찰 방식만 변경) |
| 잠금 대기의 제한 시간 내 종료 | `entered.await(5s)`, `scheduled.get().get(8s)` 유지 |
| `WEATHER_OBSERVATION_LOCK_TIMEOUT`과 실패 횟수 1 | 두 `assertThat` 유지 |
| 실패 당시 관측 데이터 미저장 | `assertThat(count()).isZero()` 유지 |
| 잠금 해제 후 재시도 성공 | `clock` 변경 뒤 `run()`, `count()==1` 유지 |

diff에서 삭제된 줄은 세 가지뿐이다.

- 기존 `pendingIds` stubbing 2줄
- `finally` 한 줄(두 줄짜리 중첩 `finally`로 확장)

단언문은 삭제되지 않았다.

### 7. Mockito 설정 오류가 다른 지점으로 옮겨갈 가능성

관찰 M-1, M-2, M-3을 참고한다. 경쟁 가능성이 완전히 없어졌다고 보기는 어렵다.

### 8. 병합 후 누락·중복·충돌 표시

- 충돌 표시(`<<<<<<<`, `=======`, `>>>>>>>`)는 없다.
- `pendingIds` stubbing은 1곳, `AopTestUtils` import는 1개다.
- 병합 커밋 이후 미커밋 변경은 이 파일 하나뿐이다.
- `git diff --check`는 종료 코드 0이다.

## 결함·관찰 사항

- **결함:** 확정된 것은 없다.
- **M-1. `@BeforeEach`의 stubbing도 같은 경쟁 조건에 놓일 수 있다. (실행 확인 필요)**
  - 이 클래스는 `claim-intake.delay-ms=100`으로 접수 스케줄러를 켠다.
  - Spring 테스트 컨텍스트는 테스트 사이에 캐시된다. 그래서 두 번째 테스트부터는 `prepare()`가 실행되는 동안에도 스케줄러 스레드가 0.1초마다 `pendingIds()`를 호출한다.
  - `doAnswer(...).when(mock).pendingIds()`는 `when(mock)`에서 mock 단위의 stubbing 대기 상태를 만들고, 다음 호출에서 그 상태를 소비한다.
  - 그 사이에 다른 스레드의 호출이 끼어들면 stubbing 대기 상태를 가로챌 수 있다. Mockito는 다른 스레드가 쓰는 중인 mock의 stubbing을 스레드 안전하게 보장하지 않는다.
  - 결과는 원래 오류와 같은 `UnfinishedStubbingException`이다.
  - 이번 수정은 테스트 도중 재설정을 없애 경쟁 지점을 하나 줄였다. 하지만 `prepare()`의 경쟁 창(매우 짧음)은 남아 있다.
  - 수정 방향 후보(직접 수정하지 않음)는 다음과 같다.
    - 스케줄러가 시작되기 전에 기본 `Answer`를 넣는다. 예: `@MockitoBean(answers=...)` 또는 테스트 설정 빈에서 mock 생성 시 기본 `Answer` 지정
    - 테스트마다 stubbing을 다시 하지 않도록 reset 정책을 조정한다. 예: `MockReset.NONE`과 고정 `Answer`
- **M-2. 같은 패턴이 다른 테스트 클래스에 남아 있다.**
  - `WeatherDailyCollectionDatabaseTests.java` 48행은 `when(claimEvents.pendingIds()).thenReturn(List.of())`이다.
    - 프록시를 거쳐 실제 호출하는 방식이다.
    - 같은 클래스에서 `claim-intake.enabled=true`, `delay-ms=100`이다(24행).
  - 이번 수정 범위 밖이지만, 같은 오류가 이 클래스에서 재발할 수 있다.
- **M-3. 실패 뒤 재시도 구간의 `when(clock.instant())`(테스트 230행 부근)도 원리상 같은 경쟁 대상이다.**
  - 다만 접수 스케줄러는 `pendingIds()`가 빈 목록이면 `clock`을 호출하지 않는다. 정규화 스케줄러는 지연이 1시간이다.
  - 그래서 현재 구성에서는 위험이 낮아 보인다.
- **M-4. 부수 파일이 생겼다.**
  - 컴파일로 `insurance-api/.gradle/`과 `insurance-api/build/`가 새로 생겼다. 둘 다 `.gitignore` 대상이다.
  - 이 기록의 `logs/compile.log`도 `.gitignore`(`*.log`) 대상이라 `git status`에 표시되지 않는다. 커밋할 때 강제로 추가해야 한다.

## 실행 재검증이 필요한 부분

- `WeatherObservationStorageTests` 전체 실행. MySQL이 필요하며, CI 또는 테스트 DB 환경에서 돌려야 한다.
  - `sourceLockWaitIsBoundedAndDoesNotDelayTheActualClaimIntakeSchedule`이 `UnfinishedStubbingException` 없이 통과하는지
  - 반복 실행(예: 여러 번 또는 클래스 전체 반복)에서 M-1의 간헐 실패가 없는지
- `AopTestUtils`가 반환한 객체가 실제 Mockito mock인지
- M-2 클래스(`WeatherDailyCollectionDatabaseTests`)의 안정성

## 미실행 범위

- 단위 테스트, 통합 테스트, 전체 test, bootJar, 서버 기동
- 실제 DB 접속·생성·마이그레이션
- 다른 worktree 접근(지역 보완 창 worktree 포함 없음)

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256·스테이징 수 (`git.txt`) | 같음 |
| `git status --porcelain` (이 기록 폴더 제외) | 같음 (`M WeatherObservationStorageTests.java` 1줄) |
| 추적 파일과 추적 안 된 비무시 파일 4,280개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일) |
| 대상 테스트 파일·`build.gradle` sha256 (`target-hashes.txt`) | 같음 |
| `git diff --check` | 종료 코드 0 |

- 검증 기록 외에 바뀐 추적 대상 파일은 없다.
- 무시 대상인 `insurance-api/.gradle/`, `insurance-api/build/`가 컴파일로 생겼다.
- 제품 코드·테스트는 수정하지 않았다.
- 브랜치 전환·병합·reset·clean·stash·스테이징·커밋·푸시는 하지 않았다.

## 생성한 파일 (이 폴더 안)

- `COMPILE_REPORT.md`: 이 보고서
- `before/`
  - `git.txt`, `status.txt`, `hashes.txt`, `shared-cache.txt`
  - `target-hashes.txt`
  - `target.diff`: 대상 파일의 원본 diff
    - 11행은 빈 문맥 줄 표시(공백 1칸)다. 공백을 지우면 patch 형식이 깨지므로 정리 대상에서 제외했다.
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`(빈 파일), `shared-cache.txt`, `target-hashes.txt`
- `logs/`
  - `compile.cmd`
  - `compile.log`: `.gitignore` 대상
