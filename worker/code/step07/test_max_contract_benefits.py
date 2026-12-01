import unittest
from summarize_max_contract_benefits import contract_months, fixed_schedule, hindsight_schedule


class MaximumBenefitTests(unittest.TestCase):
    def test_real_months_wrap_year_not_seasonal_splice(self):
        self.assertEqual(contract_months(2024,12),[(2024,12),(2025,1),(2025,2)])

    def test_missing_fixed_date_is_not_zero_and_is_not_replaced(self):
        rows=[{'date':'2020-01-01','payment':10},{'date':'2020-01-03','payment':20}]
        self.assertIsNone(fixed_schedule(rows,2))

    def test_fixed_schedule_does_not_select_large_later_payment(self):
        rows=[{'date':f'2020-01-{d:02d}','payment':d} for d in range(1,4)]
        self.assertEqual([r['payment'] for r in fixed_schedule(rows,2)],[1,2])
        self.assertEqual([r['payment'] for r in hindsight_schedule(rows,2)],[3,2])

    def test_upper_scenario_requires_enough_observed_workdays(self):
        self.assertIsNone(hindsight_schedule([],20))


if __name__=='__main__':
    unittest.main()
