# PR #85 조건 재확인: 원격 브랜치 병합 후 재검증

작성일: 2026-12-02
작성: 독립 검증(Claude)
대상: `C:\Users\HCB\.codex\worktrees\farm-condition-confirmation\wonday`, 브랜치 `codex/farm-condition-confirmation`

이 검증은 모의 fetch·jsdom·standalone MockMvc·모의 서비스로 돌린 단위 테스트다. 실제 DB·SQL·마이그레이션, Security 필터 체인, 실제 서버·브라우저 통합 검증이 아니다. CI 결과도 아니다(로컬 실행).

## 1. 결론

- 확정 결함 없음. FIX_REQUEST.md는 만들지 않았다.
- 컴파일·타입 검사·ESLint 모두 통과했다.
- 지정한 백엔드 4클래스와 프런트 8파일이 기준선·최종 모두 실패 0으로 통과했다.
- 병합 상태(HEAD, MERGE_HEAD, 인덱스, 스테이징 목록)는 실행 전후 같다.

## 2. 상태(실행 전후)

| 항목 | 실행 전 | 실행 후 |
|---|---|---|
| HEAD | 19b49b6c5a391b818ec691e656d98d9f264df083 | 같음 |
| MERGE_HEAD | c494d80dc1b6653ee1167676d6f0f636b7525c43 | 같음 |
| 인덱스 sha256 | 82dd83fb4abce672eaaf9ffbb6204ce10a22f34722dd070f52010fb6151370aa | 같음 |
| 스테이징 | 156건, `diff --cached --check` exit 0 | 156건, exit 0, 목록 cmp 일치 |
| 미스테이징 | `JobPostingReadContractMvcTest.java`(AM, 사용자 수정) | 같은 파일 + 검증자 테스트 2파일(아래 5절) |

자료: `git-state-before.txt`, `git-state-after.txt`, `staged-list-before.txt`, `staged-list-after.txt`.

검증자는 git add·커밋·병합·병합 중단·브랜치 전환·푸시를 하지 않았다. 운영 코드는 바꾸지 않았다.

## 3. 컴파일·정적 검사

| 단계 | 결과 |
|---|---|
| Gradle dry-run(compileJava compileTestJava) | exit 0. compileJava·processResources·classes·compileTestJava만 있음. 테스트·Flyway·DB 작업 없음 |
| Gradle dry-run(unitTest 4클래스) | exit 0. unitTest만 있음. integrationTest·knownDefectTest 없음 |
| farm-api `--offline compileJava compileTestJava` | exit 0, BUILD SUCCESSFUL |
| `tsc -p tsconfig.app.json --noEmit --incremental false` | exit 0, 출력 없음 |
| `tsc -p tsconfig.node.json --noEmit --incremental false` | exit 0, 출력 없음 |
| ESLint(관련 소스 11개·테스트 11개) | exit 0, 출력 없음 |
| ESLint(검증자 수정 2파일) | exit 0, 출력 없음 |

`user-web/node_modules`는 공고 등록 worktree로 가는 junction이다. tsbuildinfo와 `node_modules/.vite`의 mtime이 실행 전후 같아 그쪽에 쓰지 않았음을 확인했다(`junction-mtimes-before.txt`, `junction-mtimes-after.txt`).

## 4. 테스트 결과

### 백엔드(unitTest, --offline, 결과 XML 기준)

| 클래스 | 기준선 | 최종 |
|---|---:|---:|
| WorkerJobPostingApiTest (Delegation 4, Errors 12, Json 5) | 21/21 | 21/21 |
| WorkerJobPostingQueryServiceTest (중첩 9개 포함) | 63/63 | 63/63 |
| JobPostingReadContractAdviceTest | 5/5 | 5/5 |
| JobPostingReadContractMvcTest | 5/5 | 6/6 |

모두 skipped·failures·errors 0.

### 프런트(node --test, --test-concurrency=1)

| 파일 | 기준선 | 최종 |
|---|---:|---:|
| farm-condition-confirmation-api | 74 | 74 |
| farm-condition-confirmation-hook | 48 | 48 |
| farm-condition-confirmation-screen | 55 | 57 |
| farm-condition-confirmation-app | 11 | 11 |
| farm-job-api | 101 | 101 |
| farm-work-group-only | 12 | 12 |
| farm-employer-api | 48 | 48 |
| farm-selection-app | 6 | 6 |
| 합계(한 번의 실행) | 355 | 357 |

모든 실행에서 fail·cancelled·skipped·todo 0, exit 0이다. 기준선은 두 번(C1, 파일별 집계용 C2) 돌렸고 합산하지 않았다. 이전 84·274·289 등과도 합산하지 않는다.

## 5. 중점 확인

| 중점 | 근거 | 판정 |
|---|---|---|
| 이전 성공·이전 미확정 보존, 계정 변경 시 결과 숨김 | hook "PR #85: 마지막 성공과 새 버전 요청 분리", "이탈·숨김·회원 변경", screen·app "PR #85 재검증 보완(검증자)" 통과 | 유지 |
| WORK_STATE_CONFLICT → 최신 조회 + 새 동의 | api "PR #85 WORK_STATE_CONFLICT", screen "PR #85: 성공 버전·충돌·서버 시각", app WSC 테스트 통과 | 유지 |
| 서버 beforeStart JSON → 파싱 → 확인창 판단 | ApiTest Json(`beforeStart` boolean), job-api 파서 테스트(누락 허용·null/1/0 거절), screen 서버 판단 테스트, **MVC 보완: 이전 계약·버전 2 모두 true/false 그대로 전달** | 유지 |
| workTypeCode null, 이전 조회 계약, 버전 2 헤더 | MvcTest·AdviceTest, farm-work-group-only, farm-job-api·farm-employer-api 헤더 테스트, **screen 보완: 작업군 전용 공고를 버전 2 헤더로 조회하고 확인창 판단** | 유지 |
| App에 선정·재확인 훅 공존 | `App.tsx:296-297`에서 근로자에게 재확인 훅, 고용주에게 선정 훅. farm-selection-app 6개, condition-confirmation-app 11개(고용주는 재확인 훅 비활성 포함) 통과 | 유지 |
| 확인창 열기·재진입만으로 자동 POST 없음 | app "상세 열기·확인창 열기만으로는 POST 없음", screen 재진입 테스트, **screen 보완** | 유지 |
| MVC 픽스처의 새 beforeStart 인자 | 사용자 수정은 `Schedule(...)` 생성자에 `true` 한 개 추가뿐이다. 단언문은 바뀌지 않았다(diff 1줄). 컴파일되고 기존 5개 테스트가 원래 목적(이전 계약 빈 코드·버전 2 null·헤더·Vary·no-store·오류 미변환·범위 밖 API 미변환)을 그대로 단언한다 | 유지, 약화 없음 |

## 6. 검증자가 바꾼 테스트·도우미(모두 미스테이징)

1. `user-web/tests/farm-login-support.mjs`의 `viteServer()`
   - 바꾸기 전: 항상 Vite 기본 cacheDir(`node_modules/.vite`, 이번 worktree에서는 다른 worktree로 가는 junction).
   - 바꾼 뒤: `FARM_TEST_VITE_CACHE_DIR`가 있을 때만 그 경로를 cacheDir로 쓴다. 없으면 기존과 같다. 테스트 기대값은 바뀌지 않는다.
2. `user-web/tests/farm-condition-confirmation-screen.test.mjs` 끝에 "main 통합 재검증 보완(검증자)" 2개 추가(CRLF 유지)
   - `workTypeCode·workTypeName null` 공고 + `beforeStart=true`: 공고 조회에 `X-Farm-Posting-Contract: 2`가 있고, 확인창 열기만으로는 POST가 없으며, 동의 뒤 버전 2 POST 1회.
   - 같은 공고 + `beforeStart=false`: 확인창 없이 시작 전 안내, 헤더 2, POST 없음.
3. `farm-api/src/test/java/com/wonday/farm/job/api/JobPostingReadContractMvcTest.java`에 `workerDetailKeepsServerBeforeStartInLegacyAndVersionTwo` 1개 추가(CRLF 유지)
   - 이전 계약 변환은 응답 객체를 새로 만든다. 일정의 `beforeStart`가 true·false 그대로, boolean으로 두 계약 모두에 나가는지 단언한다.
   - 이 파일에는 사용자의 미스테이징 수정(beforeStart=true 인자)이 이미 있다. 그 줄은 건드리지 않았다. 검증자 추가 전 사본: 검증자 scratchpad `mir/MvcTest.user-version.java`(sha256 3667c6c5…).

기존 테스트의 기대값은 하나도 바꾸지 않았다. todo·skip은 없다.

## 7. 관찰 사항(결함 아님)

- **O-1.** 병합 전 PR #85 관찰(확인 완료 줄의 버전 중복 표기, 시작 시각 판단 불가 시에도 beforeStart=false로 '시작 전까지만' 안내, 서버 선배포 필요)은 병합 후에도 그대로다. 자세한 내용은 `../pr85-feedback-recheck/OBSERVATIONS.md`.
- **O-2.** 조건 재확인 테스트 4파일은 병합 전까지 버전 2 헤더나 workTypeCode null 공고를 다루지 않았다. 각각은 farm-job-api·farm-work-group-only가 다뤘지만 두 기능이 만나는 경로는 없어서 screen 보완 2개를 넣었다.
- **O-3.** 이 worktree의 `user-web/node_modules`는 공고 등록 worktree로 가는 junction이다. 기본 설정으로 테스트를 돌리면 그쪽 `.vite`를 갱신한다(이전 기록 pr85-feedback-recheck O-6). 이번에는 선택 변수로 피했다.
- **O-4.** Vite 캐시 폴더에 `deps_temp_*` 폴더가 남았다. `.vite/`는 무시 대상이며 git 상태에 나타나지 않는다.
- **O-5.** Gradle이 `farm-api/build/` 아래 결과를 만든다. 무시 대상이다. Gradle 로그에는 CR이 원본대로 있다.

## 8. 검증하지 않은 것

- 실제 DB·Flyway V17 적용, Security 필터 체인·세션·CSRF, 실제 서버·브라우저, CI.
- 지정 외 테스트(전체 npm test, 전체 Gradle test, 통합 테스트, JobPostingHttpTests 등).
- 병합으로 들어온 다른 기능(선정 화면·훅 단위 테스트, 공고 등록, 보험 청구)의 테스트. farm-selection-app만 실행했다.
- 이번 보완 테스트의 변이 확인.

## 9. 기록

같은 폴더: `commands.txt`, `git-state-*.txt`, `staged-list-*.txt`, `junction-mtimes-*.txt`, `gradle-*.txt`, `tsc-*.txt`, `eslint-*.txt`, `node-*.txt`.
이전 보고서·로그(`../pr85-feedback-recheck/`, `../post-auth-recheck/` 등)는 수정하지 않았다.
