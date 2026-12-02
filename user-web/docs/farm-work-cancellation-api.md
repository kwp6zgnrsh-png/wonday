# CHANGE-01·02 개인별 시작 전 취소 프런트 연결

## 작업 기준과 파일 흐름

- 기준: 최신 origin/main `ad06020`(PR #90 병합본).
- 브랜치: `codex/farm-work-cancellation`.
- 별도 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-work-cancellation\wonday`.
- 테스트 중인 날짜 전체 취소 worktree의 변경은 가져오거나 수정하지 않았다.
- 서버·DB·마이그레이션·보험 API·기존 시연 데이터는 변경하지 않는다.

App.tsx의 useFarmWorkCancellation → FarmEmployerPostingDetail → FarmApplicants의 지원자 상세 → FarmApplicantCancellation → farmWorkCancellationApi.cancelFarmWork → 기존 농업 서버 취소 API 순서다.

App에 요청 기록을 보관하므로 상세 재진입·재인증 때도 해당 회원·확정 근무의 성공/미확정 요청이 남는다. 전체 새로고침 후 메모리 복원은 이번 범위가 아니다.

## 화면

고용주 로그인 → 내 공고 → 공고 상세 → 해당 날짜 지원자 조회 → 선정 또는 전체 필터 → 지원자 상세 → 확정 당시 약정 조건 아래 '이 근로자 근무 취소'.

- 확정 근무가 없으면 취소 버튼을 표시하지 않는다.
- 완료·조기 종료는 불가 사유만 표시한다.
- 기존 취소는 사유·설명·시각을 읽기 전용으로 표시한다. 기록 조회를 위해 새 취소 POST를 만들지 않는다.
- 정상 확정 근무의 버튼을 누르면 현재 지원자 상세를 다시 조회한다. 동일한 확정 근무인지 확인하고 최신 약정을 확인창에 고정한다.
- 확인창에는 근로자·약정 근무일·시작/종료·약정 일급, 사유·기상 세부 사유·선택 설명을 표시한다. 현재 공고 조건으로 대체하지 않는다.
- 직접 '이 근로자 근무 취소 확정'을 눌러야 POST한다. 조회·확인창·재인증·복귀만으로 POST하지 않는다.
- 다른 근로자·모집 상태는 유지한다. 취소가 성공했다고 지원 상태를 NOT_SELECTED로 바꾸거나 모집을 재개하지 않는다.

## 요청과 사유

브라우저 경로:

~~~http
POST /api/farm/work-assignments/{assignmentId}/cancellation
Content-Type: application/json
X-CSRF-TOKEN: 자동 발급 값
~~~

~~~json
{
  "reasonCode": "WEATHER",
  "weatherReasonCode": "RAIN",
  "reasonDetail": "강수로 해당 근로자의 근무를 취소합니다."
}
~~~

- 요청 키·명단 확인값·조건 버전·고용주 ID·시각을 보내지 않는다. 개인별 취소는 근무 ID와 정규화한 내용으로 재처리한다.
- 사유는 WEATHER/FARM_CIRCUMSTANCES/OTHER이며 기본 선택 없이 직접 고른다.
- WEATHER에만 RAIN/WIND/HEAT/OTHER 세부 사유가 필수다. 다른 사유는 null이다.
- 설명은 서버의 Character.isWhitespace 또는 Character.isSpaceChar와 같은 양 끝 공백만 제거한다. 중간 공백·줄바꿈은 유지한다.
- 빈 값은 null, 정리 후 최대 500 유니코드 코드 포인트다. HTML maxlength의 UTF-16 길이로 제한하지 않는다.
- 응답 설명도 서버와 같은 정규화 기준으로 요청과 비교한다. 기존 기록이 바깥 공백을 보존해 반환하더라도 동일한 내용이면 허용하고 반환된 기록은 그대로 표시한다.
- 현재 모집 상태가 OPEN/PAUSED/CLOSED인지로 제한하지 않는다. 단말 Date.now로 시작 여부를 결정하지 않고 서버가 약정 시작으로 최종 판단한다.

## 요청 보호와 응답

- same-origin 세션 쿠키·no-store·redirect:error·20초 제한·AbortSignal 사용.
- 요청 전후 /me로 같은 고용주인지 확인하고, POST 직전 CSRF 조회·허용 헤더 이름/값 검사·세션 재확인을 한다.
- 취소 본문은 세 개 사유 필드만 전송한다. 공고·일정·지원 ID는 클라이언트의 결과 분리용 문맥이며 본문에 넣지 않는다.
- 최초와 같은 내용의 재요청 모두 HTTP 200이다.
- 근무 ID·변경 유형·변경 ID·사유·버전 문자열·오프셋 시각을 검사한다. 사유 보완 후 기록도 반환할 수 있어 updatedAt을 최초 시각과 같다고 강제하지 않는다.
- 잘못된 성공 응답, 5xx, 전송 후 통신 실패는 결과 미확정으로 취급한다.

## 성공·미확정·409

- 성공 후 같은 지원자 상세에 머무르며 개인 취소 결과와 사유·시각·버전을 표시한다.
- 지원자 상세·명단·고용주 공고 집계를 갱신한다. 보조 조회가 실패해도 요청 당시 취소 결과는 별도 구역에서 유지한다.
- 보조 조회 중에는 이전 지원자 개인정보를 캐시해 다시 표시하지 않는다. 보관한 해당 요청 결과만 확인할 수 있다.
- 미확정에서는 새로운 사유/본문으로 제출하지 못하고 최초 정규화 사유·설명을 고정해 재확인한다.
- 재확인의 /me·CSRF 실패, 401/403, WORK_STATE_CONFLICT 등은 이전 미확정을 임의로 해제하지 않는다.
- 근무·변경을 잠가 판단한 WORK_ALREADY_STARTED/WORK_ALREADY_EARLY_ENDED/WORK_ALREADY_COMPLETED/CANCELLATION_REASON_CONFLICT 응답은 현재 저장 상태가 확정됐으므로 미확정을 해제하고 최신 상세 조회를 안내한다.
- 이미 받은 성공은 이후 재확인 실패로 삭제하지 않는다. 최신 사유와 다른 CANCELLATION_REASON_CONFLICT에서도 과거 성공과 최신 기록을 구분한다.
- 명확한 최초 실패 후 다시 준비할 때도 최신 상세를 먼저 GET하고 새 확인창을 거친다. 인증 복구만으로 이전 POST를 자동 재전송하지 않는다.
- 후속 사유 수정은 CHANGE-04 화면 범위다. 취소 POST로 덮어쓰지 않는다.

## 계정·이탈·포커스

- 요청 이력은 회원 ID·근무 ID로 분리한다.
- blur/pagehide/문서 숨김에서 전처리·요청을 중단하고, 전송 이력이 있으면 미확정으로 보존한다. 늦은 응답은 무시한다.
- 포커스 복귀에는 세션만 확인하며 POST하지 않는다. 일시적인 세션 확인 대기·500은 취소 패널만 차단한다.
- 계정 변경·401/403이 확인되면 고용주 상세 전체를 숨긴다. 확인된 차단은 뒤이은 일시적 실패로 해제하지 않는다.
- 같은 고용주 확인 후에만 보관 결과와 동일 요청 확인 경로를 복구한다.
- 개인별 취소의 일시적인 포커스 확인만으로 기존 선정 화면을 언마운트하지 않는다.
- 취소 중에는 선정 조작을 비활성화한다. 기존 연락처 권한·이탈 시 전체 번호 삭제는 유지한다.
- 확인창은 배경 inert, 입력 포함 Tab/Shift+Tab 순환, Escape·배경 클릭·돌아가기로 닫기를 지원한다.
- 최신 상세 조회 중 호출 버튼을 유지·비활성화하고, 닫으면 호출 버튼 또는 같은 취소 패널로 포커스를 복원한다.

## 로컬 실행

기존 개발용 농업 서버를 별도로 실행한다. 이 작업에서는 서버·실제 DB·시연 준비를 실행하지 않았다.
새 worktree의 node_modules는 기존 설치 경로를 읽는 junction이며 패키지를 설치하지 않았다.

~~~powershell
cd C:\Users\HCB\.codex\worktrees\farm-work-cancellation\wonday\user-web
$env:FARM_API_TARGET = "http://127.0.0.1:8081"
npm.cmd run dev -- --port 5181
~~~

브라우저 주소는 http://localhost:5181 이다. 농업 서버 포트는 실제 실행값으로 맞춘다.
자료가 필요하면 기존 farm-demo `/demo/work-cancellation` 준비 기능을 재사용할 수 있다. 프런트는 해당 공고를 소유한 고용주로 로그인한다.

## 확인 범위와 후속 검증

- TypeScript 앱 noEmit 검사(incremental=false) 통과. 변경 관련 TS/TSX 소스 6개 ESLint --no-cache 통과. git diff --check 통과.
- 테스트·빌드·서버·DB·실제 브라우저는 실행하지 않았다.
- 다음 단위 검증에서 새 API·훅·취소 패널과 App 상세 연결을 검증한다.
- 최초/동일 재요청 200, 다른 내용 409, 시작/조기 종료/완료 거절, 기상 사유·500 코드 포인트, CSRF 헤더를 포함한다.
- 미확정 → 전처리 실패 → 동일 내용 재확인, 재인증 후 복구, 계정 변경 시 이전 기록 숨김, 성공 후 보조 조회 실패를 포함한다.
- 기존 지원자·선정·모집 마감·로그인 App 영향 범위를 검증한다. 새 훅의 초기/복귀 /me GET을 모의하고 역할·정보 보호 기대값은 유지한다.
- Vite 테스트를 실행할 때는 FARM_TEST_VITE_CACHE_DIR를 이 worktree 내부 .vite 하위 절대 경로로 지정해 연결 대상 node_modules의 캐시에 쓰지 않는다.
