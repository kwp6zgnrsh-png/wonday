"""Current policy source, reproducible generation and selected-claim regressions."""
from copy import deepcopy
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest

from build_shared_payout_rules import decision_policy, digest, shared_policy
from payout_rules import evaluate_selected_claim, selected_weather_rate

HERE = Path(__file__).parent


class SharedPolicyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.adopted = json.loads((HERE/'adopted_payout_rules.json').read_text(encoding='utf-8'))
        cls.weights = json.loads((HERE.parent/'step05/weights.json').read_text(encoding='utf-8-sig'))
        cls.config = shared_policy(cls.adopted, cls.weights,
                                   digest(HERE/'adopted_payout_rules.json'),
                                   digest(HERE.parent/'step05/weights.json'))

    def test_selected_boundaries_and_fixed_amounts_across_all_groups(self):
        cases = {'R1': [(0, 0), (61.099999, 0), (61.1, .2), (66.399999, .2),
                        (66.4, .4), (72.999999, .4), (73, .7), (100, .7)],
                 'R2': [(0, 0), (87.999999, 0), (88, .2), (93.299999, .2),
                        (93.3, .4), (98.699999, .4), (98.7, .7), (100, .7)]}
        amounts = {0: 0, .2: 28460, .4: 56920, .7: 99610}
        for group, rule in self.config['work_groups'].items():
            for target, values in cases.items():
                for score, rate in values:
                    with self.subTest(group=group, target=target, score=score):
                        self.assertEqual(selected_weather_rate(rule, target, score), rate)
                        result = evaluate_selected_claim(rule, target, score, True, 142300)
                        self.assertEqual(result['amount_krw'], amounts[rate])

    def test_missing_selected_weather_and_cancellation_states(self):
        for rule in self.config['work_groups'].values():
            for target in ('R1', 'R2'):
                self.assertEqual(evaluate_selected_claim(rule, target, None, True, 142300)['reason'],
                                 'missing_weather')
                self.assertEqual(evaluate_selected_claim(rule, target, 100, None, 142300)['reason'],
                                 'cancellation_unconfirmed')
                self.assertEqual(evaluate_selected_claim(rule, target, None, False, 142300)['amount_krw'], 0)

    def test_generator_reads_both_thresholds_from_adopted_source(self):
        changed = deepcopy(self.adopted)
        changed['thresholds'] = {'R1': [10, 20, 30], 'R2': [40, 50, 60]}
        generated = shared_policy(changed, self.weights, 'source', 'weights')
        for rule in generated['work_groups'].values():
            self.assertEqual(rule['R1'], [10, 20, 30])
            self.assertEqual(rule['R2'], [40, 50, 60])
            self.assertEqual(rule['rates'], self.adopted['rates'])

    def test_legacy_rates_and_invalid_policy_are_rejected(self):
        for change in ({'rates': [.3, .6, .9]}, {'thresholds': {'R1': [30, 20, 10], 'R2': [88, 93.3, 98.7]}},
                       {'decision_policy_version': 'old-version'}):
            adopted = deepcopy(self.adopted)
            adopted.update(change)
            with self.assertRaises(ValueError):
                shared_policy(adopted, self.weights, 'source', 'weights')

    def test_published_files_match_generated_policy_and_hash_chain(self):
        current = json.loads((HERE/'shared_payout_rules.json').read_text(encoding='utf-8'))
        self.assertEqual(self.config, current)
        selected = json.loads((HERE/'reason_selected_policy.json').read_text(encoding='utf-8'))
        self.assertEqual(selected, decision_policy(current, digest(HERE/'shared_payout_rules.json')))
        self.assertNotIn('missing_either_index', current['claim_policy'])
        self.assertFalse(current['claim_policy']['multiple_indices_per_claim'])

    def test_cli_rebuild_is_byte_identical_and_does_not_modify_inputs(self):
        inputs = [HERE/'adopted_payout_rules.json', HERE.parent/'step05/weights.json',
                  HERE/'shared_payout_rules.json', HERE/'reason_selected_policy.json']
        before = [digest(p) for p in inputs]
        with TemporaryDirectory() as folder:
            output, decision = Path(folder)/'shared.json', Path(folder)/'selected.json'
            subprocess.run([sys.executable, '-B', str(HERE/'build_shared_payout_rules.py'),
                            '--output', str(output), '--decision-output', str(decision)],
                           check=True, capture_output=True)
            self.assertEqual(output.read_bytes(), inputs[2].read_bytes())
            self.assertEqual(decision.read_bytes(), inputs[3].read_bytes())
        self.assertEqual(before, [digest(p) for p in inputs])

    def test_group_rules_are_independent_objects(self):
        config = deepcopy(self.config)
        config['work_groups']['FACILITY_HARVEST']['R1'][0] = 1
        self.assertEqual(config['work_groups']['OPEN_FIELD_HARVEST']['R1'][0], 61.1)


if __name__ == '__main__':
    unittest.main()
