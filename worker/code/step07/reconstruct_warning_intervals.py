"""Reconstruct actual KMA warning intervals from official public bulletin commands."""
import argparse
from collections import defaultdict
from datetime import datetime
import json
from pathlib import Path
import re

GYEONGGI_CITIES=set('광명 과천 안산 시흥 부천 김포 동두천 연천 포천 가평 고양 양주 의정부 수원 성남 안양 구리 남양주 오산 평택 군포 의왕 하남 이천 안성 화성 광주 파주 용인 여주 양평'.split())
HAZARDS={'폭염':'heat','호우':'rain'}


def blocks(value):
    matches=list(re.finditer(r'(?:^|\n)\s*\((\d+)\)\s*([^:\n]+)\s*:\s*',value))
    result={}
    for i,m in enumerate(matches):
        end=matches[i+1].start() if i+1<len(matches) else len(value)
        result[m.group(1)]=(re.sub(r'\s+','',m.group(2)),value[m.end():end].strip())
    if value.strip() and not result:raise ValueError('Unrecognized official numbered command format')
    return result


def cities_from_text(value):
    result=set()
    for m in re.finditer(r'경기도\s*(?:\(([^)]*)\))?',value):
        inside=m.group(1)
        if inside is None:result.update(GYEONGGI_CITIES);continue
        excluded='제외' in inside
        inside=inside.replace('제외','')
        tokens={x.strip() for x in inside.split(',') if x.strip()}
        normalized={x if x in GYEONGGI_CITIES else re.sub(r'[시군]$','',x) for x in tokens}
        if not normalized<=GYEONGGI_CITIES:raise ValueError(f'Unknown or subdivided historical Gyeonggi area: {inside}')
        result.update(GYEONGGI_CITIES-normalized if excluded else normalized)
    return sorted(result)


def parse_effective_time(text):
    m=re.search(r'(\d{4})년\s*(\d{1,2})월\s*(\d{1,2})일\s*(\d{1,2})시\s*(\d{1,2})분',text)
    if not m:raise ValueError(f'Unrecognized official effective time: {text}')
    return datetime(*map(int,m.groups()))


def parse_commands(records):
    commands=[];sections=0;non_gyeonggi=0
    for b in records:
        times=blocks(b['fields']['발효시각']);areas=blocks(b['fields']['해당지역'])
        for n,(heading,when) in times.items():
            if not any(h in heading for h in HAZARDS):continue
            sections+=1
            m=re.fullmatch(r'(폭염|호우)(주의보|경보)(대치해제|발표|변경|해제|대치|연장)',heading)
            if not m:raise ValueError(f'Unrecognized heat/rain command: {heading}')
            if n not in areas or areas[n][0]!=heading:raise ValueError('Effect/area command mismatch')
            kind,level,command=m.groups();region=areas[n][1]
            cities=cities_from_text(region)
            if not cities:non_gyeonggi+=1
            ef=parse_effective_time(when)
            for city in cities:
                commands.append(dict(hazard=HAZARDS[kind],city=city,level=3 if level=='경보' else 2,
                    command=command,published_at=b['published_at'],effective_at=ef.isoformat(timespec='minutes'),
                    input_time=b['input_time'],bulletin_sequence=b['sequence'],office=b['office'],
                    original_heading=heading,original_area=region,source_file=b['source_file'],source_sha256=b['source_sha256']))
    return commands,dict(heat_rain_command_sections=sections,non_gyeonggi_sections=non_gyeonggi,city_commands=len(commands))


def intervals_from_commands(commands):
    by_key=defaultdict(list)
    for c in commands:by_key[(c['hazard'],c['city'])].append(c)
    result=[];audit=[];open_final=[];future_inversions=[]
    for (hazard,city),events in sorted(by_key.items()):
        # Flag published-later commands that could supersede a future scheduled command.
        publication_order=sorted(events,key=lambda c:(c['published_at'],c['input_time']))
        for i,c in enumerate(publication_order):
            for previous in publication_order[max(0,i-3):i]:
                if previous['published_at']<c['published_at'] and c['effective_at']<previous['effective_at']:
                    future_inversions.append(dict(hazard=hazard,city=city,previous=previous,current=c))
        events=sorted(events,key=lambda c:(c['effective_at'],c['published_at'],c['input_time']))
        level=0;start=None;start_source=None
        for c in events:
            old=level;release=c['command'] in ('해제','대치해제')
            if release:
                # Explicit hazard/area release closes the hazard. Official national and
                # regional bulletins can label a release 'advisory' after a warning;
                # do not let an old warning persist past an explicit release.
                new=0
                if level!=c['level']:
                    audit.append(dict(issue='explicit_area_release_level_label_differs',prior_level=level,**c))
            else:new=c['level']
            if old==3 and new!=3:
                if c['effective_at']<start:raise ValueError('Negative warning interval')
                if c['effective_at']>start:
                    result.append(dict(hazard=hazard,city=city,start=start,end=c['effective_at'],
                        start_published_at=start_source['published_at'],end_published_at=c['published_at'],
                        start_source_file=start_source['source_file'],end_source_file=c['source_file'],
                        start_command=start_source['original_heading'],end_command=c['original_heading']))
                start=None;start_source=None
            if old!=3 and new==3:start=c['effective_at'];start_source=c
            level=new
        if level==3:open_final.append(dict(hazard=hazard,city=city,start=start,last_command=events[-1]))
    return result,audit,open_final,future_inversions


def run(source,out):
    out.mkdir(parents=True,exist_ok=True)
    download=json.loads((source/'download_manifest.json').read_text(encoding='utf-8'))
    if download['status']!='complete':raise ValueError('Official source download is incomplete')
    records=json.loads((source/'bulletins.json').read_text(encoding='utf-8'))
    commands,counts=parse_commands(records)
    intervals,audit,open_final,inversions=intervals_from_commands(commands)
    report=dict(status='needs_review' if open_final or inversions else 'reconstructed',
        **counts,warning_intervals=len(intervals),transition_audit_rows=len(audit),
        open_warning_at_buffer_end=open_final,published_effective_order_inversions=inversions,
        time_zone='Asia/Seoul; all naive time strings explicitly interpreted as KST',
        warning_definition='Only actual level3; advisory change ends warning; explicit hazard/area release ends it regardless of release level label',
        buffer_period=download['period'])
    for name,data in [('commands',commands),('warning_intervals',intervals),('transition_audit',audit),('reconstruction_report',report)]:
        (out/(name+'.json')).write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in report.items() if k not in ('open_warning_at_buffer_end','published_effective_order_inversions')},indent=2))
    print('Open warnings:',len(open_final),'future inversions:',len(inversions))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--source',type=Path,required=True)
    p.add_argument('--output-dir',type=Path,required=True);a=p.parse_args();run(a.source,a.output_dir)
