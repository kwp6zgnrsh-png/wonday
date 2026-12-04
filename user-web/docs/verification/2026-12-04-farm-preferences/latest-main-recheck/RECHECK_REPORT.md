# 맞춤 설정 최신 main(27becf4) 통합 재검증 (2026-12-04)

## 결론

**통합 상태로는 테스트가 통과하지 않습니다.** 프런트 단위 테스트 6개 파일 중 2개가 실패합니다.

| 파일 | 결과 |
|---|---|
| farm-preferences-app | 9개 실패 |
| farm-resume-app | 1개 실패 |

원인은 운영 코드가 아니라 테스트 준비에 있습니다. 통합 뒤 MY 화면이 이력서와 맞춤 설정을 모두 서버에서 불러오게 됐습니다. 그런데 두 테스트 파일은 상대 기능이 보내는 요청에 대한 가짜 응답이 없습니다(결함 I-1).

- 빠진 가짜 응답만 넣은 사본으로 돌리면 두 파일 모두 전부 통과합니다.
- 운영 코드와 원래 테스트 파일은 바꾸지 않았습니다.

나머지는 모두 문제없습니다.

- Java 컴파일
- 타입 검사, 린트, 문법 검사
- 나머지 4개 파일(hook, screen, salary-app, favorites-app)
- V1~V22 정적 확인

## 작업 폴더 상태 (전과 후 같음, 예상과도 같음)

| 항목 | 값 |
|---|---|
| 폴더 | `C:\Users\HCB\.codex\worktrees\farm-preferences\wonday` |
| 브랜치 | `codex/farm-preferences` |
| HEAD | `36021f96` |
| MERGE_HEAD | `27becf48` (`Merge pull request #139 …`, 병합 커밋 대기) |
| 미해결 충돌 | 0개 |
| 스테이징 | 497개 |
| 인덱스 해시 | `b32a7f9f…` |

- 병합 완료·병합 취소·스테이징 변경·커밋은 하지 않았습니다.
- 제가 바꾼 파일은 없습니다(`after/changed-files.txt`가 비어 있음).
- status 목록도 전과 후가 같습니다.
- 새로 만든 것은 이 기록 폴더 `latest-main-recheck/`뿐입니다. 안에 `repro/` 사본 2개가 들어 있습니다.

## 1. 컴파일·정적 검사

| 명령 | 위치 | 종료 코드 | 결과 | 로그 |
|---|---|---|---|---|
| `./gradlew --no-daemon --offline --console=plain compileJava compileTestJava` | farm-api | 0 | BUILD SUCCESSFUL | logs/compile.log |
| `tsc --noEmit -p tsconfig.json` | user-web | 0 | 오류 없음 | logs/tsc.log |
| `eslint App.tsx FarmProfileJobs.tsx FarmServerPreferences.tsx useFarmPreferences.ts FarmServerResume.tsx` | user-web | 0 | 오류 0, 경고 0 | logs/eslint.log |
| `node --check` (6개 테스트 파일) | user-web | 모두 0 | 문법 오류 없음 | logs/node-check.log |

Gradle 관련 확인 사항:

- 실행된 작업은 `compileJava`, `processResources`, `classes`, `compileTestJava` 4개뿐입니다. 테스트 작업은 실행되지 않았습니다.
- `farm-api/build/test-results/unitTest` 폴더 시각은 10:10 그대로입니다. 이번 실행으로 테스트 결과가 새로 생기지 않았다는 뜻입니다.
- 통합 테스트 클래스는 컴파일만 됐습니다(`FlywayMigrationTests`, `PostingApplicantGroupPagingIntegrationTest` 등). 실행하지 않았습니다.

## 2. 프런트 단위 테스트 (파일마다 따로 실행)

환경 변수:

- `FARM_TEST_VITE_CACHE_DIR=user-web/docs/verification/2026-12-04-farm-preferences/latest-main-recheck/.vite-cache-tmp` (끝나고 지움)
- `FARM_TEST_VITE_CONFIG_LOADER=runner`

명령은 user-web 폴더에서 `node --test tests/<파일>.test.mjs`로 실행했습니다.

| 파일 | 종료 코드 | 전체 | 통과 | 실패 | 취소 | 생략 | todo | 로그 |
|---|---|---|---|---|---|---|---|---|
| farm-preferences-hook | 0 | 47 | 47 | 0 | 0 | 0 | 0 | logs/run1/farm-preferences-hook.log |
| farm-preferences-screen | 0 | 36 | 36 | 0 | 0 | 0 | 0 | logs/run1/farm-preferences-screen.log |
| **farm-preferences-app** | **1** | 20 | 11 | **9** | 0 | 0 | 0 | logs/run1/farm-preferences-app.log |
| **farm-resume-app** | **1** | 15 | 14 | **1** | 0 | 0 | 0 | logs/run1/farm-resume-app.log |
| farm-salary-app | 0 | 12 | 12 | 0 | 0 | 0 | 0 | logs/run1/farm-salary-app.log |
| farm-favorites-app | 0 | 146 | 146 | 0 | 0 | 0 | 0 | logs/run1/farm-favorites-app.log |

### 실패 내용

**farm-preferences-app — 9개 실패**

- 8개는 테스트 정리 단계(`afterEach`, 35행)의 "예상 밖 요청" 검사에서 실패합니다.
  - 걸린 요청: `GET /api/farm/me/resume` (테스트마다 1~2번)
  - 실패한 테스트: 37, 41, 42, 56, 57, 58, 59, 70행
- 1개(69행 "이력서 편집은 기존대로 열림")는 이력서 폼(`form[aria-label="이력서·경력"]`)이 나타나지 않아 실패합니다.
  - 이력서를 서버에서 불러오지 못하니 폼이 열리지 않습니다.

**farm-resume-app — 1개 실패**

- `[회귀 R-4] 서버 이력서 폼을 열 때 기존 화면 스크롤 복원`의 73행 `assert.ok(seen.length>0)`에서 실패합니다.
- 이 테스트의 첫 단계는 "맞춤 설정"을 눌러 화면이 스크롤되는지 보는 것입니다.
- 통합 뒤 "맞춤 설정"은 서버 맞춤 설정 편집기를 엽니다. 이 편집기는 서버 조건을 불러온 뒤에 스크롤합니다.
- 그런데 이 테스트에는 맞춤 설정 조회에 대한 가짜 응답이 없습니다. 그래서 스크롤이 일어나지 않습니다.

## 결함

### I-1 (P2) 통합 뒤 두 App 테스트에 상대 기능의 배경 요청 모의가 빠짐

**재현:** 위 실행 로그를 보면 됩니다. 다른 조건 없이 이 두 파일을 그대로 실행하면 실패합니다.

**운영 코드 문제가 아니라는 근거:** 두 테스트 파일의 사본을 만들고, 빠진 가짜 응답만 추가해 실행했습니다(운영 코드는 그대로 사용).

| 사본 | 추가한 가짜 응답 | 결과 | 로그 |
|---|---|---|---|
| `repro/preferences-app-with-resume-mock.test.mjs` | `GET /api/farm/me/resume` → 빈 이력서(version 0) | 종료 코드 0, 20/20 통과 | logs/probe/preferences-app-with-resume-mock.log |
| `repro/resume-app-with-preferences-mock.test.mjs` | `GET /api/farm/me/job-preferences` → 미등록 조건, `GET /api/farm/job-search/options` → 빈 선택지 | 종료 코드 0, 15/15 통과 | logs/probe/resume-app-with-preferences-mock.log |

**영향:** 지금 상태로는 CI의 프런트 테스트가 실패합니다. 원래 파일의 예상 밖 요청 검사는 약하게 바꾸면 안 됩니다. 각 테스트 파일에 상대 기능의 요청을 직접 가짜 응답으로 넣어 주는 방식으로 고쳐야 합니다.

**참고:** 69행의 테스트 이름 "이력서 편집은 기존대로 열림(팀원 화면 유지)"은 예전 로컬 이력서 화면을 전제로 붙은 이름입니다. 위 사본에서는 서버 이력서 폼(같은 aria-label)이 열려 통과했습니다.

## 주요 확인 항목

| 항목 | 결과 | 근거 |
|---|---|---|
| MY에서 맞춤 설정과 이력서가 각각 올바른 서버 화면으로 열림 | 원래 파일에서는 실패(I-1). 모의를 보완한 사본에서만 통과 | preferences-app 69행, resume-app R-4 |
| 맞춤 조건 저장·목록 검색·빈 조건 안내·페이지 처리 | screen·hook은 통과. app에서는 해당 테스트 일부가 I-1로 실패 | screen "다음 페이지는 같은 조건의 page=1 …", "빈 조건 → …", app 46·47·51·55행은 통과 |
| 최신 서버 조건과 초안을 함께 보여 주고, 새로 확인하기 전에는 저장하지 않음 | 통과 | screen [회귀 PR140] 409 뒤 … |
| focus 이벤트 없이 로그인 확인 버튼으로 복구 | 통과 | hook·screen [회귀 P140-1] |
| blur 뒤 늦게 온 세션 응답으로 자료가 다시 보이지 않음 | 통과 | hook·screen [회귀 PR140] blur 뒤 … |
| 진행 중인 PUT 유지, 실제로 화면을 떠나면 중단, 계정·역할 변경 시 정보 숨김 | hook은 통과. app의 "저장 중 다른 탭 이동"은 I-1로 실패 | hook 이탈·복귀·A→B→A 계열, app 61행 복귀 3개는 통과 |
| 초안·이전 성공·미확정 보존, 사용자 포커스 보호 | hook·screen 통과. app의 D-2 키보드 2개는 I-1로 실패 | hook 미확정 계열, screen 초점 예약 검사 |
| 통합으로 생긴 배경 요청을 명시적으로 모의, 예상 밖 요청 검사 유지 | **미충족 (I-1)** | 위 결함 |
| favorites·salary App | 통과 | 146/146, 12/12 |

## 3. V20·V21·V22 정적 확인

SQL·Flyway·실제 DB는 실행하지 않았습니다. 아래는 파일을 읽고, 컴파일이 성공했는지만 확인한 결과입니다. 실제 DB에 적용해 성공했다는 뜻이 아닙니다.

**마이그레이션 파일**

- `farm-api/src/main/resources/db/migration`에 V1~V22가 각각 1개씩, 총 22개 있습니다.
- 빠진 번호도, 겹치는 번호도 없습니다.

**FlywayMigrationTests 기대값**

| 경우 | 기대값 | 적용 버전 목록 |
|---|---|---|
| 신규 DB | 22개 | `"1"`~`"22"` 전체 (`containsExactly`) |
| V3 이후 | 19개 | `"1"`~`"22"` 전체 (`containsExactly`) |
| V19 이후 V20→V21→V22 | 3개 | 1~19 확인 후 1~22 (`containsExactlyElementsOf`) |
| V21 이후 V22 | 1개 | 마지막에 1~22 |

V21 이후 테스트는 "중간에 V21까지 적용된 상태" 목록은 따로 확인하지 않습니다. V19 테스트는 확인합니다.

**main(27becf4)과 비교**

main판과 지금 파일을 비교하면 바뀐 것은 다음뿐이고, 지워진 검사는 없습니다.

- V22 반영: 개수, 버전 목록, 메서드 이름
- `assertEmptyPreferences` 호출 추가
- V21 이후 테스트 추가

**버전별 검사가 남아 있는지**

| 버전 | 남아 있는 검사 |
|---|---|
| V18 | 기존 공고의 `work_location`을 보존하고, 좌표·지역 코드는 NULL로 둠 (135행 근처) |
| V19 | `assertEmptyFavorites`: 찜 테이블 2개가 비어 있음 |
| V20 | `workerWithdrawalReasonAllowsOnlyNotSelectedAndKeepsExistingReasons`: CHECK 제약 위반 2건, 기존 사유 `WORK_CANCELLED`를 계속 허용, 지원 행 값 보존 |
| V21 | `assertEmptyResume`: 열 6개(member_id, summary, experience, vehicle_ownership, resume_version, updated_at_utc)와 빈 테이블. 열 이름과 형식이 V21 SQL과 같음 |
| V22 | `assertEmptyPreferences`: 열 6개(member_id, region_codes, crop_codes, work_group_ids, version, updated_at_utc)와 빈 테이블. 열 이름과 형식이 V22 SQL과 같음 |

**생성자·메서드·중괄호**

`compileTestJava`가 성공했으므로 문법상 맞습니다. 메서드 이름도 V22를 반영했습니다(`emptyDatabaseAppliesV1ThroughV22` 등).

**문서의 배포 순서**

- `farm-preferences-api.md`: "V18→V19→V20→V21→V22". 실제 파일과 맞습니다.
- `farm-application-withdrawal-api.md`: V18→V19→V20. 실제 파일과 맞습니다.
- `farm-resume-api.md` 47행: "현재 체크아웃은 V1~V21 총 21개". 이력서 브랜치 시점의 설명이라, 통합된 지금 브랜치(22개)와는 숫자가 다릅니다. 결함은 아니지만 읽을 때 헷갈릴 수 있습니다.

**참고:** V22 SQL에는 `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4`가 없습니다. V21에는 있습니다. 그래서 V22 테이블은 DB 기본값을 따릅니다. 값이 영문·숫자 코드라 결함으로 보지는 않았습니다.

## 한계

- 실제 DB·Flyway·SQL 실행, Java 테스트(단위·통합), 브라우저 테스트, 전체 npm test는 하지 않았습니다. V20~V22가 실제 DB에 적용되는지는 확인되지 않았습니다.
- 프런트 테스트는 지정한 6개 파일만 실행했습니다. jsdom과 가짜 fetch를 쓰므로 실제 서버와 브라우저 동작은 확인하지 않았습니다.
- I-1이 고쳐진 뒤 같은 6개 파일을 다시 확인해야 합니다. 사본에서 통과한 결과를 원래 파일의 통과로 볼 수는 없습니다.
- 공유 `node_modules/.vite`·`.vite-temp` 폴더의 시각은 전후가 같습니다(10:18).
