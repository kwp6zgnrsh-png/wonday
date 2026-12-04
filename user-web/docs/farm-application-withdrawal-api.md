# 선정 전 지원 취소 연결

작업 폴더: C:\Users\HCB\.codex\worktrees\farm-application-withdrawal\wonday
브랜치: codex/farm-application-withdrawal
시작 기준: origin/main, 1f7a1b1 (작업 시작 시 원격 조회 기준)

## 사용 흐름

근로자 내 근무 → 날짜별 지원 상세 → 과거 회차 보기 위의 **이 날짜 지원 취소**.
서버에서 현재 상태·시작 시각을 확인한 뒤 공고·날짜·시간대·회차를 표시한다.
사용자가 **이 날짜 지원 취소 확정**을 누를 때만 POST한다. 사유 입력은 없다.
성공 시 지원 번호·회차·취소 시각을 표시하고 같은 상세와 현재 목록을 갱신한다.
현재 회차 전체를 세는 홈·MY 건수는 취소만으로 줄지 않는다. 홈·MY 진입 시 서버 건수를 다시 조회한다.

원래 공고 보기에서 최신 모집 조건을 확인한 뒤 다시 지원할 수 있다.
재지원은 기존 APP-02 경로의 새 요청 키·새 지원 번호·다음 회차를 사용한다.
기존 회차와 취소 영수증은 보존하며, 이전 취소 결과 재확인은 새 회차를 취소하지 않는다.

## API와 서버 규칙

프런트 경로:
- GET /api/farm/me/applications/{applicationId}/withdrawal
- POST /api/farm/me/applications/{applicationId}/withdrawal

농업 서버 경로는 /api/farm 대신 /api 를 사용한다.
GET은 취소 가능 여부와 저장된 최초 영수증을 반환한다. 상태만 보고 성공 시각을 만들지 않는다.
POST는 본문 없이 보내며 최초·동일 재요청 모두 HTTP 200과 최초 영수증을 반환한다.
요청자가 보낸 사용자 ID·시각·조건 버전·사유를 저장하지 않는다.
세션 근로자 본인의 현재 PENDING 회차이고 약정이 없으며 서버 기준 근무 시작 전이어야 한다.
PAUSED 일정도 지원 대기 상태라면 취소 가능하다. REMOVED 일정은 거절한다.
선정이 먼저 완료되면 409 APPLICATION_ALREADY_SELECTED로 거절하며 근무 취소로 전환하지 않는다.
조건이 변경되어도 지원을 취소하기 위해 조건 재동의를 요구하지 않는다.

모든 경로는 WORKER 권한·본인 소유를 검사한다. POST는 기존 CSRF 필터를 유지한다.
근로자 요청 잠금 → 공고 → 일정 → 지원 → 약정 순으로 선정·마감·재지원과 직렬화한다.
잠금을 얻은 뒤 서버 Clock으로 시작 여부를 판단한다. 실제 DB 잠금 동작은 아직 실행 검증하지 않았다.

### 저장 계약과 구버전 호환

V20__allow_worker_application_withdrawal.sql로 기존 사유 CHECK에 WORKER_WITHDRAWN을 추가한다.
기존 WORK_CANCELLED·RECRUITMENT_CLOSED, NOT_SELECTED 상태 조건과 마감 연결 제약은 보존한다.
기존 행을 UPDATE하지 않으며 실제 DB 적용은 수행하지 않았다.
검색 V18·찜 V19와 번호가 겹치지 않게 V20을 사용한다. 병합 시 미배포 마이그레이션을 정렬하고 V18 → V19 → V20 순서를 확인해야 한다.
V20만 먼저 운영에 적용한 뒤 낮은 미적용 버전을 추가하지 않는다.
기존 application.status = NOT_SELECTED와 not_selected_reason_code = WORKER_WITHDRAWN으로 저장한다.
접수 시각·지원 당시 조건·회차·기존 약정은 덮어쓰지 않는다.
새 화면은 사유를 읽어 **지원 취소**로 표시한다. 이전 웹은 미선정으로 표시할 수 있지만
기존 상태 파서를 깨뜨리는 새 raw 상태 값은 목록·상세에 보내지 않는다.

근로자·고용주 필터에 WITHDRAWN을 추가하고, 일반 NOT_SELECTED 필터에서는 자발적 취소를 제외한다.
전체 필터에는 둘 다 포함한다. 나중에 일정이 REMOVED가 되어도 자발적 취소 기록은 유지한다.
고용주 지원 대기 수는 PENDING만 세므로 감소한다. 전체 지원자 집계 기준은 유지한다.
지원 취소 후 전체 연락처 조회는 기존 NOT_SELECTED 권한 규칙에 의해 거절된다.

최초 취소 영수증은 기존 application_receipt에 상태 변경과 같은 트랜잭션으로 저장한다.
내부 키 withdrawal:{applicationId}는 최대 30자다.
APP-02 외부 키는 UUID v4만 허용하므로 내부 키와 충돌하거나 외부에서 같은 키를 지정할 수 없다.
취소 전용 DTO/JSON 읽기를 사용하며 APP-02 영수증 codec으로 취소 데이터를 읽지 않는다.
동일 근로자·지원 번호의 영수증을 현재 회차/시각 검사보다 먼저 반환한다.
따라서 재지원 후 과거 취소 결과를 확인해도 최초 시각과 회차를 그대로 얻는다.

## 프런트 복구와 개인정보

API 모듈이 /me → CSRF → /me → POST → /me와 응답 ID·회차·상태·시각 검증을 처리한다.
재확인 전처리가 실패해도 선행 미확정은 보존한다. 임의 자동 재전송은 없다.
미확정 상태에는 같은 지원 번호 재확인만 제공하며 새 요청으로 덮어쓰지 않는다.
이미 받은 성공 영수증도 일시 오류나 인증 복구 과정에서 잃지 않는다.
정의된 409는 서버가 영수증을 먼저 확인한 뒤 거절한 것이므로 최신 상세 재조회로 안내한다.
새로고침 후에는 취소 기록 조회 GET으로 실제 저장 영수증을 확인할 수 있다.

단순 창 포커스 이동은 쓰기 요청을 중단하지 않는다. 세션 재확인은 같은 화면에서 한다.
진행 중 세션 확인에서는 로그인 확인 버튼이 추가 확인을 중복 시작하지 않는다.
pagehide·문서 숨김·상세 이탈·회원 변경은 요청을 중단하고, 전송됐을 수 있으면 미확정으로 보존한다.
다른 회원·역할 또는 인증 거절이 확인되면 기존 결과와 지원 상세를 숨긴다.
같은 회원을 실제 /me 또는 로그인으로 확인한 뒤에만 보관 결과를 다시 표시한다.
브라우저 저장소·URL·로그에 요청 기록·토큰·취소 영수증을 저장하지 않는다.

같은 회원·지원의 정상 상세 재조회 중에는 패널과 포커스를 유지한다.
조회 중 또는 새 상세가 반영되면 이전 준비 GET·확인창은 폐기하되 전송 중 POST는 유지한다.
확인창은 기존 휴대폰 프레임 안에 표시하고 배경 inert·Tab/Shift+Tab 순환·Escape·호출 버튼 복원을 제공한다.

## 주요 파일

- farm-api/.../application/api/ApplicationWithdrawalApi.java: GET/POST 라우팅
- farm-api/.../application/service/ApplicationWithdrawalService.java: 소유자·시점·경합·최초 영수증
- application/repository/MyApplicationQueryRepository.java, work/repository/WorkApplicantRepository.java: 필터
- user-web/src/domains/farm/api/farmApplicationWithdrawalApi.ts: 인증·CSRF·응답 검증
- user-web/src/domains/farm/hooks/useFarmApplicationWithdrawal.ts: App 수명의 회원·지원별 요청 기록
- user-web/src/domains/farm/components/FarmApplicationWithdrawalPanel.tsx: 준비·확인창·재확인
- FarmApplicationHistory.tsx, FarmApplicants.tsx, app/App.tsx: 기존 화면 연결

## 검증 상태

단위 테스트 소스는 서버 서비스·MVC, 프런트 API·훅·화면·App에 추가했다.
기존 조회 필터 테스트도 새 필터를 포함하도록 보완했다.
**테스트는 실행하지 않았다. 실제 DB·통합 테스트·커밋·푸시도 실행하지 않았다.**
Java compileJava·compileTestJava, 프런트 타입 검사, 신규 API·훅·패널 ESLint, 신규 테스트 문법 검사, diff 공백 검사는 통과했다. 테스트 실행 결과를 의미하지 않는다.
실제 Security 필터·MySQL 잠금/롤백·브라우저 bfcache·키보드 동작은 모의 테스트만으로 증명되지 않는다.

다른 AI 재검증 시 새 worktree만 사용하고 다음 범위부터 확인한다.
- 서버: ApplicationWithdrawalServiceTest, ApplicationWithdrawalApiTest,
  JobApplicationServiceTest, MyApplicationQueryServiceTest, WorkApplicantQueryServiceTest
- 프런트: farm-application-withdrawal-api/hook/screen/app.test.mjs,
  farm-app-history-api/hook/screens.test.mjs, farm-applicants-api/screen.test.mjs
- Vite 사용 시 FARM_TEST_VITE_CACHE_DIR를 이 worktree의 임시 경로로 지정해
  연결된 node_modules의 다른 작업 폴더 캐시를 갱신하지 않는다.

이 작업의 API를 확인하려면 새 서버 코드를 실행해야 한다. 실행 중인 이전 서버에는 새 경로가 없다.
시연 자료 준비나 서버 실행은 이번 작업에서 수행하지 않았다.
