"""Illustrative underwriting margin, not ROI on unknown capital or observed claims."""
from decimal import Decimal, ROUND_HALF_UP
import json
from pathlib import Path

from common import read, digest, write_csv

HERE=Path(__file__).resolve().parent
DOCS=HERE.parents[1]/'docs/step07'


def money(x):return int(x.quantize(Decimal('1'),rounding=ROUND_HALF_UP))


def underwriting(premium,loss,expense_ratio,fixed_expense):
    p,l,e,f=map(Decimal,map(str,[premium,loss,expense_ratio,fixed_expense]))
    if not all(v.is_finite() for v in [p,l,e,f]) or p<=0 or l<0 or not 0<=e<1 or f<0:
        raise ValueError('Expected positive premium, nonnegative costs, finite expense ratio in [0,1)')
    expenses=p*e+f
    profit=p-l-expenses
    return dict(annual_premium_krw=money(p),assumed_claim_cost_krw=money(l),assumed_expenses_krw=money(expenses),
        expected_underwriting_profit_krw=money(profit),profit_unrounded=str(profit),
        loss_ratio=str(l/p),expense_ratio_including_fixed=str(expenses/p),combined_cost_ratio=str((l+expenses)/p),
        underwriting_margin=str(profit/p),break_even_claim_cost_krw=money(p-expenses),
        claim_cost_growth_to_break_even=str((p-expenses)/l-1) if l else None,
        capital_roi=None)


def run():
    assumptions_path=HERE/'annual_pricing_assumptions.json'
    assumptions=json.loads(assumptions_path.read_text(encoding='utf8'))
    quotes=read(DOCS/'public_mix_results/unified_pricing.csv')
    reference=next(r for r in quotes if r['scenario']=='WEATHER_UPPER_REFERENCE')
    p=Decimal(reference['annual_sales_proposal_krw']); l=Decimal(reference['annual_mean_potential_unrounded'])
    e=Decimal(assumptions['variable_expense_ratio']); f=Decimal(assumptions['fixed_expense_per_contract_krw'])
    base=underwriting(p,l,e,f)
    stress=[dict(claim_cost_multiplier=str(m),**underwriting(p,l*m,e,f)) for m in map(Decimal,['0.5','0.75','1','1.1','1.2','1.25','1.5'])]
    groups=[]
    for r in read(DOCS/'annual_results/annual_pricing_summary.csv'):
        if r['scenario']=='WEATHER_UPPER_REFERENCE':
            groups.append(dict(work_group=r['work_group'],label=r['label'],
                **underwriting(p,Decimal(r['mean_potential_payout_unrounded']),e,f)))
    portfolio=[]
    for n in [100,1000,10000]:
        portfolio.append(dict(full_year_contracts=n,annual_premium_revenue_krw=money(p*n),
            assumed_claim_cost_krw=money(l*n),assumed_expenses_krw=money((p*e+f)*n),
            expected_underwriting_profit_krw=money(Decimal(base['profit_unrounded'])*n),
            underwriting_margin=base['underwriting_margin']))
    buffer=l*Decimal(assumptions['risk_loading'])
    report=dict(version='annual_weighted_premium_underwriting_margin_v1',status='illustrative_not_observed_profit_or_capital_ROI',
        beneficiary='Insurance risk bearer; not the matching platform or insured worker',
        premium_collection='All twelve installments collected; full annual coverage period earned. Not cash received upfront.',
        claim_reference='Weather upper reference from 28-crop work mix, not observed reason-selected cancellations.',
        base=base,risk_loading_buffer_krw=money(buffer),remaining_after_management_buffer_krw=money(Decimal(base['profit_unrounded'])-buffer),
        buffer_note='20% risk loading is included in premium, not an additional actual cost or statutory reserve. This is a management sensitivity allocation only.',
        source_hashes={str(pth.relative_to(HERE.parents[2])):digest(pth) for pth in [assumptions_path,
            DOCS/'public_mix_results/unified_pricing.csv',DOCS/'annual_results/annual_pricing_summary.csv']},
        exclusions=['No observed claims/cancellation incidence calibration or confidence interval.',
            'No explicit reinsurance, tax, investment income, financing cost, unpaid premium or cash-flow model.',
            'All operating costs are assumed covered by the 20% premium expense budget plus 2000 KRW per contract; unbudgeted costs reduce profit.',
            'Capital and commission agreement unavailable; capital ROI and platform net profit are not calculated.',
            'Linear portfolio totals are expectations only; no claim independence or diversification benefit is assumed.'],
        definition_source='https://home.treasury.gov/system/files/311/2024-09-30%20Clean%20FIO%20AR%20508_2.pdf#page=58')
    out=DOCS/'profitability_results';out.mkdir(exist_ok=True)
    write_csv(out/'claim_cost_sensitivity.csv',stress)
    write_csv(out/'single_group_at_unified_price.csv',groups)
    write_csv(out/'portfolio_expectations.csv',portfolio)
    (out/'report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    def pc(v):return f'{Decimal(v)*100:.2f}%'
    def table(headers,rows):return '| '+' | '.join(headers)+' |\n| '+' | '.join(['---']*len(headers))+' |\n'+'\n'.join('| '+' | '.join(map(str,r))+' |' for r in rows)+'\n'
    text=f'''# 연 139,000원 통합안의 예상 손익률

2026-12-03. **보험 위험을 인수하는 운영자 기준의 연구 시나리오**다. 실제 영업이익·플랫폼 수익·가입자 수익 또는 투입자본 수익률(ROI)을 확정한 값이 아니다. 모델 성능평가와 지급 계산을 변경하지 않았다.

## 계약 1건·1년 기준

| 항목 | 금액 |
| --- | ---: |
| 연 보험료 수입 | {base['annual_premium_krw']:,}원 |
| 평균 잠재 보험금 가정 | {base['assumed_claim_cost_krw']:,}원 |
| 변동 사업비 가정: 보험료의 20% | {money(p*e):,}원 |
| 계약당 고정비 가정 | {money(f):,}원 |
| 예상 보험영업 손익 | **{base['expected_underwriting_profit_krw']:,}원** |
| 보험료 대비 손익률 | **{pc(base['underwriting_margin'])}** |

`손익 = 보험료 − 잠재 보험금 가정 − 보험료×20% − 2,000원`

`손익률 = 손익 ÷ 보험료`

계산에는 반올림 전 잠재 보험금 90,376.4634…원을 사용한다. 보험료를 확정 수익으로 먼저 간주한 월별 현금흐름 표가 아니다. 12회 전액 납부와 1년 보장 경과를 가정한다.

## 손해율·사업비율과 위험할증

- 잠재금/보험료 비율: **{pc(base['loss_ratio'])}**. 실제 관측 손해율이 아니라 시나리오 값이다.
- 고정비 포함 사업비율: **{pc(base['expense_ratio_including_fixed'])}**.
- 단순 합산 비용률: **{pc(base['combined_cost_ratio'])}**.

보험 손익은 손실·사업비를 보험료와 비교한다. 합산비율 100% 초과는 보험영업 손실을 뜻하며 투자수익·세금과는 구분한다. 여기서는 같은 연 보험료를 분모로 한 단순 연구 계산이며 법정 회계 합산비율의 정식 산출은 아니다. [미 재무부 FIO의 정의 설명, 인쇄 51쪽](https://home.treasury.gov/system/files/311/2024-09-30%20Clean%20FIO%20AR%20508_2.pdf#page=58).

기존 보험료의 위험할증 20%를 또 실제 비용으로 빼지 않았다. 다만 평균 잠재금의 20%인 **{money(buffer):,}원**을 관리상 위험 여유로 남겨두면 그 밖의 잔여 여유는 약 **{report['remaining_after_management_buffer_krw']:,}원**이다. 위험할증은 법정 준비금이나 확정 지출이 아니며 이 잔여액도 회계상 별도의 순이익 지표가 아니다.

## 지급 비용 민감도

가입 비중과 비용 예산·보험료는 고정하고 잠재 보험금 가정만 배율로 바꾼다. 실제 취소율이나 신뢰구간을 추정한 표가 아니다.

'''
    text+=table(['기준 대비 지급 비용','잠재 보험금 가정','예상 손익','보험료 대비 손익률'],[[f"{Decimal(r['claim_cost_multiplier'])*100:.0f}%",f"{r['assumed_claim_cost_krw']:,}원",f"{r['expected_underwriting_profit_krw']:,}원",pc(r['underwriting_margin'])] for r in stress])
    text+=f"\n손익분기 지급 비용은 계약당 **{base['break_even_claim_cost_krw']:,}원**, 기준 잠재금 대비 약 **{pc(base['claim_cost_growth_to_break_even'])} 증가**다. 현재 13.54%를 미래에 보장된 수익률로 제시하지 않는다.\n\n## 같은 보험료에서 작업 구성의 영향\n\n각 행은 연 240일을 한 작업군으로만 일하는 경우다. 공통 보험료 139,000원을 적용해 구성 변화가 손익에 미치는 영향을 확인한다. 실제 개인의 예상 손익으로 일반화하지 않는다.\n\n"
    text+=table(['연중 단일 작업군','잠재 보험금 가정','예상 손익','보험료 대비 손익률'],[[r['label'],f"{r['assumed_claim_cost_krw']:,}원",f"{r['expected_underwriting_profit_krw']:,}원",pc(r['underwriting_margin'])] for r in groups])
    text+='\n통합 13.54%는 28개 작목의 추정 작업 비중을 적용한 전체 평균이다. 작업군별 손익이 같다는 뜻이 아니며 실제 가입 집단의 비중이 다르면 다시 계산해야 한다.\n\n## 가입 규모별 단순 기대 손익\n\n'
    text+=table(['1년 계약 수','연 보험료 수입','잠재 보험금 가정','사업비 가정','예상 손익'],[[r['full_year_contracts'],*[f"{r[k]:,}원" for k in ['annual_premium_revenue_krw','assumed_claim_cost_krw','assumed_expenses_krw','expected_underwriting_profit_krw']]] for r in portfolio])
    text+='''
개인별 동시 기상 노출의 상관을 제거하거나 가입 수 증가로 위험이 사라진다고 가정하지 않았다. 선형 기대값만 곱한 표이며 실제 손익 변동성·필요자본·부도 가능성을 계산한 표가 아니다.

## 현재 계산할 수 없는 수익률

투입자본이 없어 ROE/자본 ROI는 산출하지 않았다. 플랫폼이 보험회사와 제휴해 수수료만 받는 구조라면 보험료 전액을 플랫폼 매출로 잡으면 안 된다. 제휴 수수료율·플랫폼 비용이 있어야 플랫폼 순이익을 계산할 수 있다.

실제 취소 사유·발생률 자료가 없어 지급 비용은 기상 상한 참고다. 재보험·세금·별도 자본비용·미납·현금흐름은 명시적으로 모델링하지 않았다. 운영비는 20%+2,000원 예산으로 포괄한다고 가정했으며 이를 초과한 비용은 손익에서 추가 차감해야 한다.

## 재현

`python worker/code/step07/build_profitability.py`

[수치·가정·입력 해시](profitability_results/report.json) · [지급 비용 민감도 CSV](profitability_results/claim_cost_sensitivity.csv) · [작업군 구성 CSV](profitability_results/single_group_at_unified_price.csv) · [통합 보험료 근거](UNIFIED_PRICING_RESEARCH.md)
'''
    (DOCS/'PROFITABILITY.md').write_text(text,encoding='utf8',newline='\n')
    print(json.dumps(base,ensure_ascii=False,indent=2))


if __name__=='__main__':run()
