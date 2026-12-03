"""Independently reconcile cause-conditional metrics; optionally publish verified artifacts."""
import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
import shutil

from common import digest, read

HERE=Path(__file__).resolve().parent
REPO=HERE.parents[2]
MODELS=['A_rain_only','D_equal_three','B_unified','B_selected','C_unified_ECOD','C_selected_ECOD']


def check_metrics(row, actual, predicted):
    tp=sum(a and p for a,p in zip(actual,predicted))
    fp=sum(not a and p for a,p in zip(actual,predicted))
    fn=sum(a and not p for a,p in zip(actual,predicted))
    tn=len(actual)-tp-fp-fn
    assert [int(row[k]) for k in ['tp','fp','fn','tn']]==[tp,fp,fn,tn]
    for key,num,den in [('precision',tp,tp+fp),('recall',tp,tp+fn),('f1',2*tp,2*tp+fp+fn)]:
        if den: assert abs(float(row[key])-num/den)<1e-12
        else: assert row[key]==''


def notebook(out):
    import nbformat
    from nbclient import NotebookClient
    nb=nbformat.v4.new_notebook()
    nb.cells=[nbformat.v4.new_markdown_cell('# 취소 사유별 ECOD 평가\n\n'
        'RAIN_WIND→R1, HEAT→R2. 실제 취소 사유 표본이 아니라 같은 날짜를 각 사유 조건에서 따로 평가한 진단이다. '
        '두 지수의 최고값이나 임의 사유 비율로 전체 성능을 만들지 않는다. 이전 최고값 정책의 성능표와 구분한다.'),
        nbformat.v4.new_code_cell("import csv,json\nfrom pathlib import Path\nfrom IPython.display import display,Markdown\n"
            "root=Path.cwd()\nreport=json.loads((root/'run_report.json').read_text(encoding='utf8'))\n"
            "def read(name):\n    with (root/name).open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))\n"
            "def table(rows,cols):\n    display(Markdown('| '+' | '.join(cols)+' |\\n| '+' | '.join(['---']*len(cols))+' |\\n'+'\\n'.join('| '+' | '.join(str(r[c]) for c in cols)+' |' for r in rows)))\n"
            "display(report['limitations'])\nassert report['observed_cancellation_reasons'] is False"),
        nbformat.v4.new_code_cell("metrics=read('model_comparison.csv')\ntable([r for r in metrics if r['period']=='validation' and r['reference']=='cause_specific_ordinal_proxy' and r['work_group']=='OPEN_FIELD_HARVEST'],['target_index','model','reference_positive_days','tp','fp','fn','precision','recall','f1','macro_grade_f1'])"),
        nbformat.v4.new_code_cell("table([r for r in metrics if r['period']=='validation' and r['reference']=='cause_specific_ordinal_proxy' and r['model']=='C_selected_ECOD'],['label','target_index','precision','recall','f1'])\nstages=read('stage_metrics.csv')\ntable([r for r in stages if r['period']=='validation' and r['model']=='C_selected_ECOD'],['label','target_index','minimum_stage','reference_positive_days','tp','fp','fn','recall'])"),
        nbformat.v4.new_code_cell("table([r for r in metrics if r['period']=='validation' and r['reference']!='cause_specific_ordinal_proxy' and r['model']=='C_selected_ECOD'],['label','target_index','reference','precision','recall','f1'])\nprint('R1 경보 기준은 호우경보만 포함하며 강풍경보를 포함하지 않습니다.')")]
    nb.metadata['kernelspec']=dict(name='python3',display_name='Python 3',language='python')
    NotebookClient(nb,timeout=120,kernel_name='python3',resources={'metadata':{'path':str(out.resolve())}}).execute()
    nbformat.write(nb,out/'evaluation_report.ipynb')


def run(out,publish_dir=None):
    out=Path(out)
    report=json.loads((out/'run_report.json').read_text(encoding='utf8'))
    assert report['decision_policy_version']=='reason_selected_index_20_40_70_v1'
    assert report['observed_cancellation_reasons'] is False
    for path,h in report['sources'].items(): assert digest(REPO/path)==h, path
    daily=read(out/'daily_predictions.csv.gz')
    assert len(daily)==193320
    by_key=defaultdict(list)
    unique=set()
    for r in daily:
        key=r['station_code'],r['work_date'],r['work_group'],r['target_index']
        assert key not in unique;unique.add(key)
        assert r['target_index']=={'HEAT':'R2','RAIN_WIND':'R1'}[r['cancellation_reason_scenario']]
        by_key[r['work_group'],r['target_index']].append(r)
    assert len(by_key)==12 and all(len(v)==16110 for v in by_key.values())
    for filename in ['model_comparison.csv','stage_metrics.csv']:
        for r in read(out/filename):
            part=[d for d in by_key[r['work_group'],r['target_index']] if r['period']=='validation' or d['work_date'][:4]==r['period']]
            if filename=='stage_metrics.csv':
                level=int(r['minimum_stage']);actual=[int(d['reference_grade'])>=level for d in part]
            else:
                level=1;actual=[int(d['reference_grade'])>0 if r['reference']=='cause_specific_ordinal_proxy' else d['warning_reference']=='True' for d in part]
            predicted=[int(d[r['model']])>=level for d in part]
            check_metrics(r,actual,predicted)
            assert int(r['reference_positive_days'])==sum(actual)
            if r.get('macro_grade_f1'):
                cm=Counter((int(d['reference_grade']),int(d[r['model']])) for d in part)
                f=[]
                for i in range(4):
                    den=sum(v for (a,p),v in cm.items() if a==i)+sum(v for (a,p),v in cm.items() if p==i)
                    f.append(2*cm[i,i]/den if den else 0.)
                assert abs(float(r['macro_grade_f1'])-sum(f)/4)<1e-12
    matrices={}
    for (group,target),values in by_key.items():
        for period in ['validation','2024','2025']:
            part=[d for d in values if period=='validation' or d['work_date'][:4]==period]
            for model in MODELS:
                matrices[group,target,period,model]=Counter((int(d['reference_grade']),int(d[model])) for d in part)
    for r in read(out/'ordinal_confusion.csv'):
        cm=matrices[r['work_group'],r['target_index'],r['period'],r['model']]
        assert cm[int(r['actual_grade']),int(r['predicted_grade'])]==int(r['count'])
    notebook(out)
    result=dict(status='passed',decision_policy_version=report['decision_policy_version'],
        evaluated_scenario_rows=len(daily),observed_cancellation_reasons=False,portfolio_f1_estimated=False,
        independent_count_reconciliation=True,notebook_executed_code_cells=4,
        verifier_sha256=digest(Path(__file__)),
        artifact_sha256={p.name:digest(p) for p in out.iterdir() if p.is_file() and p.name!='verification.json'})
    (out/'verification.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf8')
    if publish_dir:
        dest=Path(publish_dir);dest.mkdir(parents=True,exist_ok=True)
        for p in out.iterdir():
            if p.is_file(): shutil.copy2(p,dest/p.name)
    print(json.dumps(result,indent=2))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--result-dir',type=Path,required=True)
    p.add_argument('--publish-dir',type=Path)
    args=p.parse_args();run(args.result_dir,args.publish_dir)
