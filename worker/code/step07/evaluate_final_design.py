"""Evaluate the final shared-boundary design against frozen comparator policies."""
import argparse
from collections import Counter,defaultdict
from decimal import Decimal,ROUND_HALF_UP
import json
import math
from pathlib import Path
import sys
import numpy as np
from common import digest,load_ecod_snapshot,model_values,number,weighted,write_csv
from ordinal_weather_reference import reference_grades
HERE=Path(__file__).resolve().parent
WORKER=HERE.parent.parent
REPO=WORKER.parent
sys.path.insert(0,str(HERE.parent/'step06'))
from payout_rules import weather_rate

MODELS=['A_rain_only','D_equal_three','D_equal_three_fixed_cut','B_unified','B_split','C_unified_ECOD','C_split_ECOD']
LABELS=['노지 수확','노지 정식','노지 농약 살포','시설 수확','시설 정식','시설 농약 살포']
MODEL_LABELS=['강수 단독','동일비중 통합·학습 참조 발동규모 보정','동일비중 통합·기존 가중통합 경계 그대로 적용','기존 가중 통합·AI 제외','R1·R2 분리·AI 제외','기존 가중 통합·ECOD 추가','현재 최종 R1·R2 분리·ECOD 추가']
PAYMENTS=[0,28460,56920,99610]


def divide(a,b):return a/b if b else None
def krw(value):return int(value.quantize(Decimal('1'),rounding=ROUND_HALF_UP))


def binary_metrics(actual,predicted):
    if len(actual)!=len(predicted):raise ValueError('Mismatched evaluation lengths')
    tp=sum(bool(a) and bool(p) for a,p in zip(actual,predicted))
    fp=sum(not bool(a) and bool(p) for a,p in zip(actual,predicted))
    fn=sum(bool(a) and not bool(p) for a,p in zip(actual,predicted))
    tn=len(actual)-tp-fp-fn
    return dict(tp=tp,fp=fp,fn=fn,tn=tn,precision=divide(tp,tp+fp),recall=divide(tp,tp+fn),f1=divide(2*tp,2*tp+fp+fn))


def ordinal_metrics(actual,predicted):
    cm=[[0]*4 for _ in range(4)]
    for a,p in zip(actual,predicted):cm[a][p]+=1
    fs=[divide(2*cm[i][i],sum(cm[i])+sum(row[i] for row in cm)) for i in range(4)]
    return dict(macro_grade_f1=sum(x for x in fs if x is not None)/sum(x is not None for x in fs),
        exact_grade_accuracy=sum(cm[i][i] for i in range(4))/len(actual)),cm


def bands(values,cuts):return max(sum(v>=c for c in bound) for v,bound in zip(values,cuts))


def predict(scores,rain,table,config,baseline):
    # Equal-weight main cuts are fixed from the training reference. The fixed-cut
    # variant also retains the old weighted-comparator cuts as a weight ablation.
    bweights={h:{k:v/sum(w for c,w in ws.items() if not c.startswith('S_AI'))
                   for k,v in ws.items() if not k.startswith('S_AI')} for h,ws in table.items()}
    bv=[weighted(scores,bweights[h]) for h in ['R1','R2']]
    cv=[weighted(scores,table[h]) for h in ['R1','R2']]
    cuts=[config['R1'],config['R2']]
    out={'A_rain_only':bands([rain],[baseline['A_rain_only']['work_rain_mm']]),
         'D_equal_three':bands([(scores['S_R']+scores['S_W']+scores['S_H'])/3],[baseline.get('D_equal_three',baseline['B_unified'])['cuts']]),
         'D_equal_three_fixed_cut':bands([(scores['S_R']+scores['S_W']+scores['S_H'])/3],[baseline['B_unified']['cuts']]),
         'B_unified':bands([sum(bv)/2],[baseline['B_unified']['cuts']]),
         'B_split':bands(bv,cuts),
         'C_unified_ECOD':bands([sum(cv)/2],[baseline['C_unified_ECOD']['cuts']]),
         'C_split_ECOD':bands(cv,cuts)}
    return out,bv,cv


def make_notebook(out):
    cells=[]
    def md(text):cells.append(dict(cell_type='markdown',metadata={},source=text.splitlines(keepends=True)))
    def code(text):cells.append(dict(cell_type='code',metadata={},execution_count=None,outputs=[],source=text.splitlines(keepends=True)))
    md('# 현재 최종안: 예상 보험금·보험료와 모델 성능\n\n'
       'Step05 점수 유지,6개 작업군 공통R1 61.1/66.4/73, R2 88/93.3/98.7, 지급20/40/70%. '
       '2024–2025년 이미 탐색한 자료를 재사용한 평가다. 실제 취소·손실 정답은 없다. '
       '관측 단계 대리기준과 실제 경보 일치 평가를 분리한다. 시설도 외부 관측소 기준이며 실제 시설 작업 취소 성능이 아니다.')
    code("from pathlib import Path\nimport csv,json\nfrom IPython.display import display,Markdown\nroot=Path.cwd()\ndef read(name):\n    with (root/name).open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))\ndef table(rows,columns):\n    display(Markdown('| '+' | '.join(columns)+' |\\n| '+' | '.join(['---']*len(columns))+' |\\n'+'\\n'.join('| '+' | '.join(str(r[c]) for c in columns)+' |' for r in rows)))\nreport=json.loads((root/'run_report.json').read_text(encoding='utf-8'))\ndisplay(report['comparison_protocol'])\ndisplay(report['limitations'])")
    md('## 위험일 지급 발동 성능\n\nPrecision·Recall·F1은 위험1단계 이상과 지급20% 이상을 비교한다. 4단계Macro-F1과 다르다. 동일비중 통합은(S_R+S_W+S_H)/3이며 기존 가중 통합과 구분한다. D_equal_three는2016–2023년 수확 참조에서 기존B통합과 비슷한 단계별 발동규모가 되도록 경계를 한 번 산출해 고정했다. D_equal_three_fixed_cut은기존통합경계를 그대로 쓴 보조 대조다. 검증 라벨로 경계를 선택하지 않았다.')
    code("metrics=read('model_comparison.csv')\ntable([r for r in metrics if r['period']=='validation' and r['work_group']=='OPEN_FIELD_HARVEST'],['reference','model','reference_positive_days','trigger_days','tp','fp','fn','precision','recall','f1','macro_grade_f1'])\ntable([r for r in metrics if r['period']=='validation' and r['model']=='C_split_ECOD'],['work_group','reference','precision','recall','f1','macro_grade_f1'])")
    md('## 단계별 평가\n\n기준2단계 이상에는 지급40% 이상, 기준3단계에는 지급70%를 배정했는지 본다. 실제 손실률의 정답은 아니다. 연도·표본수도 함께 읽는다.')
    code("stage=read('stage_metrics.csv')\ntable([r for r in stage if r['period']=='validation' and r['model']=='C_split_ECOD'],['work_group','minimum_stage','reference_positive_days','tp','fp','fn','precision','recall','f1'])\ntable([r for r in metrics if r['period']!='validation' and r['model']=='C_split_ECOD'],['work_group','period','reference','precision','recall','f1'])")
    md('## 예상 보험금과 보험료\n\n기상조건 발동일에 모두 지급한다는 가정. 월20작업일·3개월60일이며 계약 전체 금액이다. 보험료는 예상 보험금÷0.8의 설명용 부가분20% 가정이다.0원은 무료 판매 요율이 아니다.')
    code("payout=read('expected_payouts_and_premiums.csv')\ntable([r for r in payout if r['start_month']=='6'],['label','expected_total_payout_krw','illustrative_total_premium_krw','expected_trigger_days'])\ntable([r for r in read('model_financial_comparison.csv') if r['work_group']=='OPEN_FIELD_HARVEST'],['model','expected_60_day_payout_krw','illustrative_premium_krw'])\nassert report['checks']['current_daily_design_reproduced']\nassert report['checks']['ordinal_reference_reproduced']\nassert report['checks']['all_final_premiums_reproduced']\nprint('현재 지급정책·동일 관측표본·독립 관측 기준·보험료 재현 통과')")
    nb=dict(nbformat=4,nbformat_minor=5,metadata={'kernelspec':{'name':'python3','display_name':'Python 3','language':'python'}},cells=cells)
    for i,cell in enumerate(cells):cell['id']=f'final-eval-{i}'
    (out/'evaluation_report.ipynb').write_text(json.dumps(nb,ensure_ascii=False,indent=2),encoding='utf-8')


def run(args):
    out=args.output_dir
    if out.exists():raise ValueError('Choose a new result folder')
    policy=json.loads(args.rules.read_text(encoding='utf-8'))
    assert policy['weights_sha256']==digest(args.weights)
    all_rows,manifest=load_ecod_snapshot(args.inputs,args.input_manifest)
    rows=[r for r in all_rows if r['period']=='validation' and all(math.isfinite(number(r[c])) for c in ['S_R','S_W','S_H','S_AI1','S_AI2','work_rain_mm'])]
    assert len(rows)==16110
    rows.sort(key=lambda r:(r['station_code'],r['work_date']))
    weights=json.loads(args.weights.read_text(encoding='utf-8-sig'))['profiles']['plan2']
    previous=json.loads(args.comparison_rules.read_text(encoding='utf-8'))['work_groups']
    groups=list(policy['work_groups']);labels=dict(zip(groups,LABELS))
    cuts={g:json.loads(json.dumps(previous.get(g,previous['OPEN_FIELD_HARVEST']))) for g in groups}
    training=[r for r in all_rows if r['period']=='train' and all(math.isfinite(number(r[c])) for c in ['S_R','S_W','S_H','S_AI1','S_AI2','work_rain_mm'])]
    anchor=weights['OPEN_FIELD_HARVEST']
    b_unified_train=[sum(model_values(r,anchor)['B'])/2 for r in training]
    d_train=np.array([(number(r['S_R'])+number(r['S_W'])+number(r['S_H']))/3 for r in training])
    target_rates=[sum(v>=cut for v in b_unified_train)/len(training) for cut in previous['OPEN_FIELD_HARVEST']['B_unified']['cuts']]
    d_cuts=[float(np.quantile(d_train,1-rate,method='higher')) for rate in target_rates]
    equal_calibration=dict(training_rows=len(training),reference='Existing B_unified harvest training trigger fraction at each tier',
        target_fractions=target_rates,cuts=d_cuts,
        achieved_fractions=[float((d_train>=cut).mean()) for cut in d_cuts],
        method='Train-only higher quantiles; >= ties retained; no jitter; no validation-label optimization.')
    for g in groups:cuts[g]['D_equal_three']={'cuts':d_cuts}
    # Existing open-field A/unified boundaries remain unchanged. Facility comparators
    # have no previously frozen unified policy; use the harvest reference, disclose it.
    spec=json.loads(args.reference_spec.read_text(encoding='utf-8'))
    alignment={(r['station_code'],r['work_date']):r for r in rows}
    keys=[(r['station_code'],r['work_date']) for r in rows]
    actual=[];warning=[];years=[]
    for key in keys:
        f={k:float(alignment[key][k]) for k in ['raw_work_rain_mm','raw_wet_minutes','raw_max_3h_rain_mm','wind_advisory_minutes','wind_warning_minutes','heat_grade1_threshold_minutes','heat_grade2_threshold_minutes','heat_grade3_threshold_minutes']}
        grade=max(reference_grades(f,spec))
        actual.append(grade);years.append(key[1][:4])
        warning.append(float(alignment[key]['heat_warning_minutes'])>=1 or float(alignment[key]['rain_warning_minutes'])>=1)
    assert {str(k):v for k,v in Counter(actual).items()}==manifest['grade_distribution_validation']
    predictions={};daily=[];monthly=defaultdict(Counter);cause_metrics=[]
    for g in groups:
        preds={m:[] for m in MODELS};r1flags=[];r2flags=[]
        for row,key in zip(rows,keys):
            scores={c:number(row[c]) for c in ['S_R','S_W','S_H','S_AI1','S_AI2']}
            pred,bv,cv=predict(scores,number(row['work_rain_mm']),weights[g],policy['work_groups'][g],cuts[g])
            assert PAYMENTS[pred['C_split_ECOD']]==round(142300*weather_rate(policy['work_groups'][g],*cv))
            for m,p in pred.items():preds[m].append(p);monthly[(g,m,int(key[1][5:7]))][p]+=1
            r1flags.append(cv[0]>=policy['work_groups'][g]['R1'][0]);r2flags.append(cv[1]>=policy['work_groups'][g]['R2'][0])
            daily.append(dict(station_code=key[0],work_date=key[1],work_group=g,reference_grade=actual[len(preds['C_split_ECOD'])-1],any_actual_warning=warning[len(preds['C_split_ECOD'])-1],**pred))
        predictions[g]=preds
        for hazard,pred in [('rain',r1flags),('heat',r2flags)]:
            truth=[float(alignment[k][hazard+'_warning_minutes'])>=1 for k in keys]
            cause_metrics.append(dict(work_group=g,hazard=hazard,basis='cause_specific',reference_positive_days=sum(truth),**binary_metrics(truth,pred)))
    metrics=[];stages=[];confusions=[]
    for g in groups:
        for m,pred in predictions[g].items():
            for period in ['validation','2024','2025']:
                ix=[i for i,y in enumerate(years) if period=='validation' or y==period]
                a=[actual[i] for i in ix];p=[pred[i] for i in ix];w=[warning[i] for i in ix]
                ordinal,cm=ordinal_metrics(a,p)
                for reference,truth in [('ordinal_weather_proxy',[v>0 for v in a]),('actual_heat_or_rain_warning',w)]:
                    metrics.append(dict(work_group=g,model=m,period=period,reference=reference,evaluated_station_days=len(ix),
                        reference_positive_days=sum(truth),trigger_days=sum(v>0 for v in p),
                        **binary_metrics(truth,[v>0 for v in p]),
                        macro_grade_f1=ordinal['macro_grade_f1'] if reference=='ordinal_weather_proxy' else '',
                        exact_grade_accuracy=ordinal['exact_grade_accuracy'] if reference=='ordinal_weather_proxy' else ''))
                for level in [1,2,3]:
                    stages.append(dict(work_group=g,model=m,period=period,minimum_stage=level,
                        reference_positive_days=sum(v>=level for v in a),predicted_positive_days=sum(v>=level for v in p),
                        **binary_metrics([v>=level for v in a],[v>=level for v in p])))
                if period=='validation':
                    for i in range(4):
                        for j in range(4):confusions.append(dict(work_group=g,model=m,reference_grade=i,predicted_grade=j,rows=cm[i][j]))
    def expected(g,m,months):
        pure=Decimal(0);count=Decimal(0)
        for month in months:
            counter=monthly[(g,m,month)];n=sum(counter.values())
            pure+=Decimal(sum(PAYMENTS[k]*v for k,v in counter.items()))/Decimal(n)*20
            count+=Decimal(n-counter[0])/Decimal(n)*20
        return pure,count
    premiums=[]
    for start in range(1,13):
        for g in groups:
            months=[(start-1+i)%12+1 for i in range(3)]
            pure,count=expected(g,'C_split_ECOD',months)
            premiums.append(dict(start_month=start,covered_months='/'.join(map(str,months)),work_group=g,label=labels[g],
                insured_workdays=60,expected_total_payout_krw=krw(pure),illustrative_total_premium_krw=krw(pure/Decimal('.8')),
                expected_trigger_days=float(count),expected_payout_unrounded=str(pure),
                assumption='All weather triggers paid; 20 workdays/month; no observed cancellation labels'))
    finance=[]
    for g in groups:
        for m in MODELS:
            pure,count=expected(g,m,[6,7,8])
            finance.append(dict(work_group=g,model=m,covered_months='6/7/8',insured_workdays=60,
                expected_60_day_payout_krw=krw(pure),illustrative_premium_krw=krw(pure/Decimal('.8')),expected_trigger_days=float(count)))
    out.mkdir(parents=True)
    for name,data in [('model_comparison',metrics),('stage_metrics',stages),('ordinal_confusion',confusions),
                      ('daily_model_predictions',daily),('expected_payouts_and_premiums',premiums),
                      ('model_financial_comparison',finance),('current_cause_warning_metrics',cause_metrics)]:write_csv(out/(name+'.csv'),data)
    primary=Counter(actual)
    report=dict(status='final_design_evaluated',algorithm=manifest['algorithm'],rule_version=policy['rule_version'],work_groups=groups,models=dict(zip(MODELS,MODEL_LABELS)),
        comparison_protocol=dict(final_split_cuts={g:policy['work_groups'][g] for g in groups},
            comparator_cuts=cuts,comparator_source='Previously frozen A/unified cuts; facilities use harvest reference where no unified calibration existed.',
            equal_three='(S_R+S_W+S_H)/3; train-only reference-frequency-matched common cuts; fixed-cut ablation also reported.',
            equal_three_calibration=equal_calibration,
            weighted_unified='0.5*R1+0.5*R2; B removes AI and renormalizes physical weights; C retains frozen ECOD.',
            data='2024-2025 common16110 station-days; observed labels and dates identical across all models and groups.',
            proxy_positive='Independent observed weather grade>=1; payout tier>=1. Stage2/3 also reported.',
            warning_positive='Official heat OR rain warning active at least1min in08:00-17:00; final payout tier>=1.',
            no_validation_threshold_search=True,no_final_policy_change=True,no_model_retraining=True,budget_matched=False),
        proxy_grade_distribution={str(k):v for k,v in sorted(primary.items())},official_warning_positive_days=sum(warning),
        source_files={p.resolve().relative_to(REPO).as_posix():digest(p) for p in [args.rules,args.weights,args.inputs,args.input_manifest,args.comparison_rules,args.reference_spec]},
        original_sources=manifest['original_sources'],
        checks=dict(current_daily_design_reproduced=True,ordinal_reference_reproduced=True,all_final_premiums_reproduced=True,
                    grade3_support=primary[3],evaluation_rows=len(rows),prediction_rows=len(daily),final_premium_rows=len(premiums)),
        limitations=['No actual cancellation/wage-loss labels; these are weather-proxy and warning-agreement metrics.',
            'Facility metrics reuse outdoor observed-weather labels; not validated indoor work vulnerability.',
            '2024-2025 repeatedly inspected; not untouched holdout or demonstrated future performance.',
            'Different policy thresholds/budgets mean this compares complete designs, not causal architecture/AI effects alone.',
            'Equal-three main comparator matches existing B-unified harvest TRAIN frequency only; validation frequency need not match. Fixed-cut ablation also reported.',
            'Non-warning-triggered days are not proven overpayments; zero proxy grade is not proven safe.',
            'Macro4-grade F1 differs from positive-day binary F1; no mixing of these figures.',
            'High precision at low recall indicates conservative coverage, not adequate protection.',
            'Expected payout assumes every weather trigger qualifies for payment; expense20% is illustrative.'])
    (out/'run_report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    make_notebook(out)
    for ref in ['ordinal_weather_proxy','actual_heat_or_rain_warning']:
        print(ref)
        for r in metrics:
            if r['work_group']=='OPEN_FIELD_HARVEST' and r['period']=='validation' and r['reference']==ref:
                print(r['model'],r['tp'],r['fp'],r['fn'],r['precision'],r['recall'],r['f1'],r['macro_grade_f1'])
    print('CURRENT SIX GROUPS')
    for r in metrics:
        if r['model']=='C_split_ECOD' and r['period']=='validation':print(r['work_group'],r['reference'],r['precision'],r['recall'],r['f1'],r['macro_grade_f1'])
    print('JUNE EXPECTED PAYOUT',[(r['label'],r['expected_total_payout_krw'],r['illustrative_total_premium_krw']) for r in premiums if r['start_month']==6])


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--inputs',type=Path,default=HERE/'reference/evaluation_inputs.csv.gz')
    p.add_argument('--input-manifest',type=Path,default=HERE/'reference/input_manifest.json')
    p.add_argument('--weights',type=Path,default=HERE.parent/'step05/weights.json')
    p.add_argument('--rules',type=Path,default=HERE.parent/'step06/shared_payout_rules.json')
    p.add_argument('--comparison-rules',type=Path,default=HERE/'comparison_rules.json')
    p.add_argument('--reference-spec',type=Path,default=HERE/'ordinal_reference.json')
    p.add_argument('--output-dir',type=Path,default=WORKER/'data/gyeonggi_processed/step07/final_evaluation')
    run(p.parse_args())
