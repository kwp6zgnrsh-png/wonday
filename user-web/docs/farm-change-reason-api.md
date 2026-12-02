# CHANGE-04 변경 결과 조회·사유 보완 프런트 연결

## 작업 기준

- 폴더: `C:\Users\HCB\.codex\worktrees\farm-change-reason\wonday`
- 브랜치: `codex/farm-change-reason`
- 기준 main: `ef3d3a2` (PR #91 병합).
- 이 기준에는 개인별 취소·조기 종료 프런트가 아직 없다. 해당 PR 병합 시 App·지원자 상세의 양쪽 연결을 유지해야 한다.
- 다른 worktree의 변경은 복사·수정하지 않았다. 서버·DB·보험 API·마이그레이션 변경은 없다.

## 파일 흐름

App의 `useFarmChangeReason` → 고용주 `FarmEmployerPostingDetail` / `FarmApplicants`,
근로자 `FarmApplicationHistory` → 공통 `FarmChangeReasonPanel` → `farmChangeReasonApi` → 기존 농업 API.

요청·마지막 성공은 App 메모리에서 회원·역할·확정 근무별로 분리한다. 전체 새로고침 시에는 GET으로 최신 기록을 조회한다.
브라우저 저장소·URL·로그에 사유·본문·CSRF를 저장하지 않는다.

## 화면

- 고용주: 내 공고 → 날짜별 지원자 조회 → 전체/선정 필터 → 지원자 상세 → 확정 당시 약정 조건 아래 변경 결과.
- 근로자: 내 근무/MY → 내 지원 상세 → 확정 근무 아래 변경 결과. 조회만 제공한다.
- 변경 기록이 있는 확정 근무만 패널을 표시한다. 날짜 전체 취소의 개별 근무 기록도 동일하게 조회·보완한다.
- 최신 기록 확인: 전용 GET으로 사유·변경 번호·문자열 버전·발생 시각·최초 기록·마지막 수정 시각을 조회한다.
- 사유 보완: 버튼 클릭 시 다시 GET한 최신 버전을 기준으로 입력창을 연다. 기한 제한이나 근무 시작 여부의 단말 판단은 없다.
- 사유 WEATHER/FARM_CIRCUMSTANCES/OTHER, 기상 세부 RAIN/WIND/HEAT/OTHER, 설명 선택·최대 500 코드 포인트.
- 설명을 비우면 삭제한다. 비기상 사유는 세부 사유를 null로 전송한다. 서버와 동일한 양 끝 공백만 정리하며 FEFF·중간 공백은 유지한다.
- 변경 유형·실제 발생 시각·최초 기록·약정은 읽기 전용이다. 약정 시간대의 서버 날짜·오프셋·소수초를 그대로 표시한다.
- 배경 inert·Tab 순환·Escape 닫기를 제공한다. 저장 성공·닫기 후 연결된 호출 버튼이 활성 상태이면 그 버튼으로 포커스를 복원하고, 호출 버튼을 쓸 수 없을 때만 같은 패널을 사용한다.
- 같은 상세의 재조회는 패널과 호출 버튼 DOM을 유지한다. 이후 사용자가 이동한 포커스를 빼앗지 않으며, 나중의 재진입에 적용될 포커스 예약은 남기지 않는다.

## API

GET `/api/farm/work-assignments/{assignmentId}/change`

PUT `/api/farm/work-assignments/{assignmentId}/change/reason`

```json
{
  "expectedSourceVersion": "3",
  "reasonCode": "WEATHER",
  "weatherReasonCode": "WIND",
  "reasonDetail": "현장 확인 결과 강풍으로 중단"
}
```

- 현재 `sourceVersion`을 문자열로 보내며 일정 `termsVersion`과 구분한다. 요청 키는 사용하지 않는다.
- same-origin 세션·no-store·redirect:error·20초 제한·AbortSignal을 적용한다.
- GET은 요청 전후 /me로 동일 회원·역할을 검사한다.
- PUT은 /me → CSRF(허용 헤더 이름·비어 있지 않은 값 검사) → /me → PUT → /me 순서다.
- 성공 구조와 ID·버전·사유·약정·최초 시각을 검증한다. 서버 시각을 밀리초로 잘라 동등성을 판단하지 않는다.
- 실제 변경은 200과 다음 버전, 같은 내용은 200과 기존 버전·수정일시 유지로 안내한다.
- 성공 후 지원자 상세·목록·공고 집계를 재조회한다. 마지막 API 성공은 후속 조회/새 저장 실패와 독립적으로 보관한다.

## 충돌·미확정·재인증

### PR #99 보완 (재검증 전)

- 비교 필요 상태(needsComparison)는 마지막 HTTP 오류와 별도로 보관한다. 409·403 뒤 비교 GET의 500·통신 실패는 이 상태를 해제하지 않는다.
- 편집기에서도 비교 시작 시 저장을 차단한다. 최신 GET이 성공해 편집 기준을 갱신한 뒤에만 저장할 수 있다. 조회 실패 뒤에도 작성 내용과 비교 버튼은 유지한다.
- 제출한 본문은 원장에 복구 초안(draft)으로 별도 보관한다. 미확정 재확인의 버전 충돌이나 최신 GET의 버전 증가로 미확정이 해제돼도 초안은 삭제하지 않는다.
- 다시 사유 보완을 열면 최신 GET 결과는 비교 기준으로, 최초 제출 내용은 사유·기상 세부 사유·설명 입력값으로 복구한다. 사용자가 직접 저장할 때만 최신 버전을 붙여 PUT한다.
- 성공이 확인되거나 최신 GET에서 제출 내용 반영을 확인하면 해당 복구 초안을 정리한다. 이전 성공 이력은 독립적으로 유지한다.
- 초안도 회원·역할·근무별로 분리하고, 차단 중에는 표시·복구하지 않는다. 브라우저 저장소·URL에 보관하지 않는다.
- 이번 수정의 테스트는 작성·정적 검사만 수행하며 실행형 재검증은 후속으로 남긴다.

- 409 WORK_CHANGE_VERSION_CONFLICT / WORK_STATE_CONFLICT: 자동 덮어쓰기·재전송을 하지 않는다. 작성 내용을 남기고 최신 기록과 비교한 뒤 새 버전에 명시적으로 저장한다.
- 범위 소진은 담당자 문의 안내, 404는 새 기록을 만들지 않고 상세 확인 안내다.
- PUT 401·명시적인 역할 거절 403·다른 회원 확인은 재인증 후 최신 GET·새 입력창을 거친다. 재인증만으로 PUT하지 않는다.
- 기본 PUT 403은 후속 /me에서 같은 고용주가 확인되면 입력창·작성 내용을 유지한다. 최신 기록과 비교한 뒤 새 CSRF로 명시적으로 저장한다. 선행 미확정과 마지막 성공은 보존한다.
- 전송 후 통신 실패·5xx·불명확한 200·후속 세션 실패는 결과 미확정이다. 새로운 내용 저장을 차단한다.
- 우선 최신 GET으로 확인한다. 제출 내용과 같으면 “최신 기록에 입력 내용이 반영되어 있어요”로 안내하며 특정 요청의 성공이라고 단정하지 않는다.
- 내용이 다르지만 현재 버전이 요청 버전보다 증가했으면, 지연된 구버전 PUT도 저장될 수 없으므로 최신 내용 확인 후 새 저장을 허용한다.
- 내용이 다르고 버전도 그대로라면 지연된 PUT 가능성이 있어 미확정을 유지한다. 사용자가 선택한 “같은 요청으로 저장 결과 확인”만 최초 버전·본문으로 PUT하며 자동 전송하지 않는다.
- 그 재확인의 전처리·인증 실패는 최초 미확정을 해제하지 않는다. 해당 PUT의 버전 충돌은 구버전 저장 불가를 확인하므로 최신 GET으로 진행한다.
- 다른 회원·권한 변경·인증 거절 확인 시 결과·본문을 숨긴다. 기본 PUT 403만으로 계정 변경을 단정하지 않는다. 같은 회원·역할의 새 GET 전후 세션 확인을 통과한 후에만 해당 범위의 이력을 표시한다.
- blur/pagehide/숨김에서 입력창과 자료를 숨기고 전처리를 중단한다. 이미 전송했으면 미확정을 보존하며 늦은 응답은 무시한다. 복귀는 GET만 수행한다.

## 검증

이번 구현에서는 테스트·빌드·실제 서버·DB·카카오·보험 API를 실행하지 않는다.
기존 설치를 node_modules junction으로 연결하며 패키지를 설치하지 않는다.
TypeScript 앱 noEmit 검사와 관련 소스 7개 ESLint --no-cache는 통과했다. 실행형 회귀 테스트는 후속 검증으로 남긴다.

타입/정적 검사:

```powershell
node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false
node node_modules/eslint/bin/eslint.js src/farmChangeReasonApi.ts src/useFarmChangeReason.ts src/FarmChangeReasonPanel.tsx src/App.tsx src/FarmApplicants.tsx src/FarmEmployerPostingDetail.tsx src/FarmApplicationHistory.tsx --no-cache
```

후속 단위 테스트 대상: API·훅·공통 화면·App의 고용주/근로자 연결.
현재 버전의 같은 내용 200·오래된 버전의 같은 내용 409·설명 삭제·문자열 버전 정밀도·최초 시각 보존을 포함한다.
이전 성공 후 새 버전 저장 실패·전처리 재실패·같은 회원 복구·다른 회원 숨김·페이지 복원·성공 후 재조회 포커스도 검증한다.
Vite 캐시는 이 worktree 내부 `user-web/.vite/change-reason-verification`을 사용하고, 다른 설치의 캐시를 수정하지 않는다.
