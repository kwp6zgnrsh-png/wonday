import math
import unittest
from build_if_payout import band, cause_expectation, calculate, CUTS, R2_CUTS

class LatestTermsTests(unittest.TestCase):
    def test_cost_conditions_and_rounding(self):
        from build_if_payout import quote_premium
        raw, rounded = quote_premium(10000, .20, .15)
        adjusted, adjusted_rounded = quote_premium(10000, .15, .10)
        self.assertAlmostEqual(raw, 10000 * 1.20 / .85)
        self.assertAlmostEqual(adjusted, 10000 * 1.15 / .90)
        self.assertEqual((rounded, adjusted_rounded), (15000, 13000))
        self.assertEqual(quote_premium(0, .15, .10), (0, 0))
        self.assertEqual(quote_premium(10000, 0, 0), (10000, 10000))
        self.assertEqual(quote_premium(10000, .25, .20), (15625, 16000))

    def test_invalid_cost_conditions(self):
        from build_if_payout import quote_premium
        for risk, expense in [(-.1, .1), (.1, -.1), (.1, 1), (.1, 2), (math.nan, .1), (.1, math.inf)]:
            with self.assertRaises(ValueError):
                quote_premium(10000, risk, expense)

    def test_threshold_boundaries(self):
        for cuts in CUTS + [R2_CUTS]:
            for stage, cut in enumerate(cuts, 1):
                self.assertEqual(band(cut, cuts), stage)
                self.assertEqual(band(math.nextafter(cut, -math.inf), cuts), stage-1)

    def test_cause_expectation_is_not_double_payment(self):
        self.assertEqual(cause_expectation(42690, 85380), 64035)
        self.assertEqual(cause_expectation(42690, 0), 42690)
        self.assertEqual(cause_expectation(0, 0), 0)

    def test_missing_index_excludes_common_exposure(self):
        from build_if_payout import GROUPS
        f = dict(station_code='x', work_date='2024-01-01', work_start='08:00', work_end='17:00', is_mountain='False', period='validation', S_AI1='0', S_AI2='0')
        e = dict(f, S_R='0', S_W='0', S_H='0')
        for g in GROUPS:
            e[f'2안_{g}_R1'] = '0'
        e['2안_6개 작업군 공통_R2'] = '0'
        self.assertEqual(len(calculate([f], [e])), 6)
        f['S_AI2'] = ''
        self.assertEqual(calculate([f], [e]), [])

    def test_duplicate_keys_rejected(self):
        r = dict(station_code='x', work_date='2024-01-01', work_start='08:00', work_end='17:00', is_mountain='False')
        with self.assertRaises(ValueError):
            calculate([r, r], [r])

if __name__ == '__main__':
    unittest.main()
