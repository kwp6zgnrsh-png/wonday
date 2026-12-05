# 검색 지역 확인·보완 창 Alt+Tab 초안 유지 재검증 보고서 (2026-12-05)

## 결론: 테스트를 실행하지 않았다

- 이 worktree에는 테스트 의존성(`vite`, `react`, `react-dom`, `jsdom`)이 전혀 없다.
  - `user-web/node_modules`가 없다.
  - Node가 위쪽 폴더로 올라가며 찾는 경로(`wonday/`, worktree 상위, 사용자 홈)에도 `node_modules`가 없다.
  - 근거는 `logs/dependency-check.log`에 있다.
- 실행하려면 의존성 설치나 다른 worktree로의 연결(junction) 생성이 필요하다. 둘 다 이번 요청에서 금지됐다. 그래서 요청서의 "격리할 수 없다면 실행하지 말고 이유를 보고" 조건에 따라 두 테스트 파일 모두 실행하지 않았다.
- 실행 결과
  - 테스트 실행 0건
  - 통과·실패·취소·건너뜀 집계 없음
  - 종료 코드 없음
- 아래 내용은 모두 **코드와 테스트를 읽기만 한 정적 검토**다. 어느 항목도 "통과"로 판정하지 않는다.
- 정적 검토에서 확실한 결함은 찾지 못했다. 다만 실행 확인이 필요한 관찰 사항이 있다.

## 작업 대상

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-region-editor-focus\wonday` |
| 브랜치 | `codex/farm-region-editor-focus` (요청과 일치, 전환하지 않음) |
| HEAD | `009a3ee92c41bc44f5160f3d14a71af2ae81f110` |
| 병합 진행 상태 | 없음 (`MERGE_HEAD` 없음) |
| 스테이징 | 0 |
| 미커밋 수정 | `useFarmPostingRegion.ts`(+11/−7), `FarmPostingRegionPanel.tsx`(+41/−23), `farm-job-server-search-hook.test.mjs`(+25/−2), `farm-job-server-search-screen.test.mjs`(+49/−1) |
| 추적 안 됨 | `user-web/docs/farm-region-editor-focus.md` |

Git 확인은 `GIT_OPTIONAL_LOCKS=0`으로 읽기 전용 실행했다.

## 실행하지 않은 명령

```
cd user-web
FARM_TEST_VITE_CACHE_DIR=<이 worktree 내부 임시 경로> FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/farm-job-server-search-hook.test.mjs
FARM_TEST_VITE_CACHE_DIR=<이 worktree 내부 임시 경로> FARM_TEST_VITE_CONFIG_LOADER=runner node --test tests/farm-job-server-search-screen.test.mjs
```

- 캐시 격리 자체는 가능하다. `tests/farm-login-support.mjs`의 131~140행이 두 환경 변수를 지원한다.
- 막힌 이유는 캐시가 아니라 의존성이 아예 없다는 점이다.
- 실행에 필요한 조치는 다음 중 하나이며, 결정은 사용자 몫이다.
  - 이 worktree의 `user-web`에 의존성을 설치한다.
  - 공유 `node_modules`를 연결하도록 허용한다.
    - 이 경우에도 `FARM_TEST_VITE_CACHE_DIR`과 `runner`로 캐시를 격리할 수 있다.

## 정적 검토 결과 (실행 확인 아님)

### 소스 변경 요약

- **훅(`useFarmPostingRegion.ts`)**
  - `foreground` 참조를 추가했다.
  - `blur`를 `pause`로 분리했다. `pause`는 세션 확인을 중단하고 `cancel(undefined, true)`로 읽기 요청만 취소한다.
    - 22~27행의 `readOnly`는 `task.write`가 아닌 요청만 취소한다.
  - `pagehide`·탭 숨김·언마운트는 기존 `hide`·`cancel()`로 모든 요청을 중단한다.
  - `restoreVerifiedSession`과 `active()`는 `foreground`가 거짓이면 숨김을 해제하지 않는다.
  - `show`는 `foreground`가 거짓이면 세션 확인을 시작하지 않는다.
- **패널(`FarmPostingRegionPanel.tsx`)**
  - `away` 상태를 추가했다.
  - `pause`의 동작은 다음과 같다.
    - 준비·비교 GET 순번을 무효화하고 `cancelRead`를 호출한다.
    - 확인 체크를 해제하고, 확인 단계를 편집 단계로 되돌린다.
    - 편집 모드가 없을 때만 모달 소유권을 해제한다.
  - 모달은 다음 조건을 모두 만족할 때만 표시된다.
    - `!away && actions.ready`
    - `baseScope === identity`
  - 모달 효과(inert·포커스 트랩)도 `away`이면 정리된다.
  - `actions.ready` 변경으로 닫던 기존 동작을 없앴다. 대신 `sessionError.sessionChanged`일 때 `close()`한다.
  - 회원·공고가 바뀌면 `close`가 바뀐다. 그 결과 `useLayoutEffect` 정리 함수로 닫히고, `baseScope`가 일치하지 않아 표시도 막힌다.

### 중점 항목별 정적 판단

| 항목 | 판단 근거 | 판정 |
|---|---|---|
| blur 후 시·도·시·군·구 보관, 같은 고용주 확인 후 복원 | `pause`는 `choice`·`base`를 지우지 않고, 모달은 `actions.ready` 복귀 후 다시 표시된다. 화면 테스트 "창 전환은 지역 선택을 보관하고…"가 이를 단언한다 | 미실행 |
| 확인 체크 해제, 재확인 전 저장 불가 | `pause`에서 `setConfirmed(false)`와 `confirming → editing`. `allow`가 `confirmed`를 요구한다 | 미실행 |
| 복귀만으로 지역 GET·PUT 없음 | 복귀(`resume`)는 `away`만 해제한다. 선택지 조회(`useFarmSearchOptions`)는 다시 활성화될 수 있다(요청서가 허용) | 미실행 |
| 이탈·인증 대기·실패 중 주소·지역·결과 숨김 | 패널은 `away \|\| !actions.ready`이면 안내만 표시한다. 훅의 `mask`로 `states`는 비어 보인다 | 미실행 |
| 늦은 세션 응답·배경 인증 복원 호출이 숨김을 해제하지 않음 | `checking` 중단과 `foreground` 검사. 훅 테스트 2건이 이를 다룬다 | 미실행 |
| 다른 고용주·같은 ID 근로자·로그아웃에서 미복원, 소유권·inert 정리 | `sessionChanged`면 `close()`로 소유권을 삭제한다. 화면 테스트 3건이 소유권 부재와 두 번째 focus 뒤 미복원을 단언한다 | 미실행 |
| 일반 blur 중 PUT 유지, 배경 성공은 복귀 확인 전 비표시 | `cancel(undefined, true)`로 쓰기 요청은 유지되고, `mask`로 표시는 숨긴다 | 미실행 |
| 미확정 재확인은 사용자 조작으로만 같은 본문 전송 | `retry`는 `awayRef`가 참이면 아무것도 하지 않고, `entry.request`를 그대로 보낸다 | 미실행 |
| pagehide·탭 숨김·언마운트 중단 정책 유지 | 훅의 `hide`와 정리 함수가 `cancel()`로 모두 중단한다. 기존 탭 숨김·언마운트 테스트는 그대로다 | 미실행 |
| 취소된 준비·비교 GET의 늦은 응답 무시 | 패널은 `n !== seq.current \|\| awayRef.current`이면 무시한다. 훅 테스트 "blur는 지역 GET만 취소하고…"가 이를 다룬다 | 미실행 |
| 숨김 중 포커스 트랩·inert 해제, 소유권 유지 | 모달 효과의 정리 함수가 inert와 리스너를 해제한다. 소유권은 `modeRef.current`가 있으면 유지한다 | 미실행 |
| 복원 시 모달 중복 없음 | 모달은 한 조건식으로만 렌더링된다. 테스트는 `dialogs() === 1`을 단언한다 | 미실행 |

### 테스트 변경 검토 (기대값 약화 여부)

**기존 기대값 변경 3곳.** 문서의 "blur 중단 → pagehide로 이동" 설명과 일치한다.

- 훅 98행: `for (const ev of ["blur", "pagehide"])` → `["pagehide"]`
  - blur의 "PUT 중단" 기대를 없앴다.
  - 대신 새 테스트 "blur는 전송 중 PUT과 최초 본문을 유지하고…"가 반대 기대(중단되지 않음)를 단언한다.
- 화면 177행: 같은 방식으로 blur를 제외했다.
  - 새 테스트 "저장 중 blur는 PUT을 유지하고…"가 대체한다.
- 훅 119행: "[D-1 보강] 재확인 … 대기 중 이탈"의 이벤트를 `blur`에서 `pagehide`로 바꿨다.

정책 변경에 맞춘 이동이며, 단순 삭제는 아니다. 다만 관찰 F-1의 공백이 생겼다.

**유지된 검사.** 계정 보호 기대값(다른 고용주·같은 ID 근로자·로그아웃)과 탭 숨김·언마운트 중단 테스트는 바뀌지 않았다. 예상 밖 요청·콘솔 오류·스토리지 검사를 정의한 공통 부분(`afterEach` 등)도 diff에 없다.

**추가된 테스트.** 훅 3건, 화면 8건(이 중 3건은 계정 변경 반복문)이다. 정확한 개수는 실행하지 않아 확인하지 못했다.

## 결함·관찰 사항

- **결함:** 없음(정적 검토 기준). 실행 확인이 없으므로 결함이 없다고 단정하지 않는다.
- **F-1. 재확인 GET(로그인 확인·보안 토큰) 대기 중 일반 blur 사례가 없어졌다.**
  - "[D-1 보강] 재확인 대기 중 이탈 → 늦은 404" 테스트가 `pagehide`로 옮겨졌다.
  - 그래서 새 정책(blur는 저장 요청 유지)에서 같은 상황을 보는 테스트가 없다.
  - 저장 흐름 안의 로그인 확인·토큰 GET이 `write` 요청으로 취급돼 blur에도 유지되는지, 그 상태에서 늦은 404가 미확정 보존에 영향을 주는지는 실행으로 확인되지 않았다.
- **F-2. 탭 숨김 시 동작이 둘로 나뉜다.**
  - 패널: `visibilitychange`(hidden)에서 `close()`가 아니라 `pause()`만 호출한다. 그래서 편집기 초안을 유지한다. 이전에는 닫았다.
  - 훅: 같은 이벤트에서 모든 요청을 중단한다.
  - 문서에 "탭 숨김에서 패널이 유지되는 경우 선택 초안은 보관"이라고 적혀 있어 의도된 변경으로 보인다. 다만 요청서의 "실제 탭 숨김에서는 기존 중단 정책 유지"는 요청 중단만 뜻하며, 편집기 유지는 바뀐 동작이다.
  - 저장 진행 중 탭을 숨긴 경우의 화면 동작(중단 → 미확정 → 복귀 시 편집기 표시 여부)을 다루는 화면 테스트는 없다.
- **F-3. 숨김 중에는 모달 소유권(`farmEmployerModalOwners`)을 유지한다.**
  - 그동안 다른 고용주 모달은 열 수 없을 것으로 보인다. 문서에 명시된 의도다.
  - 이탈 뒤 일반 세션 오류(500)가 계속되면 소유권이 오래 남는다. 이 경우를 다루는 테스트는 "복귀 확인 500 … 재확인 성공 뒤 복원" 1건뿐이다.
- **F-4. `foreground` 플래그는 focus·pageshow·visible 이벤트로만 다시 참이 된다.**
  - blur만 발생하고 focus 이벤트 없이 사용자가 돌아오는 브라우저 환경이 있을 수 있다.
  - 그 경우 `restoreVerifiedSession`이 계속 무시될 수 있다.
  - jsdom 테스트로는 확인할 수 없고, 실제 브라우저 검증이 필요하다.

## 미검증 범위

- 지정한 두 테스트 파일 전체(의존성 부재로 미실행)
- 다른 테스트 파일, 타입 검사, 빌드
- 실제 브라우저의 Alt+Tab·캡처 도구 포커스 이동, 서버·DB·인증 연동

## 실행 전후 비교

| 항목 | 결과 |
|---|---|
| 브랜치·HEAD·인덱스 파일 sha256·스테이징 수 (`git.txt`) | 같음 (스테이징 0) |
| `git status --porcelain` (이 기록 폴더 제외, 5줄) | 같음 |
| 추적 파일과 추적 안 된 비무시 파일 4,165개 sha256 | 변경 없음 (`after/changed-files.txt` 빈 파일) |
| 대상 5개 파일 sha256 (`target-hashes.txt`) | 같음 |
| `git diff --check` | 종료 코드 0 |
| 공유 캐시 | 이 worktree에는 `node_modules` 자체가 없어 해당 없음 (`shared-cache.txt`에 "No such file" 기록) |

검증 기록 폴더 외에 바뀐 파일은 없다. 다른 worktree에는 접근하지 않았다. 의존성 설치, 연결 생성, 스테이징, 커밋은 하지 않았다.

## 생성한 파일 (이 폴더 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`: `git.txt`, `status.txt`, `hashes.txt`, `shared-cache.txt`, `target-hashes.txt`
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`, `shared-cache.txt`, `target-hashes.txt`
- `logs/dependency-check.log`: 의존성 탐색 결과
