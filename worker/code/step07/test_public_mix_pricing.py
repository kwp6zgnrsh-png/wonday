from decimal import Decimal
import json
from pathlib import Path
import unittest

from build_public_mix_pricing import exposure_shares, quote
from common import read

HERE = Path(__file__).resolve().parent


class PublicMixPricingTests(unittest.TestCase):
    def test_weight_existing_premiums_without_adding_expenses_again(self):
        weights = {'harvest': Decimal('.75'), 'planting': Decimal('.25')}
        rows = [dict(scenario='S', work_group='harvest', mean_potential_payout_unrounded='10000.1',annual_sales_proposal_krw='18000'),
                dict(scenario='S', work_group='planting', mean_potential_payout_unrounded='30000.1',annual_sales_proposal_krw='48000')]
        a = dict(risk_loading='0.20', variable_expense_ratio='0.20',
                 fixed_expense_per_contract_krw=2000, round_up_unit_krw=1000)
        result = quote(weights, rows, a, 'S')
        self.assertEqual(Decimal(result['annual_mean_potential_unrounded']), Decimal('15000.1'))
        self.assertEqual(result['annual_sales_proposal_krw'], 26000)
        self.assertEqual(result['installment_total_krw'], 26000)
        self.assertEqual(Decimal(result['weighted_existing_premiums_unrounded']),Decimal('25500'))
        with self.assertRaises(ValueError): quote({'harvest': Decimal(1)}, rows, a, 'S')

    def test_public_exposures_are_hired_hours_times_area_not_equal_crop_weights(self):
        rows = read(HERE/'public_mix_reference/crop_exposures_2024.csv')
        groups = list(dict.fromkeys(r['work_group'] for r in rows))
        shares, hours = exposure_shares(rows, groups)
        # Published field harvest count independently sums 28 transcribed source rows.
        self.assertEqual(hours['OPEN_FIELD_HARVEST'], Decimal('14756373.0'))
        self.assertLess(abs(sum(shares.values())-1), Decimal('1e-20'))
        self.assertEqual(len({r['crop'] for r in rows}), 28)
        with self.assertRaises(ValueError): exposure_shares(rows + [rows[0]], groups)
        broken = [dict(r) for r in rows]
        broken[0]['hired_hours_per_10a'] = 'NaN'
        with self.assertRaises(ValueError): exposure_shares(broken, groups)


if __name__ == '__main__': unittest.main()
