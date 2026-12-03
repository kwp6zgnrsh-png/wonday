# 공고 서버 검색 D-4 재검증 (2026-12-03)

판정: **통과. D-4 해결을 확인했고 새 결함은 없다.**

## 파일별 결과

서로 다른 실행을 합산하지 않았다. 실행은 모두 exit 0, skip·todo 0.

| 파일 | 받은 상태 | 보강 후 최종 |
|---|---|---|
| farm-job-server-search-hook | 87/87 | 96/96 |
| farm-job-server-search-screen | 98/98 | 111/111 |
| farm-job-server-search-app | 29/29 | 31/31 |

## 명령 (user-web 폴더)

환경: `FARM_TEST_VITE_CACHE_DIR=<작업 폴더>/user-web/.tmp-d4-recheck-vite`(실행 뒤 삭제), `FARM_TEST_VITE_CONFIG_LOADER=runner`

- `node --test tests/farm-job-server-search-hook.test.mjs`
- `node --test tests/farm-job-server-search-screen.test.mjs`
- `node --test tests/farm-job-server-search-app.test.mjs`

로그: `logs/as-received`, `logs/final`. `logs/authoring/1`은 작성 중 실행이라 판정에서 제외했다(제 hook 테스트 1개가 모의 응답 없이 저장을 호출해 실패, 순서만 고침). 로그의 줄 끝 공백은 저장할 때 지웠다.

## 확인한 동작

1. 409 → 비교 조회 중 선택 변경 → 200: 마지막 선택 유지, 서버 값은 "최신 검색 지역 · 버전"으로 따로 표시, 확인 체크 해제, 다시 확인하기 전 저장 차단, 최초 본문 유지. 다시 확인한 뒤에는 최신 버전으로만 저장.
2. 같은 순서에서 500: 마지막 선택·비교 필요·저장 차단 유지, 재시도 가능. 다시 실패하고 이어서 성공해도 마지막 선택 유지.
3. 비교 조회만으로 PUT이 추가되지 않음(훅·화면·App).
4. 여러 번 변경, 시·도만 고른 미완성 선택, 조회 중 창 닫기, 깨진 응답에서도 마지막 선택 유지.
5. 미확정: 화면에서는 조회 중 선택을 바꿀 수 없음. 훅에서 새 초안이 생겨도 초안·최초 본문 유지, 반영 확인을 저장 성공으로 기록하지 않음.
6. 이전 성공과 마지막 선택을 함께 보존.
7. 다른 고용주·같은 ID 근로자·로그아웃: 숨김, 늦은 응답 무시, 창 소유권 해제. 조회 401 뒤 같은 회원이 복구하면 마지막 선택 유지.
8. 기존 D-1~D-3 검사 전부 통과.

## 결함

없음.

## 관찰

- 화면의 예전 D-4 재현 2건은 이름만 "[회귀 D-4]"로 바뀌었다. 기대값은 그대로다.

## 테스트 변경

hook 9개, screen 13개, app 2개를 뒤에 더했다. 기존 테스트와 기대값은 바꾸지 않았다. 받은 상태 사본은 `before/*.mjs.txt`.

## 검증하지 않은 범위

실제 브라우저·서버·DB·외부 API, 통합·전체 테스트, 세 파일 외 테스트, 타입 검사·ESLint.

## 실행 전후 상태

브랜치 `codex/farm-job-search`, HEAD `342d90f423f0e7267fe453e44b3b206b899d33c0`, staged 0, Git index 해시, `git status`가 전후 같다(`before/`, `after/`). 시작 때 있던 파일 중 바뀐 것은 테스트 3개뿐이다(`after/changed-files.txt`). 공유 `.vite`, `.vite-temp` 수정 시각도 같다.
