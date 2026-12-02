# PR #93 개인별 취소 R-1·R-2 추가 수정 재검증 보고서

- 일자: 2026-12-02 / 검증자: Claude(단위 수준, 모의 HTTP·jsdom)
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-work-cancellation\wonday`, 브랜치 `codex/farm-work-cancellation`
- HEAD `b7a254f`, 스테이징 0, 인덱스 해시: 모두 전후 동일. 미커밋 변경 목록도 전후 동일하다(검증자 테스트 1파일 내용만 바뀜).
- 운영 코드(src) 해시 전후 동일. 같은 날짜 폴더의 기존 기록 77개 해시 전후 동일.
- **기존 274/281 결과(pr93-feedback-recheck/)는 수정 전 기록이다. 이번 수치와 합산하지 않는다.**

## 1. 결론

- 기존 실패 7건(R-1 지원자 화면 3건, R-2 선정 화면·App 4건)이 모두 해결됐다. 기존 기대값은 바꾸지 않았다.
- 요청 수명, 정보 보호, 403 처리, 선정·연락처·포커스 검증이 모두 유지된다. 새 결함은 발견하지 못했다.
- 최종 묶음(요청 8파일, `--test-concurrency=1`): **288/288 통과**, fail 0, skipped 0, todo 0.
- tsc(`--noEmit --incremental false`) 0, ESLint `--no-cache`(관련 src 4 + 테스트 7) 0. 둘 다 출력 없음.

## 2. 파일별 최종 결과(단독 순차, per-file-final/)

| 파일 | 최종 | 기준선(검증자 보강 전) | 비고 |
|---|---|---|---|
| farm-work-cancellation-api | 64/64 | 64/64 | |
| farm-work-cancellation-hook | 41/41 | 41/41 | |
| farm-work-cancellation-screen | 50/50 | 43/43 | 검증자 +7 |
| farm-work-cancellation-app | 17/17 | 17/17 | |
| farm-applicants-screen | 54/54 | 54/54 | R-1 3건 해결 |
| farm-applicants-app | 6/6 | 6/6 | 선택자 갱신 |
| farm-selection-screen | 50/50 | 50/50 | R-2 2건 해결 |
| farm-selection-app | 6/6 | 6/6 | R-2 2건 해결 |
| **묶음** | **288/288** | — | node-final-output.txt |

- 기준선(baseline/)은 Codex 수정 상태의 파일별 실행이며 8파일 모두 통과했다. 최종 수치와 합산하지 않는다.

## 3. 중점 확인

| # | 항목 | 결과 | 근거 |
|---|---|---|---|
| 1 | 기존 실패 7건 | 해결. applicants-screen "상세 영역 없음" 단언 3건과 selection 선택자 4건이 원래 기대값으로 통과 | baseline, per-file-final |
| 2 | 요청 수명 | 유지. POST 대기 중 같은 상세 GET에서 GET 먼저·POST 먼저 모두 신호 유지, 같은 패널·바깥 컨테이너 DOM, 성공 반영. 미확정 재확인·성공 후 자동 갱신 유지. 실제 이탈·상세 401·pagehide는 중단, 늦은 응답 미표시 | Codex 화면 테스트, 검증자 보강 7건 |
| 3 | 정보 보호 | 유지. 조회·실패·세션 확인 대기 중 `article.farm-applicant-detail`, 조작 영역, 선정, 연락처, 이름, 마스킹 번호 모두 없음. 같은 고용주는 새 조회 완료 뒤에만 복구. 다른 회원·로그아웃은 미노출 | applicants-screen, 검증자 hidden() |
| 4 | 403 처리 | 유지. 같은 고용주는 상세·선택·입력 유지. 다른 회원·인증 만료는 숨김. 선행 미확정과 최초 본문 유지. 새 CSRF 명시적 재시도만, 자동 POST 없음 | 기존 api·app·screen 테스트 |
| 5 | 선정·연락처·포커스 | 유지 | selection-*, applicants-*, 취소 화면 포커스 테스트 |

- 기존 상세 숨김 단언을 빈 컨테이너 허용으로 바꾸지 않았다. 바깥 컨테이너(`.farm-applicant-detail-host`)는 남지만 실제 상세 영역과 개인정보는 없다는 점을 따로 단언했다.

## 4. 코드 검토 요약

- `ApplicantDetailView`는 항상 `div.farm-applicant-detail-host`를 렌더링한다.
  - 자식 순서: 로딩 안내 → 오류 → `article`(자료 있을 때) → 취소 패널 `div key="work-change-panel"`(세션 변경이 아닐 때) → 조작 `section`(자료 있을 때)
  - 조건부 자식이 자리를 유지하므로 패널 위치·키가 바뀌지 않는다.
- 조작 영역(선정, 연락처, '상세 새로 조회')은 조회 중 언마운트된다. 이전에 조회한 전체 연락처도 재조회 뒤 초기화된다(보호 쪽).
- Farm.css는 새 클래스에 기존 grid 배치를 적용한 것만 바뀌었다.
- 테스트 3파일은 선택자를 `.farm-applicant-detail > button`에서 `.farm-applicant-detail-host button`과 문구 조합으로 바꿨다. 동작 단언은 그대로다.
- 문서(`docs/farm-work-cancellation-api.md` 78~82행, `R1-R2-fix-notes.md`)의 설명이 코드와 일치한다.

## 5. 검증자 테스트 변경

`tests/farm-work-cancellation-screen.test.mjs` 끝에 describe "PR #93 R-1·R-2 재검증 보강" 7건을 추가했다.

1. POST 대기 + 재조회(GET 먼저): 대기 중 실제 상세·조작·선정·연락처·개인정보 없음, 바깥 컨테이너와 패널 같은 DOM, 완료 뒤 복구·성공
2. POST 대기 + 재조회(POST 먼저): 성공이 시작한 자동 갱신이 수동 GET을 대체(중단)한다. 대기 중 정보 숨김, 늦은 수동 GET 응답 무시
3. POST 대기 + 재조회 500: 정보 숨김, 요청 유지, '다시 조회' 뒤 복구, 같은 POST 결과
4. 미확정 → 재조회 대기: 정보 숨김, 재확인 경로 유지, 자동 POST 없음, 재확인 본문 = 최초 본문
5. 성공 뒤 자동 갱신 대기: 정보 숨김, 결과는 같은 패널에 유지
6. 재조회 대기 중 실제 이탈: POST 중단, 늦은 POST·GET 응답 미표시, 재진입 시 미확정
7. 재조회 대기 중 pagehide: POST 중단, 늦은 성공 미표시, 복귀 시 미확정·같은 내용 재확인만

Codex가 작성·수정한 테스트는 바꾸지 않았다.

## 6. 한계

- 모든 HTTP는 모의 fetch다. 실제 서버의 CSRF·역할 거절·세션, 실제 DB는 실행하지 않았다.
- React DOM 위치 유지, 포커스, pagehide·visibilitychange, inert는 jsdom 결과이며 실제 브라우저 결과가 아니다. CSS 시각 배치는 검증하지 않았다.
- 통합 테스트, 실제 브라우저 E2E, 전체 npm test, 변이 검사는 실행하지 않았다. 다른 worktree(CHANGE-04, PR #94)에는 접근하지 않았다.
- 요청 8파일 외 테스트는 실행하지 않았다. 바뀐 FarmApplicants.tsx를 쓰는 다른 테스트가 있을 수 있어 이유만 남긴다(OBSERVATIONS O-4).

상세: DEFECTS.md, OBSERVATIONS.md, commands.txt
