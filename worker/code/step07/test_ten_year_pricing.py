"""Contract aggregation, annual wrap and explicit price assumptions."""
from decimal import Decimal
import unittest
from price_ten_year_contracts import contract_loss, proposed_price


class TenYearPricingTests(unittest.TestCase):
    def test_months_get_equal_workdays_despite_different_sample_sizes(self):
        monthly = {1: {'total_payment': 100, 'rows': 10},
                   2: {'total_payment': 4000, 'rows': 100},
                   3: {'total_payment': 900, 'rows': 10}}
        self.assertEqual(contract_loss(monthly, 1, 20), Decimal(2800))

    def test_year_end_wraps_to_january_and_february(self):
        monthly = {12: {'total_payment': 100, 'rows': 10},
                   1: {'total_payment': 200, 'rows': 10},
                   2: {'total_payment': 300, 'rows': 10}}
        self.assertEqual(contract_loss(monthly, 12, 20), Decimal(1200))

    def test_fixed_cost_is_per_contract_and_ceil_is_not_nearest_rounding(self):
        assumptions = {'risk_loading': '.2', 'variable_expense_ratio': '.2',
                       'fixed_expense_per_contract_krw': 2000, 'round_up_unit_krw': 1000}
        self.assertEqual(proposed_price(Decimal(0), assumptions), 3000)
        self.assertEqual(proposed_price(Decimal(10000), assumptions), 18000)

    def test_invalid_expense_and_nonfinite_loss_rejected(self):
        assumptions = {'risk_loading': '.2', 'variable_expense_ratio': '1',
                       'fixed_expense_per_contract_krw': 2000, 'round_up_unit_krw': 1000}
        with self.assertRaises(ValueError):
            proposed_price(Decimal(100), assumptions)
        assumptions['variable_expense_ratio'] = '.2'
        with self.assertRaises(ValueError):
            proposed_price(Decimal('NaN'), assumptions)


if __name__ == '__main__':
    unittest.main()
