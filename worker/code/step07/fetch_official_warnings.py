"""Download publicly queryable KMA regional warning bulletins; no login/API key."""
import argparse
import calendar
from concurrent.futures import ThreadPoolExecutor,as_completed
from datetime import datetime
import hashlib
import html
import json
from pathlib import Path
import re
import time
from urllib.parse import urlencode
from urllib.request import Request,urlopen

BASE='https://data.kma.go.kr'
LIST='/data/weatherReport/wsrList.do?pgmNo=647'
DETAIL='/data/weatherReport/detailLayerPopup.do'


def plain(value):
    value=re.sub(r'<br\s*/?>','\n',value,flags=re.I)
    return html.unescape(re.sub(r'<[^>]+>','',value)).strip()


def parse_list(text):
    count=re.search(r'전체\s+([\d,]+)건',text)
    if not count:raise ValueError('No official list total found')
    rows=[]
    for tr in re.findall(r'<tr\b[^>]*>(.*?)</tr>',text,re.S|re.I):
        link=re.search(r"openDetail\('([^']*)','([^']*)',\s*'([^']*)',\s*'([^']*)'\)",tr)
        if not link:continue
        title=re.search(r'class="col_tit">(.*?)</td>',tr,re.S)
        if not title:raise ValueError('Missing bulletin title')
        fc,seq,inp,office=link.groups()
        rows.append(dict(published_at=fc,sequence=seq,input_time=inp,office=office,title=plain(title.group(1))))
    return int(count.group(1).replace(',','')),rows


def parse_detail(text):
    fields={plain(k):plain(v) for k,v in re.findall(
        r'<strong class="tit_item">(.*?)</strong>\s*<div class="cont">(.*?)</div>',text,re.S)}
    required={'발표시각','지역','발효시각','해당지역','내용'}
    if not required<=set(fields):raise ValueError('Official detail fields missing')
    return fields


def request(path,params,destination):
    if destination.exists():
        body=destination.read_bytes();source='cache'
    else:
        for attempt in range(3):
            try:
                req=Request(BASE+path,data=urlencode(params).encode(),headers={
                    'User-Agent':'Mozilla/5.0','Referer':BASE+'/data/weatherReport/wsrList.do',
                    'Accept-Language':'ko-KR,ko;q=0.9'})
                with urlopen(req,timeout=25) as response:body=response.read()
                body.decode('utf-8')
                destination.parent.mkdir(parents=True,exist_ok=True)
                destination.write_bytes(body);source='download';break
            except Exception:
                if attempt==2:raise
                time.sleep(1+attempt)
        time.sleep(.1)
    return body.decode('utf-8'),dict(url=BASE+path,post_parameters=params,
        file=str(destination),sha256=hashlib.sha256(body).hexdigest(),bytes=len(body),source=source)


def month_params(year,month,page):
    return dict(startDt=f'{year}{month:02}01',endDt=f'{year}{month:02}{calendar.monthrange(year,month)[1]:02}',
        stnIds='_109#_112',elementCds='H,R',pageIndex=str(page),schListCnt='100',
        lrgClssCd='WRN',mddlClssCd='WRN01',serviceSe='F00102',dataFormCd='F00502',pgmNo='647',menuNo='631')


def run(out):
    out.mkdir(parents=True,exist_ok=True)
    months=[(2023,12)]+[(y,m) for y in (2024,2025) for m in range(1,13)]+[(2026,1)]
    manifest=[];month_totals=[];all_rows=[]
    for year,month in months:
        prefix=f'{year}{month:02}'
        text,entry=request(LIST,month_params(year,month,1),out/'lists'/f'{prefix}_p001.html')
        total,rows=parse_list(text);manifest.append(entry)
        pages=(total+99)//100
        for page in range(2,pages+1):
            params=month_params(year,month,page)
            params['totCnt']=str(total)  # Public form requires the prior result count on page changes.
            text,entry=request(LIST,params,out/'lists'/f'{prefix}_p{page:03}.html')
            total2,more=parse_list(text)
            if total2!=total:raise ValueError('Historical list total changed during retrieval')
            manifest.append(entry);rows.extend(more)
        if len(rows)!=total:raise ValueError(f'Month pagination incomplete: {prefix}: {len(rows)}/{total}')
        month_totals.append(dict(month=prefix,total=total,pages=pages))
        all_rows.extend(rows)
        print(f'Official regional list {prefix}: {total} bulletins',flush=True)
    # Current portal accepts H/R filters but may include unrelated titles. Audit all list rows.
    selected=[r for r in all_rows if '폭염' in r['title'] or '호우' in r['title'] or
              not any(n in r['title'] for n in ('강풍','풍랑','한파','건조','대설','태풍','해일','안개','황사','열대야'))]
    unique={tuple(r[k] for k in ('published_at','sequence','input_time','office')):r for r in selected}
    if len(unique)!=len(selected):raise ValueError('Duplicate monthly bulletin keys')
    print(f'Fetching actual heat/rain bulletins: {len(selected)} of {len(all_rows)} regional bulletins',flush=True)
    def fetch(row):
        params=dict(code='WRN',fcTma=row['published_at'],mnbyFcNo=row['sequence'],inpTma=row['input_time'],stnId=row['office'])
        key=row['input_time']+'_'+row['office']+'_'+row['sequence']
        text,entry=request(DETAIL,params,out/'details'/(key+'.html'))
        fields=parse_detail(text)
        if fields['발표시각']!=row['published_at']:raise ValueError('Detail publication time mismatch')
        return dict(**row,fields=fields,source_file=entry['file'],source_sha256=entry['sha256']),entry
    records=[];errors=[]
    with ThreadPoolExecutor(max_workers=2) as pool:
        jobs={pool.submit(fetch,r):r for r in selected}
        for future in as_completed(jobs):
            try:
                record,entry=future.result();records.append(record);manifest.append(entry)
            except Exception as e:errors.append(dict(bulletin=jobs[future],error=str(e)))
            if (len(records)+len(errors))%30==0:
                print(f'Official details: {len(records)}/{len(selected)}; errors={len(errors)}',flush=True)
    records.sort(key=lambda r:(r['published_at'],r['office'],r['sequence'],r['input_time']))
    (out/'bulletins.json').write_text(json.dumps(records,ensure_ascii=False,indent=2),encoding='utf-8')
    report=dict(status='complete' if not errors else 'incomplete',retrieved_at_kst=datetime.now().isoformat(),
        source=BASE+'/data/weatherReport/wsrList.do',region_filter='서울·인천·경기도: _109#_112',
        period='2023-12-01/2026-01-31',primary_evaluation='2024-01-01/2025-12-31',
        monthly_pagination=month_totals,total_regional_list_rows=len(all_rows),selected_detail_rows=len(selected),
        downloaded_details=len(records),errors=errors,requests=manifest)
    (out/'download_manifest.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    if errors:raise RuntimeError(f'Incomplete official bulletin download: {len(errors)} errors')
    print(f'Official bulletin download complete: {len(records)}',flush=True)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--output-dir',type=Path,required=True)
    run(p.parse_args().output_dir)
