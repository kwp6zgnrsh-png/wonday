# farm-api 격리 통합 검증·CI 분리 최종 요약

2026-12-07 KST 기준 커밋 준비용 요약이다. 원래 wonday의 codex/farm-integration-isolation에서 누적한 격리 지원·통합 테스트·CI 분리를 함께 전달한다. 중간 실패·재검증 이력은 개발 일지용 로컬 자료로 보존하고, 이번 커밋 선택에는 최종 요약과 재현 가능한 테스트/CI 코드를 포함한다.

## 확인한 실행 결과

- Python 감사 10건, Java 단위 4,264건, 통합 309+398=707건 통과. 실패·오류·skip 0.
- 기존 clean fullTest와 테스트별 다중집합이 같고 누락·추가·두 묶음 간 중복 0.
- LINE 단위 3755/3920(95.79%), 통합 3315/4090(81.05%), 합산 3949/4090(96.55%). 기존 측정과 동일하다.
- BRANCH 단위 2743/2890, 통합 1844/3004, 합산 2849/3004.
- 단위 LINE 90%와 통합 두 exec 합집합 LINE 80% 게이트 성공. 집계 시 테스트·Java 컴파일 재실행 없음.
- 실제 번들 임시 복사본의 11종 오류를 거절했고, 임시 init script로 각 게이트를 100%로 올렸을 때 각각 실패했다. 원래 기준은 변경하지 않았다.
- 이번 준비 단계에서는 테스트·Gradle·Docker·DB를 다시 실행하지 않았다. actionlint 1.7.12 정적 검사만 추가 실행해 종료 코드 0을 확인했다.

원시 카운터·대상 코드 해시는 [최종 수치 요약](VALIDATION_SUMMARY.json), 워크플로 문법 검사 명령·도구 해시는 [문법 검사 기록](WORKFLOW_SYNTAX_CHECK.txt)을 참고한다. [명시적 커밋 파일 목록](COMMIT_FILES.txt)은 이 요약과 필요한 소스/설정만 포함한다.

## 범위와 보존

Testcontainers MySQL 8.4, .env 차단, DataSource/Flyway/스키마 소유권 검사, 공개된 테스트 키, loopback 보험 모의 서버, 직렬 실행·데이터 정리·예외 보존을 유지한다. 지원·철회·재지원·선정·취소·조기 종료·완료·사유 보완·모집 마감·일정/작업군/지역 수정·조회/검색/캘린더·가입/계좌 흐름의 통합 시나리오를 누적했다. 통합 707건에는 이전부터 있던 테스트도 포함된다.

운영 application.yaml에는 Duplicate entry 값 마스킹을 콘솔/파일 패턴에 추가했다. 로그 수준·SQL 코드·제약 이름·예외 스택을 유지하려는 변경이며 운영 로그 형식에도 영향을 준다. 콘솔 마스킹은 기존 가입/계좌 통합 검증에서 확인했지만 파일 appender 실행·운영 수집 영향은 미확인이다. 업무 API·스키마·프런트 기능을 바꾸는 작업은 아니다.

## 남은 확인과 관찰

실제 GitHub Actions/Ubuntu 러너 병렬 실행·산출물 업로드/다운로드 경로·배포는 아직 실행으로 확인하지 않았다. 정적 조건상 상위 테스트 실패/취소·집계/게이트 실패·산출물 누락이면 verified farm 릴리스와 deploy를 차단한다. 기존 필수 체크 이름 Test and build farm-api를 유지한다.

로컬 순차 시간은 단위 104초, 통합 290/582초, 집계 39초다. 이전 clean fullTest는 16분 19초였다. 이 값으로 CI 병렬 단축률을 주장하지 않는다. 묶음 시간 불균형과 deploy의 진단 자료 전체 다운로드는 추후 관찰/최적화 항목이다.

찜·이력서·맞춤 설정/조회, 알림 조회·읽음, 내부 보험 계약, 신원 이관 도구의 통합 보완은 별도 남은 범위다. 80% 게이트 통과는 모든 기능과 분기의 검증 완료를 뜻하지 않는다.

## 원본 자료의 보관 위치

이 문서는 원본 실행 로그/HTML/XML/exec를 재포장한 번들이 아니라 그 결과를 대조한 요약이다. 상세 원본은 작성자 로컬의 다음 경로에 보존하며 이 커밋 파일 목록에는 포함하지 않는다. GitHub 저장소에 아래 원본이 첨부돼 있다고 주장하지 않는다.

- farm-api/docs/verification/2026-12-06-integration-isolation/ci-split-recheck/CI_SPLIT_RECHECK_REPORT.md
- 같은 폴더의 bundles/, coverage/, analysis/, logs/, failpaths/
- farm-api/docs/verification/2026-12-06-integration-isolation/clean-fulltest-review/
- 두 날짜의 integration-isolation 폴더와 integration-verification-progress.md / integration-verification-matrix.md: 개발 일지용 누적 기록

향후 CI 실행에서는 workflow가 새 테스트 XML·원본 exec 번들·JaCoCo HTML/XML·감사 결과를 GitHub Actions artifacts로 게시한다. 해당 실행의 결과와 소요 시간을 추가 확인하면 된다. 이번 요약에는 아직 존재하지 않는 CI 실행 링크를 넣지 않는다.
