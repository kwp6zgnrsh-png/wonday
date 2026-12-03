# D-1·D-2·D-3 수정 (재검증 전)

2026-12-03, codex/farm-job-search.

기존 VERIFICATION_REPORT.md와 DEFECTS.md, 원본 로그는 수정하지 않았다.
서버 검색·지역 보완의 기존 구현과 검증자가 보완한 테스트·기록을 보존했다.

- D-1: 확정 거절에 의한 미확정 해제는 실제 PUT 전송(task.sent)이 있어야 한다.
  전처리 404/409에서 선행 미확정·최초 요청·초안·새 저장 차단을 유지한다.
- D-2: 일반 열기와 최신 비교가 같은 모달 소유권을 사용한다.
  다른 소유자의 준비/창은 시작 전에 차단하고, 조회 완료 시에도 소유권을 재검사한다.
  열린 자기 편집기에서 비교가 실패하면 소유권을 유지한다.
  닫기/이탈/실제 해제에서는 자기 소유권만 해제한다. 진행 중 PUT 수명은 바꾸지 않는다.
- D-3: 지역 이름을 조회 중이거나 조회하지 못해도 선택한 코드를 안전한 대체 문구로 표시한다.
  시·도 전체 및 개별 시·군·구 선택은 그대로 보존한다.

보완한 회귀 테스트:
- hook: 전처리 실패 뒤 최초 요청 본문 보존을 추가 단언.
- screen: 지역 코드 보존, 중복 준비 뒤 창 하나가 실제 열림,
  자기 편집기 비교 실패의 소유권 유지·닫은 뒤 해제를 추가 단언.
- 기존 결함 재현 기대값은 약화하지 않았다. 기존 App 재현 테스트도 그대로 유지한다.

정적 확인: 전체 앱 tsc --noEmit --incremental false, 변경 소스 ESLint --no-cache,
수정 테스트 node --check 및 git diff --check 통과.
단위 테스트는 실행하지 않았다. DB·통합 테스트·커밋·스테이징·푸시 없음.
관찰 O-1~O-8은 이번 결함 수정과 별도로 기존 기록에 남아 있다.

다음 재검증은 farm-job-server-search-hook.test.mjs,
farm-job-server-search-screen.test.mjs, farm-job-server-search-app.test.mjs 세 파일만 대상으로 한다.
FARM_TEST_VITE_CACHE_DIR는 별도 임시 경로, FARM_TEST_VITE_CONFIG_LOADER=runner를 사용한다.
