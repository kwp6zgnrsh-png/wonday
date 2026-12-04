# 선정 전 지원 취소 구현 단계 정적 확인

- 날짜: 2026-12-03 (Asia/Seoul)
- 폴더: C:\Users\HCB\.codex\worktrees\farm-application-withdrawal\wonday
- 브랜치: codex/farm-application-withdrawal
- 기준 HEAD: 1f7a1b1
- 이 문서는 단위 테스트 실행 보고서가 아니다. 테스트는 실행하지 않았다.

## 수행한 검사

1. 농업 API: gradlew.bat compileJava compileTestJava --offline -x test --no-daemon
   - compileJava, compileTestJava 성공.
   - 새 서비스/MVC 회귀 테스트 추가 뒤 compileTestJava 재확인 성공.
   - JUnit, 서버 기동, DB 접속, Flyway 실행 없음.
2. 프런트: tsc -p tsconfig.app.json --noEmit --incremental false
   - 전체 앱 타입 검사 성공.
3. 프런트 신규 API·훅·패널: eslint --no-cache
   - 오류·경고 없음.
4. 신규 API·훅·화면·App 테스트 및 수정한 기존 세 테스트/지원 파일: node --check
   - 구문 검사 성공. 파일을 실행하거나 테스트를 시작하지 않았다.
5. Git diff --check 및 추가 파일 공백 검사
   - 공백 오류 없음. 스테이징·커밋·푸시 없음.

## 구현과 보존 기준

- 근로자 본인 현재 회차 PENDING, 약정 없음, 서버 기준 시작 전만 취소.
- 취소를 기존 NOT_SELECTED + WORKER_WITHDRAWN 사유로 저장해 구버전 조회 계약 유지.
- 상태 변경과 최초 영수증 저장은 같은 트랜잭션. 재요청은 지원 번호별 최초 영수증 우선.
- 기존 APP-02 재지원은 새 요청 키/지원 ID/회차. 이전 취소 확인은 새 지원에 영향 없음.
- 전처리 실패로 선행 미확정 해제하지 않음. 성공 기록·동일 회원 복구 보존.
- 단순 포커스 이동 중 POST 유지, 실제 이탈·확인된 계정 변경에서 중단 및 정보 숨김.
- 원래 wonday·검색 worktree 및 다른 기존 worktree의 소스·테스트·기록은 수정하지 않음.
- 새 worktree의 node_modules만 기존 의존성 디렉터리를 가리키는 junction으로 준비했다.
  Vite·설치·테스트 실행은 없으며 공유 Vite 캐시를 사용하지 않았다.

## 미검증 사항

실제 Security/CSRF 체인, MySQL 동시성·롤백, 실제 브라우저의 키보드·bfcache 동작은 검증하지 않았다.
추가한 단위 테스트도 아직 실행 전이다. 다음 검증자는 기능 안내의 검증 범위를 참고한다.
