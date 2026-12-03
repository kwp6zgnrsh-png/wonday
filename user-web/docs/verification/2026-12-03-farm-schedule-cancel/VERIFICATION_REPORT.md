# 날짜별 모집 취소 프런트 연결 단위 테스트 (2026-12-03)

- 브랜치 codex/farm-schedule-cancel, HEAD c9edb333db0d336284c943ee6f8f0c7e93198d04 + 미커밋 구현, 스테이징 0
- 결론: 취소 요청, 복구, 정보 보호는 통과. 화면 안내 결함 2건(D-1, D-2, 낮음).
- 모의 HTTP와 React/jsdom만 사용했다. 실제 브라우저·서버·DB·통합·E2E·전체 테스트는 검증하지 않았다.

## 결과 (파일별, 합산하지 않음)
| 파일 | 통과 | 실패 | 취소 | 건너뜀 | 종료 |
|---|---|---|---|---|---|
| farm-schedule-cancellation-model | 26 | 0 | 0 | 0 | 0 |
| farm-schedule-cancellation-api | 186 | 0 | 0 | 0 | 0 |
| farm-schedule-cancellation-hook | 79 | 0 | 0 | 0 | 0 |
| farm-schedule-cancellation-screen | 64 | 3 | 0 | 0 | 1 |
| farm-schedule-cancellation-app | 41 | 0 | 0 | 0 | 0 |
| farm-employer-app | 18 | 0 | 0 | 0 | 0 |
| farm-schedule-update-app | 26 | 0 | 0 | 0 | 0 |
| farm-work-group-update-app | 54 | 0 | 0 | 0 | 0 |
| farm-recruitment-close-app | 20 | 0 | 0 | 0 | 0 |
| farm-work-cancel-all-app | 26 | 0 | 0 | 0 | 0 |
| farm-work-cancel-all-screen | 44 | 0 | 0 | 0 | 0 |

작업 위치 user-web, 환경변수 FARM_TEST_VITE_CACHE_DIR=%TEMP%/farm-schedule-cancel-unit-vite
명령: node --test --test-concurrency=1 --test-reporter=spec tests/<파일>.test.mjs

## 항목별
- API·모델: 통과. 요청 순서, 본문, CSRF, 응답 검증, 거절 상태 보존, 시간대 판정.
- 훅·복구: 통과. 회원·공고·날짜 분리, 최초 본문 유지, 이전 성공 보존, 자동 POST 없음.
- 화면·App: 버튼 위치, 확인창, 포커스, 재조회, 소유권, 요청 수명 통과. 안내 문구 D-1·D-2 실패.
- 정보 보호: 통과. 계정·역할 변경, 로그아웃, 늦은 응답, 저장소·로그.

## 작성·보완
- 기존 API 테스트는 그대로 두고 끝에 검사를 추가했다. 받은 원본은 as-received/에 있다.
- 신규: model, hook, screen, app 테스트와 support 픽스처.

## 추가로 실행한 기존 테스트와 이유
- App과 공고 상세에 새 훅, 공유 busy, 세션 오류, 패널이 들어가서 고용주·일정 수정·작업군 수정·모집 마감·작업 전체 취소 App을 실행했다.
- 작업 전체 취소 화면 테스트는 공고 상세를 직접 그려서 실행했다.
- 이 파일들은 수정하지 않았다.

## 미검증
- 실제 브라우저의 포커스·탭 이벤트 순서, 실제 서버·DB 동시성
- 근로자·보험 등 범위 밖 App 테스트, 빌드, 타입 검사
