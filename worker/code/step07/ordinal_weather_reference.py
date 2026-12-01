"""Model-independent weather exposure summaries and ordinal research labels."""
import csv
import math
from pathlib import Path

import numpy as np


def physical_number(value, minimum=None, maximum=None):
    if value.strip().upper() in ('','-','X','NA','N/A','NONE','NULL'):
        return math.nan
    n=float(value)
    if not math.isfinite(n) or (minimum is not None and n<minimum) or (maximum is not None and n>maximum):
        return math.nan
    return n


def apparent_matrix(t,h):
    """Vectorized physical measurement formula, same KMA/Stull formula as STEP03."""
    wet=(t*np.arctan(.151977*np.sqrt(h+8.313659))+np.arctan(t+h)-np.arctan(h-1.676331)
         +.00391838*h**1.5*np.arctan(.023101*h)-4.686035)
    return -.2442+.55399*wet+.45535*t-.0022*wet**2+.00278*wet*t+3.


def aggregate_exposure(clean, targets, config):
    """Read raw 10-minute observations; never read any risk/model scores.

    targets maps station/date -> {'is_mountain': bool, 'period': str}.
    Missing observations remain missing and exclude the day from ordinal evaluation.
    """
    keys=sorted(targets)
    indices={k:i for i,k in enumerate(keys)}
    x=np.full((len(keys),54,4),np.nan,dtype=float)
    seen=np.zeros((len(keys),54),dtype=bool)
    scanned=matched=0
    with Path(clean).open(encoding='utf-8-sig',newline='') as stream:
        reader=csv.reader(stream)
        header=next(reader)
        names=['station_code','observed_at','temperature_c','humidity_pct','wind_mps','rain_10min_mm']
        positions=[header.index(n) for n in names]
        sc,ts,tc,hc,wc,rc=positions
        for row in reader:
            scanned+=1
            if scanned%2000000==0:print(f'Raw observations scanned: {scanned:,}',flush=True)
            stamp=row[ts];i=indices.get((row[sc],stamp[:10]))
            if i is None:continue
            minute=int(stamp[11:13])*60+int(stamp[14:16])
            if not 480<minute<=1020:continue
            if minute%10 or stamp[17:19]!='00':raise ValueError('Invalid 10-minute ending timestamp')
            slot=(minute-480)//10-1
            if seen[i,slot]:raise ValueError('Duplicate raw observation in reference work window')
            seen[i,slot]=True;matched+=1
            x[i,slot]=[physical_number(row[tc]),physical_number(row[hc],0,100),
                       physical_number(row[wc],0),physical_number(row[rc],0)]
    full=seen.all(axis=1)&np.isfinite(x).all(axis=(1,2))
    keep=np.flatnonzero(full)
    a=x[full]
    peak=apparent_matrix(a[:,:,0],a[:,:,1])
    rain=a[:,:,3];sums=np.concatenate([np.zeros((len(a),1)),np.cumsum(rain,axis=1)],axis=1)
    rain3=(sums[:,18:]-sums[:,:-18]).max(axis=1)
    mountain=np.array([targets[keys[i]]['is_mountain'] for i in keep])
    wc=config['wind'];advisory=np.where(mountain,wc['mountain_advisory_mps'],wc['nonmountain_advisory_mps'])
    warning=np.where(mountain,wc['mountain_warning_mps'],wc['nonmountain_warning_mps'])
    advisory_minutes=(a[:,:,2]>=advisory[:,None]).sum(axis=1)*10
    warning_minutes=(a[:,:,2]>=warning[:,None]).sum(axis=1)*10
    heat_minutes={i:(peak>=config['heat'][f'grade{i}_apparent_c']).sum(axis=1)*10 for i in (1,2,3)}
    features=[]
    for j,i in enumerate(keep):
        k=keys[i]
        features.append(dict(station_code=k[0],work_date=k[1],period=targets[k]['period'],
            is_mountain=bool(mountain[j]),raw_work_rain_mm=float(rain[j].sum()),
            raw_max_3h_rain_mm=float(rain3[j]),raw_wet_minutes=int((rain[j]>0).sum()*10),
            raw_max_mean_wind_mps=float(a[j,:,2].max()),wind_advisory_minutes=int(advisory_minutes[j]),
            wind_warning_minutes=int(warning_minutes[j]),raw_peak_apparent_c=float(peak[j].max()),
            raw_heat_minutes_ge31=int((peak[j]>=31).sum()*10),
            heat_grade1_threshold_minutes=int(heat_minutes[1][j]),
            heat_grade2_threshold_minutes=int(heat_minutes[2][j]),
            heat_grade3_threshold_minutes=int(heat_minutes[3][j])))
    excluded=[dict(station_code=keys[i][0],work_date=keys[i][1],period=targets[keys[i]]['period'],
                   observed_intervals=int(seen[i].sum()),finite_temperature=int(np.isfinite(x[i,:,0]).sum()),
                   finite_humidity=int(np.isfinite(x[i,:,1]).sum()),finite_wind=int(np.isfinite(x[i,:,2]).sum()),
                   finite_rain=int(np.isfinite(x[i,:,3]).sum())) for i in np.flatnonzero(~full)]
    audit=dict(scanned_raw_rows=scanned,matched_work_intervals=matched,target_days=len(keys),
               reference_complete_days=len(features),reference_incomplete_days=len(excluded),
               expected_intervals_per_day=54)
    return features,excluded,audit


def exposure_minutes(base,factor):
    return max(10,int(math.ceil(base*factor/10))*10)


def reference_grades(f,config,factor=1.):
    """Use only physical features and prespecified reference rules, never scores."""
    rain=config['rain'];wind=config['wind'];heat=config['heat']
    long_rain=(f['raw_work_rain_mm']>=rain['grade1']['or_work_rain_mm'] and
               f['raw_wet_minutes']>=exposure_minutes(rain['grade1']['and_wet_minutes'],factor))
    rg=0
    if f['raw_max_3h_rain_mm']>=rain['grade1']['max_3h_mm'] or long_rain:rg=1
    if f['raw_max_3h_rain_mm']>=rain['grade2']['max_3h_mm']:rg=2
    if f['raw_max_3h_rain_mm']>=rain['grade3']['max_3h_mm']:rg=3
    wg=0
    if f['wind_advisory_minutes']>=exposure_minutes(wind['grade1_advisory_minutes'],factor):wg=1
    if f['wind_advisory_minutes']>=exposure_minutes(wind['grade2_advisory_minutes'],factor):wg=2
    if f['wind_warning_minutes']>=exposure_minutes(wind['grade3_warning_minutes'],factor):wg=3
    hg=0
    for i in (1,2,3):
        if f[f'heat_grade{i}_threshold_minutes']>=exposure_minutes(heat[f'grade{i}_minutes'],factor):hg=i
    return rg,wg,hg
