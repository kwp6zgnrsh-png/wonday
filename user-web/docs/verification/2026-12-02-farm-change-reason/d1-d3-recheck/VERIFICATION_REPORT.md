# CHANGE-04 D-1·D-2·D-3 수정 및 회귀 테스트 전환 재검증 보고서

- 일자: 2026-12-02 / 검증자: Claude(단위 수준, 모의 HTTP·jsdom)
- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-change-reason\wonday`, 브랜치 `codex/farm-change-reason`, HEAD `ef3d3a2`(전후 동일), 스테이징 0(전후 동일)
- 운영 코드 해시 전후 동일(src-hashes-before/after). 상위 폴더 기존 기록 38개 해시 전후 동일.
- 수정 전 기록(기존 323개 통과·재현 4개 실패)은 이번 수치와 **합산하지 않았다**.

## 1. 결론

- D-1·D-2·D-3 수정의 보호 동작(집중 확인 1~8)은 모두 충족했다. 9번은 개인정보 노출은 없지만 기존 보호 기대값 일부를 위반한다(R-1).
- 최종 묶음: **304/312 통과, 실패 8, skip 0, todo 0**. tsc 0, ESLint 0.
- 실패 8건의 분류:
  - R-1: 지원자 화면 3건(확인 대기 중 빈 상세 영역 잔존, 기존 보호 기대 위반)
  - R-2: 선정 화면·앱 4건(DOM 선택자 불일치, 선정 동작은 정상)
  - T-1: 변경 App 1건(저장 뒤 포커스 위치가 호출 버튼, 요구사항상 허용 범위, 결정 필요)
- 회귀 테스트 전환 파일(`farm-change-reason-regressions`)은 일반 묶음에 포함해 4/4 통과했다.

## 2. 파일별 최종 결과(단독 순차 실행, per-file-final/)

| 파일 | 통과/전체 | 비고 |
|---|---|---|
| farm-change-reason-api | 63/63 | |
| farm-change-reason-hook | 49/49 | |
| farm-change-reason-screen | 20/20 | 검증자 테스트 원장 키 1곳 갱신(O-3) |
| farm-change-reason-app | 10/11 | T-1 |
| farm-change-reason-regressions | 4/4 | 일반 묶음 포함 |
| farm-change-reason-d1-d3-recheck(검증자 신규) | 15/15 | |
| farm-applicants-screen | 51/54 | R-1 |
| farm-applicants-app | 6/6 | |
| farm-selection-screen | 48/50 | R-2 |
| farm-selection-app | 4/6 | R-2 |
| farm-app-history-screens | 24/24 | |
| farm-app-history-app | 10/10 | |
| **묶음(--test-concurrency=1)** | **304/312** | node-final-output.txt |

- 기준선(baseline/)은 검증자 보강 전 상태다. screen이 19/20(원장 키 형식)이었고 나머지는 위와 같다. 신규 파일은 아직 없었다. 기준선은 최종 수치와 합산하지 않는다.

## 3. 집중 확인 1~9

| # | 항목 | 결과 | 근거 |
|---|---|---|---|
| 1 | 본문 없는 PUT 403 + 같은 고용주 | 충족: 상세·입력창·작성 내용 유지, 비교 전 저장 비활성, 새 CSRF로 같은 본문 저장 | recheck D-1, api, regressions |
| 2 | 역할 JSON 403, 다른 회원·로그아웃 | 충족: 숨김(같은 고용주 `/me`여도 역할 거절은 숨김) | recheck D-1, api |
| 3 | 미확정 → 재확인 403 | 충족: 미확정 유지, 3번째 PUT 본문 = 첫 본문, 이후 성공 | recheck D-1 |
| 4 | 이전 성공 → 409/403/전송 중 이탈 | 충족: 409·같은 고용주 403은 보존, 다른 회원 403은 숨김, 이탈은 중단 후 미확정+이전 성공 | recheck 이전 성공 |
| 5 | GET/PUT 순서 | 충족: 완료 순서와 무관하게 유지 | regressions, hook |
| 6 | 이탈·세션 변경 | 충족: 상세 401이면 패널 제거, PUT 중단, 늦은 응답 미표시 | recheck D-2 |
| 7 | 역할 변경 | 충족: 같은 ID 근로자에게 고용주 성공·입력·안내·미확정 비노출 | recheck D-3 |
| 8 | 원래 역할 복귀 | 충족: 새 GET 전 숨김, 뒤에 이전 성공 복구 | recheck D-3 |
| 9 | 로딩 중 개인정보·선정 선택자 | 부분: 개인정보·선정 영역은 숨김, 같은 패널 DOM 유지. 다만 빈 상세 영역 잔존(R-1), 선택자 불일치(R-2) | recheck D-2, applicants/selection |

- App 테스트 요청 사항: 같은 패널 유지, 성공 안내, 명시적 최신 GET 뒤 이전 성공 보존 단언은 그대로 두었고 통과했다. 포커스 단언만 실패한다(T-1).

## 4. 테스트 변경(검증자)

- 신규 `tests/farm-change-reason-d1-d3-recheck.test.mjs` 15건: D-1 5, 이전 성공 4, D-2 3, D-3 3
- `tests/farm-change-reason-screen.test.mjs`: 원장 키 문자열만 갱신했다. 기대값은 유지했다.
- Codex 테스트(api, hook, app, regressions, applicants, selection, app-history)는 수정하지 않았다.

## 5. 한계

- 모의 HTTP: 실제 서버의 CSRF 필터, 본문 없는 403, 역할 거절 JSON, 세션은 실행하지 않았다.
- jsdom: React 위치 유지, 포커스, pagehide·visibilitychange, inert는 실제 브라우저 결과가 아니다.
- 통합 테스트, E2E, 전체 npm test, 변이 검사는 실행하지 않았다. 다른 worktree(PR #93·#94)에는 접근하지 않았다.

## 6. 제안

1. R-1: 패널 위치용 바깥 컨테이너는 유지하고 `article.farm-applicant-detail`은 자료가 있을 때만 렌더링한다.
2. R-2: 선정 테스트 선택자를 구조 독립적으로 갱신하거나 버튼 위치를 복원한다.
3. T-1: 저장 뒤 포커스 정답(호출 버튼 또는 패널)을 정하고 테스트나 구현 한쪽을 맞춘다. 남는 포커스 예약(O-2)도 함께 정리한다.

상세: DEFECTS.md, OBSERVATIONS.md, commands.txt
