from decimal import Decimal
import unittest

from quarterly_payouts import calculate_payouts, reference_premium


class QuarterlyPayoutTests(unittest.TestCase):
    def test_known_stage_amounts_and_total(self):
        result=calculate_payouts([1,1,1],45,45,142300)
        self.assertEqual([result[f"stage_{s}_amount_krw"] for s in (30,60,90)],[42690,85380,128070])
        self.assertEqual(result["reference_potential_payout_krw"],256140)

    def test_reference_days_scale_but_are_not_raw_claim_counts(self):
        result=calculate_payouts([1,1,1],90,45,142300)
        self.assertEqual(result["reference_potential_payout_krw"],Decimal(128070))
        self.assertEqual(calculate_payouts([0,0,0],45,45,142300)["reference_potential_payout_krw"],0)

    def test_reject_overlap_and_unknown_denominator(self):
        for counts,n in (([1,1,1],2),([1,0,0],0),([-1,0,0],45)):
            with self.assertRaises(ValueError):
                calculate_payouts(counts,n,45,142300)

    def test_quarterly_premium_gross_up_and_rounding(self):
        raw,rounded=reference_premium(8500,.2,.15)
        self.assertEqual(raw,12000)
        self.assertEqual(rounded,12000)
        self.assertEqual(reference_premium("1847.00902934537246",.2,.15)[1],3000)
        self.assertEqual(reference_premium("126165.91079460269865",.2,.15)[1],179000)
        self.assertEqual(reference_premium(0,.2,.15)[1],0)

    def test_premium_rejects_invalid_expense_share(self):
        with self.assertRaises(ValueError):
            reference_premium(1000,.2,1)


if __name__=="__main__":
    unittest.main()
