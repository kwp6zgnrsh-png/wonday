from pathlib import Path
import csv,json,hashlib,math
import numpy as np
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import SimpleDocTemplate,Paragraph,Spacer,Table,TableStyle,PageBreak
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib import colors
import pypdfium2 as pdfium
import argparse

def main():
 parser=argparse.ArgumentParser(description='저장 IF 점수로 지급기준표와 ECOD 비교 결과 생성')
 project=Path(__file__).resolve().parents[3]
 data=project/'worker/data/gyeonggi_processed'
 parser.add_argument('--if-scores',type=Path,default=data/'step04/recovered_daily_20261125/weather_ai_scores.csv')
 parser.add_argument('--comparison',type=Path,default=data/'insurance_payout_inputs/composite_ecod_recalculated_wide.csv')
 parser.add_argument('--output-dir',type=Path,default=data/'insurance_payout/IF')
 args=parser.parse_args()
 source=args.if_scores;ec=args.comparison;OUT=args.output_dir
 for path in (source,ec):
  if not path.is_file():parser.error(f'입력 파일이 없습니다: {path}')
 OUT.mkdir(parents=True,exist_ok=True)
 def read(p):
  with p.open(encoding='utf-8-sig',newline='') as f:return list(csv.DictReader(f))
 def write(name,rows):
  with (OUT/name).open('w',encoding='utf-8-sig',newline='') as f:
   w=csv.DictWriter(f,fieldnames=list(rows[0]));w.writeheader();w.writerows(rows)
 keys=['station_code','work_date','work_start','work_end','is_mountain']
 def key(r):return tuple(r[k] for k in keys)
 a=read(source);b=read(ec);lookup={key(r):r for r in a}
 assert len(lookup)==len(a) and len({key(r) for r in b})==len(b) and set(lookup)=={key(r) for r in b}, '입력 키 중복 또는 불일치'
 def num(x):return float(x) if x else float('nan')
 groups=['노지 수확','노지 정식','노지 농약 살포','시설 수확','시설 정식','시설 농약 살포']
 weights={'1안':[(.60,.25,.15),(.50,.35,.15),(.30,.55,.15)]+[(.25,.60,.15)]*3,'2안':[(.635,.265,.10),(.529,.371,.10),(.318,.582,.10)]+[(.265,.635,.10)]*3,'3안':[(.565,.235,.20),(.471,.329,.20),(.282,.518,.20)]+[(.235,.565,.20)]*3}
 wide=[];summ=[];comp=[]
 for r in b:
  f=lookup[key(r)];assert f['period']==r['period']
  o={k:r[k] for k in keys+['period']}
  for k in ['S_R','S_W','S_H']:o[k]=num(r[k])
  for k in ['S_AI1','S_AI2']:o[k]=num(f[k])
  for plan,ws in weights.items():
   for g,w in zip(groups,ws):o[f'{plan}_{g}_R1']=sum(x*o[k] for x,k in zip(w,['S_R','S_W','S_AI1']))
   ai={'1안':.15,'2안':.10,'3안':.20}[plan];o[f'{plan}_6개 작업군 공통_R2']=(1-ai)*o['S_H']+ai*o['S_AI2']
  o['초기IF_농약살포_R1']=.25*o['S_R']+.60*o['S_W']+.15*o['S_AI1']
  wide.append(o)
 for plan in weights:
  for group,idx in [(g,'R1') for g in groups]+[('6개 작업군 공통','R2')]:
   col=f'{plan}_{group}_{idx}'
   v=np.array([r[col] for r in wide]);e=np.array([num(r[col]) for r in b]);val=np.array([r['period']=='validation' for r in b]);valid=val&np.isfinite(v);x=v[valid]
   bands=np.searchsorted([60,75,90],x,side='right');counts=np.bincount(bands,minlength=4);assert sum(counts)==len(x)
   rec=dict(plan=plan,group=group,index=idx,valid=len(x),below60=int(counts[0]),band60_75=int(counts[1]),band75_90=int(counts[2]),band90=int(counts[3]),trigger_pct=100*float((x>=60).mean()))
   for opt,rates in {'A':[0,.3,.3,.3],'B':[0,.18,.36,.6],'C':[0,.24,.48,.8]}.items():rec['mean_payout_'+opt]=float(np.array(rates)[bands].mean()*120000)
   summ.append(rec)
   common=valid&np.isfinite(e);comp.append(dict(plan=plan,group=group,index=idx,common_valid=int(common.sum()),IF_trigger_pct=float((v[common]>=60).mean()*100),ECOD_trigger_pct=float((e[common]>=60).mean()*100)))
 write('frequency_and_payout.csv',summ);write('IF_ECOD_matched_comparison.csv',comp)
 write('composite_if_scores.csv',[{k:('' if isinstance(v,float) and not math.isfinite(v) else v) for k,v in r.items()} for r in wide])
 # Training-only alternative thresholds, evaluated out of sample.
 thresholds=[]
 for group,idx in [(g,'R1') for g in groups[:4]]+[('6개 작업군 공통','R2')]:
  col=f'1안_{group}_{idx}';train=np.array([r[col] for r in wide if r['period']=='train' and math.isfinite(r[col])]);val=np.array([r[col] for r in wide if r['period']=='validation' and math.isfinite(r[col])])
  for opt,qs in {'절약형':[.975,.99,.995],'균형형':[.95,.98,.995],'확대형':[.93,.97,.99]}.items():
   cuts=np.ceil(np.quantile(train,qs)).astype(int);assert cuts[0]<cuts[1]<cuts[2]
   thresholds.append(dict(option=opt,group=group,index=idx,cut1=int(cuts[0]),cut2=int(cuts[1]),cut3=int(cuts[2]),validation_trigger_pct=float((val>=cuts[0]).mean()*100)))
 write('individual_thresholds.csv',thresholds)
 meta={'sources':{str(p):hashlib.sha256(p.read_bytes()).hexdigest() for p in [source,ec]},'method':'Reuse saved STEP04 IF scores; recompute STEP05 and payouts. No IF retraining. Same recalibrated physical scores and weights as ECOD comparison.','IF_model_ids':{k:sorted({r[k+'_model_id'] for r in a}) for k in ['AI1','AI2']},'rows':len(wide),'weights':weights,'evaluation':'2024-2025','training':'2016-2023','wage':120000,'claim_rule':'Actual cancellation cause selects R1 or R2; no double payment. Missing selected index is held.','limitations':'Weights and payout rates are scenarios, not fitted cancellation losses. Facility groups are comparison scenarios, not validated facility models.'}
 (OUT/'run_report.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf-8')
 pdfmetrics.registerFont(TTFont('K','C:/Windows/Fonts/malgun.ttf'));pdfmetrics.registerFont(TTFont('KB','C:/Windows/Fonts/malgunbd.ttf'))
 style=ParagraphStyle('p',fontName='K',fontSize=9,leading=14,wordWrap='CJK');title=ParagraphStyle('t',fontName='KB',fontSize=19,leading=28,spaceAfter=15)
 story=[]
 def p(t):story.extend([Paragraph(t,style),Spacer(1,10)])
 def table(head,rows):
  data=[[Paragraph(str(c),style) for c in row] for row in [head]+rows];t=Table(data,colWidths=[510/len(head)]*len(head),repeatRows=1);t.setStyle(TableStyle([('BACKGROUND',(0,0),(-1,0),colors.HexColor('#dceeee')),('VALIGN',(0,0),(-1,-1),'TOP'),('GRID',(0,0),(-1,-1),.3,colors.lightgrey),('TOPPADDING',(0,0),(-1,-1),7),('BOTTOMPADDING',(0,0),(-1,-1),7)]));story.extend([t,Spacer(1,12)])
 story.append(Paragraph('IF 기반 보험금 지급기준표',title))
 p('2026.11.30 | STEP04 IF 저장 결과로 STEP05·지급 구간 재계산')
 p('기상 S값 + IF 백분위 이상점수 → 작업별 R1·R2 → 취소 사유별 지수 선택 → 지급률 적용. IF를 새로 학습하지 않고 기존 복원 일자료 기반 IF 결과를 사용했다. ECOD와 비교할 때 기상 S값·가중치·평가기간을 동일하게 맞췄다.')
 table(['지수 구간','A 단순형','B 균형형','C 강화형'],[['60 미만','0%','0%','0%'],['60~75 미만','30%','18%','24%'],['75~90 미만','30%','36%','48%'],['90 이상','30%','60%','80%']])
 p('일급 12만원 기준 B 지급액은 21,600원 / 43,200원 / 72,000원. 실제 취소 및 계약 조건 충족을 전제로 한다. 강수·강풍 취소는 R1, 고온 취소는 R2를 적용한다. 중복 지급하지 않으며 사유 불명·복합 사유와 선택 지수 결측은 보완 확인한다.')
 table(['작업군','강수 / 강풍 / IF (1안)'],[[g,' / '.join(str(round(x*100,1)) for x in w)] for g,w in zip(groups,weights['1안'])])
 p('R2는 1안 온열 85%+IF 15%. 2안 IF 10%, 3안 IF 20%를 비교했다. ECOD와 조건을 맞추기 위해 노지 살포는 30/55/15를 사용했다. 초기 IF 코드의 25/60/15 결과도 별도 열로 보존했다. 시설은 비교 시나리오이며 시설 전용 입력 검증은 별도 필요하다.')
 story.append(PageBreak());story.append(Paragraph('평가기간 탐지 빈도와 지급액',title))
 p('2024~2025년 유효 관측소·작업일 기준. 아래는 지수 1안이며 동일 시설 3종은 한 번 표시한다. 평균 지급액은 모든 발동일에 적격 취소가 있었다고 가정한 기상 시나리오 비용이다.')
 sel=[s for s in summ if s['plan']=='1안' and s['group'] not in groups[4:]]
 table(['작업·지수','유효 행','60~75','75~90','90 이상','발동률'],[[s['group']+' '+s['index'],s['valid'],s['band60_75'],s['band75_90'],s['band90'],f"{s['trigger_pct']:.2f}%"] for s in sel])
 table(['작업·지수','A 원/일','B 원/일','C 원/일'],[[s['group']+' '+s['index']]+[f"{s['mean_payout_'+o]:,.2f}" for o in 'ABC'] for s in sel])
 p('결측은 0점으로 채우지 않고 해당 지수의 분모에서 제외했다. 관측소·작업일 수는 실제 가입자 수나 사고 건수가 아니다. 실제 취소 이력이 없어 이 결과만으로 확정 보험료를 제시하지 않는다.')
 story.append(PageBreak());story.append(Paragraph('ECOD 비교 및 개별 경계 검토',title))
 table(['작업·지수','공통 유효 행','IF 발동률','ECOD 발동률'],[[s['group']+' '+s['index'],s['common_valid'],f"{s['IF_trigger_pct']:.2f}%",f"{s['ECOD_trigger_pct']:.2f}%"] for s in comp if s['plan']=='1안' and s['group'] not in groups[4:]])
 p('두 모델 모두 계산 가능한 동일 행에서 60점 이상 비율을 비교했다. 빈도가 높다고 취소 예측 성능이 좋은 것은 아니다.')
 table(['균형형 개별 경계','1단계','2단계','3단계','평가 발동률'],[[s['group'],s['cut1'],s['cut2'],s['cut3'],f"{s['validation_trigger_pct']:.2f}%"] for s in thresholds if s['option']=='균형형'])
 p('개별 경계는 2016~2023년 IF 복합지수의 95·98·99.5백분위수를 정수 올림하여 정했다. 각 경계부터 B 지급률 18·36·60%를 적용하는 대안이다. 평가기간은 경계 결정에 사용하지 않았다. 절약형·확대형은 동봉 CSV에 포함했다. 이 표는 채택이 확정된 약관이 아닌 비교안이다.')
 p('동봉 자료: 전체 IF 복합지수, 가중치 3안별 지급 빈도·평균액, 동일 행 ECOD 비교, 개별 경계 3안, 입력 해시 및 모델 ID. 가중치와 지급률은 실제 취소 라벨로 최적화한 값이 아니다.')
 path=OUT/'WONDAY_IF_보험금지급기준.pdf';SimpleDocTemplate(str(path),rightMargin=42,leftMargin=42,topMargin=38,bottomMargin=38).build(story)
 doc=pdfium.PdfDocument(str(path))
 for i,pg in enumerate(doc):pg.render(scale=1.3).to_pil().save(str(OUT/f'preview_{i+1}.png'))
 assert len(doc)==3,len(doc)
 print(json.dumps({'pages':len(doc),'rows':len(wide),'baseline':sel},ensure_ascii=False))


if __name__ == '__main__':
 main()
