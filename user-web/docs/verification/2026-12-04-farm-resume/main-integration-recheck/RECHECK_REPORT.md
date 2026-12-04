# 이력서 main 통합 재검증 (2026-12-04)

판정: **결함 1건(M-1). 나머지는 통과.** 소스와 기존 테스트는 수정하지 않았다.

## 시작 상태
- 폴더 `C:\Users\HCB\.codex\worktrees\farm-resume\wonday`, 브랜치 `codex/farm-resume`
- HEAD d7f600be, MERGE_HEAD fa3156f0, 미해결 충돌 0, 스테이징 313개
- 미스테이징 수정 1개(farm-favorites-app.test.mjs), 추적되지 않는 소스·문서·테스트 17개와 검증 기록. 자세한 목록은 before/merge-state.txt

## M-1 (P2): 저장 뒤 입력창이 접히지 않음, 기존 테스트 1개 실패
- main 커밋 356f2421은 이력서를 저장하면 입력창을 접는다(setFarmProfilePage("지원한 일자리")). 통합본 App에는 이 처리가 없고 FarmServerResume도 저장 성공 때 onClose를 부르지 않는다.
- 실패 테스트: farm-salary-app "이력서 저장 후 폼이 접히고 다시 수정하면 저장한 내용 유지". 이 테스트는 브라우저 저장을 전제로 하며 이력서 GET·PUT 모의 응답이 없어 입력칸을 찾기 전에 멈춘다.
- 모의 응답만 더하면 통과하는지도 확인했다: repro/m1.test.mjs에서 서버 저장은 성공하지만 입력창은 열려 있다(1 통과, 1 실패).
- 재현 조건: MY → 이력서 수정 → 내용 입력 → 확인 체크 → 저장 성공. 기대: 접힘. 실제: 열린 채.
- 결정 필요: main의 접힘을 살릴지, 서버 이력서에서는 열어 두는 것을 새 동작으로 정할지. 기대값은 바꾸지 않았다.

## 실행 결과 (run-1과 run-2가 같음, 합산 안 함)
JAVA_HOME=jdk-21.0.12.1+1, farm-api에서 `gradlew --no-daemon --offline --console=plain ...`
| 명령 | 종료 | 비고 |
|---|---|---|
| compileJava compileTestJava | 0 | UP-TO-DATE |
| compileJava compileTestJava --rerun-tasks | 0 | 둘 다 실제 실행 |
| unitTest --rerun --tests 두 클래스 | 0 | 테스트 실제 실행. ResumeApiTest 25/25, ResumeServiceTest 21/21, 실패·오류·생략 0 |

프런트 `node --test tests/<파일>.test.mjs`
| 파일 | 통과/전체 | 종료 |
|---|---|---|
| farm-resume-api | 41/41 | 0 |
| farm-resume-hook | 44/44 | 0 |
| farm-resume-screen | 20/20 | 0 |
| farm-resume-app | 15/15 | 0 |
| farm-login-app | 14/14 | 0 |
| farm-condition-confirmation-app | 11/11 | 0 |
| farm-salary-app | 11/12 | 1 (M-1) |
| insurance-auth-app | 24/24 | 0 |
| farm-favorites-app | 146/146 | 0 |

skip·todo 0. tsc 0, ESLint(이력서 소스 4개와 App.tsx) 0, node --check 9개 0.

## 소스 대조
- 인증: 찜 3개 규칙과 이력서 GET·PUT 규칙이 함께 있다.
- 찜 App 테스트는 main과 비교해 이력서 모의 응답 2줄(주석 포함)만 늘었다. 검사 삭제·변경 없음.
- 로그인 테스트는 역할별 이력서 조회 검사 2개가 늘고 인증 횟수에 찜·이력서가 함께 들어갔다.
- 관찰 O-1: farm-salary-app과 farm-login-app 일부는 모의하지 않은 요청을 실패로 잡는 검사가 없다. 이 중 farm-salary-app에는 찜 모의가 없다. 나머지 이력서·찜·조건·보험 파일은 해당 검사 또는 명시적 모의가 있다.

## V21 (소스만 확인, 실행 안 함)
파일 V1~V19 + V21 = 20개, V3 이후 17개. 기대값 20/17, 목록에 19와 21이 있고 20은 없음. V18 지역, V19 찜, V21 컬럼·빈 테이블 검사가 두 경로(빈 DB, V3) 모두에 있음. V20·V22 파일 없음.

## 한계
실제 DB·MySQL·Flyway·서버·보안 필터·브라우저·외부 API·통합·전체 테스트는 실행하지 않았다.

## 변경 파일
이 기록 폴더뿐(재현 테스트 포함). git이 무시하는 farm-api/build·.gradle 갱신. 공유 캐시 변경 없음.
