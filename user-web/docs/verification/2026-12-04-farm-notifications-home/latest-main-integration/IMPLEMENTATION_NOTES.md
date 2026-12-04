# 알림·홈 최신 main 통합 (2026-12-04)

## Git 상태
- 작업 폴더: C:/Users/HCB/.codex/worktrees/farm-notifications-home/wonday
- 브랜치: codex/farm-notifications-home
- HEAD fa3156f 유지, MERGE_HEAD ff38ff5 (PR #140 포함 최신 main)
- 충돌 해결 완료, 병합 커밋 대기. 커밋·푸시 없음.

## 보존과 통합
전체 미커밋 추적 파일 21개와 신규 파일 30개를 해시 검증한 백업에 보존했다. 기존 맞춤 사본 10개는 main과 충돌하므로 보관한 뒤 최신 main 버전을 사용했다.
백업: C:/Users/HCB/AppData/Local/Temp/codex-notifications-main-preserve-a23Qg5
최신 main을 --no-commit --no-ff로 병합하고 보존한 알림·홈 패치를 3방향으로 적용했다.
SecurityConfig·FlywayMigrationTests·README·App·FarmApplicants·FarmApplicationHistory·FarmEmployerPostingDetail·FarmProfileJobs 충돌을 양쪽 기능 유지 방식으로 해결했다.
- 알림에서 공고·날짜·지원 ID로 직접 진입하는 경로 유지
- 최신 지원자별 보기의 뒤로 문구·필터 상태 유지
- 알림으로 연 근로자 지원 상세에도 최신 지원 취소 연결 유지
- MY 이력서와 최신 맞춤 설정 화면 유지
- 홈 목록·맞춤·지역별·월 집계와 찜 상태 조회 대상 유지
- 기존 알림 사건 발생 경계·신규 소스 보존
최신 맞춤 사본 10개가 origin/main 파일과 줄바꿈 정규화 후 동일함을 확인했다. P140-1 및 최신 서버 조건 비교·세션 보호 수정을 그대로 사용한다.

## V20~V23
파일 목록 V1~V23이 중복·누락 없이 23개다. 기존 V1~V22 SQL은 수정하지 않았다.
Flyway 기대값: 신규 DB 23, V3 이후 20, V19 이후 4, V21 이후 2, V22 이후 1.
main의 V20 사유 CHECK·V21 이력서·V22 맞춤 설정 검사와 기존 자료 보존 검사를 유지하고 V23 알림 컬럼·빈 테이블 검사를 추가했다. V22 이후 V23만 적용하는 통합 검사 소스를 추가했으나 실행하지 않았다.
알림·홈 안내와 테스트 프롬프트 01~03을 현재 병합 대기·마이그레이션 기준으로 갱신했다. 기존 구현 기록은 보존했다.

## 검사
- farm-api: JAVA_HOME jdk-21.0.12.1+1, gradlew.bat --no-daemon --offline --console=plain compileJava compileTestJava 통과 (BUILD SUCCESSFUL, 3 tasks executed). 테스트 task 없음.
- user-web: tsc -p tsconfig.app.json --noEmit --incremental false --composite false 통과
- 변경·신규 프런트 소스 11개 ESLint --no-cache 통과
- git diff --check 및 --cached --check 통과, 미해결 충돌·소스 충돌 표식 없음
- 단위/통합/브라우저 테스트·DB·Flyway 실행·커밋·푸시 미실행. 다른 worktree는 수정하지 않았다.
