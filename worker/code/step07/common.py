"""Small, portable helpers shared by the final evaluation commands."""
import csv
import gzip
import hashlib
import json
import math
from pathlib import Path


def digest(path):
    value=hashlib.sha256()
    with Path(path).open('rb') as stream:
        for block in iter(lambda:stream.read(1024*1024),b''):value.update(block)
    return value.hexdigest()


def read(path):
    opener=gzip.open if str(path).endswith('.gz') else open
    with opener(path,'rt',encoding='utf-8-sig',newline='') as stream:return list(csv.DictReader(stream))


def write_csv(path,rows):
    if not rows:raise ValueError('No rows to write')
    with Path(path).open('w',encoding='utf-8-sig',newline='') as stream:
        writer=csv.DictWriter(stream,fieldnames=list(rows[0]));writer.writeheader();writer.writerows(rows)


def number(value):
    if value in ('',None):return math.nan
    result=float(value)
    if not math.isfinite(result):raise ValueError('Nonfinite numeric value')
    return result


def weighted(scores,weights):return round(math.fsum(scores[k]*v for k,v in weights.items()),6)


def model_values(row,table):
    scores={c:number(row[c]) for c in ['S_R','S_W','S_H','S_AI1','S_AI2']}
    physical={h:{k:v/sum(w for c,w in values.items() if not c.startswith('S_AI'))
                  for k,v in values.items() if not k.startswith('S_AI')} for h,values in table.items()}
    return {'B':tuple(weighted(scores,physical[h]) for h in ['R1','R2']),
            'C':tuple(weighted(scores,table[h]) for h in ['R1','R2'])}


def load_snapshot(path,manifest_path):
    manifest=json.loads(Path(manifest_path).read_text(encoding='utf-8'))
    if digest(path)!=manifest['snapshot_sha256']:raise ValueError('Frozen input checksum mismatch')
    rows=read(path)
    keys={(r['station_code'],r['work_date']) for r in rows}
    if len(keys)!=len(rows) or len(rows)!=manifest['rows']:raise ValueError('Frozen input row/key mismatch')
    for period,expected in manifest['period_rows'].items():
        if sum(r['period']==period for r in rows)!=expected:raise ValueError('Period count mismatch')
    return rows,manifest


def load_ecod_snapshot(path,manifest_path):
    rows,manifest=load_snapshot(path,manifest_path)
    if manifest.get('algorithm')!='FrozenECOD_training_frozen_v1' or not manifest.get('ecod_models'):
        raise ValueError('Final calculations require verified ECOD scores; IF snapshots are rejected')
    meta=Path(manifest_path).parent/'ecod_model_manifest.json'
    if digest(meta)!=manifest['ecod_model_manifest_sha256']:
        raise ValueError('ECOD model manifest checksum mismatch')
    return rows,manifest
