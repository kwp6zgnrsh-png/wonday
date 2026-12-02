# CHANGE-05 날짜 전체 작업 취소 프런트 연결

## 작업 기준

- PR #90이 병합된 origin/main `ad06020`에서 `codex/farm-cancel-all` 생성.
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday`.
- 다른 worktree는 변경하지 않았다. 브랜치만 현재 worktree에서 전환했다.
- 기존 서버 CHANGE-05를 사용한다. 서버·DB·보험 API·마이그레이션은 변경하지 않는다.

## 화면과 처리 흐름

고용주 로그인 → 내 공고 → 공고 상세 → 날짜별 모집 현황 → 모집 마감 아래 구분된 '이 날짜 작업 전체 취소'.

1. App.tsx에서 고용주별 useFarmWorkCancelAll을 유지한다.
2. FarmEmployerPostingDetail.tsx가 날짜별 FarmWorkCancelAllPanel을 표시한다.
3. 버튼을 누르면 farmWorkCancelAllApi.ts가 현재 고용주를 전후 확인하며 preview를 조회한다.
4. 확인창에서 근무일·새 취소 대상·기존 취소·미선정 처리 수를 확인하고 사유를 입력한다.
5. '작업 전체 취소 확정'을 직접 눌렀을 때 UUID v4와 변경 불가능한 요청 스냅샷을 만들고 POST한다.
6. 성공 결과를 보관하고 같은 공고·날짜에서 query.refresh로 현재 상태·집계를 다시 조회한다.
7. 결과 미확정 또는 성공 건은 최초 키·본문으로 재확인한다. 현재 명단이나 사유로 바꾸지 않는다.

모집 마감은 확정 근무를 유지한다. 이 기능은 확정 근무까지 취소하므로 버튼·색상·확인창 설명을 구분한다.
팀원 화면·날짜 카드·지원자 조회·선정·조건 재확인 연결은 유지한다.

## API

브라우저 상대 경로:

- GET `/api/farm/job-postings/{postingId}/schedules/{scheduleId}/work-cancellations/preview`
- POST `/api/farm/job-postings/{postingId}/schedules/{scheduleId}/work-cancellations`

POST 헤더는 자동 발급 CSRF와 Idempotency-Key(UUID v4)다. 고용주 세션은 요청 전후 /me로 확인한다.
CSRF는 POST 직전 자동 조회하며 허용된 헤더 이름과 비어 있지 않은 값을 검사한다.

본문 예시:

~~~json
{
  "expectedTargetsVersion": "preview에서 받은 64자리 확인값",
  "reasonCode": "WEATHER",
  "weatherReasonCode": "RAIN",
  "reasonDetail": "강수로 해당 날짜 작업을 전체 취소합니다."
}
~~~

고용주·대상 목록·취소 시각·화면의 인원은 본문으로 보내지 않는다.
대상 ID·인원은 응답을 최초 요청과 대조하기 위한 메모리 스냅샷으로만 사용한다.
세션 쿠키는 same-origin, 캐시는 no-store, redirect는 error, 요청 제한은 20초다.

## 사유와 취소 제한

- 사유는 기본 선택 없이 기상(WEATHER)·농장 사정(FARM_CIRCUMSTANCES)·기타(OTHER) 중 직접 선택한다.
- 기상은 RAIN/WIND/HEAT/OTHER 필수. 다른 사유는 weatherReasonCode=null이다.
- 설명은 선택이다. 서버의 Character.isWhitespace 또는 Character.isSpaceChar와 같은 공백만 양 끝에서 제거한다.
- 빈 설명은 null, 정리 후 최대 500 유니코드 코드 포인트다. HTML maxlength의 UTF-16 길이로 제한하지 않는다.
- OPEN·PAUSED·CLOSED 모두 새 요청을 준비할 수 있다. REMOVED는 차단한다.
- 전원 이미 취소·확정자 없음·지원자 없음도 0명으로 처리할 수 있다.
- preview에서 조기 종료·완료가 있으면 확인창에 이유를 표시하고 확정을 차단한다.
- 시작 여부는 Date.now로 차단하지 않고 서버가 개인별 약정 시작 시각으로 최종 판단한다.
- 기존 취소의 사유·시각·버전과 과거 회차는 변경하지 않는다.

## 상태와 재처리

- 최초·동일 재요청 모두 HTTP 200. 모집 상태는 CLOSED다.
- 요청 당시 결과에 새 취소·기존 취소 유지·미선정 처리 수와 개별 변경 번호·버전·시각을 표시한다.
- 이미 받은 성공은 후속 조회 실패나 새 시도 실패 때문에 삭제하지 않는다.
- 명확한 최초 거절은 최신 명단·새 확인창·새 키로 다시 준비한다.
- 미확정 건은 새 요청을 차단하고 최초 사유·확인값·키·대상 스냅샷을 유지한다.
- 영수증 조회 뒤에만 발생하는 409 코드(WORK_CANCELLATION_TARGETS_CHANGED, RECRUITMENT_CANCELLED, SCHEDULE_NOT_CANCELLABLE, WORK_ALREADY_STARTED, WORK_ALREADY_FINISHED)는 해당 키의 미성공으로 확정하고 재확인 반복을 끝낸다.
- IDEMPOTENCY_KEY_CONFLICT·WORK_STATE_CONFLICT·인증 실패·전처리 실패·알 수 없는 오류는 이전 미확정을 임의로 해제하지 않는다. WORK_STATE_CONFLICT는 영수증 조회 전에도 발생할 수 있다.
- 성공 재확인은 현재 명단·시각·REMOVED 여부와 무관하게 최초 영수증을 반환하는 서버 계약을 사용한다.
- 요청 키·명단 확인값·사유·결과는 브라우저 저장소나 URL에 보관하지 않는다. 전체 새로고침 뒤 메모리 상태 복원은 이번 범위가 아니다.

## 계정·이탈·확인창

- blur·pagehide·문서 숨김에서 preview와 전처리를 취소하고 확인창을 닫는다.
- 전송 이력이 있으면 이탈 후 미확정으로 보존하며 복귀만으로 POST하지 않는다.
- 일시적인 포커스 확인 대기·500은 해당 변경 패널만 차단한다. 공고·날짜·지원자 진입은 유지한다.
- 로그아웃·다른 회원·401/403이 확인되면 고용주 상세 전체를 숨기고, 같은 회원 확인 뒤에만 보관 결과를 다시 보여준다.
- 기존 선정 요청과 지원자 상세를 일시적인 마감/전체 취소 확인만으로 언마운트하지 않는다.
- 모집 마감과 전체 취소는 farmEmployerModalOwners의 준비 잠금을 공유하므로 확인창을 동시에 열지 못한다.
- 두 기능의 busy를 합쳐 동시 변경을 차단한다.
- 배경 inert, Tab/Shift+Tab 순환, Escape 닫기를 적용한다. 선택·설명 입력도 순환 대상이다.
- 조회 중 호출 버튼을 유지·비활성화한다. 닫으면 버튼, 버튼이 사라졌다면 같은 날짜 패널로 포커스를 복원한다.

## 로컬 확인

농업 서버는 기존 개발 설정으로 별도 실행한다. 이 작업에서는 서버·DB를 실행하지 않았다.

~~~powershell
cd C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday\user-web
$env:FARM_API_TARGET = "http://127.0.0.1:8081"
npm.cmd run dev -- --port 5180
~~~

서버 포트는 실제 실행값으로 맞춘다. 브라우저에서 http://localhost:5180 을 연다.
데이터가 필요하면 기존 farm-demo `/demo/work-cancel-all`의 '새 전체 취소 시연 세트 준비'를 재사용할 수 있다.
프런트는 그 공고를 소유한 고용주로 로그인한다. 새 fixture나 운영 INSERT는 만들지 않았다.

## 검증 기록

- TypeScript 앱 noEmit 검사(incremental=false) 통과.
- 변경 관련 TypeScript/TSX 소스 7개 ESLint --no-cache 통과.
- 테스트·설치·빌드·실제 HTTP·DB·브라우저·통합 테스트는 실행하지 않았다.
- 후속 단위 검증 대상: 새 API·훅·패널, App 날짜별 연결, 기존 모집 마감·지원자·선정·인증 테스트.
- 공유 모달 잠금을 변경했으므로 마감/전체 취소 사이와 서로 다른 날짜의 준비·이탈·실패·포커스 복원을 함께 검증해야 한다.
- 새 훅도 포커스 복귀 시 /me를 확인한다. 기존 App 테스트의 고정 /me 횟수 검사는 실제 호출 수에 맞게 유지·보완해야 한다.

## PR #91 재인증 복구·재조회 포커스 보완 (재검증 전)

- App은 인증 훅이 /me 또는 로그인에서 새로 검증한 회원을 restoreVerifiedSession에 전달한다. 보관 항목의 sessionBlocked는 해당 고용주에 대해서만 해제한다.
- 회원 ID 재렌더만으로는 보관 결과를 복구하지 않는다. 실패한 확인·다른 회원·근로자 확인으로 이전 고용주 자료를 노출하지 않으며, 복구만으로 POST하지 않는다.
- useFarmEmployerJobs는 회원·화면 문맥을 재조회 attempt와 분리해 같은 문맥의 갱신 동안 이전 성공 자료를 유지한다. 날짜 패널과 포커스 대상 DOM이 제거되지 않아 성공 후 키보드 탐색을 이어갈 수 있다.
- 일시적 재조회 실패에는 오류와 이전 자료·취소 결과를 함께 표시한다. 회원·화면 변경, 인증/권한 오류, pagehide에는 이전 자료를 숨긴다.
- 기존 인증 훅의 refresh 계약은 변경하지 않는다. 전체 취소·공고 조회 훅과 App 회귀 테스트를 보완했다.
- 이번 수정 후 테스트는 실행하지 않았다. 기존 검증 보고서의 통과 수치는 이번 변경의 실행 결과가 아니다.
