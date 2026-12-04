# PR #133 지원 취소 필터 응답 호환 수정

- 근로자 WITHDRAWN은 applicationStatus·displayStatus가 NOT_SELECTED이며 사유가 WORKER_WITHDRAWN인 행을 수용합니다.
- 고용주 WITHDRAWN은 status가 NOT_SELECTED이며 사유가 WORKER_WITHDRAWN인 행을 수용합니다.
- 다른 필터 및 날짜 범위 검증, 세션 전후 확인은 유지합니다.
- 두 API 테스트에 정상 취소 행·일반 미선정 거절·잘못된 상태 조합을 추가했습니다. 근로자 기간 포함 조회 및 기간 밖 행 거절도 포함합니다.
- 테스트·빌드·실제 DB·통합 테스트는 실행하지 않았습니다. 커밋·푸시·스테이징하지 않았습니다.
