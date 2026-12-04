"""Build current shared payout rules from the adopted policy, without refitting."""
import argparse
from copy import deepcopy
import hashlib
import json
from pathlib import Path

from payout_rules import SELECTED_POLICY_VERSION, validate_thresholds

HERE = Path(__file__).resolve().parent
VERSION = 'plan2_shared_reference_heat88_20_40_70_v1'


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def shared_policy(adopted, weights, adopted_sha256, weights_sha256):
    """Validate one source of thresholds/rates and expand it to all plan2 groups."""
    if adopted.get('schema_version') != 2 or adopted.get('weight_profile') != 'plan2':
        raise ValueError('Expected current adopted plan2 policy schema_version=2')
    if adopted.get('decision_policy_version') != SELECTED_POLICY_VERSION:
        raise ValueError('Adopted decision policy version mismatch')
    rates = adopted['rates']
    if any(type(v) not in (int, float) for v in rates) or rates != [.2, .4, .7]:
        raise ValueError('Current adopted policy requires 20/40/70 percent rates')
    thresholds = adopted['thresholds']
    if set(thresholds) != {'R1', 'R2'}:
        raise ValueError('Expected R1 and R2 thresholds')
    for cuts in thresholds.values():
        validate_thresholds(cuts)
    groups = weights['profiles']['plan2']
    if len(groups) != 6 or adopted['reference_work_group'] not in groups:
        raise ValueError('Expected six work groups including the reference group')
    claim = adopted['claim_policy']
    if (claim.get('reason_to_target') != {'RAIN_WIND': 'R1', 'HEAT': 'R2'}
            or claim.get('missing_selected_index') != 'pending'
            or claim.get('multiple_indices_per_claim') is not False):
        raise ValueError('Expected employer-selected single-index claim policy')
    return dict(
        schema_version=1, rule_version=VERSION, status='research_design',
        weight_profile=adopted['weight_profile'], scheme=adopted['scheme'], rates=list(rates),
        work_start=adopted['work_start'], work_end=adopted['work_end'],
        claim_policy=deepcopy(claim), weights_sha256=weights_sha256,
        source_rule_sha256=adopted_sha256, source_rule_version=adopted['rule_version'],
        reference_work_group=adopted['reference_work_group'],
        threshold_policy=adopted['threshold_policy'],
        threshold_provenance=deepcopy(adopted['threshold_provenance']),
        work_groups={group: dict(R1=list(thresholds['R1']), R2=list(thresholds['R2']),
                                rates=list(rates)) for group in groups},
        interpretation=deepcopy(adopted['interpretation']))


def decision_policy(policy, policy_sha256):
    claim = policy['claim_policy']
    return dict(
        decision_policy_version=SELECTED_POLICY_VERSION,
        threshold_reference_version=policy['rule_version'],
        threshold_reference_sha256=policy_sha256,
        reason_to_target=deepcopy(claim['reason_to_target']),
        reason_source=claim['reason_source'],
        missing_selected_index=claim['missing_selected_index'],
        missing_unselected_index=claim['missing_unselected_index'],
        multiple_indices_per_claim=claim['multiple_indices_per_claim'], rates=list(policy['rates']))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--adopted-rules', '--legacy-rules', dest='adopted_rules', type=Path,
                        default=HERE/'adopted_payout_rules.json')
    parser.add_argument('--weights', type=Path, default=HERE.parent/'step05/weights.json')
    parser.add_argument('--output', type=Path, default=HERE/'shared_payout_rules.json')
    parser.add_argument('--decision-output', type=Path,
                        help='Optional companion policy; default output also updates its companion')
    args = parser.parse_args()
    if args.output.resolve() in {args.adopted_rules.resolve(), args.weights.resolve()}:
        raise ValueError('Output must not overwrite adopted rules or weights')
    companion = args.decision_output
    if companion is None and args.output.resolve() == (HERE/'shared_payout_rules.json').resolve():
        companion = HERE/'reason_selected_policy.json'
    if companion is not None and companion.resolve() in {
            args.output.resolve(), args.adopted_rules.resolve(), args.weights.resolve()}:
        raise ValueError('Decision output must be separate from inputs and shared output')
    policy = shared_policy(json.loads(args.adopted_rules.read_text(encoding='utf-8-sig')),
                           json.loads(args.weights.read_text(encoding='utf-8-sig')),
                           digest(args.adopted_rules), digest(args.weights))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(policy, ensure_ascii=False, indent=2)+'\n',
                           encoding='utf-8', newline='\n')
    if companion is not None:
        companion.parent.mkdir(parents=True, exist_ok=True)
        companion.write_text(json.dumps(decision_policy(policy, digest(args.output)),
                                        ensure_ascii=False, indent=2)+'\n',
                             encoding='utf-8', newline='\n')
    print(json.dumps(dict(output=str(args.output), version=policy['rule_version'],
                         decision_output=str(companion) if companion else None,
                         rates=policy['rates'])))


if __name__ == '__main__':
    main()
