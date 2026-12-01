# PR #67 리뷰 보완·main 충돌 해결 재검증 보고서

작성일: 2026-12-01
검증자: 독립 검증(Claude)
작업 폴더: C:\Users\HCB\Desktop\wonday (테스트 실행: user-web)
Node: v26.13.1

| 항목 | 값 |
|---|---|
| 브랜치 | codex/farm-salary-account |
| HEAD | 6c41cfcedc2f90febd5b650d93a5a28e88cf4fe4 |
| MERGE_HEAD | c0f2a0c80474bd5b8cdd658c0feed80199e3c07e (APP-04 PR #64가 병합된 main) |
| 병합 상태 | 병합 커밋 전. 미해결 index 항목 0, user-web의 src·tests·README에 충돌 표시 없음 |
| 작업 트리 | main 통합분은 스테이징, 리뷰 보완(운영 5개·테스트 7개·문서 1개)은 미스테이징 상태 그대로 검증 |

## 1. 결론

- 지정 11개 파일을 1회 실행한 결과는 다음과 같다.

  | 실행 | 통과 | 실패 | 취소 | 제외 | 종료 코드 |
  |---:|---:|---:|---:|---:|---:|
  | 379 | 379 | 0 | 0 | 0 | 0 |

- 운영 코드 결함은 없어서 `FIX_REQUEST.md`는 작성하지 않았다.
- 이번 379개는 기존 522개(ux-recheck)나 22개(보험 로그아웃 재검증)와 별개이며 합산하지 않는다.
- 이번 결과는 로컬 단위 테스트 통과다. GitHub CI 통과를 의미하지 않으며 CI는 실행·확인하지 않았다.
- 모든 HTTP는 모의 응답(모의하지 않은 경로는 599)을 사용했다. 실제 서버·DB·시연 데이터·이관 도구는 사용하지 않았다.

## 2. 파일별 결과

| 파일 | 실행 | 통과 | 실패 | 제외 | 비고 |
|---|---:|---:|---:|---:|---|
| tests/farm-salary-api.test.mjs | 148 | 148 | 0 | 0 | 구현자 P3 8개, 검증자 추가 18개 포함 |
| tests/farm-salary-hook.test.mjs | 34 | 34 | 0 | 0 | 구현자 P2 4개, 검증자 추가 3개 포함 |
| tests/farm-salary-card.test.mjs | 47 | 47 | 0 | 0 | 구현자 P2 4개, P3 2개 포함 |
| tests/farm-salary-app.test.mjs | 8 | 8 | 0 | 0 | APP-04 조회 모의 응답 추가 |
| tests/farm-signup-api.test.mjs | 41 | 41 | 0 | 0 | 구현자 P3 4개 포함 |
| tests/farm-auth-api.test.mjs | 23 | 23 | 0 | 0 | 이번 변경 없음 |
| tests/farm-auth-hook.test.mjs | 14 | 14 | 0 | 0 | 이번 변경 없음 |
| tests/farm-login-app.test.mjs | 14 | 14 | 0 | 0 | main 충돌 해결분 |
| tests/farm-insurance-guide-app.test.mjs | 18 | 18 | 0 | 0 | main 충돌 해결분 |
| tests/farm-app-history-app.test.mjs | 10 | 10 | 0 | 0 | 급여 계좌 조회 모의 응답 추가 |
| tests/insurance-auth-app.test.mjs | 22 | 22 | 0 | 0 | 급여 계좌 조회 모의 응답 추가 |
| 합계(이번 실행) | 379 | 379 | 0 | 0 | |

파일별 개수는 로그의 최상위 describe 블록을 각 파일의 describe 이름·순서와 대조해 셌다. insurance-auth-app은 describe 없이 최상위 test 22개다(반복문으로 만들어지는 4개 포함). 합계는 러너의 `ℹ tests 379`와 같다.

## 3. 수정 검토

### 3.1 P2: pagehide 뒤 저장 전처리와 복원

`useFarmSalaryAccount.ts`의 동작은 다음과 같다.

- pagehide가 오면 현재 GET과 진행 중 작업의 컨트롤러를 중단하고, `pending`을 즉시 비운다. 숨김 표시를 켜서 save·remove·refresh를 거절한다.
- `farmSalaryAccountApi.request`는 쓰기 직전에 중단 여부를 확인한다. 그래서 중단을 무시한 CSRF나 마지막 `/me`가 늦게 200을 줘도 PUT으로 이어지지 않는다.
- pageshow(persisted)가 오면 숨김을 풀고 남은 작업을 중단한 뒤 revision을 올려 owner를 바꾼다. 이전 작업의 finally나 busy와 관계없이 새 GET이 시작된다. 이전 owner의 상태는 표시 대상에서 빠지므로 늦은 응답이 새 상태를 덮어쓰지 않는다.
- 카드에 있던 중복 pageshow 조회는 제거됐다. 카드 기존 테스트의 "pageshow(persisted=false)는 조회 없음"은 계속 통과한다.

### 3.2 P3: 기존 예금주 문자열 호환

- 서버 `SalaryAccountValidator`는 `strip()` 후 `isBlank()`로 검사한다. 둘 다 `Character.isWhitespace` 기준이다(소스 확인만, 실행하지 않음).
- 프런트의 `storedHolderWhitespace` 목록은 Java 21 `Character.isWhitespace` 집합과 같다. 이 집합은 U+00A0·U+2007·U+202F를 제외한 공백 구분 문자, 줄·문단 구분자, U+0009–U+000D, U+001C–U+001F로 이뤄진다.
- 새 입력은 기존 JS `trim()` 검증을 유지한다.

### 3.3 P3: 회원가입 409 본문 시간 초과

`farmAuthApi.request`는 이제 응답 상태를 기억한다. 시간 초과 시 이미 받은 응답 상태에 따라 다음과 같이 처리한다.

| 받은 응답 | 처리 |
|---|---|
| 400 이상 | 받은 상태를 유지한다 |
| 201 | 가입 처리 응답 오류를 유지한다 |
| 헤더 수신 전 | 기존 결과 미확정 안내를 유지한다 |

`signupFarm`은 409 본문을 읽지 못하면 일반 중복 안내와 409를 쓴다.

### 3.4 main 충돌 해결

- `farm-login-app`, `farm-insurance-guide-app`을 HEAD(급여 계좌)와 MERGE_HEAD(main) 양쪽과 비교했다. 양쪽의 모의 응답과 단언이 모두 남아 있다.
  - login-app은 `/me` 횟수를 `4 + (APP-04 조회 수 + 계좌 조회 수) × 2`로 계산한다.
  - 고용주 쪽 단언도 남아 있다: APP-04 요청 없음, 계좌 조회는 근로자 1회뿐, `fx.pending()` 비어 있음.
  - 체험 계좌 미표시·미이관 단언도 그대로다.
- `farm-salary-app`, `farm-app-history-app`, `insurance-auth-app`에는 통합 후 새로 호출되는 조회의 모의 응답만 추가됐다. 단언 변경은 없다.

## 4. 요구별 확인 범위

### P2

| 요구 | 근거 테스트 |
|---|---|
| pagehide에서 요청 중단·연결 무효화 | card: 대기 중 요청의 signal.aborted |
| | hook: 숨김 중 save·remove·refresh가 false |
| 언마운트 없이 CSRF·마지막 /me가 늦게 200이어도 PUT 없음 | card: CSRF 단계와 마지막 세션 확인 단계 2종. 같은 section 요소가 유지되고 writes 0 |
| | hook: CSRF와 마지막 /me 2종 |
| 숨겨진 페이지에서 새 저장·해제·조회 시작 안 함 | hook: 숨김 중 save·remove·refresh 거절, 추가 GET 없음 |
| pageshow.persisted는 finally·busy와 관계없이 GET 예약 | card: CSRF가 끝나기 전에 복원해도 gets 2 |
| | hook: 이탈 직후 복원 |
| 복원 뒤 늦은 전처리 응답에도 조회 누락 없음·덮어쓰기 없음 | card: 늦은 CSRF 뒤에도 "먼저 복원한 계좌" 유지, PUT 0 |
| | hook: 늦은 응답 뒤에도 version 8 유지 |
| 이미 전송한 PUT·DELETE는 복원 후 GET으로 확인, 재전송 없음 | card: PUT |
| | hook: PUT·DELETE 2종. 늦은 성공 응답 뒤에도 version 9, 쓰기 1회 |
| 최초 GET 대기 중 이탈·복원 | hook(검증자 추가): 늦은 최초 GET(version 1)이 새 GET 결과(version 8)를 덮어쓰지 않음 |
| 번호 정리 유지 | card: pagehide 후 번호 빈칸, 복원 후에도 빈칸 |
| | 기존 card의 전처리·전송 후 번호 정리 테스트 전부 통과 |
| 409·결과 미확정 보호 유지 | 기존 card·hook의 409·미확정 묶음 통과 |
| | hook(검증자 추가): 복원 뒤 409 → needsRefresh, 재저장 거절, 쓰기 1회, 복원 후 조회 버전 사용 |

### P3 예금주

| 요구 | 근거 테스트 |
|---|---|
| U+00A0·U+2007·U+202F·U+FEFF 저장값을 버전과 함께 조회 | api 4종 |
| U+00A0 예금주 교체·해제 | api: PUT(버전 7→8), 조회 버전 9로 DELETE |
| | card: 교체, 해제 |
| 빈 문자열·Java 공백만인 값 거절 | api: "", " \t\n", U+2003 |
| | api(검증자 추가): Java 공백 14종(U+0009, 000B, 000C, 001C, 001F, 1680, 2000, 2006, 2008, 200A, 2028, 2029, 205F, 3000) |
| Java 공백이 아닌 문자는 조회 가능 | api(검증자 추가): U+0085·U+180E·U+200B, 혼합 문자열 |
| 새 입력의 trim 검증 유지 | api: U+00A0만인 새 예금주 거절 |

### P3 회원가입

| 요구 | 근거 테스트 |
|---|---|
| 헤더 수신 전 시간 초과는 결과 미확정 안내 | signup: "서버의 가입 결과를 확인하지 못했어요", POST 1회 |
| 409 헤더 뒤 본문 시간 초과는 409와 일반 중복 안내 | signup: 미확정·로그인 시도 안내 없음, 개인정보 없음, 요청 중단, 타이머 정리, POST 1회 |
| 409 본문 비JSON·깨진 JSON | signup: 409와 일반 중복 안내 |
| 이미 받은 201 | signup: 201과 "가입 요청은 처리됐지만 결과를 확인하지 못했어요" |
| 자동 재전송 없음·개인정보 없음 | signup: 각 테스트의 POST 개수 단언, `noPersonalData` |

## 5. 검증자 변경 기록

운영 코드는 수정하지 않았다.

- 실행 전후 `user-web/src` 전체 파일의 SHA-256이 같다.
- 스테이징 목록 해시도 같다.
- HEAD·MERGE_HEAD는 그대로다.

추가한 테스트 파일 변경은 미스테이징 상태이며 스테이징하지 않았다.

| 파일 | 추가 | 이유 |
|---|---|---|
| tests/farm-salary-hook.test.mjs | describe "검증자 추가: PR67 P2 보완" 3개 | 최초 GET 대기 중 이탈·복원, persisted=false 비조회, 복원 뒤 409 보호가 없었음 |
| tests/farm-salary-api.test.mjs | describe "검증자 추가: 저장 예금주 Java 공백 판정 경계" 18개 | Java 공백 목록 경계와 비공백 문자의 허용을 직접 확인 |

- 기존 테스트의 기대값은 낮추지 않았다. 테스트 도구 문제는 이번 실행에서 없었다.
- 작성 중 쓸모없는 자기 비교 단언 1줄을 넣었다가 실행 전에 삭제했다.

## 6. 결함은 아닌 관찰

근거 위치, 예상 시나리오, 권장 대응은 [OBSERVATIONS.md](OBSERVATIONS.md)에 정리했다.

1. **새 입력 정규화가 서버와 다른 문자** (이번 PR 이전부터, 소스 근거만이고 실행 확인은 안 함)
   - JS `trim()`은 U+001C–U+001F를 제거하지 않지만 Java `strip()`은 제거한다.
   - 그래서 예금주 앞뒤에 이 제어 문자를 넣어 저장하면, 서버 저장값과 PUT 응답 비교가 달라진다. 저장은 됐어도 "결과를 검증하지 못했어요"와 최신 조회 요구로 처리될 수 있다.
   - 입력으로 들어오기 어려운 문자라 영향은 작다.
2. **전송 후 이탈한 PUT·DELETE의 표시** (설계상 허용)
   - 복원하면 최신 GET만 표시하고, 이전 쓰기가 있었다는 안내는 남기지 않는다.
   - 서버가 아직 처리 중이면 GET이 이전 버전을 보여줄 수 있다. 이후 쓰기는 서버 409로 보호된다.
3. **공통 인증 요청 변경의 영향 범위**
   - 이 변경은 가입뿐 아니라 모든 인증 요청에 적용된다. 400 이상 응답 뒤 본문 시간 초과는 이제 "요청이 거절됐어요"(해당 상태)로 표시된다.
   - auth-api·auth-hook 기존 테스트는 통과했다. 가입 외 경로의 이 상황은 별도 테스트가 없다.
4. **이전 기대값 기록 축약**
   - 병합된 `farm-login-app` 재마운트 테스트의 주석에서 이전 기대값 이력(4회 → 6회, 4회 + 지원 조회 × 2)이 짧은 설명으로 바뀌었다.
   - 단언은 양쪽 계약을 모두 반영한다. 이력은 기존 보고서들에 남아 있다.

## 7. 실행하지 않은 범위

- GitHub CI, 지정 11개 밖의 테스트(예: farm-signup-form, farm-app-history-api·hook·screens), 통합·전체·E2E 테스트, 빌드, 린트
- 실제 브라우저의 bfcache·pagehide·pageshow, 여러 탭, 실제 서버·Security·CSRF 필터·DB 저장값
- 서버 Java 검증의 실행(소스 확인만)
- 사용자 수동 시연: 수행하지 않았으며 완료로 기록하지 않는다

## 8. 기록 파일과 보존

- node-run1-command.txt: 명령, 폴더, 브랜치, HEAD, MERGE_HEAD, 종료 코드
- node-run1-output.txt: 전체 실행 로그
- 기존 보고서는 덮어쓰지 않았다: ux-recheck, VERIFICATION_REPORT, insurance-logout-recheck, pr67-review-fix/CHANGELOG.md
- 다음은 하지 않았다: commit, merge --continue·--abort, reset, stash, checkout, 스테이징 변경, fetch·pull, 푸시
