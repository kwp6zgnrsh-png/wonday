# 검증 보고서: CHANGE-05 날짜 전체 작업 취소 프런트 연결 단위 검증 (2026-12-02)

- 작성: 독립 검증(Claude)
- 대상
  - 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-recruitment-close\wonday`
  - 브랜치: `codex/farm-cancel-all`. 폴더 이름과 브랜치 이름이 다르다는 것을 확인했다.
  - HEAD: `ad06020`(PR #90 병합본)에 미커밋 구현이 얹힌 상태
- 구현 파일
  - 새 파일: `farmWorkCancelAllApi.ts`, `useFarmWorkCancelAll.ts`, `FarmWorkCancelAllPanel.tsx`, `farmEmployerModalOwners.ts`, `docs/farm-cancel-all-api.md`
  - 수정 파일: `FarmEmployerPostingDetail.tsx`, `FarmRecruitmentClosePanel.tsx`, `App.tsx`, `Farm.css`, `README.md`
- 서버 대조: `WorkCancellationAllApi`·`Service`·`Targets`·DTO·`WorkCancellationAllInput`·`CancellationInput` 소스를 읽기만 했다. 백엔드 테스트는 실행하지 않았다.
- 성격: React/jsdom·모의 fetch 단위 테스트, 타입 검사, ESLint 결과다. 다음은 검증하지 않았다.
  - 실제 브라우저(포커스·inert·Tab 순서·스크린리더)
  - 실제 서버·DB·Security 체인
  - 통합 테스트, 전체 테스트
- 이전 실행 수치와 합산하지 않는다.

## 1. 결론

**확정 결함은 없다.** 새 단위 테스트 4개 파일 193건과 기존 영향 범위 5개 파일 101건이 모두 통과했다. 지정한 5개 중점 영역의 요구를 확인했다.

변이 18종은 모두 검출됐다.
- M8은 1차에서 변이 적용에 실패해 재적용했다.
- M10은 1차에서 미검출이었다. 보완 테스트 1건을 추가한 뒤 검출됐다.

판단이 필요한 관찰 10건은 `OBSERVATIONS.md`에 있다. 주요 항목은 다음과 같다.
- O-1: 보조 재조회 실패 동안 날짜 목록과 결과가 보이지 않는다. 기존 조회 훅의 동작이다.
- O-2: 재확인 409 해제 조건을 서버 분기 순서와 대조했다. 문서 표현 하나는 소스와 다르다.
- O-4: 문구 오타 "전체 취소이"가 있다.

## 2. 보존 확인

| 항목 | 전(12:22:44) | 후(12:40:54) |
|---|---|---|
| 브랜치·HEAD | codex/farm-cancel-all · ad06020 | 같음 |
| 스테이징 | 0 | 0 |
| index sha256 | `9220526e…b84f8e` | 같음 |
| src 전체 + 계약 문서 + README 해시 153개 | src-hashes-before.txt | `cmp` 동일 |
| `git diff --check`(src·tests) | — | 통과 |

- 운영 코드와 계약 문서는 수정하지 않았다.
- 기존 테스트 파일 5개도 수정하지 않았다(`git diff -- user-web/tests` 없음).
- 스테이징·커밋·푸시·병합·브랜치 전환은 하지 않았다.
- 다른 worktree는 수정하지 않았다. 연결된 node_modules는 읽기만 했다.
- Vite 캐시는 `user-web/.vite/cancel-all-verification`(절대 경로 지정)에 썼다.
- 기존 보고서는 덮어쓰지 않았다.

## 3. 타입 검사·ESLint

| 항목 | 명령 | 결과 |
|---|---|---|
| TypeScript | `tsc -p tsconfig.app.json --noEmit --incremental false` | exit 0, 출력 없음 |
| ESLint | 관련 소스 7개와 새 테스트 5개, `--no-cache` | exit 0, 출력 없음 |

## 4. 테스트 결과

### 기존 영향 범위 기준선(전달 상태, 파일별 단독, `baseline/summary.txt`)

| 파일 | 테스트 | 통과 | 실패 | 취소 | skip | todo |
|---|---:|---:|---:|---:|---:|---:|
| farm-recruitment-close-screen | 51 | 51 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-app | 20 | 20 | 0 | 0 | 0 | 0 |
| farm-applicants-app | 6 | 6 | 0 | 0 | 0 | 0 |
| farm-selection-app | 6 | 6 | 0 | 0 | 0 | 0 |
| farm-employer-app | 18 | 18 | 0 | 0 | 0 | 0 |

### 최종(파일별 단독, `per-file-final/summary.txt`)

| 파일 | 구분 | 테스트 | 통과 | 실패 | 취소 | skip | todo |
|---|---|---:|---:|---:|---:|---:|---:|
| farm-work-cancel-all-api | 새 파일 | 93 | 93 | 0 | 0 | 0 | 0 |
| farm-work-cancel-all-hook | 새 파일 | 38 | 38 | 0 | 0 | 0 | 0 |
| farm-work-cancel-all-screen | 새 파일 | 44 | 44 | 0 | 0 | 0 | 0 |
| farm-work-cancel-all-app | 새 파일 | 18 | 18 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-screen | 기존(변경 없음) | 51 | 51 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-app | 기존(변경 없음) | 20 | 20 | 0 | 0 | 0 | 0 |
| farm-applicants-app | 기존(변경 없음) | 6 | 6 | 0 | 0 | 0 | 0 |
| farm-selection-app | 기존(변경 없음) | 6 | 6 | 0 | 0 | 0 | 0 |
| farm-employer-app | 기존(변경 없음) | 18 | 18 | 0 | 0 | 0 | 0 |
| 합계 | | 294 | 294 | 0 | 0 | 0 | 0 |

- 순차 묶음 공식 실행(`node-final-output.txt`)도 294/294, exit 0으로 같다.
- `invalid-attempt1-oom-*`는 변이 확인과 동시에 돌려 메모리 부족으로 화면 파일이 시작하지 못한 무효 실행이다. 공식 결과가 아니다.
- 새 공용 픽스처: `farm-work-cancel-all-support.mjs`(테스트 파일 아님)

### 기존 고정 호출 횟수 검사 보완에 대한 판단

- 기준선에서 기존 5개 파일은 그대로 통과했다. 새 훅의 focus `/me` 때문에 깨진 고정 횟수 검사는 없었다. 기존 `flow` 순서 단언은 클릭 경로에만 있다.
- 기존 App 테스트의 일회성 `/me` 응답(`fx.on`)은 이제 focus 리스너 중 하나만 받는다(O-3).
  - 기존 기대값을 약화하지 않으려고 기존 파일은 고치지 않았다.
  - 새 App 테스트가 모든 `/me` 호출에 같은 서버 상태(`meMode`)를 적용해 다음을 확인한다.
    - 두 패널이 함께 차단된다.
    - 상세 전체가 숨겨진다.
    - 같은 고용주를 확인한 뒤에만 복구된다.
    - 선정 요청과 지원자 상세가 유지된다.
- 지정 외 테스트 파일은 추가 실행하지 않았다.
  - 새 테스트는 기존 공용 도우미 `farm-login`·`apply`·`signup`·`employer`·`applicants`·`selection`·`recruitment-close-support`를 가져다 쓰지만 수정하지 않았다.

## 5. 중점 확인

| 영역 | 확인 내용 | 결과 | 근거(파일) |
|---|---|---|---|
| 1. API·CSRF·세션 | same-origin·no-store·redirect:error, 요청 전후 /me 같은 고용주, POST 직전 CSRF와 허용 헤더 이름(X-CSRF-TOKEN·X-XSRF-TOKEN)·비어 있지 않은 값 | 통과 | api |
| | 전처리 실패·중단·늦은 응답에서 POST 없음, 잘못된 성공 응답 18종은 미확정 처리 | 통과 | api, hook |
| | 키·토큰·사유가 URL·저장소·로그에 없음 | 통과 | 4개 파일 afterEach |
| 2. 사유·대상·응답 | 사유 3종, WEATHER일 때만 세부 4종 필수, 서버와 같은 공백 집합 정리(FEFF·NEL·ZWSP 유지), 빈 값 null | 통과 | api, screen |
| | 500 코드 포인트(이모지 500 허용·501 차단, 앞뒤 공백 경계) | 통과 | api, screen |
| | preview 중복(지원·근로자·근무 ID)·인원·상태·확인값 검사(잘못된 preview 20종) | 통과 | api |
| | OPEN·PAUSED·CLOSED 허용, REMOVED 차단, 0명·기존 취소자만 성공 | 통과 | api, screen |
| | 조기 종료·완료는 확인창에서 확정 차단 | 통과 | api, screen |
| | 단말 시계로 시작 차단 없음(2099년 시계), WORK_ALREADY_STARTED 안내 | 통과 | api, screen |
| | 응답의 새 취소·기존 취소·미선정 인원, 대상 ID 순서, 변경 ID 중복, 버전·시각을 최초 스냅샷과 대조 | 통과 | api |
| 3. 키·409·미확정 | 최초·동일 재요청 200, 같은 키·본문·사유 | 통과 | api, hook, app |
| | TARGETS_CHANGED에서 최신 명단·새 확인창·새 키 | 통과 | hook, screen, app |
| | 미확정 뒤 재확인이 해제 코드 5종으로 거절되면 복구 | 통과 | hook, screen |
| | IDEMPOTENCY_KEY_CONFLICT·WORK_STATE_CONFLICT·코드 없는 409·400·404·415·503은 미확정 유지 | 통과 | hook |
| | 재확인의 /me·CSRF 실패만으로 해제 없음 | 통과 | hook |
| | 성공 건은 재확인 409나 REMOVED에도 최초 결과 유지 | 통과 | hook, screen |
| | 이전 성공과 새 요청 상태 구분 | 통과 | hook |
| | 보조 집계 조회 실패로 결과를 지우지 않음 | 통과(O-1 참고) | app |
| | 재진입·확인창 표시·재인증 복구만으로 자동 POST 없음 | 통과 | hook, screen, app |
| | 코드별 해제 조건을 서버 분기 순서와 대조 | 판독 대조 | O-2 |
| 4. 정보 숨김·이탈 | 다른 회원·로그아웃·401·403에서 숨김, 같은 고용주 확인 뒤에만 복구(500으로 해제 안 됨) | 통과 | hook, app |
| | 일시 /me 대기·500은 두 패널만 차단하고 공고·날짜·지원자 조회 진입은 유지 | 통과 | app |
| | blur·pagehide·문서 숨김 때 전처리 취소, 전송 이력은 미확정 보존 | 통과 | hook, screen, app |
| | 늦은 응답·언마운트 뒤 상태 반영 없음 | 통과 | hook, screen |
| | 기존 선정 요청·지원자 상세 DOM 유지 | 통과 | app |
| 5. 확인창·모집 마감 영향 | 모집 마감↔전체 취소, 여러 날짜에서 확인창 동시 열림 없음(공유 잠금) | 통과 | screen, app |
| | 공유 busy | 통과 | screen, app |
| | 조회 실패·돌아가기·blur·문서 숨김·언마운트 뒤 잠금 해제 | 통과 | screen |
| | 배경 inert, Tab·Shift+Tab 순환(사유·세부 select, textarea 포함, 비활성 확정 제외), Escape·돌아가기·배경 클릭은 전송 없이 닫힘 | 통과(jsdom 모의) | screen |
| | 조회 중 같은 호출 버튼 유지·비활성, 닫으면 호출 버튼으로 복원, 버튼이 사라지면 같은 날짜 패널로 복원 | 통과 | screen |
| | 기존 모집 마감 화면·App 테스트 | 통과(51·20) | 기존 파일 |

## 6. 변이 확인(`mutation-output.txt`, `mutation-rerun-output.txt`)

| 변이 | 결과 |
|---|---|
| M1 재확인 WORK_STATE_CONFLICT도 미확정 해제 | 검출 |
| M2 재확인 TARGETS_CHANGED를 해제 목록에서 제거 | 검출 |
| M3 응답 새 취소 인원 대조 제거 | 검출 |
| M4 응답 대상 ID 순서 대조 제거 | 검출 |
| M5 설명 정규화를 String.trim으로 | 검출 |
| M6 길이를 UTF-16 길이로 | 검출 |
| M7 CSRF 헤더 이름 검사 제거 | 검출 |
| M8 POST 뒤 /me 확인 제거 | 검출(재실행. 1차는 적용 실패) |
| M9 이탈 시 전송 이력 미확정 보존 누락 | 검출 |
| M10 세션 차단 중 결과 숨김 제거 | 검출(보완 1건 추가 뒤 재실행. 1차 미검출) |
| M11 상세의 공유 busy 제거 | 검출(App) |
| M12 상세가 전체 취소 세션 변경 무시 | 검출(App) |
| M13 모집 마감이 별도 잠금 사용 | 검출 |
| M14 조기 종료·완료 확정 차단 제거 | 검출 |
| M15 포커스 순환에서 select·textarea 제외 | 검출 |
| M16 조회 중 호출 버튼 비활성 제거 | 검출 |
| M17 WEATHER 세부 필수 검사 제거 | 검출 |
| M18 미확정 중 새 요청 차단 제거 | 검출 |

## 7. 결함·관찰

- 확정 결함: 없음. `FIX_REQUEST.md`는 만들지 않았다.
- 관찰(`OBSERVATIONS.md`)
  - O-1: 보조 재조회 실패 시 날짜 목록이 사라져 결과도 일시적으로 보이지 않는다(기존 조회 훅의 동작)
  - O-2: 재확인 409 해제 조건과 서버 분기 순서 대조. 문서의 "WORK_STATE_CONFLICT는 영수증 조회 전에도" 표현은 cancel 소스와 다르다
  - O-3: 기존 App 테스트의 일회성 /me는 한 훅만 받는다. 그래서 새 App 테스트로 모든 훅을 확인했다
  - O-4: 문구 오타 "전체 취소이 처리됐을 수 있어요"
  - O-5: `cancelAllFarmWork`의 동기 예외
  - O-6: preview REMOVED는 확정을 눌러야 거절 안내가 나온다
  - O-7: 비JSON 500 preview의 안내 문구
  - O-8: 재표시된 확인창을 닫으면 포커스는 패널로 간다
  - O-9: 서버 시각 형식 가정
  - O-10: jsdom 한계

## 8. 미검증 범위

- 실제 브라우저의 포커스·inert·Tab 순서·select 동작·스크린리더
- 실제 서버의 영수증 우선 처리·잠금 순서·직렬화 형식. 소스 판독으로만 대조했다.
- 백엔드 테스트, 통합 테스트, 전체 npm test, 지정 외 테스트 파일
- 원 요청이 재확인보다 늦게 도착하는 네트워크 지연 사례(O-2)

## 9. 작성·변경한 파일

- 새 테스트(현재 worktree, 미스테이징)
  - `tests/farm-work-cancel-all-support.mjs`(공용 픽스처)
  - `tests/farm-work-cancel-all-api.test.mjs`(93)
  - `tests/farm-work-cancel-all-hook.test.mjs`(38)
  - `tests/farm-work-cancel-all-screen.test.mjs`(44)
  - `tests/farm-work-cancel-all-app.test.mjs`(18)
- 기존 테스트 파일은 수정하지 않았다.
- 기록(이 폴더)
  - VERIFICATION_REPORT.md, OBSERVATIONS.md, commands.txt, env.txt
  - preserve-before·after.txt, src-hashes-before·after.txt
  - baseline/, per-file-final/, node-final-output.txt·meta.txt
  - invalid-attempt1-oom-output.txt·meta.txt(무효 실행 보관)
  - tsc-output.txt·meta.txt, eslint-output.txt·meta.txt
  - mutation-script.sh·mutation-output.txt, mutation-script-rerun.sh·mutation-rerun-output.txt
- 로그와 기록은 줄 끝 공백을 제거해 저장했다.
