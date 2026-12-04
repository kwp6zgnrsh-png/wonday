# 이력서 R-1~R-4 재검증

## 결론
R-1~R-4 모두 해결. 새 결함 없음, 관찰 2건.

## 실행과 결과
서버 (farm-api, Git Bash, JAVA_HOME·PATH는 하위 셸에서만 지정)
- `./gradlew --no-daemon --offline --console=plain compileTestJava` → 종료 0.
  compileJava·compileTestJava 실제 실행, processResources만 UP-TO-DATE.
- `./gradlew --no-daemon --offline --console=plain unitTest --rerun --tests <지정 두 클래스>` → 종료 0.
  unitTest 실제 실행. 컴파일 작업은 앞 명령에서 끝나 UP-TO-DATE.

| 클래스 | 전체 | 통과 | 실패 | 오류 | 생략 |
|---|---|---|---|---|---|
| ResumeApiTest | 25 | 25 | 0 | 0 | 0 |
| ResumeServiceTest | 21 | 21 | 0 | 0 | 0 |

결과 XML은 이 두 클래스뿐이다(`test-results-xml/`).

프런트 (user-web, 파일마다 `node --test tests/<파일>.test.mjs`)
환경 변수: `FARM_TEST_VITE_CACHE_DIR`=이 폴더의 `.vite-cache-tmp`(삭제함), `FARM_TEST_VITE_CONFIG_LOADER=runner`

| 파일 | 종료 | 전체 | 통과 | 실패 | skip | todo |
|---|---|---|---|---|---|---|
| farm-resume-api | 0 | 41 | 41 | 0 | 0 | 0 |
| farm-resume-hook | 0 | 44 | 44 | 0 | 0 | 0 |
| farm-resume-screen | 0 | 20 | 20 | 0 | 0 | 0 |
| farm-resume-app | 0 | 15 | 15 | 0 | 0 | 0 |

run-1·run-2 두 번 실행, 결과 동일. 합산하지 않는다.
정적 검사: 타입 검사 0, ESLint(이력서 소스 4개, no-cache) 0, 네 테스트 문법 검사 0.
로그는 줄 끝 공백만 지우고 종료 코드를 덧붙였다.

## 보호 요구사항
1. 403 → 비교 실패 → 비교 성공 → 새 동의 → 최신 버전 저장. 성공 전 추가 PUT 없음: 통과.
2. 이전 성공·최초 본문·초안·미확정 유지, 같은 버전 조회로 해제 안 됨: 통과.
3. 잘못된 자료형 400, 서비스 호출 없음. 빈 내용·차량 null·정상 버전 허용: 통과.
4. 포커스 대상 정확, 열 때 밖으로 옮겼다 풀면 예약 폐기, 세션 차단·복구 때 실행 안 됨: 통과.
5. 서버 이력서 열기·다시 열기 스크롤(열기 때 대상이 farm-screen), 맞춤 설정 스크롤 유지: 통과.
6. 계정·역할·로그아웃 때 숨김, 늦은 응답 무시, 같은 회원 복구 때 자동 PUT 없음: 통과.

지난 검증에서 실패하던 hook 2개·app 4개가 모두 통과한다. 검사 수는 hook 43→44, screen 17→20, app 15로 같고 api 41로 같다.
훅 R-1 두 개와 서버 R-2는 같은 확인을 유지하며, app R-1은 확인이 늘었다.

## 새 결함
없음.

## 관찰 (결함으로 세지 않음)
1. 입력창을 닫는 도중 밖으로 옮겼다 푸는 경우는 검사가 없다. 열기와 같은 코드를 쓴다(코드 확인).
2. 스크롤 검사는 가짜 scrollTo 호출을 본다. 실제 화면 위치는 브라우저에서 확인해야 한다.

## 변경 파일
검증자가 수정한 소스·테스트 없음. 이 폴더만 새로 만들었다.
git이 무시하는 farm-api/build·.gradle은 빌드로 갱신됐다.

## 상태 보존
`before/`·`after/` 비교, 결과 `after/summary.txt`, 공백 검사 `after/diff-check.txt`.

## 범위
실제 DB·MySQL·Flyway·서버·외부 API, 통합 테스트, 보안 필터, 실제 브라우저,
다른 테스트, V21, 최신 main 통합은 확인하지 않았다.
