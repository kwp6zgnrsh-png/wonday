# CI 개별 테스트 감사·여러 줄 로그 마스킹·Maven 429 통합 재검증

원래 C:\Users\HCB\Desktop\wonday의 codex/farm-integration-isolation에서 진행하세요. 원격 충돌 해결 커밋 39121b25 위의 미커밋 변경입니다. 경로·브랜치·git status부터 확인하고 기존 수정·중간 기록을 보존하세요. 다른 worktree·운영/기존 개발 DB·스테이징·커밋·푸시·배포는 금지합니다. Docker·검증용 신규 MySQL 8.4 컨테이너·loopback 모의 서버만 허용합니다. 실제 키/외부 서비스/개발 .env는 사용하지 마세요.

## 변경과 검증 순서

1. actionlint로 workflow 문법과 needs·캐시 키·준비 단계·실패 차단을 확인하세요. 기존 Maven 429 보완은 유지돼야 합니다. 의존성 전용 준비만 429일 때 최대 3회, 60초/120초+0~15초 jitter로 재시도하며 테스트·집계는 --offline 한 번 실행입니다. 일반 실패·취소를 재시도하지 않아야 합니다.
2. Python 대역 회귀를 실행하세요: farm-api에서 python -m unittest discover -s ci -p "test_*.py". 감사 20건과 429 정책 10건, 합계 30건이 작성돼 있습니다. 실제 Gradle·대기·DB를 실행하지 않는 대역 테스트인지 먼저 확인하세요. 파일별 결과를 구분해 기록하세요.
3. JDK 21로 compileJava·compileTestJava·ciSupportClasses를 확인하세요. CI 보조 소스의 JUnit launcher API와 META-INF/services 파일, ciSupport resources/classpath 연결을 확인하세요. 의존성 준비 작업은 Test/JavaCompile/JavaExec/DB를 실행하지 않아야 합니다. 임시 캐시를 사용하면 기존 사용자 캐시·이전 증빙을 삭제하지 마세요.
4. 새 로그 회귀를 먼저 선별하세요. integrationTest --tests '*SignupSalaryAccountHttpIntegrationTest.realMultilineLoginUniqueConflictMasksConsoleAndFile'는 입력 5개(LF, CRLF, CR, U+2028, U+2029)를 실행해야 합니다. 실제 MySQL uq_member_login 충돌인지, 콘솔과 임시 파일 모두에서 로그인 ID와 앞/뒤 조각이 없어지고 1062/23000/제약 이름이 남는지 확인하세요. FileAppender가 반드시 실제로 시작되고 finally에서 해제되는지 확인하세요. 이어 기존 가입/계좌 클래스 전체를 선별해 이전 65건과 새 입력 5개(예상 70건)가 모두 통과하는지 확인하세요. 실제 건수는 XML로 대조하고 하드코딩으로 건수를 맞추지 마세요.
5. 이전 ciSplit 번들/exec/보고서는 새 schema 2 증빙으로 덮어쓰거나 변환하지 마세요. 새 증빙 디렉터리에 따로 기록하세요. GITHUB_SHA는 HEAD를 사용하되 작업 트리가 미커밋임을 명시하고 코드/설정/CI 소스 SHA-256을 남기세요.
6. ciResolveDependencies로 의존성을 준비한 뒤 ciUnitTest bootJar, ciIntegrationTest -PfarmCiShard=1, ciIntegrationTest -PfarmCiShard=2를 각 한 번 실행하고 즉시 farm_ci.py bundle unit/integration-1/integration-2로 보존하세요. 테스트 명령은 --offline으로 실행하고 실패하면 후속 단계는 중단하세요. 실제 Docker는 테스트 JVM이 소유한 컨테이너만 사용해야 합니다. JsonLoginSecurityTests 등 main 통합 내용도 포함해야 합니다. 이전 4,264/707건은 이전 코드 기준이므로 지금 수치로 재사용하지 마세요.
7. 각 build/ci-execution/<group>.json을 확인하세요. SPI 리스너가 실제 로드돼 complete=true인지, 정적 발견 ID와 실행 ID가 같고 동적 호출 ID·등록 수·개별 시작/성공 완료·템플릿/계획 완료가 일치하는지 확인하세요. Gradle XML에서 display/legacy 이름 매핑과 클래스·개수(같은 이름의 여러 호출 포함)가 일치해야 합니다. 이름 매핑이 다르면 실패로 보고하고 단순 건수 비교로 우회하지 마세요. unit/integration의 서비스 로더가 이중 호출되거나 실행 계획이 나뉘는지도 관찰하세요.
8. 실제 번들의 임시 복사본에서 같은 클래스의 XML 테스트 1건만 삭제하고 caseCount·파일 해시를 다시 계산해도 감사가 거절되는지 확인하세요. 정적 실행 노드와 XML을 함께 지워도 사전 발견 ID가 거절해야 합니다. 동적 호출 누락·미완료·중단·템플릿/계획 미완료·SPI 증빙 삭제도 거절해야 합니다. 원본 번들·증빙은 변경하지 마세요.
9. 세 새 번들을 build/ci-input/{unit,integration-1,integration-2}에 복사하고 ciCoverage를 실행하세요. Windows는 필요 시 -PfarmCiPython에 실제 Python 실행 파일을 지정하세요. 단위 90%/통합 합산 80% 게이트와 세 보고서가 성공하고 테스트/컴파일 재실행이 없어야 합니다. 이전 schema 1 번들은 명시적으로 거절해야 합니다. 같은 코드의 각 번들 source/class 해시·개별 호출 ID·XML 다중집합과 합계를 대조해 누락·중복을 확인하세요.

## 증빙과 보고

새 폴더 farm-api/docs/verification/2026-12-07-farm-ci-review-recheck/에 실행별 하위 폴더를 만들어 보존하세요. 로그·XML·exec·discovery/partition.json·execution.json·manifest·AUDIT.json·JaCoCo HTML/XML·게이트·소스 식별 해시·격리 환경 상태를 기록하세요. 원본 daemon 로그/실제 환경변수/키는 수집하지 마세요. 테스트 후 임시 appender/파일과 테스트 컨테이너만 정리하고 기존 개발 컨테이너는 조작하지 마세요.

리뷰 두 건과 429 보완을 각각 판정하고 컴파일·선별·전체 분할·감사·게이트 결과, 새 테스트 수/커버리지, 실패 차단과 남은 한계를 보고하세요. 실제 GitHub 병렬 실행·배포는 실행하지 않았다면 미확인으로 쓰세요. 중간 결함 발생 시 전체 실행을 반복하지 말고 실패 원인·수정 필요 항목을 보고하고 중단하세요. 파일/게이트 기준·제외 태그를 바꿔 통과시키거나 누락 감사를 느슨하게 하지 마세요.
