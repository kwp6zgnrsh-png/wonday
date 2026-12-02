# FIX_REQUEST D-1: 모집 마감 훅이 창 blur·focus 때 고용주 상세 전체를 숨겨, 기존 지원자 선정 요청을 중단시킨다

- 작성: 독립 검증(Claude), 2026-12-02
- 대상: `C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday`, 브랜치 `codex/farm-recruitment-close`, HEAD `6d02286`에 미커밋 변경이 얹힌 상태
- 심각도: 높음. 기존 선정 기능이 회귀한다. 이미 보낸 선정 POST를 중단시켜 결과 미확정을 만든다.
- 운영 코드는 수정하지 않았다. 아래 재현 테스트는 `user-web/tests/farm-recruitment-close-app.test.mjs`의 "기존 지원자 선정 경로 영향" 2건이다.

## 현상

1. 고용주가 내 공고 → 공고 상세 → '이 날짜 지원자 조회' → 지원자 상세로 들어간다.
2. '이 근로자 선정' → '선정 확정'을 누른다. 선정 POST가 이미 전송된 상태다.
3. 사용자가 다른 창을 클릭해 창 `blur`가 발생한다. 탭 숨김이나 pagehide가 아니다.
4. 결과:
   - 이미 보낸 선정 POST의 중단 신호가 켜진다(`signal.aborted === true`).
   - 선정 기록이 결과 미확정 경로로 바뀐다.
   - 지원자 상세 화면이 사라진다.
5. 요청이 없을 때도 `blur` → `focus` 뒤 보던 지원자 상세 위치가 사라지고, 지원자 화면이 새로 만들어진다.

기준 main(6d02286)의 `App.tsx`와 `FarmEmployerPostingDetail.tsx`에서는 두 경우 모두 일어나지 않는다. 창 `blur`가 지우는 것은 연락처 표시뿐이다(`FarmApplicants.tsx`).

## 원인(코드 판독)

1. `useFarmRecruitmentClose.ts`의 effect는 창 `blur`·`pagehide`·`visibilitychange(hidden)`에서 `setView({blocked:true})`를 호출한다. 창 `focus`·`pageshow`에서도 `/me` 확인이 끝날 때까지 `blocked:true`로 바꾼다. 그동안 `ready`는 false다.
2. `FarmEmployerPostingDetail.tsx`는 함수 시작부에서 `recruitmentCloseActions && !recruitmentCloseActions.ready`이면 "모집 현황 로그인 확인" 섹션만 반환한다. 날짜 선택 상태와 관계없이 이 분기를 탄다. 이 때문에 지원자 화면(`FarmApplicants`)과 선정 컴포넌트(`FarmApplicantSelection`)가 언마운트된다.
3. `FarmApplicantSelection.tsx`는 언마운트 cleanup에서 `actions.cancel(key)`를 호출한다(`useEffect(()=>()=>cancel(key),[cancel,key])`). 그 결과 진행 중인 선정 요청이 중단되고, 이미 전송된 요청은 미확정으로 남는다.

결과적으로 모집 마감용 세션 차단이 같은 상세 안의 선정 화면에까지 적용된다. 계약 문서가 blur에서 중단하도록 정한 대상은 모집 마감 전처리뿐이다("탭 숨김·blur·pagehide와 상세 이탈은 전처리를 중단한다").

## 재현

```
cd C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday\user-web
# (Git Bash) export FARM_TEST_VITE_CACHE_DIR=<이 worktree>/user-web/.vite/recruitment-close-test-cache
node --test --test-name-pattern="기존 지원자 선정" tests/farm-recruitment-close-app.test.mjs
```

| 실행 | 결과 | 기록 |
|---|---|---|
| 현재 작업 브랜치 | exit 1, 2건 실패 | `defect-d1/repro-current-output.txt` |
| 임시 사본: App.tsx·FarmEmployerPostingDetail.tsx만 HEAD 6d02286 버전, 나머지 동일 | exit 0, 2건 통과 | `defect-d1/repro-head-app-detail-output.txt` |

실패 단언:
- "창 blur만으로 이미 보낸 선정 요청을 중단하지 않음": 실제 `true !== false`. 선정 POST의 signal이 중단됐다.
- "blur·focus 뒤 지원자 상세 유지": 지원자 상세(`.farm-applicant-detail`)가 없다.

## 기대 동작

- 날짜별 지원자 화면·선정 컴포넌트는 모집 마감 훅의 `ready`(blur·focus 확인) 때문에 언마운트되지 않는다.
- 이미 보낸 선정 요청은 기존 선정 정책(pagehide·visibilitychange·상세 이탈)에 따라서만 다룬다.
- 모집 마감의 세션 차단·자료 숨김은 날짜별 모집 현황, 마감 패널과 확인창, 마감 결과에 적용한다. 다음 계정 보호는 지금처럼 유지돼야 한다.
  - 인증 실패나 다른 회원을 감지하면 숨긴다.
  - 다른 회원이나 로그아웃 상태에는 이전 기록을 노출하지 않는다.

## 수정 방향(제안, 선택은 작업 측)

- `FarmEmployerPostingDetail.tsx`의 `!ready` 조기 반환을 날짜별 모집 현황 영역으로 좁힌다. 예를 들면 `selectedDate`(지원자 화면) 분기 뒤로 옮기거나, 패널 단위로만 숨긴다.
- 또는 단순 blur·focus 확인 중에는 상세 전체를 숨기지 않는다. 인증 실패·회원 불일치일 때만 상세 전체 차단을 유지한다.
- 수정 뒤에는 아래 테스트를 다시 확인한다.
  - 이 재현 2건
  - `farm-recruitment-close-*.test.mjs` 전체
  - `farm-selection-app`·`farm-applicants-app`·`farm-employer-app`·`farm-login-app`

## 이 요청의 한계

- jsdom 모의 이벤트로 재현했다. 실제 브라우저에서 언제 blur·focus가 발생하는지는 검증하지 않았다(예: 다른 창 클릭, 개발자 도구 포커스).
- 선정 서버의 실제 처리 결과는 검증하지 않았다. 중단된 요청이 서버에서 처리됐을 수도 있다.
