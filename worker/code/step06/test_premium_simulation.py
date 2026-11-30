"""Premium funding, scale and sensitivity checks with independently known values."""

from decimal import Decimal
import unittest

from premium_simulation import price


class PremiumTests(unittest.TestCase):
    def test_known_gross_up_and_rounding_example(self):
        result = price(100000, 100, 1, .2, .2, 100000)
        self.assertEqual(result["unrounded_annual_premium_krw"], Decimal("151250"))
        self.assertEqual(result["annual_premium_krw"], 152000)
        self.assertEqual(result["cohort_rounding_surplus_krw"], 60000)

    def test_cohort_budget_reconciles_after_premium_percentage_expenses(self):
        r = price("129980.75848798959", 1000, 1, .2, .15, 1200000)
        expenses = (r["cohort_expected_claims_krw"] + r["cohort_risk_loading_krw"]
                    + r["cohort_variable_expenses_krw"] + r["shared_fixed_expense_krw"])
        self.assertLess(abs(r["cohort_collected_premium_krw"] - expenses - r["cohort_rounding_surplus_krw"]), Decimal("0.00001"))

    def test_subscriber_count_does_not_discount_expected_claims(self):
        small = price(100000, 10, 1, .2, .15, 1200000)
        large = price(100000, 1000, 1, .2, .15, 1200000)
        self.assertEqual(small["expected_claims_per_person_krw"], large["expected_claims_per_person_krw"])
        self.assertEqual(small["risk_loading_per_person_krw"], large["risk_loading_per_person_krw"])
        self.assertGreater(small["annual_premium_krw"], large["annual_premium_krw"])
        no_fixed_small = price(100000, 10, 1, .2, .15, 0)
        no_fixed_large = price(100000, 1000, 1, .2, .15, 0)
        self.assertEqual(no_fixed_small["annual_premium_krw"], no_fixed_large["annual_premium_krw"])

    def test_zero_claim_scenario_still_funds_assumed_fixed_expense(self):
        r = price(100000, 100, 0, .2, .2, 100000)
        self.assertEqual(r["expected_claims_per_person_krw"], 0)
        self.assertEqual(r["unrounded_annual_premium_krw"], 1250)
        zero = price(100000, 100, 0, .2, .2, 0)
        self.assertEqual(zero["annual_premium_krw"], 0)
        self.assertIsNone(zero["illustrative_claims_to_premium_ratio"])

    def test_monotonic_cancellation_sensitivity(self):
        premiums = [price(100000, 1000, q, .2, .15, 1200000)["annual_premium_krw"] for q in (.5, .75, 1)]
        self.assertLess(premiums[0], premiums[1])
        self.assertLess(premiums[1], premiums[2])

    def test_invalid_inputs_cannot_generate_a_quote(self):
        invalid_cases = [(-1, 10, 1, .2, .15, 0), (1, 0, 1, .2, .15, 0),
                         (1, True, 1, .2, .15, 0), (1, 10, 1.1, .2, .15, 0),
                         (1, 10, 1, -.1, .15, 0), (1, 10, 1, .2, 1, 0),
                         (1, 10, 1, .2, .15, -1), (float("nan"), 10, 1, .2, .15, 0)]
        for inputs in invalid_cases:
            with self.subTest(inputs=inputs), self.assertRaises(ValueError):
                price(*inputs)


if __name__ == "__main__":
    unittest.main()
