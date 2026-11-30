# IF·ECOD 최신 지급표 동일조건 비교

이 문서와 `build_if_payout.py`는 아래 과거30/60/90%·작업군별 경계 비교를 재현한다. 현재 공통 경계·온열88점·20/40/70%의 시작월별3개월 계산은 `worker/code/step06/build_payout_rules.py --shared-reference` 및 `worker/code/step07/evaluate_final_design.py`를 사용한다. 과거 스크립트의 하드코딩된 `CUTS`를 새 정책으로 오인하지 않는다. 현재 설명과 재현 명령은 `worker/docs/step07/FINAL_REPORT.md`에 있다.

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

비교 CSV·검증 결과·PDF는 실행 후 기본 출력 폴더에서 확인합니다. 데이터 기반 산출물은 이 커밋에 포함하지 않습니다.


## 기존 조건과 비용 조정 조건을 함께 계산

매 실행의 144개 시나리오 각각에 두 조건의 보험료를 함께 저장합니다. IF와 ECOD 모두 적용합니다.

| 구분 | 위험 할증 | 사업비율 | 계산식 |
| --- | ---: | ---: | --- |
| 기존 기본값 | 20% | 15% | 기대 보험금 × 1.20 ÷ 0.85 |
| 비용 조정 초기 기본값 | 15% | 10% | 기대 보험금 × 1.15 ÷ 0.90 |

**비용 조정의 15%·10%는 초기 기본값이며 고정된 운영 요율이 아닙니다. 실제 운영하면서 관측된 손해율·사업비 등 비용 자료를 검토하여 비율을 변경하고 다시 계산할 수 있습니다.**

모든 비율은 소수로 입력합니다(15%는 `0.15`). 위험 할증은 0 이상, 사업비율은 0 이상 1 미만의 유한한 값이어야 합니다. 비용 조정값이 항상 기존보다 낮아야 한다는 제한은 없습니다.

```powershell
# 비용 조정값을 위험 할증 18%, 사업비율 12%로 변경
python worker/code/insurance_payout/build_if_payout.py --adjusted-risk-loading 0.18 --adjusted-expense-ratio 0.12

# 기존 조건도 실행 옵션으로 변경 가능
python worker/code/insurance_payout/build_if_payout.py --base-risk-loading 0.22 --base-expense-ratio 0.16 --adjusted-risk-loading 0.18 --adjusted-expense-ratio 0.12

# PowerShell 실행기에서도 동일하게 지정
& ./worker/code/insurance_payout/run.ps1 -Python "C:/경로/python.exe" -AdjustedRiskLoading 0.18 -AdjustedExpenseRatio 0.12
```

`premium_comparison_144.csv`의 `IF_premium_*`, `ECOD_premium_*`는 기존 조건이며 `IF_adjusted_premium_*`, `ECOD_adjusted_premium_*`는 조정 조건입니다. `raw`는 올림 전, `ceil1000`은 1,000원 단위 올림 후 보험료입니다. PDF에도 두 조건을 함께 표시합니다.

보험금 지급 기준·지급률과 기대 보험금은 비용 비율 변경의 영향을 받지 않습니다. 실제 적용한 두 조건의 비율은 실행별 `run_report.json`의 `cost_conditions`에 기록합니다. 다른 비율의 결과를 보존하려면 `--output-dir`를 새 폴더로 지정하세요.

이 기능은 계산 설정 변경 및 재산출 기능입니다. 운영 서버나 이미 체결된 계약의 보험료를 자동 변경하지 않습니다. 실제 운영 반영 시 적용 시점·대상 계약과 설정 이력을 별도로 관리해야 합니다.

`--reference-premiums`는 기존 조건을 원본 ECOD 보험료와 비교합니다. 기존 비율을 원본과 다르게 설정했다면 해당 회귀 검사는 일치하지 않을 수 있습니다.
