from decimal import Decimal
from pathlib import Path
import json
import unittest

from build_annual_pricing import periods, summarize, flat_start_month_prices, installment_plan
from common import read


class AnnualPricingTests(unittest.TestCase):
    def test_installments_preserve_annual_total_and_settle_only_last_charge(self):
        for annual, regular, last in [(211000, 17600, 17400), (122000, 10200, 9800), (97000, 8100, 7900)]:
            plan = installment_plan(annual)
            self.assertEqual(plan[:11], [regular] * 11)
            self.assertEqual(plan[11], last)
            self.assertEqual(sum(plan), annual)

    def test_small_premiums_never_make_last_charge_negative(self):
        for annual in [13, 3000, 5000]:
            plan = installment_plan(annual)
            self.assertEqual(len(plan), 12)
            self.assertGreater(min(plan), 0)
            self.assertEqual(sum(plan), annual)
        for invalid in [-1, 0, 11, True, 3000.5]:
            with self.assertRaises(ValueError): installment_plan(invalid)

    def test_full_year_uses_each_season_once_and_crosses_year_boundary(self):
        for start in range(1, 13):
            window = periods(2024, start)
            self.assertEqual(len(window), 12)
            self.assertEqual({m for y, m in window}, set(range(1, 13)))
            self.assertLessEqual(window[-1][0], 2025)
        self.assertEqual(periods(2024, 7)[-1], (2025, 6))

    def test_annual_fixed_expense_is_charged_once_not_four_times(self):
        a = dict(risk_loading="0.20", variable_expense_ratio="0.20",
                 fixed_expense_per_contract_krw=2000, round_up_unit_krw=1000)
        stats = summarize([0, 100000], a)
        self.assertEqual(stats["annual_sales_proposal_krw"], 78000)
        self.assertEqual(stats["mean_potential_payout_krw"], 50000)
        self.assertEqual(stats["max_potential_payout_krw"], 100000)
        with self.assertRaises(ValueError): summarize([], a)

    def test_flat_price_does_not_depend_on_start_month(self):
        prices = flat_start_month_prices({"harvest": 211000, "facility": 97000})
        for group in ["harvest", "facility"]:
            self.assertEqual(len({r["annual_sales_proposal_krw"] for r in prices if r["work_group"] == group}), 1)

    def test_published_contracts_are_complete_and_upper_reference_is_pointwise_bound(self):
        root = Path(__file__).resolve().parents[2] / "docs/step07/annual_results"
        if not root.exists(): self.skipTest("Build annual pricing first")
        contracts = read(root / "annual_calendar_contracts.csv")
        by_key = {}
        for row in contracts:
            self.assertEqual(sum(int(row[f"stage_{k}_days"]) for k in range(4)), 240)
            key = row["station_code"], row["start_year"], row["work_group"]
            by_key.setdefault(key, {})[row["scenario"]] = int(row["potential_payout_krw"])
        for values in by_key.values():
            self.assertGreaterEqual(values["WEATHER_UPPER_REFERENCE"], max(values["R1_ONLY"], values["R2_ONLY"]))
            self.assertLessEqual(values["WEATHER_UPPER_REFERENCE"], values["R1_ONLY"] + values["R2_ONLY"])
        for row in read(root / "annual_pricing_summary.csv"):
            amounts = [int(r["potential_payout_krw"]) for r in contracts if r["work_group"] == row["work_group"] and r["scenario"] == row["scenario"]]
            self.assertEqual(len(amounts), 72)
            self.assertEqual(Decimal(row["mean_potential_payout_unrounded"]), Decimal(sum(amounts)) / 72)
            self.assertEqual(int(row["max_potential_payout_krw"]), max(amounts))


if __name__ == "__main__": unittest.main()
