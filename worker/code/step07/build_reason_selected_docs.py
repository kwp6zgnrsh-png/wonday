"""Publish current reason-specific performance and annual group benefit explanations."""
from decimal import Decimal
import json
from pathlib import Path

from common import digest, read, write_csv
from price_ten_year_contracts import money

HERE=Path(__file__).resolve().parent
DOCS=HERE.parents[1]/'docs/step07'


def table(headers,rows):
    return '| '+' | '.join(headers)+' |\n| '+' | '.join(['---']*len(headers))+' |\n'+'\n'.join('| '+' | '.join(map(str,r))+' |' for r in rows)+'\n'


def percent(v): return '평가 불가' if v in ('',None) else f'{float(v)*100:.2f}%'
def f1(v): return '정의 안 됨' if v in ('',None) else f'{float(v):.4f}'


def run():
    result=DOCS/'reason_selected_results'
    verification=json.loads((result/'verification.json').read_text(encoding='utf8'))
    assert verification['status']=='passed'
    for name,h in verification['artifact_sha256'].items(): assert digest(result/name)==h
    report=json.loads((result/'run_report.json').read_text(encoding='utf8'))
    for path,h in report['sources'].items(): assert digest(HERE.parents[2]/path)==h
    metrics=read(result/'model_comparison.csv'); stages=read(result/'stage_metrics.csv')
    main=[r for r in metrics if r['period']=='validation' and r['reference']=='cause_specific_ordinal_proxy']
    groups=list(dict.fromkeys(r['work_group'] for r in main)); labels={r['work_group']:r['label'] for r in main}
    model_labels={'A_rain_only':'강수 단독','D_equal_three':'3개 동일비중 통합·학습 발동규모 보정',
        'B_unified':'가중 통합·AI 제외','B_selected':'사유별 분리·AI 제외',
        'C_unified_ECOD':'가중 통합·ECOD','C_selected_ECOD':'현재 사유별 분리·ECOD'}
    text='''# 보조 평가: 고용주 취소 사유별 ECOD 진단

정리일: 2026-12-03. 이 표는 사유별 보조 진단이며 [메인 전체 기상 위험 탐지 평가](MAIN_MODEL_EVALUATION.md)를 대체하지 않는다. 실제 지급은 **도농에서 고용주가 선택한 RAIN_WIND→R1, HEAT→R2 하나**다. 지급 시 R1·R2 중 큰 값을 고르지 않는다. 메인 평가에서 두 지수의 최고 단계를 사용하는 것과 구분한다.

## 평가에서 실제로 검증한 것

2024~2025년 공통 관측소·날짜 16,110개를 사유별로 각각 평가했다. 여섯 작업군×두 사유의 193,320행은 조건부 시나리오 행이며 실제 청구 193,320건이 아니다. 실제 고용취소 사유·손실 정답은 없다. 두 사유의 Precision·Recall·F1을 평균내거나 작업군 비율로 섞어 전체 상품 성능으로 표시하지 않는다.

R1 정답은 기존 강수·강풍 물리 위험 단계의 최고 단계다. R2 정답은 온열 단계만이다. R1 계산에서 온열을 정답이나 대체 지급 사유로 쓰지 않고, R2 계산에서 강수·강풍을 대체 사유로 쓰지 않는다. 원시 강도·노출시간 대리기준은 기존 `ordinal_reference.json`의 수치를 그대로 사용했다. 지급 경계나 위험 기준을 결과가 좋아지도록 바꾸지 않았다. 대리기준과 모델은 같은 외부 기상을 일부 공유하므로 실제 취소자료의 독립 검증과 다르다.

## 노지 수확 모델 비교

이진 지표는 해당 사유의 위험1단계 이상을 지급20% 이상으로 탐지했는지 비교한다. Macro-F1은 미발동/1/2/3단계의 exact F1 평균이며 정의되지 않는 단계 F1은 0으로 처리했다. 기존 수치를 새 지표에 섞지 않는다.

'''
    for target in ['R1','R2']:
        part=[r for r in main if r['work_group']=='OPEN_FIELD_HARVEST' and r['target_index']==target]
        text+=f'### {target}: '+('강수·강풍' if target=='R1' else '온열')+'\n\n'
        text+=table(['모델','Precision','Recall','이진 F1','4단계 Macro-F1'],
            [[model_labels[r['model']],percent(r['precision']),percent(r['recall']),f1(r['f1']),f1(r['macro_grade_f1'])] for r in part])+'\n'
    text+='''강수 단독은 온열 입력과 온열 지급 기능이 없어 R2에서는 미발동 기준모델로만 표시했다. 통합 연구 비교 모델은 원래 정의대로 세 기상 요소를 소비한다. 실제 운영 추론은 `C_selected_ECOD`이며 선택된 사유의 ECOD 계산기 하나만 실행한다. 비교 모델의 경계가 달라 구조·AI만의 인과효과를 증명한 비교가 아니다. 동일비중 통합 경계는 2016~2023년 학습 표본만으로 발동규모를 맞춘 고정 경계다.

## 현재 모델의 6개 작업군 성능

'''
    rows=[]
    for g in groups:
        pair=[next(r for r in main if r['work_group']==g and r['model']=='C_selected_ECOD' and r['target_index']==t) for t in ['R1','R2']]
        rows.append([labels[g],*[v for r in pair for v in [percent(r['precision']),percent(r['recall']),f1(r['f1'])]]])
    text+=table(['작업군','R1 Precision','R1 Recall','R1 F1','R2 Precision','R2 Recall','R2 F1'],rows)
    text+='\nR1 위험일은 477개, R2 위험일은 1,193개다. 두 위험이 겹치는 날이 있어 단순 합산한 수를 독립 관측 수로 쓰지 않는다. R2 가중치는 여섯 군이 같아서 이 외부 기상 기준 성능도 같다. 시설의 외부 기상 Recall 감소를 실제 시설 취소에 대한 정확도 향상으로 해석할 수 없다.\n\n## 단계별 Recall\n\n'
    rows=[]
    for g in groups:
        for t in ['R1','R2']:
            part=[next(r for r in stages if r['period']=='validation' and r['work_group']==g and r['target_index']==t and r['model']=='C_selected_ECOD' and r['minimum_stage']==str(k)) for k in [1,2,3]]
            rows.append([labels[g],t,*[percent(r['recall']) for r in part]])
    text+=table(['작업군','선택 사유 지수','1단계 이상','2단계 이상','3단계'],rows)
    text+='''
노지 수확 R1의 최고 위험은 13개 중 11개를 70% 단계로 배정했다. 표본이 작다. **R2 최고 위험 단계의 양성은 0개여서 최고 폭염 탐지 성능을 평가할 수 없다.** 이를 Recall 100% 또는 안전하다고 쓰지 않는다. R2 2단계 이상은 218개 중 34개를 40% 이상으로 배정했다.

## 실제 경보와의 일치

R1은 확보된 호우경보만 비교하며 **강풍경보까지 포함한 R1 경보 성능이 아니다.** R2는 폭염경보와 비교한다. 경보가 작업창과 1분 이상 겹치면 양성이다. 경보 유무는 실제 작업 취소 정답과 다르다.

'''
    warnings=[r for r in metrics if r['period']=='validation' and r['model']=='C_selected_ECOD' and r['reference']!='cause_specific_ordinal_proxy']
    text+=table(['작업군','지수','경보 기준','Precision','Recall','F1'],[[r['label'],r['target_index'],'호우경보만' if r['target_index']=='R1' else '폭염경보',percent(r['precision']),percent(r['recall']),f1(r['f1'])] for r in warnings])
    text+='''
## 현재 판단

- **계산 구현:** 사유 필수·타깃 불일치 거부·선택 ECOD 하나만 실행·선택 자료 결측 시 대기·미선택 자료 결측 허용을 검증했다. 학습 분포·가중치·지급 경계·20/40/70%를 바꾸지 않았다.
- **성능:** 높은 Precision과 낮은 Recall의 보수적 보장이다. 노지 수확 R1의 이진 F1/Recall은 강수 단독보다 낮다. 모든 비교에서 우수하다고 결론낼 수 없다. AI를 추가한 사유별 모델은 같은 사유별 AI 제외 모델보다 이 표의 성능이 개선되었지만, 전체 우월성이나 미래 보장을 증명하지 않는다.
- **표본:** 2024~2025년은 이미 여러 번 확인한 기간이다. 미사용 최종 테스트가 아니다. 실제 취소자료 없이 시설 취소의 적정 탐지나 전체 상품의 실손 보장 성능을 확정하지 않는다.
- **가격:** 통합 연 139,000원은 28개 작목 추정 비중과 기상 상한 참고로 계산한 제안가다. 실제 사유별 취소 빈도로 보정한 확정 보험료가 아니다.

## 재현

```powershell
python worker/code/step07/evaluate_reason_selected.py --output-dir output/reason_eval_new
python worker/code/step07/verify_reason_selected.py --result-dir output/reason_eval_new
```

검증된 결과를 문서 폴더에 반영하려면 두 번째 명령에 `--publish-dir worker/docs/step07/reason_selected_results`를 추가하고 `python worker/code/step07/build_reason_selected_docs.py`를 실행한다. 새 실행마다 빈 출력 폴더를 사용한다.

[모델 비교 CSV](reason_selected_results/model_comparison.csv) · [단계별 CSV](reason_selected_results/stage_metrics.csv) · [실행된 평가 노트북](reason_selected_results/evaluation_report.ipynb) · [검증 결과](reason_selected_results/verification.json) · [모델·정책·입력 해시 및 한계](reason_selected_results/run_report.json)
'''
    (DOCS/'REASON_SELECTED_EVALUATION.md').write_text(text,encoding='utf8',newline='\n')
    annual=read(DOCS/'annual_results/annual_pricing_summary.csv')
    shares={r['work_group']:Decimal(r['estimated_share']) for r in read(DOCS/'public_mix_results/estimated_work_mix.csv')}
    quote=next(r for r in read(DOCS/'public_mix_results/unified_pricing.csv') if r['scenario']=='WEATHER_UPPER_REFERENCE')
    benefits=[]
    for g in groups:
        values={s:next(r for r in annual if r['work_group']==g and r['scenario']==s) for s in ['R1_ONLY','R2_ONLY','WEATHER_UPPER_REFERENCE']}
        mean=Decimal(values['WEATHER_UPPER_REFERENCE']['mean_potential_payout_unrounded'])
        benefits.append(dict(work_group=g,label=labels[g],assumed_annual_workdays=240,
            r1_scenario_mean_krw=int(values['R1_ONLY']['mean_potential_payout_krw']),
            r1_scenario_max_krw=int(values['R1_ONLY']['max_potential_payout_krw']),
            r2_scenario_mean_krw=int(values['R2_ONLY']['mean_potential_payout_krw']),
            r2_scenario_max_krw=int(values['R2_ONLY']['max_potential_payout_krw']),
            weather_upper_mean_krw=int(values['WEATHER_UPPER_REFERENCE']['mean_potential_payout_krw']),
            weather_upper_max_krw=int(values['WEATHER_UPPER_REFERENCE']['max_potential_payout_krw']),
            estimated_work_mix_share=str(shares[g]),
            mixed_policy_mean_contribution_unrounded=str(mean*shares[g]),
            mixed_policy_mean_contribution_krw=money(mean*shares[g])))
    assert money(sum(Decimal(r['mixed_policy_mean_contribution_unrounded']) for r in benefits))==int(quote['annual_mean_potential_krw'])
    write_csv(DOCS/'public_mix_results/benefits_by_work_group.csv',benefits)
    text='''# 현재 통합 가입안의 작업군별 잠재 보험금

2026-12-02. **보험료는 하나로 통합하고, 보험금 판정은 그날 작업군과 고용주가 선택한 취소 사유에 따라 계산한다.** 강수·강풍은 R1만, 온열은 R2만 사용한다.

## 하루 지급액

보장기준액 142,300원 기준이다. 지급 경계는 모든 작업군 R1 61.1/66.4/73.0, R2 88.0/93.3/98.7이며 작업군별 차이는 점수 가중치와 발동 빈도에 반영한다. 두 사유가 모두 심해도 선택하지 않은 지수로 올리거나 두 보험금을 합산하지 않는다.

| 선택 지수 충족 단계 | 지급률 | 하루 계산액 |
| --- | ---: | ---: |
| 1단계 | 20% | 28,460원 |
| 2단계 | 40% | 56,920원 |
| 3단계 | 70% | 99,610원 |

적격 취소 확인이 추가로 필요하다. 취소 미확인 또는 선택 지수의 필수 기상자료 결측은 대기이며 0원 확정이 아니다.

## 같은 작업군으로 연 240일 일하는 비교 시나리오

기상 자료는 2020~2025년 12개 관측소의 완전한 72개 달력연도 계약이다. 매월 시간순 첫 유효일 20일, 총 240일로 맞췄다. 실제 개인의 등록 일정이 아니다. 평균은 연 합계의 평균이며 한 번 발동 시 지급액의 평균이 아니다. 실제 취소 사유 분포가 없어서 아래 R1/R2 시나리오를 나누었다.

'''
    text+=table(['작업군','전일 R1 가정 연 평균','전일 R1 가정 과거 최대','전일 R2 가정 연 평균','전일 R2 가정 과거 최대'],
        [[r['label'],*[f"{r[k]:,}원" for k in ['r1_scenario_mean_krw','r1_scenario_max_krw','r2_scenario_mean_krw','r2_scenario_max_krw']]] for r in benefits])
    text+='''
R1/R2 시나리오란 모든 예정일에 해당 사유가 선택되고 기상 발동일은 모두 적격 취소라고 가정한 비교다. 실제로 그만큼 취소된다는 뜻이 아니다. **시설·살포 R1의 관측 0원은 이 제한된 표본의 결과이며 미래 위험 0을 의미하지 않는다.** 실제 사유가 날씨와 연관될 수 있으므로 R1/R2 두 평균을 실제 보험금의 보장된 하한·상한으로 보지 않는다.

## 가격 산정에 사용한 보수적 날씨 상한 참고

각 날짜의 가상 R1/R2 지급액 중 큰 값을 가격 비교에만 사용했다. 이는 실제 지급에서 두 지수를 계산해 큰 값을 주는 규칙이 아니다. 같은 날짜·금액 기준으로 선택 사유 지급액을 넘지 않게 하는 상한 참고다. 아래 최대도 과거 해당 시나리오 최대이며 약관 한도나 미래 최대가 아니다.

'''
    text+=table(['작업군','연 평균 잠재 보험금','과거 연 최대 잠재 보험금'],[[r['label'],f"{r['weather_upper_mean_krw']:,}원",f"{r['weather_upper_max_krw']:,}원"] for r in benefits])
    text+='\n시설 3개 군이 같은 것은 현재 가중치와 외부 기상 입력이 같기 때문이다. R2 가중치는 여섯 작업군이 동일하다. 이 표가 시설 안의 온열 노출이나 실제 취소율 차이까지 검증했다는 뜻은 아니다.\n\n## 혼합 작업자 통합안과의 연결\n\n'
    text+=table(['작업군','28작목 추정 비중','혼합 연 평균 잠재금에 대한 기여'],[[r['label'],percent(r['estimated_work_mix_share']),f"{r['mixed_policy_mean_contribution_krw']:,}원"] for r in benefits])
    text+=f"\n반올림 전 기여액들을 합산한 뒤 원 단위 반올림하면 **{int(quote['annual_mean_potential_krw']):,}원**이다. 표시 행의 반올림 합계와 다를 수 있다. 이는 가상의 공통 작업 비중이며 개인별 작업일 배정 의무가 아니다. 통합 보험료는 **연 {int(quote['annual_sales_proposal_krw']):,}원**, 1~11회 매회 {int(quote['installments_1_to_11_krw']):,}원·마지막 {int(quote['installment_12_krw']):,}원이다. [비중·가격 산출 근거와 누락 작목](UNIFIED_PRICING_RESEARCH.md)을 함께 읽는다. 실제 판매 요율이 아니다.\n"
    text+='''
혼합 계약의 최대 보험금은 여섯 최대치의 평균이나 합계로 만들 수 없다. 개인의 날짜별 작업군·관측소·선택 사유 일정을 넣고 해당 계약창 전체를 계산해야 한다. 현재 개인 혼합 일정의 과거 최대는 확정하지 않았다.

## 시작월별 12개월 창 비교

아래 두 표는 같은 2020~2024년 시작×12개 관측소의 60개 계약씩이다. 1월 시작 표도 위 72개 달력연도 표와 표본이 다르다. 각 시작월 창은 겹치며 독립 표본이 아니다. 날씨 상한 참고이며 실제 취소 보험금 예측이 아니다. 시작월에 따라 연간 통합 보험료를 다르게 청구하지 않는다.

'''
    rolling=read(DOCS/'annual_results/annual_rolling_summary.csv')
    for field,title in [('observed_mean_potential_payout_krw','12개월 평균 잠재 보험금'),('observed_max_potential_payout_krw','12개월 과거 최대 잠재 보험금')]:
        text+=f'### {title}\n\n'
        text+=table(['시작월',*[labels[g] for g in groups]],[[f'{m}월',*[f"{int(next(r[field] for r in rolling if r['work_group']==g and r['start_month']==str(m) and r['scenario']=='WEATHER_UPPER_REFERENCE')):,}" for g in groups]] for m in range(1,13)])+'\n'
    text+='성능표는 23개 관측소의 2024~2025년 공통 16,110일, 금액표는 12개 관측소의 2020~2025년 완전 월 자료를 쓴다. 표본이 다르므로 성능표에 발동 사례가 있어도 금액표의 같은 작업군·사유가 0원일 수 있다.\n\n[작업군별 요약 CSV](public_mix_results/benefits_by_work_group.csv) · [연간 전체 시나리오](annual_results/annual_pricing_summary.csv) · [시작월별 원표](annual_results/annual_rolling_summary.csv) · [현재 사유별 성능](REASON_SELECTED_EVALUATION.md)\n'
    (DOCS/'EXPECTED_BENEFITS.md').write_text(text,encoding='utf8',newline='\n')
    print('Updated REASON_SELECTED_EVALUATION.md, EXPECTED_BENEFITS.md and benefits_by_work_group.csv')


if __name__=='__main__':run()
