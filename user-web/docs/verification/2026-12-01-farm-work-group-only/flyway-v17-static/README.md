# FlywayMigrationTests V17 갱신 — 컴파일·정적 확인 (2026-12-01)

이 기록은 컴파일과 정적 대조 결과다. FlywayMigrationTests 실행 결과나 V17의 실제 DB 적용 결과가 아니다.

## 작업 기준

- 폴더: C:\Users\HCB\.codex\worktrees\farm-work-group-only\wonday
- 브랜치: codex/farm-work-group-only
- HEAD: bc102b2 (기존 미커밋 변경 보존, 스테이징 0개, 브랜치 전환·병합 없음)
- 확인 대상: farm-api/src/test/java/com/wonday/farm/job/migration/FlywayMigrationTests.java (+15/−8)
- 대조 파일: farm-api/src/main/resources/db/migration/V17__make_legacy_work_type_optional.sql, V1~V16 파일 목록, farm-api/build.gradle

## 실행한 명령

JAVA_HOME=C:\Users\HCB\Desktop\woori-workspace\00.sw\jdk-21.0.12.1+1 (기존 JDK), farm-api 폴더, Gradle Wrapper 오프라인.

1. 작업 그래프 확인(실행 없음): `./gradlew --offline --console=plain --dry-run compileJava compileTestJava` → exit 0, 출력 gradle-dry-run.txt
   - 그래프: compileJava, processResources, classes, compileTestJava 4개뿐. unitTest·integrationTest·test·jacoco·bootRun 등 테스트·DB 작업이 연결되지 않음.
   - build.gradle의 dependsOn/finalizedBy는 test·jacoco·fullTest 계열에만 있고 compile 작업에는 없음.
2. 컴파일: `./gradlew --offline --console=plain compileJava compileTestJava` → exit 0 (2026-12-01T22:50:26~22:50:53+09:00), 출력 gradle-compile-output.txt
   - compileJava·processResources UP-TO-DATE, compileTestJava 실행(변경된 테스트 재컴파일). FlywayMigrationTests.class 생성 시각 22:50:50이 소스 수정 시각 22:47:24 이후.
3. 정적 확인: `git diff`(FlywayMigrationTests.diff로 보존), `git diff --check`(exit 0), 마이그레이션 파일 목록, V17·V6 SQL 및 테스트의 assertColumn·flyway 헬퍼 읽기.

실행하지 않은 것: 모든 테스트(FlywayMigrationTests 포함), DB 접속, SQL 실행, 마이그레이션 적용, 서버 실행, 설치·의존성 변경.

## 정적 확인 결과

| 항목 | 근거 | 판정 |
| --- | --- | --- |
| 마이그레이션 파일 | V1~V17 17개, 버전 연속(빠진 번호 없음) | 일치 |
| 빈 DB: migrationsExecuted 17, 적용 버전 "1"~"17" | 파일 17개 | 일치 |
| V3 데이터 업그레이드: 추가 14개, 적용 버전 "1"~"17" | target "3" 이후 V4~V17 = 14개 | 일치 |
| 컬럼명 | V17의 job_posting.work_type_code, work_schedule_revision.work_type_code, work_assignment.agreed_work_type_code와 테스트 3개 assertColumn이 동일 | 일치 |
| 타입 | V17 `VARCHAR(40)` ↔ 테스트 `"varchar(40)"`(information_schema.COLUMN_TYPE은 소문자) | 일치 |
| null 허용 | V17 `NULL` ↔ 테스트 IS_NULLABLE `"YES"` | 일치 |
| 기본값 | V17·V1·V6에 DEFAULT 없음 → nullable 컬럼의 COLUMN_DEFAULT NULL ↔ 테스트 기대 null | 일치 |
| 두 경로 모두 검사 | 빈 DB(44~46줄 부근)·업그레이드(90~92줄 부근) 양쪽에 3개 컬럼 추가 | 확인 |
| 기존 데이터 보존 | V3 시점 INSERT의 work_type_code 'W'를 V17 이후 SELECT로 "W" 단언. 기존 title·time_zone null·default_headcount·회원 식별 등 단언은 제거·약화 없음 | 유지 |
| diff | 삭제 8줄은 모두 같은 자리의 갱신(주석·메서드 이름 V16→V17, 16→17, 13→14, 버전 목록, SELECT 컬럼 추가). 기존 단언 삭제 없음 | 확인 |
| 공백 | `git diff --check` 오류 없음. 작업 파일 CRLF는 core.autocrlf=true에 의한 것(diff에 줄바꿈 변경 없음) | 확인 |
| 컴파일 | compileJava·compileTestJava 성공 | 성공 |

## 발견한 문제

확정 결함 없음. 관찰 사항만 기록한다(수정하지 않음).

- 관찰 1(검사 공백): 업그레이드 경로에서 기존 행이 있는 테이블은 job_posting뿐이다. V6은 work_schedule_revision에 기존 일정을 백필하지 않고(INSERT 없음) work_assignment 행도 만들지 않으므로, 두 테이블의 기존 작업형태 값 보존은 이 테스트로 확인되지 않는다. 권장(선택): 업그레이드 경로에서 V16까지 적용 후 revision·assignment 행을 넣고 V17 이후 값 보존을 단언하는 별도 검사.
- 관찰 2(검사 공백): 컬럼 메타데이터(IS_NULLABLE=YES)만 확인하고 실제 work_type_code NULL INSERT는 하지 않는다. 권장(선택): 빈 DB 경로에서 NULL INSERT 성공 단언 추가.
- 관찰 3(형식): 새 assertColumn 줄은 탭 들여쓰기, 바로 위 기존 work_group_id 줄(41~42·88~89줄)은 공백 들여쓰기다. 기존 혼용이며 공백 오류는 아니다.

## 한계

- 실제 MySQL에서의 V17 적용, NULL INSERT, 기존 데이터 보존은 실행 검증하지 않았다.
- 이번 결과는 FlywayMigrationTests 통과나 V17 DB 적용 성공을 뜻하지 않는다. 통합 테스트 실행은 별도 승인 범위다.
- 이전 단위 테스트 결과(상위 README의 farm-api 769건 등)는 이 수정 전 기록이며 이번 확인과 별개다.

## 보존 확인

- farm-api·insurance-api·user-web의 소스·테스트 파일 해시가 확인 전후 동일, index 해시 동일, 원래 diff 동일
- 이 폴더(flyway-v17-static)와 상위 README 추가 부분만 새로 작성
