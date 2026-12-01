# API 테스트 헤더 단언 줄바꿈 수정 재검증 (2026-12-01)

이 기록은 모의 fetch 기반 프런트 단위 테스트 결과다. 실제 DB·HTTP 통합 테스트·구버전 브라우저 혼합 배포 검증이 아니다.
이전 pr-p2-recheck의 154건 통과 기록과 별개이며 합산하지 않는다.

## 작업 기준

- 폴더: C:\Users\HCB\.codex\worktrees\farm-work-group-only\wonday
- 브랜치: codex/farm-work-group-only
- HEAD: 6dbfff8, 스테이징 0개(index 해시 f5e4c2a… 전후 동일)
- 대상: user-web/tests/farm-job-api.test.mjs, user-web/tests/farm-employer-api.test.mjs

## 문제의 원인(정정)

두 파일의 문자 `\n` 문제는 검증자가 pr-p2-recheck에서 기대값을 갱신할 때 쓴 치환 스크립트가 줄바꿈 대신 문자 `\n`을 넣어 생겼다.
그 결과 헤더 집합 단언과 계약 버전 "2" 단언이 `//` 주석 안에 들어가 실행되지 않았다.
따라서 pr-p2-recheck/README.md의 "헤더 집합 기대를 갱신하고 값 "2" 단언 추가" 및 해당 두 테스트 통과 기록은, 그 두 단언이 실행되지 않은 상태의 결과다.
(같은 시점 farm-work-group-only.test.mjs는 목록·상세·내 공고 요청의 계약 헤더 값 "2"를 별도로 단언해 통과했다. 정확한 헤더 집합 검사는 실행되지 않았다.)
pr-p2-recheck 보고서와 로그는 요청에 따라 수정하지 않고 보존했으며, 이 문서가 정정 기록이다.

## 헤더 단언이 주석 밖에 있다는 근거(source-line-check.txt)

| 파일 | 주석 줄 | 헤더 집합 단언 | 계약 버전 단언 | 줄 끝 | 문자 `\n` 잔존 |
| --- | --- | --- | --- | --- | --- |
| farm-job-api.test.mjs | 34 (`//`로 시작, 줄 끝에서 종료) | 35 `assert.deepEqual(… ["accept", "x-farm-posting-contract"])` | 36 `assert.equal(call.init.headers["X-Farm-Posting-Contract"], "2")` | 전체 328줄 CRLF, LF 단독 0 | 없음 |
| farm-employer-api.test.mjs | 35 | 36 | 37 | 전체 244줄 CRLF, LF 단독 0 | 없음 |

- 두 단언 줄은 각자 새 줄에서 `assert`로 시작하므로 앞 줄의 `//` 주석에 포함되지 않는다.
- 기대값은 이전 수정 의도와 같다(헤더 집합 `["accept", "x-farm-posting-contract"]`, 값 "2"). 그 밖의 기대값 변경은 없다.

## 실행 결과

| 파일 | 예상 | 테스트 | 통과 | 실패 | 취소 | skip | todo |
| --- | --- | --- | --- | --- | --- | --- | --- |
| farm-job-api.test.mjs | 94 | 94 | 94 | 0 | 0 | 0 | 0 |
| farm-employer-api.test.mjs | 48 | 48 | 48 | 0 | 0 | 0 | 0 |
| 합계(순차 묶음 실행) | 142 | 142 | 142 | 0 | 0 | 0 | 0 |

- 묶음 실행(`--test-concurrency=1`)과 파일별 실행 모두 exit 0, 수가 예상과 일치. 명령·시각: node-commands.txt.
- 헤더 단언이 들어 있는 테스트: farm-job-api "목록: /me → GET /api/farm/job-postings?page=0&size=20 → /me, same-origin·no-store·redirect=error, 본문·CSRF 없음", farm-employer-api "/me → GET /api/farm/job-postings/mine → /me, same-origin·no-store·redirect=error·Accept JSON, CSRF·본문·고용주 ID 파라미터 없음" — 둘 다 통과.
- 같은 테스트의 세션 확인 순서·same-origin·no-store·redirect=error·CSRF·본문 없음 단언과 두 파일의 오류 응답 테스트는 변경 없이 유지되어 통과했다.

## 결함

없음. FIX_REQUEST 없음.

## 관찰

- O-1: 단언 실행 여부를 런타임으로 보이려고 Node 커버리지를 두 번 시도했지만, Node가 테스트 파일을 기본 커버리지 대상에서 제외해 파일별 수치가 나오지 않았다(node-coverage-*.txt, 근거로 사용하지 않음). 실행 근거는 소스 줄 구조와 해당 테스트 통과다.
- O-2: 커버리지 시도 출력 2개에는 Node 보고서 형식상 줄 끝 공백이 1줄씩 있다(`ℹ all files | … |` 행). 원본 그대로 보존했다. 나머지 기록 파일의 줄 끝 공백은 0줄이다.

## 검증 한계

- 단언을 일부러 틀리게 바꿔 실패하는지 보는 확인은 테스트 기대값 변경 금지로 하지 않았다.
- 실제 서버·프록시의 헤더 전달, 실제 DB, HTTP 통합 테스트, 구버전 브라우저 혼합 배포는 검증하지 않았다.

## 작성한 기록 파일(이 폴더)

- README.md(이 문서), node-commands.txt, source-line-check.txt
- node-run-output.txt, node-file-farm-job-api-output.txt, node-file-farm-employer-api-output.txt
- node-coverage-attempt1-nofile-output.txt, node-coverage-output.txt(보조 시도, 근거 아님)

## 보존 확인

- 운영 코드·테스트 파일 해시 전후 동일(이번 확인에서 테스트·운영 코드를 수정하지 않음), index 해시 동일, 커밋·푸시·브랜치 전환·병합 없음, 다른 worktree 미접근
- pr-p2-recheck 보고서·로그 미수정
