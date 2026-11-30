"""Replace per-group frequency matching with one frozen reference-score boundary."""
import argparse
from copy import deepcopy
import hashlib
import json
from pathlib import Path
from payout_rules import validate_thresholds

HERE=Path(__file__).resolve().parent
VERSION='plan2_shared_reference_heat88_20_40_70_v1'


def digest(path):return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def shared_policy(legacy,weights,legacy_sha256,weights_sha256):
    reference='OPEN_FIELD_HARVEST'
    cuts=deepcopy(legacy['work_groups'][reference]['R1'])
    validate_thresholds(cuts)
    groups=weights['profiles']['plan2']
    if set(groups)!=set(legacy['work_groups']):raise ValueError('Work-group sets differ')
    return dict(schema_version=1,rule_version=VERSION,status='research_design',
        weight_profile='plan2',scheme='graded',rates=[.2,.4,.7],
        work_start=legacy['work_start'],work_end=legacy['work_end'],
        claim_policy=deepcopy(legacy['claim_policy']),
        weights_sha256=weights_sha256,source_rule_sha256=legacy_sha256,
        reference_work_group=reference,threshold_policy='shared_reference_score_no_group_frequency_matching',
        threshold_provenance=dict(calibration_period=['2016-01-01','2023-12-31'],
            method='Reuse the existing training-derived open-field harvest R1 boundaries for every work group.',
            historical_calibration_algorithm=legacy['algorithm'],
            note='No new IF calibration or holdout threshold search. This preserves the existing harvest reference and changes how boundaries are shared.'),
        work_groups={g:dict(R1=deepcopy(cuts),R2=[88.,93.3,98.7],rates=[.2,.4,.7]) for g in groups},
        interpretation=['Weights retain relative rain/wind sensitivity; shared boundaries do not force equal trigger frequency.',
            'Shared heat score and boundaries do not encode a facility heat discount.',
            'This is not a loss-calibrated tariff or evidence that facility risk is always lower.',
            'Pin rule_version and model versions for each new contract. Do not change existing contract snapshots.'])


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--legacy-rules',type=Path,default=HERE/'adopted_payout_rules.json')
    p.add_argument('--weights',type=Path,default=HERE.parent/'step05/weights.json')
    p.add_argument('--output',type=Path,default=HERE/'shared_payout_rules.json')
    a=p.parse_args()
    if a.output.resolve() in {a.legacy_rules.resolve(),a.weights.resolve()}:
        raise ValueError('Keep legacy evidence and weights intact; use a versioned shared-rule output')
    result=shared_policy(json.loads(a.legacy_rules.read_text(encoding='utf-8-sig')),
        json.loads(a.weights.read_text(encoding='utf-8-sig')),digest(a.legacy_rules),digest(a.weights))
    a.output.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8',newline='\n')
    print(json.dumps(dict(output=str(a.output),version=result['rule_version'],shared_R1=result['work_groups'][result['reference_work_group']]['R1'])))


if __name__=='__main__':main()
