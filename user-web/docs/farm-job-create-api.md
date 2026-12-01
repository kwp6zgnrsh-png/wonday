# 실제 공고 등록 연결과 작업장 위치 선택

작성일: 2026-12-01
작업 폴더: C:\Users\HCB\.codex\worktrees\farm-job-create\wonday
브랜치: codex/farm-job-create
현재 기준 main: c77124f (고용주 조회 PR #73 병합 포함)

## 브랜치 관계와 범위

고용주 조회 변경을 복사해 시작했으나, 현재는 최신 main c77124f로 브랜치를 fast-forward한 뒤 등록 고유 변경을 다시 적용했다. 이미 main에 병합된 고용주 코드·테스트·급여 계좌와 팀원 화면은 main 버전을 유지한다. 새로운 병합 커밋이나 기능 커밋은 만들지 않았다.

- 고용주 세션의 POST /api/farm/job-postings → 기존 프록시 → POST /api/job-postings를 사용한다.
- 서버 등록 선택지는 신규 GET /api/job-postings/options에서 읽는다. 최신 회원 역할을 확인하며 고용주만 허용하고 Cache-Control: no-store를 반환한다.
- 서버 원본 품목·작업 코드에서 이름과 실제 코드를 선택한다. 이름에서 코드를 추정하지 않는다. 품목 검색은 이 등록 선택지 안에서만 동작한다.
- 작업군은 기존 6개 허용값 중에서 직접 선택한다. 품목이나 작업형태로 자동 추론하지 않는다.
- 필요 경력과 복리후생·교통 안내는 각각 [필요 경력], [복리후생·교통 안내] 항목을 붙여 description에 함께 저장한다. 별도 DB 필드는 추가하지 않는다.
- 선택한 근무일마다 기존 폼의 같은 날 근무시간을 적용한다. 시작은 종료보다 앞서야 한다. 휴게는 두 칸을 모두 채우거나 모두 비운다. 등록 UI에서 야간·여러 날의 개별 시간 편집을 새로 제공하지는 않는다.
- 시간대는 기존 서버 계약 GMT+9를 사용한다. 좌표·일급·정원은 JSON 숫자로 전송한다. 소유자 ID와 모집 상태는 요청 본문에서 지정하지 않는다.
- 기존 화면의 제목·추가 안내·지역·달력·시간·버튼 배치를 사용한다. 품목은 서버 코드 선택으로 연결하기 위해 검색·선택 입력으로 바꿨고 작업군·지도 확정을 추가했다.
- 브라우저 localStorage에 공고를 저장하거나 모의 ID를 만들어 등록 완료로 표시하지 않는다. 보험 기능은 변경하지 않았다.

## 처리 파일

App.tsx → FarmJobCreate.tsx → farmJobCreateModel.ts → useFarmJobCreation.ts → farmJobCreateApi.ts → 기존 JobPostingApi·JobPostingService·DB.

선택지: FarmJobCreate → GET options → JobPostingOptionsApi → AgriculturalCodeCatalog. 보안 설정은 options를 공개 공고 상세의 WORKER 규칙보다 먼저 EMPLOYER로 허용한다.
위치: FarmWorkplacePicker.tsx → farmKakaoMap.ts → 카카오 지도 JavaScript SDK의 services.Geocoder 및 지도/마커 이벤트.
등록 후 내 공고는 앞선 고용주 조회 연결의 GET mine으로 다시 읽는다.

## 위치 선택 계약

1. 작업지 시·군과 상세 주소를 입력한다.
2. 작업지 주소 검색을 누르면 해당 주소만 카카오로 전송한다. 서버 세션 쿠키나 토큰을 지도 요청에 전달하지 않는다.
3. 검색 결과 주소를 직접 선택한다. 검색 결과는 최대 30개이며 없으면 번지까지 자세히 입력하도록 안내한다.
4. 지도를 클릭하거나 핀을 끌어 실제 작업장으로 조정한다.
5. 이 위치로 확정을 눌러 선택한 좌표를 확정한다.
6. 그 좌표를 공고의 latitude·longitude로 자동 전송한다.

주소를 변경하면 이전 주소의 좌표를 제출할 수 없다. 핀을 이동하면 다시 확정해야 한다. 휴대폰의 현재 위치나 시·군 중심 좌표를 실제 작업장 좌표로 대신 저장하지 않는다. 지도 확정은 사용자의 위치 확인이며 주소·핀의 행정구역 일치를 별도로 인증하는 기능은 아니다.
지도 키 미설정·SDK 오류·검색 실패·0건이면 사유를 표시하고 등록을 허용하지 않는다. 지도 설정이 없어도 서버의 기존 공고 조회 기능은 사용할 수 있다.

## 세션·CSRF·중복 제출·불명확한 결과

- 등록 전 /me → 새 CSRF → 마지막 /me를 확인하고 POST한다. CSRF 헤더는 X-CSRF-TOKEN 또는 X-XSRF-TOKEN만 허용한다.
- 등록 성공은 정확한 201 응답의 소유자·공고 번호·정원·날짜·일정 번호·OPEN 상태와 같은 고용주 세션을 확인한 뒤 표시한다.
- 요청 중 중복 제출을 막는다. 이 등록 API에는 요청 식별 키 보장이 없으므로 POST 자동 재전송을 하지 않는다.
- 전처리 실패는 입력을 유지한다. 400·401·403·404·409·415·422는 거절 응답으로 구분한다.
- POST 통신 오류·5xx·잘못된 성공 응답·성공 이후 세션 확인 실패는 결과 확인이 필요하다. 내 공고를 먼저 확인하도록 하고 새 제출을 막는다.
- 탭·앱 이동, 회원 변경, pagehide와 언마운트는 전처리를 중단한다. 이미 서버로 전송된 요청까지 취소됐다고 주장하지 않는다.
- 같은 회원으로 화면을 다시 열어도 미확정 작업은 재전송하지 않는다. bfcache 복원에서 이전 성공 자료를 바로 노출하지 않고 로그인 재확인을 요구한다. 이미 전송한 요청은 내 공고에서 확인한다.
- 실제 계정 변경을 확인하면 이전 결과 대신 로그인 확인을 표시한다. 입력·응답을 브라우저 저장소나 로그에 저장하지 않는다.

## 카카오 지도 설정

서버 담당자나 카카오 앱 관리자에게 다음을 준비해 달라고 요청한다.

- 브라우저용 JavaScript 키. REST API 키나 Admin 키를 사용하지 않는다.
- 로컬 확인 주소 http://localhost:5175 및 운영 주소 https://wonday.kwp6zgnrsh.com의 JavaScript SDK 도메인 등록.
- 해당 앱의 지도 사용 설정 확인.

키 자체는 채팅·저장소에 넣지 않는다. JavaScript 키는 브라우저에서 사용하는 공개 키이므로 도메인 제한을 적용한다.

로컬 프런트의 user-web/.env.local에 다음 변수만 설정한다. user-web/.env.example을 참고한다.

~~~text
VITE_KAKAO_MAP_JAVASCRIPT_KEY=발급받은_JavaScript_키
~~~

Vite는 시작/빌드 시 값을 읽으므로 설정 후 다시 실행한다. 원래 wonday의 서버용 .env를 이 파일로 복사하지 않는다.
운영 배포는 GitHub 저장소 Actions 변수 VITE_KAKAO_MAP_JAVASCRIPT_KEY를 설정하고 이 브랜치가 병합된 프런트를 다시 빌드·배포해야 한다. CI 프런트 빌드 단계에 해당 공개 변수 전달을 추가했다. 이번 작업에서 실제 변수·서버 설정·배포를 변경하지 않았다.

공식 근거:
- [키 발급·SDK 도메인 등록](https://apis.map.kakao.com/web/guide/)
- [주소를 좌표로 검색](https://apis.map.kakao.com/web/sample/addr2coord/)
- [지도 클릭으로 핀 선택](https://apis.map.kakao.com/web/sample/addMapClickEventWithMarker/)

## 별도 공간 실행과 버튼별 확인

이 문서의 실행과 저장은 사용자가 직접 수행하는 절차다. 구현 과정에서 서버·DB·시연 자료를 실행하거나 생성하지 않았다. 공고 등록 자체로 시연 자료를 만들 수 있으므로 새 SQL·준비 API는 필요하지 않다.

1. IntelliJ 새 창에서 위 작업 폴더를 연다. 기존 wonday와 고용주 테스트 창은 그대로 둔다.
2. 이 공간의 FarmApiApplication을 farm-demo 프로필로 설정한다. Program arguments는 다음을 사용한다.

~~~text
--server.port=18083
--spring.config.import=optional:file:C:/Users/HCB/Desktop/wonday/.env[.properties]
~~~

3. 기존 고용주 계정과 DB 설정을 사용한다. 실제 .env 내용은 복사·노출하지 않는다. 이번 기능 자체에는 DB 스키마 변경이 없다.
4. 새 PowerShell에서 프런트를 실행한다. 위 지도 키를 먼저 설정한다.

~~~powershell
cd C:\Users\HCB\.codex\worktrees\farm-job-create\wonday\user-web
$env:FARM_API_TARGET = "http://127.0.0.1:18083"
npm.cmd run dev -- --port 5175
~~~

5. http://localhost:5175 → 도농인력중개플랫폼 → 고용주 → 로그인.
6. 하단 공고 등록을 누른다. 서버 품목·작업형태 조회가 끝날 때까지 기다린다.
7. 제목에 [공고 등록 확인] 사과 수확을 입력한다. 품목 검색에 사과를 입력하고 품목 목록에서 실제 항목을 고른다. 작업형태와 작업군(예: 노지 수확)을 별도로 고른다.
8. 작업 내용·필요 경력·복리후생·교통 안내를 입력한다.
9. 시·군을 고르고 실제로 검색 가능한 작업지 도로명·지번을 상세 작업지에 입력한다.
10. 작업지 주소 검색 → 검색된 주소 버튼 → 지도에서 핀 확인·조정 → 이 위치로 확정 순서로 누른다. 작업장 위치 확정됨과 좌표를 확인한다.
11. 일급·정원을 입력하고 달력에서 미래 날짜 두 개를 누른다. 근무시간과 휴게시간을 확인한다.
12. 개발자 도구 Network에서 job-postings를 검색하고 공고 등록하기를 한 번 누른다.
13. POST /api/farm/job-postings의 201과 등록 결과의 공고 번호·근무일 수를 확인한다.
14. 내 공고 확인을 눌러 방금 만든 공고를 연다. 작업 내용에 경력·교통 안내가 포함되고 날짜·좌표·작업군이 저장됐는지 확인한다.
15. 다른 공고 등록을 눌러 새 양식을 연다. 주소를 수정하면 지도 위치를 다시 확정해야 하는지 확인한다.
16. 위치를 선택하고 핀을 이동한 뒤 확정하지 않으면 등록이 거절되는지 확인한다.
17. 요청 전 CSRF 실패에서는 입력이 유지되고, POST 결과 미확정에서는 다시 등록 버튼이 잠기며 내 공고 확인 안내가 나오는지 확인한다. 실제 저장을 반복해 통신 오류를 만들기보다 후속 모의 단위 테스트로 이 경계를 검증한다.

## 검증 기록

테스트·실제 지도·실제 HTTP·DB·브라우저·CI·배포는 실행하지 않았다.

- npm ci --offline --no-audit --no-fund: 고정 의존성 197개 준비, package.json·package-lock.json 변경 없음.
- farm-api의 compileJava --offline --no-daemon --console=plain: BUILD SUCCESSFUL, compileJava 1개 작업만 실행.
- user-web의 tsc -p tsconfig.app.json --noEmit: 통과.
- 등록 관련 TS/TSX 7개 파일의 ESLint: 통과.
- 추적 변경 git diff --check와 신규 파일 공백·충돌 표시 검사: 통과.
- 테스트 파일은 추가·수정·실행하지 않았다. 커밋·푸시·스테이징하지 않았다.

## 최신 main 반영 (2026-12-01)

- HEAD 및 origin/main: c77124f. 새 커밋 생성 없이 fast-forward했다. 병합 커밋 대기 상태가 아니다.
- 미커밋 변경 27개는 임시 폴더 wonday-create-main-B7iyHK와 보관본 49df6f6d59f3f7a54610f37237c1460baecd0cab에 보존했다. 실제 키·.env.local 같은 무시 파일은 읽거나 옮기지 않았다.
- README·App·Farm.css 충돌을 해결해 새 등록·지도 선택과 main의 실제 급여 계좌·고용주 조회를 함께 보존했다.
- 기존 고용주 신규 파일 5개는 main에 이미 들어 있어 main 버전을 유지했다. 등록 전용 신규 파일 9개는 보관본과 줄바꿈 정규화 후 내용이 일치한다.
- 변경은 미커밋·미스테이징 상태로 두었다. 테스트·DB·서버·커밋·푸시는 실행하지 않았다.
- 통합 후 타입 검사와 등록 관련 TS/TSX 7개 ESLint, git diff --check 통과. 기존 테스트 기록을 이번 통합 후 결과로 표현하지 않는다.

## F01·F02 보완 (2026-12-01)

성공 후 세션 확인 실패의 결과 미확정을 회원 ID별 메모리에 보존해 동일 회원의 로그인 재확인으로 재등록이 열리지 않게 했다. 다른 회원에게 이전 결과를 표시하지 않는다. 주소 변경 시 진행 상태를 해당 주소와 분리하고 검색 취소·이탈·언마운트에서 주소 검색 타이머와 대기 작업을 정리했다. 기존 Java 보안 선언 단위 테스트 두 곳은 줄바꿈 정규화로 Windows CRLF와 LF를 동일하게 검사한다. 재현 todo 3개를 일반 회귀 테스트로 바꾸고 5개를 추가했으며 실행은 하지 않았다. 상세 기록은 verification/2026-12-01-farm-job-create/F01_F02_FIX.md를 참고한다.
