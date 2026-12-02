# WORK-05 일반 모집 마감 프런트 연결

## 작업 위치

- worktree: C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday
- 브랜치: codex/farm-recruitment-close
- 기준: origin/main 6d02286 (PR #89 병합)
- 조건 재확인 worktree·서버·DB·보험 기능은 수정하지 않는다.

## 처리 경로

App.tsx → useFarmRecruitmentClose.ts → FarmEmployerPostingDetail.tsx의 날짜별 모집 현황 → FarmRecruitmentClosePanel.tsx → farmRecruitmentCloseApi.ts → 기존 RecruitmentCloseApi.

App에 요청 기록을 두어 상세·탭 이동이나 재인증으로 같은 요청을 잊지 않는다. 기록은 고용주·공고·일정별이며 App 수명 동안 메모리에만 보관한다. 전체 새로고침 이후 요청 키 복원은 제공하지 않는다.

## 화면 흐름

1. 고용주 로그인 → 내 공고 → 공고 카드 → 날짜별 모집 현황.
2. 각 날짜의 '이 날짜 지원자 조회' 아래에 '모집 마감'을 제공한다.
3. 버튼을 누르면 서버 preview를 조회하고, 유지할 확정 인원과 미선정 처리할 현재 회차 대기 인원을 확인창에 표시한다. 명단 확인값과 UUID v4 키는 자동 준비한다.
4. 확인창을 열거나 '돌아가기'·배경·Escape로 닫는 동작은 POST하지 않는다.
5. '모집 마감 확정'을 명시적으로 누르면 마감한다. 확정 근무는 유지하고 대기 지원만 RECRUITMENT_CLOSED 사유로 미선정 처리한다.
6. 성공 후 내 공고 조회를 갱신해 날짜 상태·공고·홈 집계를 반영한다. 요청 결과에 마감 이력 번호·최초 마감 시각·확정 유지·이번 요청의 미선정 인원을 표시한다.
7. '같은 요청으로 마감 결과 확인'은 최초 키·본문으로 POST하며, 서버가 보관한 최초 결과를 확인한다. 재개·모집 취소 후에도 이 경로가 새 마감을 만들지는 않는다.
8. TARGETS_CHANGED 등 409는 최신 명단으로 다시 준비한다. 새 preview·새 키·새 확인창을 거쳐야 새 POST가 가능하다.
9. 통신 오류·5xx·응답 불일치·성공 후 세션 확인 실패는 결과 미확정이다. 새 키 준비를 막고 같은 키·본문으로만 명시적으로 확인한다. 재확인의 /me·CSRF 실패나 409로 선행 미확정을 지우지 않는다.
10. 최초 POST 401/403은 로그인 확인 후 최신 명단으로 새로 준비한다. 이전 성공·미확정의 재확인 실패는 그 이력을 유지한다.

## 상태와 보존

- OPEN·PAUSED는 정원 미달·지원자 0명·시작 이후에도 마감할 수 있다. 브라우저 시각으로 시작 여부를 제한하지 않는다.
- 이미 CLOSED이면 '마감 상태 확인'에서 확인창을 거쳐 기존 상태를 확인한다. 새 이력·미선정 처리를 만들지 않는다.
- REMOVED는 새 마감 버튼을 비활성화한다. 보관된 요청의 같은 키 재확인은 유지한다.
- 마지막 성공 결과와 현재 요청 결과를 분리한다. 새 시도가 실패해도 과거 마감 결과는 요청 당시 기록으로 보존하며 현재 모집 상태와 구분한다.
- 탭 숨김·blur·pagehide와 상세 이탈은 전처리를 중단한다. 이미 전송한 쓰기는 롤백됐다고 간주하지 않는다.
- 화면 복귀는 /me로 동일 고용주를 확인한 뒤 표시한다. 인증 변경을 감지하면 공고 상세·확인창·성공 결과를 숨긴다. 다른 회원에게 이전 요청 기록을 전달하지 않는다.
- preview의 지원자 식별값은 응답 무결성 확인에만 사용한다. 이름·전체 연락처를 추가 조회하지 않는다.

## 요청 계약

브라우저 경로:
- GET /api/farm/job-postings/{postingId}/schedules/{scheduleId}/recruitment-close/preview
- POST /api/farm/job-postings/{postingId}/schedules/{scheduleId}/recruitment-close

쓰기 순서:
/me → CSRF 조회·허용 헤더 검사 → /me → POST → /me.

POST 헤더:
- Idempotency-Key: 자동 생성한 UUID v4
- CSRF 응답의 허용된 X-CSRF-TOKEN 또는 X-XSRF-TOKEN
- Content-Type: application/json

본문은 expectedTargetsVersion 하나뿐이다. 고용주 ID·인원·현재 상태·마감 시각은 전송하지 않는다. same-origin·no-store·redirect:error·20초 제한·AbortSignal을 사용한다.

응답의 공고·일정·상태·명단 해시·대상 중복·인원 합계·마감 이력/시각의 null 쌍을 확인한다. 재요청도 현재 화면 집계가 아닌 최초 요청 스냅샷에 대조한다.

## 실행과 기존 시연 데이터

농업 서버는 기존 개발 실행 설정을 사용한다. 이 작업에서 서버를 실행하거나 .env·토큰·비밀번호를 복사하지 않았다.

PowerShell:

~~~powershell
cd C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday\user-web
$env:FARM_API_TARGET = "http://127.0.0.1:8081"
npm.cmd run dev -- --port 5180
~~~

서버 포트는 실제 실행값으로 바꾼다. 의존성은 기존 설치를 연결해 사용하며 재설치하지 않았다.

데이터가 없다면 기존 farm-demo의 /demo/recruitment-close를 재사용할 수 있다. 고용주로 로그인하고 '새 모집 마감 시연 세트 준비'를 누르면 NORMAL·TARGET_CHANGED·EMPTY·ALL_CANCELLED·STARTED 사례가 준비된다. 프런트는 그 공고의 소유 고용주로 로그인해 같은 공고와 날짜를 연다. 준비 자체는 마감하지 않는다. 이 작업에서는 준비 버튼이나 DB를 실행하지 않았다.

- NORMAL: 새 프런트 확인창에서 확정 2명 유지·대기 1명 미선정 확인 → 확정 → 결과와 집계 확인 → 같은 요청 재확인에서 이력/시각 유지 확인.
- TARGET_CHANGED: 프런트 확인창을 연 뒤 demo의 같은 날짜에서 '시연 대기자 1명 추가' 또는 '시연 근로자 새로 선정' → 프런트 확정 → TARGETS_CHANGED 409 → 최신 명단으로 새 확인창.
- EMPTY: 0명도 마감 가능.
- ALL_CANCELLED: 기존 취소 유지, 새 미선정 처리 0명.
- STARTED: 이미 시작했어도 확정 근무를 유지하며 모집 마감 가능.

## 확인 결과와 후속 검증

### D-1 포커스 이동의 선정 회귀 수정

- 모집 마감의 blur·focus 세션 확인 중에는 이미 열린 지원자 상세를 유지한다. 이 확인만으로 선정 컴포넌트를 언마운트하거나 진행 중인 선정 요청을 중단하지 않는다.
- 로그아웃·다른 회원·인증 거절이 확인되면 상세 전체를 숨긴다. 이후 포커스 이동이나 일시적인 조회 실패로 숨김을 해제하지 않고, 같은 고용주 확인이 성공한 뒤 복구한다.
- 기존 D-1 재현 2건을 회귀 검사로 유지·보강하고, focus 확인 대기/일시적 500 중 선정 유지와 다른 고용주/로그아웃 후 정보 숨김·동일 고용주 복구를 추가했다.
- 이번 D-1 수정 후 테스트·컴파일·타입 검사·실제 브라우저 검증은 실행하지 않았다. 아래 정적 검사 결과와 기존 독립 검증 기록은 수정 전 결과이며, 수정 후 통과 결과를 뜻하지 않는다.

- user-web 전체 앱 TypeScript noEmit 검사 통과(incremental=false).
- 변경 소스 5개 ESLint --no-cache 통과.
- git diff --check 통과.
- 단위 테스트·통합 테스트·실제 HTTP·DB·시연·브라우저는 실행하지 않았다. 테스트 통과 결과로 표현하지 않는다.
- 후속 단위 검증: API의 응답/CSRF/키/명단 해시/세션/시간 제한, 훅의 중복·같은 키 재처리·선행 미확정·과거 성공·계정 분리·pagehide 복구, 패널 확인창/409/0명/CLOSED/REMOVED, 기존 고용주 상세와 App·로그인/선정 영향 범위.
