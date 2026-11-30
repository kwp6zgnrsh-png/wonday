import json
from pathlib import Path
import unittest
from build_shared_payout_rules import shared_policy
from payout_rules import weather_rate,evaluate_claim


class SharedPolicyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        here=Path(__file__).parent
        legacy=json.loads((here/'adopted_payout_rules.json').read_text(encoding='utf-8-sig'))
        weights=json.loads((here.parent/'step05/weights.json').read_text(encoding='utf-8-sig'))
        cls.config=shared_policy(legacy,weights,'legacy','weights')

    def test_identical_scores_receive_identical_rates_across_groups(self):
        rules=list(self.config['work_groups'].values())
        self.assertEqual(len(rules),6)
        for r1,r2,expected in [(60,87,0),(61.1,0,.2),(66.4,0,.4),(73,0,.7),(0,88,.2),(0,93.3,.4),(0,98.7,.7)]:
            self.assertEqual({weather_rate(r,r1,r2) for r in rules},{expected})

    def test_lower_rain_sensitivity_can_reduce_payout(self):
        rule=self.config['work_groups']['FACILITY_HARVEST']
        self.assertEqual(weather_rate(rule,26.5,0),0)
        self.assertEqual(weather_rate(rule,63.5,0),.2)
        self.assertEqual(weather_rate(rule,63.5,90),.2)  # no double payment

    def test_missing_and_cancellation_contract_remain_enforced(self):
        rule=self.config['work_groups']['FACILITY_HARVEST']
        self.assertIsNone(weather_rate(rule,None,99))
        self.assertEqual(evaluate_claim(rule,99,99,False,142300)['amount_krw'],0)
        self.assertEqual(evaluate_claim(rule,99,99,True,142300)['amount_krw'],99610)

    def test_group_rules_are_independent_objects(self):
        from copy import deepcopy
        config=deepcopy(self.config)
        config['work_groups']['FACILITY_HARVEST']['R1'][0]=1
        self.assertEqual(config['work_groups']['OPEN_FIELD_HARVEST']['R1'][0],61.1)


if __name__=='__main__':unittest.main()
