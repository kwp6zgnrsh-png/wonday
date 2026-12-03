# 기존 공고 작업군 수정 프런트 연결 단위 테스트

- 날짜: 2026-12-03, 브랜치 codex/farm-work-group-update, HEAD d13327c + 미커밋 구현
- 결론: 핵심 저장 흐름은 통과. 결함 4건(D-1~D-4)이 있어 전체 통과는 아니다.
- 방법: 모의 HTTP, React/jsdom. 파일마다 따로 실행했다.
- 실제 브라우저, 서버, DB, 외부 API는 검증하지 않았다. 통합·E2E·전체 테스트도 실행하지 않았다.

## 파일별 결과

| 파일 | 통과 | 실패 | 취소 | 건너뜀 | 종료코드 |
|---|---|---|---|---|---|
| farm-work-group-update-model | 60 | 0 | 0 | 0 | 0 |
| farm-work-group-update-api | 171 | 0 | 0 | 0 | 0 |
| farm-work-group-update-hook | 89 | 1 | 0 | 0 | 1 |
| farm-work-group-update-screen | 62 | 6 | 0 | 0 | 1 |
| farm-work-group-update-app | 30 | 1 | 0 | 0 | 1 |
| farm-employer-app | 18 | 0 | 0 | 0 | 0 |
| farm-schedule-update-app | 26 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-app | 20 | 0 | 0 | 0 | 0 |
| farm-work-cancel-all-app | 26 | 0 | 0 | 0 | 0 |
| farm-work-group-only | 12 | 0 | 0 | 0 | 0 |
| farm-work-cancel-all-screen | 44 | 0 | 0 | 0 | 0 |

- 실패 8건: D-1 2건(screen·app), D-2 1건, D-3 1건, D-4 1건, O-1 관찰 3건.
- 실패는 skip이나 기대값 완화 없이 그대로 남겼다.

## 기존 테스트 실행 이유
- employer-app, schedule-update-app, recruitment-close-app, work-cancel-all-app: App과 공고 상세에 새 훅·공유 busy·세션 오류가 연결됨.
- work-cancel-all-screen: 공고 상세를 직접 그림.
- work-group-only: 작업군 이름 표시를 공유함.
- 기존 테스트와 mock은 수정하지 않았다.

## 미검증
- 실제 브라우저의 포커스·inert·select 조작, 뒤로가기 복원, 스크린리더
- 실제 서버 응답과 CSRF·세션, DB 동시성
- 다른 사람이 동시에 수정하는 실제 경쟁 상황
- 이번 범위 밖의 App 테스트(근로자·보험 등)
