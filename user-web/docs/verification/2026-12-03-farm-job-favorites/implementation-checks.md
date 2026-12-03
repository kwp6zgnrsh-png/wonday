# 찜 서버 연결 구현 단계 확인

- 날짜: 2026-12-03 (Asia/Seoul)
- 폴더: C:\Users\HCB\.codex\worktrees\farm-job-favorites\wonday
- 브랜치: codex/farm-job-favorites
- 시작 main: 1e9384a
- 단위 테스트 실행 보고서가 아니다. 작성한 테스트는 아직 실행하지 않았다.

## 수행한 정적 검사

- farm-api: compileJava, compileTestJava --offline -x test --no-daemon 성공.
- user-web: tsc -p tsconfig.app.json --noEmit --incremental false 성공.
- 신규 API·훅·context·버튼·안내·목록 6개 소스 ESLint --no-cache: 오류·경고 없음.
- 신규 프런트 테스트 4개 및 farm-login-support.mjs: node --check 성공.
- git diff --check 및 변경 파일 줄 끝 공백 확인.

JUnit·node --test·Vite 실행·서버 기동·DB 접속·Flyway 실행은 하지 않았다.
스테이징·커밋·푸시·기존 테스트 worktree의 코드 수정도 하지 않았다.
의존성 설치는 없고, 새 worktree의 node_modules junction으로 기존 설치를 읽었다.

## 구현

- 찜 등록/해제/목록/전체 건수/화면 ID별 상태 API.
- 근로자 본인 권한과 기존 CSRF, 조건 버전, UUID 요청 키·불변 영수증.
- 상태와 영수증 같은 트랜잭션, 실제 변경에만 버전·시각 갱신.
- 이전 요청 재확인은 이후 반대 작업을 실행하지 않음.
- 홈·목록·상세 기존 버튼 및 MY 독립 목록과 건수 연결.
- 모집 종료/일시중단/상태 미확인 구분, 브라우저 찜 자동 이관 없음.
- 선행 미확정·이전 성공 분리 보존, 전처리 실패·늦은 응답·회원/역할 변경 보호.
- 실제 이탈에서 중단, 단순 세션 확인은 다른 기능의 요청을 중단하지 않음.

## 마이그레이션 조정

동시 검색 작업의 V18과 겹치지 않도록 V19를 사용한다.
검색 V18을 먼저 병합하고 이 브랜치에 반영한 뒤 V18 → V19로 배포해야 한다.
현재 소스의 Flyway 검사 기대는 V1~V17 + V19 총 18개다.
V18 통합 뒤 실행 개수 19, V3 업그레이드 추가 개수 16과 버전 목록을 함께 갱신한다.
통합 테스트 소스는 갱신했지만 실제 DB에서 확인하지 않았다.

## 다음 검증 범위

FavoriteServiceTest, FavoriteApiTest, farm-favorites-api/hook/screen/app.test.mjs.
기존 농업 홈·상세·MY·인증 App 테스트의 새 찜 조회 모의 응답과 인증 요청 횟수도
실제 추가 조회 수에 맞게 보완할 필요가 있다. 보안 기대값을 약화하면 안 된다.
모의 HTTP·jsdom으로 확인하더라도 실제 Security·MySQL 경합·브라우저 동작 검증과 구분한다.
