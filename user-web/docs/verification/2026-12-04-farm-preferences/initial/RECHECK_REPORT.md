# 맞춤 설정·맞춤 일자리 최초 검증 (2026-12-04)

- 폴더 `C:\Users\HCB\.codex\worktrees\farm-preferences\wonday`, 브랜치 `codex/farm-preferences`, HEAD `fa3156f0`, 스테이징 0
- 시작 시 미커밋: 수정 7개, 새 파일 10개 (before/status.txt)
- 판정: 서버 통과. 프런트 결함 3건, 문서 오류 1건. 운영 코드는 수정하지 않음.

## 결함
| 번호 | 등급 | 내용 | 위치 | 재현 |
|---|---|---|---|---|
| D-1 | P2 | 일자리 탭의 맞춤 일자리에 전체 공고 목록의 오류 안내와 '다음 공고·새로고침' 버튼이 함께 보임. 빈 설정에서도 누르면 조건 없는 전체 공고를 더 조회함 | App.tsx 1337, 1348 | farm-preferences-app [결함 D-1] 3개 |
| D-2 | P3 | MY에서 키보드로 맞춤 설정을 처음 열면 키보드 위치가 body로 빠짐. 로그인 확인 전에 열려 이동 예약이 지워짐 | FarmServerPreferences.tsx pendingFocus effect | farm-preferences-app [결함 D-2] 1개 |
| D-3 | P3 | 다른 화면에 갔다 돌아오면 세션을 확인하기 전에 이전 저장 조건을 한 번 그림. ready가 예전 확인 결과를 다시 씀. 실제 브라우저에서 눈에 보이는지는 미확인 | useFarmPreferences.ts ready | hook 1개, app 1개 [결함 D-3] |
| D-4 | 문서 | farm-preferences-api.md는 '커서'라고 쓰지만 실제 계약은 page/size·hasNext | farm-preferences-api.md 맞춤 목록 줄 | 화면 테스트가 page/size 확인, cursor 없음 확인 |

## 실행 결과 (파일별, 합산하지 않음)
Java (JAVA_HOME jdk-21.0.12.1, gradlew --no-daemon --offline)
- `compileJava compileTestJava --rerun-tasks` 종료 0, 두 작업 실제 실행
- `unitTest --rerun --tests ...` 종료 0, 테스트 실제 실행(컴파일은 UP-TO-DATE). 실패·오류·생략 0
  PreferenceApiTest 10, PreferenceServiceTest 19, JobPostingSearchPolicyTest 4, JobPostingSearchRulesTest 54, JobPostingSearchSizeTest 9, WorkerJobPostingSearchApiTest 20, WorkerJobPostingSearchServiceTest 9
- 최초 컴파일 1회는 검증자 테스트의 import 이름 충돌로 실패 (logs/compile-attempt1-verifier-import-error.log)

프런트 (`node --test tests/<파일>.test.mjs`, skip·todo 0)
| 파일 | 통과/전체 | 종료 |
|---|---|---|
| farm-preferences-api (2회 동일) | 66/66 | 0 |
| farm-preferences-hook (2회 동일) | 39/40 (D-3) | 1 |
| farm-preferences-screen (2회 동일) | 26/26 | 0 |
| farm-preferences-app (2회 동일) | 15/20 (D-1 3, D-2 1, D-3 1) | 1 |
| farm-job-list-app | 11/11 | 0 |
| farm-job-screens | 52/52 | 0 |
| farm-job-server-search-app | 39/39 | 0 |
| farm-salary-app | 12/12 | 0 |
| farm-favorites-app | 146/146 | 0 |
| farm-favorites-hook | 84/84 | 0 |
| farm-favorites-screen | 26/26 | 0 |
| farm-job-server-search-model | 16/16 | 0 |
| farm-job-server-search-hook | 96/96 | 0 |
| farm-job-server-search-screen | 131/131 | 0 |
| farm-job-query | 22/22 | 0 |
| farm-search | 19/19 | 0 |
| farm-login-app | 14/14 | 0 |
| farm-employer-app | 18/18 | 0 |
| auth-bottom-navigation | 1/1 | 0 |

tsc 0, ESLint(변경·신규 소스 6개) 0, node --check 9개 0, git diff --check·--cached --check 0.
logs/draft는 테스트 작성 중 중간 실행 기록이다. 결과로 세지 않는다.

## 기존 테스트 갱신
맞춤 일자리 버튼이 열리면서 예전 동작을 기대하던 5개가 실패했다(logs/existing-before-update). 새 계약으로 고쳤고 삭제·생략은 없다.
farm-job-list-app 1, farm-job-screens 2, farm-job-server-search-app 1, farm-salary-app 1.

## V22 정적 확인 (Flyway 실행 안 함)
- 현재 분기: V1~V19 + V22 = 파일 20개. 기대값 20 / 기존 V3에서 17과 일치.
- V20만 합치면 21/18, V20·V21을 합치면 22/19. 적용 버전 목록에도 20·21을 넣어야 한다.
- V22가 먼저 적용된 DB에 V20·V21이 나중에 오면 기본 Flyway 설정에서 검증 실패할 수 있다. 문서의 V18→V22 순서를 지켜야 한다.
- 테이블 열과 엔티티 열 이름이 일치한다.

## 한계
실제 DB 잠금·트랜잭션·CHECK, Flyway, 실제 Security/CSRF 필터, 서버, 외부 API, 실제 브라우저, 통합·Playwright·전체 테스트는 실행하지 않았다. 실제 SQL의 OR/AND 결과는 기존 검색 단위 테스트와 요청 값까지만 확인했다.

## 변경 파일
- 새 테스트: PreferenceApiTest.java, PreferenceServiceTest.java, farm-preferences-{api,hook,screen,app}.test.mjs, farm-preferences-support.mjs
- 수정 테스트: farm-job-list-app, farm-job-screens, farm-job-server-search-app, farm-salary-app
- 이 기록 폴더. git이 무시하는 farm-api/build·.gradle도 갱신됨.
- 실수: 명령 오타로 C:\Users\HCB\Desktop\wonday\.x 빈 파일이 잠시 생겼고 바로 지웠다. 다른 내용은 바꾸지 않았다. 또 이력서 worktree의 테스트 파일 줄 수를 한 번 읽었다(변경 없음).

## 지시 위반: 공유 캐시 변경
- farm-search.test.mjs는 공용 도우미를 쓰지 않고 Vite를 직접 열어 FARM_TEST_VITE_CACHE_DIR를 무시한다. 검증자가 이를 미리 확인하지 않고 실행했다.
- 10:18:52에 공유 폴더 C:\Users\HCB\Desktop\wonday\user-web\node_modules\.vite 안에 deps_temp_4419a70b 임시 폴더가 생겼고, .vite·.vite-temp의 수정 시각이 바뀌었다.
- 설치된 모듈과 소스는 바뀌지 않았다. 임시 폴더는 추가 변경을 피하려고 지우지 않았다(사용자 결정 대기).
- 다른 프런트 실행 파일은 모두 공용 도우미로 임시 캐시를 썼거나 Vite를 열지 않았다.
