"""Compare IF and ECOD using the same latest ECOD contract assumptions."""
import argparse
import csv
import hashlib
import json
import math
from collections import defaultdict
from pathlib import Path

GROUPS = ['노지 수확', '노지 정식', '노지 농약 살포', '시설 수확', '시설 정식', '시설 농약 살포']
CUTS = [[61.1, 66.4, 73.0], [54.4, 58.9, 64.2], [41.5, 44.4, 48.0]] + [[38.5, 41.1, 44.1]] * 3
R2_CUTS = [90.0, 93.3, 98.7]
WEIGHTS = [(0.635, 0.265, 0.10), (0.529, 0.371, 0.10), (0.318, 0.582, 0.10)] + [(0.265, 0.635, 0.10)] * 3
RATES = [0.0, 0.3, 0.6, 0.9]
WAGE = 142300
KEY = ['station_code', 'work_date', 'work_start', 'work_end', 'is_mountain']


def read(path):
    with path.open(encoding='utf-8-sig', newline='') as f:
        return list(csv.DictReader(f))


def key(row):
    return tuple(row[k] for k in KEY)


def number(value):
    return float(value) if value else math.nan


def band(value, cuts):
    return sum(value >= c for c in cuts)


def cause_expectation(a, b):
    # Pricing assumption only: actual claim uses the single employer-selected cause.
    if a > 0 and b > 0:
        return (a + b) / 2
    return a + b


def calculate(if_rows, ec_rows):
    lookup = {key(r): r for r in if_rows}
    if len(lookup) != len(if_rows) or len({key(r) for r in ec_rows}) != len(ec_rows):
        raise ValueError('Duplicate input keys')
    if set(lookup) != {key(r) for r in ec_rows}:
        raise ValueError('Input key sets differ')
    daily = []
    for r in ec_rows:
        if r['period'] != 'validation':
            continue
        f = lookup[key(r)]
        if f['period'] != r['period']:
            raise ValueError('Period mismatch')
        sr, sw, sh = (number(r[k]) for k in ['S_R', 'S_W', 'S_H'])
        ai1, ai2 = (number(f[k]) for k in ['S_AI1', 'S_AI2'])
        for g, w, cuts in zip(GROUPS, WEIGHTS, CUTS):
            values = {'IF': (w[0]*sr + w[1]*sw + w[2]*ai1, .9*sh + .1*ai2),
                      'ECOD': (number(r[f'2안_{g}_R1']), number(r['2안_6개 작업군 공통_R2']))}
            # Common joint-valid exposure for both models and both causes.
            if not all(math.isfinite(x) for pair in values.values() for x in pair):
                continue
            out = {k: r[k] for k in KEY}
            out.update(group=g, month=int(r['work_date'][5:7]))
            for model, (r1, r2) in values.items():
                b1, b2 = band(r1, cuts), band(r2, R2_CUTS)
                out.update({f'{model}_R1': r1, f'{model}_R2': r2,
                            f'{model}_R1_band': b1, f'{model}_R2_band': b2,
                            f'{model}_R1_pay': WAGE*RATES[b1], f'{model}_R2_pay': WAGE*RATES[b2],
                            f'{model}_cause_expected_pay': cause_expectation(WAGE*RATES[b1], WAGE*RATES[b2])})
            daily.append(out)
    return daily


def validate_costs(risk_loading, expense_ratio):
    if not math.isfinite(risk_loading) or risk_loading < 0:
        raise ValueError('Risk loading must be finite and >= 0')
    if not math.isfinite(expense_ratio) or not 0 <= expense_ratio < 1:
        raise ValueError('Expense ratio must be finite and in [0, 1)')


def quote_premium(expected, risk_loading, expense_ratio):
    validate_costs(risk_loading, expense_ratio)
    raw = expected * (1 + risk_loading) / (1 - expense_ratio)
    return raw, math.ceil(raw / 1000) * 1000


def summarize(daily, base_risk_loading=.20, base_expense_ratio=.15, adjusted_risk_loading=.15, adjusted_expense_ratio=.10):
    validate_costs(base_risk_loading, base_expense_ratio)
    validate_costs(adjusted_risk_loading, adjusted_expense_ratio)
    stats = []
    for g in GROUPS:
        rows = [r for r in daily if r['group'] == g]
        if not rows:
            raise ValueError(f'No valid rows: {g}')
        for index in ['R1', 'R2']:
            o = dict(group=g, index=index, common_valid=len(rows))
            for model in ['IF', 'ECOD']:
                counts = [sum(r[f'{model}_{index}_band'] == b for r in rows) for b in range(4)]
                for b, n in enumerate(counts):
                    o[f'{model}_band{b}'] = n
                o[f'{model}_trigger_pct'] = 100*(1-counts[0]/len(rows))
                o[f'{model}_mean_pay'] = sum(r[f'{model}_{index}_pay'] for r in rows)/len(rows)
            o['IF_only'] = sum(r[f'IF_{index}_band'] > 0 and r[f'ECOD_{index}_band'] == 0 for r in rows)
            o['ECOD_only'] = sum(r[f'ECOD_{index}_band'] > 0 and r[f'IF_{index}_band'] == 0 for r in rows)
            o['different_tier'] = sum(r[f'IF_{index}_band'] != r[f'ECOD_{index}_band'] for r in rows)
            stats.append(o)
    monthly = []
    for m in range(1, 13):
        for g in GROUPS:
            rows = [r for r in daily if r['month'] == m and r['group'] == g]
            if not rows:
                raise ValueError(f'Missing month/group exposure: {m}, {g}')
            monthly.append(dict(month=m, group=g, valid=len(rows), **{
                model+'_mean_daily_pay': sum(r[model+'_cause_expected_pay'] for r in rows)/len(rows)
                for model in ['IF', 'ECOD']}))
    losses = {model: {m: 15*sum(r[model+'_mean_daily_pay'] for r in monthly if r['month'] == m)/6
                       for m in range(1, 13)} for model in ['IF', 'ECOD']}
    premiums = []
    for term in [3, 6, 12]:
        for start in range(1, 13):
            months = [(start-1+k) % 12+1 for k in range(term)]
            for q in [.25, .5, .75, 1.0]:
                o = dict(term_months=term, start_month=start, cancellation_probability=q)
                for model in ['IF', 'ECOD']:
                    expected = sum(losses[model][m] for m in months)*q
                    raw, rounded = quote_premium(expected, base_risk_loading, base_expense_ratio)
                    adjusted_raw, adjusted_rounded = quote_premium(expected, adjusted_risk_loading, adjusted_expense_ratio)
                    o.update({model+'_expected_payout': expected, model+'_premium_raw': raw,
                              model+'_premium_ceil1000': rounded,
                              model+'_adjusted_premium_raw': adjusted_raw,
                              model+'_adjusted_premium_ceil1000': adjusted_rounded})
                o['payout_difference'] = o['IF_expected_payout']-o['ECOD_expected_payout']
                premiums.append(o)
    return stats, monthly, premiums


def write_csv(path, rows):
    with path.open('w', encoding='utf-8-sig', newline='') as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)


def build_pdf(out, stats, premiums, cost_conditions):
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.ttfonts import TTFont
    from reportlab.platypus import SimpleDocTemplate, Paragraph, Spacer, Table, TableStyle, PageBreak
    from reportlab.lib.styles import ParagraphStyle
    from reportlab.lib import colors
    pdfmetrics.registerFont(TTFont('K', 'C:/Windows/Fonts/malgun.ttf'))
    style = ParagraphStyle('body', fontName='K', fontSize=9, leading=14, wordWrap='CJK')
    title = ParagraphStyle('title', parent=style, fontSize=18, leading=26, spaceAfter=16)
    story = []
    def p(text):
        story.extend([Paragraph(text, style), Spacer(1, 10)])
    def table(head, rows):
        data = [[Paragraph(str(x), style) for x in row] for row in [head]+rows]
        t = Table(data, colWidths=[510/len(head)]*len(head), repeatRows=1)
        t.setStyle(TableStyle([('BACKGROUND', (0,0), (-1,0), colors.HexColor('#dceeee')),
                              ('GRID', (0,0), (-1,-1), .3, colors.lightgrey), ('VALIGN', (0,0), (-1,-1), 'TOP'),
                              ('TOPPADDING', (0,0), (-1,-1), 7), ('BOTTOMPADDING', (0,0), (-1,-1), 7)]))
        story.extend([t, Spacer(1, 12)])
    story.append(Paragraph('IF·ECOD 최신 지급표 동일조건 비교', title))
    p('2026.11.30 수정본 | 초기 AI 15%·일급 12만원 비교를 대체')
    p('지수 2안(AI 10%), 일급 142,300원, 지급률 30·60·90%로 통일했다. IF 모델을 재학습하지 않고 저장된 AI 점수를 사용했다. 기상 S값은 ECOD 비교 입력과 동일하다. 2024~2025년 두 모델의 R1·R2가 모두 유효한 동일 행만 비교했다.')
    table(['작업·지수', '1단계 경계', '2단계 경계', '3단계 경계'], [[g]+c for g,c in zip(GROUPS[:4],CUTS[:4])]+[['온열 R2']+R2_CUTS])
    p('시설 수확·정식·살포는 동일 경계·가중치의 비교 시나리오다. 각 경계부터 일급의 30·60·90%, 즉 42,690원·85,380원·128,070원을 적용한다. 첫 경계 미만은 0원이다.')
    p('사고 처리 원칙: 실제 취소 사유로 R1 또는 R2 하나만 적용한다. 아래 보험료 시나리오는 사유 자료가 없어 단독 발동일은 해당 사유, 동시 발동일은 사유 50:50을 가정한다. 이는 실제 접수에서 평균 지급하거나 더 큰 보험금을 고르는 규칙이 아니다.')
    story.append(PageBreak()); story.append(Paragraph('구간별 빈도와 지급 단계 차이', title))
    shown = [s for s in stats if (s['index']=='R1' and s['group'] not in GROUPS[4:]) or (s['index']=='R2' and s['group']==GROUPS[0])]
    table(['작업·지수','공통 유효','IF 발동 건수','ECOD 발동 건수','단계 차이'], [[s['group']+' '+s['index'] if s['index']=='R1' else '온열 R2 공통', s['common_valid'],s['common_valid']-s['IF_band0'],s['common_valid']-s['ECOD_band0'],s['different_tier']] for s in shown])
    table(['작업·지수','IF 30/60/90% 건수','ECOD 30/60/90% 건수'], [[s['group']+' '+s['index'] if s['index']=='R1' else '온열 R2 공통',' / '.join(str(s[f'IF_band{i}']) for i in [1,2,3]),' / '.join(str(s[f'ECOD_band{i}']) for i in [1,2,3])] for s in shown])
    p('건수는 관측소·작업일 수이며 실제 취소나 보험 사고 수가 아니다. R2는 작업군 공통이므로 한 번 표시했다. 공통 유효 행을 사용하므로 초기 보고서의 지수별 분모와 다를 수 있다.')
    story.append(PageBreak()); story.append(Paragraph('기간별 시나리오 비용 비교', title))
    base = cost_conditions['base']; adjusted = cost_conditions['adjusted']
    p(f"월 15일 근무, 작업군별 1/6 비중, 조건부 적격 취소 비율 50% 가정. 월별 기상 평균을 이용한 계절 시나리오다. 기존 조건의 위험 할증 {base['risk_loading']:.1%}, 사업비율 {base['expense_ratio']:.1%}를 적용하고 1,000원 단위 올림했다.")
    select = [r for r in premiums if r['cancellation_probability']==.5 and ((r['term_months']==3 and r['start_month'] in [1,6,7]) or (r['term_months']==6 and r['start_month']==4) or (r['term_months']==12 and r['start_month']==1))]
    table(['기간/시작월','IF 예상 지급액','ECOD 예상 지급액','IF 보험료','ECOD 보험료'], [[f"{r['term_months']}개월/{r['start_month']}월",f"{r['IF_expected_payout']:,.0f}",f"{r['ECOD_expected_payout']:,.0f}",f"{r['IF_premium_ceil1000']:,}",f"{r['ECOD_premium_ceil1000']:,}"] for r in select])
    p('3·6·12개월 × 시작월 12개 × 취소 가정 4개(25·50·75·100%)의 144개 비교를 CSV로 제공한다. 양 모델의 취소 가정은 같지만 발동일 구성이 다르면 가정된 사유 배분도 달라질 수 있다. 실제 취소 사유를 고정한 성능 검증이 아니다.')
    p('판단: 지급 차이의 크기는 동봉 집계로 평가한다. 발동 빈도가 높거나 비용이 낮다는 이유만으로 정확도가 우수하다고 해석하지 않는다. ECOD를 설명 가능성 중심의 기본 후보로 두고 IF를 비교 후보로 유지하되, 실제 취소자료로 오탐·미탐 검증이 필요하다.')
    story.append(PageBreak()); story.append(Paragraph('기존·비용 조정 보험료 비교', title))
    p(f"기존: 위험 할증 {base['risk_loading']:.1%}, 사업비율 {base['expense_ratio']:.1%}. 비용 조정: 위험 할증 {adjusted['risk_loading']:.1%}, 사업비율 {adjusted['expense_ratio']:.1%}. 두 조건 모두 예상 지급액×(1+위험 할증)÷(1-사업비율)로 계산한다.")
    table(['기간/시작월','IF 기존','IF 조정','ECOD 기존','ECOD 조정'], [[f"{r['term_months']}개월/{r['start_month']}월", f"{r['IF_premium_ceil1000']:,}", f"{r['IF_adjusted_premium_ceil1000']:,}", f"{r['ECOD_premium_ceil1000']:,}", f"{r['ECOD_adjusted_premium_ceil1000']:,}"] for r in select])
    p('조정 조건의 위험 할증 15%·사업비율 10%는 초기 기본값이다. 실제 운영에서 손해율과 비용 자료를 검토하여 실행 옵션으로 변경하고 재계산할 수 있다. 지수·지급 경계·보험금 지급률·예상 지급액은 비용 비율 변경의 영향을 받지 않는다. 이 스크립트는 계산 도구이며 운영 서버나 기존 계약을 자동 변경하지 않는다.')
    p('각 실행의 비용 비율은 run_report.json에 저장한다. 운영 반영 전 적용 시점과 대상 계약을 구분하여 관리한다. 144개 행 각각에 기존·조정 조건을 함께 저장한다.')
    SimpleDocTemplate(str(out/'IF_ECOD_latest_comparison.pdf'), leftMargin=42,rightMargin=42,topMargin=38,bottomMargin=38).build(story)


def main():
    project = Path(__file__).resolve().parents[3]
    data = project/'worker/data/gyeonggi_processed'
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--if-scores',type=Path,default=data/'step04/recovered_daily_20261125/weather_ai_scores.csv')
    parser.add_argument('--comparison',type=Path,default=data/'insurance_payout_inputs/composite_ecod_recalculated_wide.csv')
    parser.add_argument('--output-dir',type=Path,default=data/'insurance_payout/IF_latest')
    parser.add_argument('--reference-premiums',type=Path,help='Optional original ECOD 144-scenario CSV for regression validation')
    parser.add_argument('--base-risk-loading', type=float, default=.20)
    parser.add_argument('--base-expense-ratio', type=float, default=.15)
    parser.add_argument('--adjusted-risk-loading', type=float, default=.15)
    parser.add_argument('--adjusted-expense-ratio', type=float, default=.10)
    parser.add_argument('--skip-pdf', action='store_true')
    args = parser.parse_args()
    try:
        validate_costs(args.base_risk_loading, args.base_expense_ratio)
        validate_costs(args.adjusted_risk_loading, args.adjusted_expense_ratio)
    except ValueError as exc:
        parser.error(str(exc))
    cost_conditions = {'base': {'risk_loading': args.base_risk_loading, 'expense_ratio': args.base_expense_ratio}, 'adjusted': {'risk_loading': args.adjusted_risk_loading, 'expense_ratio': args.adjusted_expense_ratio}}
    daily = calculate(read(args.if_scores), read(args.comparison))
    stats, monthly, premiums = summarize(daily, args.base_risk_loading, args.base_expense_ratio, args.adjusted_risk_loading, args.adjusted_expense_ratio)
    checks = {'144_scenarios': len(premiums)==144, 'counts_reconcile': all(sum(s[f'{m}_band{b}'] for b in range(4))==s['common_valid'] for s in stats for m in ['IF','ECOD'])}
    if args.reference_premiums:
        refs = read(args.reference_premiums)
        ref = {(int(r['보장기간_개월']),int(r['보장시작월']),float(r['취소확률'])):r for r in refs}
        checks['ECOD_original_144_match'] = len(ref)==144 and all(math.isclose(r['ECOD_expected_payout'],float(ref[r['term_months'],r['start_month'],r['cancellation_probability']]['예상누적보험금_원']),abs_tol=1e-7) and r['ECOD_premium_ceil1000']==int(ref[r['term_months'],r['start_month'],r['cancellation_probability']]['가입보험료_1000원올림_원']) for r in premiums)
    if not all(checks.values()):
        raise ValueError(f'Validation failed: {checks}')
    args.output_dir.mkdir(parents=True,exist_ok=True)
    for name, rows in [('daily_matched.csv',daily),('frequency_comparison.csv',stats),('monthly_comparison.csv',monthly),('premium_comparison_144.csv',premiums)]:
        write_csv(args.output_dir/name, rows)
    meta = dict(version='latest-ecod-terms-v3', score_option='2안', weights=WEIGHTS, r1_cuts=dict(zip(GROUPS,CUTS)),r2_cuts=R2_CUTS,wage=WAGE,rates=RATES,workdays_per_month=15,risk_loading=args.base_risk_loading,expense_ratio=args.base_expense_ratio,cost_conditions=cost_conditions,common_valid_per_group=len(daily)//6,checks=checks,source_sha256={str(p):hashlib.sha256(p.read_bytes()).hexdigest() for p in [args.if_scores,args.comparison]},notes='Saved IF; no retraining. Fixed ECOD thresholds, no IF recalibration. Cause-consistent pricing assumptions, overlap 50/50. No observed cancellation labels. Monthly climatology, six equal work-group weights.')
    (args.output_dir/'run_report.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2),encoding='utf-8')
    if not args.skip_pdf:
        build_pdf(args.output_dir,stats,premiums,cost_conditions)
    print(json.dumps({'output':str(args.output_dir),'checks':checks,'common_valid':meta['common_valid_per_group']},ensure_ascii=True))


if __name__ == '__main__':
    main()
