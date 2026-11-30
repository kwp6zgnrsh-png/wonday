"""Check payout boundaries, cancellation gating, missing data and calibration tails."""

import csv
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from payout_rules import evaluate_claim, weather_rate
from build_payout_rules import GROUPS, fit_rule, load_base, nearest_entry, season, tail_threshold

RULE = {"R1": [40, 50, 60], "R2": [90, 95, 98]}


class PayoutRulesTests(unittest.TestCase):
    def test_inclusive_boundaries_and_highest_single_rate(self):
        for r1, r2, rate in ((39.999999, 89.999999, 0), (40, 0, .3),
                              (50, 0, .6), (60, 0, 1), (0, 90, .3),
                              (0, 95, .6), (0, 98, 1), (50, 90, .6),
                              (60, 98, 1), (0, 0, 0)):
            with self.subTest(r1=r1, r2=r2):
                result = evaluate_claim(RULE, r1, r2, True, 120000)
                self.assertEqual(result["rate"], rate)
                self.assertEqual(result["amount_krw"], int(120000 * rate))

    def test_full_and_graded_have_same_entry_days_but_different_amounts(self):
        for r1 in (0, 39.999999, 40, 49.999999, 50, 60, 100):
            for r2 in (0, 89.999999, 90, 95, 98, 100):
                self.assertEqual(bool(weather_rate(RULE, r1, r2)), bool(weather_rate(RULE, r1, r2, "full")))
        self.assertEqual(evaluate_claim(RULE, 40, 0, True, 120000, "full")["amount_krw"], 120000)
        self.assertEqual(evaluate_claim(RULE, 40, 0, True, 120000)["amount_krw"], 36000)

    def test_cancellation_and_missing_weather_are_distinct(self):
        self.assertEqual(evaluate_claim(RULE, 100, 100, False, 120000)["amount_krw"], 0)
        unconfirmed = evaluate_claim(RULE, 100, 100, None, 120000)
        self.assertEqual((unconfirmed["status"], unconfirmed["amount_krw"]), ("pending", None))
        for r1, r2 in ((None, 100), (100, ""), (None, None)):
            result = evaluate_claim(RULE, r1, r2, True, 120000)
            self.assertEqual((result["reason"], result["amount_krw"]), ("missing_weather", None))

    def test_invalid_scores_are_not_treated_as_normal_weather(self):
        for invalid in ("nan", "inf", -1, 101, True):
            with self.assertRaises(ValueError):
                weather_rate(RULE, invalid, 0)
        for invalid in (-1, 0, float("nan"), True):
            with self.assertRaises(ValueError):
                evaluate_claim(RULE, 60, 0, True, invalid)
        with self.assertRaises(ValueError):
            evaluate_claim(RULE, 60, 0, 1, 120000)

    def test_krw_rounding(self):
        self.assertEqual(evaluate_claim(RULE, 40, 0, True, 120005)["amount_krw"], 36002)

    def test_thresholds_must_be_strictly_increasing(self):
        for invalid in ([40, 40, 60], [40, 50], [40, 50, 101]):
            with self.assertRaises(ValueError):
                weather_rate({"R1": invalid, "R2": [90, 95, 98]}, 0, 0)

    def test_selected_30_60_90_rates_cap_both_hazards_at_108000(self):
        rule = {**RULE, "rates": [.3, .6, .9]}
        for r1, r2, expected in ((40, 0, 36000), (50, 0, 72000), (60, 0, 108000),
                                  (0, 98, 108000), (100, 100, 108000)):
            with self.subTest(r1=r1, r2=r2):
                self.assertEqual(evaluate_claim(rule, r1, r2, True, 120000)["amount_krw"], expected)
        self.assertEqual(weather_rate(RULE, 100, 100), 1.0)
        for r1, expected in ((40, 42690), (50, 85380), (60, 128070)):
            self.assertEqual(evaluate_claim(rule, r1, 0, True, 142300)["amount_krw"], expected)

    def test_custom_rates_are_strictly_increasing_and_bounded(self):
        for invalid in ([.3,.6], [.3,.6,1.1], [.3,.6,.6], [0,.6,.9], [.3,.6,float("nan")]):
            with self.subTest(rates=invalid), self.assertRaises(ValueError):
                weather_rate({**RULE, "rates": invalid}, 60, 98)


class CalibrationTests(unittest.TestCase):
    def test_tail_fit_respects_nonempty_high_tail_instead_of_zero_hits(self):
        self.assertEqual(tail_threshold([40, 41, 42], 40, .1), 42)
        with self.assertRaises(ValueError):
            tail_threshold([40, 40], 40, .1)

    def test_entry_counts_union_and_not_sum_of_hazard_hits(self):
        pairs = [(10, 95), (80, 95), (70, 10), (20, 0)]
        threshold = nearest_entry(pairs, 2)
        self.assertEqual(sum(a >= threshold or b >= 90 for a, b in pairs), 2)

    def test_fitted_hazards_each_have_three_nested_nonempty_tails(self):
        pairs = [(i / 10, i / 10 if i >= 995 else 0) for i in range(1001)]
        rule = fit_rule(pairs)
        for index in ("R1", "R2"):
            self.assertLess(rule[index][0], rule[index][1])
            self.assertLess(rule[index][1], rule[index][2])
            counts = rule["training_hazard_counts"][index]
            self.assertTrue(counts[0] >= counts[1] >= counts[2] > 0)

    def test_infeasible_fixed_heat_target_is_explicit(self):
        with self.assertRaisesRegex(ValueError, "R2 alone"):
            fit_rule([(50, 95)] * 100)

    def test_calendar_seasons(self):
        for month, expected in ((1, "겨울"), (3, "봄"), (6, "여름"), (9, "가을"), (12, "겨울")):
            self.assertEqual(season(f"2024-{month:02}-01"), expected)

    def test_source_rejects_duplicate_or_missing_work_group_scenarios(self):
        rows = []
        for p in ("plan1", "plan2", "plan3"):
            for group in GROUPS:
                rows.append(dict(period="train", work_date="2020-01-01", station_code="001",
                                 work_start="08:00", work_end="17:00", is_mountain="False",
                                 weight_profile=p, work_group_id=group, algorithm="model", comparison_model_id="v1",
                                 station_name="station"))
        with TemporaryDirectory() as tmp:
            path = Path(tmp) / "input.csv"

            def write(items):
                with path.open("w", newline="", encoding="utf-8") as f:
                    writer = csv.DictWriter(f, fieldnames=list(rows[0]))
                    writer.writeheader()
                    writer.writerows(items)

            write(rows)
            self.assertEqual(len(load_base(path)[0]), 1)
            for invalid in (rows[:-1], rows + rows[:1]):
                write(invalid)
                with self.assertRaises(ValueError):
                    load_base(path)


if __name__ == "__main__":
    unittest.main()
