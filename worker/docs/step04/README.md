# Step04 보존 범위: 특징 집계·복원·연구 비교

최종 실행 진입점은 [동결 ECOD 파이프라인](../../code/pipeline/README.md)이다. 새 날씨 입력 시 Step04 모델을 재학습하지 않는다.

## 현재도 사용하는 코드

| 파일 | 보존 이유 |
| --- | --- |
| `common.py` | 특징 계약·완전성 검사·공통 입출력 |
| `weather_ai_features.py` | 기존 AI 특징 집계 및 신규 파이프라인과의 정확한 대조 |
| `prior_rain_reconstruction.py` | 공식 일강수에 근거한 선행 24시간 강수 복원 |
| `pooled_isolation_forest.py` | 보관한 연구 비교기의 행렬·저장 함수와 IF 기준 모델 |
| `step04.py`, `diagnostics.py`, `validate_isolation_forest.py` | 상위 연구 비교 및 특징 검증 경로 |
| `test_isolation_forest.py`, `test_prior_rain_reconstruction.py` | 위 공통 기능과 원래 집계·복원 계약의 회귀 검증 |

Step04_comparison의 [원래 동결 ECOD 구현](../../code/step04_comparison/models.py)과 비교 실행기·테스트도 보존한다. 최종 Step07은 저장된 NPZ 참조를 사용하므로 이 연구 학습기를 실행하지 않고 재현할 수 있다. IF 파일명만 보고 공통 의존성을 삭제하면 비교기나 테스트가 깨질 수 있다.

## 삭제한 중복 경로

독립 단일 실행형 IF와 해당 재학습·검증기, IF 트리 수 벤치마크·그래프·이전 실행 보고서를 제거했다. 최종 모델·지급 기준·금액표는 바꾸지 않았다. [51개 파일 정리 내역](../CLEANUP_20261201.md).

## 근거 자료

- [공식 일강수 복원 정책](official_daily_reconstruction.md)
- [IF·LOF·ECOD 연구 비교](lof_ecod_comparison.md)
- [기존 비교 시각화](visualizations.md)
- [공급자·데이터 복원 검토](PROVIDER_RECOVERY_REVIEW.md)

이 문서들의 과거 IF 수치·경로는 모델 선택과 데이터 처리의 이력이다. 현재 성능·보험료로 사용하지 않는다. 현재 수치와 실행 명령은 [Step07](../../code/step07/README.md)을 따른다. 연구 비교의 라이브러리는 `worker/code/step04/requirements-pooled.txt`, `worker/code/step04_comparison/requirements.txt`를 참조하며 최종 추론의 최소 NumPy 환경과 분리한다.

## Step01~04 정리 (2026-12-04)

실행·테스트·후속 단계의 import와 문서 참조를 확인한 뒤, 일회성 강수 점검기 `audit_prior_rain.py`, `audit_rain_training_rows.py`와 현재 정책으로 대체된 `TROUBLESHOOTING_NOTION.md`, Step03의 과거 20개 관측소 전용 `archive/weather_quantile_review.md`를 제거했다. 이전 내용은 Git 이력에 보존된다.

현재 강수 복원 규칙과 검증은 `prior_rain_reconstruction.py`, `validate_isolation_forest.py`, 관련 테스트 및 공식 일강수 복원 정책 문서를 따른다. 공급자 조회 근거, IF·LOF·ECOD 비교 코드·PDF, 원자료·정제자료·학습 자산은 보존한다. Step05 이후 파일은 변경하지 않는다.
