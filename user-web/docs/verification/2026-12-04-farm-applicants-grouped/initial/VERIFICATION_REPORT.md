# 공고별 지원자별 보기 최초 검증 (2026-12-04)

- 폴더 `C:\Users\HCB\.codex\worktrees\farm-applicants-grouped\wonday`, 브랜치 `codex/farm-applicants-grouped`, HEAD fa3156f0, 스테이징 0
- 시작 시 미커밋: 수정 6개, 새 파일 7개 (before/status.txt)
- 판정: 권한·개인정보·쓰기 보존은 통과. 작은 결함(P3) 3건. 운영 코드는 수정하지 않음.

## 결함
| 번호 | 등급 | 내용 | 위치 | 재현 |
|---|---|---|---|---|
| G-1 | P3 | 필터를 고른 뒤 상세에 갔다 오거나 pagehide 뒤 돌아오면 필터가 '전체'로 바뀜. 상태를 목록 안에만 두고 목록이 다시 만들어지기 때문 | FarmEmployerPostingDetail grouped 줄, FarmPostingApplicants useState | farm-posting-applicants-app [G-1] 2개 |
| G-2 | P3 | NOT_SELECTED + WORKER_WITHDRAWN인데 근무 상태가 NOT_SELECTED인 잘못된 응답을 받아들여 '미선정'으로 표시. 반대 방향만 검사함. 현재 서버 SQL 문자열로는 이런 응답이 나오지 않음 | farmPostingApplicantsApi.ts | farm-posting-applicants-api [G-2] 1개 |
| G-3 | P3 | 지원자별 보기에서 연 상세의 뒤로 버튼이 '날짜별 모집 현황으로'라고 쓰였지만 지원자별 보기로 감 | FarmApplicants 첫 버튼 | farm-posting-applicants-app [G-3] 1개 |

G-1 중 상세 왕복 부분은 문서에 명시된 요구가 아니라 사용성 판단이다.

## 관찰
1. 문서는 20/50/100명이지만 서버는 1~100 아무 수나 받는다. 화면은 세 값만 보낸다.
2. 프런트는 사람·날짜 순서를 검사하지 않고 서버 순서대로 표시한다. 순서는 SQL 선언과 서비스 테스트로만 확인했다.
3. 페이지를 넘기는 사이 재지원하면 그 사람의 기준 번호가 커져 다음 페이지에 다시 나올 수 있다. 코드 검토만 했다.
4. 날짜별 상세 제목은 최신 일정 날짜, 지원자별 버튼은 약정 날짜라 서로 다를 수 있다. 상세 제목은 기존 동작이다.

## 실행 결과 (파일별, 합산하지 않음)
Java (JAVA_HOME jdk-21.0.12.1+1, `gradlew --no-daemon --offline --console=plain`)
- `compileJava compileTestJava --rerun-tasks` 종료 0, 실제 실행
- `unitTest --rerun --tests <7개 클래스>` 종료 0, 실제 실행. 실패·오류·생략 0
  - PostingApplicantGroupApiTest 7, PostingApplicantGroupServiceTest 13, PostingApplicantGroupRepositoryDeclarationTest 6
  - WorkApplicantApiTest: 오류 응답 16, 정상 응답 6
  - WorkApplicantQueryServiceTest: 전체 연락처 11, 상세 5, 필터 25, 목록 4, 소유권 10, 페이지 9, 바깥 클래스 2
  - WorkApplicantRepositoryDeclarationTest 6, WorkApplicantCursorTest 21

프런트 `node --test tests/<파일>.test.mjs`, skip·todo 0
| 파일 | 통과/전체 | 종료 |
|---|---|---|
| farm-posting-applicants-api (2회 동일) | 62/63 (G-2) | 1 |
| farm-posting-applicants-app (2회 동일) | 16/19 (G-1 2, G-3 1) | 1 |
| farm-applicants-api | 24/24 | 0 |
| farm-applicants-screen | 54/54 | 0 |
| farm-applicants-app | 6/6 | 0 |
| farm-employer-app | 18/18 | 0 |
| farm-selection-screen | 50/50 | 0 |
| farm-early-end-screen | 59/59 | 0 |
| farm-work-cancellation-screen | 50/50 | 0 |
| farm-work-completion-screen | 54/54 | 0 |

tsc 0, ESLint(변경·신규 소스 6개) 0, node --check 3개 0, git diff --check·--cached --check 0.
logs/draft는 작성 중 중간 기록이며 결과로 세지 않는다.

## SQL 대조 (실행 안 함)
- 두 쿼리 모두 공고·고용주·현재 회차(is_current=1) 조건이 있다.
- 사람별 묶음 뒤에 상태를 판정하고, 날짜 조회에는 상태 조건이 없어 모든 현재 날짜를 반환하는 선언이다.
- 확정 전후 날짜: coalesce(약정일, 일정일). 정렬: 사람 기준 번호, 근무일·일정 ID.
- 중복 요인: work_assignment는 지원당 1개, work_change는 배정당 1개, 현재 지원은 일정·사람당 1개로 UNIQUE 제약이 있어 조인으로 행이 늘지 않는다.
- 새 마이그레이션 없음(V1~V19 19개).

## 한계
실제 SQL·DB, Security 필터, 서버, 브라우저, 외부 API, 통합·Playwright·전체 테스트는 실행하지 않았다. 쓰기 경로는 새 진입 경로에서 선정만 직접 확인했고 취소·조기 종료·완료는 기존 화면 테스트로 확인했다.

## 변경 파일
- 새 테스트: PostingApplicantGroupApiTest, PostingApplicantGroupServiceTest, PostingApplicantGroupRepositoryDeclarationTest, farm-posting-applicants-{api,app}.test.mjs, farm-posting-applicants-support.mjs
- 이 기록 폴더. git이 무시하는 farm-api/build·.gradle 갱신. 기존 테스트 수정 없음. 공유 캐시 변경 없음.
