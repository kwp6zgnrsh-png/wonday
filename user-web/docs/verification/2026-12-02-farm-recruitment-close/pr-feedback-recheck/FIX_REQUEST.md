# FIX_REQUEST F-1: 모집 마감 확인창을 닫으면 포커스가 호출 버튼이 아니라 문서 body로 간다

- 작성: 독립 검증(Claude), 2026-12-02
- 대상: `codex/farm-recruitment-close`, HEAD `f99f589`에 미커밋 PR 피드백 수정이 얹힌 상태
- 심각도: 보통. 접근성 요구 "Escape·닫기 시 요청 없이 닫고 호출 버튼으로 포커스를 복원"을 충족하지 못한다. 요청·자료 보호 문제는 아니다.
- 운영 코드는 수정하지 않았다.
- 근거는 jsdom 모의 포커스 결과다. 실제 브라우저에서 확인한 것은 아니다. 다만 원인은 React 렌더 구조라서 브라우저에서도 같은 결과가 예상된다.

## 현상

1. 날짜 패널의 '모집 마감'(또는 '최신 명단으로 다시 준비'·'마감 상태 확인')을 누른다.
2. preview 조회가 끝나 확인창이 열린다.
3. Escape나 '돌아가기'로 닫는다.
4. 결과:
   - 확인창은 요청 없이 닫힌다.
   - 배경 inert도 해제된다.
   - 그러나 `document.activeElement`가 `body`다. 같은 날짜의 호출 버튼으로 포커스가 돌아오지 않는다.

## 원인(코드 판독 + 확인)

1. `FarmRecruitmentClosePanel.tsx`의 `begin(trigger)`는 클릭된 버튼 요소를 `triggerRef.current`에 저장한다.
2. 곧바로 `setLoading(true)`가 실행된다. 렌더는 `{loading||checking ? <p role="status">…</p> : <>…버튼…</>}`이라서, 조회 중에는 버튼이 언마운트되고 상태 문구로 바뀐다.
3. 조회가 끝나면 버튼이 새 DOM 요소로 다시 만들어진다.
4. 확인창 effect의 cleanup은 `if(trigger?.isConnected) trigger.focus()`다. 저장된 요소는 이미 문서에서 떨어졌으므로(`isConnected === false`) 포커스를 옮기지 않는다.
5. 보완 테스트를 처음 쓸 때 열린 뒤의 `before.isConnected`가 `false`임을 확인했다. 이 단언은 구현 세부라서 최종 테스트에서는 뺐다.

## 재현

```
cd C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday\user-web
# Git Bash: export FARM_TEST_VITE_CACHE_DIR=<이 worktree 절대 경로>/user-web/.vite/pr-feedback-recheck
node --test --test-name-pattern="포커스 복원" tests/farm-recruitment-close-screen.test.mjs
```

| 테스트 | 결과 |
|---|---|
| 작업 측 "두 날짜: Tab·Shift+Tab 순환·배경 비활성·중복 창 차단·Escape 포커스 복원" | 실패: 마지막 단언 `document.activeElement === trigger`에서 실제는 body |
| 검증자 "Escape로 닫으면 화면에 있는 같은 날짜의 호출 버튼으로 포커스 복원, 배경 inert 해제" | 실패: "실제 activeElement: body" |
| 검증자 "돌아가기로 닫으면 … 포커스 복원 …" | 실패: 같음 |

- 출력: `node-final-output.txt`, `per-file-final/farm-recruitment-close-screen-output.txt`
- 같은 테스트 안의 다른 단언은 실패 지점 앞에서 모두 통과했다. 대상: Tab 순환, 배경 inert, 다른 날짜 포커스 차단, 중복 확인창 차단, preview 1회, POST 없음, inert 해제.
- 검증자 보완 테스트 "확인창 포커스 가두기" 2건이 이 부분을 별도로 통과로 확인한다.

## 기대 동작

- 확인창을 Escape·'돌아가기'·배경 클릭으로 닫으면, 같은 날짜 패널에서 지금 화면에 있는 호출 버튼에 포커스가 간다.
- 확정 뒤처럼 버튼이 사라진 경우에는 그 패널의 상태 문구 등 합리적인 대상으로 보낸다. 최소한 body로 떨어지지 않게 한다.

## 수정 방향(제안)

- 버튼 요소 대신 그 위치를 가리키는 안정된 참조를 쓴다. 예를 들면 다음과 같다.
  - 패널 안 호출 버튼에 고정 `ref`를 두고 렌더 때마다 갱신한다.
  - 또는 cleanup에서 `panel.querySelector(호출 버튼 선택자)`로 다시 찾는다.
- 또는 조회 중에도 버튼을 언마운트하지 않는다. 예: `disabled`로 바꾸고 상태 문구를 옆에 표시한다.
- 수정 뒤 확인할 테스트: 위 3건과 `farm-recruitment-close-screen.test.mjs` 전체

## 한계

- jsdom은 `inert`의 포커스·클릭 차단을 구현하지 않는다. 테스트는 속성 부여와 focusin 되돌림만 확인했다.
- 실제 브라우저의 Tab 순서와 스크린리더 동작은 검증하지 않았다.
