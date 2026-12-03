# 관리자 보상 접수 보류·재개·승인

관리자 화면의 접수 상세·처리 이력·반려 흐름에 보류, 심사 재개, 승인을 추가한다. 승인 금액은 수동 입력하지 않는다. 저장된 Python 워커의 선택 R1/R2 점수와 DB 지급표를 사용한다. 지급 실행과 RabbitMQ 결과 수신 구현은 이 변경에 포함하지 않는다.

## 상태와 API

모든 변경 API는 ADMIN 세션과 CSRF 토큰이 필요하다. 성공 응답은 204이며 화면은 목록·상세·이력을 다시 조회한다. 브라우저 프록시 접두사는 `/api/insurance`이다. 아래는 보험 서버 직접 경로다.

| API | 상태 전환 |
| --- | --- |
| POST `/api/admin/claims/{claimId}/hold` | REVIEWING → ON_HOLD |
| POST `/api/admin/claims/{claimId}/resume` | ON_HOLD → REVIEWING |
| POST `/api/admin/claims/{claimId}/approve` | REVIEWING → APPROVED |
| POST `/api/admin/claims/{claimId}/reject` | REVIEWING → REJECTED (기존) |

보류·재개·반려 요청:

```json
{"reason":"추가 자료 확인","expectedUpdatedAt":"2026-12-03T06:00:00.123456Z"}
```

`expectedUpdatedAt`에는 GET 상세의 `claim.updatedAt` 문자열을 그대로 보낸다. 반려에도 필수이며 누락 시 400이다. 다른 관리자가 처리했거나 이전 화면의 요청을 다시 사용하면 409이다. 보류 후 재개해 REVIEWING으로 돌아와도 보류 전 반려 확인 요청은 409 `CLAIM_STATE_CHANGED`이며 상태·이력을 변경하지 않는다. 보류 중 승인·반려하려면 심사 재개가 먼저 필요하다. 처리 사유는 공백 제외 필수, 최대 1000자다.

상세 GET `/api/admin/claims/{claimId}` 응답의 `review`:

```json
{
  "ready":true,"blockedReason":null,"assessmentId":21,
  "targetIndex":"R1","score":82.4,"payoutBandId":3,
  "amount":99610,"ruleVersion":"payout-v1","approved":false
}
```

예시 숫자는 규격 설명용이다. 운영 지급표·점수 데이터는 등록하지 않는다. `ready`는 계산 근거 준비 여부이며, 실제 승인은 접수 상태 REVIEWING까지 충족해야 한다.

승인 요청은 `reason`, `expectedUpdatedAt` 외에 상세에서 받은 `assessmentId`, `payoutBandId`, `expectedAmount`, `expectedRuleVersion`(`review.ruleVersion`, 필수·최대 64자)을 보낸다. 서버는 잠금 후 점수·지급표를 다시 조회하며 클라이언트가 보낸 금액으로 승인하지 않는다. ID·금액이 같아도 정책 버전이 달라졌으면 409 `APPROVAL_RESULT_CHANGED`이며 승인 행·상태·이력을 변경하지 않는다. 접수 상태, 승인 스냅샷, 관리자 처리 이력은 한 트랜잭션으로 저장한다. 승인 완료 후 지급표가 바뀌어도 상세는 당시 승인 금액을 유지한다.

## 지급표 등록과 워커 연결 담당자에게 필요한 저장 규격

Flyway V20은 `claim_payout_band`, `claim_approval` 구조만 생성한다. 상품·모델 결과·지급표 데이터는 넣지 않는다. 운영 적용 전 마이그레이션이 필요하다.

- `claim_payout_band`: 계약의 `product_version_id` + 스냅샷의 `agreedWorkGroupId` + `target_index` + 점수 구간별 `amount_krw`, `rule_version`, `enabled`를 등록한다. 작업군은 기존 WorkGroupId 6개를 사용한다. 과거 스냅샷의 작업군을 작목·작업 코드만으로 추정하지 않는다.
- 점수 구간은 하한 포함·상한 제외다. 단 상한이 100이면 점수 100도 포함한다. 동일 조건에 활성 구간이 겹치면 승인하지 않는다. 0원 구간은 유효하게 등록할 수 있으나 승인 지급 대상이 되지 않는다. 미지급 자동 확정은 구현하지 않는다.
- 워커 결과 수신 담당자는 기존 `risk_assessment`에 접수 ID와 원래 기상 취소 이벤트 ID를 연결한 결과를 저장해야 한다. 이 기능은 가장 큰 `revision_no` 하나를 읽는다. 최신 결과가 보류이면 이전 성공 결과로 대체하지 않는다.
- `index_results_json`은 워커 응답의 `status`, `target_index`, 숫자 `score`(0~100)를 보존한다. `claim_case_id`가 포함되면 실제 접수 ID와 일치해야 한다. HEAT는 R2, RAIN/WIND는 R1만 사용한다. `calculated_amount`는 승인 금액으로 사용하지 않는다.
- 확장 결과에 `claim_calculation`이 있으면 `status=PAYABLE`이어야 한다. `data_quality_json`의 `missing_features`/`pending_reasons`, 결과 JSON의 `data_quality.missing_features`/`claim_calculation.pending_reasons`가 비어 있지 않으면 승인하지 않는다. 실제 수신 코드에서 품질 보류를 정상 계산으로 바꾸면 안 된다.
- `claim_approval`은 접수당 한 건의 승인 결과, 근거 assessment/band, 금액, 정책 버전 스냅샷, 처리자·시각·사유를 보존한다. `insurance_payout`이나 은행 이체 요청을 생성하지 않는다.

준비 부족 시 상세의 `review.ready=false`, `blockedReason`은 `MODEL_RESULT_MISSING`, `MODEL_RESULT_NOT_READY`, `MODEL_RESULT_NOT_PAYABLE`, `MODEL_QUALITY_PENDING`, `CLAIM_DATA_UNAVAILABLE`, `PAYOUT_TABLE_MISSING`, `PAYOUT_TABLE_AMBIGUOUS`, `NO_PAYABLE_AMOUNT` 중 하나다. 승인 후에는 `approved=true`, `ready=false`, `blockedReason=ALREADY_APPROVED`와 당시 결과를 반환한다. 과거 APPROVED/PAID 접수에 저장된 승인 스냅샷이 없으면 `APPROVAL_RECORD_MISSING`, `approved=false`, `ready=false`, `amount=null`이다. 유효한 평가나 지급표가 나중에 등록·수정돼도 현재 지급표로 과거 승인액을 재구성하지 않는다. 나머지 비심사 상태는 `CLAIM_NOT_REVIEWING`이다. 프론트도 APPROVED/PAID에서는 `approved=true`인 스냅샷만 승인 금액으로 사용하고, 근거가 없으면 ‘미확인’으로 표시한다.

## 화면과 검증 범위

관리자 기존 상세·이력 레이아웃에서 보류 사유 입력, 보류 필터, 심사 재개, 점수·지급표 금액 확인 후 승인을 제공한다. 점수/지급표 누락과 이력 조회 실패 시 승인을 막는다. 사용자 보험 앱은 ON_HOLD를 ‘심사 보류’와 진행 중 청구로 표시한다. 지급 화면의 실제 지급 실행은 여전히 비활성이다.

로컬 Spring MockMvc + 격리 MySQL 검증은 기존 상세·이력·반려, 보류/재개, 상태 재사용 거절, ADMIN/CSRF, 선택 R1/R2, 지급표 경계·중복·변경, 품질 보류와 승인 스냅샷·트랜잭션 롤백을 다룬다. 관리자 React DOM/API 회귀와 빌드를 별도로 실행한다. 이 검증은 배포 서버나 실제 Python RabbitMQ 결과 수신·은행 지급 성공을 뜻하지 않는다.
