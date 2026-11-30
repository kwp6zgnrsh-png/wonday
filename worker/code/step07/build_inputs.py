"""Build a portable frozen evaluation snapshot from verified weather/IF sources."""
import argparse
from collections import Counter
import csv
import gzip
import io
import json
import math
from pathlib import Path
from common import digest,read,number

KEY=['station_code','work_date','work_start','work_end','is_mountain']
SCORES=['S_R','S_W','S_H','S_AI1','S_AI2']


def indexed(path):
    result={}
    for row in read(path):
        key=tuple(row[k] if k!='is_mountain' else row[k].lower() in ('true','1') for k in KEY)
        if key in result:raise ValueError('Duplicate weather key')
        if row['work_start']!='08:00' or row['work_end']!='17:00':raise ValueError('Wrong work window')
        result[key]=row
    return result


def run(a):
    a.output_dir.mkdir(parents=True,exist_ok=True)
    physical,ai,raw=(indexed(p) for p in [a.components,a.if_scores,a.raw_components])
    if set(physical)!=set(ai) or set(ai)!=set(raw):raise ValueError('Source keys differ')
    model=json.loads((a.model_dir/'run_report.json').read_text(encoding='utf-8'))
    for name in ['weather_ai_scores.csv','isolation_forest_r1.pkl','isolation_forest_r2.pkl']:
        path=a.if_scores if name=='weather_ai_scores.csv' else a.model_dir/name
        if digest(path)!=model['output_files'][name]:raise ValueError('IF source hash mismatch')
    exposure={(r['station_code'],r['work_date']):r for r in read(a.exposure)}
    warnings={(r['station_code'],r['work_date']):r for r in read(a.warning_alignment)}
    selected=[]
    for key in sorted(physical):
        p=physical[key];f=ai[key];r=raw[key]
        if p['period'] not in ['train','validation']:continue
        if not p['period']==f['period']==r['period']:raise ValueError('Source periods differ')
        for name in ['AI1','AI2']:
            meta=model['models'][name]
            if meta['train_start']!='2016-01-01' or meta['train_end']!='2023-12-31' or meta['actual_train_end']>'2023-12-31':raise ValueError('IF training leakage')
            if f[name+'_model_id']!=meta['model_id'] or f[name+'_model_version']!='step04-v2-daily-recovery':raise ValueError('IF version mismatch')
            if (f[name+'_status']=='computed')!=math.isfinite(number(f['S_'+name])):raise ValueError('IF availability mismatch')
        if any(p[c]!=r[c] for c in ['S_W','S_H']) or f['work_rain_mm']!=r['work_rain_mm']:raise ValueError('Physical source mismatch')
        scores={c:p[c] for c in ['S_R','S_W','S_H']};scores.update({c:f[c] for c in ['S_AI1','S_AI2']})
        if not all(math.isfinite(number(v)) for v in scores.values()) or not math.isfinite(number(f['work_rain_mm'])):continue
        pair=(p['station_code'],p['work_date']);e=exposure[pair]
        row={k:p[k] for k in ['station_code','work_date','period','work_start','work_end','is_mountain']}
        row.update(scores);row['work_rain_mm']=f['work_rain_mm']
        row.update({k:v for k,v in e.items() if k not in ['station_code','work_date','period','is_mountain']})
        for h in ['heat','rain']:
            row[h+'_warning_minutes']=warnings[pair][h+'_warning_minutes'] if p['period']=='validation' else ''
        selected.append(row)
    periods=dict(Counter(r['period'] for r in selected))
    if periods!={'train':58105,'validation':16110}:raise ValueError('Unexpected frozen cohort')
    path=a.output_dir/'evaluation_inputs.csv.gz'
    with path.open('wb') as rawout:
        with gzip.GzipFile(filename='',mode='wb',fileobj=rawout,mtime=0,compresslevel=9) as compressed:
            with io.TextIOWrapper(compressed,encoding='utf-8',newline='') as stream:
                writer=csv.DictWriter(stream,fieldnames=list(selected[0]));writer.writeheader();writer.writerows(selected)
    sources={'physical_scores':a.components,'if_scores':a.if_scores,'raw_components':a.raw_components,
             'if_model_manifest':a.model_dir/'run_report.json','if_r1_model':a.model_dir/'isolation_forest_r1.pkl',
             'if_r2_model':a.model_dir/'isolation_forest_r2.pkl','independent_exposure':a.exposure,'official_warning_alignment':a.warning_alignment}
    manifest=dict(version='step07-final-inputs-v1',snapshot_sha256=digest(path),rows=len(selected),period_rows=periods,
        work_window='08:00-17:00',original_sources={k:dict(filename=p.name,sha256=digest(p)) for k,p in sources.items()},
        if_models={k:{n:v[n] for n in ['model_id','train_start','train_end','actual_train_end']} for k,v in model['models'].items()},
        sources=['https://weather.rda.go.kr/weather/observationInfo.do','https://data.kma.go.kr/data/weatherReport/wsrList.do'],
        transformation='Exact join of prior verified component scores, frozen IF scores, independent observed-weather features and official warning overlap. No threshold/model refit.',
        grade_distribution_validation={'0':14444,'1':1423,'2':230,'3':13},
        missingness='Only jointly valid score/exposure rows included. Missing weather is not zero risk. Training warning labels intentionally absent.',
        privacy='Public weather-derived station/date features only; no users, employers, actual claims or credentials.')
    (a.output_dir/'input_manifest.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf-8',newline='\n')
    print(json.dumps(dict(path=str(path),bytes=path.stat().st_size,rows=len(selected),periods=periods)))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    for arg in ['components','if-scores','raw-components','model-dir','exposure','warning-alignment','output-dir']:p.add_argument('--'+arg,type=Path,required=True)
    run(p.parse_args())
