"""Score new prepared weather features with frozen ECOD; never refit on inputs."""
import argparse
from datetime import date
import json
import math
from pathlib import Path
import sys
import numpy as np
from common import digest,read,weighted,write_csv
from ecod_inference import ALGORITHM,REFERENCE,load_models,score

HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(HERE.parent))
from step03.weather_component_scores import rain_score
from step06.payout_rules import evaluate_claim,weather_rate
from step06.payout_rules import (target_for_reason, selected_weather_rate, evaluate_selected_claim,
                                SELECTED_POLICY_VERSION)


def flag(value):
    if value in (True,'True','true','1'):return True
    if value in (False,'False','false','0'):return False
    if value in ('',None,'unknown'):return None
    raise ValueError('Expected true, false or unknown')


def finite(value):
    if value in ('',None):return None
    result=float(value)
    if not math.isfinite(result):raise ValueError('Weather feature must be finite')
    return result


def resources(reference_dir=REFERENCE):
    models,manifest=load_models(reference_dir)
    calibration_path=Path(reference_dir)/'ecod_rain_calibrations.json'
    if digest(calibration_path)!=manifest['portable_assets'][calibration_path.name]:
        raise ValueError('Frozen rainfall calibration checksum mismatch')
    policy=json.loads((HERE.parent/'step06/shared_payout_rules.json').read_text(encoding='utf-8'))
    weights_path=HERE.parent/'step05/weights.json'
    if digest(weights_path)!=policy['weights_sha256']:raise ValueError('Weight version mismatch')
    decision_path = HERE.parent/'step06/reason_selected_policy.json'
    decision = json.loads(decision_path.read_text(encoding='utf-8'))
    if decision['threshold_reference_sha256'] != digest(HERE.parent/'step06/shared_payout_rules.json'):
        raise ValueError('Selected-index threshold reference mismatch')
    if decision['decision_policy_version'] != SELECTED_POLICY_VERSION or decision['reason_to_target'] != {'RAIN_WIND':'R1','HEAT':'R2'}:
        raise ValueError('Selected-index policy version mismatch')
    return dict(models=models,manifest=manifest,model_manifest_sha256=digest(Path(reference_dir)/'ecod_model_manifest.json'),
        calibrations=json.loads(calibration_path.read_text(encoding='utf-8')),
        policy=policy,decision_policy=decision,decision_policy_sha256=digest(decision_path),
        weights=json.loads(weights_path.read_text(encoding='utf-8-sig'))['profiles']['plan2'])


def predict_legacy_records(rows,group,daily_wage=142300,cancellation=None,loaded=None):
    """Historical both-index policy, retained solely for replaying older research."""
    loaded=loaded or resources()
    if group not in loaded['policy']['work_groups']:raise ValueError('Unknown work group')
    prepared=[];seen=set()
    for row in rows:
        key=(row['station_code'],row['work_date'])
        if key in seen:raise ValueError('Duplicate station/date input')
        seen.add(key);date.fromisoformat(row['work_date'])
        if row.get('work_start')!='08:00' or row.get('work_end')!='17:00':
            raise ValueError('Current frozen model requires 08:00-17:00 work window')
        s={k:finite(row.get(k)) for k in ['S_W','S_H']}
        if any(v is not None and not 0<=v<=100 for v in s.values()):raise ValueError('Physical score outside 0..100')
        r=finite(row.get('work_rain_mm'));p=finite(row.get('prior_24h_rain_mm'))
        if any(v is not None and v<0 for v in [r,p]):raise ValueError('Negative rainfall')
        cal=loaded['calibrations'].get(row['station_code'])
        full=flag(row.get('rain_full_score'))
        if full is True:s['S_R']=100.
        elif cal and isinstance(cal.get('work_rain_mm'),dict) and isinstance(cal.get('prior_24h_rain_mm'),dict) and full is False and r is not None and p is not None:
            wr=rain_score(r,cal['work_rain_mm']);pr=rain_score(p,cal['prior_24h_rain_mm'])
            s['S_R']=100*(.7*wr+.3*pr) if wr is not None and pr is not None else None
        else:s['S_R']=None
        prepared.append(s)
    for name,model in loaded['models'].items():
        indices=[];matrix=[]
        for i,row in enumerate(rows):
            values=[finite(row.get(k)) for k in model['columns']]
            allowed=flag(row.get(name+'_model_eligible')) is True
            if allowed and all(v is not None for v in values):
                feature=dict(zip(model['columns'],values))
                if any(feature.get(k,0)<0 for k in ['work_rain_mm','prior_24h_rain_mm','work_max_mean_wind_mps']):raise ValueError('Negative weather amount')
                if any(not 0<=feature[k]<=540 for k in ['work_rain_minutes','work_strong_wind_minutes','work_heat_minutes_ge31'] if k in feature):raise ValueError('Duration outside scheduled work window')
                if 'work_mean_humidity_pct' in feature and not 0<=feature['work_mean_humidity_pct']<=100:raise ValueError('Humidity outside 0..100')
                indices.append(i);matrix.append(values)
            prepared[i]['S_'+name]=None
        if matrix:
            for i,value in zip(indices,score(np.asarray(matrix),model)):prepared[i]['S_'+name]=float(value)
    out=[]
    for row,s in zip(rows,prepared):
        values={}
        for hazard in ['R1','R2']:
            ws=loaded['weights'][group][hazard]
            values[hazard]=weighted(s,ws) if all(s.get(k) is not None for k in ws) else None
        confirmed=flag(row['cancellation_confirmed']) if 'cancellation_confirmed' in row else cancellation
        claim=evaluate_claim(loaded['policy']['work_groups'][group],values['R1'],values['R2'],confirmed,daily_wage)
        potential=weather_rate(loaded['policy']['work_groups'][group],values['R1'],values['R2'])
        out.append(dict(station_code=row['station_code'],work_date=row['work_date'],work_group=group,
            algorithm=ALGORITHM,model_manifest_sha256=loaded['model_manifest_sha256'],rule_version=loaded['policy']['rule_version'],**s,**values,
            potential_weather_rate=potential,
            claim_status=claim['status'],claim_reason=claim['reason'],claim_rate=claim['rate'],claim_amount_krw=claim['amount_krw']))
    return out


def predict_records(rows, group, daily_wage=142300, cancellation=None, loaded=None, cancellation_reason=None):
    """Current policy: score only the index named by the preselected cancellation reason."""
    loaded = loaded or resources()
    if group not in loaded['policy']['work_groups']:
        raise ValueError('Unknown work group')
    prepared = []; seen = set()
    for row in rows:
        reason = row.get('cancellation_reason', cancellation_reason)
        target = target_for_reason(reason)
        if cancellation_reason is not None and reason != cancellation_reason:
            raise ValueError('Conflicting cancellation reasons')
        if row.get('target_index', target) != target:
            raise ValueError('TARGET_INDEX_MISMATCH')
        key = row['station_code'], row['work_date']
        if key in seen: raise ValueError('Duplicate station/date input')
        seen.add(key); date.fromisoformat(row['work_date'])
        if row.get('work_start') != '08:00' or row.get('work_end') != '17:00':
            raise ValueError('Current frozen model requires 08:00-17:00 work window')
        s = {k: None for k in ['S_R', 'S_W', 'S_H', 'S_AI1', 'S_AI2']}
        if target == 'R1':
            s['S_W'] = finite(row.get('S_W'))
            rain, prior = finite(row.get('work_rain_mm')), finite(row.get('prior_24h_rain_mm'))
            if any(v is not None and v < 0 for v in [rain, prior]): raise ValueError('Negative rainfall')
            full = flag(row.get('rain_full_score'))
            cal = loaded['calibrations'].get(row['station_code'])
            if full is True: s['S_R'] = 100.
            elif cal and isinstance(cal.get('work_rain_mm'),dict) and isinstance(cal.get('prior_24h_rain_mm'),dict) and full is False and rain is not None and prior is not None:
                wr = rain_score(rain, cal['work_rain_mm']); pr = rain_score(prior, cal['prior_24h_rain_mm'])
                s['S_R'] = 100*(.7*wr+.3*pr) if wr is not None and pr is not None else None
        else:
            s['S_H'] = finite(row.get('S_H'))
        if any(v is not None and not 0 <= v <= 100 for v in s.values()):
            raise ValueError('Physical score outside 0..100')
        prepared.append((reason, target, s))
    # A mixed batch may contain both reasons; each row enters ONLY its own scorer.
    for target, name in [('R1', 'AI1'), ('R2', 'AI2')]:
        model = loaded['models'][name]; indices = []; matrix = []
        for i, (row, (_, selected, _)) in enumerate(zip(rows, prepared)):
            if selected != target: continue
            values = [finite(row.get(k)) for k in model['columns']]
            if flag(row.get(name+'_model_eligible')) is not True or any(v is None for v in values): continue
            f = dict(zip(model['columns'], values))
            if any(f.get(k, 0) < 0 for k in ['work_rain_mm','prior_24h_rain_mm','work_max_mean_wind_mps']):
                raise ValueError('Negative weather amount')
            if any(not 0 <= f[k] <= 540 for k in ['work_rain_minutes','work_strong_wind_minutes','work_heat_minutes_ge31'] if k in f):
                raise ValueError('Duration outside scheduled work window')
            if 'work_mean_humidity_pct' in f and not 0 <= f['work_mean_humidity_pct'] <= 100:
                raise ValueError('Humidity outside 0..100')
            indices.append(i); matrix.append(values)
        if matrix:
            for i, value in zip(indices, score(np.asarray(matrix), model)):
                prepared[i][2]['S_'+name] = float(value)
    out = []
    for row, (reason, target, s) in zip(rows, prepared):
        ws = loaded['weights'][group][target]
        value = weighted(s, ws) if all(s[k] is not None for k in ws) else None
        rule = loaded['policy']['work_groups'][group]
        confirmed = flag(row['cancellation_confirmed']) if 'cancellation_confirmed' in row else cancellation
        claim = evaluate_selected_claim(rule, target, value, confirmed, daily_wage)
        out.append(dict(station_code=row['station_code'], work_date=row['work_date'], work_group=group,
            cancellation_reason=reason, target_index=target, algorithm=ALGORITHM,
            model_manifest_sha256=loaded['model_manifest_sha256'], rule_version=loaded['policy']['rule_version'],
            decision_policy_version=SELECTED_POLICY_VERSION, **s,
            R1=value if target == 'R1' else None, R2=value if target == 'R2' else None,
            potential_weather_rate=selected_weather_rate(rule, target, value),
            claim_status=claim['status'], claim_reason=claim['reason'], claim_rate=claim['rate'], claim_amount_krw=claim['amount_krw']))
    return out


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--features',type=Path,required=True)
    p.add_argument('--output',type=Path,required=True)
    p.add_argument('--work-group',default='OPEN_FIELD_HARVEST')
    p.add_argument('--daily-wage',type=int,default=142300)
    p.add_argument('--cancellation',choices=['unknown','true','false'],default='unknown')
    p.add_argument('--cancellation-reason', choices=['RAIN_WIND','HEAT'], required=True)
    a=p.parse_args()
    if a.output.resolve()==a.features.resolve():raise ValueError('Keep weather input intact')
    if a.output.exists():raise ValueError('Choose a new output file')
    result=predict_records(read(a.features),a.work_group,a.daily_wage,flag(a.cancellation),cancellation_reason=a.cancellation_reason)
    a.output.parent.mkdir(parents=True,exist_ok=True);write_csv(a.output,result)
    print(json.dumps(dict(rows=len(result),algorithm=ALGORITHM,output=str(a.output))))
