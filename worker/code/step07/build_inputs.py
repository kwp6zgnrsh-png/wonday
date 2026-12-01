"""Rebuild the final ECOD snapshot from portable frozen references and query features."""
import argparse
from collections import Counter
import csv
import gzip
import io
import json
from pathlib import Path
import numpy as np
from common import digest,read
from ecod_inference import ALGORITHM,REFERENCE,load_models,score
from ordinal_weather_reference import reference_grades


def key(row):
    return tuple(row[k].lower() if k=='is_mountain' else row[k] for k in
                 ['station_code','work_date','work_start','work_end','is_mountain'])


def run(reference_dir=REFERENCE,output_dir=None):
    reference_dir=Path(reference_dir);output_dir=Path(output_dir or reference_dir)
    models,model_manifest=load_models(reference_dir)
    for name,expected in model_manifest['portable_assets'].items():
        if digest(reference_dir/name)!=expected:raise ValueError('ECOD asset checksum mismatch: '+name)
    basis=read(reference_dir/'weather_evaluation_basis.csv.gz')
    features=read(reference_dir/'ecod_query_features.csv.gz')
    lookup={key(r):r for r in features}
    if len(lookup)!=len(features) or {key(r) for r in basis}!=set(lookup):
        raise ValueError('Weather and ECOD query keys differ or repeat')
    for name,model in models.items():
        x=np.array([[float(lookup[key(r)][c]) for c in model['columns']] for r in basis])
        values=score(x,model)
        for r,value in zip(basis,values):r['S_'+name]=repr(float(value))
    periods=dict(Counter(r['period'] for r in basis))
    if periods!=model_manifest['cohort']['period_rows']:raise ValueError('ECOD cohort changed')
    spec=json.loads((Path(__file__).parent/'ordinal_reference.json').read_text(encoding='utf-8'))
    grade=Counter(max(reference_grades({k:float(r[k]) for k in [
        'raw_work_rain_mm','raw_wet_minutes','raw_max_3h_rain_mm','wind_advisory_minutes',
        'wind_warning_minutes','heat_grade1_threshold_minutes','heat_grade2_threshold_minutes','heat_grade3_threshold_minutes']},spec))
        for r in basis if r['period']=='validation')
    output_dir.mkdir(parents=True,exist_ok=True)
    path=output_dir/'evaluation_inputs.csv.gz'
    with path.open('wb') as raw:
        with gzip.GzipFile(filename='',fileobj=raw,mode='wb',mtime=0,compresslevel=9) as z:
            with io.TextIOWrapper(z,encoding='utf-8',newline='') as stream:
                writer=csv.DictWriter(stream,fieldnames=list(basis[0]));writer.writeheader();writer.writerows(basis)
    sources=dict(model_manifest['original_source_files'])
    for name in model_manifest['portable_assets']:
        sources[name]=dict(filename=name,sha256=digest(reference_dir/name))
    sources['ecod_model_manifest']=dict(filename='ecod_model_manifest.json',sha256=digest(reference_dir/'ecod_model_manifest.json'))
    result=dict(version='step07-final-ecod-inputs-v2',algorithm=ALGORITHM,
        snapshot_sha256=digest(path),rows=len(basis),period_rows=periods,work_window='08:00-17:00',
        ecod_model_manifest_sha256=digest(reference_dir/'ecod_model_manifest.json'),
        ecod_models=model_manifest['models'],original_sources=sources,
        sources=['https://weather.rda.go.kr/weather/observationInfo.do','https://data.kma.go.kr/data/weatherReport/wsrList.do'],
        transformation='Preserve the previous 74215 weather/label rows and all physical inputs; recompute AI1/AI2 only with frozen ECOD. No threshold or model refit.',
        grade_distribution_validation={str(k):v for k,v in sorted(grade.items())},
        missingness='No imputation or cohort expansion. Training warning labels remain absent.',
        privacy='Public weather-derived station/date features only; no personal or claim records.')
    (output_dir/'input_manifest.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8',newline='\n')
    print(json.dumps(dict(algorithm=ALGORITHM,rows=len(basis),sha256=result['snapshot_sha256'])))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--reference-dir',type=Path,default=REFERENCE)
    p.add_argument('--output-dir',type=Path)
    a=p.parse_args();run(a.reference_dir,a.output_dir)
