# STEP07 최종 실행 코드

현재 기획·지급 기준·시작월별 예상 보험금과 보험료·평가 해석은 [최종 보고서](../../docs/step07/FINAL_REPORT.md) 하나를 기준으로 한다. Step05 점수·가중치는 그대로이고,6개 작업군 공통R1 경계61.1/66.4/73, R2 88/93.3/98.7, 지급20/40/70%다.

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

공통 외부 기상위험Recall은 시설의 실제 작업 취소Recall이 아니다. 보장 범위를 반영하면서 공통 지표가 낮아질 수 있으나, 낮은Recall 자체를 목표로 최적화한 모델이 아니다. 실제 취소·임금손실 자료가 없어 필요한 보장 누락과 적절한 위험 제외를 확정하지 않는다. 보험료는월20작업일·3개월60일·기상 발동시 모두 지급·부가분20% 가정의 예시다. 운영 상품·기존 계약·지급 API에는 자동 적용하지 않는다.
