# 보험 서버·ML 연동 변경 영향 확인

2026-12-03. 코드를 올리거나 배포하지 않고 로컬 변경과 GitHub의 확인 가능한 소스를 읽었다. **현재 변경 전체를 기존 연동 코드에 그대로 적용해도 무조건 호환된다고 확인한 상태가 아니다.**

## 결론

보험료 가중평균·성능 보고서·수익성 산출은 지급 추론 입력이나 ECOD 자산을 바꾸지 않는다. 반면 현재 작업 폴더에는 사유 선택 실행 코드와 HTTP→RabbitMQ 제안 명세 변경도 함께 있다. 연동 영향은 이 변경에서 발생한다.

현재 연결 중인 별도 코드의 위치는 확인되지 않았다. 로컬 `insurance-api`·GitHub 기본 브랜치 및 확인한 연간 상품 브랜치의 파일 목록에서는 실제 ML RabbitMQ consumer/publisher 구현을 찾지 못했다. 검색 결과가 없다는 사실을 실제 서버에 연동 코드가 전혀 없다는 증거로 삼지 않는다. 미커밋 작업·다른 저장소·서버 실행 상태는 미확인이다.

## 확인 범위와 버전

- 로컬 기준 커밋: `54f4921` (`Document insurance ECOD assessment API contract and verified examples`).
- 조회한 GitHub 기본 브랜치 `main`의 커밋: `d7cc9eea8c32a6439a99c5fe5e0ca19846c03064`.
- 조회한 연간 상품 브랜치 `feat/annual-weather-insurance-product`: `c0a4d20a49b00d7081051801ee731c5f03975106`.
- GitHub main의 전체 파일 목록을 읽어 연동 관련 경로를 확인했다. 코드 검색만으로 단정하지 않았다. 로컬 체크아웃보다 기본 브랜치가 앞서 있으므로 전체 폴더 덮어쓰기나 강제 푸시는 하지 않는다.
- 실제 RabbitMQ 접속·요청 발행·결과 수신·보험 DB 반영·지급 승인까지의 검증은 수행하지 않았다.

## 기존 연결에 영향을 주는 부분

| 항목 | 기존 기준 | 현재 로컬 변경 | 영향 |
| --- | --- | --- | --- |
| Python `predict_records` | 두 지수 계산, 취소 사유 인수 없이 호출 가능 | 사유 필수, 선택 지수만 계산 | 기존 호출이 사유를 전달하지 않으면 오류 |
| 특징 CSV CLI | 취소 사유 옵션 없이 실행 | `--cancellation-reason RAIN_WIND/HEAT` 필수 | 기존 실행 명령 수정 필요 |
| 작업일정 CSV | 취소 사유 열 없음 | `cancellation_reason` 필수 | 기존 일정 파일 그대로는 입력 오류 |
| 미선택 점수 | R1/R2 모두 값 | 미선택 지수·AI 값은 null/빈 값 | 두 값을 필수 숫자로 읽는 코드 수정 필요 |
| 정책 파일 | 기존 `shared_payout_rules.json` | 추가 `reason_selected_policy.json` 참조 | 모델 파일만 복사하고 새 정책을 빼면 실행 실패 |
| 문서상 전송 | 기존 HTTP `/internal/v1/weather-assessments` OpenAPI | RabbitMQ/AMQP 요청·결과 제안 | 문서 교체만으로 HTTP 호출이 메시지 송수신으로 바뀌지 않음 |
| 문서상 응답 본문 | `reason_target_index`, `indices`, `weather_payout` | `target_index`, `score`, `stage`, `payout_rate`, `potential_amount_krw` | 기존 응답 역직렬화·DB 매핑과 일치 여부 확인 필요 |
| 플랫폼 취소 사유 | `RAIN`, `WIND`, `HEAT`, `OTHER` enum 확인 | ML은 `RAIN_WIND`, `HEAT` | 경계에서 RAIN/WIND→RAIN_WIND, HEAT→HEAT 매핑. OTHER를 임의 위험 사유로 대체하지 않음 |

기존 Python 호출 이름만 유지한 채 사유를 누락하면 자동으로 최고값 정책에 되돌아가는 호환 기능은 넣지 않았다. 이는 고용주가 선택한 지수만 계산하라는 현재 지급 기준을 지키기 위해서다. `predict_legacy_records`는 전체 위험 연구·과거 재현용이며 새 지급 코드의 사유 누락 우회로 사용하지 않는다.

## 지금 올리려면 구분할 변경

1. **연동 입력과 무관한 가격·분석 변경:** 연간 보험료 산출, 작업 비중 가중평균, 평균·최대 잠재 보험금, 수익성 산출과 설명. ECOD 점수 자산·가중치·지급 경계를 변경하지 않는다.
2. **연동과 함께 맞춰야 할 실행 변경:** `score_ecod_weather.py`, `run_weather_pipeline.py`, 선택 지급 함수·정책·CSV 입력·응답 파싱. 서버 쪽 요청/결과 코드와 같은 메시지 계약으로 검토해야 한다.
3. **전송·배포 변경:** RabbitMQ topology·consumer/publisher·ACK·멱등 처리·DB 결과 반영. 스키마 예제 검증과 실제 브로커 동작 확인을 구분한다.

전체 로컬 변경을 한꺼번에 main에 올리지 않는다. 기존 연결 코드에 맞춰 별도 검토 브랜치에서 변경 목록과 입력·출력을 확인한 후 합치는 방법을 권장한다. 이 문서 작성으로 브랜치 생성·커밋·푸시·서비스 변경을 수행한 것은 아니다.

## CI/CD도 확인한 범위

조회한 [현재 GitHub CI/CD](https://github.com/kwp6zgnrsh-png/wonday/blob/d7cc9eea8c32a6439a99c5fe5e0ca19846c03064/.github/workflows/ci-cd.yml)는 main 푸시 시 백엔드/프런트 빌드를 실행하고 `WONDAY_DEPLOY_ENABLED == true` 등의 조건이 충족되면 배포한다. 이 설정값의 실제 상태는 읽지 않았다. 확인한 workflow에는 Python ML 워커의 자동 배포 단계가 없어 Git 업로드가 ML 워커 배포 완료를 뜻하지 않는다.

## 이미 확인한 것과 남은 것

현재 모델·경계·가중치와 사유별 계산은 로컬 테스트 및 요청·결과 예제 5개로 확인했다. 같은 예제는 공유 선택 파이프라인의 점수·지급 상태와 일치한다. 이는 보험 서버가 실제 발행한 메시지와 운영 응답 파서까지 연결해 확인한 결과는 아니다.

실제 연동을 확정하려면 서버의 실사용 요청 한 건과 결과 한 건에서 사유 매핑·작업군·관측값 단위·점수 필드·미계산 null·취소 미확인 상태가 유지되는지 확인해야 한다. 이미 계산된 예제로 0원/20%/40%/70%와 대기 건을 연결해 결과가 바뀌지 않는지 비교한다. 수신 결과를 승인·송금으로 자동 취급하지 않는다.

[현재 메시지 제안](WEATHER_ASSESSMENT_API_V1.md) · [선택 계산 예제 검증](verification.json) · [현재 모델 검토](../step07/CURRENT_MODEL_REVIEW.md) · [예상 손익률](../step07/PROFITABILITY.md)
