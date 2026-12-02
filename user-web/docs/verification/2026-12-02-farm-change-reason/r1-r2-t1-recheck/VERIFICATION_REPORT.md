# CHANGE-04 R-1·R-2·T-1 수정 재검증 보고서

- 일자: 2026-12-02 / 검증자: Claude(단위 수준, jsdom·모의 fetch)
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-change-reason\wonday`, 브랜치 `codex/farm-change-reason`
- HEAD `ef3d3a2`, 스테이징 0, 인덱스 해시: 모두 전후 동일. 미커밋 변경 목록도 전후 동일하다(검증자 테스트 1파일 내용만 바뀜).
- 운영 코드(src) 해시 전후 동일. 같은 날짜 폴더의 기존 기록 86개 해시 전후 동일.
- **기존 304/312 결과(d1-d3-recheck/)는 수정 전 기록으로 보존한다. 이번 수치와 합산하지 않는다.**

## 1. 결론

- 기존 실패 8건이 모두 해결됐다. 기존 상세 숨김 단언은 약화되지 않았다.
  - 지원자 화면 상세 숨김 3건, 선정 화면·App 선택자 4건, 변경 App 호출 버튼 포커스 1건이다.
- 요청 수명, 정보 보호, 포커스, 이전 성공·미확정 보존, 회원·역할별 숨김이 모두 유지된다. 새 결함은 발견하지 못했다.
- 최종 묶음(요청 12파일, `--test-concurrency=1`): **319/319 통과**, fail 0, skipped 0, todo 0.
- tsc(`--noEmit --incremental false`) 0, ESLint `--no-cache`(관련 src 4 + 테스트 7) 0. 둘 다 출력 없음.

## 2. 파일별 최종 결과(단독 순차, per-file-final/)

| 파일 | 최종 | 기준선(검증자 보강 전) | 비고 |
|---|---|---|---|
| farm-change-reason-api | 63/63 | 63/63 | |
| farm-change-reason-hook | 49/49 | 49/49 | |
| farm-change-reason-screen | 20/20 | 20/20 | T-1 단언은 Codex가 갱신(O-1) |
| farm-change-reason-app | 11/11 | 11/11 | T-1 1건 해결 |
| farm-change-reason-regressions | 4/4 | 4/4 | |
| farm-change-reason-d1-d3-recheck | 22/22 | 15/15 | 검증자 +7 |
| farm-applicants-screen | 54/54 | 54/54 | R-1 3건 해결 |
| farm-applicants-app | 6/6 | 6/6 | 선택자 갱신 |
| farm-selection-screen | 50/50 | 50/50 | R-2 2건 해결 |
| farm-selection-app | 6/6 | 6/6 | R-2 2건 해결 |
| farm-app-history-screens | 24/24 | 24/24 | |
| farm-app-history-app | 10/10 | 10/10 | |
| **묶음** | **319/319** | — | node-final-output.txt |

- 기준선(baseline/)은 Codex 수정 상태의 파일별 실행이며 12파일 모두 통과했다. 최종 수치와 합산하지 않는다.

## 3. 중점 검증

| # | 항목 | 결과 | 근거 |
|---|---|---|---|
| 1 | 기존 실패 8건 | 해결. applicants-screen 원래 단언 통과, selection 4건 통과, App 호출 버튼 포커스 통과 | baseline, per-file-final |
| 2 | 요청 수명·정보 보호 | 유지. 상세 GET과 재확인 PUT의 완료 순서를 바꿔도(GET 먼저·PUT 먼저) 같은 패널·신호·결과 유지. 조회 중 실제 상세·조작·선정 영역, 이름·마스킹 번호·약정 숨김. 실제 이탈·인증 차단은 중단·늦은 응답 차단 | regressions, d1-d3 D-2, 검증자 보강 1·5·6 |
| 3 | 포커스 | 유지. 저장 성공 닫기 → 호출 버튼, 상세 재조회 대기·완료 뒤에도 같은 버튼. 호출 버튼 비활성(저장 중 Escape, 미확정 뒤 '돌아가기')이면 현재 패널. 사용자 이동 포커스 유지. body로 옮긴 뒤 재마운트·재진입해도 이동 없음. Tab·Shift+Tab·Escape·inert 유지 | Codex 화면·App, 검증자 보강 1~4 |
| 4 | 이전 성공·미확정 보존 | 유지. 이전 성공 → 409·403·전송 중 이탈에서 보존. 선행 미확정 → /me·CSRF 실패·기본 403에서 최초 본문·버전·미확정 유지. 명시적 같은 요청 재확인으로 복구. 복귀·재인증·재조회만으로 자동 PUT 없음 | hook, regressions, d1-d3, 검증자 보강 7 |
| 5 | 회원·역할별 숨김 | 유지. 같은 고용주 기본 403은 상세·작성 내용 유지. 역할 거절·다른 회원·로그아웃은 숨김. 같은 ID WORKER에 EMPLOYER 성공·요청·설명 미노출. 원래 역할 복귀 시 새 GET 전 숨김, 확인 뒤 해당 범위 이력만 복구 | api, d1-d3 D-1·D-3 |

## 4. 코드 검토 요약

- `ApplicantDetailView`는 항상 `div.farm-applicant-detail-host`를 렌더링한다.
  - 자식 순서: 로딩 → 오류 → `article`(자료 있을 때) → `div key="change-reason-panel"` → 조작 `section`(자료 있을 때)
  - 패널 키는 `memberId:EMPLOYER:assignmentId`로 같은 상세 재조회에서 유지된다. 세션 변경이면 패널을 내린다.
- `FarmChangeReasonPanel`의 입력창 정리 효과는 저장해 둔 호출 버튼이 연결돼 있고 활성이면 그 버튼, 아니면 패널(`tabIndex=-1`)로 포커스를 돌린다.
- 훅·패널의 `focusRequests`·`requestFocus`·`takeFocus`는 src 전체에서 검색되지 않는다(제거 확인).
- 문서(`docs/farm-change-reason-api.md`, `R1-R2-T1-fix-notes.md`) 설명이 코드와 일치한다.

## 5. 테스트 변경

검증자 추가:
- `tests/farm-change-reason-d1-d3-recheck.test.mjs` 끝에 describe "R-1·T-1 재검증 보강(App)" 7건을 추가했다.
  1. 저장 성공 → 상세 재조회 대기 중·완료 뒤 같은 호출 버튼 포커스, 대기 중 실제 상세·개인정보·약정·선정 숨김, 패널·바깥 컨테이너 같은 DOM
  2. PUT 대기 중 Escape(호출 버튼 비활성) → 패널로 복원, 요청 유지, 늦은 성공이 포커스를 옮기지 않음
  3. 미확정 뒤 '돌아가기'(호출 버튼 비활성) → 패널로 복원
  4. 저장 성공 → body로 이동 → 목록·재진입 → 이전 저장 때문에 포커스 이동 없음
  5·6. 미확정 → 같은 요청 재확인 PUT 대기 + 상세 재조회 대기, GET 먼저·PUT 먼저 → 같은 본문, 요청·패널 유지, 조회 중 실제 상세 없음, 결과 반영, 자동 PUT 없음
  7. 상세 재조회 대기 중 blur·focus 복귀 → 자동 PUT 없음, 실제 상세는 새 조회 뒤에만

Codex가 검증자 파일을 수정한 부분(codex-edits-to-verifier-tests/):
- d1-d3-recheck: D-2 두 테스트에 "실제 상세 영역 없음·바깥 컨테이너 유지" 단언을 추가했다. 강화이며 약화가 아니다.
- screen: 저장 성공 포커스 테스트의 기대를 "재마운트 뒤 패널"에서 "호출 버튼 복원 + 재진입 시 body 유지"로 바꿨다. T-1 결정(호출 버튼 복원, 예약 제거)에 따른 사양 변경으로 판단한다(OBSERVATIONS O-1).

## 6. jsdom 검증과 실제 브라우저 검증의 구분

- 모든 결과는 jsdom과 모의 fetch 기준이다. 실제 브라우저에서는 실행하지 않았다.
- 포커스는 jsdom의 `document.activeElement`로만 확인했다. 실제 브라우저의 포커스 표시, 스크린 리더 낭독, 탭·창 전환 시 포커스 동작은 검증하지 않았다.
- inert, Tab 순환, pagehide·visibilitychange, React DOM 위치 유지도 jsdom 동작이다. CSS 시각 배치는 확인하지 않았다.
- 실제 서버(CSRF 필터·본문 없는 403·역할 거절 JSON·세션), 실제 DB, 통합 테스트, 실제 브라우저 E2E, 전체 테스트, 변이 검사는 실행하지 않았다. 다른 worktree(PR #93·#94)에는 접근하지 않았다.

상세: DEFECTS.md, OBSERVATIONS.md, commands.txt
