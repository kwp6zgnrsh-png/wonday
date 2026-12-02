# PR #93 R-1·R-2 추가 수정

기존 VERIFICATION_REPORT.md·DEFECTS.md·실행 로그는 수정 전 274/281 결과로 보존한다.
이번 수정 후 테스트는 실행하지 않았다.

## R-1

- 항상 마운트되는 바깥 컨테이너는 `div.farm-applicant-detail-host`다.
- 실제 `article.farm-applicant-detail`과 지원자 조작 영역은 상세 자료가 있을 때만 렌더링한다.
- 로딩·일시 오류·숨김 후 세션 확인 대기 중에는 실제 상세 영역과 개인정보를 표시하지 않는다.
- 취소 패널은 바깥 컨테이너에서 같은 위치·키를 유지한다. 같은 상세 GET의 로딩·완료 전환으로 진행 중 POST를 취소하지 않는다.
- 실제 이탈·인증 차단의 중단과 정보 숨김은 변경하지 않았다.
- 기존 applicants-screen의 상세 미표시 기대값은 수정하지 않았다. 취소 화면 회귀 테스트에 상세 영역 미표시와 패널 DOM 유지의 동시 단언을 보강했다.

## R-2

- farm-selection-screen.test.mjs와 farm-selection-app.test.mjs의 새로고침 버튼 검색을 `.farm-applicant-detail-host button`과 기존 버튼 문구 조합으로 바꿨다.
- 같은 구조를 사용하는 farm-applicants-app.test.mjs의 선택자도 함께 갱신했다.
- 기존 동작 단언·역할·인증 복구·미확정 처리 검사는 유지했다.

다음 재검증은 이전에 지정한 취소 API·훅·화면·App 및 지원자 화면·App·선정 화면·App의 8개 파일을 대상으로 한다.
