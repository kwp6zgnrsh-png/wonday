# 이력서 main 통합 M-1 수정 재검증 (2026-12-04)

- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-resume\wonday`, 브랜치 `codex/farm-resume`
- HEAD `d7f600be`, MERGE_HEAD `fa3156f0` (병합 커밋 대기). 전후 같음. 병합 완료·취소 안 함.
- 스테이징 313개, 인덱스 해시 `f2c1459a…` 전후 같음. 커밋·푸시·스테이징 변경 없음.
- 검사 대상 소스: `FarmServerResume.tsx` (13:45 수정본). 이전 확인(10:53본) 결과는 재사용하지 않음.

## 결론

M-1(저장 성공 뒤 입력창 접힘)은 해결됐습니다. 새 결함 1건(M-2, P3)이 있습니다.

## 실행 결과 (각 파일 따로 실행, 합산 안 함)

환경: `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-resume/m1-recheck/.vite-cache-tmp` (끝나고 지움), `FARM_TEST_VITE_CONFIG_LOADER=runner`.
명령: `node --test tests/<파일>.test.mjs` (user-web 폴더에서).

| 파일 | 실행 | 종료 코드 | 통과/전체 | skip | todo | 로그 |
|---|---|---|---|---|---|---|
| farm-resume-screen | 1차 (보완 전) | 0 | 20/20 | 0 | 0 | logs/run1 |
| farm-resume-screen | 2차 (보완 뒤, 최종) | 0 | 25/25 | 0 | 0 | logs/run2-screen |
| farm-resume-app | 1차 | 0 | 15/15 | 0 | 0 | logs/run1 |
| farm-resume-main-integration | 1차 | 0 | 3/3 | 0 | 0 | logs/run1 |
| farm-salary-app | 1차 | 0 | 12/12 | 0 | 0 | logs/run1 |

기타 검사:
- 타입 검사 `tsc --noEmit -p tsconfig.json`: 종료 0 (logs/tsc.log)
- 린트 `eslint src/domains/farm/components/FarmServerResume.tsx`: 종료 0, 오류 0, 경고 0 (logs/eslint.log). 이전 경고 1건(12행)은 사라짐.
- 문법 `node --check`: 4개 파일 모두 0 (logs/node-check.log)

## 확인한 동작

| 항목 | 결과 | 근거 |
|---|---|---|
| 저장 성공 → 접힘, 다시 열면 서버 내용 | 통과 | main-integration 3/3, salary-app 12/12 |
| 실패·미확정 → 창과 초안 유지 | 통과 | main-integration, screen 보완 검사 |
| 이전 성공·최초 요청 유지 | 통과 | screen, app 기존 검사 |
| 세션 차단 → 내용 숨김 | 통과 | screen 기존 검사 |
| 계정/역할 변경 → 이력서 숨김 | 이번에 확인 안 함 | 해당 검사는 hook·api 파일에 있고, 이번 실행 범위가 아님 |
| 저장 중 닫고 다시 연 새 편집기 → 늦은 성공에 안 닫힘 | 통과 | screen 보완 검사 |
| 화면 숨김·언마운트 뒤 늦은 성공 → 안 접힘 | 통과 | screen 보완 검사 |
| 키보드 저장 성공 → 초점이 "이력서 수정" 버튼 | 통과 | screen 보완 검사 |
| 저장 중 밖으로 옮긴 초점 → 빼앗지 않음 | 통과 | screen 보완 검사 |
| 스크롤 복원 | 통과 | app R-4 기존 검사 |
| 저장 중 초점이 body로 빠진 경우 | **실패 (M-2)** | repro/edges.test.mjs B |

## 보완한 검사 (farm-resume-screen.test.mjs 끝에 5개 추가)

원본 사본: `repro/farm-resume-screen.before.mjs`. 기존 검사와 기대값은 고치지 않았습니다.

1. `[회귀 M-1] 키보드 저장 성공은 접히고 초점은 이력서 수정 버튼`
2. `[회귀 M-1] 저장 실패·미확정(null)은 접지 않음`
3. `[회귀 M-1] 저장 중 닫고 다시 연 새 편집기는 이전 세대의 늦은 성공에 닫히지 않음`
4. `[회귀 M-1] 저장 중 밖으로 옮긴 초점은 성공 뒤에도 빼앗지 않음`
5. `[회귀 M-1] 화면 숨김·언마운트 뒤 늦은 성공은 접지 않음`

## 결함

### M-2 (P3) 저장 중 초점이 body로 빠지면 저장 뒤 초점이 돌아오지 않음

- 재현: `repro/edges.test.mjs`의 B (logs/probe/edges-2.log, 종료 1). 키보드로 저장 → 응답을 기다리는 동안 초점이 body로 이동 → 저장 성공 → 창은 접히지만 초점은 body에 남음.
- 원인: 61행은 응답 시점에 초점이 저장 버튼에 그대로 있을 때만 초점 복원을 예약합니다. 하지만 30행의 복원 로직은 body도 허용합니다. 열기·닫기 버튼은 이미 body 경우를 처리하는데, 저장만 빠졌습니다.
- 영향: 저장 중에는 버튼이 비활성화됩니다. 브라우저가 비활성 버튼에서 초점을 body로 옮기면 키보드 사용자는 저장 뒤 위치를 잃습니다. 실제 브라우저에서 그렇게 동작하는지는 확인하지 않았습니다 (jsdom은 비활성 버튼의 초점을 유지).
- 정식 테스트 파일에는 넣지 않고 재현 파일에만 남겼습니다.

### 참고 (결함 아님)

- `repro/edges.test.mjs` F: 구성요소만 떼어 놓고 보면 "저장 중 세션 차단 → 복구 → 늦은 성공"에 창이 접힙니다. 실제 훅(`useFarmResume.ts` 22행 `block`)은 차단 때 저장 요청을 끊고 null을 돌려주므로 실제 화면에서는 일어나지 않습니다. 훅과 함께 돌린 테스트는 하지 않았습니다.

## 한계

- 이 4개 파일만 실행했습니다. 훅·API 테스트, Java 테스트, 통합 테스트, 실제 브라우저는 돌리지 않았습니다.
- 운영 코드를 일부러 망가뜨려 보는 검사(변이 검사)는 하지 않았습니다.
- 공유 `node_modules/.vite`·`.vite-temp` 시각은 전후 같습니다 (10:18, 이전 작업에서 생긴 것).

## 전후 Git 상태

- before/, after/ 폴더에 브랜치·HEAD·인덱스 해시·status·파일 해시 기록.
- 바뀐 파일: `user-web/tests/farm-resume-screen.test.mjs` 1개 (after/changed-files.txt). status 목록 차이 없음 (이미 미추적 파일).
- 이 기록 폴더 `m1-recheck/`가 새로 생김.
