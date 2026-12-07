# 다른 AI에게 전달할 검증 프롬프트

원래 작업 폴더 C:\Users\HCB\Desktop\wonday, 브랜치 codex/farm-integration-isolation에서 farm-api CI 분리 변경을 검증해 주세요. 시작할 때 경로·브랜치·git status를 확인하세요. 다르면 변경하거나 checkout하지 말고 중단해 보고하세요. 기존 미커밋 구현·통합 테스트·누적 보고서를 보존하세요.

## 변경 범위

.github/workflows/ci-cd.yml, farm-api/build.gradle, farm-api/ci/ 아래 설정·도구·문서입니다. CI를 farm-unit, farm-integration 두 묶음, farm-coverage로 분리했습니다. 기존 fullTest는 유지합니다. ciIntegrationInventory는 JUnit discover()만 사용하고, 컴파일된 모든 테스트 클래스와 중첩 클래스를 한쪽에만 배정합니다. 두 통합 exec를 합쳐 LINE 80%, 단위는 LINE 90%를 검사하며 합산 보고서도 만듭니다.

## 허용과 금지

Docker·이 검증에서 생성한 테스트 전용 MySQL 8.4 컨테이너·loopback 모의 서버만 허용합니다. 운영/기존 개발 DB, .env 접속 정보, 외부 실서비스는 사용하지 마세요. 다른 worktree, Git staging·commit·push·merge, 운영 설정과 배포는 금지합니다. 현재 브랜치의 업무 코드·기존 테스트·격리 보호를 검증 편의를 위해 바꾸지 마세요. 기존 누적 증빙과 기존 성공 XML/exec를 덮어쓰지 마세요. 결함은 보고하고 실행을 멈추세요.

보고서는 farm-api/docs/verification/2026-12-06-integration-isolation/ci-split-recheck/에 새로 보존하세요. 같은 이름의 이전 자료가 있으면 새 하위 폴더를 쓰세요. 키·비밀번호·환경변수 전체나 원본 daemon 로그를 보고서에 복사하지 마세요.

## 검증 순서

1. 정적 확인: YAML 문법과 Action SHA, 작업 의존성, 항상 실행되는 farm-coverage의 상위 결과 검사, 단위/통합 실패·취소/산출물 누락·커버리지 미달 시 release/deploy 차단을 확인하세요. insurance-api·wonbank-api·frontend·배포 명령이 보존됐는지 대조하세요. 이전 필수 체크 이름 Test and build farm-api가 집계에 남았는지도 확인하세요.
2. JDK 21과 Python 3를 확인하세요. Python 도구는 표준 라이브러리만 사용합니다. Gradle 설정·ciSupport 컴파일을 확인하고 감사 테스트 10건을 실행하세요: farm-api에서 python -m unittest discover -s ci -p test_farm_ci.py. CI 환경에서는 python3를 사용합니다. Python 3가 없다면 실행 불가를 보고하고 임의로 검증을 생략하지 마세요.
3. 기존 설정이 .env를 차단하고 DataSource/Flyway 연결·실제 스키마 소유권을 검사하는지, 테스트 키·로컬 보험 모의 응답·정리 리스너 순서·연결 풀 제한이 보존됐는지 정적으로 확인하세요. 분할마다 maxParallelForks=1, JUnit 병렬 금지, 컨테이너 재사용 금지도 확인하세요.
4. 단위 1회와 통합 두 묶음을 실행하고 각 결과를 즉시 서로 다른 번들에 보존하세요. Windows PowerShell 예시는 아래와 같습니다. GITHUB_SHA는 현재 HEAD 식별자이며 작업 트리 수정이 있음을 보고서에 별도로 표시하고 대상 파일 SHA-256도 기록하세요. 기존 build/ci-bundle 또는 build/ci-input이 있으면 먼저 새 검증 증빙 하위 폴더에 보존하고, 이번 실행이 만든 임시 산출물만 정리하세요. 다른 기능의 build 증빙은 삭제하지 마세요.

~~~powershell
cd C:\Users\HCB\Desktop\wonday\farm-api
$env:GITHUB_SHA = git rev-parse HEAD
.\gradlew.bat --no-daemon ciUnitTest bootJar
# 성공 확인 후
python ci/farm_ci.py bundle unit
.\gradlew.bat --no-daemon ciIntegrationTest -PfarmCiShard=1
# 성공 확인 후
python ci/farm_ci.py bundle integration-1
.\gradlew.bat --no-daemon ciIntegrationTest -PfarmCiShard=2
# 성공 확인 후
python ci/farm_ci.py bundle integration-2
~~~

각 명령의 exit code를 확인하고 실패하면 후속 실행을 멈추세요. 한 셸에서 순서대로 실행해도 각 Test 작업은 별도 JVM/컨테이너여야 합니다. 두 번째 통합 실행은 이전 작업의 UP-TO-DATE 결과를 재사용하지 않고 실제로 실행돼야 합니다. 가능한 경우 임시 Ubuntu CI 환경에서도 러너 두 개의 독립 실행·산출물 수집 경로를 확인하되 원격 workflow 실행·푸시·배포는 하지 마세요. 로컬 순차 검증만 했다면 실제 CI 병렬 시간은 미확인으로 기록하세요.

5. build/ci-bundle/{unit,integration-1,integration-2}를 각각 build/ci-input의 같은 이름 하위 경로로 복사해 다운로드 상태를 재현하세요. 원본 번들과 원본 exec는 그대로 보존하세요. 이후 Windows에서는 .\gradlew.bat --no-daemon ciCoverage -PfarmCiPython=python, Ubuntu에서는 ./gradlew --no-daemon ciCoverage를 실행하세요. task graph/로그에서 ciCoverage가 테스트나 Java 컴파일을 다시 실행하지 않는지 확인하세요. XML/exec/해시·AUDIT.json·단위/통합/합산 HTML/XML·두 coverage gate 성공 로그를 보존하세요.
6. 누락·중복 대조: 세 번들의 GITHUB_SHA·제품/테스트 바이트코드 해시·분할 계획이 같고, 모든 JUnit 발견 통합 클래스가 XML에 있으며 두 통합 묶음의 테스트 클래스 교집합이 없어야 합니다. 중첩 클래스는 부모와 같아야 합니다. 기존 clean fullTest XML과 단위·통합별 테스트 식별자/다중집합을 비교해 누락·중복을 확인하세요. 기준 XML은 farm-api/docs/verification/2026-12-06-integration-isolation/clean-fulltest-review/test-results/{unitTest,integrationTest}/ 입니다. 기존 기준은 Java 단위 4,264건·통합 707건이며 Python 감사 10건은 여기에 더하지 않습니다. 수만 맞추지 말고 테스트별 목록을 대조하세요. 알려진 결함 태그 제외를 늘리거나 skip으로 통과시키지 마세요.
7. 기존 커버리지 기준선 LINE 단위 3755/3920=95.79%, 통합 3315/4090=81.05%, 합산 3949/4090=96.55%와 대조하세요. 환경·순서 차이가 있으면 원시 covered/missed·클래스 ID와 실행 라인을 확인하고 이유를 적으세요. 분모·제외 목록·게이트 기준을 낮추지 마세요. 각 통합 묶음 자체에 80%를 적용하지 마세요.
8. 실패 경로는 감사 테스트와 격리된 임시 입력으로 확인하세요. 누락 번들·다른 revision·변조 exec·바이트코드 불일치·잘못된 shard·미실행 발견 클래스·단위/통합 중복·skip·중첩 클래스 분리 시 감사가 실패해야 합니다. 실제 산출물을 보존한 후 임시 복사본에서만 검증하세요. 필요하면 임시 Gradle init script로 게이트 최소값만 100%로 올려 두 게이트가 각각 실패하는지 확인하고, 저장소의 90%/80% 설정은 변경하지 마세요. workflow의 상위 작업 실패/취소·집계 실패가 verified release와 deploy를 막는 조건도 보고서에 명시하세요. 실제 배포는 실행하지 마세요.

## 결과 보고

컴파일·감사 10건·Java 단위·통합 묶음별/합계 건수, XML 테스트별 누락/중복 비교, 3종 LINE/BRANCH, 두 게이트, DB 격리, 실패 차단, source/class/exec SHA-256, 태스크별 소요 시간과 검증 한계를 보고하세요. 기존 clean fullTest 16분 19초와 비교하되 로컬 순차 합계로 CI 병렬 단축률을 주장하지 마세요. 실행하지 못한 검증은 통과로 쓰지 마세요. 추가 전체 fullTest를 반복 실행하지 말고 먼저 기존 동일 소스 기준선과 세 작업 결과로 대조하세요. 불일치가 있으면 원인을 보고하고 필요한 재검증 범위를 제안하세요.
