# farm-api CI 분리

상태: 2026-12-07 리뷰 P2 두 건·Maven 429 보완의 로컬 컴파일·대역·선별·전체 분할 실행과 JaCoCo 게이트 검증이 완료됐다. 실제 HTTP 429와 GitHub 캐시 전달·병렬 실행·배포는 미확인이다. actionlint에는 기존 HEAD에도 있는 SC2054 경고 1건이 남아 있다. 원래 작업 폴더 C:\Users\HCB\Desktop\wonday, 브랜치 codex/farm-integration-isolation.

## 작업 구성

- farm-unit: ciUnitTest와 bootJar를 한 번 실행한다. XML·JaCoCo exec·단위 작업의 제품 클래스·JAR·해시 목록을 전달한다.
- farm-integration: 별도 Ubuntu 러너 두 개에서 ciIntegrationTest -PfarmCiShard=1 또는 2를 실행한다. 러너 안에서는 maxParallelForks=1과 JUnit 병렬 금지를 유지한다.
- farm-coverage: 세 작업의 성공을 먼저 확인하고 증빙 검증·단위/통합/합산 보고서·단위 LINE 90%와 합산 통합 LINE 80% 게이트를 실행한다. 테스트나 제품 코드를 다시 컴파일하지 않는다.
- 기존 필수 체크 이름 Test and build farm-api는 집계 작업에서 유지한다. 상위 작업 실패·취소 시에도 집계 작업은 성공 조건 검사에서 실패한다. verified farm-api 릴리스 산출물은 게이트 통과 후에만 게시한다. deploy는 backend·frontend·farm-coverage의 성공을 모두 요구한다.
- insurance-api·wonbank-api 및 frontend 작업과 실제 배포 명령은 유지한다.

## 누락·중복 방지

JUnit Platform의 discover()로 integration 태그(known-defect 제외)를 가진 클래스 목록을 수집한다. execute()는 호출하지 않는다. 컴파일된 테스트 클래스 전체를 대상으로 항상 1 또는 2를 배정하므로 새 테스트도 자동으로 분할된다. 중첩·익명 클래스는 최상위 클래스와 함께 이동한다. 파일명 목록이나 과거 707건을 실행 필터로 고정하지 않는다.

분할은 integration-weights.json의 이전 clean fullTest XML 시간으로 무거운 클래스부터 배정하며 새 클래스의 기본 가중치는 1이다. 이 수치는 실행 시간 보장이 아닌 분할 참고치다. 가중치 원본 XML은 작성자 로컬의 clean-fulltest-review에 보관한다. 커밋에는 가중치 값과 최종 검증 요약을 포함하며 원본 XML을 첨부했다고 주장하지 않는다. 가중치는 실제 대상 테스트 목록이 아니다.

집계 시 동일 GITHUB_SHA·제품/테스트 클래스 SHA-256·분할 계획·번들 파일 해시를 대조한다. 두 통합 XML의 클래스가 정해진 묶음에서만 실행됐는지, JUnit 발견 클래스가 모두 실제 XML에 있는지, 단위/통합의 동일 테스트 이름이 겹치지 않는지 확인한다. XML 누락·0건·실패·오류·skip은 거절한다. 기존 known-defect 제외 정책은 유지한다.

이 검사는 클래스 라우팅과 실행 증빙의 대조다. 업무 시나리오가 충분한지는 별도로 추적한다. 로컬 검증에서 기존 fullTest XML과 새 결과의 테스트별 다중집합을 대조해 일치를 확인했다.

## DB와 외부 연동

MySQL service나 개발 DB 접속 변수를 farm 작업에 주입하지 않는다. 기존 FarmIntegrationTestSupport/MySqlTestDatabase가 JVM마다 테스트 전용 MySQL 8.4 컨테이너와 임시 포트를 제공한다. .env 차단, 실제 연결/Flyway 검사, 테스트 키, loopback 보험 모의 서버, 정리 리스너와 연결 풀 한도를 변경하지 않는다. 컨테이너 재사용은 비활성화한다. 각 러너의 DB는 서로 공유하지 않는다.

## 증빙과 게이트

세 입력은 build/ci-input/{unit,integration-1,integration-2}/에 받는다. 원본 exec를 지우거나 병합본으로 덮어쓰지 않는다. 집계 보고서는 build/reports/jacoco/{ciUnit,ciIntegration,ciMerged}/, 라우팅 감사는 build/ci-input/AUDIT.json이다. 제품 클래스는 단위 번들의 바이트코드만 사용하고 다른 두 작업의 해시가 같아야 한다. 컴파일 불일치는 무시하지 않고 실패시킨다.

단위 제외: FarmApiApplication와 SecurityConfig. 통합·합산 제외: FarmApiApplication. 기존 fullTest와 같다. 각 통합 묶음에 개별 80%를 요구하지 않는다. 두 묶음의 exec 합집합에 80%를 적용한다. 실행 실패 뒤의 진단 산출물 업로드는 허용하지만 게이트·배포를 성공으로 바꾸지 않는다.

## 로컬 동작과 검증

기존 test/fullTest/integrationTest/knownDefectTest는 유지한다. CI 전용 작업과 분리되어 있으며 로컬 기본 test에 통합 실행을 덧붙이지 않는다. CI 집계에는 Python 3 표준 라이브러리가 필요하고 ciVerifyInputs는 기본 python3를 사용한다. Windows에서는 -PfarmCiPython=python 또는 Python 실행 파일의 절대 경로를 지정할 수 있다. 입력 감사 테스트 10건은 Python에서 실행하며 Java 커버리지 건수에는 합산하지 않는다. 검증 결과와 한계는 [최종 검증 요약](../docs/verification/2026-12-07-farm-integration-release/README.md)을 참고한다.

로컬에서 감사 10건·단위 4,264건·통합 309+398=707건과 ciCoverage가 통과했다. LINE 95.79%/81.05%/96.55%는 이전 clean fullTest와 동일하다. 실제 CI 병렬 시간은 미확인이고 묶음 시간 불균형이 관찰됐다. 로컬 기본 test는 단위 실행, fullTest는 단위·통합·보고서·게이트를 포함한다.


## 2026-12-07 Maven 429 재발 보완 — 실행 검증 대기

기존 테스트·집계 앞에 farm-dependencies를 두어 같은 캐시 키로 의존성을 먼저 준비한다. setup-java 고정 버전의 의존성 캐시/Wrapper 캐시를 재사용하고, Gradle 설정·버전 카탈로그·캐시 형식 표식을 캐시 입력에 포함한다. 각 작업에서도 캐시 누락을 보완한 뒤 실제 단위/통합/JaCoCo 명령은 --offline으로 한 번만 실행한다. 캐시는 편의 기능이며 미스·보관 제한·권한 등으로 항상 제공된다고 가정하지 않는다.

prepare_dependencies.py는 고정된 ciResolveDependencies만 호출한다. 이 태스크는 해석 가능한 의존성 구성(JaCoCo 포함)을 준비하며 테스트·컴파일·inventory 실행·DB에 의존하지 않는다. HTTP 429가 확인된 실패에만 총 3회(최초+재시도 2회), 60초/120초+각 0~15초 지연을 적용한다. 일반 실패·중단은 재시도하지 않는다. 최대 시도 뒤에도 실패하면 비정상 종료를 전파하며 상위 결과 검사가 릴리스/배포를 차단한다. attempts.json은 build/ci-dependencies/에 진단용으로 남긴다.

기존 산출물 감사 10건에 재시도 정책 대역 테스트 10건을 추가했다. 이번 수정에서는 어느 테스트도 실행하지 않았으며 Gradle/의존성 다운로드/DB도 실행하지 않았다. 워크플로 정적 검사는 별도로 기록한다. 실제 캐시 전달·오프라인 의존성 완전성·원격 main 통합 후 전체 결과는 재검증이 필요하다. [재검증 프롬프트](MAVEN_429_RECHECK_PROMPT.md)를 참고한다. 기존 수치와 최종 요약은 이 보완 이전 기준선으로 유지하며 새 성공 결과로 덮어쓰지 않는다.


## PR 리뷰 P2 두 건 보완 — 실행 재검증 대기

발견 목록은 클래스 이름만 보관하던 schema 1에서 정적 테스트/템플릿의 JUnit unique ID를 보관하는 schema 2로 변경했다. ciUnitTest/ciIntegrationTest에만 SPI 실행 리스너를 연결해 초기 ID·동적 등록 ID·각 노드의 시작/성공 완료·계획 완료를 기록한다. 별도 JVM에서 사전 발견한 ID와 실제 실행 ID를 대조하고, 실제 호출의 클래스/표시 이름(또는 legacy 이름) 다중집합을 XML과 비교한다. 같은 표시 이름의 매개변수 호출도 개수를 유지한다. caseCount를 누락 XML에 맞춰 다시 계산해도 통과하지 않는다.

정적/동적 ID 누락·템플릿/호출 미완료·중단·skip·리스너 증빙 부재·호출 0건을 거절한다. 과거 schema 1 번들은 재사용할 수 없으며 세 묶음을 새 코드로 다시 생성해야 한다. 감사 회귀는 기존 10건에 10건을 더해 20건이다. Maven 재시도 정책 대역 10건과 구분한다.

운영/격리 로그의 Duplicate entry 마스킹을 DOTALL로 변경해 중복 값에 LF/CRLF/CR/Unicode 줄 구분자가 들어가도 마지막 for key 경계까지 가린다. 동일 로그 이벤트에 중복 예외가 반복되면 중간 예외 문맥도 보수적으로 가려질 수 있으며, SQL 코드와 마지막 제약 이름을 남긴다. 가입/계좌 통합 클래스에는 실제 MySQL 로그인 ID UNIQUE 충돌에서 콘솔과 임시 FileAppender 출력 모두를 확인하는 입력 5개를 추가했다. 임시 파일은 테스트 폴더에만 쓰고 appender를 finally에서 해제한다. 가입 입력 정책은 변경하지 않았다.

이번에는 테스트·Gradle·DB를 실행하지 않았다. 기존 성공 수치는 보완 이전 기록이다. [리뷰·429 통합 재검증 프롬프트](PR_REVIEW_RECHECK_PROMPT.md)를 사용해 새 SPI 연결과 XML 이름 매핑·개별 ID 대조·두 출력 경로를 실행 검증해야 한다.


## 리뷰 P2 두 건·Maven 429 보완 재검증 완료

위의 대기 기록은 수정 당시 상태다. 이후 컴파일, Python 20+10건, 가입·계좌 선별 70건, 단위 4,268건·통합 309+412=721건 및 LINE 게이트가 통과했다. LINE 단위 95.81%, 통합 81.18%, 합산 96.57%다. 실제 HTTP 429·GitHub 실행은 미확인이고 동적 호출 증빙의 일관된 위조는 감사의 한계다. [최신 검증 요약](../docs/verification/2026-12-07-farm-integration-release/P2_MAVEN_RECHECK.md)을 참고한다.
