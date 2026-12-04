# 이력서 단위 검증 (2026-12-03)

## 결론
핵심 흐름은 통과. 결함 4건: R-1(중간), R-2(낮음), R-3(낮음), R-4(낮음). 관찰 3건.

## 실행
- 프런트(위치 user-web): `node --test tests/<파일>.test.mjs`. FARM_TEST_VITE_CACHE_DIR=이 폴더 .vite-cache-tmp(절대 경로, 종료 후 삭제), FARM_TEST_VITE_CONFIG_LOADER=runner
- 서버(위치 farm-api, JDK 21): `gradlew --offline testClasses unitTest --rerun --tests *.resume.ResumeServiceTest --tests *.resume.ResumeApiTest`
- 타입: `tsc -p tsconfig.app.json --noEmit --incremental false --composite false` 종료 0

| 파일 | 받은 상태 통과/전체 | final-1 | final-2 |
|---|---|---|---|
| ResumeServiceTest | 8/8 | 21/21 | 21/21 |
| ResumeApiTest | 4/4 | 9/14 | 9/14 (실패 5 = R-2) |
| farm-resume-api | 4/4 | 41/41 | 41/41 |
| farm-resume-hook | 4/4 | 41/43 | 41/43 (실패 2 = R-1) |
| farm-resume-screen | 3/3 | 17/17 | 17/17 |
| farm-resume-app | 2/2 | 11/15 | 11/15 (실패 4 = R-1 1, R-3 2, R-4 1) |
| farm-login-app | 13/14 | 14/14 | 14/14 |
| farm-condition-confirmation-app | 10/11 | 11/11 | 11/11 |
| farm-salary-app | 9/11 | 11/11 | 11/11 |
| insurance-auth-app | 23/24 | 24/24 | 24/24 |
| farm-app-history-app | 10/10 | 10/10 | 10/10 |
| farm-insurance-guide-app | 18/18 | 18/18 | 18/18 |
| farm-employer-app | 18/18 | 18/18 | 18/18 |
| auth-bottom-navigation | 1/1 | 1/1 | 1/1 |

skip·todo 0. 실행 간 건수는 더하지 않는다.
logs/authoring은 작성 중 실행이다. 첫 api 실행은 검증자의 중단 테스트 오류로 시간 초과, hook의 이전 회원 검사 1건도 검증자 테스트 오류였다. 둘 다 고쳤다. authoring 로그 일부는 재실행으로 덮였다.

기존 테스트 실행 이유: 근로자 MY가 열리면 새 이력서 조회가 일어난다. 4개 파일 5건은 이 조회의 모의 응답이 없어서 실패했다. 모의 응답을 추가하고 farm-login-app은 실제 조회 수(세션 확인 1회, 조회 전후 2회)를 기대값에 더했다. 다른 기존 기대값은 바꾸지 않았다.

## 결함
### R-1 (중간) 일반 403 뒤 최신 비교 없이 다시 저장할 수 있음
재현: 저장 PUT이 403 FORBIDDEN. 결과: needsComparison=false, 체크 유지, 저장 버튼 활성. GET 실패 뒤에도 비교 필요 상태가 없다.
원인: useFarmResume.ts save의 resolved가 status===409만 인정. 안내 문서와 요청 3항은 409·일반 403 모두 비교 필요.
영향: 문서가 요구하는 비교 단계를 건너뛴다. 서버 버전 검사로 다른 저장을 덮지는 않는다.
제안: 전송된 확정 403도 needsComparison=true. 단, 선행 미확정은 지우지 않는다.

### R-2 (낮음) 서버가 잘못된 JSON 자료형을 자동 변환
재현: expectedVersion 0.9, "0", 1.0 / summary 123, true. 결과: 400이 아니라 서비스까지 전달.
원인: ResumeService.Input에 엄격한 역직렬화가 없다. 급여 계좌·지원 등 다른 쓰기 API는 엄격하다.
영향: 잘못된 버전이 다른 버전으로 바뀌어 처리될 수 있다. 앱 화면은 이런 값을 보내지 않는다.
제안: 기존 엄격 역직렬화 방식 적용.

### R-3 (낮음) 이력서 수정·입력창 닫기 버튼에서 키보드 위치 상실
재현: 버튼에 초점을 두고 누르면 버튼이 사라지고 activeElement가 body.
참고: 이력서 수정 버튼이 사라지는 구조는 이전 화면에도 있었다. 입력창 닫기는 새 버튼이다.
제안: 열면 첫 입력칸, 닫으면 이력서 수정 버튼으로 이동.

### R-4 (낮음) 이력서 입력창을 열 때 화면 이동이 사라짐
재현: 이력서 수정 클릭. scrollTo 호출 0회(맞춤 설정은 호출됨).
원인: FarmProfileJobs.tsx의 resumeForm ref가 새 resumeContent에 연결되지 않는다.
영향: 기존 화면 동작 유지 조건과 다르다.

## 관찰 (결함으로 세지 않음)
1. 재확인 중 외부 요소로 초점을 옮겼다가 바로 풀면(그 사이 화면 갱신 없음) 완료 때 이력서 영역으로 이동한다. 임시 검사로 확인 후 삭제(authoring 로그 PROBE: SECTION).
2. vehicleOwnership을 본문에서 빼면 null(미입력)로 처리되는 구조다. 코드로만 확인.
3. ResumeService.Input의 기본 toString에 이력서 내용이 들어간다. 급여 계좌 요청은 가린다. 실제 로그 출력은 확인하지 않았다.

## V21 정적 확인
- worker_resume 테이블 하나만 만든다. UPDATE·이관 없음.
- 현재 마이그레이션 V1~V18+V21. FlywayMigrationTests 기대 19개·추가 16개와 맞다. 컴파일만 하고 실행하지 않았다.
- V19·V20 통합 후 21개·18개로 조정 필요. 배포 순서 V18→V19→V20→V21. V21을 먼저 적용하지 않는다.

## 미검증
실제 DB·행 잠금 경합·트랜잭션 롤백·Flyway 실행, 실제 Security/CSRF 필터, 서버 기동, 실제 브라우저·스크린리더, 외부 API, ESLint, 통합·전체 테스트, 지정 외 테스트.

## 실행 전후 상태
before/, after/ 참고. 받은 이력서 프런트 테스트는 앞부분 바이트 동일, 서버 테스트는 닫는 괄호 앞에만 추가. 운영 코드 변경 없음.
