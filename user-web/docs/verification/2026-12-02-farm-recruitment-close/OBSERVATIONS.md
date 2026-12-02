# 관찰 사항: WORK-05 일반 모집 마감 프런트 검증 (2026-12-02)

아래 항목은 결함으로 확정하지 않았다. 확정 결함은 `FIX_REQUEST.md`의 D-1 하나다.

## O-1. 세션 차단된 명확한 거절 뒤에는 이전 성공(lastSuccess)이 새 성공 전까지 계속 숨겨진다

- 근거: 코드 판독. 이 동작을 고정하는 테스트는 만들지 않았다.
- 재현 경로:
  1. 성공(L1)을 받는다.
  2. 모집이 재개된다.
  3. 새 요청의 POST가 401로 거절된다. 엔트리는 `sessionBlocked=true`, `phase=rejected`가 된다.
  4. 같은 고용주가 다시 확인된다.
- 결과: 이후에도 `visible` 계산이 `sessionBlocked` 엔트리의 `result`·`lastSuccess`를 모두 비운다(`useFarmRecruitmentClose.ts` visible 계산).
- 원인: `sessionBlocked`는 성공에서만 false로 바뀐다.
- 영향:
  - 이 엔트리는 phase가 rejected라서 '같은 요청으로 마감 결과 확인' 버튼이 없다.
  - 따라서 L1은 다음 새 마감이 성공할 때까지 화면에 다시 나타나지 않는다.
  - 다른 회원에게 노출되지는 않으므로 보안 문제는 아니다. 요청 당시 결과의 표시가 줄어드는 정도다.
- 요청서의 "같은 회원을 검증한 복구 경로에서만 보존 결과 표시"는 지켜진다. 다만 그 복구 경로가 이 경우에는 '새 마감 성공'뿐이다.

## O-2. 중단 뒤 늦게 도착한 /me 응답 다음에 CSRF 조회가 이미 중단된 신호로 시도된다

- `execute`는 첫 `/me`와 CSRF 조회 사이에서 `controller.signal.aborted`를 확인하지 않는다.
- 실제 fetch는 중단된 신호로 즉시 거절된다. POST도 이어지지 않는다(API 테스트 "중단을 무시한 늦은 /me 응답 뒤에도 POST로 이어지지 않음").
- 네트워크 전송은 없으므로 결함으로 보지 않았다.

## O-3. 창 focus·pageshow만으로도 /me 확인 동안 고용주 상세 전체가 잠시 "로그인 상태를 확인하고 있어요"로 바뀐다

- 앞선 blur가 없어도 일어난다.
- `show()`는 확인 중 `blocked:true`로 바꾸고, 상세는 `!ready`일 때 조기 반환한다.
- 이 동작이 기존 선정 화면에 주는 영향은 D-1로 분리했다.
- 모집 마감 패널만 보면, 확인 중에는 진행 중인 마감 전처리도 패널 언마운트로 취소된다. 이는 계약의 "blur 중 전처리 중단"과 같은 방향이다.

## O-4. POST 403(EMPLOYER_ROLE_REQUIRED, 본인 공고가 아님 포함)도 세션 변경으로 분류된다

- 서버 `RecruitmentCloseErrorHandler`는 `AccessDeniedException`을 403 `EMPLOYER_ROLE_REQUIRED`로 응답한다.
- 프런트는 401·403을 모두 `sessionChanged=true`로 처리해 로그인 확인 안내를 띄운다. 그 결과 권한 없는 공고와 로그인 만료를 구분하지 않는다.
- 결과 미확정으로는 분류하지 않으므로 안전 쪽이다.

## O-5. 테스트 실행 환경

- `user-web/node_modules`는 `farm-job-create` worktree의 node_modules를 가리키는 연결(junction)이다.
- Vite 캐시:
  - 모든 테스트 실행에 `FARM_TEST_VITE_CACHE_DIR`로 이 worktree의 `user-web/.vite/recruitment-close-test-cache`(gitignore 대상)를 지정했다.
  - 이를 위해 `tests/farm-login-support.mjs`의 `viteServer`에 선택 옵션만 추가했다. 값이 없으면 이전과 같다.
- 타입 검사 결과 파일(tsbuildinfo): `tsc -b` 대신 `--noEmit --incremental false`로 실행해 연결된 node_modules/.tmp에 쓰지 않았다.
- 연결 대상 폴더의 내용 변화는 확인하지 않았다. 다른 worktree 접근 금지 범위라서다.
- `eslint.config.js`는 `**/*.{ts,tsx}`에만 규칙을 지정한다. `.mjs` 테스트는 구문 확인 수준이다.
- App 테스트의 배경 요청(날씨 위젯, 보험 인증 `/api/insurance/auth/me` 등)은 모의 fetch가 599로 막고 기록한다. 실제 네트워크로 나가지 않는다. 마감 경로와 `/api/farm/auth/*`는 모두 모의했는지 단언한다.

## O-6. 신규 테스트 작성 중 바로잡은 검증자 측 오류(운영 결함 아님)

- API 테스트의 preview 순서 기대를 `me → preview`로 썼었다. 계약("요청 전후 본인 확인")과 구현에 맞게 `me → preview → me`로 고쳤다.
- 늦은 응답 모의에 지연 객체를 넘기던 실수가 있었다. `late.promise`로 고쳤다.
- 거절 포착 시점 때문에 처리되지 않은 거절 경고가 났다. `capture`로 고쳤다.
- 고친 뒤의 공식 실행 결과만 보고에 사용했다.
