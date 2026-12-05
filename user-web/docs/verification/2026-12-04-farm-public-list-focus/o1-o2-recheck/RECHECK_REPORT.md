# O-1·O-2 보완 재검증 보고서 (2026-12-05)

## 결론

- `tests/farm-job-screens.test.mjs` 전체 실행: **61개 실행, 61개 통과**, 실패·취소·건너뜀 0, 종료 코드 0.
- D-1 재검증 때(57개)와 비교하면 테스트 이름은 하나도 빠지지 않았고, 새 테스트 4개(401·403 개인정보, 회원·공고 변경 소유권)가 늘었다.
- O-1(복귀 재조회 중 공고 소실)은 해소됐다. 복귀 상세 GET을 지연한 상태에서 제목·일정 2행·지원 버튼이 실제로 표시되고 모두 잠긴다.
- O-2(빈 목록·버튼 부재로 통과하던 단언)는 해소됐다. 새 공통 단언이 제목·행 수·버튼 존재를 먼저 확인한 뒤 잠금을 검사한다.
- 결함은 발견하지 못했다. 테스트가 다루지 않는 세 가지 경우는 코드 정적 확인만 했고, 진단 프로브는 실행하지 않았다(아래 "미검증 범위").
- 이 결과는 찜 Context 값을 직접 넣은 화면 단위 테스트다. 실제 App·브라우저·서버·DB 통합 검증이 아니다.

## 작업 대상

| 항목 | 값 |
|---|---|
| 경로 | `C:\Users\HCB\.codex\worktrees\farm-public-list-focus\wonday` |
| 브랜치 | `codex/farm-public-list-focus` |
| HEAD | `d455b5b879fe2816029283d09fe4bf62b60a1256` (변경은 모두 미커밋, 스테이징 0) |
| 미커밋 변경 | 수정 10개(제품 6, 테스트 4), 추적 안 됨 `user-web/docs/farm-public-list-focus.md`와 검증 기록 폴더 |
| D-1 재검증 이후 바뀐 파일 | `src/domains/farm/hooks/useFarmJobQuery.ts`, `tests/farm-job-screens.test.mjs`, `docs/farm-public-list-focus.md` 3개뿐 (d1-recheck의 `before/hashes.txt`와 sha256 비교) |

요청서에 적힌 수정 범위(훅·테스트·문서)와 실제 변경 파일이 일치한다.

## 실행

```
cd user-web
FARM_TEST_VITE_CACHE_DIR=C:/Users/HCB/.codex/worktrees/farm-public-list-focus/wonday/user-web/docs/verification/2026-12-04-farm-public-list-focus/o1-o2-recheck/.vite-cache-tmp \
FARM_TEST_VITE_CONFIG_LOADER=runner \
node --test tests/farm-job-screens.test.mjs
```

- 환경 변수는 실행 프로세스에만 지정했다. 설정 파일·의존성은 바꾸지 않았다.
- 이름 필터 없이 파일 전체를 실행했다. 다른 테스트·컴파일·빌드·통합 테스트는 실행하지 않았다.
- 실행 뒤 이 폴더 안의 임시 캐시 `.vite-cache-tmp`는 삭제했다.

| 파일 | 실행 | 통과 | 실패 | 취소 | 건너뜀 | todo | 종료 코드 | 시간 |
|---|---|---|---|---|---|---|---|---|
| farm-job-screens.test.mjs | 61 | 61 | 0 | 0 | 0 | 0 | 0 | 약 8.6초 |

이전 D-1 재검증의 57개·40개 통과는 이번 변경 전 결과이므로 합산하지 않는다.

## 소스 확인 (`useFarmPostingDetail`)

```ts
const scope = useMemo(() => ({ memberId, postingId }), [memberId, postingId]);
const owner = useMemo(() => ({ ...scope, scope, attempt }), [scope, attempt]);
...
const retained = state?.owner.scope === scope ? state.data : null;
return { data: visible ? visible.data : retained, error: visible?.error ?? null, loading: visible === null, ... };
```

| 요구 | 확인 내용 |
|---|---|
| 같은 회원·공고 재조회 중 이전 상세 유지 | `retry`는 `attempt`만 바꾸므로 `scope` 객체가 같고, 이전 `state.data`가 반환된다 |
| 재조회 중 `loading` 유지 | `visible`이 새 owner와 다르면 `null`이므로 `loading`은 true다 |
| 회원·공고가 바뀌면 재사용 금지 | 의존 값이 바뀌면 `scope`가 새 객체가 되어 `retained`는 null이다 |
| 다른 범위를 거쳐 돌아와도 새 범위 | 7 → 8 → 7로 가면 `useMemo`가 다시 계산되어 새 객체가 생기고, 처음 7의 `scope`와 참조가 다르다 |
| 성공 시 최신 상세로 교체 | 새 owner로 `setState`하면 `visible.data`(새 응답)를 반환한다 |
| 실패 완료 시 이전 상세 미복원 | `visible`이 있으면 `visible.data`(오류 시 null)를 쓴다. 그 뒤 재시도할 때도 `state.data`가 null이라 복원할 것이 없다 |
| 요청 중단·늦은 응답 차단 | effect 정리 시 `abort`와 `!signal.aborted` 확인이 기존대로 유지된다 |

화면(`FarmPostingDetail.tsx`)의 잠금 조건 `interactionReady = !away && !query.loading && ...`과 접수 결과 표시 조건 `interactionReady && ...`은 바뀌지 않았다. 따라서 이전 상세가 표시되는 동안에도 조작과 접수 결과는 계속 막힌다.

## 중점 검증별 결과 (정규 테스트 기준)

### 공고 유지

| 확인 항목 | 근거 테스트 | 결과 |
|---|---|---|
| 복귀 GET 지연 중 제목·일정·지원 버튼 표시 | "Alt+Tab 중 공개 공고 상세 유지…", 두 D-1 테스트, 401·403, 소유권 2개 (`assertDisplayedDetailLocked`) | 통과 |
| 조회 완료 후 정상 조작 복구 | "Alt+Tab 중…"(지원 버튼 `disabled=false`), "[D-1] focus·visible 연속 복귀…" | 통과 |
| 조회 완료 후 **다른 내용**으로 교체 | 같은 회원·공고에서 다른 응답으로 교체하는 정규 테스트는 없다. 소유권 테스트는 다른 범위에서 "새 소유 범위 공고"로 교체되는 것만 본다 | 정적 확인만 (관찰 N-1) |

### 실제 요소 잠금 (O-2 보완)

- 새 공통 단언 `assertDisplayedDetailLocked`는 다음 순서로 확인한다.
  1. 제목 존재
  2. 일정 행 수가 `detail(7).schedules.length`(2)와 같음
  3. 모든 행이 `disabled`
  4. 지원 버튼 존재
  5. 버튼이 `disabled === true`
- 지난 보고서에서 지적한 `dateRows().every(...)`(빈 배열)와 `submit()?.disabled ?? true`(버튼 부재)는 두 D-1 테스트에서 이 공통 단언으로 바뀌었다.
- 행 수를 먼저 단언하므로, 지난 재검증 때 관찰된 "2행 → 0행" 동작이 되살아나면 이 단언이 실패한다. 다만 이번 수정 전 코드로 되돌려 실패하는지는 실행해 보지 않았다.

### 미확정 보존

| 확인 항목 | 근거 | 결과 |
|---|---|---|
| 최초 Idempotency-Key·본문 유지 | "[D-1] 미확정 지원은 찜 세션 복귀 확인 중에도…": 두 번째 POST의 키·본문이 첫 POST와 같음 | 통과 |
| 미확정 복귀 시 자동 GET·POST 없음 | 같은 테스트: focus·pageshow·visibilitychange 뒤 GET 1회 유지, POST 1회 유지. 412행 기존 D-1 테스트도 통과 | 통과 |
| 사용자가 명시적으로 확인할 때만 재전송 | "같은 요청으로 접수 확인"을 누른 뒤에만 두 번째 POST가 생기고 "지원 접수 완료"가 표시됨 | 통과 |
| 연속 복귀·대기 중 추가 복귀의 중복 GET 차단 | "[D-1] focus·visible 연속 복귀…": 초기 1회 + 복귀 1회 = 2, 대기 중 focus 뒤에도 2 | 통과 |

### 정보 보호

| 확인 항목 | 근거 | 결과 |
|---|---|---|
| 이탈·조회 대기 중 접수 결과 숨김 | "지원 성공 결과는 창 이탈 중 숨기고…": blur 뒤와 조회 대기 중 `.farm-application-receipt` 없음, 조회 완료 뒤 복원, 자동 POST 없음 | 통과 |
| 세션 확인 대기 중 복구 조작 숨김 | D-1 미확정 테스트: "같은 요청으로 접수 확인" 버튼 숨김 | 통과 |
| 401·403 뒤 이전 공고·결과 비표시 | "[O-1 개인정보] 복귀 조회 401/403…": 일정 0, 제목 없음, 영수증 없음, "로그인 상태 다시 확인" 표시, POST 증가 없음 | 통과 |
| 회원·공고 변경 시 이전 자료 비표시 | "[O-1 소유권] … member/posting 변경…": 변경 직후 일정 0·제목 없음 | 통과 |
| 이전 요청의 늦은 응답 무시 | 같은 테스트: 중단을 무시하고 늦게 resolve되는 `lateIgnoringAbort` 응답 뒤에도 일정 0·제목 없음, 새 응답만 표시 | 통과 |

### 기대값 약화·검사 삭제 여부

- **테스트 목록:** D-1 재검증 로그의 통과 이름과 비교했다. 사라진 테스트는 없고, 새 테스트 4개만 늘었다.
- **D-1 테스트 2개:** 약한 단언을 더 엄격한 공통 단언으로 바꿨다. GET·POST 횟수, 키·본문 비교, 버튼 숨김 단언은 유지됐다.
- **비교 한계:** D-1 재검증 시점의 테스트 파일 사본은 보관하지 않았다. 그래서 이름이 같은 다른 테스트 내부까지 한 줄씩 비교하지는 못했다. HEAD 대비 이 파일의 diff는 모두 추가 줄이고, HEAD에 있던 줄은 지워지지 않았다.

## 결함·관찰 사항

- **결함:** 없음.
- **N-1. 같은 범위에서 다른 내용으로 교체하는 경우가 정규 테스트에 없음.** 같은 회원·공고의 복귀 조회는 모두 이전과 같은 `detail(7)`로 응답한다. 따라서 "최신 내용으로 교체"는 코드 확인과 다른 범위 테스트로만 뒷받침된다. 보관 자료를 계속 보여 주는 회귀가 생겨도 지금 테스트로는 드러나지 않을 수 있다.
- **N-2. 다른 범위를 거쳐 돌아오는 경우(7 → 8 → 7)와 오류 뒤 재시도의 미복원이 정규 테스트에 없음.** 요청서 1번 항목에 명시된 동작이지만 정적 확인만 했다.
- **N-3. 복귀 조회 500 뒤 자동 재조회 없음은 그대로다.** 오류가 나면 `data`가 null이 되어 기존 `!posting` 조건에 걸린다. 지난 보고서의 O-3과 같으며, 이번 변경과 무관한 기존 동작이다.
- **N-4. 화면 파일에 예상 밖 요청 일괄 검사가 없다.** 지난 O-3과 같다. 새 테스트는 `nonGet`·`postCalls`로 GET·POST를 직접 센다.
- **N-5. `FarmPostingDetail`은 `src/app/App.tsx`에서도 쓰인다.** 훅의 반환 동작이 바뀌었지만, App 수준 테스트는 이번 범위에서 실행하지 않았다. 문서(`docs/farm-public-list-focus.md`)도 "기존 소비 테스트는 별도 재검증 필요"라고 적고 있다.

## 진단 프로브 (실행하지 않음)

N-1·N-2를 확인하려고 `repro/retained-detail-probe.test.mjs`를 작성했다. 내용은 다음 세 가지다.

- R1: 같은 범위에서 다른 제목으로 교체되는지
- R2: 7 → 8(대기) → 7(대기)
- R3: 500 뒤 "공고 다시 조회" 대기 중 미복원

이번 요청이 지정 파일 하나만 실행하도록 정했으므로 실행 권한이 거부됐고, 다시 시도하지 않았다. 이 파일은 **한 번도 실행하지 않은 상태**이며, 통과·실패 어느 쪽으로도 집계하지 않는다. 실행 여부는 사용자가 결정한다.

## 미검증 범위

- 지정 파일 외 테스트 전부. 특히 다음 둘은 실행하지 않았다.
  - App을 통한 공고 상세 경로 (N-5)
  - `farm-home-tabs-screen` (이번 3개 파일 변경과 직접 관련은 없음)
- 실제 찜 훅·App 연결, 실제 브라우저의 focus·blur·visibilitychange 순서, 서버·DB·인증 연동
- 위 R1~R3 (정적 확인만)
- 이번 수정 전 코드에서 새 단언이 실패하는지(돌연변이 확인)
- 문서 `docs/farm-public-list-focus.md`의 "O-1·O-2 후속 보완 (재검증 대기)" 절은 읽기만 했다. 상태 갱신은 작성자 몫이다.

## 기존 소스·기록 보존

- `before/hashes.txt`(4,208개 파일의 sha256)와 실행 뒤를 비교했다. `after/changed-files.txt`가 비어 있으므로 바뀐 파일은 없다.
- `git status --porcelain`(이 기록 폴더 제외), 브랜치, HEAD, 인덱스 해시, 스테이징 수가 실행 전후로 같다.
- 공유 `node_modules/.vite`·`.vite-temp`의 수정 시각이 실행 전후로 같다(2026-12-04 10:18).
- `git diff --check` 종료 코드 0 (CRLF 변환 경고만 있음).
- 기존 `unit-recheck`·`d1-recheck` 기록은 수정하지 않았다.
- git add·커밋·푸시·브랜치 변경은 하지 않았다.

## 생성한 파일 (이 폴더 안)

- `RECHECK_REPORT.md`: 이 보고서
- `before/`: `git.txt`, `status.txt`, `hashes.txt`, `shared-cache.txt`
- `after/`: `git.txt`, `status.txt`, `changed-files.txt`(빈 파일), `shared-cache.txt`
- `logs/run1/`: `farm-job-screens.test.mjs.cmd`, `farm-job-screens.test.mjs.log`
- `repro/retained-detail-probe.test.mjs`: 실행하지 않은 진단 프로브

실행 중 만든 `.vite-cache-tmp`는 실행 뒤 삭제했다.
