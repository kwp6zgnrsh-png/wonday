# farm-api CI 분리

상태: 2026-12-07 로컬 분할 검증 및 actionlint 검사 통과. 실제 GitHub 병렬 실행은 미확인. 원래 작업 폴더 C:\Users\HCB\Desktop\wonday, 브랜치 codex/farm-integration-isolation.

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
