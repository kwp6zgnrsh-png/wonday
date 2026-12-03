"""Write the final ECOD report from verified aggregates, without stale IF numbers."""
import json
from pathlib import Path
from common import read
from ecod_inference import ALGORITHM


def table(headers,rows):
    return '| '+' | '.join(headers)+' |\n| '+' | '.join(['---']*len(headers))+' |\n'+'\n'.join('| '+' | '.join(map(str,r))+' |' for r in rows)


def pct(value):return '—' if value in ('',None) else f'{float(value)*100:.2f}%'
def score(value):return '—' if value in ('',None) else f'{float(value):.4f}'


def run():
    docs=Path(__file__).resolve().parents[2]/'docs/step07';data=docs/'results'
    check=json.loads((data/'verification.json').read_text(encoding='utf-8'))
    report=json.loads((data/'run_report.json').read_text(encoding='utf-8'))
    assert check['status']=='passed' and report['algorithm']==ALGORITHM
    metrics=read(data/'model_comparison.csv');stages=read(data/'stage_metrics.csv')
    money=read(data/'common_cohort_contract_tables.csv')
    groups=report['work_groups'];labels={r['work_group']:r['label'] for r in money}
    names=report['models'];models=[m for m in names if m!='D_equal_three_fixed_cut']
    def metric(g,m,ref='ordinal_weather_proxy'):
        return next(r for r in metrics if r['work_group']==g and r['model']==m and r['period']=='validation' and r['reference']==ref)
    def stage(g,k):
        return next(r for r in stages if r['work_group']==g and r['model']=='C_split_ECOD' and r['period']=='validation' and r['minimum_stage']==str(k))
    model_table=table(['모델','Precision','Recall','이진 F1','4단계 Macro-F1'],
        [[names[m],pct(metric(groups[0],m)['precision']),pct(metric(groups[0],m)['recall']),score(metric(groups[0],m)['f1']),score(metric(groups[0],m)['macro_grade_f1'])] for m in models])
    group_table=table(['작업군','Precision','Recall','이진 F1','4단계 Macro-F1'],
        [[labels[g],pct(metric(g,'C_split_ECOD')['precision']),pct(metric(g,'C_split_ECOD')['recall']),score(metric(g,'C_split_ECOD')['f1']),score(metric(g,'C_split_ECOD')['macro_grade_f1'])] for g in groups])
    all_f1=table(['작업군']+[names[m] for m in models],[[labels[g]]+[score(metric(g,m)['f1']) for m in models] for g in groups])
    stage_table=table(['작업군','1단계 이상 Recall','2단계 이상 Recall','3단계 Recall','70% 발동 건수'],
        [[labels[g],pct(stage(g,1)['recall']),pct(stage(g,2)['recall']),pct(stage(g,3)['recall']),stage(g,3)['predicted_positive_days']] for g in groups])
    warning_table=table(['모델','경보 일치 Precision','경보 Recall','경보 일치 F1'],
        [[names[m],pct(metric(groups[0],m,'actual_heat_or_rain_warning')['precision']),pct(metric(groups[0],m,'actual_heat_or_rain_warning')['recall']),score(metric(groups[0],m,'actual_heat_or_rain_warning')['f1'])] for m in models])
    warning_groups=table(['작업군','경보 일치 Precision','경보 Recall','경보 일치 F1'],
        [[labels[g],pct(metric(g,'C_split_ECOD','actual_heat_or_rain_warning')['precision']),pct(metric(g,'C_split_ECOD','actual_heat_or_rain_warning')['recall']),score(metric(g,'C_split_ECOD','actual_heat_or_rain_warning')['f1'])] for g in groups])
    current=metric(groups[0],'C_split_ECOD')
    text='''# Step07. ECOD 최종 성능·보험금·보험료

정리일: 2026-12-01. 최종 AI1·AI2는 ECOD다. 앞선 IF 결과는 현재 결과로 사용하지 않는다. Step05 물리점수·plan2 가중치, R1 61.1/66.4/73, R2 88/93.3/98.7, 지급률 20/40/70%, 시설 k=1.0을 유지하고 AI 점수만 ECOD로 교체했다. 모델명을 바꾼 것이 아니라 동결 ECOD 기준에서 점수를 재계산했다.

## 1. 모델과 데이터 출처

저장소의 FrozenECOD(학습 동결형 ECOD)를 사용한다. 2016~2023년 학습으로 고정한 꼬리 경험분포·왜도 방향·이상점수 백분위 기준을 사용하며, 새 관측값은 이 분포를 갱신하지 않는다. 검증자료를 함께 넣어 CDF를 다시 계산하는 transductive PyOD 방식과 구분한다. AI1 학습은 58,654행, AI2는 63,584행이다.

| 구분 | 기간·표본 |
| --- | --- |
| 기존 ECOD 학습 | 2016~2023년. 기존 동결 학습 기준 복원, 재학습하지 않음 |
| 성능 비교 | 2024~2025년, 동일 23개 관측소·날짜 16,110개 |
| 전체 보관 입력 | 2016~2025년 공통 유효 74,215개. 기존 날짜·물리점수·위험 라벨 유지 |
| 현재 금액 통합표 | 2020~2025년 공통 12개 관측소. 월 20일·3개월 60일의 동일 계약 표본 |

실제 취소·임금 손실 라벨은 없다. 이미 탐색한 2024~2025년 자료를 재사용하므로 미사용 최종 검증으로 주장하지 않는다. 현재 모델과 기존 IF의 결과를 섞지 않도록 입력 manifest에서 ECOD 알고리즘·학습 기준 해시를 검사한다.

## 2. 비교 모델과 평가 기준

강수 단독, 강수·강풍·온열 동일비중 통합, 기존 가중 통합, R1·R2 분리 및 ECOD 추가 모델을 비교했다. 기존 비교 모델의 숫자 경계도 유지했다. AI 통합 비교 모델의 경계는 새 ECOD 최적 경계로 재보정한 것이 아니다. 동일비중 통합의 학습 참조 발동 규모 보정도 같은 물리입력에서 재현했다. 검증 정답으로 최적 경계를 탐색하지 않았다.

Precision은 발동일 중 위험 기준에 부합한 비율, Recall은 위험 기준일 중 발동한 비율, 이진 F1은 둘의 조화평균이다. 단계별 평가는 위험 1/2/3단계에 지급 20/40/70% 이상을 배정했는지 본다. 4단계 Macro-F1은 미발동·1·2·3단계 각각의 exact F1 평균이며 이진 F1과 다르다.

관측 위험 단계는 강도·지속시간의 대리기준이다. 온열은 체감 33℃60분/35℃60분/38℃10분, 강풍은 일반 육상 14m/s10분/14m/s60분/21m/s10분(산지는17/24m/s), 강수는 3시간30/60/90mm이며 1단계에 작업 강수10mm·강수120분 대안도 포함한다. 최고 위험군을 정답 단계로 사용한다. 위험·지급 단계 대응은 연구 가정이며 모델과 물리 입력을 일부 공유하므로 통계적으로 완전히 독립된 외부검증은 아니다.

실제 경보 평가는 폭염 또는 호우경보 활성시간이 08~17시 작업창과 1분 이상 겹친 날을 양성으로 사용한다. 경보도 실제 취소 정답과 같지 않고 경보 없는 발동이 곧 과잉 지급이라는 뜻도 아니다.

## 3. 노지 수확: 관측 위험일 기준 모델 비교

'''+model_table+f'''

최종 수확 모델은 위험 기준일 {current['reference_positive_days']}개 중 {current['tp']}개를 탐지했고 발동 {current['trigger_days']}개 중 {current['fp']}개가 기준 음성이었다. 이진 F1 {score(current['f1'])}과 Macro-F1 {score(current['macro_grade_f1'])}을 구분한다. 높은 Precision만으로 보장 범위가 충분하다고 해석하지 않는다.

## 4. ECOD 최종 모델: 6개 작업군 성능

'''+group_table+'''

시설도 동일한 외부 기상 위험 기준으로 비교했다. 실제 시설 취소가 작아 적절히 제외한 것인지 필요한 보장을 놓친 것인지는 실제 취소자료가 있어야 구분한다. 낮은 Recall 자체를 목표로 최적화하지 않았다. Precision 100%도 실제 지급 적정성 100%를 의미하지 않는다.

### 작업군별 모델 이진 F1

'''+all_f1+'''

모든 작업군에서 현재 모델이 모든 비교 모델보다 우수하다고 주장하지 않는다. 서로 다른 경계·발동 규모를 사용하므로 구조나 AI만의 인과효과로 단정하지 않는다.

## 5. 단계별 성능

'''+stage_table+'''

최고 단계는 전체 13개로 표본이 작다. 단계별 Recall과 경보 Recall을 혼용하지 않는다. 70% 발동 건수는 실제 수령 건수가 아닌 기상조건 발동 관측소·날짜 수다.

## 6. 실제 폭염·호우경보와의 일치

'''+warning_table+'''

### 최종 ECOD 모델: 작업군별 경보 일치

'''+warning_groups+'''

## 7. 평균·최대 잠재 보험금과 판매 제안가

'''
    cohort=(docs/'COMMON_COHORT_TABLES.md').read_text(encoding='utf-8')
    # Keep the current complete, generated tables and their exact cohort caveats.
    body=cohort.split('## 왜 이전 최대표의 계약 사례가 제외됐는가',1)[1].split('## 파일과 재현',1)[0]
    text+='### 표본 변경의 이유\n'+body
    text+='''
## 8. 새 기상자료 입력과 자동 계산 범위

새 날짜의 전처리된 기상 특성으로 ECOD AI1·AI2, R1·R2, 잠재 지급률 및 취소 확인 상태에 따른 지급 판단을 계산할 수 있다. 학습 CDF·왜도·백분위 기준은 입력 배치나 새 날짜로 변경되지 않는다.

입력에는 관측소·날짜·작업창, 기존 Step03 방식의 S_W·S_H, 작업 강수·직전24시간 강수·강풍·강수/강풍 지속시간·최고기온·평균습도·온열 지속시간과 강수 최고점 플래그가 필요하다. S_R은 보관된 관측소별 학습 강수 기준으로 다시 계산한다. 원시 기상 한 행만 넣으면 되는 입력은 아니며 10분 자료·직전24시간 자료 집계와 품질 검사가 먼저 필요하다.

취소 미확인은 확인 대기, 필요한 점수 결측·품질 보류는 정상 0점으로 채우지 않고 확인 대기로 처리한다. 취소가 없으면 지급하지 않는다. 현재 자동 계산은 지수·지급 판단 CLI이며 실시간 수집·운영 상품 등록·개인별 혼합 일정 자동 견적·실제 송금까지 구현한 것은 아니다. 고정된 08~17시와 등록 관측소의 강수 학습 기준을 사용하며 새로운 관측소·작업창은 별도 검증이 필요하다.

## 9. 결론과 한계

현재 기준은 ECOD이며 앞선 IF 수치는 대체됐다. 지급 경계·지급률·작업군 가중치·평가 정답·표본 조건은 유지했다. 실제 취소·임금 손실 보장 적정성과 판매 요율은 미검증이다. 계산 재현성·새 입력의 동결 모델 사용을 확인한 것이 실제 취소 예측의 정확성을 보장하는 것은 아니다.

## 실행 및 파일

```powershell
python worker/code/step07/build_inputs.py
python worker/code/step07/evaluate_final_design.py --output-dir <새결과폴더>
python worker/code/step07/verify_final_design_evaluation.py --result-dir <새결과폴더> --publish-dir worker/docs/step07/results
python worker/code/step07/price_ten_year_contracts.py
python worker/code/step07/build_common_cohort_tables.py
python worker/code/step07/summarize_max_contract_benefits.py
python worker/code/step07/finalize_final_evaluation.py
python worker/code/step07/export_notion_notes.py
```

새 기상 특성: `python worker/code/step07/score_ecod_weather.py --features <기상특성.csv> --output <새결과.csv> --work-group OPEN_FIELD_HARVEST --cancellation unknown --cancellation-reason HEAT`

[모델 비교](results/model_comparison.csv), [단계별 성능](results/stage_metrics.csv), [평균·최대·보험료](results/common_cohort_contract_tables.csv), [평가 노트북](results/evaluation_report.ipynb), [현재 표본 설명](COMMON_COHORT_TABLES.md), [새 입력 안내](NEW_WEATHER_INPUT.md), [노션 복사용](NOTION.md).
'''
    if (docs/'ANNUAL_PRICING.md').exists():
        text='> **2026-12-02 기획 변경:** 현재 가입기간은 1년·연간 고정 요율 제안으로 전환했습니다. 아래 3개월 수치는 과거 비교/재현용입니다. [연간 전환안과 새 금액표](ANNUAL_PRICING.md)를 따르세요.\n\n'+text
    if (docs/'REASON_SELECTED_EVALUATION.md').exists():
        text='> **메인 성능은 전체 위험 탐지, 실제 지급은 사유 선택입니다.** [메인 평가](MAIN_MODEL_EVALUATION.md)·[사유별 보조 진단](REASON_SELECTED_EVALUATION.md)·[현재 보험금](EXPECTED_BENEFITS.md)을 따르세요. 아래 메인 지표는 유지하며 3개월 금액은 과거 연구입니다.\n\n'+text
    (docs/'FINAL_REPORT.md').write_text(text,encoding='utf-8',newline='\n')
    print('ECOD final report generated from verified metrics and aligned financial tables.')


if __name__=='__main__':run()
