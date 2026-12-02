# 검증 보고서: 모집 마감 PR 피드백 3건 수정 재검증 (2026-12-02)

- 작성: 독립 검증(Claude)
- 대상: `C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday`, 브랜치 `codex/farm-recruitment-close`
- HEAD: `f99f589`(feat: 일반 모집 마감 API 프런트 연결)에 미커밋 수정이 얹힌 상태
  - 운영 코드 3개: Detail, Panel, 훅
  - 테스트 3개
  - 계약 문서 1개
- 성격: React/jsdom·모의 fetch 단위 테스트와 타입 검사·ESLint 결과다. 다음은 검증하지 않았다.
  - 실제 브라우저(포커스·inert)·서버·DB·Security
  - 통합 테스트와 main 통합 후 상태
- 이전 실행 수치(149·44·99 등)와 합산하지 않는다.

## 1. 결론

| 수정 | 판정 | 근거 |
|---|---|---|
| 1. 미확정 후 TARGETS_CHANGED 복구 | 해결 | 미확정 → 같은 키 409 TARGETS_CHANGED → 미확정 해제 → 새 preview·새 확인창 → 새 키·새 확인값 성공. 다른 재확인 거절(409 4종·404·400·401·403·/me·CSRF)은 미확정을 유지한다. 성공 영수증은 최초 결과로 표시한다. 변이 G1·G2 검출 |
| 2. 일시적인 세션 확인의 차단 범위 | 해결 | /me 대기·500 동안 마감만 차단되고, 공고·날짜·'이 날짜 지원자 조회'는 유지된다. 401·403·다른 회원은 상세 전체를 숨긴다. D-1 선정 보호도 유지된다. 변이 G3 검출 |
| 3. 마감 확인창 포커스 | **부분 해결, 결함 F-1** | inert, Tab·Shift+Tab 순환, 배경 포커스 되돌림, 한 날짜 잠금, Escape·돌아가기로 요청 없이 닫기, 이탈·실패·언마운트 뒤 잠금 해제는 확인했다(변이 G4·G5·G6·G8·G9·G10 검출). **닫을 때 포커스가 호출 버튼이 아닌 body로 간다**(F-1). |

## 2. 보존 확인

| 항목 | 전(11:02:35) | 후(11:13:16) |
|---|---|---|
| 브랜치·HEAD | codex/farm-recruitment-close · f99f589 | 같음 |
| 스테이징 | 0 | 0 |
| index sha256 | `e11aebb3…09c24` | 같음 |
| user-web/src 해시 144개 | src-hashes-before.txt | `cmp` 동일 |
| `git diff --check`(src·tests) | — | 통과 |

- 운영 코드·계약 문서는 수정하지 않았다.
- 커밋·푸시·병합·브랜치 전환은 하지 않았다.
- 다른 worktree는 수정하지 않았다. 연결된 node_modules는 읽기만 했다.
- Vite 캐시는 `user-web/.vite/pr-feedback-recheck`(절대 경로 지정)에 썼다.

## 3. 타입 검사·ESLint

| 항목 | 명령 | 결과 |
|---|---|---|
| TypeScript | `tsc -p tsconfig.app.json --noEmit --incremental false` | exit 0, 출력 없음 |
| ESLint | 변경 소스 3개 + 모집 마감 테스트 3개, `--no-cache` | exit 0, 출력 없음 |

`.mjs` 테스트에 대한 ESLint는 구문 확인 수준이다(설정상 ts·tsx에만 규칙 적용).

## 4. 테스트 결과

- 기준선(전달 상태, 순차 묶음): 107개, 통과 106, 실패 1(F-1과 같은 원인), exit 1
- 최종(검증자 보완 후, 파일별 단독 실행 `per-file-final/summary.txt`):

| 파일 | 테스트 | 통과 | 실패 | 취소 | skip | todo |
|---|---:|---:|---:|---:|---:|---:|
| farm-recruitment-close-hook.test.mjs | 35 | 35 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-screen.test.mjs | 41 | 38 | **3(F-1)** | 0 | 0 | 0 |
| farm-recruitment-close-app.test.mjs | 20 | 20 | 0 | 0 | 0 | 0 |
| farm-employer-app.test.mjs | 18 | 18 | 0 | 0 | 0 | 0 |
| farm-applicants-app.test.mjs | 6 | 6 | 0 | 0 | 0 | 0 |
| farm-selection-app.test.mjs | 6 | 6 | 0 | 0 | 0 | 0 |
| 합계 | 126 | 123 | 3 | 0 | 0 | 0 |

- 순차 묶음 공식 실행(`node-final-output.txt`)도 126/123/3, exit 1로 같다.
- 실패 3건:
  - 작업 측 "두 날짜: Tab·Shift+Tab 순환·배경 비활성·중복 창 차단·Escape 포커스 복원"
  - 검증자 "Escape로 닫으면 … 포커스 복원" 1건
  - 검증자 "돌아가기로 닫으면 … 포커스 복원" 1건
  - 모두 F-1 하나가 원인이다.
- 검증자 추가 19건: 훅 8건, 화면 11건

## 5. 중점 확인

| 항목 | 결과 | 테스트 |
|---|---|---|
| 미확정 → 명단 변경 → 같은 키 TARGETS_CHANGED → 해제 → 새 명단·새 확인창 → 새 키 성공 | 통과 | hook·screen "PR 리뷰" |
| 조회·확인창 진입만으로 자동 POST 없음(TARGETS_CHANGED 뒤 포함) | 통과 | hook 보완 "자동 POST 없음", screen |
| 성공 영수증은 현재 명단이 바뀌어도 최초 결과로 표시, 성공 건 재확인의 409는 성공 유지 | 통과 | screen "저장 성공·응답 유실", hook 보완 |
| TARGETS_CHANGED 외 재확인 실패는 미확정 보존 | 통과 | hook 보완 6건, 기존 /me·CSRF·401·403·IDEMPOTENCY_KEY_CONFLICT |
| /me 대기·500 중 마감만 차단, 지원자 조회 진입 유지 | 통과 | app "PR 리뷰: 마감 확인 차단 범위"(500), D-1 보완 |
| 401·403·다른 회원 확인 뒤 이전 정보 숨김 유지 | 통과 | app 같은 묶음(401·403·other), D-1 보완 |
| 포커스 이동으로 기존 선정 요청이 중단되거나 상세 위치가 사라지지 않음 | 통과 | app D-1 회귀 4건 |
| 두 날짜에서 확인창 하나만 | 통과 | 작업 측 테스트의 해당 단언, 검증자 "A 조회 중 B 클릭" |
| Tab·Shift+Tab 순환, 배경 포커스 차단 | 통과(jsdom 모의) | 검증자 "확인창 포커스 가두기" 2건 |
| Escape 닫기 | 통과 | 기존 Escape 테스트 |
| Escape·닫기 후 호출 버튼 포커스 복원 | **실패(F-1)** | 위 3건 |
| 취소·조회 실패·이탈·언마운트 뒤 다른 날짜 재준비 | 통과 | 검증자 "날짜 준비 잠금 해제" 7건 |
| 모집 마감의 이탈 취소·미확정·키 보존 | 통과 | 기존 hook·screen 테스트 |

## 6. 변이 확인(`mutation-output.txt`)

- 실행 위치: 저장소 밖 임시 사본. F-1 재현 3건은 제외했고, 기준 93/93 통과다.
- 검출된 변이 9종:
  - G1 TARGETS_CHANGED 미해제
  - G2 모든 409 해제
  - G3 상세 전체 숨김 복귀
  - G4 inert 미적용
  - G5 Tab 순환 제거
  - G6 잠금 검사 제거
  - G8 조회 실패 잠금 누락
  - G9 focusin 차단 제거
  - G10 Escape 처리 제거
- 검출되지 않은 1종: G7 이탈 시 잠금 해제 누락. 다른 정리 경로가 있는 동등 변이다(O-4).

## 7. 결함·관찰

- F-1(확정): `FIX_REQUEST.md`. 확인창을 닫을 때 포커스 복원 대상인 호출 버튼이 preview 조회 중 다시 만들어져 문서에서 떨어진다.
- 관찰 O-1~O-9: `OBSERVATIONS.md`
  - O-1: TARGETS_CHANGED 해제 전제
  - O-2: 다른 409의 미확정 유지
  - O-3: focus 확인 중 확인창 숨김·재표시
  - O-4: G7 동등 변이
  - O-5: jsdom 한계
  - O-6: 작업 측 기대값 변경 검토
  - O-7: 이전 d1-recheck 상태
  - O-8: 줄바꿈
  - O-9: DOM 단언 메모리

## 8. 미검증 범위

- 실제 브라우저의 포커스·inert·Tab 순서·스크린리더
- 실제 서버의 영수증 우선 조회와 잠금 순서. 소스 판독으로만 대조했다.
- API 테스트(`farm-recruitment-close-api.test.mjs`)와 지정 외 App 테스트, 전체 테스트, 통합 테스트
- F-1 수정 후 재검증

## 9. 작성·변경한 파일

- 테스트(현재 worktree, 미스테이징):
  - `farm-recruitment-close-hook.test.mjs`: "PR 피드백 재검증 보완: TARGETS_CHANGED 외 재확인 거절" 8건 추가
  - `farm-recruitment-close-screen.test.mjs`: "PR 피드백 재검증 보완" 3묶음 11건 추가(포커스 복원 대상 2, 날짜 준비 잠금 해제 7, 확인창 포커스 가두기 2)
  - 기존·작업 측 테스트의 기대값은 바꾸지 않았다.
- 기록(이 폴더):
  - VERIFICATION_REPORT.md, FIX_REQUEST.md, OBSERVATIONS.md, commands.txt, env.txt, meta.txt
  - preserve-before·after.txt, src-hashes-before·after.txt
  - node-baseline-output.txt, node-final-output.txt, per-file-final/
  - tsc-output.txt, eslint-output.txt, mutation-output.txt, mutation-script.sh
  - 테스트 로그는 줄 끝 공백을 제거해 저장했다.
