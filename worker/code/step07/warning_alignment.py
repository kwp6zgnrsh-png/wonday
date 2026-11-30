"""Join historical city warning intervals to station workdays, in KST."""
import argparse
from datetime import datetime,time
import json
from pathlib import Path
import re
from common import read,write_csv
from reconstruct_warning_intervals import GYEONGGI_CITIES


def overlap_minutes(start,end,day):
    return max(0.,(min(end,datetime.combine(day,time(17)))-max(start,datetime.combine(day,time(8)))).total_seconds()/60)


def station_mapping(path):
    result=[]
    for row in read(path):
        matches=[city for city in GYEONGGI_CITIES if re.match(r'^'+re.escape(city)+r'(?:시|군|\s|$)',row['station_name'])]
        if len(matches)!=1:raise ValueError('Unresolved historical station city')
        result.append(dict(**row,warning_city=matches[0]))
    if len({r['station_code'] for r in result})!=len(result):raise ValueError('Duplicate station')
    return result


def run(a):
    mapping={r['station_code']:r['warning_city'] for r in station_mapping(a.stations)}
    intervals=json.loads(a.intervals.read_text(encoding='utf-8'))
    keys=sorted({(r['station_code'],r['work_date']) for r in read(a.components) if '2024-01-01'<=r['work_date']<='2025-12-31'})
    rows=[]
    for station,day in keys:
        row=dict(station_code=station,work_date=day)
        for hazard in ['heat','rain']:
            row[hazard+'_warning_minutes']=sum(overlap_minutes(datetime.fromisoformat(r['start']),datetime.fromisoformat(r['end']),datetime.fromisoformat(day).date())
                for r in intervals if r['city']==mapping[station] and r['hazard']==hazard)
        rows.append(row)
    a.output.parent.mkdir(parents=True,exist_ok=True);write_csv(a.output,rows)
    print('Aligned station-days:',len(rows))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    for name in ['components','stations','intervals','output']:p.add_argument('--'+name,type=Path,required=True)
    run(p.parse_args())
