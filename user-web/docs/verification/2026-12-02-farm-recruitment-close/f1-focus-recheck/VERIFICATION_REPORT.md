# 검증 보고서: 모집 마감 F-1 포커스 복원 수정 재검증 (2026-12-02)

- 작성: 독립 검증(Claude)
- 대상: `C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday`, 브랜치 `codex/farm-recruitment-close`
- HEAD: `f99f589`에 미커밋 수정이 얹힌 상태. 이전 재검증(`../pr-feedback-recheck/`) 종료 뒤 바뀐 운영 파일은 `src/FarmRecruitmentClosePanel.tsx` 하나다.
- 실행 범위: `tests/farm-recruitment-close-screen.test.mjs` 파일 전체(이름 필터 없음)
- 성격: React/jsdom·모의 fetch 화면 단위 테스트 결과다. 다음은 검증하지 않았다.
  - 실제 브라우저(포커스·inert·Tab 순서·스크린리더)·서버·DB
  - API·훅·App 테스트, 전체 테스트, 통합 테스트, 타입 검사·ESLint
- 이전 실행 수치(107·126 등)와 합산하지 않는다.

## 1. 결론

**F-1은 해결됐다.** 화면 테스트 파일 전체 51건이 통과했다. 이전에 실패한 3건은 기대값 변경 없이 통과한다. 추가 결함은 없다.

| 중점 확인 | 결과 | 근거 테스트 |
|---|---|---|
| 1. 기존 F-1 실패 3건 통과 | 통과 | 작업 측 "두 날짜: Tab…Escape 포커스 복원", 검증자 "Escape로/돌아가기로 닫으면 … 포커스 복원" |
| 2. 조회 대기 중 같은 호출 버튼 유지·disabled | 통과 | "F-1 포커스 복원 회귀" 6건, 검증자 보완 '다시 준비' 1건 |
| 3. OPEN·CLOSED × Escape·돌아가기·배경 클릭 후 복원 | 통과 | "F-1 포커스 복원 회귀" 6건 |
| 4. 닫기만으로 POST·CSRF 없음 | 통과 | 위 6건(POST 0·CSRF 0), 기존 "확인창 닫힘, POST·CSRF 없음" |
| 5. 확정 후 버튼이 없으면 같은 날짜 패널로 | 통과 | "확정 뒤 호출 버튼이 사라지면 …", 검증자 보완 세션 확인 1건 |
| 6. Tab·Shift+Tab 순환, 배경 inert, 중복 확인창 방지 | 통과(jsdom 모의) | "두 날짜: Tab…", "확인창 포커스 가두기" 2건 |
| 7. 취소·실패·이탈·언마운트 뒤 날짜 준비 잠금 해제 | 통과 | "날짜 준비 잠금 해제" 7건 |
| 8. 명단 변경 409·미확정·계정 변경 숨김 등 기존 검사 | 통과 | "명단 변경 409", "결과 미확정", "이탈·계정 변경", "PR 리뷰 회귀" |

## 2. 보존 확인

| 항목 | 전(11:20:16) | 후(11:27:21) |
|---|---|---|
| 브랜치·HEAD | codex/farm-recruitment-close · f99f589 | 같음 |
| 스테이징 | 0 | 0 |
| index sha256 | `e11aebb3…09c24` | 같음 |
| user-web/src 해시 144개 | src-hashes-before.txt | `cmp` 동일 |
| `git diff --check`(src·tests) | — | 통과 |

- 운영 코드는 수정하지 않았다. 다른 worktree는 수정하지 않았고, 연결된 node_modules는 읽기만 했다.
- 스테이징·커밋·푸시·병합·브랜치 전환은 하지 않았다.
- Vite 캐시는 `user-web/.vite/f1-focus-recheck`(절대 경로 지정)에 썼다.
- 기존 보고서 폴더(`pr-feedback-recheck/` 등)는 건드리지 않았다.

## 3. 테스트 결과

| 실행 | 테스트 | 통과 | 실패 | 취소 | skip | todo | exit |
|---|---:|---:|---:|---:|---:|---:|---:|
| 기준선(전달 상태) | 48 | 48 | 0 | 0 | 0 | 0 | 0 |
| 최종(검증자 보완 후) | 51 | 51 | 0 | 0 | 0 | 0 | 0 |

- 두 행은 같은 파일(`farm-recruitment-close-screen.test.mjs`)의 서로 다른 실행이다. 합산하지 않는다.
- 최종 51건의 구성:
  - 작업 측 F-1 회귀 7건
  - 검증자 보완 3건(이번)
  - 나머지 41건은 이전 재검증 시점의 테스트와 같다.
- 로그: `screen-baseline-output.txt`, `screen-final-output.txt`

## 4. 수정 내용 판독

`FarmRecruitmentClosePanel.tsx`의 변경점:

- 조회 중 렌더
  - 전: `{loading||checking ? 상태 문구 : 버튼}`
  - 후: `{loading&&상태 문구}`와 `{checking ? … : 버튼}`으로 나눴다. 조회 중에도 버튼 요소가 유지된다.
  - 호출 버튼은 `disabled={loading||actions.busy||status==="REMOVED"}`이다.
- 패널 `section`에 `ref`와 `tabIndex={-1}`을 추가했다.
- 확인창 cleanup: `if(trigger?.isConnected&&!trigger.disabled)trigger.focus(); else if(panel?.isConnected)panel.focus();`
- 확인창이 닫히는 모든 경로(Escape·돌아가기·배경 클릭·확정·blur·세션 차단)는 같은 cleanup을 거친다.

## 5. 변이 확인(`mutation-output.txt`)

- 실행 위치: 저장소 밖 임시 사본. 화면 테스트 파일 전체를 필터 없이 실행했다. 기준 51/51 통과.

| 변이 | 결과 | 실패 수 |
|---|---|---:|
| M1 조회 중 호출 버튼 언마운트(수정 전 구조) | 검출 | 11 |
| M2 조회 중 버튼 비활성 제거 | 검출 | 7 |
| M3 호출 버튼 포커스 복원 제거 | 검출 | 11 |
| M4 패널 대체 포커스 제거 | 검출 | 2 |
| M5 패널 tabIndex 제거 | 검출 | 2 |
| M6 비활성 버튼 검사 제거 | **미검출**(O-2, 동등 변이로 판단) | 0 |
| M7 연결 검사 제거 | 검출 | 2 |

## 6. 결함·관찰

- 확정 결함: 없음. `FIX_REQUEST.md`는 만들지 않았다.
- 관찰(`OBSERVATIONS.md`)
  - O-1: 세션 재확인 뒤 다시 나타난 확인창을 닫으면 포커스는 현재 호출 버튼이 아닌 같은 날짜 패널로 간다
  - O-2: M6 미검출(사실상 동등 변이)
  - O-3: 검증자 테스트 설명 주석 1줄 변경(단언 불변)
  - O-4: 작업 측 새 테스트 범위와 검증자 보완
  - O-5: jsdom 한계

## 7. 미검증 범위

- 실제 브라우저의 포커스 이동·inert·Tab 순서·스크린리더
- 훅·App·API 테스트(이번 요청 범위 밖). 이번 수정은 Panel 한 파일이지만, 이를 그리는 App 상세 화면 테스트는 이번에 다시 실행하지 않았다.
- 타입 검사·ESLint

## 8. 작성·변경한 파일

- 테스트(현재 worktree, 미스테이징)
  - `farm-recruitment-close-screen.test.mjs`: "F-1 재검증 보완: 포커스 복원 범위" 3건 추가
  - 기존·작업 측 테스트의 기대값은 바꾸지 않았다.
- 기록(이 폴더)
  - VERIFICATION_REPORT.md, OBSERVATIONS.md, commands.txt, env.txt
  - preserve-before·after.txt, src-hashes-before·after.txt
  - screen-baseline-output.txt·meta.txt, screen-final-output.txt·meta.txt
  - mutation-script.sh, mutation-output.txt
- 테스트 로그와 기록은 줄 끝 공백을 제거해 저장했다.
