# M-1 결정과 수정 확인 (2026-12-04)

- 사용자 결정: 이력서 저장에 성공하면 입력창이 접혀야 한다.
- 최초 검증 뒤 다른 작업자가 10:53에 FarmServerResume.tsx, farm-resume-app, farm-salary-app을 고치고 farm-resume-main-integration을 추가했다. 검증자가 고친 파일은 없다.
- 결과: M-1 해결. 로그는 logs/m1-fix-check.

| 파일 | 통과/전체 | 종료 |
|---|---|---|
| repro/m1 | 2/2 | 0 |
| farm-salary-app | 12/12 | 0 |
| farm-resume-app | 15/15 | 0 |
| farm-resume-screen | 20/20 | 0 |
| farm-resume-hook | 44/44 | 0 |
| farm-resume-main-integration | 로그 참조 | 로그 참조 |

tsc 0. ESLint 오류 0, 경고 1(FarmServerResume.tsx 12행 submission.current, 최초 검증 뒤 생김).
이 확인은 좁은 범위다. 나머지 파일과 서버 테스트는 다시 돌리지 않았다.
