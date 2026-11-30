# farm-apply 리뷰 P2 두 건 보완 재검증

- 검증일: 2026-11-30
- 검증자: Claude (독립 검증, 운영 코드·테스트 미수정)
- 결론: **지정 3개 파일 175개 테스트 모두 통과(종료 코드 0). 운영 코드 결함 없음 → FIX_REQUEST.md 미작성.** 확인 필요 관찰 사항 1건(7장)은 결함으로 분류하지 않았다.

## 1. 작업 위치 확인

| 항목 | 값 |
|---|---|
| 저장소 | `C:\Users\HCB\Desktop\wonday` |
| 브랜치 | `farm-apply` |
| HEAD | `5efe1810747ed998c3b17e55aa99fd24223e70af` (`docs: APP-02 main 통합 재검증 결과 기록`, 부모 `41f1f6d`) |
| 미커밋 수정(검증 대상) | `user-web/src/farmApplyApi.ts`, `useFarmApplication.ts`, `FarmPostingDetail.tsx`, `user-web/tests/farm-apply-hook.test.mjs`, `farm-job-screens.test.mjs`, `user-web/docs/farm-apply-api.md` |

- 요청서에 HEAD 지정은 없었다. 직전 검증 때 HEAD `41f1f6d` 위에 만든 main 통합 재검증 기록이 `5efe181`로 커밋되어 있었다(검증자가 커밋하지 않음). 브랜치 전환·병합·변경 이동은 하지 않았다.
- 기존 미추적 자료와 다른 worktree는 건드리지 않았다.
- `git diff -- user-web/src`의 해시를 실행 전후로 비교해 운영 코드가 바뀌지 않았음을 확인했다.

## 2. 실행 명령

```
cd C:\Users\HCB\Desktop\wonday\user-web
node --test tests/farm-apply-api.test.mjs tests/farm-apply-hook.test.mjs tests/farm-job-screens.test.mjs
```

- 실행 정보: `run1-command.txt` (브랜치·HEAD·Node 버전·시작/종료 시각·종료 코드)
- 전체 출력: `run1-output.txt` (마지막 줄에 종료 코드)
- 실행 1회(run1), 재실행 없음. 모든 HTTP는 기존 모의 fetch로 처리했고 실제 농업·보험 서버 요청은 없었다.

## 3. 파일별 결과 (이번 run1만 집계)

| 파일 | 실행 | 성공 | 실패 | 제외(skip/todo) | 비고 |
|---|---:|---:|---:|---:|---|
| `farm-apply-api.test.mjs` | 101 | 101 | 0 | 0 | 이번 변경 없음 |
| `farm-apply-hook.test.mjs` | 23 | 23 | 0 | 0 | 기존 15 + 회귀 8 |
| `farm-job-screens.test.mjs` | 51 | 51 | 0 | 0 | 기존 47 + 회귀 4 |
| **합계** | **175** | **175** | **0** | **0** | |

Node 요약: `tests 175 / suites 16 / pass 175 / fail 0 / cancelled 0 / skipped 0 / todo 0`, 종료 코드 0.

파일별 개수는 최상위 describe 그룹으로 나눴다(describe 이름은 파일별로 고유).
- API: 요청 형식과 순서 7, 입력값 거절 16, 세션 확인 8, CSRF 16, 요청 키 3, 성공 응답 검증 23, 오류 분류 28
- 훅: 최초 전송과 중복 차단 3, 미확정 결과와 같은 요청 재확인 12, 확정된 거절 후 새 지원 3, 계정·공고 변경과 늦은 응답 4, 요청 키 보관 범위 1
- 화면: farmJobPresentation 변환 13, FarmPostingDetail 상세 화면 12, FarmPostingDetail 지원 접수 (APP-02) 17, 목록 화면 서버 모드 9

이 수치는 이번 실행만의 결과다. APP-02 187개, main 통합 128개 등 이전 기록과 합산하지 않는다.

## 4. P2 두 건의 회귀 검증 결과 (자동 테스트)

### P2-1 재확인 전처리 실패로 최초 미확정 상태가 풀림

| 테스트 | 결과 |
|---|---|
| 훅: 최초 POST 미확정 → 재확인 전처리 실패(CSRF 500 / CSRF 403 / `/me` 통신 실패 / `/me` 401) → 미확정·키 유지 → 재확인 200 (4개) | 통과 |
| 훅: 미확정 이후 같은 요청 POST의 명시적 조건 거절(409 SCHEDULE_TERMS_CHANGED)은 전처리 실패와 구분해 새 조건 확인 허용 | 통과 |
| 훅: 확인된 성공의 일시적 재확인 실패(500)는 새 미확정으로 만들지 않아 reset·새 키 지원 가능 | 통과 |
| 화면: 최초 POST 미확정 후 CSRF 500 / `/me` 통신 실패에도 같은 키 확인·날짜 잠금 유지, 이후 200 복구 (2개) | 통과 |

단언으로 확인된 내용:
- 중간 실패 호출의 `error.requestSent=false`, `error.outcomeUnknown=false`와 별개로 훅 `phase`는 `uncertain`으로 유지된다.
- 전처리 실패 동안 재확인 POST는 보내지 않고, `reset()` 후에도 `uncertain`이며, 새 일정 `submit()`은 `null`을 반환하고 POST하지 않는다.
- 화면에서는 날짜·지원 버튼·"최신 일정 다시 조회"가 비활성이고 "최신 조건 확인하고 다시 선택" 버튼이 없다.
- 이후 재확인 POST의 Idempotency-Key와 본문(일정·조건 버전)은 최초 POST와 같고, 200 결과로 "기존 접수 결과 확인"이 표시되며 완료 콜백은 200 한 번이다.
- 같은 키 POST가 명시적 409 거절로 끝나면 `requestSent=true`, `phase=rejected`가 되고 reset으로 idle이 된다.

### P2-2 계정 변경 후에도 기존 성공 결과가 표시됨

| 테스트 | 결과 |
|---|---|
| 훅: 성공 후 다른 회원 / 로그아웃 감지 → receipt 숨김 유지 → 동일 회원 재확인 성공 때만 다시 표시 (2개) | 통과 |
| 화면: 성공·상세 조회 완료 후 다른 회원 / 로그아웃 감지 시 receipt 숨김·로그인 경로 유지·동일 회원 확인 뒤 복구 (2개) | 통과 |

단언으로 확인된 내용:
- 감지 뒤 훅의 `sessionBlocked=true`, 공개 `result=null`이 된다. 다른 회원·로그아웃 세션으로는 POST하지 않는다.
- reset·새 지원이 막힌다.
- 화면에서 receipt, "지원 번호 9001", "접수 시각"이 사라진다. 완료 콜백은 추가로 호출되지 않는다. 날짜·지원 버튼이 비활성이다.
- "로그인 상태 다시 확인" 버튼은 유지되고 누르면 세션 확인 콜백이 1회 호출된다. 클릭만으로 결과가 다시 보이지 않는다.
- 이후 `/me` 통신 실패나 CSRF 500 같은 일시 실패, 그리고 error가 비워지는 POST 대기 중에도 receipt가 다시 나오지 않는다.
- 동일 회원으로 같은 키·본문 재확인 200이 완료된 뒤에만 기존 지원 번호와 결과가 복구된다. 완료 콜백은 [201, 200]이다.

## 5. 기존 동작의 회귀 여부

- 기존 APP-02 테스트(API 101, 훅 15, 화면 47)는 단언 변경 없이 모두 통과했다. 신규 접수 201, 재요청 200, 409 거절 후 새 키, 중복 클릭 POST 1회, 늦은 응답 무시, unmount, 요청 키 미저장이 포함된다.
- 기존 P2 날짜 표시 회귀(자정을 넘는 근무·휴게, 32시간·2일 초과 근무, 상대 날짜 공통 요약 등)는 `farmJobPresentation 변환`·`FarmPostingDetail 상세 화면` 그룹에서 통과했다.
- 테스트 diff는 추가뿐이다. 기존 단언의 삭제나 변경은 `git diff`에서 발견되지 않았다.

## 6. 소스로만 확인한 내용 (실행 검증 아님)

- `farmApplyApi.ts`: `FarmApplyError`에 `requestSent`가 추가됐다. catch에서 모든 오류에 `postStarted`를 담고, POST fetch 시작 직전에 `postStarted=true`가 된다. 주석에 서버 수신·저장 의미가 아님을 명시했다.
- `useFarmApplication.ts`:
  - 실패 시 `unresolved` 처리:
    - 성공 결과가 있으면 false.
    - `outcomeUnknown`이면 true.
    - `requestSent && !sessionChanged`(명시적 거절)이면 false.
    - 그 밖의 전처리 실패는 기존 값을 유지한다.
  - `sessionBlocked`는 `sessionChanged`이면 true가 되고, POST 후 확정 응답일 때만 false로 풀린다. 성공하면 둘 다 해제된다.
  - `submit`·`reset`은 `unresolved`나 `sessionBlocked`이면 막힌다. `retry`는 `sessionBlocked`일 때도 허용한다.
- 다른 회원 차단: API의 `requireWorker`가 POST 전에 `/me` 회원 ID·역할을 두 번 확인하고, 다르면 `sessionChanged`로 던진다. POST 후에도 다시 확인한다.
- `FarmPostingDetail.tsx`:
  - `sessionError`에 `application.sessionBlocked`가 포함된다. 이때 선택 목록을 비우고 receipt를 숨기며, "최신 일정 다시 조회"와 `review`를 차단한다.
  - "같은 요청으로 접수 확인" 버튼은 대기 중 비활성이다.
- 이전 APP-02 관찰 2(상세 재조회 세션 오류 시 결과 영역 전체 숨김)는 동작이 바뀌었다. 이제 결과 영역은 남고 receipt만 숨긴다. 이 조합(조회 세션 오류만 있고 `sessionBlocked` 없음)은 이번에 별도 테스트로 확인하지 않았다.
- 문서 `docs/farm-apply-api.md`의 '리뷰 P2 두 건 보완 (재검증 전)' 절은 위 구현과 일치한다. 절 제목의 "재검증 전" 표기는 이번 결과로 갱신할 대상이다(검증자는 문서를 수정하지 않았다).

## 7. 관찰 사항 (결함 아님, 제품 의도 확인 권장)

1. **최초 지원의 POST 전 세션 실패도 같은 잠금에 들어간다.** (소스로만 확인, 테스트 없음)
   - 상황: 처음 지원 버튼을 눌렀을 때 POST 전에 `/me`가 다른 회원이나 401을 주거나, CSRF가 403인 경우.
   - 동작:
     - `phase=rejected`, `sessionBlocked=true`가 된다. reset·날짜 변경이 막히고 "같은 요청으로 접수 확인" 버튼만 남는다.
     - 안내 문구는 "이전 접수 결과를 숨겼어요"인데, 실제로는 아직 전송된 요청이 없다.
     - 같은 회원으로 돌아와 이 버튼을 누르면 그 스냅샷이 처음으로 POST된다.
   - 판단: 중복 접수 위험은 없고, 서버가 조건 버전을 검증하므로 결함으로 보지 않았다.
   - 수정 전과의 차이: 수정 전에는 이 경우 "최신 일정 확인하고 다시 선택"으로 새로 고를 수 있었다.
   - 확인 필요: 이 차단이 의도인지, 그리고 문구를 어떻게 할지.
2. **선택 표시가 복구 뒤 다시 나타날 수 있다.** `sessionBlocked` 동안 날짜는 미선택으로 보이지만 내부 선택 목록은 지우지 않는다. 같은 회원으로 복구되면 이전 선택 표시가 다시 나타날 수 있다. 영향은 작고 테스트는 없다.
3. **CSRF 403 재확인은 표시 제한도 켠다.** 재확인 중 CSRF 403은 `FarmAuthError 403`이라 `sessionChanged=true`로 분류되고 `sessionBlocked`도 켜진다. 미확정이고 결과가 없는 상태에서는 문구만 달라진다. 해당 테스트는 `phase`만 단언하고 `sessionBlocked`는 단언하지 않는다.

## 8. 실행하지 않은 범위

- 지정 3개 외 테스트(App 렌더링 테스트 `farm-job-list-app`·`farm-login-app` 포함, 보험 테스트, `farm-job-api`·`farm-job-query`)
- 전체 테스트, 커버리지, 빌드, 린트, TypeScript 검사(요청서의 사전 검사 결과는 검증자가 재실행하지 않음)
- Java, 통합·E2E·실제 브라우저, 서버·Docker·DB, SQL·시연 데이터
- 실제 서버의 요청 키 처리, 여러 탭 동시 세션 전환, 실제 Security 체인·CSRF

## 9. 사용자 직접 확인

이번 요청에 새 수동 확인 내용은 없다. 이전 수동 확인(201·200·409·재지원)은 `../VERIFICATION_REPORT.md`의 기록이며 이번 자동 결과에 포함하지 않는다.

## 10. 추가·수정한 파일

새로 만든 파일(모두 이 폴더):
- `P2_RECHECK_REPORT.md`
- `run1-command.txt`
- `run1-output.txt`

수정한 파일: 없음. 운영 코드·테스트·mock·문서·의존성·설정은 수정하지 않았고, 기존 검증 기록은 수정하거나 이동하지 않았다. 커밋·푸시하지 않았다.
