# STEP07 최종 실행 코드

노션에 붙여넣을 정리본은 [Step06](../../docs/step06/NOTION.md)과 [Step07](../../docs/step07/NOTION.md)로 분리했다. `python worker/code/step07/export_notion_notes.py`로 최종 정책·금액·성능 집계에서 다시 만든다.

현재 기획·지급 기준·평가 해석은 [최종 보고서](../../docs/step07/FINAL_REPORT.md), 평균·최대 잠재 보험금과 판매 제안가의 동일 표본 비교는 [공통 관측기간 통합표](../../docs/step07/COMMON_COHORT_TABLES.md)를 기준으로 한다. Step05 점수·가중치는 그대로이고,6개 작업군 공통R1 경계61.1/66.4/73, R2 88/93.3/98.7, 지급20/40/70%다.

`python worker/code/step07/build_common_cohort_tables.py`는 2020~2025년 모든 달에 유효일 20개 이상을 확보한 12개 관측소를 고정한다. 월별 날짜가 빠른 유효일 20개로 60일 계약을 만들고 같은 계약들의 평균·최대·제안가를 계산한다. 실제 사전 등록 작업일정이나 완전한 달력 관측으로 주장하지 않는다. 11·12월 시작은 2026년 관측이 없어 2020~2024년 시작 계약만 비교한다.

보험료만 2016~2025년 전체로 재산출하려면 `python worker/code/step07/price_ten_year_contracts.py`를 실행한다. `pricing_assumptions.json`에 기획용 비용·할증 가정을 분리했다. 2024~2025년 성능평가 및 이전 금액표는 덮어쓰지 않는다. 결과 CSV 72개 행에 10년 잠재 보험금, 기존 부가분 20%만 적용한 금액, 판매 제안가, 이전 2년 금액, 연도 동일가중 민감도를 함께 저장한다. 실제 취소·사업비 검증을 마친 확정 판매 요율은 아니다.

[최대 잠재 보험금](../../docs/step07/MAXIMUM_BENEFITS.md)은 `python worker/code/step07/summarize_max_contract_benefits.py`로 산출한다. 매월 1~20일을 고정한 완전 관측 계약의 과거 최대와, 월별로 큰 지급일을 사후 선택한 참고 시나리오를 구분한다. 실제 지급 이력이 아니다.

## 실행

저장소 루트에서 Python3.10 이상으로 실행한다. 검증에 사용한 패키지 버전은 `requirements.txt`에 고정했다.

```powershell
python -m pip install -r worker/code/step07/requirements.txt
python worker/code/step06/build_payout_rules.py --shared-reference
python worker/code/step07/evaluate_final_design.py
python worker/code/step07/verify_final_design_evaluation.py
python -m unittest discover -s worker/code/step06 -p "test_*.py"
python -m unittest discover -s worker/code/step07 -p "test_*.py"
```

기본 출력은Git에서 제외되는`worker/data/gyeonggi_processed/step07/final_evaluation/`다. 기존 출력이 있으면 덮어쓰지 않는다. 재실행은새`--output-dir`을 정하고 검증기의`--result-dir`도 같은 경로로 지정한다.

집계·노트북을 출판 위치에 반영하려면:

```powershell
python worker/code/step07/verify_final_design_evaluation.py --publish-dir worker/docs/step07/results
python worker/code/step07/finalize_final_evaluation.py
```

## 구성

| 파일 | 역할 |
| --- | --- |
|`evaluate_final_design.py`|최종정책·단일·통합·분리·AI 모델 비교, 예상 지급액과 시작월별3개월 보험료 계산|
|`verify_final_design_evaluation.py`|입력 해시·저장 예측·지표·금액을 별도 대조하고 노트북 실행|
|`finalize_final_evaluation.py`|검증된 집계로 최종Markdown 보고서 생성|
|`common.py`|CSV·압축CSV·해시·가중합·스냅샷 검증 공통 함수|
|`comparison_rules.json`|기존 학습에서 고정한 비교 모델 경계|
|`ordinal_reference.json`, `ordinal_weather_reference.py`|점수·지급경계와 별개로 정의한 관측 강도·노출시간 기준|
|`reference/`|공개 기상 파생 입력의 압축 스냅샷·출처 해시·공식경보 근거|
|`build_inputs.py`|원본을 확보한 경우 입력 스냅샷을 재생성하는 도구|
|`fetch_official_warnings.py`, `reconstruct_warning_intervals.py`, `warning_alignment.py`|공식 통보문 수집·발효구간 복원·관측소 작업일 연결|
|`test_*.py`|입력 검증·관측 기준·경보 복원·지표 구분 검사|

기존 중간 설계·중복 보고서·지급 경계 탐색 코드는 최종 실행 경로에서 제거했다. Step06의 과거 채택 설정과 IF·ECOD 비교 도구는 기존 결과 재현용으로 보존하며 현재 설정과 구분한다.

## 입력을 다시 만드는 경우

스냅샷으로 최종 수치를 재현할 때 외부 원본이나 API 키는 필요 없다. 원본으로부터 재생성할 때만 다음 입력이 필요하다.

```powershell
python worker/code/step07/build_inputs.py --components <물리점수.csv> --if-scores <IF점수.csv> --raw-components <원본구성점수.csv> --model-dir <IF모델폴더> --exposure <독립관측특성.csv> --warning-alignment <경보작업일.csv> --output-dir <새입력폴더>
```

IF 모델·점수의 기존manifest와 해시를 검사하고 학습 종료일2023년12월31일을 확인한다.74215개 공통 유효 학습·평가 관측소일만 포함하며 학습58105개, 평가16110개다. 입력을 갱신하면 새 버전·해시로 결과도 다시 검증해야 한다. 공식 경보 수집·구간 복원 도구의 인자는 각 스크립트의`--help`를 참고한다.

## 해석

금액표의 6개 작업군은 60일 전부 한 작업군으로 일하는 각각의 시나리오다. 여러 작업을 하는 개인은 날짜별 작업군·지역·시간·일급으로 별도 산정해야 하며 6개 보험료나 최대 보험금을 더하지 않는다. 한 계약의 고정비는 한 번만 반영하는 설계가 필요하다. 현재 스크립트는 혼합 일정 자동 견적이나 운영 상품 반영을 제공하지 않는다.

공통 외부 기상위험Recall은 시설의 실제 작업 취소Recall이 아니다. 보장 범위를 반영하면서 공통 지표가 낮아질 수 있으나, 낮은Recall 자체를 목표로 최적화한 모델이 아니다. 실제 취소·임금손실 자료가 없어 필요한 보장 누락과 적절한 위험 제외를 확정하지 않는다. 보험료는월20작업일·3개월60일·기상 발동시 모두 지급·부가분20% 가정의 예시다. 운영 상품·기존 계약·지급 API에는 자동 적용하지 않는다.
