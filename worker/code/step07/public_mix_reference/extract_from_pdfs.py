import argparse, csv, hashlib, json, re
from decimal import Decimal
from pathlib import Path
from pypdf import PdfReader

parser = argparse.ArgumentParser(description='Extract hired task hours; area crosswalk is explicitly transcribed below. Requires pypdf.')
parser.add_argument('--labor-pdf', type=Path, required=True)
parser.add_argument('--area-pdf', type=Path, required=True)
parser.add_argument('--output-dir', type=Path, default=Path(__file__).resolve().parent)
args = parser.parse_args()
OUT = args.output_dir
OUT.mkdir(exist_ok=True)
LABOR = args.labor_pdf
AREA = args.area_pdf
# PDF page numbers are one-based; area values transcribed from the 2024 national row.
# Fruit-bearing area is used for mature orchard production tasks.
MAPPING = [
 (127,'겉보리',6398,73,'OPEN_FIELD','direct'),
 (128,'쌀보리',11432,73,'OPEN_FIELD','direct'),
 (129,'밀',9536,74,'OPEN_FIELD','direct'),
 (131,'고구마',17732,74,'OPEN_FIELD','direct'),
 (132,'봄감자',17870,74,'OPEN_FIELD','direct'),
 (133,'가을감자',2171,74,'OPEN_FIELD','direct'),
 (134,'노지수박',2070,79,'OPEN_FIELD','direct'),
 (137,'노지당근',3054,83,'OPEN_FIELD','direct'),
 (138,'노지봄배추',3102,80,'OPEN_FIELD','direct'),
 (139,'노지가을배추',13076,80,'OPEN_FIELD','direct'),
 (141,'노지시금치',2370,81,'OPEN_FIELD','direct'),
 (142,'노지양배추',8347,81,'OPEN_FIELD','direct'),
 (145,'노지생강',2491,84,'OPEN_FIELD','direct'),
 (146,'시설수박',8603,79,'FACILITY','direct'),
 (147,'시설참외',4294,78,'FACILITY','direct'),
 (148,'시설딸기',5525,79,'FACILITY','soil_strawberry_hours_represent_all_systems'),
 (150,'시설오이',3049,78,'FACILITY','direct'),
 (151,'시설호박',2347,78,'FACILITY','direct'),
 (152,'시설토마토',6086,79,'FACILITY','soil_normal_tomato_hours_represent_all_tomatoes'),
 (158,'시설시금치',2051,81,'FACILITY','direct'),
 (159,'시설상추',3470,81,'FACILITY','direct'),
 (161,'시설고추',3717,83,'FACILITY','direct'),
 (163,'사과',24066,85,'OPEN_FIELD','fruit_bearing_orchard_as_open_field'),
 (164,'배',8529,85,'OPEN_FIELD','fruit_bearing_orchard_as_open_field'),
 (165,'복숭아',15405,86,'OPEN_FIELD','fruit_bearing_orchard_as_open_field'),
 (171,'자두',5157,87,'OPEN_FIELD','fruit_bearing_orchard_as_open_field'),
 (174,'참깨',18856,88,'OPEN_FIELD','direct'),
 (177,'들깨',38390,88,'OPEN_FIELD','direct'),
]

def extract_rows(page, crop):
    result = {'HARVEST': [], 'TRANSPLANTING': [], 'PESTICIDE_SPRAYING': []}
    for line in page.extract_text().splitlines():
        if line.startswith('수확'): task = 'HARVEST'
        elif line.startswith('아주심기'): task = 'TRANSPLANTING'
        elif line.startswith(('병충해 방제', '제초제 살포')): task = 'PESTICIDE_SPRAYING'
        else: continue
        cells = line.split()
        nums = cells[-9:]
        if len(nums) != 9 or not all(re.fullmatch(r'\d+\.\d+|-', n) for n in nums):
            raise ValueError((crop, line))
        # Six first columns: own male/female/total; hired male/female/total.
        result[task].append((line[:line.find(nums[0])].strip(), Decimal(0 if nums[5] == '-' else nums[5])))
    if not result['HARVEST'] or not result['PESTICIDE_SPRAYING']:
        raise ValueError(f'Missing expected tasks for {crop}')
    return result

reader = PdfReader(LABOR)
rows = []
for p, crop, area, area_page, environment, assumption in MAPPING:
    tasks = extract_rows(reader.pages[p-1], crop)
    for task, values in tasks.items():
        rows.append(dict(crop=crop, work_group=f'{environment}_{task}', area_ha=area,
            hired_hours_per_10a=str(sum((v for _, v in values), Decimal(0))),
            labor_pdf_page=p, labor_printed_page=p-6, area_pdf_page=area_page,
            area_printed_page=area_page-13, labor_year=2024, area_year=2024,
            task_source_labels=';'.join(k for k,_ in values) or 'no_transplanting_row_in_orchard_table',
            mapping_assumption=assumption))
with (OUT/'crop_exposures_2024.csv').open('w',encoding='utf-8-sig',newline='') as f:
    writer=csv.DictWriter(f,fieldnames=list(rows[0]));writer.writeheader();writer.writerows(rows)
meta = dict(version='public_labor_area_proxy_2024_v1', extracted_crop_count=len(MAPPING),
    labor_url='https://www.nongsaro.go.kr/portal/ps/pst/pstb/pstbc/mngmtDtaDtl.ps?menuId=PS03213&nttSn=842',
    labor_download_url='https://www.nongsaro.go.kr/portal/bsFileDownload.do?atchmnflGroupEsntlCode=BS000000045358&atchmnflSn=0',
    area_url='https://www.mafra.go.kr/bbs/home/789/592919/download.do',
    labor_sha256=hashlib.sha256(LABOR.read_bytes()).hexdigest(),
    area_sha256=hashlib.sha256(AREA.read_bytes()).hexdigest(),
    extracted_csv_sha256=hashlib.sha256((OUT/'crop_exposures_2024.csv').read_bytes()).hexdigest(),
    denominator='Hired hours times crop area, within mapped crops and covered tasks only; NOT all Korean agricultural worker-days',
    exclusions=['rice, soybeans, garlic, onions and field peppers: outside the RDA national 51-crop labor table',
        'fresh corn vs grain corn: missing separate compatible area',
        'radish and highland cabbage: area categories aggregate multiple growing seasons',
        'field green onions and shallots: separate areas unavailable in selected yearbook table',
        'tomato subtypes and hydroponic strawberries: use representative profiles, not duplicate acreage',
        'eggplant, paprika, chives, melon, grape by facility, citrus by facility, sweet persimmon, kiwi, blueberry, rose, omija: compatible separate areas not joined',
        'ginseng: four-year cycle excluded',
        'pruning, thinning, packing, transport separate from harvest, and other noncovered work: excluded'],
    limitations=['Source work hours are rounded to 0.1h; a printed zero is not proof of no work.',
        'Disease/pest control is a broad proxy for pesticide spraying; nonchemical controls cannot be separated.',
        'Some staple harvest rows include transportation.',
        'Working hours are converted to exposure shares assuming equal day lengths across groups.',
        'No empirical monthly timing, location, weather cancellation or reason distribution is inferred.'])
(OUT/'sources.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
print(json.dumps({'crops':len(MAPPING),'rows':len(rows)},ensure_ascii=False))
