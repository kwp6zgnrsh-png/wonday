# PR #133 V19 반영 후 최신 main 통합

- HEAD: 73b320065f9d2001c0adba34a8133959d5e59b6d
- 새 MERGE_HEAD: fa3156f055cff33fb5268cd7c47ba69886eb638a (#134 반영 main)
- 기존 병합 대상 66c2700과 리뷰 수정을 백업하고 최신 main으로 병합을 다시 준비했습니다. 이전 인덱스 트리: f1a456a806455e14f3b117386db2b19bee830874. 백업: C:/Users/HCB/AppData/Local/Temp/wonday-pr133-latest-main-vlTNnz
- 충돌 3개: FlywayMigrationTests.java, user-web/README.md, user-web/src/app/App.css. 양쪽 기능·화면·안내를 보존해 해결하고 해당 파일을 충돌 해결 표시했습니다.
- V1~V20 총 20개·V3 이후 V4~V20 17개로 기대값과 적용 버전 목록을 갱신했습니다. V18 지역 null·기존 주소 보존, V19 빈 찜/영수증 테이블, V20 지원 취소 사유 제약 검사를 함께 보존했습니다. 마이그레이션 SQL은 변경하지 않았습니다.
- WITHDRAWN 필터 API 2개 및 회귀 테스트 2개는 백업과 정규화한 내용이 일치하며 미스테이징 상태로 복원했습니다.
- TypeScript noEmit, 변경 테스트 문법, 충돌 마커·미해결 인덱스 없음, 작업 파일·스테이징 공백 검사 통과.
- 단위/통합 테스트·Java 컴파일·실제 DB·Flyway는 실행하지 않았습니다. 커밋·푸시는 하지 않았으며 새 병합 커밋 대기 상태입니다.
- 다른 worktree 파일은 변경하지 않았습니다.
