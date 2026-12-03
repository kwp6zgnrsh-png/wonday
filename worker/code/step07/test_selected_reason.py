from pathlib import Path
import unittest
from unittest.mock import patch
from common import read
import score_ecod_weather as scoring
from step06.payout_rules import evaluate_selected_claim


class SelectedReasonTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.loaded = scoring.resources()
        cls.row = read(Path(__file__).parent/'reference/ecod_query_features.csv.gz')[0]

    def test_only_selected_scorer_runs_and_irrelevant_invalid_features_are_ignored(self):
        for reason, target, own, other in [('HEAT','R2','AI2','AI1'),('RAIN_WIND','R1','AI1','AI2')]:
            row = dict(self.row, cancellation_reason=reason)
            for k in self.loaded['models'][other]['columns']:
                row[k] = 'invalid-unselected-input'
            row['S_W' if target == 'R2' else 'S_H'] = 'invalid-unselected-input'
            with patch.object(scoring,'score',wraps=scoring.score) as spy:
                result = scoring.predict_records([row], 'OPEN_FIELD_HARVEST', loaded=self.loaded, cancellation=True)[0]
            self.assertEqual(spy.call_count, 1)
            self.assertIs(spy.call_args.args[1], self.loaded['models'][own])
            self.assertIsNone(result['R1' if target == 'R2' else 'R2'])
            self.assertIsNone(result['S_'+other])
            self.assertIsNotNone(result[target])

    def test_missing_selected_feature_is_pending_not_fallback_to_other_index(self):
        row = dict(self.row, work_mean_humidity_pct='', S_W=100, S_H=100)
        with patch.object(scoring,'score',wraps=scoring.score) as spy:
            result = scoring.predict_records([row], 'OPEN_FIELD_HARVEST', loaded=self.loaded,
                cancellation=True, cancellation_reason='HEAT')[0]
        self.assertEqual(spy.call_count, 0)
        self.assertEqual(result['claim_reason'], 'missing_weather')
        self.assertIsNone(result['claim_amount_krw'])

    def test_reason_is_required_and_cannot_be_chosen_by_target_or_score(self):
        with self.assertRaisesRegex(ValueError,'cancellation_reason'):
            scoring.predict_records([self.row], 'OPEN_FIELD_HARVEST', loaded=self.loaded)
        with self.assertRaisesRegex(ValueError,'TARGET_INDEX_MISMATCH'):
            scoring.predict_records([dict(self.row, cancellation_reason='HEAT',target_index='R1')],
                'OPEN_FIELD_HARVEST', loaded=self.loaded)

    def test_missing_rainfall_calibration_stays_pending_without_refitting(self):
        loaded=dict(self.loaded, calibrations={self.row['station_code']:{'train_start':'2016-01-01'}})
        row=dict(self.row,rain_full_score=False)
        result=scoring.predict_records([row],'OPEN_FIELD_HARVEST',loaded=loaded,cancellation=True,
            cancellation_reason='RAIN_WIND')[0]
        self.assertIsNone(result['S_R'])
        self.assertEqual(result['claim_reason'],'missing_weather')

    def test_boundaries_and_only_one_rate_are_applied(self):
        rule = self.loaded['policy']['work_groups']['OPEN_FIELD_HARVEST']
        for target, cutoffs in [('R1',[61.1,66.4,73]),('R2',[88,93.3,98.7])]:
            for score, amount in zip(cutoffs,[28460,56920,99610]):
                self.assertEqual(evaluate_selected_claim(rule,target,score,True,142300)['amount_krw'],amount)
            self.assertEqual(evaluate_selected_claim(rule,target,100,False,142300)['amount_krw'],0)
            self.assertEqual(evaluate_selected_claim(rule,target,100,None,142300)['status'],'pending')


if __name__ == '__main__': unittest.main()
