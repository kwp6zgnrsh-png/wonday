# APP-04 실제 프런트 조회 연결

작성일: 2026-12-01
작업 폴더: C:\Users\HCB\Desktop\wonday
브랜치: codex/farm-history
기준 main: bf9156b (보험 안내 PR #63 병합)

## 범위

기존 근로자 홈·MY·내 근무의 화면 배치, 카드 스타일, 기간 선택을 유지하고 실제 APP-04 자료를 연결한다.
지원 취소·근무 취소·조건 재확인 쓰기는 후속 범위다. 조회만으로 동의나 취소가 완료되지 않는다.
모의 works와 실제 내역을 합치거나 실제 지원 자료를 브라우저 저장소에 저장하지 않는다.
보험 서버·운영 설정·마이그레이션·기존 데이터는 변경하지 않는다.

## 서버 계약 보완

GET /api/me/applications?status=ALL&limit=20
GET /api/me/applications?status=CONFIRMED&fromDate=2026-12-01&toDate=2026-12-31&limit=20
GET /api/me/applications/summary
GET /api/me/applications/{applicationId}
GET /api/me/applications/{applicationId}/history?limit=20

브라우저는 /api/farm 접두사를 사용하고 기존 프록시가 /api로 변환한다.

- 근로자 본인 FARMSESSION으로만 조회한다. GET에는 CSRF 헤더가 필요 없다.
- fromDate·toDate를 모두 생략하면 전체 기간이다.
- 날짜는 유효한 YYYY-MM-DD 두 값을 함께 받는다. 한쪽 누락·빈 값·역전·잘못된 날짜는 400 INVALID_REQUEST다.
- 기간 양 끝 날짜를 포함하며 카드의 근무일을 검색한다.
- 약정이 있으면 agreed_work_date, 없으면 최신 schedule.work_date를 사용한다.
- 약정 근무일이 null인 내역은 현재 모집일로 채우지 않고 전체 기간에서만 반환한다.
- 자정을 넘는 근무도 카드의 근무일 한 날짜로 검색한다. 취소일·완료 처리일로 검색하지 않는다.
- 상태·기간이 바뀌면 커서를 초기화한다. 기간은 서버 커서의 조회 범위에도 포함된다.
- 정렬은 기존 지원 시각 내림차순·동일 시각 지원 ID 내림차순이다.
- 전체 기간의 기존 조회와 기존 응답 필드를 유지한다. item.workDate는 최신 모집일이라는 기존 의미를 보존한다.
- items에 cardSummary를 추가한다. 현재 목록과 과거 회차 항목 모두 같은 요약 형식이다.

cardSummary:
- source: LATEST 또는 AGREED
- workDate, timeZone, workLocation
- cropCode/cropName, workTypeCode/workTypeName, workGroupId
- dailyWage, plannedStartAt, plannedEndAt
- availability, unavailableFields
- changeType, reasonCode, weatherReasonCode, effectiveAt

확정 근무가 있는 취소·조기 종료·완료 내역도 AGREED를 사용한다.
누락된 약정 값을 최신 공고 값으로 보완하지 않는다.
원래 목록의 workDate와 cardSummary.workDate가 다를 수 있으며 카드와 날짜 검색은 후자를 사용한다.

summary 응답:
{"totalCount": 9}

본인의 is_current=1 지원 행 전체를 센다. 상태·기간·페이지와 무관하며 확인 필요 상태도 포함한다.
동일 요청 재전송이나 상태 변경으로 건수를 늘리지 않고 과거 회차는 제외한다.
새로운 요청이나 상태 변경으로 목록과 건수 요청 사이 데이터가 달라질 수 있다. 서로 다른 GET 전체를 하나의 스냅샷으로 보장하지 않는다.

## 프런트 흐름

App.tsx → FarmApplicationHistory.tsx
→ useFarmApplicationHistory.ts → farmApplicationHistoryApi.ts
→ 기존 APP-04 API·서비스·저장소

- 홈 지원 현황과 MY 지원한 일자리 건수는 summary를 사용한다.
- 조회 중·실패에 0건을 만들어 표시하지 않고 숫자는 —로 표시하며 상태 안내를 제공한다.
- 건수 클릭 시 전체 기간·전체 상태·20건으로 초기화한다.
- 내 근무와 MY가 동일한 조회 컴포넌트를 사용한다.
- 전체 기간·1일·7일·30일·직접 설정과 지난 근무·예정 근무를 제공한다.
- 페이지 크기 기본 20건이며 1·20·50·100건을 선택할 수 있다. 크기 변경 시 첫 페이지부터 조회한다.
- 다음 페이지 요청 실패 시 이미 읽은 목록을 유지하고 재시도를 제공한다.
- INVALID_CURSOR이면 처음부터 다시 조회한다.
- 카드에 상태·회차·제목·근무일·시간·지역 요약·일급·작업 정보·조건 재확인 여부를 표시한다.
- 카드 클릭 시 지원 상세에서 지원 당시·최신 모집 조건을 비교하고 약정·완료일자·취소·조기 종료 기록을 표시한다.
- 최신 조건을 재확인해도 최초 지원 정보는 그대로 표시하며 조건 변경 사실과 재확인 완료를 구분한다.
- 과거 회차는 펼칠 때 별도로 조회한다. 최근 회차순과 별도 커서를 사용하며 과거 항목의 지원 ID로 상세를 연다.
- 원래 공고 보기는 서버 상세를 읽은 뒤 기존 공고 상세로 이동한다. 카드 자료로 공고 조건을 만들어내지 않는다.
- 요청 전후 본인 세션 확인, 본문까지 15초 제한, abort·늦은 응답 무효화를 적용한다.
- 계정 변경·403을 감지하면 이전 목록·상세를 숨기고 로그인 상태 확인을 제공한다.
- 지원 성공 후 집계를 무효화하고 홈·MY에 돌아오면 건수를 새로 읽는다. 지원 상세의 전송·미확정·재확인 흐름 중에는 집계를 조회하지 않아 해당 화면의 요청 키 보존을 방해하지 않는다. 목록에 다시 진입하면 서버에서 새로 읽는다.

## 원래 wonday에서 실행

1. 기존 MySQL을 실행하고 IntelliJ에서 원래 wonday를 연다.
2. FarmApiApplication을 farm-demo, --server.port=18081로 실행한다.
3. 기존 .env·암호화 키·농업 로그인 설정을 그대로 사용한다. 새 환경변수는 필요 없다.
4. 보험 안내도 함께 확인할 때는 기존 보험 서버와 전용 토큰 설정을 사용한다.
5. user-web PowerShell에서 실행한다.

~~~powershell
$env:FARM_API_TARGET = "http://127.0.0.1:18081"
$env:INSURANCE_API_TARGET = "http://127.0.0.1:8080"
npm.cmd run dev
~~~

## 실제 자료가 없을 때 시연 데이터 준비

새로운 INSERT나 준비 API 대신 기존 APP-04 시연 준비 기능을 재사용한다.
아래 버튼은 사용자가 누를 때만 실제 로컬 DB에 가상 자료를 저장한다. 이번 구현 중에는 실행하지 않았다.

1. 일반 브라우저에서 http://localhost:18081/demo/login을 연다.
2. 프런트에서 확인할 근로자와 같은 계정으로 로그인한다.
3. http://localhost:18081/demo/my-applications를 연다.
4. 위쪽 'APP-04 상태별 시연 데이터 준비'를 한 번 누른다.
5. 준비 완료 및 사례 표를 확인한다.
6. 같은 계정의 당일 자료는 재사용한다. 기존 지원을 초기화하지 않는다.
7. 기존 준비 기능은 현재 회차 9건과 과거 회차 1건을 만든다.
8. 같은 브라우저의 http://localhost:5173에서 농업 플랫폼에 들어가 동일 근로자로 로그인한다.
9. 홈 지원 현황을 누른다. MY의 지원한 일자리 영역에서 전체 기간·전체 상태를 확인한다.
10. 기존 자료가 있다면 전체 건수는 9보다 클 수 있다. 과거 회차 1건은 전체 건수에 추가되지 않는다.

## 버튼별 확인 순서

- 목록: 하단 '내 근무' 또는 홈·MY의 지원 건수를 누른다.
- 필터: '지원 중', '근무 확정', '미선정', '취소', '조기 종료', '완료'를 차례로 누른다.
- 기간: '전체 기간'을 확인한 뒤 '예정 근무'·'30일', '지난 근무'·'7일', '직접 설정'을 선택한다.
- 경계 날짜: 카드의 근무일을 직접 설정의 시작일·종료일 양쪽에 똑같이 넣어 그 날짜가 포함되는지 확인한다.
- 다음 페이지: '전체 기간'·'전체'·조회 개수 '1건'을 고르고 '다음 지원 내역 불러오기'를 누른다.
- 조건 비교: 준비 사례 표에서 조건 변경 대상의 지원 ID를 확인한 뒤 같은 카드 상세를 연다. 지원 당시·최신 모집 시간을 비교한다.
- 약정: 확정·취소·조기 종료·완료 카드를 열어 약정 조건과 기록을 확인한다. 표시 시각의 의미를 서로 구분한다.
- 과거 회차: 2회차 카드를 열고 '과거 지원 회차 보기'를 누른 뒤 1회차 카드를 누른다.
- 원래 공고: 상세의 '원래 공고 보기'를 누른다. 기존 공고 상세가 서버 조건으로 열린다.
- 조회 외 동작: 상세를 열어도 취소·조건 재확인 POST가 발생하지 않아야 한다.
- Network 필터는 applications로 두고 목록·summary·상세·history GET을 확인한다.

근무일 누락·UNKNOWN 상태의 기존 데이터는 전체 기간에서 확인한다.
이 사례를 만들기 위해 기존 약정이나 실제 기록을 수정하지 않는다. 기존 준비 기능이 모든 누락 사례를 만든다고 보장하지 않는다.

## 검증 범위

구현 에이전트는 테스트·서버 실행·실제 API 호출·DB 작업·커밋·푸시를 하지 않았다. 이후 별도 AI의 단위 검증 결과는 아래에 구분해 기록한다.
Java compileJava·compileTestJava와 프런트 build·변경 파일 lint로 정적 확인한다.
자동 단위 테스트, 실제 MySQL/JPA의 날짜·커서·집계·projection, Security 체인 및 실제 브라우저 확인은 별도 검증 대상이다.

정적 확인 완료:
- JDK 21 compileJava·compileTestJava --offline --no-daemon 통과. 테스트 태스크는 실행하지 않았다.
- user-web npm run build 통과. 기존 500 kB 초과 청크 경고가 있다.
- 변경 TS/TSX 7개 파일 ESLint 통과.
- 기존 테스트 소스의 컴파일 호환만 확인했으며 테스트 기대값의 회귀 통과를 주장하지 않는다.

## 별도 AI 단위 검증과 APP04-F01 수정

2026-12-01 별도 검증 AI가 기준 HEAD bf9156b 위의 미커밋 구현을 검증했다.
구현 에이전트의 컴파일·빌드·lint 결과, 아래 자동 테스트 결과, 사용자 수동 확인 여부를 구분한다.

- 최초 기록 실행: Java 지정 6개 클래스 247개 통과, Node 지정 8개 파일 190개 통과. 각각 종료 코드 0.
- 별도 knownDefectTest에서 약정 일급 null 언박싱 NPE(APP04-F01) 1개 실패를 확인했다. 이 실행은 위 집계에 포함하지 않는다.
- 카드 매퍼의 삼항식 양쪽을 Long으로 맞추고, 재현 테스트의 단언을 유지한 채 known-defect 태그를 제거해 일반 회귀 테스트로 전환했다.
- 수정 후 재검증: ApplicationConditionMapperTest 62개 실행·62개 통과·실패/제외 0·종료 코드 0. AgreedWageRegression 1개도 일반 unitTest에서 통과했다.
- 이번 62개는 기존 매퍼 61개와 새 일반 회귀 1개다. 이전 247개·190개와 합산하지 않는다.
- 현재 스키마의 agreed_daily_wage는 NOT NULL이다. 이 null 재현은 실제 DB 장애가 아니라 매퍼의 잠재 누락값 처리 문제다.
- 사용자 수동 시연은 이번에 생략했다.
- 실제 MySQL/JPA 검색·커서·집계·projection·Security 체인·브라우저 전체는 이번 자동 검증 범위가 아니다.
- 최초 보고서·FIX_REQUEST·수정 전 실패 로그는 보존했다. 미해결 여부는 아래 수정 후 재검증 결과와 함께 읽는다.

[최초 단위 검증 보고서](verification/2026-12-01-farm-app-history/VERIFICATION_REPORT.md)
[F01 수정 후 재검증](verification/2026-12-01-farm-app-history/f01-recheck/F01_RECHECK_REPORT.md)

PR 준비 시 확인한 origin/main도 bf9156b다. 기능 문서만 최신 결과로 갱신했으며 테스트를 재실행하거나 커밋·푸시하지 않았다.
