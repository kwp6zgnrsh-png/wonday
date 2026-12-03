"""Cause-conditional diagnostics, not an evaluation on observed cancellation reasons."""
import argparse
from collections import Counter
import gzip
import json
import math
from pathlib import Path

import numpy as np
from common import digest, load_ecod_snapshot, number, read, weighted, write_csv
from evaluate_final_design import binary_metrics, LABELS
from ordinal_weather_reference import reference_grades
from score_ecod_weather import predict_records, resources, SELECTED_POLICY_VERSION

HERE = Path(__file__).resolve().parent
DOCS = HERE.parents[1]/'docs/step07'
MODELS = ['A_rain_only','D_equal_three','B_unified','B_selected','C_unified_ECOD','C_selected_ECOD']


def ordinal_stats(actual, predicted):
    cm = Counter(zip(actual,predicted))
    f = []
    for i in range(4):
        denominator = sum(v for (a,p),v in cm.items() if a==i)+sum(v for (a,p),v in cm.items() if p==i)
        f.append(2*cm[i,i]/denominator if denominator else 0.)
    return sum(f)/4, cm


def run(output_dir):
    out = Path(output_dir)
    if out.exists(): raise ValueError('Choose a new output directory')
    loaded = resources()
    all_rows, manifest = load_ecod_snapshot(HERE/'reference/evaluation_inputs.csv.gz', HERE/'reference/input_manifest.json')
    rows = sorted((r for r in all_rows if r['period']=='validation'),key=lambda r:(r['station_code'],r['work_date']))
    assert len(rows)==16110
    feature_rows = {(r['station_code'],r['work_date']):r for r in read(HERE/'reference/ecod_query_features.csv.gz')}
    features = [feature_rows[r['station_code'],r['work_date']] for r in rows]
    spec = json.loads((HERE/'ordinal_reference.json').read_text(encoding='utf8'))
    raw_reference = [reference_grades({k:float(v) for k,v in r.items() if k in [
        'raw_work_rain_mm','raw_wet_minutes','raw_max_3h_rain_mm','wind_advisory_minutes','wind_warning_minutes',
        'heat_grade1_threshold_minutes','heat_grade2_threshold_minutes','heat_grade3_threshold_minutes']},spec) for r in rows]
    baseline = json.loads((HERE/'comparison_rules.json').read_text(encoding='utf8'))['work_groups']
    groups = list(loaded['policy']['work_groups']); labels=dict(zip(groups,LABELS))
    training = [r for r in all_rows if r['period']=='train']
    physical_anchor = {h:{k:v/.9 for k,v in w.items() if not k.startswith('S_AI')}
                       for h,w in loaded['weights']['OPEN_FIELD_HARVEST'].items()}
    train_b = [sum(weighted({k:number(r[k]) for k in ['S_R','S_W','S_H']},physical_anchor[h]) for h in ['R1','R2'])/2 for r in training]
    train_d = np.array([(number(r['S_R'])+number(r['S_W'])+number(r['S_H']))/3 for r in training])
    old_cuts=baseline['OPEN_FIELD_HARVEST']['B_unified']['cuts']
    target_fractions=[sum(v>=c for v in train_b)/len(train_b) for c in old_cuts]
    equal_cuts=[float(np.quantile(train_d,1-rate,method='higher')) for rate in target_fractions]
    metrics=[];stages=[];confusions=[];daily=[]
    for group in groups:
        weights=loaded['weights'][group]
        physical={h:{k:v/sum(n for c,n in w.items() if not c.startswith('S_AI')) for k,v in w.items() if not k.startswith('S_AI')}
                  for h,w in weights.items()}
        cuts=baseline.get(group,baseline['OPEN_FIELD_HARVEST'])
        for reason,target in [('RAIN_WIND','R1'),('HEAT','R2')]:
            # Production path: each row enters one ECOD scorer, unselected score is None.
            current=predict_records(features,group,cancellation=True,loaded=loaded,cancellation_reason=reason)
            truth=[max(rg,wg) if target=='R1' else hg for rg,wg,hg in raw_reference]
            warning=[float(r['rain_warning_minutes' if target=='R1' else 'heat_warning_minutes'])>=1 for r in rows]
            predictions={m:[] for m in MODELS}
            for r,pred,grade,warn in zip(rows,current,truth,warning):
                s={k:number(r[k]) for k in ['S_R','S_W','S_H','S_AI1','S_AI2']}
                b=[weighted(s,physical[h]) for h in ['R1','R2']]
                c=[weighted(s,weights[h]) for h in ['R1','R2']]
                assert pred['R2' if target=='R1' else 'R1'] is None
                assert pred['S_AI2' if target=='R1' else 'S_AI1'] is None
                assert abs(pred[target]-c[0 if target=='R1' else 1])<1e-6
                values={
                    'A_rain_only':sum(number(r['work_rain_mm'])>=cut for cut in cuts['A_rain_only']['work_rain_mm']) if target=='R1' else 0,
                    'D_equal_three':sum((s['S_R']+s['S_W']+s['S_H'])/3>=cut for cut in equal_cuts),
                    'B_unified':sum(sum(b)/2>=cut for cut in cuts['B_unified']['cuts']),
                    'B_selected':sum(b[0 if target=='R1' else 1]>=cut for cut in loaded['policy']['work_groups'][group][target]),
                    'C_unified_ECOD':sum(sum(c)/2>=cut for cut in cuts['C_unified_ECOD']['cuts']),
                    'C_selected_ECOD':sum(pred[target]>=cut for cut in loaded['policy']['work_groups'][group][target])}
                for model,v in values.items(): predictions[model].append(v)
                daily.append(dict(station_code=r['station_code'],work_date=r['work_date'],work_group=group,
                    cancellation_reason_scenario=reason,target_index=target,reference_grade=grade,warning_reference=warn,**values))
            for period in ['validation','2024','2025']:
                indices=[i for i,r in enumerate(rows) if period=='validation' or r['work_date'][:4]==period]
                actual=[truth[i] for i in indices]
                for model in MODELS:
                    p=[predictions[model][i] for i in indices]
                    base=dict(work_group=group,label=labels[group],target_index=target,reason_scenario=reason,
                        period=period,model=model,samples=len(indices),reason_observed=False)
                    macro,cm=ordinal_stats(actual,p)
                    for ref,y in [('cause_specific_ordinal_proxy',[v>0 for v in actual]),
                                  ('rain_warning_only_no_wind_warning' if target=='R1' else 'actual_heat_warning',[warning[i] for i in indices])]:
                        metrics.append(dict(**base,reference=ref,reference_positive_days=sum(y),trigger_days=sum(v>0 for v in p),
                            **binary_metrics(y,[v>0 for v in p]),macro_grade_f1=macro if ref=='cause_specific_ordinal_proxy' else None))
                    for level in [1,2,3]:
                        y=[v>=level for v in actual]
                        stages.append(dict(**base,minimum_stage=level,reference_positive_days=sum(y),
                            **binary_metrics(y,[v>=level for v in p])))
                    for a in range(4):
                        for value in range(4): confusions.append(dict(**base,actual_grade=a,predicted_grade=value,count=cm[a,value]))
    out.mkdir(parents=True)
    write_csv(out/'model_comparison.csv',metrics);write_csv(out/'stage_metrics.csv',stages)
    write_csv(out/'ordinal_confusion.csv',confusions)
    # Predictions remain an audit artifact; no synthetic observed cancellation labels.
    import csv
    with gzip.open(out/'daily_predictions.csv.gz','wt',encoding='utf8',newline='') as stream:
        writer=csv.DictWriter(stream,fieldnames=list(daily[0]));writer.writeheader();writer.writerows(daily)
    report=dict(version='cause_conditional_evaluation_v1',decision_policy_version=SELECTED_POLICY_VERSION,
        algorithm=manifest['algorithm'],sample_days_per_group_reason=len(rows),daily_scenario_rows=len(daily),
        observed_cancellation_reasons=False,synthetic_actual_claims_created=False,
        equal_three_train_cuts=equal_cuts,equal_three_training_rows=len(training),
        existing_cuts_and_weights_unchanged=True,production_selected_inference_replayed=True,
        macro_f1_zero_division=0,
        sources={str(p.relative_to(HERE.parents[2])):digest(p) for p in [
            HERE/'reference/evaluation_inputs.csv.gz',HERE/'reference/input_manifest.json',
            HERE/'reference/ecod_query_features.csv.gz',HERE/'ordinal_reference.json',HERE/'comparison_rules.json',
            HERE.parent/'step05/weights.json',HERE.parent/'step06/shared_payout_rules.json',
            HERE.parent/'step06/reason_selected_policy.json',HERE/'score_ecod_weather.py',
            HERE.parent/'step06/payout_rules.py',Path(__file__)]},
        limitations=['Every day is evaluated under each reason separately, not an observed cancellation-reason mixture.',
            'No portfolio Precision/Recall/F1 is inferred by equally mixing or work-group weighting these reason scenarios.',
            'R1 ordinal truth is maximum of rain and wind physical grades; R2 truth is heat grade only.',
            'R1 warning reference covers official rain warnings only; wind warnings are unavailable.',
            'A_rain_only cannot cover HEAT; its heat predictions are explicitly zero.',
            'Unified research comparators require all hazard features; only C_selected_ECOD is the current production path.',
            '2024-2025 has been repeatedly explored; no untouched holdout or actual loss labels.',
            'Shared external weather proxies do not establish facility work-cancellation accuracy.',
            'Different comparator thresholds confound architecture-only or AI-only causal interpretations.'])
    (out/'run_report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    print(json.dumps(dict(status='calculated',metric_rows=len(metrics),stage_rows=len(stages),daily_rows=len(daily))))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--output-dir',type=Path,required=True)
    run(p.parse_args().output_dir)
