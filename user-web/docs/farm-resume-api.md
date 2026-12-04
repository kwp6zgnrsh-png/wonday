# 본인 이력서 조회·저장

작업 폴더: C:/Users/HCB/.codex/worktrees/farm-resume/wonday
브랜치: codex/farm-resume
기반 main: d7f600bef136b0aeefc69c36abb0e594a0c9556d

## 범위와 화면
근로자 MY의 기존 이력서·경력 카드와 폼 배치를 유지한다. 서버 최신 기록을 표시하며 이력서 수정으로 작성한다. 자기소개·농작업 경험은 각각 800 UTF-16 코드 단위(기존 textarea maxLength와 동일), 빈 문자열 허용이다. 줄바꿈·내용을 임의로 바꾸지 않는다. 차량은 예(OWNED)·아니오(NOT_OWNED)·미입력(null)이다.
고용주 조회·지원 첨부·지원 당시 사본·고용주 목록과 검색 공개는 포함하지 않는다. 이름·전화번호·신분정보·첨부파일을 새 본문에 넣지 않는다.
기존 onday-farm-resume 브라우저 자료는 읽거나 자동 이관·삭제·덮어쓰지 않는다. 새 기능의 내용·초안·요청·결과·CSRF는 메모리에만 둔다.

## API
브라우저 GET /api/farm/me/resume → 서버 GET /api/me/resume
브라우저 PUT /api/farm/me/resume → 서버 PUT /api/me/resume
본인 ID는 로그인 세션에서 가져오며 WORKER 및 DB 현재 역할을 다시 검사한다. 응답은 Cache-Control: no-store다. 기존 CSRF 보호를 유지한다.

미등록 응답:
{ "registered": false, "summary": "", "experience": "", "vehicleOwnership": null, "version": 0, "updatedAt": null }
PUT 본문:
{ "expectedVersion": 0, "summary": "", "experience": "", "vehicleOwnership": null }
저장 응답:
{ "registered": true, "summary": "", "experience": "", "vehicleOwnership": null, "version": 1, "updatedAt": "2026-12-03T00:00:00Z" }

회원 행을 잠가 최초 INSERT까지 직렬화하고 이력서 전용 버전을 비교한다. 같은 버전·같은 내용의 PUT은 no-op, 바로 전 버전·현재와 동일 내용의 재요청은 기존 결과를 반환한다. 다른 버전·내용은 409 RESUME_VERSION_CONFLICT다. 오래된 버전의 내용이 우연히 같아도 바로 전 요청이 아니면 재확인 성공으로 만들지 않는다. 저장·실패는 트랜잭션 단위다. 요청 키나 영구 영수증은 추가하지 않으며 최초 요청의 영수증 조회 API라고 표시하지 않는다.

## 초안·복구·세션
- /me → CSRF → /me → PUT → /me. GET도 전후 /me로 회원을 검사한다.
- 최초 요청의 버전·본문을 메모리에 고정하며 동일 재확인은 CSRF만 다시 얻는다.
- 응답 유실·5xx·잘못된 200·저장 뒤 세션 확인 실패는 미확정이다. 새 저장은 잠그고 같은 내용 재확인 또는 최신 비교를 제공한다.
- 재확인 전처리 실패·인증 실패만으로 선행 미확정을 없애지 않는다.
- GET에서 버전 증가·동일 내용 반영을 확인해도 최초 PUT 성공 응답을 받은 것으로 만들지 않는다. 현재 반영 확인과 이전 성공 응답은 별도로 표시한다.
- GET에서 다른 최신 버전을 확인하면 최초 초안을 보존하고 사용자 비교·새 확인 후에만 최신 버전으로 새 저장한다.
- 409·일반 403 후 최신 비교 GET 실패는 비교 필요·초안·저장 잠금을 유지한다. 성공한 최신 조회 뒤 체크박스로 새 기준과 내용을 확인해야 저장한다.
- 조회 중 바꾼 초안은 늦은 GET이 덮어쓰지 않는다. 이전 성공과 별개 새 미확정은 따로 보관한다.
- 창 포커스 이동은 진행 PUT을 끊지 않는다. 문서 숨김·pagehide·실제 MY 이탈·계정 변경은 전처리/요청을 중단하고 전송됐을 수 있으면 미확정을 보존한다.
- 회원 재검증 중에는 내용·초안을 숨긴다. 확인된 계정 변경은 이전 내용과 늦은 응답을 차단한다. 같은 회원 복구는 자동 PUT하지 않는다.
- 입력창 닫기는 저장을 취소하지 못했을 수 있으므로 이미 전송한 건은 미확정으로 남긴다. 초안은 같은 회원의 현재 App 메모리에 보존하고 새로고침 시 메모리 자료는 사라진다.

## 파일 흐름
ResumeApi → ResumeService → MemberRepository/WorkerResumeRepository → worker_resume
App → useFarmResume → farmResumeApi
FarmProfileJobs → FarmServerResume (기존 카드·폼 스타일 사용)

## V21·배포 순서
V21__add_worker_resume.sql은 worker_resume 테이블 하나만 추가한다. 기존 회원·공고·지원·약정·브라우저 자료를 이관하거나 UPDATE하지 않는다.
병렬 작업의 찜 V19·지원 취소 V20과 충돌하지 않도록 V21을 썼다. 배포 전에 V18 → V19 → V20 → V21 순서를 맞춘다. V21을 먼저 적용하고 낮은 신규 버전을 나중에 넣지 않는다. 적용 완료된 마이그레이션을 수정하지 않는다.
PR #133이 병합된 main e8aa46f를 통합한 현재 체크아웃은 V1~V21 총 21개이며 V3 업그레이드 추가 18개다. FlywayMigrationTests의 전체 버전 목록에 V20·V21을 모두 포함하고, V20 지원 취소 사유 검사와 V21 이력서 스키마·빈 테이블 검사를 보존했다. V19에서 V20→V21 두 개가 순서대로 적용되는 통합 테스트 소스도 추가했다. 실제 DB·Flyway 및 테스트는 이번 통합 작업에서 실행하지 않았다.

## 검증 인계
단위 테스트는 실행하지 않았다. ResumeServiceTest·ResumeApiTest와 farm-resume-api·hook·screen·app 테스트 소스를 추가했다. 실제 DB·Security/CSRF 필터·MySQL 경합·Flyway·브라우저·통합 테스트는 미검증이다.
새 API가 근로자 MY에 진입할 때 요청되므로 관련 기존 App 테스트에는 본인 이력서 GET 모의 응답과 인증 조회 횟수 보완이 필요할 수 있다. 기존 보안·역할 격리 기대값을 약화하지 않는다.
node_modules는 기존 설치를 읽는 junction이다. Vite 테스트는 FARM_TEST_VITE_CACHE_DIR를 이 worktree 임시 경로로, FARM_TEST_VITE_CONFIG_LOADER=runner로 지정하고 공유 .vite/.vite-temp를 쓰지 않는다. 의존성을 설치·변경하지 않았다.
