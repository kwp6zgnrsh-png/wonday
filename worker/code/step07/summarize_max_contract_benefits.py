"""Historical simulated contract maxima; never describe these as paid claims."""
from collections import Counter, defaultdict
from decimal import Decimal
import json
from pathlib import Path
import sys

from common import digest, load_ecod_snapshot, number, read, weighted, write_csv
from price_ten_year_contracts import HERE, LABELS, money
sys.path.insert(0, str(HERE.parent/'step06'))
from payout_rules import weather_rate


def contract_months(year, start):
    return [(year+(start-1+i)//12, (start-1+i)%12+1) for i in range(3)]


def fixed_schedule(records, days):
    """Predeclared day-of-month 1..20; any missing scheduled day invalidates it."""
    by_day = {int(r['date'][8:10]): r for r in records}
    return [by_day[d] for d in range(1, days+1)] if all(d in by_day for d in range(1, days+1)) else None


def hindsight_schedule(records, days):
    """Observed-sample upper scenario, NOT a schedule selected before weather."""
    if len(records) < days:
        return None
    return sorted(records, key=lambda r: (-r['payment'], r['date']))[:days]


def run():
    docs = HERE.parents[1]/'docs/step07'
    out = docs/'results'
    rules_path = HERE.parent/'step06/shared_payout_rules.json'
    weights_path = HERE.parent/'step05/weights.json'
    assumptions = json.loads((HERE/'pricing_assumptions.json').read_text(encoding='utf-8'))
    rules = json.loads(rules_path.read_text(encoding='utf-8'))
    assert rules['weights_sha256'] == digest(weights_path)
    weights = json.loads(weights_path.read_text(encoding='utf-8-sig'))['profiles']['plan2']
    rows, manifest = load_ecod_snapshot(HERE/'reference/evaluation_inputs.csv.gz', HERE/'reference/input_manifest.json')
    groups = list(rules['work_groups'])
    wage, days = assumptions['daily_wage_krw'], assumptions['scheduled_workdays_per_month']
    assert days == 20 and assumptions['contract_months'] == 3
    payments = [0]+[money(Decimal(wage)*Decimal(str(r))) for r in rules['rates']]
    theoretical = 60*max(payments)
    data = defaultdict(list)
    stations = sorted({r['station_code'] for r in rows})
    for row in rows:
        scores = {c: number(row[c]) for c in ['S_R','S_W','S_H','S_AI1','S_AI2']}
        for g in groups:
            r1, r2 = [weighted(scores, weights[g][h]) for h in ['R1','R2']]
            rule = rules['work_groups'][g]
            stage = max(sum(r1 >= c for c in rule['R1']), sum(r2 >= c for c in rule['R2']))
            payment = payments[stage]
            assert payment == money(Decimal(wage)*Decimal(str(weather_rate(rule,r1,r2))))
            data[g, row['station_code'], int(row['work_date'][:4]), int(row['work_date'][5:7])].append(
                dict(date=row['work_date'], stage=stage, payment=payment))
    pricing = {(r['work_group'], int(r['start_month'])): r for r in read(out/'ten_year_contract_prices.csv')}
    windows = []
    for g, label in zip(groups, LABELS):
        for station in stations:
            for year in range(2016,2026):
                for start in range(1,13):
                    months = contract_months(year,start)
                    if months[-1][0] > 2025:
                        continue
                    records = [data[g,station,y,m] for y,m in months]
                    fixed = [fixed_schedule(rs,days) for rs in records]
                    upper = [hindsight_schedule(rs,days) for rs in records]
                    for method, selected in [('fixed_days_1_to_20',fixed),('hindsight_top20_observed_days',upper)]:
                        if any(rs is None for rs in selected):
                            continue
                        selected = [r for rs in selected for r in rs]
                        assert len(selected) == 60
                        counts = Counter(r['stage'] for r in selected)
                        amount = sum(r['payment'] for r in selected)
                        assert amount == sum(counts[s]*payments[s] for s in range(4))
                        assert amount <= theoretical
                        windows.append(dict(work_group=g,label=label,station_code=station,start_year=year,
                            start_month=start,end_year=months[-1][0],end_month=months[-1][1],method=method,
                            insured_workdays=60,potential_payout_krw=amount,
                            **{f'stage_{s}_days':counts[s] for s in range(4)},
                            claim_status='Simulation only; no cancellation or paid-claim records'))
    maxima = []
    for g in groups:
        for start in range(1,13):
            for method in ['fixed_days_1_to_20','hindsight_top20_observed_days']:
                candidates = [r for r in windows if r['work_group']==g and r['start_month']==start and r['method']==method]
                assert candidates
                best = max(candidates,key=lambda r:r['potential_payout_krw'])
                price = pricing[g,start]
                maxima.append(dict(**best,eligible_windows=len(candidates),
                    ten_year_expected_payout_krw=price['ten_year_expected_payout_krw'],
                    proposed_sales_premium_krw=price['proposed_sales_premium_krw'],
                    theoretical_max_contract_payout_krw=theoretical,
                    theoretical_max_daily_payout_krw=max(payments)))
    write_csv(out/'historical_contract_maxima.csv', maxima)
    write_csv(out/'historical_contract_windows.csv', windows)
    report = dict(algorithm=manifest['algorithm'],snapshot_sha256=manifest['snapshot_sha256'],policy_sha256=digest(rules_path),
        stations=23,period='2016-2025',method_definitions={
            'fixed_days_1_to_20':'Each month day 1..20 is scheduled before weather. Complete scores required on all 60 scheduled dates. Excludes incomplete windows; not actual worker schedules.',
            'hindsight_top20_observed_days':'Select the 20 highest-payment observed dates in each actual calendar month after seeing weather. Requires at least 20 valid dates per month. Illustrative observed-sample upper scenario, not ex-ante cover, real claims, or upper bound on missing dates.'},
        checks={'all_daily_payments_match_existing_policy':True,'all_windows_have_60_days':True,
                'stage_counts_reconcile_with_total':True,'all_windows_within_theoretical_limit':True},
        rows={'windows':len(windows),'maxima':len(maxima)},
        limitations=['No actual cancellation or claims records. Every trigger assumed eligible.',
                     'Historical maxima are realized simulated values, not guaranteed future maxima or loss probabilities.',
                     'Valid-window selection and missing data may affect which station and year reaches the maximum.',
                     'Theoretical maximum assumes all 60 scheduled days reach 70%, one claim per day and no additional aggregate cap.',
                     'Actual work dates and contract limits must be confirmed before marketing a maximum benefit.'])
    (out/'historical_maxima_report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    summary=[]
    for g in groups:
        for method in report['method_definitions']:
            summary.append(max((r for r in maxima if r['work_group']==g and r['method']==method),key=lambda r:r['potential_payout_krw']))
    print(json.dumps(summary, ensure_ascii=True,indent=2))
    lines=['# 3개월 최대 잠재 보험금','',
        '정리일: 2026-12-01. 최종 AI1·AI2는 ECOD이며 이전 IF 수치를 대체한다. 이 문서는 10년·매월 1~20일 일정의 과거 최대 분석이다. 현재 동일 표본 비교는 [공통 표본 통합표](COMMON_COHORT_TABLES.md)를 따른다. 실제 지급 이력이 아닌 2016~2025년 기상자료의 시뮬레이션이다. 지급 기준·가중치·월 20일·3개월 60일은 유지했다.', '',
        '## 최대값의 구분','',
        f'- 1회 이론상 최대: {max(payments):,}원(일급 {wage:,}원 × 70%).',
        f'- 3개월 이론상 최대: {theoretical:,}원(60일 모두 70% 단계). 별도 계약 총한도가 없고 매일 적격 취소가 확인되는 경우의 산식상 한도다.',
        '- 사전 고정 일정 예시: 매월 1~20일을 작업 예정일로 먼저 고정하고, 60일 모두 점수가 있는 연속 3개월·동일 관측소 계약만 비교했다. 실제 가입자 일정·취소·수령 기록이 아니다.',
        '- 사후 최대 선택: 실제 연속 3개월의 각 월에서 지급액이 큰 유효 날짜 20개를 사후 선택했다. 관측자료에서 구성한 최대 노출 시나리오이며, 일반 가입자의 수령 실적이나 사전 확정 일정의 결과로 광고하면 안 된다.',
        '- 결측일은 0원으로 처리하지 않았다. 이론상 최대와 과거 관측 최대 모두 미래 지급 빈도나 확률을 나타내지 않는다.','',
        '## 작업군별 과거 최대','',
        '| 작업군 | 사전 고정 일정 최대 | 해당 기간 | 관측소 | 판매 제안가 | 사후 최대 선택 |',
        '| --- | ---: | --- | --- | ---: | ---: |']
    for g,label in zip(groups,LABELS):
        a=next(r for r in summary if r['work_group']==g and r['method']=='fixed_days_1_to_20')
        b=next(r for r in summary if r['work_group']==g and r['method']=='hindsight_top20_observed_days')
        lines.append(f"| {label} | {a['potential_payout_krw']:,} | {a['start_year']}.{a['start_month']:02d}~{a['end_year']}.{a['end_month']:02d} | {a['station_code']} | {int(a['proposed_sales_premium_krw']):,} | {b['potential_payout_krw']:,} |")
    lines += ['', '## 고정 일정 예시의 시작월별 과거 최대: 단위 원','',
        '| 시작월 | '+' | '.join(LABELS)+' |','| '+' | '.join(['---']*7)+' |']
    for start in range(1,13):
        lines.append('| '+str(start)+'월 | '+' | '.join(f"{next(r for r in maxima if r['work_group']==g and r['start_month']==start and r['method']=='fixed_days_1_to_20')['potential_payout_krw']:,}" for g in groups)+' |')
    lines += ['', '## 파일 및 재현','',
        '[시작월·작업군별 최대와 단계 일수](results/historical_contract_maxima.csv), [유효 계약별 계산](results/historical_contract_windows.csv), [검증과 해석](results/historical_maxima_report.json).', '',
        '`python worker/code/step07/summarize_max_contract_benefits.py`', '',
        '평균 잠재 보험금과 판매 제안가는 [10년 가격표](TEN_YEAR_PRICING.md)를 따른다. 고정 일정 최대는 특정 60일 사례이고 평균은 월별 전체 관측소일의 가중 평균이므로 표본·일정이 완전히 같은 통계가 아니다. 판매 제안가는 해당 시작월의 공통 기획 가격을 연결했으며 그 관측소·연도만의 실제 판매 요율이 아니다.', '',
        '가입자 안내에는 “과거 기상자료·예시 작업일정 기준 최대 잠재 보험금”으로 표시한다. “실제 최대 수령액” 또는 “이 금액을 받을 수 있음”으로 확정해 표현하지 않는다.']
    (docs/'MAXIMUM_BENEFITS.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')


if __name__=='__main__':
    run()
