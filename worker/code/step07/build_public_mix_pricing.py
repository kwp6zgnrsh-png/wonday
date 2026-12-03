"""Reproduce a 28-crop public-statistics proxy; never claim observed worker-day shares."""
from collections import defaultdict
import argparse
from decimal import Decimal, ROUND_CEILING
import json
from pathlib import Path

from build_annual_pricing import installment_plan
from common import digest, read, write_csv
from price_ten_year_contracts import proposed_price, money

HERE = Path(__file__).resolve().parent
REFERENCE = HERE / 'public_mix_reference'
DOCS = HERE.parents[1] / 'docs/step07'


def exposure_shares(rows, groups):
    totals = defaultdict(Decimal)
    keys = set()
    crops = defaultdict(set)
    for row in rows:
        group = row['work_group']
        key = row['crop'], group
        if group not in groups or key in keys:
            raise ValueError('Unknown group or duplicate crop/task')
        keys.add(key)
        if row['labor_year'] != '2024' or row['area_year'] != '2024':
            raise ValueError('This version requires aligned 2024 data')
        area, hours = Decimal(row['area_ha']), Decimal(row['hired_hours_per_10a'])
        if not area.is_finite() or not hours.is_finite() or area <= 0 or hours < 0:
            raise ValueError('Missing/invalid area or hours; never treat missing as zero')
        totals[group] += area * 10 * hours  # 1 ha = 10 units of 10a.
        crops[row['crop']].add(group.split('_', 2)[-1] if group.startswith('OPEN_FIELD_') else group.removeprefix('FACILITY_'))
    if set(totals) != set(groups) or any(len(v) != 3 for v in crops.values()):
        raise ValueError('Expected all six groups and three explicit tasks per crop')
    total = sum(totals.values())
    if total <= 0:
        raise ValueError('No positive exposures')
    return {g: totals[g] / total for g in groups}, dict(totals)


def quote(shares, annual_rows, assumptions, scenario):
    costs = {r['work_group']: Decimal(r['mean_potential_payout_unrounded'])
             for r in annual_rows if r['scenario'] == scenario}
    if set(costs) != set(shares) or abs(sum(shares.values()) - 1) > Decimal('1e-20'):
        raise ValueError('Group costs must match normalized exposures')
    mean = sum(shares[g] * costs[g] for g in shares)
    existing = {r['work_group']: Decimal(str(r['annual_sales_proposal_krw']))
                for r in annual_rows if r['scenario'] == scenario}
    weighted_premium = sum(shares[g] * existing[g] for g in shares)
    unit = Decimal(assumptions['round_up_unit_krw'])
    premium = int((weighted_premium / unit).to_integral_value(rounding=ROUND_CEILING) * unit)
    plan = installment_plan(premium)
    return dict(scenario=scenario, annual_mean_potential_krw=money(mean),
        annual_mean_potential_unrounded=str(mean), annual_sales_proposal_krw=premium,
        premium_method='weighted_existing_annual_premiums_v1',
        weighted_existing_premiums_unrounded=str(weighted_premium),
        cost_based_crosscheck_annual_premium_krw=proposed_price(mean,assumptions),
        installments_1_to_11_krw=plan[0], installment_12_krw=plan[-1], installment_total_krw=sum(plan))


def run(annual_dir=None, output_dir=None):
    meta = json.loads((REFERENCE/'sources.json').read_text(encoding='utf8'))
    source = REFERENCE/'crop_exposures_2024.csv'
    if digest(source) != meta['extracted_csv_sha256']:
        raise ValueError('Public data extraction checksum mismatch')
    annual_path = Path(annual_dir or DOCS/'annual_results')/'annual_pricing_summary.csv'
    annual_rows = read(annual_path)
    assumptions_path = HERE/'annual_pricing_assumptions.json'
    assumptions = json.loads(assumptions_path.read_text(encoding='utf8'))
    groups = list(dict.fromkeys(r['work_group'] for r in annual_rows))
    inputs = read(source)
    if len({r['crop'] for r in inputs}) != 28:
        raise ValueError('This proxy pins 28 mapped crops; changing the cohort needs a new version')
    shares, hours = exposure_shares(inputs, groups)
    out = Path(output_dir or DOCS/'public_mix_results')
    out.mkdir(exist_ok=True)
    share_rows = [dict(work_group=g, estimated_hired_hours=str(hours[g]),
        estimated_share=str(shares[g]), annual_workday_equivalent=str(shares[g]*240)) for g in groups]
    quotes = [quote(shares, annual_rows, assumptions, s)
              for s in ['R1_ONLY', 'R2_ONLY', 'WEATHER_UPPER_REFERENCE']]
    write_csv(out/'estimated_work_mix.csv', share_rows)
    write_csv(out/'unified_pricing.csv', quotes)
    main = quotes[-1]
    plan = installment_plan(main['annual_sales_proposal_krw'])
    write_csv(out/'unified_installments.csv', [dict(installment_no=i+1, amount_krw=v) for i,v in enumerate(plan)])
    # Sensitivity checks assumptions about broad crop labels, not confidence bounds.
    no_proxy = [r for r in inputs if r['mapping_assumption'] not in
                ['soil_strawberry_hours_represent_all_systems', 'soil_normal_tomato_hours_represent_all_tomatoes']]
    strict_shares, _ = exposure_shares(no_proxy, groups)
    sensitivities = [dict(case='remove_strawberry_and_tomato_representative_profiles',
        **quote(strict_shares, annual_rows, assumptions, 'WEATHER_UPPER_REFERENCE'))]
    write_csv(out/'sensitivity.csv', sensitivities)
    report = dict(version=meta['version'], status='public_statistics_proxy_not_observed_worker_days',
        cropped_population='28 mapped crops; only harvest/transplanting/control tasks',
        actual_national_six_group_ratios=False, actual_cancellation_reason_mix=False,
        annual_workdays=240, monthly_workdays=20,
        timing_assumption='Same group shares every month; no crop-specific seasonal scheduling inferred.',
        station_assumption='Retain equal weights of the 12 weather stations from annual pricing.',
        rating_scenario='WEATHER_UPPER_REFERENCE: daily maximum of hypothetical payments, rating only; actual claims select one reason index.',
        maximum_payout_computed=False,
        maximum_note='A weighted average of six maxima is not a mixed-policy maximum; none is reported.',
        source_hashes=dict(crop_inputs=digest(source), annual_costs=digest(annual_path), assumptions=digest(assumptions_path)),
        exclusions=meta['exclusions'], limitations=meta['limitations'],
        premium_method='Weighted average of existing annual group premiums; round the pooled result upward to 1000 KRW. No extra fees or loading.',
        fee_assumptions='Existing group premiums already include 20% risk loading, 20% expense ratio and 2000 KRW fixed cost. Do not add these again. No installment surcharge.',
        main_quote=main, sensitivity=sensitivities)
    (out/'report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    print(json.dumps(dict(shares={g:str(v) for g,v in shares.items()},quote=main,sensitivity=sensitivities),ensure_ascii=False,indent=2))
    return report


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--annual-dir', type=Path, help='Rebuilt annual cost tables; defaults to published annual_results')
    parser.add_argument('--output-dir', type=Path, help='Separate output folder for reproducibility checks')
    args = parser.parse_args()
    run(args.annual_dir, args.output_dir)
