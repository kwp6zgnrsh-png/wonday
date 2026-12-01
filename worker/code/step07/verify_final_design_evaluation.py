"""Reconcile saved final-policy predictions, metrics, money and executed notebook."""
import argparse
from collections import Counter,defaultdict
from decimal import Decimal,ROUND_HALF_UP
import hashlib
import json
from pathlib import Path
import shutil
import nbformat
from nbclient import NotebookClient
from common import read
WORKER=Path(__file__).resolve().parent.parent.parent
REPO=WORKER.parent


def check_rates(row,truth,pred):
    counts=Counter(zip(truth,pred))
    tp=counts[(True,True)];fp=counts[(False,True)];fn=counts[(True,False)];tn=counts[(False,False)]
    assert [int(row[k]) for k in ['tp','fp','fn','tn']]==[tp,fp,fn,tn]
    for field,n,d in [('precision',tp,tp+fp),('recall',tp,tp+fn),('f1',2*tp,2*tp+fp+fn)]:
        if not d:assert row[field]==''
        else:assert abs(float(row[field])-n/d)<1e-12


def run(out,publish_dir=None):
    report=json.loads((out/'run_report.json').read_text(encoding='utf-8'))
    assert report['algorithm']=='FrozenECOD_training_frozen_v1'
    for path,h in report['source_files'].items():assert hashlib.sha256((REPO/path).read_bytes()).hexdigest()==h
    daily=read(out/'daily_model_predictions.csv');bygroup=defaultdict(list)
    for r in daily:bygroup[r['work_group']].append(r)
    assert len(daily)==96660 and all(len(v)==16110 for v in bygroup.values())
    metrics=read(out/'model_comparison.csv')
    for r in metrics:
        part=[d for d in bygroup[r['work_group']] if r['period']=='validation' or d['work_date'][:4]==r['period']]
        pred=[int(d[r['model']])>0 for d in part]
        truth=[int(d['reference_grade'])>0 if r['reference']=='ordinal_weather_proxy' else d['any_actual_warning']=='True' for d in part]
        check_rates(r,truth,pred)
        if r['reference']=='ordinal_weather_proxy':
            cm=Counter((int(d['reference_grade']),int(d[r['model']])) for d in part)
            macro=sum(2*cm[(i,i)]/(sum(n for (a,p),n in cm.items() if a==i)+sum(n for (a,p),n in cm.items() if p==i)) for i in range(4))/4
            assert abs(float(r['macro_grade_f1'])-macro)<1e-12
    stages=read(out/'stage_metrics.csv')
    for r in stages:
        part=[d for d in bygroup[r['work_group']] if r['period']=='validation' or d['work_date'][:4]==r['period']]
        level=int(r['minimum_stage'])
        check_rates(r,[int(d['reference_grade'])>=level for d in part],[int(d[r['model']])>=level for d in part])
    payouts=read(out/'expected_payouts_and_premiums.csv')
    monthly=defaultdict(list)
    for r in daily:monthly[(r['work_group'],int(r['work_date'][5:7]))].append([0,28460,56920,99610][int(r['C_split_ECOD'])])
    for r in payouts:
        months=[(int(r['start_month'])-1+i)%12+1 for i in range(3)]
        expected=sum(Decimal(sum(monthly[(r['work_group'],m)]))/Decimal(len(monthly[(r['work_group'],m)]))*20 for m in months)
        assert int(expected.quantize(Decimal(1),rounding=ROUND_HALF_UP))==int(r['expected_total_payout_krw'])
        assert int((expected/Decimal('.8')).quantize(Decimal(1),rounding=ROUND_HALF_UP))==int(r['illustrative_total_premium_krw'])
    nbpath=out/'evaluation_report.ipynb'
    nb=nbformat.read(nbpath,as_version=4);nbformat.validate(nb)
    NotebookClient(nb,timeout=120,kernel_name='python3',resources={'metadata':{'path':str(out.resolve())}}).execute()
    nbformat.write(nb,nbpath)
    result=dict(status='passed',algorithm=report['algorithm'],daily_rows=96660,model_metric_rows=len(metrics),stage_metric_rows=len(stages),
        expected_payout_contracts=len(payouts),notebook_executed_code_cells=sum(c.cell_type=='code' for c in nb.cells),
        final_policy_reproduced=True,macro_and_binary_f1_checked_separately=True,
        evaluation_code_sha256=hashlib.sha256(Path(__file__).with_name('evaluate_final_design.py').read_bytes()).hexdigest())
    (out/'verification.json').write_text(json.dumps(result,indent=2),encoding='utf-8')
    if publish_dir:
        publish_dir.mkdir(parents=True,exist_ok=True)
        for name in ['model_comparison.csv','stage_metrics.csv','ordinal_confusion.csv','expected_payouts_and_premiums.csv',
                     'model_financial_comparison.csv','current_cause_warning_metrics.csv','run_report.json','verification.json','evaluation_report.ipynb']:
            shutil.copy2(out/name,publish_dir/name)
    print(json.dumps(result,indent=2))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--result-dir',type=Path,default=WORKER/'data/gyeonggi_processed/step07/final_evaluation')
    p.add_argument('--publish-dir',type=Path,help='Optional directory for verified aggregate tables and executed notebook')
    a=p.parse_args();run(a.result_dir,a.publish_dir)
