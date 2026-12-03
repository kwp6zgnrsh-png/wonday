"""Present unchanged overall weather-risk metrics as the main model evaluation."""
import argparse
import json
from pathlib import Path

from common import read, digest
from build_reason_selected_docs import table, percent, f1

HERE=Path(__file__).resolve().parent
DOCS=HERE.parents[1]/'docs/step07'


def run(replayed_dir=None):
    source=DOCS/'results'
    all_metrics=read(source/'model_comparison.csv')
    metrics=[r for r in all_metrics if r['period']=='validation' and r['reference']=='ordinal_weather_proxy']
    confusion=read(source/'ordinal_confusion.csv')
    # Reconcile published validation metrics without changing predictions or labels.
    for r in metrics:
        part=[d for d in confusion if d['work_group']==r['work_group'] and d['model']==r['model']]
        cm={(int(d['reference_grade']),int(d['predicted_grade'])):int(d['rows']) for d in part}
        assert sum(cm.values())==16110
        tp=sum(v for (a,p),v in cm.items() if a>0 and p>0)
        fp=sum(v for (a,p),v in cm.items() if a==0 and p>0)
        fn=sum(v for (a,p),v in cm.items() if a>0 and p==0)
        assert [tp,fp,fn]==[int(r[k]) for k in ['tp','fp','fn']]
        assert abs(float(r['f1'])-2*tp/(2*tp+fp+fn))<1e-12
        grade_f=[]
        for i in range(4):
            den=sum(v for (a,p),v in cm.items() if a==i)+sum(v for (a,p),v in cm.items() if p==i)
            if den:grade_f.append(2*cm.get((i,i),0)/den)
        assert abs(float(r['macro_grade_f1'])-sum(grade_f)/len(grade_f))<1e-12
    names={'A_rain_only':'강수 단독','D_equal_three':'3개 동일비중 통합·학습 발동규모 보정',
        'B_unified':'기존 가중 통합·AI 제외','B_split':'R1·R2 분리·AI 제외',
        'C_unified_ECOD':'기존 가중 통합·ECOD','C_split_ECOD':'현재 ECOD 복합지수·전체 위험 탐지'}
    text='''# 메인 평가: ECOD 복합지수의 전체 기상 위험 탐지 성능

정리일: 2026-12-03. 모델 점수·가중치·경계·평가 정답·표본을 바꾸지 않고 **기존 전체 위험 탐지 평가를 메인 성능표로 유지**한다. 보험료 통합은 이 성능을 바꾸지 않는다.

## 메인 평가와 실제 지급의 구분

| 구분 | 방법 | 해석 |
| --- | --- | --- |
| 메인 모델 평가 | R1·R2 중 하나라도 발동하면 위험 탐지. 단계 평가는 두 지수의 최고 단계 | 강수·강풍·온열의 전체 위험 탐지 능력 |
| 실제 지급 | 도농에서 고용주가 선택한 사유의 R값 하나만 적용 | 해당 사유의 지급 조건 충족 여부 |
| 보조 평가 | R1은 강수·강풍, R2는 온열 기준으로 각각 평가 | 사유별 탐지 부족과 한계 진단 |
| 보험료 | 기존 작업군별 연간 보험료를 추정 작업 비중으로 가중평균 | 별도의 가격 통합. 점수·판정·성능 라벨을 변경하지 않음 |

오프라인 메인 평가에서 두 지수를 산출하는 것은 허용하지만 실제 지급 경로는 선택 지수만 계산한다. 전체 위험 탐지 성능을 **실제 취소·지급 정확도**라고 소개하지 않는다. 사유별 보조 결과를 지우거나 메인 지표와 평균내지 않는다.

## 평가 표본·기준

2016~2023년 학습 참조를 동결한 ECOD를 사용하고 2024~2025년 23개 관측소·날짜 16,110개를 동일하게 비교한다. 지급 경계 R1 61.1/66.4/73.0, R2 88.0/93.3/98.7 및 20/40/70%를 유지한다.

정답은 기존 강도·지속시간 기반 기상 위험 단계다. 강수·강풍·온열 중 최고 단계를 전체 위험 단계로 사용한다. 실제 취소·손실 정답은 없고, 같은 외부 기상을 일부 공유하는 대리기준이다. 2024~2025년을 반복 확인했으므로 미사용 최종 검증이라고 주장하지 않는다.

이진 F1은 위험일 탐지의 Precision·Recall 조화평균이고, 4단계 Macro-F1은 미발동·1·2·3단계 분류의 F1 평균이다. 둘을 같은 지표로 비교하지 않는다.

## 노지 수확: 비교 모델 성능

'''
    text+=table(['모델','Precision','Recall','이진 F1','4단계 Macro-F1'],
        [[names[r['model']],percent(r['precision']),percent(r['recall']),f1(r['f1']),f1(r['macro_grade_f1'])] for r in metrics if r['work_group']=='OPEN_FIELD_HARVEST' and r['model'] in names])
    text+='''
현재 수확 모델은 위험일 1,666개 중 314개를 탐지했고, 발동 317개 중 3개는 대리기준 음성이었다. 같은 표본에서 강수 단독·동일비중 통합보다 이 표의 지표가 개선됐다. 다만 Recall 18.85%로 전체 위험일의 상당수를 놓친다. 높은 Precision이 충분한 보장 범위를 증명하지 않는다. 서로 다른 경계를 쓰는 비교이므로 구조나 AI만의 인과효과를 단정하지 않는다.

## 현재 모델: 6개 작업군

'''
    labels=['노지 수확','노지 정식','노지 농약 살포','시설 수확','시설 정식','시설 농약 살포']
    current=[r for r in metrics if r['model']=='C_split_ECOD']
    groups=[r['work_group'] for r in current]
    mapping=dict(zip(groups,labels))
    text+=table(['작업군','Precision','Recall','이진 F1','4단계 Macro-F1'],[[mapping[r['work_group']],percent(r['precision']),percent(r['recall']),f1(r['f1']),f1(r['macro_grade_f1'])] for r in current])
    text+='\n시설도 동일한 외부 기상 위험 기준으로 평가했다. 실제 시설 취소·손실 성능은 미측정이다. 모든 작업군에서 모든 모델보다 우수한 것은 아니다. 예를 들어 시설의 가중 통합 ECOD 이진 F1은 0.3452로 현재 분리 모델 0.2555보다 높다.\n\n## 단계별 Recall\n\n'
    stages=read(source/'stage_metrics.csv')
    text+=table(['작업군','1단계 이상','2단계 이상','3단계'],[[mapping[g],*[percent(next(r['recall'] for r in stages if r['work_group']==g and r['period']=='validation' and r['model']=='C_split_ECOD' and r['minimum_stage']==str(k))) for k in [1,2,3]]] for g in groups])
    text+='\n노지 수확의 최고 단계 Recall 84.62%는 전체 최고 위험 13개 중 11개를 70% 단계로 탐지한 결과다. 작은 표본이며 최고 폭염만의 탐지율이 아니다. 사유별 보조 평가에서 R2 최고 위험 양성이 0개인 점과 구분한다.\n\n## 실제 폭염·호우경보 일치\n\n'
    warnings=[r for r in all_metrics if r['period']=='validation' and r['reference']=='actual_heat_or_rain_warning' and r['model']=='C_split_ECOD']
    text+=table(['작업군','경보 일치 Precision','경보 Recall','경보 일치 F1'],[[mapping[r['work_group']],percent(r['precision']),percent(r['recall']),f1(r['f1'])] for r in warnings])
    text+='''
폭염 또는 호우경보가 작업창과 1분 이상 겹친 날을 양성으로 본다. 실제 취소 정답이 아니며 경보 없는 발동이 곧 과잉 지급이라는 뜻도 아니다.

## 사유별 보조 평가·지급·보험료

[사유별 보조 평가](REASON_SELECTED_EVALUATION.md)는 선택 사유 기준의 약점을 진단하며 메인 평가를 대체하지 않는다. [실제 지급 기준](../step06/FINAL_POLICY.md)은 고용주가 선택한 지수 하나만 사용한다. [통합 보험료](UNIFIED_PRICING_RESEARCH.md)는 기존 작업군별 보험료를 가중평균한 연 139,000원 제안이다. 보험료 계산 때문에 위 지표가 바뀌지 않는다.

[작업군별 보험금](EXPECTED_BENEFITS.md)의 평균·과거 최대는 가격 산정 시나리오이며 위 성능 평가와 표본·목적이 다르다. 실제 취소 사유·발생률이 없어 실제 지급 기대금과 판매 요율은 확정하지 않았다.

## 재현

기존 `evaluate_final_design.py`와 `verify_final_design_evaluation.py`를 메인 평가에 계속 사용한다. 생성 보고서에 있는 3개월 가격 설명은 과거 연구 시나리오로 구분하고 현재 금액은 연간 문서를 따른다.

```powershell
python worker/code/step07/evaluate_final_design.py --output-dir output/overall_weather_eval_new
python worker/code/step07/verify_final_design_evaluation.py --result-dir output/overall_weather_eval_new
python worker/code/step07/build_main_model_report.py
```

새 결과를 게시하려면 검증 명령에 `--publish-dir worker/docs/step07/results`를 추가한다. 기존 메인 숫자는 그대로 보존했다.

[메인 모델 비교 CSV](results/model_comparison.csv) · [단계별 CSV](results/stage_metrics.csv) · [실행 평가 노트북](results/evaluation_report.ipynb) · [사유별 보조 노트북](reason_selected_results/evaluation_report.ipynb)
'''
    (DOCS/'MAIN_MODEL_EVALUATION.md').write_text(text,encoding='utf8',newline='\n')
    notice='> **메인 성능은 전체 위험 탐지, 실제 지급은 사유 선택입니다.** [메인 평가](MAIN_MODEL_EVALUATION.md)·[사유별 보조 진단](REASON_SELECTED_EVALUATION.md)·[현재 보험금](EXPECTED_BENEFITS.md)을 따르세요. 기존 모델 지표는 유지하며 아래 3개월 금액은 과거 연구입니다.\n\n'
    for name in ['FINAL_REPORT.md','COMMON_COHORT_TABLES.md','NOTION.md']:
        path=DOCS/name
        body=path.read_text(encoding='utf8')
        if body.startswith(('> **현재 판정은 사유별 단일 지수입니다.**','> **메인 성능은 전체 위험 탐지, 실제 지급은 사유 선택입니다.**')):
            body=body.split('\n\n',1)[1]
        path.write_text(notice+body,encoding='utf8',newline='\n')
    identical=[]
    if replayed_dir:
        for name in ['model_comparison.csv','stage_metrics.csv','ordinal_confusion.csv','current_cause_warning_metrics.csv']:
            assert digest(source/name)==digest(Path(replayed_dir)/name), name
            identical.append(name)
    audit=dict(status='published_main_counts_reconciled',existing_metric_values_unchanged=True,
        replayed_tables_identical=identical,
        metric_scope='overall weather-risk detection, not actual reason-selected payment accuracy',
        sources={p.name:digest(p) for p in [source/'model_comparison.csv',source/'ordinal_confusion.csv',source/'stage_metrics.csv']})
    (DOCS/'MAIN_EVALUATION_PRESENTATION_CHECK.json').write_text(json.dumps(audit,indent=2)+'\n',encoding='utf8')
    print('Generated MAIN_MODEL_EVALUATION.md; existing main metrics unchanged')


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--replayed-dir',type=Path,help='Optionally compare a freshly verified existing evaluation run')
    run(p.parse_args().replayed_dir)
