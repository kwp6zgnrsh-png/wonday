"""Check payout boundaries, cancellation gating, missing data and KRW rounding."""

import unittest

from payout_rules import evaluate_claim, weather_rate

RULE = {"R1": [40, 50, 60], "R2": [90, 95, 98], "rates": [.2, .4, .7]}


class PayoutRulesTests(unittest.TestCase):
    def test_inclusive_boundaries_and_highest_single_rate(self):
        for r1, r2, rate in ((39.999999, 89.999999, 0), (40, 0, .2),
                              (50, 0, .4), (60, 0, .7), (0, 90, .2),
                              (0, 95, .4), (0, 98, .7), (50, 90, .4),
                              (60, 98, .7), (0, 0, 0)):
            with self.subTest(r1=r1, r2=r2):
                result = evaluate_claim(RULE, r1, r2, True, 120000)
                self.assertEqual(result["rate"], rate)
                self.assertEqual(result["amount_krw"], int(120000 * rate))

    def test_full_and_graded_have_same_entry_days_but_different_amounts(self):
        for r1 in (0, 39.999999, 40, 49.999999, 50, 60, 100):
            for r2 in (0, 89.999999, 90, 95, 98, 100):
                self.assertEqual(bool(weather_rate(RULE, r1, r2)), bool(weather_rate(RULE, r1, r2, "full")))
        self.assertEqual(evaluate_claim(RULE, 40, 0, True, 120000, "full")["amount_krw"], 120000)
        self.assertEqual(evaluate_claim(RULE, 40, 0, True, 120000)["amount_krw"], 24000)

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
        self.assertEqual(evaluate_claim(RULE, 60, 0, True, 120005)["amount_krw"], 84004)

    def test_thresholds_must_be_strictly_increasing(self):
        for invalid in ([40, 40, 60], [40, 50], [40, 50, 101]):
            with self.assertRaises(ValueError):
                weather_rate({"R1": invalid, "R2": [90, 95, 98]}, 0, 0)

    def test_custom_rates_are_strictly_increasing_and_bounded(self):
        for invalid in ([.3,.6], [.3,.6,1.1], [.3,.6,.6], [0,.6,.9], [.3,.6,float("nan")]):
            with self.subTest(rates=invalid), self.assertRaises(ValueError):
                weather_rate({**RULE, "rates": invalid}, 60, 98)



if __name__ == "__main__":
    unittest.main()
