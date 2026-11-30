# IF·ECOD 최신 지급표 동일조건 비교

기존 초기 비교(AI 15%, 일급 12만원, 공통 60/75/90점)는 이 버전으로 대체합니다.

## 고정 조건

- 지수 2안: AI 10%, R2 온열 90% + AI2 10%.
- R1 강수/강풍/AI: 수확 63.5/26.5/10, 정식 52.9/37.1/10, 노지 살포 31.8/58.2/10, 시설 26.5/63.5/10.
- R1 경계: 수확 61.1/66.4/73, 정식 54.4/58.9/64.2, 노지 살포 41.5/44.4/48, 시설 38.5/41.1/44.1.
- R2 경계: 90/93.3/98.7. 경계 이상부터 해당 단계 적용.
- 일급 142,300원, 지급률 30/60/90%, 지급액 42,690/85,380/128,070원.
- 월 15일, 6개 작업군 동일 비중. 3/6/12개월 × 시작월 12개 × 취소 가정 25/50/75/100% = 144개 시나리오.
- 보험료: 예상 지급액 × 1.2 ÷ 0.85, 1,000원 단위 올림.

## 실행

프로젝트 루트에서 필요한 패키지를 설치한 Python으로 실행합니다.

```powershell
python -m pip install -r worker/code/insurance_payout/requirements.txt
python worker/code/insurance_payout/build_if_payout.py
```

실행기 또는 Python 지정도 가능합니다.

```powershell
& ./worker/code/insurance_payout/run.ps1 -Python "C:/경로/python.exe"
```

PDF가 필요 없으면 `--skip-pdf`로 표준 라이브러리만 사용하여 CSV·JSON을 생성할 수 있습니다. PDF는 Windows 맑은 고딕 폰트를 사용합니다.

## 입력·출력

기본 입력:
- `worker/data/gyeonggi_processed/step04/recovered_daily_20261125/weather_ai_scores.csv`
- `worker/data/gyeonggi_processed/insurance_payout_inputs/composite_ecod_recalculated_wide.csv`

기본 출력: `worker/data/gyeonggi_processed/insurance_payout/IF_latest`

`--if-scores`, `--comparison`, `--output-dir`로 경로를 변경할 수 있습니다. 입력 데이터는 저장소 제외 규칙에 따라 깃에 포함하지 않습니다. 새 환경에서는 두 CSV를 별도로 준비해야 합니다. 경로는 코드 위치에서 찾으므로 작업 디렉터리와 무관합니다. 출력은 같은 이름으로 갱신됩니다.

출력: 동일 행의 일별 점수·단계·금액, 지수별 빈도, 월별 평균, 144개 기간별 비교, 입력 해시·설정·검증 결과, PDF.

## 비교 해석

저장된 IF AI 점수를 재사용하며 재학습하지 않습니다. 기상 S값은 ECOD 비교 입력을 그대로 사용합니다. ECOD 경계도 고정하므로 모델 교체 효과를 비교하며 IF에 맞는 최적 경계를 찾는 실험은 아닙니다.

2024~2025년 양 모델의 두 지수가 모두 유효한 같은 관측소·작업일을 사용합니다. 결측을 0점으로 채우지 않습니다. 산출된 공통 유효 행은 작업군당 16,110개입니다. 시설은 비교 시나리오입니다.

실제 접수에서는 취소 사유로 지수 하나를 적용합니다. 보험료 시나리오는 취소 사유 자료가 없어 단독 발동일은 해당 사유, 동시 발동일은 사유 50:50으로 가정합니다. 이는 실제 지급시 평균액을 쓰는 규칙이 아닙니다. 월별 기상 평균을 연결한 계절 시나리오이며 실제 연속 계약이나 관측된 보험 사고가 아닙니다.

## 검증

```powershell
python -m unittest discover -s worker/code/insurance_payout -p "test_*.py" -v
```

`--reference-premiums 기존ECOD_144개.csv`를 지정하면 기존 ECOD의 예상 지급액·올림 보험료 144개가 재현되는지 검사합니다. 기본 실행에서도 단계별 건수 합계와 시나리오 개수를 검사합니다. 이번 실행에서 원본 ECOD 144개가 모두 일치했습니다.

`worker/docs/insurance_payout/latest_comparison/`에 입력 원자료를 제외한 집계 CSV·검증 결과·비교 PDF를 제공합니다.
