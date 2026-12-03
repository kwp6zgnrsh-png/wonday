# PR #133 피드백 재검증

## 결론
지원 취소(WITHDRAWN) 필터 수정은 정상이다. 새 결함은 없다. 관찰 3건.

## 실행 (user-web에서)
- `node --test tests/farm-app-history-api.test.mjs`
- `node --test tests/farm-applicants-api.test.mjs`

환경 변수: `FARM_TEST_VITE_CACHE_DIR`=이 폴더의 `.vite-cache-tmp`(삭제함), `FARM_TEST_VITE_CONFIG_LOADER=runner`

| 파일 | 실행 | 종료 코드 | 전체 | 통과 | 실패 | skip | todo |
|---|---|---|---|---|---|---|---|
| farm-app-history-api | run-1 | 0 | 88 | 88 | 0 | 0 | 0 |
| farm-app-history-api | run-2 | 0 | 88 | 88 | 0 | 0 | 0 |
| farm-applicants-api | run-1 | 0 | 28 | 28 | 0 | 0 | 0 |
| farm-applicants-api | run-2 | 0 | 28 | 28 | 0 | 0 | 0 |

같은 테스트를 두 번 실행한 것이므로 합산하지 않는다. 로그는 줄 끝 공백만 제거하고 끝에 종료 코드를 붙였다.

## 중점 검증
1. 서버 형식의 취소 행 수용: 근로자·고용주 통과. 서버 조회 SQL의 상태·사유 조합과도 일치(코드 대조).
2. 일반 미선정(null, RECRUITMENT_CLOSED) 거절: 근로자·고용주 통과.
3. 사유만 있고 NOT_SELECTED가 아닌 행 거절: 근로자·고용주 통과.
4. 근로자 기간 포함 요청 수용, 시작일보다 하루 이른 카드 근무일 거절: 통과. 종료일 뒤는 공통 비교식을 코드로 확인.
5. 계정 변경·만료·역할 변경·401/403 보호: 기존 검사 통과. 세션 코드는 이번 변경에 없음.

테스트 변경은 추가뿐이며 삭제된 줄이 없다(git diff --numstat: 31/0, 24/0). 즉 기대값 약화 없음.

## 새 결함
없음.

## 관찰 (결함으로 세지 않음)
1. 서버의 NOT_SELECTED 필터는 지원 취소 행을 빼고 주지만, 프런트의 NOT_SELECTED 필터는 취소 행이 와도 수용한다.
   이번 변경 전부터 같았고, 서버가 계약을 지키면 나타나지 않는다(코드 확인).
2. 근로자에서 applicationStatus와 displayStatus 중 하나만 NOT_SELECTED인 혼합 행의 테스트가 없다.
   현재 코드는 두 값을 각각 검사하므로 거절한다(코드 확인).
3. 근로자 거절 테스트와 고용주 상태 불일치 테스트는 오류 종류만 보고 메시지를 보지 않는다.
   고용주 일반 미선정 테스트는 메시지까지 본다.

테스트 수정은 도구 문제일 때만 허용되어 검사를 추가하지 않았다.

## 변경 파일
검증자가 수정한 기존 파일 없음. 이 폴더의 보고서·로그만 새로 만들었다.

## 상태 보존
`before/`, `after/` 비교. 결과는 `after/summary.txt`, 공백 검사는 `after/diff-check.txt`.
node_modules는 원래 wonday 폴더로 연결된 링크라 테스트가 모듈을 읽기만 했고, 공유 캐시 수정 시각은 전후 동일하다.

## 범위
실제 DB·서버·외부 API·브라우저·통합 테스트와 지정 외 테스트는 하지 않았다. 가짜 응답을 쓴 단위 테스트 결과다.
