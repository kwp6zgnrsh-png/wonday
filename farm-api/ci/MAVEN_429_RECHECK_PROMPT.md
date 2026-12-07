# Maven 429 캐시·재시도 보완 검증 인계

작업 폴더: C:\Users\HCB\Desktop\wonday
브랜치: codex/farm-integration-isolation
기준: 원격 충돌 해결 커밋 39121b25aed41902d888c5a1eec5e1373dd44c78을 fast-forward로 반영한 작업 트리. 새 커밋은 만들지 않았으며 이번 보완은 미커밋 상태다.

## 허용 범위와 금지 사항

먼저 경로·브랜치·미커밋 변경을 확인하고 기존 변경을 보존해 주세요. 원래 wonday에서만 검사하세요. 다른 worktree·운영/기존 개발 DB·커밋·푸시·배포는 금지합니다. 이 인계는 기본적으로 정적 검사·Python 대역 회귀·Gradle 의존성 준비와 컴파일 검증용입니다. 전체 Java 단위/통합 테스트나 Docker/MySQL 기동은 이 단계에서 실행하지 마세요. 실제 CI 병렬 동작과 전체 회귀는 후속 승인 범위입니다.

보고서는 farm-api/docs/verification/2026-12-07-farm-maven-429-recheck/의 새 하위 폴더에 기록하세요. 공개 테스트 키 외 실제 키·환경변수 전체·원본 daemon 로그는 수집하지 마세요.

## 보완 내용

- farm-dependencies 작업이 테스트 러너보다 먼저 의존성을 준비하고 기존 setup-java Gradle 캐시를 저장합니다.
- farm 4개 작업의 캐시 입력을 동일하게 유지하고 dependency-cache.version으로 이전의 부분 캐시와 구분합니다. 외부 저장소 미러·버전 변경·캐시 삭제·refresh-dependencies는 사용하지 않습니다.
- 각 소비 작업도 의존성 준비를 확인해 캐시 미스/저장 실패를 보완합니다. 실제 단위·통합·JaCoCo 실행은 --offline이며 자동 재실행하지 않습니다.
- prepare_dependencies.py는 고정된 ciResolveDependencies만 실행하며, HTTP 429 실패에 한해 총 3회까지 실행합니다. 대기는 첫 60초·다음 120초에 0~15초 jitter를 더합니다. 다른 오류·중단은 즉시 실패로 전파합니다.
- 의존성 준비가 끝내 실패하면 기존 이름의 farm 집계 체크도 실패하며 verified release와 deploy는 차단됩니다.

## 검증 순서

1. actionlint로 workflow 문법·needs 참조·표현식·단계 순서를 확인하세요. cache-dependency-path가 farm 4개 작업에서 같고 setup-java의 고정 SHA가 유지되는지 확인하세요. setup-java는 사용자 홈 Gradle 의존성 캐시/Wrapper를 저장하며 프로젝트 테스트 결과·DB는 캐시하지 않아야 합니다.
2. Python 3 표준 라이브러리로 감사 test_farm_ci.py 20건과 재시도 test_prepare_dependencies.py 10건을 실행하세요. farm-api에서 python -m unittest discover -s ci -p "test_*.py" 입니다. 새 테스트는 run/sleep 대역을 사용하므로 실제 Gradle·다운로드·대기를 실행하지 않습니다. unittest가 실수로 prepare_dependencies.main()을 호출하거나 실제 sleep을 하지 않는지 먼저 확인하세요.
3. Gradle ciResolveDependencies의 태스크 그래프와 구현을 확인하세요. 의존성 해석만 해야 하며 Test·JavaCompile·JavaExec(inventory 포함)·Docker·DB에 의존하면 안 됩니다. ciSupport 관련 구성이 의존성 해석 과정에서 실제 클래스 실행을 유발하지 않아야 합니다.
4. 격리된 임시 GRADLE_USER_HOME으로 차가운 캐시의 의존성 준비를 확인한 뒤, 새 캐시로 동일 설정의 다른 임시 홈을 준비해 --offline 의존성 해석 및 compileJava/compileTestJava/ciSupportClasses 성공을 확인하세요. 기존 사용자 홈 캐시·증빙을 삭제하거나 --refresh-dependencies를 사용하지 마세요. Maven 요청이 429면 도구의 제한 재시도 결과를 기록하고 실패를 그대로 보고하세요. Docker가 필요하면 단계 범위를 넘어선 것이므로 실행하지 말고 보고하세요.
5. JaCoCo agent/Ant·런타임·annotation processor·ciSupport 의존성이 모두 준비되는지 확인하세요. 실제 테스트/게이트를 재실행하지 않고 오프라인 실행에 필요한 의존성의 누락을 점검하세요. prepare 단계와 실제 테스트/집계가 서로 다른 명령이며 후자를 retry 함수로 감싸지 않았는지 확인하세요.
6. 대역으로 429→성공, 429 지속(3회), 429→일반 실패, 일반 실패 즉시 중단, 취소 코드/KeyboardInterrupt 전파, 일반 테스트 건수 429의 오인 방지, 고정 태스크만 허용을 확인하세요. attempts.json의 상태·회수·종료코드가 맞는지 임시 경로에서 점검하세요. subprocess와 로그 스트리밍 경로도 필요하면 대역으로 보완 검증하고 실제 Gradle 테스트를 실행하지 마세요.
7. 단위/통합 분할·known-defect 정책·동일 바이트코드 감사·LINE 90%/80%·기존 필수 체크 이름·DB 격리와 배포 차단이 유지됐는지 정적으로 대조하세요. 의존성 준비 실패/취소 시 후속 작업이 성공으로 보고되지 않아야 합니다. insurance-api·wonbank-api·frontend·deploy의 기존 실행 명령은 이번 보완 diff에서 바뀌지 않아야 합니다.

## 보고할 내용

정적 검사, Python 감사 20건·재시도 10건, 의존성 준비·컴파일 결과, 실제 재시도 여부, 캐시 범위/키 일치, 오프라인 누락 여부, 테스트·게이트 재실행 방지, 실패/취소 전파와 검증 한계를 보고하세요. 기존 707건은 main 통합 전 기준입니다. JsonLoginSecurityTests 등 원격 변경 뒤 전체 건수·커버리지는 이번 보완에서 재측정하지 않았으므로 기존 수치로 통과를 주장하지 마세요. 결함이 나오면 후속 단계는 중단하고 원인·수정 필요 범위를 알려 주세요.


PR 리뷰 보완까지 포함한 검증은 [리뷰·429 통합 프롬프트](PR_REVIEW_RECHECK_PROMPT.md)를 사용하세요. 이 문서는 Maven 준비만 확인하는 좁은 범위이며, 실제 DB 로그 회귀는 위 통합 프롬프트의 별도 허용 범위를 따릅니다.
