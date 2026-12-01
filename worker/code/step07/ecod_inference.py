"""Inductive ECOD: frozen training tails/skew and frozen score ECDF, no fit on queries.

Matches worker/code/step04_comparison/models.py FrozenECOD (not transductive PyOD).
"""
import json
from pathlib import Path
import numpy as np
from common import digest

ALGORITHM = 'FrozenECOD_training_frozen_v1'
REFERENCE = Path(__file__).resolve().parent/'reference'


def anomaly(values, sorted_features, skew_sign):
    values=np.asarray(values,dtype=np.float64)
    reference=np.asarray(sorted_features,dtype=np.float64)
    sign=np.asarray(skew_sign)
    if (values.ndim!=2 or reference.ndim!=2 or reference.shape[0]<2
            or values.shape[1]!=reference.shape[1] or sign.shape!=(reference.shape[1],)
            or not np.isfinite(values).all() or not np.isfinite(reference).all()
            or not np.isin(sign,[-1,0,1]).all() or not np.all(np.diff(reference,axis=0)>=0)):
        raise ValueError('Invalid finite ECOD query/reference dimensions or order')
    n=len(reference);result=np.zeros(len(values))
    for j in range(values.shape[1]):
        column=reference[:,j]
        left=np.searchsorted(column,values[:,j],side='right')/n
        right=(n-np.searchsorted(column,values[:,j],side='left'))/n
        ul=-np.log(np.maximum(left,1/n));ur=-np.log(np.maximum(right,1/n))
        skew_tail=ul*(sign[j]<=0)+ur*(sign[j]>=0)
        result+=np.maximum(np.maximum(ul,ur),skew_tail)
    return result


def load_models(reference_dir=REFERENCE):
    reference_dir=Path(reference_dir)
    manifest=json.loads((reference_dir/'ecod_model_manifest.json').read_text(encoding='utf-8'))
    if manifest['algorithm']!=ALGORITHM:
        raise ValueError('ECOD model required; IF is not a valid final-model input')
    models={}
    for name,meta in manifest['models'].items():
        if meta['train_start']!='2016-01-01' or meta['train_end']!='2023-12-31':
            raise ValueError('Frozen ECOD training period mismatch')
        path=reference_dir/meta['filename']
        if digest(path)!=meta['sha256']:raise ValueError('ECOD reference checksum mismatch')
        with np.load(path,allow_pickle=False) as source:
            model={k:source[k].copy() for k in ['sorted_features','skew_sign','anomaly_reference']}
        ref=model['anomaly_reference']
        if (model['sorted_features'].shape!=(meta['train_rows'],len(meta['columns']))
                or ref.shape!=(meta['train_rows'],) or not np.isfinite(ref).all()
                or not np.all(np.diff(ref)>=0)):
            raise ValueError('Invalid ECOD training reference')
        model['columns']=meta['columns'];models[name]=model
    return models,manifest


def score(values,model):
    native=anomaly(values,model['sorted_features'],model['skew_sign'])
    ref=model['anomaly_reference']
    return 100*np.searchsorted(ref,native,side='right')/len(ref)
