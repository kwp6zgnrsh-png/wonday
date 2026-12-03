# 작업군 수정 main 통합 재검증 (2026-12-03)

## 상태
- 브랜치 codex/farm-work-group-update
- HEAD 061e871d2857ddf9a5de0d716accd2e3632e184c
- MERGE_HEAD b4d12c2d4837ebf27ee389f620bcdc8be72f79ba
- 병합 커밋 대기 중. 충돌 항목 0, 충돌 표시 문자열 0.
- 시작 시 스테이징: 추가 94, 삭제 10, 수정 130, 이름 변경 192. 추적 파일의 미스테이징 변경 0. 미추적 목록은 status-before.txt.
- 스테이징 목록: staged-before.txt, staged-after.txt

## 결론
통과. 새 결함 없음. 모의 HTTP와 React/jsdom만 사용했다.

## 결과 (파일별, 합산하지 않음)
| 파일 | 통과 | 실패 | 취소 | 건너뜀 | 종료 |
|---|---|---|---|---|---|
| model | 60 | 0 | 0 | 0 | 0 |
| api | 183 | 0 | 0 | 0 | 0 |
| hook | 91 | 0 | 0 | 0 | 0 |
| screen | 83 | 0 | 0 | 0 | 0 |
| app | 54 | 0 | 0 | 0 | 0 |

작업 위치 user-web, 환경변수 FARM_TEST_VITE_CACHE_DIR=%TEMP%/farm-work-group-update-main-integration-vite
- 파일별: node --test --test-concurrency=1 --test-reporter=spec tests/farm-work-group-update-<model|api|hook|screen|app>.test.mjs
- 요청 명령(5개 함께): 종료 0, logs/requested-command.log

## 확인
- 이동한 소스 4개는 HEAD와 비교해 import 경로만 다르다. 테스트 5개도 모듈 경로만 다르고 기대값은 같다.
- App과 공고 상세는 MERGE_HEAD와 비교해 작업군 연결만 다르다. 작업군 CSS도 새 위치에 있다. user-web/src의 다른 파일과 farm-api는 MERGE_HEAD와 같다.
- P2: 일부 날짜 취소 응답 수용, 성공 표시, 부모 재조회, PUT 1회, 잘못된 응답 거절 통과.
- P3: 편집기 안 반영 확인 뒤 날짜별 상태·인원 갱신, 추가 PUT 없음, 성공 영수증 없음 통과.
- 보호 동작: CSRF, 전체 일정 버전, 409 비교·초안, 이전 성공·미확정, PUT 수명, 계정·역할 변경·로그아웃 숨김, 확인창 소유권, 오래된 준비 응답 차단 통과.

## 결함
없음.

## 관찰
- 이번 통합으로 새로 생긴 관찰은 없다. 이전 O-2~O-5는 그대로이며 이번 범위가 아니다.

## 보존
- 테스트를 추가하거나 수정하지 않았다. 새 기록 폴더 외에는 바꾸지 않았다.
- Git 조회는 GIT_OPTIONAL_LOCKS=0으로 실행했다. 소스·테스트·이전 기록 해시, 인덱스, HEAD·MERGE_HEAD의 전후 비교 결과는 preservation.txt에 있다.

## 미검증
- 실제 브라우저·서버·DB, 통합·E2E·전체 테스트, 빌드, 타입 검사
- main에서 들어온 다른 기능(지정한 5개 파일 밖)
