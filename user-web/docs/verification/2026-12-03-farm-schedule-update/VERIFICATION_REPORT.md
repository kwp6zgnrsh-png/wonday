# JOB-06 일정 수정 단위 검증 (2026-12-03)

모의 HTTP·jsdom·mock 저장소 결과다. 실제 서버·DB·브라우저 검증이 아니다.

## 대상

- 폴더 `C:\Users\HCB\Desktop\wonday`, 브랜치 `codex/farm-schedule-update`, HEAD `525d647` + 미커밋 구현.
- 처음 지정된 `farm-change-reason\wonday`는 HEAD가 분리된 상태이고 구현이 없었다(커밋·상태 조회만 함). 사용자가 `Desktop\wonday`에서 검증하도록 선택했다.

## 결과 (파일별 실행. 서로 다른 실행의 수는 합치지 않음)

서버 `unitTest`(지정 클래스 4개):

| 실행 | 전체 | 통과 | 실패 |
| --- | --- | --- | --- |
| 첫 실행(받은 상태, server/first-run) | 161 | 160 | 1 |
| 최종(테스트 보강 뒤, server) | 178 | 178 | 0 |

프런트:

| 파일 | 전체 | 통과 | 실패 |
| --- | --- | --- | --- |
| farm-schedule-update-model (신규) | 104 | 104 | 0 |
| farm-schedule-update-api (신규) | 138 | 135 | 3 (D-2) |
| farm-schedule-update-hook (신규) | 73 | 73 | 0 |
| farm-schedule-update-screen (신규) | 45 | 43 | 2 (D-1) |
| farm-schedule-update-app (신규) | 26 | 26 | 0 |
| farm-employer-app | 18 | 18 | 0 |
| farm-recruitment-close-app | 20 | 20 | 0 |
| farm-work-cancel-all-app | 26 | 26 | 0 |
| farm-cancel-all-pr91-recheck | 10 | 10 | 0 |
| farm-login-app | 14 | 14 | 0 |
| farm-applicants-app | 6 | 6 | 0 |

모든 파일에서 skipped·todo·cancelled 0. TypeScript(app·node), ESLint, Java 운영·테스트 소스 컴파일은 모두 exit 0(static/).

## 기존 파일을 고른 이유

- farm-employer-app: 바뀐 공고 상세와 App 연결을 직접 그린다.
- farm-recruitment-close-app, farm-work-cancel-all-app, farm-cancel-all-pr91-recheck: 같은 카드, 공통 busy, 모달 소유권, 세션 오류 우선순위를 함께 쓴다.
- farm-login-app: App의 세션 복구 effect가 추가됐다.
- farm-applicants-app: 새 세션 오류가 지원자 조회 경로를 지우지 않는지 본다.

## 테스트 변경과 유지한 목적

- `supportedYearRangeIs1000Through9999`(기존): 첫 실행의 실패 1건이다. 1000년 시작이 새 정책에서 과거가 되어 실패했다. 서버 시각만 0999-01-01로 고정했고, 허용 연도 1000~9999 기대값은 그대로다.
- `recordedTimeFollowsTheClock`(Codex가 변경): 기본 시각과 다른 시각을 쓰고 그 시각이 두 이력에 기록되는지 확인한다. 원래 목적이 유지된다.
- `ServerStartPolicyBoundaries`(추가, 17개): 1나노초 앞뒤, 나노초 비교, DST 부재 시각, 휴게만 변경, 상태 3종, 작업지 시간대, JVM 기본 시간대, 잠금 뒤 시계 1회 읽기, 기존 검증 우선순위, 날짜 중복.
- 프런트 신규 테스트 5개와 `farm-schedule-update-support.mjs` 추가. 기존 프런트 테스트는 바꾸지 않았다.

## 미검증

- 실제 서버·DB·잠금·트랜잭션·Security, 실제 브라우저(입력칸·포커스·bfcache), HTTP 통합·E2E, 전체 npm test, 지정하지 않은 서버 테스트.
- 운영 코드를 바꿔 테스트가 실패하는지 보는 확인은 하지 않았다(운영 코드 수정 금지).

결함은 DEFECTS.md, 관찰은 OBSERVATIONS.md에 있다.
