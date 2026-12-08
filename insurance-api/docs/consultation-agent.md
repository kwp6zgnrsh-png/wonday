# 보험 상담 에이전트

기존 보험 백엔드의 Spring AI 2.0.3 명시적 도구 호출 루프를 유지한다. 약관 검색과 출력 검증을 확장하며, 별도 AI 서버·벡터 DB·새 DB 테이블·수동 SQL은 필요하지 않다. 기존 배포 DB에 저장된 약관 원문을 읽기만 한다.

## 상담과 RAG

`POST /api/consultation/messages`와 기존 인증·CSRF·청구 조회 도구를 유지한다. 서버 회원 ID는 모델 인자로 받지 않는다. `searchPolicyTerms(query, claimId?, productId?)`를 추가한다.

- 개인 청구는 claimId를 지정한다. 청구의 계약·원본 이벤트 소유권 확인 후 계약의 productVersionId로 약관을 선택한다. 현재 판매 버전이나 모델이 요청한 상품으로 대체하지 않는다.
- 일반 상품 설명은 현재 판매 가능한 상품을 대상으로 한다. 여러 상품이면 선택 목록을 반환한다. 가입 당시 약관과 현재 판매 약관의 범위를 화면에 구분한다.
- DB terms_text를 조항/최대 1,200자 문단으로 나누고 한국어 문자 bigram의 본문·제목 점수로 최대 4개를 검색하는 **소규모 lexical RAG**다. 임베딩/벡터 검색은 사용하지 않는다. 의미 동의어·복잡한 자연어 검색에는 한계가 있으므로 아래 평가를 수행한다.
- 조항 ID·제목·원문·UTF-16 시작/끝 위치와 상품 버전을 반환한다. 면책/보상 용어와 온열지수 R2 표현을 확장하고, 개인 청구의 저장된 거절 사유를 검색 문맥에 보완한다. 관련성이 없는 검색 결과는 빈 조항으로 반환한다. 약관 원문을 새로 만들거나 기존 계약 약관을 수정하지 않는다.

## 출력 Guardrails

최종 모델 출력은 factIds, clauseIds, policySummary, notice의 JSON이다. 도구 결과는 이번 요청에서 사용할 수 있는 evidenceId와 answerFacts를 제공한다.

- factIds는 현재 요청에서 조회한 사실의 참조만 허용한다. 청구별 상태·저장된 사유·승인/지급 금액·시각 문장은 서버가 원본 값으로 작성한다. 현재 점수로 재계산하지 않는다.
- clauseIds는 현재 요청의 검색 결과에 있는 조항만 허용한다. 답변과 근거 카드에 적용 범위와 버전을 표시한다.
- 모델의 policySummary는 인용한 약관의 일반 조건 설명에 한정한다. 숫자 표기는 선택한 조항 원문에 있는지 대조하고, 일부 개인 판정·지급일 위험 표현을 검사한다. **자유 설명 전체의 의미적 진실성이나 약관 해석을 자동 보장하지 않는다.** 평가와 원문 확인이 필요하다.
- 잘못된 형식·알 수 없는 참조·검증 실패는 모델 초안을 폐기하고 조회된 사실만 안내한다. Reflection/자동 재작성 호출은 없다. 로그의 guard outcome=FALLBACK으로 구분한다.
- 심사 승인과 지급 완료를 분리한다. 지급 요청 시각은 예정일이 아니며, 조회 자료에 없는 지급 예정일은 미확인이다.
- 원문/대화 이력은 비신뢰 데이터다. 과거 답변을 현재 청구의 사실 근거로 재사용하지 않는다.

API 응답은 answer/evidence/toolsUsed/answeredAt을 유지한다. evidence에 POLICY_TERMS를 추가했다. 프론트 파서도 함께 배포해야 한다. 이전 화면은 새 근거 종류를 거부하므로 백엔드만 먼저 교체하지 않는다.

## 관측

consultation_request/model/tool/guard 구조화 로그를 남긴다. 무작위 requestId, 호출 수, 도구 이름, 고정 결과 코드, 단계/전체 시간, 토큰 사용량을 기록한다. 회원/청구 ID·질문·답변·약관 원문·키·예외 원문은 기록하지 않는다. 로그의 requestId는 대화 저장용 ID가 아니다.

선택 설정 INSURANCE_CONSULTATION_INPUT_USD_PER_MILLION, INSURANCE_CONSULTATION_OUTPUT_USD_PER_MILLION에 모델의 USD/백만 토큰 요금을 설정하면 estimatedUsd를 계산한다. 기본 0이면 추정치를 null로 기록한다. 사용량이 누락된 경우도 null이다. 캐시 할인/실제 청구액을 정산하는 기능은 아니다. 기본 운영에는 새 환경변수가 필요하지 않다.

## 평가·검증

모델 없는 관련 검사:

```powershell
./gradlew.bat unitTest --tests "com.wonday.insurance.consultation.*" -PtestForks=1
./gradlew.bat test --tests "com.wonday.insurance.claim.ClaimConsultationReaderTests" -PtestForks=1
```

두 번째 검사는 테스트 전용 MySQL 컨테이너를 사용한다. 운영 DB에 접속하지 않는다. 계약 버전 고정·타인 청구·이벤트/계약 소유권 불일치를 검증한다.

실제 모델 평가는 **수동 opt-in** 전용 consultationLiveEvaluation 작업이며 CI에 연결하지 않는다. 명시적으로 실행할 때마다 새로 평가하며 Gradle의 이전 결과를 재사용하지 않는다. 로컬에 안전하게 설정한 OPENAI_API_KEY를 사용한다. 가상 청구 4건과 docs/annual-customer-terms.json만 모델에 보내고 실제 고객/운영 DB는 사용하지 않는다. 요금이 발생한다.

```powershell
$env:INSURANCE_CONSULTATION_LIVE_EVAL='true'
./gradlew.bat consultationLiveEvaluation -PtestForks=1
Remove-Item Env:INSURANCE_CONSULTATION_LIVE_EVAL
```

src/test/resources/consultation-evaluation.json의 대표 질문 약 20개로 필요한 도구 경로(동등한 경로 허용), 사실 일치, 기대 조항 검색 포함 여부, 추측 금지, 가입 버전, 출력 검증 통과를 확인한다. 도구 경로와 금액 같은 결정 가능한 항목의 평가이며, 약관 요약의 전체 의미 정확도 점수는 아니다. 보고서는 build/reports/consultation-evaluation.json에 caseId·통과 여부·도구·시간·검증 결과만 저장한다. 모델 초안/예외 원문/키는 보고서에 저장하지 않는다. 특정 케이스는 INSURANCE_CONSULTATION_EVAL_CASES에 쉼표로 지정한다. 평가 완료 후 해당 환경변수도 해제한다.

모델 기본값과 예산은 기존과 동일하다: gpt-5.4-mini, 요청당 모델 4회/도구 8회, 호출당 15초, 자동 재시도 0, 최대 출력 1,500토큰, 동시 4건. 서버 대화 저장·Reflection·승인/재심사/송금은 포함하지 않는다.
