# 구현 및 정적 확인 기록

- 작업 폴더: `C:\Users\HCB\.codex\worktrees\farm-region-map-ux\wonday`
- 기준 main: `ff38ff5`
- 의도한 브랜치: `codex/farm-region-map-ux`
- 현재 상태: detached HEAD. 브랜치 생성은 자동 승인 검토가 워크스페이스 크레딧 부족으로 완료되지 않아 실행되지 않았다. 코드는 위 폴더의 미커밋 변경이다.
- 알림·홈 테스트 중인 worktree는 수정하지 않았다.

## 구현

찜 확인 대기와 실제 오류 표시를 구분했다. 기존 경기도 지도를 복원하고 서버 검색 선택지의 지역 코드와 공고 조회를 연결했다. 지도 조건과 상세검색 조건은 분리했으며, 지도 전체 건수를 현재 페이지에서 추정하지 않는다. 관련 테스트 소스를 추가·갱신했다.

## 정적 확인

- TypeScript: `node node_modules/typescript/bin/tsc -p tsconfig.app.json --noEmit --incremental false --composite false` 종료 코드 0.
- 변경한 TypeScript/TSX 파일의 ESLint `--no-cache`: 종료 코드 0.
- 변경한 테스트 4개 파일의 `node --check`: 통과. 테스트 실행이 아닌 문법 검사다.
- `git diff --check`: 통과.
- 의존성은 원래 wonday의 node_modules를 가리키는 junction을 사용했다. 설치·Vite 실행·테스트 실행은 하지 않았다.

## 미실행 범위

단위·통합 테스트, 실제 브라우저, 서버, DB, 커밋, 푸시는 실행하지 않았다. 기록은 실행 검증 통과를 의미하지 않는다.
