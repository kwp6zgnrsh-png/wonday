# IF 지급기준표 계산

프로젝트 루트에서 실행:

```powershell
powershell -ExecutionPolicy Bypass -File worker/code/insurance_payout/run.ps1
```

어느 폴더에서든 실행:

```powershell
& "C:/Users/user/wonday/worker/code/insurance_payout/run.ps1"
```

실행기는 기존 STEP04 가상환경, 기본 Python, 설치된 Codex Python 중 필요한 패키지가 있는 환경을 선택합니다. 자동 설치는 하지 않습니다.

직접 실행하려면 `python -m pip install -r worker/code/insurance_payout/requirements.txt` 후 `python worker/code/insurance_payout/build_if_payout.py`를 실행합니다.

## 입력과 출력

- IF 입력: `worker/data/gyeonggi_processed/step04/recovered_daily_20261125/weather_ai_scores.csv`
- 비교 입력: `worker/data/gyeonggi_processed/insurance_payout_inputs/composite_ecod_recalculated_wide.csv`
- 출력: `worker/data/gyeonggi_processed/insurance_payout/IF`
- 기본 출력에 같은 이름의 결과가 있으면 갱신합니다. 별도 실행 결과는 `run.ps1 -OutputDir 경로`로 지정합니다.
- Python 옵션: `--if-scores`, `--comparison`, `--output-dir`. 작업 디렉터리와 무관하게 코드 위치에서 프로젝트 루트를 찾습니다.

## 처리 범위

기존 IF 점수를 재사용하여 STEP05 가중치 3안, 지급표 A/B/C, 동일 유효 행 ECOD 비교, 학습기간 분위수별 개별 경계를 계산합니다. CSV, 입력 해시·모델 ID를 포함한 JSON, 3쪽 PDF와 미리보기 PNG를 생성합니다. IF 재학습은 하지 않습니다.

비교 입력은 기존 ECOD 분석 산출물의 스냅샷입니다. 공정한 비교를 위해 여기의 재보정된 S_R/S_W/S_H와 동일 가중치를 사용합니다. 따라서 이 파일이 필요합니다. 새 기상자료로 갱신하려면 두 입력을 같은 관측소·날짜·작업시간·산지 여부로 다시 만들어야 합니다.

노지 살포 1안은 ECOD 비교용 30/55/15이며 초기 IF의 25/60/15는 별도 열에 보존합니다. 시설은 비교 시나리오입니다. 2016~2023년 학습분포로 개별 경계를 정하고 2024~2025년을 평가합니다. 결측은 0점으로 채우지 않습니다. 지급액은 일급 12만원, 발동일의 적격 취소를 가정한 비교값이며 확정 보험료가 아닙니다.

PDF에는 Windows 맑은 고딕 폰트를 사용합니다.

## 새 환경에서 실행하기

입력 데이터는 저장소의 `/worker/data/` 제외 규칙에 따라 이 커밋에 포함하지 않습니다. 위 두 CSV를 안내된 위치에 준비하거나 `--if-scores`와 `--comparison`으로 지정해야 합니다. 코드만 내려받은 새 환경에서는 입력 준비가 필요합니다.

실행기에서 환경을 찾지 못하면 필요한 패키지가 설치된 Python을 직접 지정하세요.

```powershell
& ./worker/code/insurance_payout/run.ps1 -Python "C:/경로/python.exe"
```
