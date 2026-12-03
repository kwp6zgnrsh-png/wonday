"""Flat annual proposal, with explicit reason scenarios and a weather upper reference."""
import argparse
from collections import Counter, defaultdict
from decimal import Decimal
import json
from pathlib import Path

from build_common_cohort_tables import earliest_valid_days, select_stations
from common import digest, load_ecod_snapshot, number, read, weighted, write_csv
from price_ten_year_contracts import HERE, LABELS, money, proposed_price

SCENARIOS = ("R1_ONLY", "R2_ONLY", "WEATHER_UPPER_REFERENCE")
DOCS = HERE.parents[1] / "docs/step07"


def periods(year, start_month, months=12):
    if not 1 <= start_month <= 12 or months != 12:
        raise ValueError("Annual contract requires 12 calendar months and a valid start month")
    return [(year + (start_month - 1 + i) // 12, (start_month - 1 + i) % 12 + 1) for i in range(months)]


def summarize(values, assumptions):
    if not values:
        raise ValueError("No complete annual contracts; missing is not zero")
    mean = Decimal(sum(values)) / len(values)
    premium = proposed_price(mean, assumptions)
    return dict(contract_samples=len(values), mean_potential_payout_krw=money(mean),
        mean_potential_payout_unrounded=str(mean), max_potential_payout_krw=max(values),
        annual_sales_proposal_krw=premium,
        monthly_equivalent_krw=money(Decimal(premium) / 12))


def installment_plan(annual_premium, count=12, unit=100):
    """Keep the annual price intact; settle rounding in the last installment."""
    if any(type(v) is not int for v in [annual_premium, count, unit]) or count < 1 or unit < 1 or annual_premium < count:
        raise ValueError("Expected positive integer KRW, count and unit; every installment must be positive")
    regular = ((annual_premium + count * unit - 1) // (count * unit)) * unit
    if annual_premium - regular * (count - 1) <= 0:
        # Small scenario premiums must not produce a zero/negative final charge.
        regular = annual_premium // count
    amounts = [regular] * (count - 1) + [annual_premium - regular * (count - 1)]
    assert min(amounts) > 0 and sum(amounts) == annual_premium
    return amounts


def flat_start_month_prices(group_prices):
    return [dict(start_month=m, work_group=g, annual_sales_proposal_krw=p)
            for m in range(1, 13) for g, p in group_prices.items()]


def run(output_dir=None):
    out = Path(output_dir or DOCS / "annual_results")
    out.mkdir(parents=True, exist_ok=True)
    assumptions_path = HERE / "annual_pricing_assumptions.json"
    assumptions = json.loads(assumptions_path.read_text(encoding="utf-8"))
    if assumptions["contract_months"] != 12 or assumptions["scheduled_workdays_per_contract"] != 240:
        raise ValueError("Expected a 12-month / 240-workday scenario")
    if assumptions["pricing_years"] != [2020, 2025] or assumptions["rolling_start_years"] != [2020, 2024]:
        raise ValueError("This version pins the complete 2020-2025 cohort; do not silently change years")
    rows, manifest = load_ecod_snapshot(HERE / "reference/evaluation_inputs.csv.gz", HERE / "reference/input_manifest.json")
    policy_path = HERE.parent / "step06/shared_payout_rules.json"
    weights_path = HERE.parent / "step05/weights.json"
    policy = json.loads(policy_path.read_text(encoding="utf-8"))
    if digest(weights_path) != policy["weights_sha256"]:
        raise ValueError("Weight version mismatch")
    weights = json.loads(weights_path.read_text(encoding="utf-8-sig"))["profiles"]["plan2"]
    groups = list(policy["work_groups"])
    labels = dict(zip(groups, LABELS))
    months = defaultdict(list)
    for r in rows:
        months[r["station_code"], int(r["work_date"][:4]), int(r["work_date"][5:7])].append(r)
    selected = select_stations(months, {r["station_code"] for r in rows}, *assumptions["pricing_years"])
    if len(selected) != 12:
        raise ValueError("The frozen complete-month cohort must contain 12 stations")
    amounts, stage_counts = {}, {}
    wage = Decimal(assumptions["daily_wage_krw"])
    payments = [0] + [money(wage * Decimal(str(rate))) for rate in policy["rates"]]
    daily_rows = 0
    for station in selected:
        for year in range(2020, 2026):
            for month in range(1, 13):
                days = earliest_valid_days(months[station, year, month], 20)
                for group in groups:
                    values = {scenario: [] for scenario in SCENARIOS}
                    counts = {scenario: Counter() for scenario in SCENARIOS}
                    for row in days:
                        scores = {k: number(row[k]) for k in ["S_R", "S_W", "S_H", "S_AI1", "S_AI2"]}
                        grades = [sum(weighted(scores, weights[group][h]) >= cutoff
                                      for cutoff in policy["work_groups"][group][h]) for h in ["R1", "R2"]]
                        for scenario, grade in zip(SCENARIOS, [*grades, max(grades)]):
                            values[scenario].append(payments[grade])
                            counts[scenario][grade] += 1
                        daily_rows += 1
                    for scenario in SCENARIOS:
                        key = station, year, month, group, scenario
                        amounts[key] = sum(values[scenario])
                        stage_counts[key] = counts[scenario]

    def contracts(start_month, years, scenario):
        for year in years:
            window = periods(year, start_month)
            for station in selected:
                for group in groups:
                    counts = sum((stage_counts[station, y, m, group, scenario] for y, m in window), Counter())
                    assert sum(counts.values()) == 240
                    yield dict(scenario=scenario, start_year=year, start_month=start_month,
                        end_year=window[-1][0], end_month=window[-1][1], station_code=station,
                        work_group=group, insured_workdays=240,
                        potential_payout_krw=sum(amounts[station, y, m, group, scenario] for y, m in window),
                        **{f"stage_{k}_days": counts[k] for k in range(4)})

    calendar_contracts = [r for scenario in SCENARIOS for r in contracts(1, range(2020, 2026), scenario)]
    summary = []
    for scenario in SCENARIOS:
        for group in groups:
            values = [r["potential_payout_krw"] for r in calendar_contracts if r["scenario"] == scenario and r["work_group"] == group]
            summary.append(dict(scenario=scenario, work_group=group, label=labels[group],
                contract_months=12, insured_workdays=240, **summarize(values, assumptions)))
    main = [r for r in summary if r["scenario"] == assumptions["proposal_scenario"]]
    if assumptions["installment_count"] != 12 or Decimal(assumptions["installment_surcharge_rate"]) != 0:
        raise ValueError("This plan requires 12 installments with no additional installment loading")
    installments = []
    for row in summary:
        plan = installment_plan(row["annual_sales_proposal_krw"], 12, assumptions["installment_rounding_unit_krw"])
        row.update(installment_count=12, installments_1_to_11_krw=plan[0], installment_12_krw=plan[-1],
                   installment_total_krw=sum(plan))
        installments.extend(dict(scenario=row["scenario"], work_group=row["work_group"], label=row["label"],
            installment_no=i + 1, amount_krw=amount, annual_sales_proposal_krw=row["annual_sales_proposal_krw"])
            for i, amount in enumerate(plan))
    flat = flat_start_month_prices({r["work_group"]: r["annual_sales_proposal_krw"] for r in main})
    rolling_contracts, rolling_summary = [], []
    for start in range(1, 13):
        for scenario in SCENARIOS:
            candidates = list(contracts(start, range(2020, 2025), scenario))
            rolling_contracts.extend(candidates)
            for group in groups:
                values = [r["potential_payout_krw"] for r in candidates if r["work_group"] == group]
                stats = summarize(values, assumptions)
                rolling_summary.append(dict(start_month=start, scenario=scenario, work_group=group, label=labels[group],
                    complete_contract_samples=len(values), insured_workdays=240,
                    observed_mean_potential_payout_krw=stats["mean_potential_payout_krw"],
                    observed_max_potential_payout_krw=stats["max_potential_payout_krw"]))
    write_csv(out / "annual_pricing_summary.csv", summary)
    write_csv(out / "annual_calendar_contracts.csv", calendar_contracts)
    write_csv(out / "annual_prices_by_start_month.csv", flat)
    write_csv(out / "annual_installments.csv", installments)
    write_csv(out / "annual_rolling_summary.csv", rolling_summary)
    write_csv(out / "annual_rolling_contracts.csv", rolling_contracts)
    report = dict(version=assumptions["version"], algorithm=manifest["algorithm"], assumptions=assumptions,
        stations=selected, pricing_calendar_years=[2020, 2025], calendar_samples_per_group_scenario=72,
        rolling_start_years=[2020, 2024], rolling_samples_per_start_group_scenario=60,
        rolling_windows_overlap=True, annual_price_independent_of_start_month=True,
        claim_reason_data_available=False, published_tariff=False,
        daily_group_rows=daily_rows, calendar_contract_rows=len(calendar_contracts),
        rolling_contract_rows=len(rolling_contracts), flat_price_rows=len(flat),
        source_hashes=dict(inputs=manifest["snapshot_sha256"], thresholds=digest(policy_path),
            weights=digest(weights_path), assumptions=digest(assumptions_path)),
        scope="Reason-specific weather scenarios plus max weather rating reference. Not actual claims or a fitted reason-mix tariff.",
        schedule="First 20 valid-score dates each month, selected chronologically; not a production registration rule.",
        limitations=["No weather-dependent missingness correction or actual cancellation labels.",
            "Calendar-year pooled tariff differs from the start-month-specific rolling mean/max.",
            "Monthly equivalent is not the installment amount; the installment schedule has an exact final adjustment.",
            "No extra installment fee or measured collection-cost increase is included."])
    (out / "annual_pricing_report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    def table(headers, values):
        return "| " + " | ".join(headers) + " |\n| " + " | ".join(["---"] * len(headers)) + " |\n" + "\n".join(
            "| " + " | ".join(str(v) for v in row) + " |" for row in values)
    main_table = table(["작업군", "연 평균 잠재 보험금", "연간 판매 제안가", "1~11회 납부액(매회)", "12회 납부액"],
        [[r["label"], *[f'{r[k]:,}' for k in ["mean_potential_payout_krw", "annual_sales_proposal_krw", "installments_1_to_11_krw", "installment_12_krw"]]] for r in main])
    scenario_table = table(["작업군", "R1만 적용 시 연 제안가", "R2만 적용 시 연 제안가", "보수적 상한 참고 제안가"],
        [[labels[g], *[f'{next(r["annual_sales_proposal_krw"] for r in summary if r["work_group"] == g and r["scenario"] == s):,}' for s in SCENARIOS]] for g in groups])
    maximum_table = table(["시작월", *[labels[g] for g in groups]],
        [[f"{m}월", *[f'{next(r["observed_max_potential_payout_krw"] for r in rolling_summary if r["start_month"] == m and r["work_group"] == g and r["scenario"] == "WEATHER_UPPER_REFERENCE"):,}' for g in groups]] for m in range(1, 13)])
    note = """# 1년 가입 보험료·잠재 보험금 산출표

단위: 원. 1년 가입·월 20일·총 240작업일·고정 보장기준액 142,300원·동일 작업군 시나리오다.

## 연간 고정 보험료 참고안

아래는 **기상조건의 보수적 상한 시나리오**다. 취소 사유별 실제 보험금 예측치가 아니다. 2020~2025년 12개 관측소의 72개 달력연도 계약을 동일 비중으로 평균해 작업군별 하나의 연간 요율을 제안한다. 1~12월 어느 달에 가입해도 같은 제안가다. 1년 계약의 보험료를 12회 분납하며 첫 11회는 100원 단위로 올림하고 12회는 연간 금액의 잔액으로 정산한다. 분납 추가 할증은 0원으로 가정했다. 가입월이 1회이며 달력 1~11월을 뜻하지 않는다.

""" + main_table + "\n\n## 사유별 고정 시나리오 비교\n\n각각 모든 날에 R1 또는 R2만 적용한 가정이다. 사유 선택에 따른 실제 취소 분포를 학습한 값이 아니다. 사유 비율 자료 없이 R1/R2 제안가를 임의 평균하지 않는다.\n\n" + scenario_table + "\n\n## 시작월별 과거 최대 잠재 보험금(보수적 상한 참고)\n\n2020~2024년 시작, 각 시작월 60개 관측소·연도 계약의 연속 12개월 합계다. 위 달력연도 최대와 표본·기간이 다르다. 시작월이 다른 창은 겹치며 독립 표본이 아니다. 미래 최대나 약관 한도가 아니다.\n\n" + maximum_table + """

## 산식·주의할 구분

연간 제안가 = 1,000원 단위 올림[(반올림 전 연 평균 잠재 보험금 × 1.20 + 2,000원) ÷ 0.80]. 고정비 2,000원은 연간 계약당 한 번만 반영한다. 위험할증·사업비는 기존 기획 가정이며 검증된 판매 요율이 아니다.

보수적 상한은 각 날짜의 가상 R1 지급액과 가상 R2 지급액 중 큰 값이다. 실제 접수에서 두 지수를 계산해 큰 값을 지급한다는 뜻이 아니다. 실제 지급은 선택한 사유 지수 하나만 적용한다. 입력 표본 안에서 사유별 지급액의 상한 참고로 사용하며, 실제 취소 빈도·사유 분포를 확보하기 전까지 사유 선택 상품의 확정 기대보험금/판매요율로 제시하지 않는다.

자료는 모든 월에 유효일 20개 이상인 12개 관측소에 한정한다. 각 월 시간순 첫 유효일 20개를 선택했으므로 실제 사전 등록 작업일정과 다르며 결측 선택 편향이 남는다. 60일 모두 한 가지 작업을 하던 이전 예시를 연 240일 동일 작업군으로 확장한 연구 시나리오다. 혼합 작업자는 실제 일정으로 다시 계산해야 한다.

현재 기획은 1년 가입·12개월 분납이다. 월 단위 재가입 상품은 아니다. 12회 납부 합계는 기존 연간 제안가와 정확히 같다. 실제 수납·미납·중도해지·갱신 처리는 보험 서버에서 별도로 구현해야 한다. 여섯 표는 동일 작업군 비교용이며 혼합 작업자의 보험료를 뜻하지 않는다.
"""
    (out / "ANNUAL_PRICING_TABLES.md").write_text(note, encoding="utf-8", newline="\n")
    print(json.dumps(main, ensure_ascii=False, indent=2))
    return summary, flat, rolling_summary


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path)
    run(parser.parse_args().output_dir)
