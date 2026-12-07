# 지원 후 보험 배너 최종 검증 요약

2026-12-07 KST. 작업 폴더는 `C:\Users\HCB\.codex\worktrees\farm-region-editor-focus\wonday`,
브랜치는 `codex/farm-application-insurance-banner`다.
검증 HEAD는 `6ed34b36`이며 미커밋 수정이 포함된다. 최종 결과 확인 시 추적 파일 diff가
검증자의 `before/working.diff`와 일치함을 확인한 뒤 기능 문서와 이 요약만 갱신했다.
결과 확인 과정에서는 테스트·DB·커밋·푸시를 실행하지 않았다.

## 변경과 회귀 확인

- 지원 접수 201 또는 동일 요청 결과 확인 200 이후에만 보험 상태를 조회한다.
- `NOT_INSURED`와 `LINK_REQUIRED`에서 보험 배너를 표시한다.
- `LINK_REQUIRED`는 미가입 확정으로 변환하지 않고, 배너 안에서 농업 계정 연결 확인을 안내한다.
- 가입자·조회 대기·조회 오류를 구분하고 보험 조회 실패 때문에 지원을 재전송하지 않는다.
- `guideNotice()`는 배너 밖 안내만 검사한다. 배너 안 안내 존재는 별도로 검증한다.
- 접수 결과 보존, 추가 POST 방지, 닫은 뒤 재표시·반복 조회 없음, 계정 변경·화면 이동·로그아웃 후 정보 숨김과 늦은 응답 무시를 확인했다.

## 실행 결과

별도 검증자의 최종 실행 시간: 2026-12-07 11:24:29~11:29:52 KST.

| 검사 | 결과 |
| --- | --- |
| 보험 상태 API·안내 훅·안내 App·내 지원 App 영향 4파일 | 101건 통과 |
| user-web 전체 테스트 | 6,510건 통과 |
| ESLint | 종료 코드 0, 오류·경고 없음 |
| TypeScript·Vite 빌드 | 종료 코드 0 |

테스트 실패·취소·건너뜀은 0건이다. 영향 101건은 전체 6,510건의 부분집합이다.
전체 테스트는 `npm test`, lint는 `npm run lint`, 빌드는 `npm run build`로 실행했다.
영향 파일은 `farm-insurance-status-api.test.mjs`, `farm-insurance-guide-hook.test.mjs`,
`farm-insurance-guide-app.test.mjs`, `farm-app-history-app.test.mjs`다.

## 한계와 관찰

- 실제 브라우저·농업/보험 서버·실제 DB·Java/HTTP 통합 검증은 실행하지 않았다.
- Vite의 500kB 초과 chunk 경고가 있다(메인 JS 1,708.95kB). 빌드는 성공했다.
- NOT_INSURED 배너 내부의 status 부재를 별도로 검사하는 단언은 선택적 보강 후보다.
  현재 훅의 빈 notice 단언 및 App의 배너 표시·배경 안내 검사는 통과했다.
- 기존 팀원 화면의 실제 시연 및 운영 배포 확인은 이 결과에 포함되지 않는다.

## 원본 증빙 보관

상세 보고서와 원본 로그는 작성자 로컬의 다음 위치에 보존한다.
이 최종 요약 커밋에 원본이 첨부됐다는 의미가 아니다.

- 같은 검증 디렉터리의 `guide-notice-recheck/GUIDE_NOTICE_RECHECK_REPORT.md`
- `guide-notice-recheck/logs/01-affected.log`, `02-npm-test.log`, `03-lint.log`, `04-build.log`
- `guide-notice-recheck/before/`, `after/`

초기 검증의 100/101 실패 기록은 별도 보존하며 최종 통과 결과와 혼동하지 않는다.
