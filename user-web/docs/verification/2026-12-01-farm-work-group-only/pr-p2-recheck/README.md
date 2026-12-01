# 작업군 V17 PR P2 두 건 수정 검증 (2026-12-01)

이 기록은 컴파일·단위 테스트·정적 확인 결과다. HTTP 통합 테스트 통과, 실제 V17 적용 성공, 실제 구버전 브라우저 혼합 배포 검증이 아니다.
이전 단위 테스트 수(상위 README의 769·128·407건, flyway-v17-static)와 합산하지 않는다.

## 작업 기준

- 폴더: C:\Users\HCB\.codex\worktrees\farm-work-group-only\wonday
- 브랜치: codex/farm-work-group-only
- HEAD: 6dbfff8 (feat: 공고 등록을 작업군 단일 선택으로 전환), 스테이징 0개, index 해시 f5e4c2a… 전후 동일
- 검증 대상 미커밋 변경: JobPostingReadContractAdvice(신규), JobPostingReadContractAdviceTest(신규), JobPostingHttpTests, FarmAuthClient, farmJobApi.ts, farmEmployerJobApi.ts, farm-work-group-only.test.mjs, farm-work-group-only-api.md

## 실행 명령과 결과

JDK: C:\Users\HCB\Desktop\woori-workspace\00.sw\jdk-21.0.12.1+1, Gradle Wrapper `--offline`. 셸 VITE_* 제거, Vite는 envDir:false. 설치·업데이트 없음.

| 명령 | 결과 | 출력 |
| --- | --- | --- |
| `gradlew --offline --dry-run compileJava compileTestJava` | exit 0. 그래프: compileJava·processResources·classes·compileTestJava만(테스트·DB 작업 없음) | gradle-dry-run.txt |
| `gradlew --offline compileJava compileTestJava` (23:16:00~23:16:28) | exit 0 | gradle-compile-output.txt |
| `gradlew --offline unitTest --tests *.JobPostingReadContractAdviceTest --tests *.JobPostingReadContractMvcTest --tests *.WorkerJobPostingApiTest --tests *.MyJobPostingApiTest` (23:16:50~23:17:19) | exit 0 | gradle-unit-output.txt, gradle-unit-summary.txt |
| `node --test --test-concurrency=1` 프런트 3개 파일(테스트 갱신 전, 23:16:05) | exit 1, 154건 중 2건 실패 | before-test-update/ |
| 같은 명령(테스트 갱신 후, 23:16:50~23:16:54) | exit 0 | node-run-output.txt |
| 파일별 `node --test tests/<파일>` (갱신 후) | 모두 exit 0 | node-file-*-output.txt |
| `npx tsc -b --noEmit` | exit 0, 오류 0 | tsc-output.txt |
| `npx eslint src/farmJobApi.ts src/farmEmployerJobApi.ts tests/farm-work-group-only.test.mjs tests/farm-job-api.test.mjs tests/farm-employer-api.test.mjs` | exit 0, 경고·오류 0 | eslint-output.txt |
| `git diff --check` | 오류 없음 | — |

## 단위 테스트 수(이번 실행)

| 파일 | 테스트 | 통과 | 실패 | 취소 | skip | todo |
| --- | --- | --- | --- | --- | --- | --- |
| JobPostingReadContractAdviceTest | 5 | 5 | 0 | — | 0 | — |
| JobPostingReadContractMvcTest(검증자 추가) | 5 | 5 | 0 | — | 0 | — |
| WorkerJobPostingApiTest | 20 | 20 | 0 | — | 0 | — |
| MyJobPostingApiTest | 3 | 3 | 0 | — | 0 | — |
| farm-work-group-only.test.mjs | 12 | 12 | 0 | 0 | 0 | 0 |
| farm-job-api.test.mjs | 94 | 94 | 0 | 0 | 0 | 0 |
| farm-employer-api.test.mjs | 48 | 48 | 0 | 0 | 0 | 0 |

- 백엔드 33건, 프런트 154건(3개 파일 순차 묶음 실행과 파일별 실행 수 일치). JUnit은 취소·todo 개념이 없어 "—"로 둔다.
- 선정 이유: advice 자체(AdviceTest), advice가 적용되는 두 컨트롤러의 기존 단위 테스트(WorkerJobPostingApiTest·MyJobPostingApiTest), 요청 헤더를 바꾼 두 클라이언트의 단위 테스트(farm-job-api: farmJobApi.ts, farm-employer-api: farmEmployerJobApi.ts), 변경된 호환 테스트(farm-work-group-only).
- 테스트 갱신 전 실패 2건: farm-job-api "목록: /me → GET …", farm-employer-api "/me → GET …/mine …". 두 테스트가 요청 헤더 집합을 정확히 `["accept"]`로 단언했기 때문이다(클라이언트가 계약 헤더를 추가한 데 따른 이전 기대값, 운영 결함 아님).

## 수정·추가한 테스트

- farm-job-api.test.mjs, farm-employer-api.test.mjs: 헤더 집합 기대를 `["accept", "x-farm-posting-contract"]`로 갱신하고 값 "2" 단언 추가. `갱신(2026-12-01 PR P2-1 조회 계약)` 주석에 이전 기대값 기록. 그 밖의 헤더(CSRF 등)가 없다는 목적은 유지.
- farm-api JobPostingReadContractMvcTest(신규 5건): standalone MockMvc에 실제 WorkerJobPostingApi·MyJobPostingApi·WorkerJobPostingErrorHandler·JobPostingReadContractAdvice와 관계없는 테스트 컨트롤러를 등록.
  - 근로자 목록·상세·고용주 내 공고 세 경로: 헤더 없음 → 새(null)·기존(0058) 항목 모두 유지, null 항목만 `""`/"작업형태 미지정", 버전 2 → JSON null. 두 응답은 null 항목의 두 필드 외 모두 동일(일정·좌표·작업군·집계·summary·hasNext 보존).
  - 응답 헤더: 계약 버전 1/2, Vary에 X-Farm-Posting-Contract, Cache-Control no-store.
  - "1"·"3"·" 2"·"" 값은 이전 계약.
  - 404 오류 응답은 변환·계약 헤더·Vary 없음. 같은 DTO를 돌려주는 다른 컨트롤러는 null 유지·계약 헤더 없음(assignableTypes·supports 범위 확인).

## 중점 검증

| 항목 | 근거 | 판정 |
| --- | --- | --- |
| 헤더 없는 이전 계약에서 새·기존 공고가 섞여도 둘 다 유지 | MvcTest 목록·내 공고, AdviceTest | 확인 |
| 이전 파서와 빈 문자열 호환 | bc102b2의 farmJobApi.ts 43·62줄, farmEmployerJobApi.ts 22·44줄: `text = typeof v === "string"`(빈 문자열 허용), workTypeName은 nullableText. 카드 표시는 `workTypeName \|\| workTypeCode` → "작업형태 미지정" | 소스상 호환 |
| 세 경로 모두 변환 | MvcTest 3경로 | 확인 |
| 버전 2는 실제 null | MvcTest·AdviceTest(isSameAs 원본) | 확인 |
| 기존 코드·이름과 다른 필드 보존 | MvcTest 필드 비교, advice 생성자 인자 순서를 세 DTO 레코드 선언과 대조(모두 일치) | 확인 |
| 원본 DTO·DB 미변경 | AdviceTest 원본 null 유지, advice는 새 레코드 생성만. DB·이력·약정·보험 코드 미변경 | 확인 |
| 오류 응답·다른 API 미적용 | MvcTest 404·OtherApi | 확인 |
| 계약 버전·Vary·no-store | MvcTest·AdviceTest | 확인 |
| 신규 클라이언트 버전 2 요청 헤더 | farm-work-group-only(목록·상세·내 공고), farm-job-api·farm-employer-api 갱신 단언 | 확인 |
| Spring MVC advice 선택·JSON 직렬화 | MvcTest(standalone, DB 없음) | 확인 |

## HTTP 통합 테스트 정적 확인(JobPostingHttpTests, 실행하지 않음)

| 항목 | 확인 내용 | 판정 |
| --- | --- | --- |
| 생략·null·빈 문자열·공백 → 201·DB null·일정 저장 | `longAt`이 201을 단언(파일 내 정의), `work_type_code IS NULL` 1건, work_schedule 2건, work_group_id 저장값, 버전 2 /mine JSON null | 일치 |
| 다른 필수 입력 유효 | 기본 본문은 JobPostingRequests.valid()(workGroupId OPEN_FIELD_HARVEST, 좌표·GMT+9·인원·일급·일정 2개). 등록 검증에 과거 날짜 거절 규칙 없음(WorkScheduleValidator는 순서만 검사)이라 고정 날짜도 기존 테스트와 같은 조건 | 일치 |
| 41자 거절·미저장, 기존 코드 저장·조회 | 거절 목록에서 "workTypeCode 빈 값"만 제거, "41자"는 유지(assertNothingStored 경로). 기존 코드 저장 단언 유지 + 버전 1·2 /mine에서 기존 코드 그대로 | 유지 |
| 혼합 목록·상세 | 같은 세션(헤더 없는 GET을 등록 전에 먼저 수행)으로 /mine·근로자 목록에서 모든 항목 문자열, 기존 공고 원래 코드, 새 공고 ""; 버전 2에서 새 공고 null; 근로자 상세 이전 "" / 버전 2 null; DB null | 일치 |
| 역할·세션·헤더·일정·페이지 | 고용주·근로자 각자 login(매번 새 회원 등록), /mine은 고용주, 목록·상세는 근로자. 일정은 Asia/Seoul 기준 +7일. 목록 size=100(허용 1~100), 후보는 posting.id desc라 방금 만든 두 공고가 첫 페이지 | 일치 |
| 보조 메서드 | FarmAuthClient에 `get(path, headerName, headerValue)` 오버로드만 추가, 기존 `get(path)`·`getWithSession` 불변. 컴파일 통과 | 이상 없음 |
| 통합 태그 | `@Tag("integration")`·`@SpringBootTest(RANDOM_PORT)`·`@Import(MySqlTestDatabase)` 유지 → `test`/`unitTest`에서 제외 | 유지 |

## 결함

확정 결함 없음. FIX_REQUEST 없음.

## 관찰

- O-1(HTTP 테스트 범위): 혼합 테스트는 이전 계약의 workTypeName "작업형태 미지정"과 응답 헤더(계약 버전·Vary·no-store)를 HTTP 수준에서 단언하지 않는다. 단위(MvcTest)에서는 확인했다. 통합에서도 보장하려면 단언 추가를 권장한다.
- O-2(헤더 유실 시): 프록시 등에서 X-Farm-Posting-Contract가 빠지면 새 웹은 `""`를 받는다. 파서는 허용하고 카드에는 작업군 대신 "작업형태 미지정"이 표시된다. 또 등록 결과 미확정 복구(useFarmJobCreation.matchesRequest)는 `workTypeCode === null`을 요구하므로 `""` 공고와 일치하지 않아 차단이 유지된다(중복 등록 방향으로는 안전하지만 복구 불가). 문서의 "누락되더라도 새 웹은 … 읽을 수 있다"는 표시에 한해 맞다. 현재 Vite 개발 프록시는 요청 헤더를 그대로 전달한다(운영 프록시 설정은 확인하지 않음).
- O-3(이전 웹 검색): 이전 웹의 검색 필터는 카드 type 값을 선택지로 모으므로 "작업형태 미지정"이 선택지로 보일 수 있다(표시 문제, 파싱 실패 없음).

## 미검증 범위

- JobPostingHttpTests·FlywayMigrationTests 등 통합 테스트는 실행하지 않았다. 실제 DB·Security 체인·세션에서의 동작, V17 실제 적용, null INSERT는 실행 검증하지 않았다.
- 실제로 이미 열린 구버전 브라우저와 새 서버의 혼합 배포는 검증하지 않았다(이전 파서 호환은 소스 대조와 서버 단위 테스트로만 확인).
- 운영 프록시의 사용자 정의 헤더 전달·캐시 동작은 확인하지 않았다.

## 보존 확인

- 운영 코드(farm-api/src/main, insurance-api/src, user-web/src) 해시 전후 동일, index 해시 동일, 커밋·푸시·브랜치 전환·병합 없음, 다른 worktree 미접근
- 테스트 변경: JobPostingReadContractMvcTest 신규, farm-job-api.test.mjs·farm-employer-api.test.mjs 각 1곳 갱신. JobPostingHttpTests·FarmAuthClient·AdviceTest·farm-work-group-only.test.mjs는 수정하지 않음
- 로그 줄 끝 공백: 최종 로그 0줄. before-test-update/의 실패 로그에만 Node 단언 출력의 들여쓰기 빈 줄(파일별 2줄, 묶음 4줄)이 있으며 원본 그대로 보존
