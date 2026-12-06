# 고용주 홈·내 공고·상세 실제 API 연결

작성일: 2026-12-01
작업 폴더: C:\Users\HCB\.codex\worktrees\farm-employer-jobs\wonday
브랜치: codex/farm-employer-jobs
기준 main: f98572d
원래 wonday의 PR #67 미커밋 수정은 복사하거나 변경하지 않았다. 이 브랜치에는 PR #67 급여 계좌 변경이 포함되지 않았다.

## 요청과 파일 흐름

농업 고용주 세션으로 GET /api/farm/job-postings/mine → 기존 프록시 → GET /api/job-postings/mine를 호출한다.
브라우저가 고용주 ID를 요청 파라미터로 보내지 않는다. GET이므로 CSRF 발급이나 쓰기 요청은 없다.

App → useFarmEmployerJobs → farmEmployerJobApi → MyJobPostingApi → JobPostingQueryService → WorkScheduleRepository.
응답은 farmEmployerJobPresentation이 기존 카드 모양으로 변환하고 FarmHomeJobs·FarmWorkManagement·FarmEmployerPostingDetail이 표시한다.

기존 API가 모든 본인 공고와 상세 조건을 반환하므로 새 상세 경로는 만들지 않았다. 상세 진입 시 같은 API를 다시 읽고 해당 공고 ID를 찾는다. 없으면 이전 카드 자료를 상세로 보여주지 않고 목록 확인을 안내한다.

## 서버 집계 기준

- 모집 중 공고: 조회 서버 시각보다 시작이 늦고 OPEN인 날짜가 하나라도 있는 공고. 정원이 차도 포함한다.
- 시작 경계(동일 시각)는 모집 중이 아니다. 잘못된 시간대·누락된 시작 시각·일광절약의 모호한 시각은 모집 중으로 추정하지 않는다.
- 지원자: 모든 회차·상태의 지원에서 같은 근로자는 한 명이다.
- 지원 대기: 현재 회차이고 WORK-01과 같은 표시 상태가 PENDING인 근로자만 센다. 조건 재확인 대기는 포함한다.
- 취소·조기 종료·완료·확정·미선정·REMOVED 날짜의 지원은 대기로 세지 않는다.
- 날짜·공고·고용주 전체의 각 조회 범위에서 DISTINCT worker_id로 집계한다. 날짜별/공고별 인원을 더해서 상위 인원으로 표시하지 않는다.
- 확정 인원과 남은 정원은 기존의 비취소 약정 점유 정책을 유지한다. 개인 정보나 연락처는 읽지 않는다.
- REPEATABLE_READ 한 트랜잭션에서 소유 공고·날짜·집계를 읽고, 한 번 읽은 jobClock 시각으로 모집 여부와 asOf를 만든다.

기존 응답 필드는 유지하고 다음을 추가했다.

- 루트: summary(postingCount, recruitingPostingCount, applicantCount, pendingCount), asOf(오프셋 포함 서버 조회 시각)
- 공고: cropName, workTypeName, applicantCount, pendingCount, recruiting
- 날짜: pendingCount, recruiting

예: 같은 사람이 두 날짜에 지원하고 다른 사람이 한 날짜에 지원했다면 날짜별 지원 건수 합은 3이지만 공고 지원자는 2명이다. 같은 고용주의 다른 공고에도 지원한 사람은 고용주 전체 집계에서도 한 명이다.
DB 스키마·마이그레이션·저장 동작은 변경하지 않았다.

## 화면과 요청 수명

- 고용주 홈의 전체/모집 중/지역별·목록/캘린더와 내 공고의 지도·농장 선택·조건 화면을 재사용한다.
- 홈은 전체 공고·모집 중 공고·전체 지원자·지원 대기를, MY는 등록 공고·모집 중·지원 대기를 실제 응답으로 표시한다.
- 카드의 공고별 인원과 상세의 날짜별 인원은 서버 값을 표시한다. 모집 중 필터는 브라우저 시계나 남은 정원으로 추정하지 않는다.
- 전체 소유 공고를 받은 후 기존 클라이언트 필터·다음 내역 불러오기를 사용한다. 공개 공고 서버 검색 기능을 구현한 것은 아니다.
- 지도는 기존 경기도 지도다. 다른 지역 작업지도 목록에 보존하며 상세에는 저장 좌표를 사용한다.
- 조회 중/실패/실제 0건을 구분하며 미확인 숫자는 —로 표시한다. 실패를 0건·등록 공고 없음으로 바꾸지 않는다.
- 같은 고용주 /me를 요청 전후 확인한다. 계정·역할 변경은 데이터를 반환하지 않는다. 소유자 조건과 최신 역할 검사는 서버에서도 적용한다.
- 화면·회원 변경·pagehide 시 조회를 중단하고 늦은 응답을 무시한다. pageshow.persisted에서는 새 조회를 예약한다.
- 서버 응답은 200·JSON·ID·날짜·카운터 관계 등을 검증하고 필요한 필드만 상태에 복사한다. 저장소·로그에 응답을 저장하지 않는다.
- 조회 당시 모집 상태이며 내 공고 새로고침으로 갱신한다. 화면에 조회 기준 시각을 표시한다.
- 공고 등록·지원자 명단/선정·모집 변경·완료는 이번 연결 범위가 아니다. 기존 등록 폼 배치는 유지하되 브라우저에만 저장하고 완료로 표시하는 동작을 차단했다. 지원 현황 메뉴도 명단 연결 전 0건이라고 표시하지 않는다.

## 별도 worktree 실행

1. IntelliJ에서 이 worktree를 새 창으로 연다. 원래 wonday의 서버와 프런트는 그대로 둔다.
2. FarmApiApplication은 기존 일반 실행 설정을 사용한다. 별도 demo 프로필은 사용하지 않는다.
3. Program arguments에 아래 두 항목을 넣는다. 실제 .env 내용이나 키를 복사·변경하지 않는다.

~~~text
--server.port=18082
--spring.config.import=optional:file:C:/Users/HCB/Desktop/wonday/.env[.properties]
~~~

4. 이 worktree의 농업 서버를 실행한다. 이번에는 서버 응답에 집계 필드가 추가됐으므로 기존 main 서버만 실행해선 새 프런트 응답 계약을 확인할 수 없다.
5. 새 PowerShell에서 프런트를 실행한다. 의존성은 이 worktree에서 별도로 준비했다.

~~~powershell
cd C:\Users\HCB\.codex\worktrees\farm-employer-jobs\wonday\user-web
$env:FARM_API_TARGET = "http://127.0.0.1:18082"
npm.cmd run dev -- --port 5174
~~~

## 프런트에서 직접 확인

고용주로 로그인해 공고 등록으로 자료를 준비하고 홈·내 공고·상세·MY의 동일 공고를 비교한다. 모집 중은 시작 전 OPEN 날짜가 하나라도 있는 공고이며 정원이 차도 포함한다. 지원자·대기는 현재 회차를 사람별로 중복 제거해 집계하고, 날짜별 현황은 각 날짜의 실제 지원·확정 자료로 확인한다. 고정된 예시 인원수 대신 조회 응답과 화면 집계가 일치하는지 비교한다.

## 검증과 후속 단위 테스트

- Java 운영 코드 compileJava --offline 통과. JDK 21 경로를 해당 명령에만 지정했다.
- 프런트 TypeScript noEmit 및 변경 TS/TSX 8개 파일 ESLint 통과.
- 단위/통합 테스트·서버·DB·시연 데이터 생성·커밋·푸시는 실행하지 않았다.
- 실제 MySQL native 집계와 전체 Security·브라우저 실행은 미검증이다.
- 후속 단위 테스트: JobPostingQueryServiceTest와 기존 생성자 소비 클래스, MyJobPostingApiTest, 조회 SQL 선언, 새 API/훅/카드·App, 기존 근로자 조회·APP-04·인증 영향.
- 재지원·동일인 복수 날짜/공고·REMOVED/약정/완료·조건 재확인 대기, OPEN 시작 경계와 정원 충족, 조회 실패와 계정 변경·늦은 응답을 검증해야 한다.
- PR #67과는 독립 브랜치다. 추후 병합 시 App·FarmDiscovery·README의 양쪽 변경을 보존한다.

## F01 기존 공고 시간대 null 호환 보완 (2026-12-01)

기존 time_zone NULL 공고도 다른 공고와 함께 조회한다. 시간대를 임의로 채우지 않고 상세에는 시간대 확인 필요를 표시한다. null 시간대는 서버 모집 중 false 계약을 유지하고, 모집 여부·집계·중복 ID 관계 검증은 유지한다. 구현 수정 후 재검증은 아직 실행하지 않았다.

## 기존 공고의 검색 지역 보완

내 공고 응답의 각 공고는 저장된 `provinceCode`와 `districtCode`를 함께 반환합니다. 코드가 없는 기존 공고는 null이며 주소로 추측해 채우지 않습니다. 상세 화면은 districtCode가 누락된 공고에만 기존 검색 지역 확인·보완 경로를 표시합니다. 저장 성공 후 내 공고를 재조회해 코드가 확인되면 보완 경로를 숨깁니다. 구버전 응답에서 필드가 생략된 경우에도 보완 경로를 사용할 수 있습니다.
