"""Record code, current evaluation, pricing replay and local integration checks; never push Git."""
import argparse
from decimal import Decimal
import json
from pathlib import Path
import re
import subprocess
import sys

from common import digest,read

HERE=Path(__file__).resolve().parent
REPO=HERE.parents[2]
DOCS=HERE.parents[1]/'docs/step07'


def run(rebuild,pipeline_demo_dir):
    rebuild=Path(rebuild)
    financial={}
    for published,replayed in [(DOCS/'annual_results',rebuild/'annual_rebuild'),(DOCS/'public_mix_results',rebuild/'public_mix_rebuild')]:
        for source in replayed.glob('*.csv'):
            assert digest(source)==digest(published/source.name), source.name
            financial[str((published/source.name).relative_to(REPO))]=digest(source)
    verification=json.loads((DOCS/'reason_selected_results/verification.json').read_text(encoding='utf8'))
    assert verification['status']=='passed'
    for name,h in verification['artifact_sha256'].items(): assert digest(DOCS/'reason_selected_results'/name)==h
    report=json.loads((DOCS/'reason_selected_results/run_report.json').read_text(encoding='utf8'))
    for path,h in report['sources'].items(): assert digest(REPO/path)==h
    tests=[]
    for folder in ['step06','step07','pipeline']:
        command=[sys.executable,'-m','unittest','discover','-s',str(HERE.parent/folder),'-p','test_*.py']
        result=subprocess.run(command,cwd=REPO,capture_output=True,text=True)
        if result.returncode: raise RuntimeError(result.stdout+'\n'+result.stderr)
        match=re.search(r'Ran (\d+) tests?',result.stderr)
        assert match
        tests.append(dict(folder=folder,tests=int(match[1]),status='passed'))
    api=subprocess.run([sys.executable,str(REPO/'worker/docs/api/validate_examples.py')],cwd=REPO,capture_output=True,text=True,check=True)
    transport=json.loads(api.stdout)
    assert transport['status']=='passed' and transport['shared_selected_pipeline_checked'] is True
    pipeline_dir=Path(pipeline_demo_dir)
    pipeline=json.loads((pipeline_dir/'run_manifest.json').read_text(encoding='utf8'))
    assert pipeline['decision_policy_version']=='reason_selected_index_20_40_70_v1'
    for path,h in pipeline['code_sha256'].items(): assert digest(HERE.parent/path)==h
    for name,h in pipeline['output_sha256'].items(): assert digest(pipeline_dir/name)==h
    for r in read(pipeline_dir/'predictions.csv'):
        target={'HEAT':'R2','RAIN_WIND':'R1'}[r['cancellation_reason']]
        assert r['target_index']==target
        assert r['R1' if target=='R2' else 'R2']==''
    # The old source reference is deliberately unchanged; only decision dispatch changed.
    decision=json.loads((HERE.parent/'step06/reason_selected_policy.json').read_text(encoding='utf8'))
    assert digest(HERE.parent/'step06/shared_payout_rules.json')==decision['threshold_reference_sha256']
    policy=json.loads((HERE.parent/'step06/shared_payout_rules.json').read_text(encoding='utf8'))
    assert digest(HERE.parent/'step05/weights.json')==policy['weights_sha256']
    mix=read(DOCS/'public_mix_results/unified_pricing.csv')[-1]
    assert int(mix['installments_1_to_11_krw'])*11+int(mix['installment_12_krw'])==int(mix['annual_sales_proposal_krw'])==139000
    result=dict(status='calculation_and_reproduction_verified',git_commit_or_push_performed=False,
        decision_policy_version=decision['decision_policy_version'],
        test_suites=tests,total_tests=sum(r['tests'] for r in tests),
        api_message_examples=len(transport['scenarios']),shared_selected_pipeline_checked=True,
        pipeline_demo_manifest_sha256=digest(pipeline_dir/'run_manifest.json'),
        broker_integration_tested=False,actual_loss_accuracy_validated=False,
        all_models_outperformed=False,untouched_holdout_available=False,
        actual_cancellation_reason_mix_available=False,final_sales_tariff_validated=False,
        financial_csv_replay_hashes=financial,reason_specific_evaluation_verification_sha256=digest(DOCS/'reason_selected_results/verification.json'),
        verifier_sha256=digest(Path(__file__)))
    (DOCS/'CURRENT_REVIEW_VERIFICATION.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    print(json.dumps({k:v for k,v in result.items() if k!='financial_csv_replay_hashes'},indent=2))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--pricing-rebuild-dir',type=Path,required=True)
    p.add_argument('--pipeline-demo-dir',type=Path,required=True)
    a=p.parse_args();run(a.pricing_rebuild_dir,a.pipeline_demo_dir)
