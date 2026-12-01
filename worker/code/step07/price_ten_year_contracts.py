"""Price the frozen policy on 2016-2025; keep performance evaluation unchanged."""
import argparse
from collections import Counter, defaultdict
from decimal import Decimal, ROUND_CEILING, ROUND_HALF_UP
import json
from pathlib import Path
import sys

from common import digest, load_ecod_snapshot, number, read, weighted, write_csv

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent/'step06'))
from payout_rules import weather_rate

LABELS = ['노지 수확', '노지 정식', '노지 농약 살포', '시설 수확', '시설 정식', '시설 농약 살포']


def money(value):
    return int(value.quantize(Decimal(1), rounding=ROUND_HALF_UP))


def proposed_price(loss, assumptions):
    loading = Decimal(assumptions['risk_loading'])
    expense = Decimal(assumptions['variable_expense_ratio'])
    fixed = Decimal(assumptions['fixed_expense_per_contract_krw'])
    unit = Decimal(assumptions['round_up_unit_krw'])
    if not (loss.is_finite() and loss >= 0 and loading.is_finite() and loading >= 0
            and expense.is_finite() and 0 <= expense < 1
            and fixed.is_finite() and fixed >= 0 and unit.is_finite() and unit > 0):
        raise ValueError('Invalid price assumptions')
    raw = (loss*(1+loading)+fixed)/(1-expense)
    return int((raw/unit).to_integral_value(rounding=ROUND_CEILING)*unit)


def contract_loss(monthly, start, workdays):
    months = [(start-1+i) % 12+1 for i in range(3)]
    # Each covered month gets 20 days, rather than pooling all three months.
    return sum((Decimal(monthly[m]['total_payment'])/monthly[m]['rows']*workdays
                for m in months), Decimal(0))


def run(output_dir):
    output_dir.mkdir(parents=True, exist_ok=True)
    files = {'inputs': HERE/'reference/evaluation_inputs.csv.gz',
             'manifest': HERE/'reference/input_manifest.json',
             'weights': HERE.parent/'step05/weights.json',
             'policy': HERE.parent/'step06/shared_payout_rules.json',
             'assumptions': HERE/'pricing_assumptions.json'}
    policy = json.loads(files['policy'].read_text(encoding='utf-8'))
    assert policy['weights_sha256'] == digest(files['weights'])
    weights = json.loads(files['weights'].read_text(encoding='utf-8-sig'))['profiles']['plan2']
    assumptions = json.loads(files['assumptions'].read_text(encoding='utf-8'))
    assert assumptions['contract_months'] == 3
    rows, manifest = load_ecod_snapshot(files['inputs'], files['manifest'])
    years = sorted({int(r['work_date'][:4]) for r in rows})
    assert years == list(range(2016, 2026))
    assert all(0 <= number(r[c]) <= 100 for r in rows for c in ['S_R','S_W','S_H','S_AI1','S_AI2'])
    groups = list(policy['work_groups'])
    monthly = defaultdict(lambda: Counter(rows=0, total_payment=0, stage_0=0, stage_1=0, stage_2=0, stage_3=0))
    yearly = defaultdict(lambda: Counter(rows=0, total_payment=0, stage_0=0, stage_1=0, stage_2=0, stage_3=0))
    validation = defaultdict(lambda: Counter(rows=0, total_payment=0))
    independent = defaultdict(lambda: Counter(rows=0, total_payment=0))
    payments = [0]+[money(Decimal(assumptions['daily_wage_krw'])*Decimal(str(rate)))
                     for rate in policy['rates']]
    for row in rows:
        year, month = int(row['work_date'][:4]), int(row['work_date'][5:7])
        scores = {c: number(row[c]) for c in ['S_R','S_W','S_H','S_AI1','S_AI2']}
        for group in groups:
            r1, r2 = [weighted(scores, weights[group][h]) for h in ['R1','R2']]
            rule = policy['work_groups'][group]
            stage = max(sum(r1 >= cut for cut in rule['R1']), sum(r2 >= cut for cut in rule['R2']))
            amount = payments[stage]
            # Reconcile every daily result to the existing claim policy function.
            independent_amount = money(Decimal(assumptions['daily_wage_krw'])*Decimal(str(weather_rate(rule, r1, r2))))
            assert amount == independent_amount
            for counts in (monthly[group, month], yearly[group, year, month]):
                counts['rows'] += 1
                counts['total_payment'] += amount
                counts[f'stage_{stage}'] += 1
            independent[group, month]['rows'] += 1
            independent[group, month]['total_payment'] += independent_amount
            if row['period'] == 'validation':
                validation[group, month]['rows'] += 1
                validation[group, month]['total_payment'] += amount
    workdays = assumptions['scheduled_workdays_per_month']
    old = {(int(r['start_month']), r['work_group']): r for r in read(HERE.parents[1]/'docs/step07/results/expected_payouts_and_premiums.csv')}
    output = []
    for start in range(1, 13):
        months = [(start-1+i) % 12+1 for i in range(3)]
        for group, label in zip(groups, LABELS):
            loss = contract_loss({m: monthly[group, m] for m in range(1, 13)}, start, workdays)
            assert loss == contract_loss({m: independent[group, m] for m in range(1, 13)}, start, workdays)
            previous = contract_loss({m: validation[group, m] for m in range(1, 13)}, start, workdays)
            assert money(previous) == int(old[start, group]['expected_total_payout_krw'])
            assert money(previous/Decimal('.8')) == int(old[start, group]['illustrative_total_premium_krw'])
            # Equal calendar-year weights show sensitivity to changing station coverage.
            balanced = sum((contract_loss({m: yearly[group, year, m] for m in range(1,13)}, start, workdays)
                            for year in years), Decimal(0))/len(years)
            output.append(dict(start_month=start, covered_months='/'.join(map(str, months)),
                work_group=group, label=label, insured_workdays=3*workdays,
                ten_year_expected_payout_krw=money(loss),
                ten_year_expected_payout_unrounded=str(loss),
                ten_year_existing_expense_only_premium_krw=money(loss/Decimal('.8')),
                proposed_sales_premium_krw=proposed_price(loss, assumptions),
                proposed_additional_to_potential_payout_krw=proposed_price(loss, assumptions)-money(loss),
                equal_year_weight_expected_payout_krw=money(balanced),
                previous_two_year_expected_payout_krw=money(previous),
                previous_two_year_expense_only_premium_krw=int(old[start,group]['illustrative_total_premium_krw']),
                zero_observed_payout=loss == 0,
                status='Planning sales proposal; actual cancellation and expenses not validated'))
    assert len(output) == 72
    write_csv(output_dir/'ten_year_contract_prices.csv', output)
    write_csv(output_dir/'ten_year_monthly_basis.csv', [dict(work_group=g, month=m, **monthly[g,m]) for g in groups for m in range(1,13)])
    write_csv(output_dir/'ten_year_year_month_basis.csv', [dict(work_group=g, year=y, month=m, **yearly[g,y,m]) for g in groups for y in years for m in range(1,13)])
    report = dict(algorithm=manifest['algorithm'],period='2016-2025', valid_station_days=len(rows),
        stations=len({r['station_code'] for r in rows}),
        weighting='Same month pooled valid station-days, unchanged from previous pricing except expanded period. Equal-year sensitivity also exported.',
        years={str(y): sum(r['work_date'].startswith(str(y)) for r in rows) for y in years},
        policy_version=policy['rule_version'], assumptions=assumptions,
        source_hashes={name: digest(path) for name,path in files.items()},
        proposed_price_formula='CEILING((expected_payout * 1.20 + 2000) / 0.80, 1000)',
        validation={'all_445290_daily_payments_match_existing_policy': True,
                    'all_72_old_two_year_prices_reproduced': True,
                    'all_72_ten_year_totals_independently_reconciled': True},
        zero_payout_contract_rows=sum(r['zero_observed_payout'] for r in output),
        limitations=['Every weather trigger assumed to be an eligible cancellation; no measured claim frequency.',
                     '2016-2023 scores are in-sample under the frozen model; pricing is not out-of-sample evaluation.',
                     'Station coverage changes over time; missing days excluded, not zero-filled.',
                     'Prices do not cover every Korean region: historical cohort comprises 23 stations.',
                     'Climate trends, adverse selection, correlated catastrophic losses and reinsurance costs not priced.',
                     'Zero historical payout is not zero future risk; fixed charge does not estimate unobserved risk.',
                     'Proposed sales amounts are planning assumptions, not a validated or approved insurance tariff.'])
    (output_dir/'ten_year_pricing_report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    headers = ['시작월', '노지 수확', '노지 정식', '노지 농약살포', '시설 수확', '시설 정식', '시설 농약살포']
    def table(field):
        return '\n'.join(['| '+' | '.join(headers)+' |','| '+' | '.join(['---']*7)+' |']+
            ['| '+f'{start}월 | '+' | '.join(f"{next(r for r in output if r['start_month']==start and r['work_group']==g)[field]:,}" for g in groups)+' |' for start in range(1,13)])
    document = '''# 10년 자료 기반 3개월 보험료 및 판매 제안가

정리일: 2026-12-01. 최종 AI1·AI2는 ECOD이며 이전 IF 수치를 대체한다. 이 문서는 10년·전체 유효 표본의 ECOD 가격 분석이다. 평균·최대·보험료를 같은 계약으로 맞춘 현재 비교는 [공통 표본 통합표](COMMON_COHORT_TABLES.md), 재계산한 성능은 [ECOD 최종 보고서](FINAL_REPORT.md)를 따른다. 아래 2년 비교값도 ECOD로 다시 계산한 값이다.

2016~2025년 공통 유효 관측소·날짜 74,215개, 총 23개 관측소의 기존 점수와 ECOD를 사용했다. 관측소별 완전한 10년 자료나 전국 요율이 아니다. 월별 유효 관측소일을 합산해 해당 월의 평균 지급액을 계산하고 월 20작업일씩 3개월, 총 60작업일로 환산했다. 모든 기상 발동에 적격 취소가 발생한다고 가정한다. 11·12월 시작 계약은 다음 해 월을 계절 평균으로 연결한다. 기상 추세나 실제 취소율은 반영하지 않았다.

## 유지한 지급 기준

Step05 plan2 가중치 및 ECOD, 시설 k=1.0 유지. R1 61.1/66.4/73, R2 88/93.3/98.7, 지급률 20/40/70%, 일급 142,300원. 1회 보험금은 28,460/56,920/99,610원이며 R1·R2 중 높은 단계 하나만 적용한다. 실제 지급은 적격 취소 확인이 필요하다.

## 용어: 보험료와 보험금

| 용어 | 의미 | 누가 내거나 받는가 |
| --- | --- | --- |
| 보험금 | 적격 취소 및 지급조건 충족 시 받는 금액. 1회 28,460/56,920/99,610원 | 보험사가 가입자에게 지급 |
| 잠재 보험금 | 기상 발동일마다 적격 취소가 발생한다고 가정한 3개월 평균 지급액 합계. 개인의 확정 수령액이 아님 | 보험사가 지급할 재원의 계산 기초 |
| 부가보험료 | 계약 체결·유지·심사 등 운영비와 이윤 등을 충당하는 보험료 부분. 이번 가정은 변동사업비 20%와 계약 고정비 2,000원 | 가입자가 낸 보험료에 포함 |
| 위험할증 | 평균 지급액보다 손해가 커질 가능성에 대비해 별도로 더한 금액. 이번에는 잠재 보험금의 20%를 가정 | 지급재원에 추가한 기획상 여유분 |
| 판매 제안가 | 위 지급재원·위험할증·비용을 반영해 제안한 계약 전체 납입금액 | 가입자가 보험사에 납부 |

‘부가보험금’이 아니라 ‘부가보험료’가 맞다. 잠재 보험금은 기상자료로 계산한 지급 기초이므로 실제 취소율까지 검증된 순보험료와 동일시하지 않는다. 판매 제안가와 잠재 보험금의 차액 전체가 이익은 아니며, 위험할증·사업비·올림분이 함께 포함돼 있다. CSV의 `proposed_additional_to_potential_payout_krw`도 이 전체 차액을 뜻한다.

## 3개월 판매 제안가: 단위 원

계약 전체 금액이며 월납액이 아니다. `1,000원 단위 올림[(예상 보험금 × 1.20 + 계약 고정비 2,000원) ÷ 0.80]`.

위험할증 20%, 보험료 대비 변동사업비 20%, 계약 고정비 2,000원, 1,000원 단위 올림은 기획 가정이다. 실측 비용, 업계 표준 또는 계리 검증으로 얻은 값이 아니다. 위험할증은 보험금에 적용하고 고정비는 계약당 한 번 적용한다. 최저 표시금액 3,000원은 별도 위험 추정이 아니라 이 비용·올림 가정의 결과다. 실제 판매 확정요율로 사용할 수 없으며 보험사 비용·취소·재보험/위험자본 검증을 거쳐야 한다.

'''+table('proposed_sales_premium_krw')+'''

## 3개월 평균 잠재 보험금: 단위 원

기상 발동일 모두 지급 가정의 평균 합계로 1회 지급액과 다르다.

'''+table('ten_year_expected_payout_krw')+'''

## 기존 방식과 같은 부가분 20%만 적용: 단위 원

10년 평균 잠재 보험금 ÷ 0.8. 위 판매 제안가의 위험할증·고정비·올림이 제외된 비교용 값이다.

'''+table('ten_year_existing_expense_only_premium_krw')+'''

## 최대 잠재 보험금

평균 외에 1회·3개월 이론상 최대와 과거 예시 작업일정의 최대는 [최대 잠재 보험금](MAXIMUM_BENEFITS.md)에 정리했다. `python worker/code/step07/summarize_max_contract_benefits.py`로 재현한다. 실제 수령 실적과 구분한다.

## 0원 및 해석

10년으로 늘려도 지급조건 발동이 없으면 잠재 보험금은 0원이다. 무료 보장이나 미래 위험 0을 의미하지 않는다. 고정비를 붙여 가격을 표시해도 미관측 위험이 계리적으로 해결되는 것은 아니다. 대설·한파는 별도 지급 위험으로 추가하지 않았다. 시설 3개 작업군은 현재 가중치가 같아 가격도 같고, 노지 살포와 같은 금액이 나온 것은 해당 표본의 지급단계 결과가 같았기 때문이다.

연도별 관측소 수가 달라 최신 연도가 더 많은 비중을 차지한다. CSV의 연도 동일가중 예상 보험금은 이 구성 차이의 민감도 참고값이며 실제 판매가의 불확실성 구간은 아니다. 2016~2023년은 모델 학습기간을 포함한다. 10년 재가격 산출은 미사용 자료 성능 검증이 아니며 기존 2024~2025년 성능표를 대체하지 않는다.

## 파일과 재현

[72개 계약 가격](results/ten_year_contract_prices.csv), [월별 지급 단계·분모](results/ten_year_monthly_basis.csv), [연도·월별 지급 단계·분모](results/ten_year_year_month_basis.csv), [가정·해시·검증](results/ten_year_pricing_report.json).

`python worker/code/step07/price_ten_year_contracts.py`

원본 스냅샷과 지급정책 해시를 확인하고 일별 지급 445,290개를 기존 weather_rate와 대조했다. 기존 2년 예상 보험금·보험료 72개도 모두 재현했다. 지급 코드·가중치·경계·기존 계약·운영 요율은 변경하지 않았다.

가격 구성 참고: [보험개발원 손해보험 설명](https://www.kidi.or.kr/user/nd38806.do?menuCode=engsite). 이 출처는 보험료 구성에 관한 것이며 본 문서의 20%·2,000원을 뒷받침하는 근거는 아니다.
'''
    (output_dir.parent/'TEN_YEAR_PRICING.md').write_text(document, encoding='utf-8', newline='\n')
    print(json.dumps({'rows':len(rows),'contracts':len(output),'zero_loss_contracts':report['zero_payout_contract_rows'],'output':str(output_dir)},ensure_ascii=False))
    print(table('proposed_sales_premium_krw'))
    print(table('ten_year_expected_payout_krw'))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output-dir', type=Path, default=HERE.parents[1]/'docs/step07/results')
    run(parser.parse_args().output_dir)
