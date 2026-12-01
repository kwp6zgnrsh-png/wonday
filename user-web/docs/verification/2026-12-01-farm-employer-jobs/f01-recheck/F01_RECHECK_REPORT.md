# F01 재검증 보고서: 고용주 내 공고의 null 시간대

작성일: 2026-12-01
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-employer-jobs\wonday`, 브랜치 `codex/farm-employer-jobs`, HEAD `f98572d` + 미커밋 구현
근거 문서: `../FIX_REQUEST.md`(F01), `../F01_FIX.md`(코드 작성 AI의 수정 기록)

상위 폴더의 기존 보고서·로그·FIX_REQUEST는 수정하지 않았다. 이 폴더의 파일만 새로 만들었다.

## 1. 결론

- F01은 단위 테스트 범위에서 해결됐다. null 시간대 공고가 섞여도 목록을 읽고, null을 그대로 보존하며, 상세에는 "시간대 확인 필요"를 표시한다.
- 지정한 두 파일의 실행 결과는 66개 실행, 66개 통과, 실패 0, todo 0, skip 0, 종료 코드 0이다. 예상 개수(API 48·App 18)와 일치한다.
- 새로운 운영 코드 결함은 없다.
- 모의 HTTP와 jsdom을 쓴 단위 테스트다. 실제 서버·MySQL·Security 체인·실제 브라우저는 검증하지 않았다.

## 2. 사전 확인

| 항목 | 결과 |
|---|---|
| 브랜치 | `codex/farm-employer-jobs` (예상과 같음) |
| HEAD | `f98572d` (예상과 같음) |
| 스테이징 | 0개, 실행 전후 동일 |
| 수정된 운영 파일 | 앞선 검증 이후 시각이 바뀐 파일은 `user-web/src/farmEmployerJobApi.ts`, `user-web/src/FarmEmployerPostingDetail.tsx`, 설명 문서 `user-web/docs/farm-employer-jobs-api.md`뿐이다. F01_FIX.md의 설명과 같다. |
| 원래 `Desktop\wonday`, `codex/farm-job-create` worktree | 읽거나 변경하지 않았다. 두 worktree의 바이트 동일 여부(F01_FIX.md 주장)는 확인하지 않았다. |

## 3. 운영 코드 검토 (수정하지 않음)

`farmEmployerJobApi.ts`의 `posting()`:

- `!text(v.timeZone)` → `!nullableText(v.timeZone)`. null 또는 빈 값이 아닌 문자열을 허용한다. 빈 문자열은 계속 거절한다.
- 관계 검증에 `v.timeZone === null && v.recruiting`을 추가했다. `&&`가 `||`보다 먼저 묶이므로 의도대로 동작한다.
- 일정 단위 모집 여부는 기존 `v.recruiting !== rows.some(x => x.recruiting)` 검증으로 함께 막힌다. 따라서 null 시간대 공고는 공고와 일정 모두 모집 중일 수 없다.
- 반환값은 `timeZone: v.timeZone`으로 null을 그대로 보존한다. 기본값으로 채우지 않는다.
- 기존 집계·일정·중복 ID·좌표 검증 조건은 그대로 남아 있다.

`FarmEmployerPostingDetail.tsx`:

- `({posting.timeZone})` → `({posting.timeZone || "시간대 확인 필요"})`.
- 고용주 화면에서 `EmployerPosting.timeZone`을 쓰는 곳은 이 상세 한 곳뿐이다(`src` 전체 grep). 다른 `timeZone` 사용은 `Intl` 형식 옵션이나 근로자 화면이다.

## 4. 테스트 변경 검토 (기대값 하향 여부)

앞선 검증에서 검증자가 작성한 두 파일의 마지막 내용을 이 대화 기록에서 복원해 현재 파일과 비교했다(`diff -u --strip-trailing-cr`). F01 관련 부분 외의 차이는 없다.

### 4.1 API 파일: 기존 F01 재현 테스트

| | 이전 | 이후 |
|---|---|---|
| describe 이름 | `결함 재현(FIX_REQUEST F01)` | `F01 회귀: 기존 공고의 null 시간대` |
| 테스트 옵션 | `{ todo: "FIX_REQUEST F01: 운영 코드 수정 전 실패" }` | 없음(일반 테스트) |
| 테스트 본문·단언 | 정상 공고 1개 + null 시간대 공고 1개, 결과 길이 2, `jobPostings[1].timeZone === null` | **바이트 단위로 같음** |

todo만 해제됐고 기대값은 바뀌지 않았다. FIX_REQUEST.md의 수정 제안("기대값은 바꾸지 않는다")과 맞다.

### 4.2 새로 추가된 테스트 2개

| 파일 | 테스트 | 판단 |
|---|---|---|
| api | `F01: null 시간대의 모집 중 true 응답은 계속 거절` | `empPosting(1)`은 다른 조건이 모두 정상인 공고이고 시간대만 null로 바꿨다. 따라서 이 거절은 새 조건(`timeZone === null && recruiting`) 때문에만 생긴다. 그 조건을 지우면 실패하는 의미 있는 테스트다. |
| app | `null 시간대 공고와 정상 공고를 함께 표시하고 상세에 확인 필요 안내` | 두 공고를 함께 표시하는지, 상세에 "시간대 확인 필요"가 보이는지, "(null)"·"()"를 노출하지 않는지, "모집 중"을 표시하지 않는지, 쓰기 요청이 없는지를 확인한다. |

새 테스트는 describe 밖 단독 `test` 1개(api)와 새 describe 1개(app)다.

## 5. 실행

명령(`node-run1-command.txt`):

```powershell
cd C:\Users\HCB\.codex\worktrees\farm-employer-jobs\wonday\user-web
node --test tests/farm-employer-api.test.mjs tests/farm-employer-app.test.mjs
```

전체 로그: `node-run1-output.txt`. 종료 코드 0. 테스트 1회 실행이다.

### 5.1 전체

| tests | suites | pass | fail | cancelled | skipped | todo |
|---:|---:|---:|---:|---:|---:|---:|
| 66 | 11 | 66 | 0 | 0 | 0 | 0 |

### 5.2 파일별 (출력의 최상위 블록을 각 파일의 describe·test 이름에 맞춰 셈)

| 파일 | 블록별 개수 | 실행 | 통과 | 실패 | 제외 | 예상 |
|---|---|---:|---:|---:|---:|---:|
| `tests/farm-employer-api.test.mjs` | 요청 형식 5, 세션 확인 6, HTTP·형식 오류 9, 응답 관계 검증 21, 시간 제한·중단 5, F01 회귀 1, F01 단독 1 | 48 | 48 | 0 | 0 | 48 |
| `tests/farm-employer-app.test.mjs` | 홈 집계·목록 7, 내 공고·MY 3, 상세 3, F01 회귀 1, 계정·수명·쓰기 차단 4 | 18 | 18 | 0 | 0 | 18 |

suites 11은 api describe 6개와 app describe 5개를 더한 값이다. API 파일의 단독 `test`는 suite에 포함되지 않는다.

이 숫자는 이번 재검증 한 번의 결과다. 앞선 검증의 Node 185개(184 통과·todo 1)나 Java 86개와 더하거나 바꿔 쓰지 않는다. 앞선 기록은 상위 폴더에 그대로 있다.

### 5.3 실행 전후 보존

- `farm-api/src/main`, `user-web/src` 전체 456개 파일의 SHA-256이 실행 전후 같다.
- 실행한 두 테스트 파일과 `tests/farm-employer-support.mjs`의 SHA-256도 실행 전후 같다.
- 참고용 현재 해시:
  - `farmEmployerJobApi.ts` `b8f8694a93ea0b79ea2ba6685dabc23a831dfd585f581721e7ea774118235352`
  - `FarmEmployerPostingDetail.tsx` `ca2baeb7a17505f903b3a558843018307ebe5785a98f8d43d45006a17798c76c`

## 6. 결함

새 결함은 없다. F01은 단위 테스트 범위에서 해결된 것으로 판단한다. FIX_REQUEST.md는 이력 보존을 위해 수정하지 않았다.

## 7. 관찰 사항 (결함 아님)

- **R-1. 범위 밖으로 둔 근로자 API.** 근로자 API(`farmJobApi.ts`)는 여전히 timeZone 문자열을 요구한다. FIX_REQUEST의 "범위 밖"과 같은 상태이고, 이번에도 확인하지 않았다.
- **R-2. 상세의 일반 안내 문구.** null 시간대 공고의 OPEN 일정에는 기존 일반 안내 "시작 시각 또는 시간대 확인이 필요하거나 이미 시작한 날짜예요."가 함께 나온다. 근무 줄에도 "시간대 확인 필요"가 표시되어 이유는 알 수 있다.
- **R-3. 직접 확인하지 않은 정적 검사.** F01_FIX.md의 정적 검사(`tsc --noEmit`, ESLint, `node --check`, `git diff --check`)는 이번 요청 범위가 아니어서 다시 실행하지 않았다. 타입 검사는 다른 worktree에서 실행됐다는 기록만 있다.
- **이전 관찰 O-1~O-4.** F01_FIX.md는 O-1·O-2·O-3을 유지하고, O-4는 합법적인 null만 받아들이고 나머지 검증은 유지한다고 판단했다. 이번 실행으로 바뀐 근거는 없으며 재평가하지 않았다.

## 8. 실행하지 않은 범위

- 통합·전체·E2E 테스트, Java 테스트, 빌드, 린트, 타입 검사
- 실제 서버·DB·MySQL·시연 데이터·이관 도구, 카카오 지도·실제 키
- 실제 브라우저 화면 확인과 수동 시연(완료로 기록하지 않음)
- GitHub CI(이 결과는 로컬 실행 결과다)
- 브랜치 전환·병합·스테이징·커밋·푸시

## 9. 검증자 변경 파일

새로 만든 파일은 이 폴더(`f01-recheck/`)의 다음 3개뿐이다. 운영 코드와 테스트 코드는 바꾸지 않았다.

- `F01_RECHECK_REPORT.md`
- `node-run1-command.txt`
- `node-run1-output.txt`
