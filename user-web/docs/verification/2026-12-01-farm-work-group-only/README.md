# 공고 등록 작업군 단일 선택 — 독립 검증 (2026-12-01)

- 폴더: C:\Users\HCB\.codex\worktrees\farm-work-group-only\wonday
- 브랜치: codex/farm-work-group-only, HEAD bc102b2 (커밋·푸시·스테이징 없음, index 해시 변화 없음)
- 대상 계약: user-web/docs/farm-work-group-only-api.md
- 범위: 컴파일·정적 검사, 변경 코드에 닿는 기존 단위 테스트 + 새 보완 단위 테스트. 통합 테스트·DB·실제 서버는 실행하지 않았다.

## 결과 요약

| 구분 | 기준선(운영 변경 직후, 테스트 미갱신) | 갱신·보완 후 |
| --- | --- | --- |
| farm-api `compileJava compileTestJava` (offline) | 성공 | 성공 |
| insurance-api `compileJava compileTestJava` (offline) | 성공 | 성공 |
| user-web `tsc -b --noEmit` | — | 성공(오류 0) |
| user-web ESLint (src, 변경·신규 테스트) | — | 성공(경고·오류 0) |
| farm-api 영향 단위 테스트(23개 클래스) | 745건 중 3건 실패 | 769건 모두 통과(새 26건) |
| insurance-api 단위 테스트(5개 클래스) | — | 128건 모두 통과(새 7건) |
| user-web 영향 단위 테스트(14개 파일, 순차 실행) | 389건 중 28건 실패 | 407건 모두 통과(새 18건) |

기준선 실패 31건은 모두 이전 "작업형태 필수" 계약을 기대한 테스트였다(운영 코드 결함 아님).
user-web 첫 병렬 실행의 실패 1건은 Vite 의존성 캐시 rename 경합(ENOENT)이었고, 순차 실행(`--test-concurrency=1`)에서 재현되지 않았다.

## 갱신한 기존 테스트(목적 유지, 각 위치에 `갱신(2026-12-01)` 주석으로 이전 기대값 기록)

- user-web/tests/farm-job-create-support.mjs: FORM·DRAFT 기본값에서 workTypeCode "0058" 제거
- farm-job-create-model.test.mjs: 필드 집합에서 workTypeCode 제거, 품목 거절 문구 갱신, 작업형태 거절 사례 → 요청에 넣지 않음 확인
- farm-job-create-api.test.mjs: 선택지 결과는 crops만, workTypes 빈/누락 거절 사례 제거(새 테스트에서 허용 확인), POST 본문 작업형태 미전송 단언 추가
- farm-job-create-app.test.mjs: 작업형태 드롭다운 선택 제거 → 입력·문구 없음 확인, 로딩 문구, POST 본문 기대값
- farm-job-create-hook.test.mjs / app 복구 픽스처: 새 요청으로 저장된 공고는 workTypeCode null
- CreateJobPostingRequestValidationTest: "workTypeCode 빈 값" 거절 사례 제거(41자 거절은 유지)
- SelectionTermsTest: 작업형태 공백 단독 거절 → 작업형태 공백 + 작업군 없음 거절로 교체
- ApplicationConditionMapperTest: 약정 작업형태 단독 누락(작업군 있음) 사례 제거 — 작업군도 없는 경우는 agreedAllMissing·새 테스트에서 유지 확인

## 새 보완 테스트

- user-web/tests/farm-work-group-only.test.mjs (12건): 고용주·근로자 조회 파서 null 허용·숫자/누락 거절, 카드의 작업군 대체 표시와 기존 이름 유지, 조건 표의 행 숨김(작업군 있음)·유지(작업군 없음, 서버 확인 불가 표시), 보험 청구 상세 파서(null+작업군 허용, null+작업군 없음·빈/공백·숫자·누락 거절)와 표시(행 없음 / "기존 작업 코드")
- job-create model 2건·api 3건·hook 1건: workTypes 없는 선택지로도 등록 가능, 6개 작업군 어디서도 작업형태 추론 없음, 섞인 workTypeCode 미전송, 작업형태가 있어도 작업군 거절 유지, 기존 작업형태가 있는 공고·작업군이 다른 공고로는 미확정 차단을 풀지 않음
- farm-api WorkGroupOnlyContractTest (18건): 요청 null/빈/공백 허용·40/41자, 작업군 필수 유지, 저장 시 공백→null·기존 원문 보존, 조건 이력·약정의 null/기존 값 복사, 선정 조건(작업군 null·빈·허용값 외 거절, 기존 코드만 있는 과거 공고 통과), 조건 원문 JSON의 null 명시
- farm-api WorkGroupOnlyConditionMapperTest (8건): 최신·약정·지원 당시 이력에서 작업군 있음 → 작업형태 불확실성 없음, 작업군 없음/허용값 외 → 유지, 기존 코드 보존
- insurance-api WorkGroupOnlyAssignmentTests (4건)·WorkGroupOnlyClaimWorkTests (3건): null+작업군 허용, null+작업군 없음 거절, 기존 코드 규칙(40/41자, 빈/공백 거절)과 원문 유지, 호환 검사 메서드가 JSON에 나가지 않음

## V17 정적 검토(실행하지 않음)

- 세 컬럼의 원래 정의는 V1·V6의 `VARCHAR(40) NOT NULL`(DEFAULT·COMMENT·개별 COLLATE 없음, 테이블 utf8mb4). V17의 `MODIFY COLUMN … VARCHAR(40) NULL`은 타입·길이를 그대로 두고 NOT NULL만 해제한다. V2~V16에서 이 컬럼을 바꾼 이력은 없다.
- UPDATE·DELETE·DROP·값 보완이 없어 기존 행 값은 바뀌지 않는다. V1~V16 파일은 수정되지 않았다.
- Hibernate `ddl-auto: validate`는 nullability를 검사하지 않으므로 엔티티의 `nullable=false` 제거와 충돌하지 않는다.
- 모집 마감 대상 해시(RecruitmentCloseInput.part)는 null을 "-1:"로 처리해 null 작업형태에도 안전하다.

## 남은 확인(미검증)

- FlywayMigrationTests(통합, @Tag integration)는 아직 V1~V16·16건을 선언한다. V17 반영 갱신과 실행이 필요하다. CI의 `test`는 unitTest만 실행하므로 이 선언 때문에 CI가 실패하지는 않는다.
- 실제 MySQL에서 V17 적용, 기존 공고·조건 이력·약정 값 보존, 신규 null INSERT는 실행 검증하지 않았다.
- HTTP 직렬화·MockMvc 수준의 신규 null 요청/응답, 보험 서버 실제 폴링·청구 접수 흐름은 이번 단위 범위 밖이다.

## 보존 확인

- 운영 코드(user-web/src, farm-api/src/main, insurance-api/src/main, .github) 파일 해시가 검증 전후 동일, 원래 diff 동일
- index 해시 동일(스테이징 없음), 커밋·푸시 없음, 다른 worktree 미접근
- 변경 테스트 파일 `git diff --check` 통과, 기존 CRLF 줄바꿈 유지
- 빌드 리포트 경로: farm-api/build/reports/tests/unitTest, insurance-api/build/reports/tests/test (문서로 복사하지 않음)

## 추가 확인: FlywayMigrationTests V17 갱신 — 컴파일·정적 확인(2026-12-01 22:50)

위 단위 테스트 결과와 별개의 확인이다. 테스트·DB·마이그레이션은 실행하지 않았다. 상세: flyway-v17-static/README.md

- 대상: FlywayMigrationTests.java 갱신(V1~V17·17개, V3 업그레이드 14개, 버전 목록 "17", 작업형태 컬럼 3개 varchar(40)/YES/기본값 null, 기존 공고 work_type_code "W" 보존)
- 컴파일: `gradlew --offline compileJava compileTestJava` 성공(exit 0). dry-run으로 테스트·DB 작업이 연결되지 않음을 먼저 확인
- 정적 대조: V17 SQL·마이그레이션 파일 17개와 기대값·컬럼명·타입·null 허용·기본값 일치, 기존 보존 단언 유지, `git diff --check` 통과
- 관찰(결함 아님): revision·assignment의 기존 값 보존과 실제 NULL INSERT는 이 테스트가 확인하지 않음
- 위 "남은 확인"의 첫 항목(FlywayMigrationTests 선언 갱신)은 선언 갱신까지 반영됐다. 실행 검증은 여전히 남아 있다. 이 결과를 FlywayMigrationTests 통과나 V17 DB 적용 성공으로 해석하지 않는다.

## 추가 확인: PR P2 두 건 수정 검증(2026-12-01 23:16)

위 기록들과 별개의 실행이며 수를 합산하지 않는다. 상세: pr-p2-recheck/README.md

- 기준: HEAD 6dbfff8 + 미커밋 P2 수정(조회 계약 advice, 클라이언트 버전 2 헤더, HTTP 통합 테스트 기대 갱신)
- 컴파일(compileJava·compileTestJava, dry-run으로 테스트·DB 미연결 확인)·tsc·ESLint 성공
- 단위: 백엔드 33건(AdviceTest 5, 검증자 추가 MvcTest 5, WorkerJobPostingApiTest 20, MyJobPostingApiTest 3), 프런트 154건(farm-work-group-only 12, farm-job-api 94, farm-employer-api 48) 모두 통과. 프런트 2건은 헤더 집합 이전 기대를 갱신한 뒤 통과
- JobPostingHttpTests는 정적 확인만(실행 안 함). 확정 결함 없음, 관찰 3건
- 이 결과는 HTTP 통합 테스트 통과·V17 실제 적용·구버전 브라우저 혼합 배포 검증이 아니다
