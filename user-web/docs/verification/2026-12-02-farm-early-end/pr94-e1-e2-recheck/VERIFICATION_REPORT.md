# PR #94 CHANGE-03 조기 종료 E-1·E-2 수정 재검증 보고서

- 일자: 2026-12-02 / 검증자: Claude(단위 수준, jsdom·모의 fetch)
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-work-early-end\wonday`, 브랜치 `codex/farm-work-early-end`
- **기존 178/186 결과(pr94-feedback-recheck/)는 수정 전 기록이다. 이번 수치와 합산하지 않는다.**

## 1. 결론

- 기존 실패 8건이 모두 해결됐다. 기존 "상세 영역 없음" 기대값은 그대로다.
  - 지원자 화면 빈 상세 3건, 조기 종료 E-1 재현 1건, 선정 화면·App 선택자 4건이다.
- 요청 수명, 포커스, 정보 보호, 선정·연락처 권한이 모두 유지된다. 새 결함은 발견하지 못했다.
- 최종 묶음(요청 6파일, `--test-concurrency=1`): **190/190 통과**, fail 0, cancelled 0, skipped 0, todo 0.
- tsc(`--noEmit --incremental false`) 0, ESLint `--no-cache`(src 2 + 테스트 5) 0. 둘 다 출력 없음.

## 2. 보존 상태(전후 비교)

| 항목 | 전 | 후 |
|---|---|---|
| HEAD | bee9f8f | 동일 |
| 스테이징 | 0 | 0 |
| 인덱스 sha256 | fcda3c82… | 동일 |
| 미커밋 변경 목록(8파일) | docs 1, src 2, tests 5 | 동일(기록 폴더만 추가) |
| 운영 코드 해시(src-hashes-*) | FarmApplicants.tsx `32f63539…`, Farm.css `3a4f1d00…` 포함 | cmp 동일 |
| 테스트 해시 | — | `farm-early-end-screen.test.mjs`만 변경(검증자 보강) |
| 기존 기록 69개 해시 | — | cmp 동일 |

## 3. 파일별 최종 결과(단독 순차, per-file-final/)

| 파일 | 최종 | 기준선(검증자 보강 전) | 수정 전 기록(참고, 합산 안 함) |
|---|---|---|---|
| farm-early-end-screen | 59/59 | 55/55 | 54/55 |
| farm-early-end-app | 15/15 | 15/15 | 15/15 |
| farm-applicants-screen | 54/54 | 54/54 | 51/54 |
| farm-applicants-app | 6/6 | 6/6 | 6/6 |
| farm-selection-screen | 50/50 | 50/50 | 48/50 |
| farm-selection-app | 6/6 | 6/6 | 4/6 |
| **묶음** | **190/190** | — | 178/186 |

## 4. 중점 검증

| # | 항목 | 결과 | 근거 |
|---|---|---|---|
| 1 | 기존 실패 8건 | 해결. 원래 기대값으로 통과 | baseline, per-file-final |
| 2 | 요청 수명 | 유지. POST 대기 중 같은 상세 GET에서 GET 먼저·POST 먼저 모두 신호·결과 유지. 미확정 상태에서 GET 대기 중 재확인해도 최초 종료 시각(14:00)·사유·본문 유지, 자동 POST 없음. 성공 후 자동 갱신 중 패널 유지. 실제 이탈·인증 차단(401)·pagehide는 중단하고 늦은 POST·GET 응답이 이전 화면이나 성공으로 표시되지 않음 | Codex·검증자 화면 테스트 |
| 3 | 포커스 | 유지. 확정 뒤 결과 패널 포커스가 상세·명단·공고 자동 재조회 대기 중과 완료 뒤에도 유지된다. 사용자가 옮긴 포커스는 유지된다. 확인창 Tab·Shift+Tab·Escape·inert·닫기 후 복원 검사도 통과했다 | Codex 화면·App, 검증자 보강 3 |
| 4 | 정보 보호 | 유지. 조회·세션 확인 대기·일시 오류 중 실제 상세 영역·조작 영역 없음. 이름·마스킹 번호·약정·선정·연락처 숨김. 바깥 컨테이너와 패널 유지가 개인정보 재노출로 이어지지 않음. 같은 고용주는 새 조회 뒤에만 복구, 다른 회원·로그아웃은 미노출. 성공·미확정 이력 보존과 계정 변경 숨김 유지 | applicants-screen, 검증자 보강 1~4, 기존 계정 변경 테스트 |
| 5 | 선정·연락처 권한 | 유지. 선택자만 `.farm-applicant-detail-host button` + 문구로 바뀌었고 동작·역할·인증 복구 단언은 그대로다 | selection-*, applicants-app, git diff |

## 5. 테스트 변경

검증자 추가:
- `tests/farm-early-end-screen.test.mjs` 끝에 describe "PR #94 E-1·E-2 재검증 보강" 4건을 추가했다.
  1. POST 대기 + 재조회 대기·일시 500: 실제 상세·조작·약정 없음, 바깥 컨테이너·패널 같은 DOM, 신호 유지 → '다시 조회' 뒤 복구·성공
  2. 미확정 → 재조회 대기(GET 먼저 완료) 중 재확인: 대기 중 실제 상세 없음, 최초 본문 유지, 자동 POST 없음
  3. 성공 뒤 자동 재조회 대기 중 실제 상세 없음, 결과 패널 포커스 유지 → 완료 뒤 상세 복구·포커스 유지
  4. 상세 재조회 401 → 개인정보·실제 상세·패널 없음, 세션 확인 전 자동 상세 GET·복구 없음

Codex가 검증자 블록을 수정한 부분(codex-edits-to-verifier-tests/):
- 기존 E-1 재현 테스트에 바깥 컨테이너 유지, POST 신호 유지, 복구 뒤 같은 패널·실제 상세·성공 표시 단언 5줄을 추가했다.
- 삭제·완화된 단언은 없다. 나머지 7건은 검증자 이전 판과 같다. 비교 기준인 이전 판은 이 세션 기록에서 복원했다.

## 6. jsdom 검증과 실제 브라우저 검증의 구분

- 포커스는 jsdom `document.activeElement`로만 확인했다. 페이지 이벤트(pagehide·pageshow·blur·focus)는 jsdom에서 수동 발생시켰다. DOM 존재·부재와 React 위치 유지도 jsdom 렌더링 결과다.
- 실제 브라우저에서는 실행하지 않았다. 포커스 표시, 화면 낭독, 탭·창 전환, CSS 배치(새 grid 클래스)의 시각 결과는 검증하지 않았다.
- 모든 HTTP는 모의 fetch다. 실제 서버·DB·외부 API, 통합 테스트, 실제 브라우저 E2E, 전체 테스트, 변이 검사, 시간 변환·API·훅 테스트는 실행하지 않았다.
- 다른 worktree(PR #93, CHANGE-04)에는 접근하지 않았다.

상세: DEFECTS.md, OBSERVATIONS.md, commands.txt
