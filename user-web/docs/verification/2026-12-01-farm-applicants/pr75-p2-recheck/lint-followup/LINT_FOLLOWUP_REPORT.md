# 재검증 보고서: PR #75 정적 검사 보완(useFarmApplicants.ts 한 줄)

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\Desktop\wonday`, 브랜치 `codex/farm-applicants`, HEAD `5393dcd` + 미커밋 수정

이 결과는 이번 실행만의 수다. 앞선 PR #75 P2 공식 재검증(84개, `../PR75_P2_RECHECK_REPORT.md`)과 합산하지 않는다. 상위 폴더의 기존 기록은 수정하지 않았다.

## 1. 시작 전 상태와 변경 확인

- 경로·브랜치는 요청과 같다. HEAD `5393dcd`, 병합 대기 없음, 스테이징 0이다.
- `git diff -- user-web/src`로 확인한 `useFarmApplicants.ts`의 차이는 이전 재검증 때와 같고, 아래 한 줄만 바뀌었다.
  - 변경 전: `const visible=!hidden.current&&state?.owner===owner?state:null;`
  - 변경 후: `const visible=state?.owner===owner?state:null;`
- hide의 `hidden.current=true`, 요청 abort, `flushSync(()=>setState(null))`, 복귀 재조회(`restore`)는 그대로 있다.
- `FarmApplicants.tsx`의 차이(확인일시 버전 표시)는 이전 재검증 때와 같다.
- `farm-applicants-screen.test.mjs`는 이전 재검증이 끝났을 때의 사본과 내용이 같다(sha1 `8ca6101d0b49c2e5ca80bd85b1638b590c70654d`). 이번에 테스트는 바꾸지 않았다.

## 2. 실행 결과

- cwd: `C:\Users\HCB\Desktop\wonday\user-web`
- 명령: `node --test tests/farm-applicants-screen.test.mjs`
- 시각: 2026-12-01T17:47:47+09:00 ~ 17:47:48+09:00
- 종료 코드: 0
- 출력: `node-run1-output.txt`

| 파일 | 예상 | 실행 | 통과 | 실패 | skip | todo |
|---|---:|---:|---:|---:|---:|---:|
| farm-applicants-screen.test.mjs | 54 | 54 | 54 | 0 | 0 | 0 |

## 3. 중점 확인 결과

모두 위 실행에서 통과했다. 괄호 안 숫자는 `node-run1-output.txt`의 행 번호다.

| 요청 항목 | 근거 테스트 |
|---|---|
| 숨김 이벤트 직후 개인정보 제거 | 목록·상세 × 로그아웃·다른 고용주 4개(46·47·49·50, 숨김 이벤트 안 스냅숏에서 이름·마스킹 번호 없음). 전체 번호 표시 중 탭 숨김(64). visibilitychange·pagehide 번호 제거(37·38) |
| 복귀 대기 중 비노출 | 위 4개의 `/me` 대기 중 단언. 같은 고용주 복귀 2개(48·51, 확인 대기 중 상세 없음) |
| 늦은 응답 차단 | 숨김 전 늦은 목록 응답(52), 숨김 전 늦은 상세 응답(61), 복귀 조회 중 재숨김(62), 복귀 시 세션 실패(53), 목록 실패(63), 기존 연락처 늦은 응답 테스트(33~35·40·41) |
| 동일 회원 복구 | 목록·상세에서 같은 고용주로 복귀(48·51), 번호 표시 중 숨김 뒤 상세 복구(64) |
| 전체 전화번호 자동 복구 금지 | 48·51(연락처 요청 0), 64(번호 없음·연락처 1회), 36~38·43 |

## 4. 남은 보호 경로를 테스트가 지키는지 확인(변이 확인)

빠진 `!hidden.current` 조건은 숨김 중 표시를 막는 보조 장치였다. 이제 숨김 이벤트에서 `flushSync`로 상태를 비우는 경로만 남았다. 이 경로가 깨지면 테스트가 잡는지 확인하려고, 저장소 밖 임시 사본(`<scratchpad>\pr75\mut`)에 현재 운영 파일을 복사해 hide 한 줄만 바꿔 실행했다. 저장소의 운영 파일은 바꾸지 않았다.

| 변이 | 결과 | 출력 |
|---|---|---|
| 현재 코드 그대로(사본) | 54 통과 | — |
| `flushSync(()=>setState(null))` 삭제 | 49 통과, 5 실패 | `mutation-no-clear-output.txt` |
| `flushSync` 없이 `setState(null)` | 49 통과, 5 실패 | `mutation-no-flushsync-output.txt` |

두 변이 모두 같은 5개가 실패했다.

- 목록·상세 × 로그아웃·다른 고용주 4개
- 전체 번호 표시 중 탭 숨김 1개

따라서 남은 보호 경로가 깨지면 현재 테스트가 잡는다. 특히 같은 이벤트 처리 안의 즉시 제거(`flushSync`)도 구분한다.

## 5. 결함·관찰

- 운영 결함은 찾지 못했다. FIX_REQUEST는 만들지 않았다.
- 관찰 LF-1: 숨김 중 표시를 막는 장치가 상태 비우기 하나로 줄었다.
  - 지금은 숨김 뒤 새 상태가 생기는 경로가 모두 막혀 있다. 진행 중 요청은 abort로 무시되고, 숨김 중에는 새 조회와 `refresh`를 시작하지 않는다. 그래서 동작 차이는 없다.
  - 나중에 숨김 중 상태를 설정하는 경로가 추가되면, 렌더 단계에서 막는 보조 장치가 없다는 점을 고려해야 한다.
  - 4절의 변이 확인으로 현재 테스트가 상태 비우기 회귀를 잡는 것은 확인했다.
- 관찰 LF-2: `hidden`의 초깃값은 렌더 중 `document.visibilityState`를 읽는다(`useRef(...)` 초깃값). 이번 ESLint 보완 범위 밖이며, 수정 측이 정적 검사 통과를 보고했으므로 참고로만 적는다.

## 6. 로그 줄 끝 공백

- `node-run1-output.txt`: 줄 끝 공백 0줄, 정리하지 않았다(sha1 `f91dadbf1ae3140da4eb27c2fec419a803d2aa70`).
- 변이 로그 2개는 Node assertion diff의 공백만 있는 줄이 각각 2줄 있었다. 줄 끝 공백만 제거했다.
  - `mutation-no-clear-output.txt`: 원본 `2d2a7d066f2845aa2c210686b5f46f0a144b50c6` → 정리 후 `954e2ff119d8b179076f02d67ae3c5b91b69048f`
  - `mutation-no-flushsync-output.txt`: 원본 `74a644bcb4ea7f17b6c391d0e6f1e28c6072809f` → 정리 후 `65739bd2cc44c268a753f4037be776a2e8f95025`
- 이 보고서에는 줄 끝 공백이 없다.

## 7. 보존

실행 전후를 비교했다.

- 운영 파일 463개의 해시가 같다.
- 인덱스 해시 `7e4cd3e4…d8cd`가 같다. HEAD `5393dcd`, 스테이징 0이다.
- `git status` 출력이 같다. 새 폴더는 이미 미추적인 `pr75-p2-recheck/` 아래에 있다.
- 검증자가 바꾼 파일은 이 폴더의 기록뿐이다. 테스트·운영 코드는 바꾸지 않았다.
- 하지 않은 것
  - 공고 등록·선정 worktree 접근
  - 실제 서버·DB 사용
  - 통합·전체 테스트, 다른 테스트 파일
  - 커밋·푸시

## 8. 검증 범위 밖

- 모의 fetch와 jsdom으로 돌린 단위 테스트다. `visibilityState`·`hasFocus`는 모의했다.
- 실제 브라우저의 탭 전환·bfcache, 실제 세션·서버는 확인하지 않았다.
- ESLint·tsc는 다시 실행하지 않았다. 정적 검사 통과는 수정 측 보고다.
- GitHub CI와 PR #75 원격 상태는 확인하지 않았다.
