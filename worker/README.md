# 기상·보험 모델 실행 안내

RabbitMQ 운영 워커는 [실행 안내](app/README.md)를 따른다. 확정된 짧은 관측 필드 JSON을 받아 선택한 R1 또는 R2만 계산한다. 로컬 JSON 계산은 `python -m worker.app --request worker/examples/request_r2.json`으로 실행한다.

최종 모델은 **FrozenECOD_training_frozen_v1**이다. 신규 데이터 실행과 성능·금액표 재현을 구분한다.

| 목적 | 진입점 |
| --- | --- |
| 새 원시 날씨 → 지급액 | [통합 파이프라인](code/pipeline/README.md) |
| 준비된 특징 → ECOD·지급액 | [새 날씨 특징 입력](docs/step07/NEW_WEATHER_INPUT.md) |
| 현재 지급 경계·지급률 | [Step06](docs/step06/FINAL_POLICY.md) |
| 성능·금액표 재현 | [Step07 실행 안내](code/step07/README.md) |
| 최종 성능 해석 | [메인 위험 탐지 평가](docs/step07/MAIN_MODEL_EVALUATION.md) |
| 현재 연간 보험금·통합 보험료 | [Step07 문서 안내](docs/step07/README.md) |
| 이번 정리 내역 | [정리 기록](docs/CLEANUP_20261201.md) |
| 보험 서버와 연결할 API 제안 | [요청·응답 명세와 OpenAPI](docs/api/WEATHER_ASSESSMENT_API_V1.md) |

## 필요한 파일

- `code/pipeline/`: 원시 정제·특징·ECOD·계약별 일별 계산, 예제 및 테스트
- `code/step03/`: 물리점수와 검증. 학습 기준을 새 입력으로 다시 맞추지 않는다.
- `code/step04/`: 공통 특징 집계·선행강수 복원과 상위 연구 비교가 사용하는 단일 IF 기준 구현
- `code/step04_comparison/`: 동결 ECOD 원 구현 및 IF·LOF·ECOD 연구 비교. 최종 추론 시 실행하지 않는다.
- `code/step05/`: 가중치·복원 강수 재산출 근거
- `code/step06/`: 지급 함수·현재 정책·정책 생성 근거·테스트
- `code/step07/`: 동결 모델 자산, 평가·금액표·문서 생성기와 검증
- `docs/step07/results/`: 검증된 지표·금액표·실행 노트북. 단순 임시 파일이 아니므로 보존한다.

Step04의 `common.py`, `weather_ai_features.py`, `prior_rain_reconstruction.py`는 신규 파이프라인과 회귀 테스트에서 사용한다. `pooled_isolation_forest.py`는 보관한 ECOD 연구 비교기의 공통 저장/행렬 처리 및 IF 기준 모델에서 사용하므로 IF라는 이름만 보고 삭제하지 않는다.

## 실행

```powershell
python -m pip install -r worker/code/step07/requirements.txt
python worker/code/pipeline/run_weather_pipeline.py --weather worker/code/pipeline/examples/weather_rda.csv --schedule worker/code/pipeline/examples/schedule.csv --official-daily worker/code/pipeline/examples/official_daily.csv --output-dir output/weather_demo_new
python -m unittest discover -s worker/code/pipeline -p "test_*.py"
python -m unittest discover -s worker/code/step03 -p "test_*.py"
python -m unittest discover -s worker/code/step06 -p "test_*.py"
python -m unittest discover -s worker/code/step07 -p "test_*.py"
```

출력 폴더는 매번 새 경로로 지정한다. 연구용 Step04·05 비교 재실행은 별도의 SciPy·scikit-learn 환경과 원자료가 필요하다. 최종 동결 추론과 보관 특징 기반 Step07 재현은 그 연구 환경이나 외부 날씨 API 없이 실행한다.
