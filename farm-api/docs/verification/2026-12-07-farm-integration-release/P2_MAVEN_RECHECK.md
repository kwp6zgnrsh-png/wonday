# 리뷰 P2 두 건·Maven 429 보완 재검증 요약

2026-12-07 KST. 원래 `C:\Users\HCB\Desktop\wonday`, `codex/farm-integration-isolation`.
검증 HEAD는 `39121b25aed41902d888c5a1eec5e1373dd44c78`이며 미커밋 보완을 포함한다.
원본 보고서의 소스 해시 목록 22개와 현재 파일 일치를 확인한 뒤 이 요약과 CI README 상태만 갱신했다.
이번 문서 정리에서는 테스트·Gradle·DB·커밋·푸시를 실행하지 않았다.

## 확인 결과

- Java·테스트·CI 보조 코드 컴파일 통과.
- Python 감사 20건 + Maven 재시도 대역 10건 = 30건 통과.
- 여러 줄 로그인 ID 충돌 마스킹 5건 및 가입·급여 계좌 클래스 70건 통과. 실제 격리 MySQL UNIQUE 충돌에서 콘솔·임시 파일 appender의 로그인 값 제거와 SQL 코드·제약 이름 보존을 단언했다.
- 단위 4,268건, 통합 shard 1 309건·shard 2 412건 = 통합 721건 통과.
- 발견 정적 ID·실행 ID·XML 다중집합·템플릿 및 동적 호출 완료 감사 통과. 단위/통합 및 두 shard 간 중복 없음.
- LINE: 단위 3,777/3,942 = 95.81%, 통합 3,338/4,112 = 81.18%, 합산 3,971/4,112 = 96.57%.
- BRANCH: 단위 94.88%, 통합 61.38%, 합산 94.81%. LINE 지표와 구분한다.
- 단위 LINE 90%·두 통합 exec 합집합 LINE 80% 게이트 통과. 집계 단계에서 테스트·컴파일 재실행 없음.
- 의존성 준비는 1회 성공했고 HTTP 429는 발생하지 않았다. 이후 실제 컴파일·테스트·집계는 오프라인으로 통과했다.
- 429 대기·재시도, 일반 실패·취소 즉시 중단은 대역 10건으로 확인했다.

## 한계와 남은 확인

- actionlint exit 1: 기존 HEAD에도 있는 deploy 스크립트 SC2054 경고 1건. 이번 farm 변경으로 생긴 워크플로 문법·표현식·needs 오류는 보고되지 않았다.
- 실제 HTTP 429·GitHub 캐시 전달·러너 병렬 시간·artifact 전달·배포는 미확인. 실패 시 배포 차단 연결은 정적으로 확인했다.
- 변조 25종 중 24종은 거절했다. 동적 호출을 trace·등록 수·testCount·XML·해시에서 모두 일관되게 위조 삭제하면 탐지하지 못한다. 일반적인 결과 누락과 구분되는 무서명 증빙의 한계다.
- 마스킹은 Duplicate entry부터 마지막 for key까지 탐욕적으로 가리므로 같은 이벤트의 중간 예외 문맥도 가릴 수 있다. 모든 SQL 로그 익명화를 보장하지 않는다.
- 이전 VALIDATION_SUMMARY.json과 README의 수치는 보완 이전 기준선이다. 이번 결과와 분모가 달라 단순 증가율로 해석하지 않는다.

## 상세 증빙

상세 로그·HTML·XML·번들은 작성자 로컬의 다음 위치에 보존한다.
`farm-api/docs/verification/2026-12-07-farm-ci-review-recheck/run-1/PR_REVIEW_RECHECK_REPORT.md`
같은 폴더의 `coverage/`, `python/`, `selective/`, `analysis/`, `failpaths/`, `static/`를 대조했다.
이 요약은 대용량 원본 증빙을 저장소에 첨부했다는 의미가 아니다.