# 보험 청구 상담 에이전트 MVP

보험 API 내부에서 Spring AI 2.0.3과 OpenAI `gpt-5.4-mini`를 사용하는 읽기 전용 상담 기능이다. 질문에 따라 모델이 청구 목록·진행·판정·지급 도구를 선택하고, 도구 결과를 받은 뒤 추가 조회하거나 답변한다. 질문별 고정 분기 라우터가 아니다.

## 활성화

기본 비활성화다. `OPENAI_API_KEY`가 없어도 기존 서버와 CI가 시작된다. 활성화하려면 보험 API 프로세스의 로컬 환경에 다음 값을 설정한다.

```dotenv
INSURANCE_CONSULTATION_AGENT_ENABLED=true
INSURANCE_CONSULTATION_AGENT_MODEL=gpt-5.4-mini
OPENAI_API_KEY=로컬에서만_실제값_설정
```

루트 `.env`는 실행 위치가 보험 모듈이면 `../.env`, 저장소 루트면 `./.env`로 읽는다.
`.env.example`은 예시 파일이며 실제 키는 Git에서 제외된 `.env`나 프로세스 환경변수에만 둔다.
`OPENAI_API_KEY`에는 API Keys 목록의 키 ID나 프로젝트 ID가 아닌 발급 시 표시되는 **Secret key**를 넣는다.
알려진 키/프로젝트 ID 형식과 `...`·줄임표·별표가 포함된 가려진 키는 모델 클라이언트 생성 전에 값이 포함되지 않은 설정 오류로 거부한다.
전체 Secret key를 보관하지 않았다면 [OpenAI API Keys](https://platform.openai.com/api-keys)에서 새 키를 발급하고 생성 직후 안전하게 저장한다. 키 ID나 가려진 화면 표시로 전체 키를 복원하지 않는다.
그 외 인증/권한·결제 가능 여부는 실제 API 연결 확인이 필요하며 형식 검사만으로 보장하지 않는다.

키는 Git·PR·요청 DTO·프론트·로그에 넣지 않는다. 활성화했는데 키가 비어 있으면 설정 이름만 포함한 오류로 시작을 거부한다. 모델 이름을 바꾸면 해당 모델의 도구 호출과 API/옵션 호환성을 다시 확인한다. 현재 연동은 Chat Completions와 `reasoning_effort=none`이며 Responses 전용 모델로 이름만 교체하지 않는다.

CI에는 실제 API 키를 넣지 않는다. 기본 비활성화 상태에서 모의 모델, 로컬 HTTP 프로토콜 서버, 격리된 테스트 DB로 검사한다. Spring TestContext에서는 테스트 전용 customizer가 환경변수보다 높은 우선순위로 실제 모델을 비활성화한다. 모의 ChatModel·로컬 HTTP 어댑터 검사는 별도 생성한 객체를 사용한다. 단위 검사에서 활성화 옵션을 주더라도 진짜 키와 OpenAI 네트워크를 사용하지 않는다.

## API

두 API 모두 기존 세션의 `WORKER` 권한이 필요하다. POST에는 `/api/auth/csrf`로 받은 CSRF 토큰이 필요하다.

- `GET /api/consultation/status`: `{ "enabled": false, "available": false }`
- `POST /api/consultation/messages`

`available`은 로컬 설정과 모델 빈 준비 여부이며, 외부 OpenAI 연결·결제 상태를 검사한 결과가 아니다.

```json
{
  "message": "11번은 왜 거절됐고 22번은 어디까지 심사됐어?",
  "history": [
    { "role": "USER", "content": "최근 청구를 보여줘" },
    { "role": "ASSISTANT", "content": "청구 번호를 선택해 주세요." }
  ]
}
```

`history`는 생략 가능하다. 현재 질문은 최대 2,000자, 이력은 최대 8개이며 각 내용은 최대 2,000자다. 이력 역할은 USER/ASSISTANT만 허용한다. 이력은 대화 문맥일 뿐 사실이나 권한의 근거가 아니며, 개인 청구 사실은 매 요청 새 도구 조회로 확인한다. 대화는 서버/Redis/DB에 저장하지 않는다.

응답은 `answer`, `evidence`, `toolsUsed`, `answeredAt`으로 구성된다. `evidence`는 모델이 만들어낸 인용이 아니라 이번 요청의 실제 도구 조회 결과다. kind는 CLAIM_LIST/CLAIM_PROGRESS/CLAIM_DECISION/CLAIM_PAYMENT이고, 청구별 자료는 `claimId`로 구분한다. 시간은 기존 API와 같은 GMT+9 오프셋이다. 성공과 상담 오류 응답에 `Cache-Control: no-store`를 사용한다.

```json
{
  "answer": "11번 청구는 심사 중입니다.",
  "evidence": [{ "kind": "CLAIM_PROGRESS", "claimId": 11, "facts": {} }],
  "toolsUsed": [{ "name": "getClaimProgress", "claimId": 11, "outcome": "OK" }],
  "answeredAt": "2026-12-08T09:00:00+09:00"
}
```

위 예시의 빈 facts는 형식 설명용이다. 실제 응답은 서버가 조회한 상태·시각·저장 근거를 담는다. 화면 연결 시 금액·상태의 기준은 이 근거 카드로 삼고 답변은 텍스트로 표시한다.

## 도구와 데이터 경계

| 도구 | 읽는 내용 |
|---|---|
| findMyClaims(beforeClaimId?) | 본인 청구 최신 10개, hasMore/nextBeforeClaimId로 추가 조회 |
| getClaimProgress(claimId) | 심사 상태·접수/변경 시각·근무일·저장된 보류 사유 |
| getClaimDecision(claimId) | 저장된 거절 사유 또는 승인 시 확정된 금액·지수·점수·규칙·연간 한도 |
| getClaimPayment(claimId) | 지급 기록 존재 여부·실제 지급 상태·금액·요청/완료 시각 |

회원 ID는 도구 인자로 받지 않는다. 매 요청 로그인 principal의 ID로 도구 인스턴스를 만들며, 모든 조회에서 DB 회원 권한과 계약·원본 이벤트의 소유권을 함께 검사한다. 타인/없는 청구는 같은 CLAIM_NOT_FOUND 결과다. 관리자 공개 로그인도 이 고객 전용 상담 API를 사용할 수 없다.

승인 금액은 `claim_approval`의 저장된 decision_snapshot과 amount_krw를 사용한다. 현재 모델 계산이나 변경된 지급 표로 재계산하지 않는다. 승인·심사 상태와 지급 완료는 구분한다. requestedAt은 지급 예정일이 아니다. 승인 기록이나 거절 사유가 없으면 미확인으로 남기며 이유·예정일을 생성하지 않는다.

원문 근무 JSON·모델 계산 JSON·회원 식별번호·계좌/거래 참조는 모델 도구 결과에 포함하지 않는다. 저장된 자유문자열도 지시가 아닌 비신뢰 자료로 취급한다. SDK/도구/DB 오류 원문은 상담 오류 응답에 노출하지 않는다.

## 실행 제한과 오류

- 요청당 모델 호출 기본 4회(설정 허용 2~6회), 도구 호출 8회(1~12회)
- 모델 호출당 기본 timeout 15초(설정 허용 1~30초), SDK 자동 재시도 0회
- 응답 생성 한도 1,500토큰, 서비스 동시 상담 최대 4건
- 도구는 이번 요청에 등록한 4개만 실행하며 이름·ID·인자 크기 및 총 호출 예산을 검사
- 외부 검색·임의 SQL·URL 호출·승인·지급·재심사·계좌 변경 도구 없음

기본 비활성화는 503 CONSULTATION_DISABLED, 모델/도구 장애는 503 CONSULTATION_UNAVAILABLE, 반복 예산 소진은 503 CONSULTATION_LIMIT_REACHED, 동시 처리 한도는 429 CONSULTATION_BUSY다. 데이터가 조회되지 않은 상태의 모델 답변은 개인 사실로 그대로 반환하지 않는다.

## 검증 및 남은 범위

관련 검사는 `./gradlew test --tests 'com.wonday.insurance.consultation.*' --tests 'com.wonday.insurance.claim.ClaimConsultationReaderTests' -PtestForks=1`로 실행한다. DB 검사는 기존 테스트 전용 MySQL 컨테이너/스키마를 사용한다. 운영 DB·실제 지급은 사용하지 않는다.

API 키 등록 뒤에는 실제 모델의 한국어 도구 선택·복합 질문·청구 선택 요청·근거 일치·비용/지연을 별도로 확인해야 한다. 로컬 모의 검사의 성공을 실제 모델 품질 검증으로 표현하지 않는다. 자동 CI에는 실제 모델을 호출하는 테스트를 추가하지 않는다.

고객 UI는 보험 홈 오른쪽 아래의 고정 AI 상담 버튼과 전체 화면 상담을 제공한다. 기존 청구 화면과 하단 메뉴는 유지하며, 화면/인증 문맥이 끝나면 메모리 대화를 폐기한다. [프론트 연결 및 검증 범위](../../user-web/docs/insurance-consultation.md)를 참고한다. 약관 설명/RAG, 영구 대화 이력, 새 DB 테이블/수동 SQL은 포함하지 않는다. 실제 고객 서비스 활성화 전에는 프록시 라우팅·API 키 주입·모델 연결과 실제 모델 답변 품질을 확인한다.
