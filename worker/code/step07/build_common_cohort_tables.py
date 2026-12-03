"""Aligned mean, maximum and proposed price on a fixed complete-month cohort."""
from collections import Counter, defaultdict
from decimal import Decimal
import csv
import gzip
import io
import json
import sys

from common import digest, load_ecod_snapshot, number, read, weighted, write_csv
from price_ten_year_contracts import HERE, LABELS, money, proposed_price
from summarize_max_contract_benefits import contract_months
sys.path.insert(0,str(HERE.parent/'step06'))
from payout_rules import weather_rate


def earliest_valid_days(records, count=20):
    if len(records) < count:
        raise ValueError('Insufficient observed workdays; missing is not zero')
    return sorted(records,key=lambda r:r['work_date'])[:count]


def select_stations(months, stations, start_year=2020, end_year=2025):
    return [s for s in sorted(stations) if all(len(months[s,y,m])>=20
            for y in range(start_year,end_year+1) for m in range(1,13))]


def run():
    docs=HERE.parents[1]/'docs/step07';out=docs/'results'
    inputs=HERE/'reference/evaluation_inputs.csv.gz'
    rows,manifest=load_ecod_snapshot(inputs,HERE/'reference/input_manifest.json')
    policy_path=HERE.parent/'step06/shared_payout_rules.json'
    weights_path=HERE.parent/'step05/weights.json'
    policy=json.loads(policy_path.read_text(encoding='utf-8'))
    weights=json.loads(weights_path.read_text(encoding='utf-8-sig'))['profiles']['plan2']
    assumptions=json.loads((HERE/'pricing_assumptions.json').read_text(encoding='utf-8'))
    assert digest(weights_path)==policy['weights_sha256']
    assert assumptions['scheduled_workdays_per_month']==20 and assumptions['contract_months']==3
    station_rows=defaultdict(list);months=defaultdict(list)
    for r in rows:
        station_rows[r['station_code']].append(r)
        months[r['station_code'],int(r['work_date'][:4]),int(r['work_date'][5:7])].append(r)
    common_start=max(min(r['work_date'] for r in rs) for rs in station_rows.values())
    selected=select_stations(months,station_rows)
    assert len(selected)==12
    dates={};coverage=[]
    station_names={r['station_code']:r['station_name'] for r in read(HERE/'reference/stations.csv')}
    for s in sorted(station_rows):
        bad=[f'{y}-{m:02d}:{len(months[s,y,m])}' for y in range(2020,2026) for m in range(1,13) if len(months[s,y,m])<20]
        coverage.append(dict(station_code=s,station_name=station_names.get(s,''),
            first_valid_score=min(r['work_date'] for r in station_rows[s]),
            last_valid_score=max(r['work_date'] for r in station_rows[s]),
            selected=s in selected,months_with_fewer_than_20_valid_dates=';'.join(bad)))
    groups=list(policy['work_groups']);amounts={};stages={};daily=[]
    for s in selected:
        for y in range(2020,2026):
            for m in range(1,13):
                scheduled=earliest_valid_days(months[s,y,m])
                dates[s,y,m]=[r['work_date'] for r in scheduled]
                for g in groups:
                    pay=[];grades=[]
                    for row in scheduled:
                        scores={c:number(row[c]) for c in ['S_R','S_W','S_H','S_AI1','S_AI2']}
                        r1,r2=[weighted(scores,weights[g][h]) for h in ['R1','R2']]
                        rule=policy['work_groups'][g]
                        grade=max(sum(r1>=c for c in rule['R1']),sum(r2>=c for c in rule['R2']))
                        amount=money(Decimal(assumptions['daily_wage_krw'])*Decimal(str(policy['rates'][grade-1]))) if grade else 0
                        assert amount==money(Decimal(assumptions['daily_wage_krw'])*Decimal(str(weather_rate(rule,r1,r2))))
                        pay.append(amount);grades.append(grade)
                        daily.append(dict(station_code=s,work_date=row['work_date'],work_group=g,stage=grade,potential_payment_krw=amount))
                    amounts[s,y,m,g]=sum(pay);stages[s,y,m,g]=Counter(grades)
    contracts=[];totals=[]
    for start in range(1,13):
        years=[y for y in range(2020,2026) if contract_months(y,start)[-1][0]<=2025]
        for g,label in zip(groups,LABELS):
            candidates=[]
            for y in years:
                periods=contract_months(y,start)
                for s in selected:
                    payout=sum(amounts[s,yy,m,g] for yy,m in periods)
                    counts=sum((stages[s,yy,m,g] for yy,m in periods),Counter())
                    assert sum(counts.values())==60
                    c=dict(start_month=start,work_group=g,label=label,station_code=s,
                        station_name=station_names.get(s,''),start_year=y,end_year=periods[-1][0],end_month=periods[-1][1],
                        insured_workdays=60,potential_payout_krw=payout,**{f'stage_{k}_days':counts[k] for k in range(4)})
                    candidates.append(c);contracts.append(c)
            mean=Decimal(sum(c['potential_payout_krw'] for c in candidates))/len(candidates)
            best=max(candidates,key=lambda c:c['potential_payout_krw'])
            totals.append(dict(start_month=start,covered_months='/'.join(str(m) for yy,m in contract_months(2020,start)),
                work_group=g,label=label,insured_workdays=60,stations=len(selected),contract_samples=len(candidates),
                start_years='/'.join(map(str,years)),mean_potential_payout_krw=money(mean),
                mean_potential_payout_unrounded=str(mean),max_potential_payout_krw=best['potential_payout_krw'],
                proposed_sales_premium_krw=proposed_price(mean,assumptions),
                expense_only_reference_premium_krw=money(mean/Decimal('.8')),
                maximum_station_code=best['station_code'],maximum_station_name=best['station_name'],
                maximum_start_year=best['start_year'],maximum_end_year=best['end_year'],
                **{f'maximum_stage_{k}_days':best[f'stage_{k}_days'] for k in range(4)}))
    assert len(totals)==72
    write_csv(out/'common_cohort_contract_tables.csv',totals)
    write_csv(out/'common_cohort_contracts.csv',contracts)
    with (out/'common_cohort_selected_days.csv.gz').open('wb') as raw:
        with gzip.GzipFile(filename='',fileobj=raw,mode='wb',mtime=0) as compressed:
            with io.TextIOWrapper(compressed,encoding='utf-8',newline='') as stream:
                writer=csv.DictWriter(stream,fieldnames=list(daily[0]))
                writer.writeheader();writer.writerows(daily)
    write_csv(out/'common_cohort_station_coverage.csv',coverage)
    report=dict(version='common-cohort-ecod-2020-2025-v2',algorithm=manifest['algorithm'],common_first_valid_score_date=common_start,
        period='2020-2025',station_codes=selected,stations=12,
        excluded_stations=[s for s in sorted(station_rows) if s not in selected],
        valid_scores_in_selected_station_months=sum(len(months[s,y,m]) for s in selected for y in range(2020,2026) for m in range(1,13)),
        selected_station_dates=len(daily)//len(groups),daily_group_predictions=len(daily),
        contract_rows=len(contracts),summary_rows=len(totals),
        schedule='First 20 valid-score dates in chronological order each month. Availability-selected, not payment-selected. Changed from calendar day 1..20.',
        cohort='Fixed 12 stations with >=20 valid-score days in each of all 72 months; criterion ignores payment magnitude.',
        mean='Arithmetic mean of exact same 60-day contracts used for maximum, per start-month/group.',
        boundary='Jan-Oct starts: 2020-2025, 72 station-year contracts each; Nov-Dec starts: 2020-2024, 60 contracts each. No invented 2026 or seasonal splicing.',
        assumptions=assumptions,source_hashes=dict(inputs=manifest['snapshot_sha256'],policy=digest(policy_path),weights=digest(weights_path)),
        checks=dict(monthly_days=20,contract_days=60,mean_and_max_same_contracts=True,
                    missing_scheduled_days=0,zero_imputation=False,policy_retrained=False,
                    all_daily_payments_match_existing_policy=True),
        limitations=['Not all calendar dates are complete: only each selected 20-day schedule is complete.',
            'Replacing calendar 1..20 with earliest valid dates changes the example work schedule; actual schedules must be registered before weather.',
            'Availability-based selection may bias weather risk if missingness is weather-dependent.',
            'Restricted to 12 stations and 2020-2025; cannot claim the full 10-year/23-station maximum or nationwide tariff.',
            'Every weather trigger assumed eligible cancellation; no actual paid claims.',
            'Frozen scores include 2020-2023 training-period observations; not a new out-of-sample performance test.',
            'Proposed sales prices use unvalidated expense/loading assumptions; not an approved tariff.'])
    (out/'common_cohort_report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    header='| 시작월 | '+' | '.join(LABELS)+' |\n| '+' | '.join(['---']*7)+' |\n'
    def table(field):
        return header+'\n'.join('| '+str(m)+'월 | '+' | '.join(f"{next(r for r in totals if r['start_month']==m and r['work_group']==g)[field]:,}" for g in groups)+' |' for m in range(1,13))
    text='''# 공통 관측기간·동일 계약 기준 통합 보험금·가격표

정리일: 2026-12-01. 최종 AI1·AI2는 ECOD이며 이전 IF 수치를 대체한다. 평균·최대·판매 제안가를 같은 계약 표본으로 맞춘 현재 통합 비교표다. 이전 10년 가격표와 매월 1~20일 최대표는 표본과 일정이 다른 과거 분석으로 보존한다. 지급 기준·가중치·일급은 변경하지 않았다.

## 왜 이전 최대표의 계약 사례가 제외됐는가

유효 점수 최초일이 가장 늦은 관측소는 2019-10-14부터 있다. 관측소가 운영되기 전뿐 아니라 이후에도 원시 기상·점수 결측일이 있다. 과거 최대표는 매월 1~20일 중 하루라도 점수가 없으면 그 60일 계약 전체를 제외했다. 따라서 달마다 비교 가능한 관측소·연도가 달랐다. 최초 점수일은 관측소의 공식 설치일과 동일하다고 주장하지 않는다.

## 이번 공통 기준

- 공통 완전 연도는 2020~2025년. 모든 23개 관측소의 모든 날짜가 완전한 기간은 없다.
- 이 기간 모든 달에 유효 점수 20일 이상이 있는 12개 관측소로 고정했다. 다른 11개 관측소는 전 기간 비교에서 제외하고 사유를 CSV에 공개한다.
- 매월 날짜가 빠른 유효일 20개를 선택해 총 60일 계약을 구성했다. 기상점수·지급액을 보고 날짜를 고르지 않았다. 결측을 0원으로 채우거나 보간하지 않았다. 달력 1~20일 일정과는 다르며, 실제 상품의 작업일은 날씨를 알기 전에 사전 등록해야 한다.
- 각 시작월·작업군의 평균과 최대는 정확히 같은 계약들에서 계산했다. 각 관측소·가입연도 계약을 동일 비중으로 반영했다.
- 1~10월 시작은 2020~2025년의 72계약씩. 11~12월 시작은 다음해 관측이 필요하므로 2020~2024년의 60계약씩. 2026년을 채우거나 서로 다른 해의 계절 평균을 이어붙이지 않았다.
- 실제 취소·지급 실적이 아닌 모든 기상 발동에 적격 취소가 발생한다고 가정한 잠재 보험금이다. 표본 축소로 2018년의 기존 최대 1,152,630원 사례는 제외된다.

## 잠재 보험금 평균: 3개월 합계, 단위 원

'''+table('mean_potential_payout_krw')+'''

## 최대 잠재 보험금: 3개월 합계, 단위 원

이 표본·예시 일정 내 최대이며 확정 수령액·미래 최대·약관상 보장한도가 아니다.

'''+table('max_potential_payout_krw')+'''

## 보험료: 3개월 계약 전체 판매 제안가, 단위 원

`1,000원 단위 올림[(반올림 전 평균 잠재 보험금 × 1.20 + 2,000원) ÷ 0.80]`. 위험할증 20%, 보험료 대비 변동사업비 20%, 계약 고정비 2,000원은 기획 가정이며 실제 비용·취소·위험자본으로 검증한 판매 요율은 아니다.

'''+table('proposed_sales_premium_krw')+'''

## 한 사람이 여러 작업을 하는 경우

각 칸은 총 60일 전부 한 작업군으로 일한 독립 시나리오다. 실제로는 날짜별로 수확·정식·농약살포를 번갈아 할 수 있으므로 실제 개인 견적과 다르다. 6개 보험료나 최대 보험금을 더하지 않는다. 예를 들어 월 수확 10일·정식 5일·시설 수확 5일이면 총 월 20일이다.

혼합 견적에는 날짜별 작업군·지역·작업시간·일급을 등록하고 해당 날짜의 지급액을 합산하는 계산이 필요하다. 계약 고정비는 한 계약에 한 번만 반영하는 설계가 필요하다. 동일 날짜에 여러 작업이 있으면 대표 작업군 또는 시간 배분과 손실 한도를 별도로 정해야 한다. 현재 계산기는 단독 작업군 시나리오이며 날짜별 혼합 일정의 자동 견적·운영 상품 반영까지 구현한 것은 아니다.

## 용어와 지급 기준

잠재 보험금 평균은 보험사가 지급할 재원의 계산 기초로 개인의 확정 수령액이 아니다. 최대 잠재 보험금은 동일 표본에서 가장 큰 60일 계약의 계산액이다. 보험료는 가입자가 내는 돈이며, 부가보험료는 운영비 등을 충당하는 부분이다. 판매 제안가와 평균의 차액 전체가 이익은 아니며 위험할증·사업비·올림분이 포함된다.

일급 142,300원, 지급률 20/40/70%, 1회 28,460/56,920/99,610원. R1 61.1/66.4/73, R2 88/93.3/98.7, 시설 k=1.0과 Step05 가중치 유지. 하루에는 두 지수 중 높은 단계 하나만 지급한다. 60일 모두 70%·적격 취소이며 별도 총한도가 없다는 가정의 산식상 최대는 5,976,600원이다.

## 표본과 해석의 한계

모든 날짜가 완전한 원자료를 새로 확보한 것은 아니다. 유효 자료가 있는 날짜로 예시 일정을 구성했으므로 악천후에 결측이 집중됐다면 위험이 낮게 추정될 수 있다. 현재표는 2020~2025년·12개 관측소에 한정되며 전국의 판매 요율이나 과거 10년 전체의 최대값을 뜻하지 않는다. 금액이 달라진 데에는 기간·관측소 구성·예시 작업일정 변경이 모두 영향을 준다. 2020~2023년은 기존 모델 학습기간을 포함하며 새로운 미사용 자료 성능 검증이 아니다.

## 파일과 재현

[평균·최대·보험료 72행 통합 CSV](results/common_cohort_contract_tables.csv), [개별 60일 계약](results/common_cohort_contracts.csv), [선택 작업일과 일별 지급](results/common_cohort_selected_days.csv.gz), [관측소별 포함·제외 사유](results/common_cohort_station_coverage.csv), [산출 기준·해시·검증](results/common_cohort_report.json).

`python worker/code/step07/build_common_cohort_tables.py`
'''
    if (docs/'ANNUAL_PRICING.md').exists():
        text='> **2026-12-02 기획 변경:** 현재 가입기간은 1년·연간 고정 요율 제안으로 전환했습니다. 아래 3개월 수치는 과거 비교/재현용입니다. [연간 전환안과 새 금액표](ANNUAL_PRICING.md)를 따르세요.\n\n'+text
    if (docs/'REASON_SELECTED_EVALUATION.md').exists():
        text='> **메인 성능은 전체 위험 탐지, 실제 지급은 사유 선택입니다.** [메인 평가](MAIN_MODEL_EVALUATION.md)·[사유별 보조 진단](REASON_SELECTED_EVALUATION.md)·[현재 보험금](EXPECTED_BENEFITS.md)을 따르세요. 아래 3개월 금액은 과거 연구입니다.\n\n'+text
    (docs/'COMMON_COHORT_TABLES.md').write_text(text,encoding='utf-8',newline='\n')
    for field in ['mean_potential_payout_krw','max_potential_payout_krw','proposed_sales_premium_krw']:
        print(field);print(table(field))
    print(json.dumps({'common_start':common_start,'stations':selected,'contract_rows':len(contracts),'daily_rows':len(daily)},ensure_ascii=True))


if __name__=='__main__':run()
