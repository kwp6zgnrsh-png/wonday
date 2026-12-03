from decimal import Decimal
import unittest
from build_profitability import underwriting


class ProfitabilityTests(unittest.TestCase):
    def test_expenses_and_margin_use_premium_not_claim_cost_as_denominator(self):
        r=underwriting(139000,'90376.46344679437129361263775','.2',2000)
        self.assertEqual(r['assumed_expenses_krw'],29800)
        self.assertEqual(r['expected_underwriting_profit_krw'],18824)
        self.assertEqual(Decimal(r['underwriting_margin']),Decimal(r['profit_unrounded'])/139000)
        self.assertIsNone(r['capital_roi'])

    def test_break_even_and_stress_can_produce_losses(self):
        self.assertEqual(underwriting(139000,109200,'.2',2000)['expected_underwriting_profit_krw'],0)
        self.assertLess(underwriting(139000,120000,'.2',2000)['expected_underwriting_profit_krw'],0)
        with self.assertRaises(ValueError):underwriting(139000,'NaN','.2',2000)
        with self.assertRaises(ValueError):underwriting(0,100,'.2',2000)


if __name__=='__main__':unittest.main()
