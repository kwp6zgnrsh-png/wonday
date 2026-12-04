# PR #133 CI 찜 조회 mock 누락 수정

- 기준 HEAD: 808c1d3, 브랜치 codex/farm-application-withdrawal.
- 지원 취소 App 공통 beforeEach에 GET /api/farm/me/favorites/summary와 GET /api/farm/me/favorites/status?postingIds=1의 정상 미등록 응답을 추가했습니다.
- 예기치 않은 요청을 검사하는 afterEach와 취소·동일 요청·미확정·포커스·계정 변경 단언은 변경하지 않았습니다. catch-all 응답이나 요청 제외 정규식을 추가하지 않았습니다.
- 운영 코드 수정 없음. 테스트 본문 실행·DB·커밋·푸시 없음. node --check와 git diff --check만 확인합니다.
- 러너 종료 신호는 별도 실행 환경 사건입니다. 이 수정으로 전체 28개 실패나 71개 취소가 모두 해결됐다고 판단하지 않습니다. 해당 App 파일 재검증 후 CI 재실행 결과를 확인해야 합니다.
