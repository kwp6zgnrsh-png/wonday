"""Write the current-design performance report from verified aggregates."""
import json
from pathlib import Path
from common import read


def table(headers,rows):
    return '| '+' | '.join(headers)+' |\n| '+' | '.join(['---']*len(headers))+' |\n'+'\n'.join('| '+' | '.join(map(str,r))+' |' for r in rows)


def pct(value):return '—' if value=='' else f'{float(value)*100:.1f}%'
def score(value):return '—' if value=='' else f'{float(value):.3f}'


def run():
    docs=Path(__file__).resolve().parents[2]/'docs/step07'
    data=docs/'results'
    check=json.loads((data/'verification.json').read_text(encoding='utf-8'));assert check['status']=='passed'
    report=json.loads((data/'run_report.json').read_text(encoding='utf-8'))
    metrics=read(data/'model_comparison.csv');stages=read(data/'stage_metrics.csv');money=read(data/'expected_payouts_and_premiums.csv')
    groups=report['work_groups'];labels={r['work_group']:r['label'] for r in money}
    names=report['models'];models=[m for m in names if m!='D_equal_three_fixed_cut']
    def metric(g,m,ref='ordinal_weather_proxy'):
        return next(r for r in metrics if r['work_group']==g and r['model']==m and r['period']=='validation' and r['reference']==ref)
    def stage(g,k):return next(r for r in stages if r['work_group']==g and r['model']=='C_split_IF' and r['period']=='validation' and r['minimum_stage']==str(k))
    june=[r for r in money if r['start_month']=='6']
    june_table=table(['작업군','예상 보험금 합계','예시 총보험료','평균 발동 횟수'],
        [[r['label'],f"{int(r['expected_total_payout_krw']):,}원",f"{int(r['illustrative_total_premium_krw']):,}원",f"{float(r['expected_trigger_days']):.2f}회"] for r in june])
    model_table=table(['모델','Precision','Recall','F1','4단계Macro-F1'],
        [[names[m],pct(metric('OPEN_FIELD_HARVEST',m)['precision']),pct(metric('OPEN_FIELD_HARVEST',m)['recall']),score(metric('OPEN_FIELD_HARVEST',m)['f1']),score(metric('OPEN_FIELD_HARVEST',m)['macro_grade_f1'])] for m in models])
    group_table=table(['작업군','현재 Precision','현재 Recall','현재 F1','현재4단계Macro-F1'],
        [[labels[g],pct(metric(g,'C_split_IF')['precision']),pct(metric(g,'C_split_IF')['recall']),score(metric(g,'C_split_IF')['f1']),score(metric(g,'C_split_IF')['macro_grade_f1'])] for g in groups])
    allgroup_f1=table(['작업군']+[names[m] for m in models],[[labels[g]]+[score(metric(g,m)['f1']) for m in models] for g in groups])
    warning_table=table(['모델','경보 일치Precision','경보Recall','경보 일치F1'],
        [[names[m],pct(metric('OPEN_FIELD_HARVEST',m,'actual_heat_or_rain_warning')['precision']),pct(metric('OPEN_FIELD_HARVEST',m,'actual_heat_or_rain_warning')['recall']),score(metric('OPEN_FIELD_HARVEST',m,'actual_heat_or_rain_warning')['f1'])] for m in models])
    warning_groups=table(['작업군','경보 일치Precision','경보Recall','경보 일치F1'],
        [[labels[g],pct(metric(g,'C_split_IF','actual_heat_or_rain_warning')['precision']),pct(metric(g,'C_split_IF','actual_heat_or_rain_warning')['recall']),score(metric(g,'C_split_IF','actual_heat_or_rain_warning')['f1'])] for g in groups])
    stage_table=table(['작업군','1단계 이상Recall','2단계 이상Recall','3단계Recall','실제70% 단계 발동 수'],
        [[labels[g],pct(stage(g,1)['recall']),pct(stage(g,2)['recall']),pct(stage(g,3)['recall']),stage(g,3)['predicted_positive_days']] for g in groups])
    text='''# 현재 최종안: 예상 보험금·보험료와 성능 검증

정리일:2026-11-30. Step05 점수·plan2 가중치·IF를 유지하고6개 작업군 공통R1 61.1/66.4/73, R2 88/93.3/98.7, 지급20/40/70%를 적용했다. 정책을 다시 바꾸지 않고 최종안의 일별 예측을 재현한 뒤 비교했다. 이 문서는 현재안 결과이며 이전 작업군별 지급 경계의 성능과 구분한다.

## 예상 보험금은 무엇인가

예상 보험금은 과거 기상자료에서 산출한 **한 가입 계약의 평균 잠재 지급액 합계**다. 한 번 지급할 때의 보험금이나 실제 가입자 지급 실적이 아니다.0원인 작업 예정일도 포함한다. 기상 발동일 모두에서 적격 취소가 인정돼 지급한다고 가정했다. 실제 취소를 확인하는 설계의 확정 기대지급액은 취소 자료가 있어야 추정한다.

보험료는 이 예상 보험금을 순보험료 추정으로 두고, 전체 보험료 중 부가분20%를 가정해0.8로 나눈 값이다.20%는 실제 비용·위험 부담을 추정한 요율이 아니다. 일급142,300원, 월20작업일·3개월60일을 적용했다. 달력의 모든 날을 보장하는 금액이나 월납액이 아니다.

6월 시작·6~8월 예시는 다음과 같다.12개 시작월×6개 작업군의 예상 보험금과 보험료를 나란히 [CSV](final_evaluation_results/expected_payouts_and_premiums.csv)에 저장했다. 보험료는 기존 최종 표와72개 모두 일치한다.

'''+june_table+'''

## 어떤 성능을 평가했는가

2024~2025년 동일한16,110개 관측소·작업일에서 모든 모델을 비교했다. 실제 근로자나 실제 취소16,110건이 아니다. 이미 여러 번 확인한 기간을 재사용한 탐색 평가이며 미사용 최종검증으로 주장하지 않는다.

두 정답을 구분한다.

1. **관측 위험 단계 대리기준:** 모델 점수나 지급 경계로 정답을 만들지 않고10분 관측의 강도·지속시간으로 정의한 기존0/1/2/3단계를 유지했다. 강수·강풍·온열 중 최고 단계를 사용한다.1단계 이상1,666일,2단계 이상243일,3단계13일이다. 실제 취소·임금손실의 정답은 아니다. 시설에도 같은 외부 기상 기준을 적용했으므로 시설 내부의 취소·손실 탐지 성능이라고 부르지 않는다.
2. **실제 경보 일치:** 기상청 폭염 또는 호우경보 활성시간이08~17시 작업창과1분 이상 겹친1,312개 유효 관측소·작업일을 양성으로 둔다. 최종 지급 발동과 비교한다. 공식 경보 자체도 실제 취소 정답과 같지 않다. 경보가 없는 발동을 실제 과잉 지급으로 확정하지 않는다.

이진Precision·Recall·F1은 위험일에20% 이상 지급단계를 배정했는지 평가한다. 단계별 평가에서는 기준2단계 이상에40% 이상, 기준3단계에70%를 배정했는지 본다.4단계Macro-F1은0/1/2/3 정확한 단계의 F1 평균이며 이진F1과 다른 숫자다.

관측 기준은 온열 체감33℃60분/35℃60분/38℃10분, 강풍14m/s10분/14m/s60분/21m/s10분(산지17/24m/s), 강수3시간30/60/90mm이며1단계에는 작업 강수10mm·강수120분 대안도 포함한다. 강도·노출시간과 지급단계 대응은 연구 가정이며 실제 취소 라벨로 검증된 기준이 아니다. 물리 측정식과 관측을 모델과 공유하므로 통계적으로 독립된 외부검증이라고도 주장하지 않는다.

## 비교 모델과 경계

-강수 단독:A. 작업시간 강수량만 사용한다.
-단순 동일비중 통합:D. `(S_R+S_W+S_H)/3`이고AI가 없다. 새 비교 모델의 경계는2016~2023년 학습에서 기존 가중 통합B의 수확 참조와 단계별 발동 규모가 같아지도록 한 번 정했다. 참조 학습일58,105개에서 각 단계 발동 비율이 정확히 같았고, 이를6개 작업군에 공통 고정했다. 검증 정답으로 좋은F1을 찾은 것이 아니다.
-기존 가중 통합:B. AI를 제외하고 재정규화한R1과 온열R2를0.5씩 합친다.
-R1·R2 분리·AI 제외:B. 현재 공통 지급 경계를 사용한다.
-기존 가중 통합·IF 추가:C. IF 두 개를 그대로 사용하고R1/R2를0.5씩 합친다.
-현재 최종 분리·IF:C. 현재 설계다.

강수 단독과 기존 가중 통합의 노지3개 작업군 경계는 이전 학습에서 고정한 값을 유지했다. 시설에는 기존 통합 경계가 없어 수확 참조 경계를 사용했다. 동일비중D의 공통 경계는34.6846476320/36.888243/42.2338286882다. 이전 가중 통합의 숫자 경계를 그대로 적용한D 보조 대조도 파일에 남겼지만 주 비교는 학습 참조 규모를 보정한D다. 모든 모델이 같은 검증 지급 예산을 쓰도록 맞춘 비교는 아니다. 따라서 구조·AI만의 일반적인 인과효과나 최적 모델 성능으로 해석하지 않는다.

## 수확 작업군:관측 위험일 발동 성능

'''+model_table+'''

현재안은 수확에서 강수 단독과 두 물리 통합 기준보다 이진F1이 높았다. 분리·AI 제외B의F1 0.236에서IF를 포함한C의0.313으로 개선됐고, IF 통합0.260보다도 높았다. 다만 현재안은 위험일1,666개 중310개만 탐지하고1,356개를 놓쳤다. 발동313개 중310개가 위험 기준과 일치해Precision은99.0%지만Recall은18.6%다. 넓은 보장 성능이 충분하다는 뜻이 아니다.

4단계Macro-F1 0.4976은 이진F1 0.313과 구분한다. 관측 최고3단계Recall84.6%는13개 중11개이며 당시 최고단계에 온열 사례가 없었다. 실제 경보Recall84.6%라는 뜻이 아니다.

## 현재안의6개 작업군 성능

'''+group_table+'''

Precision100%는 이 표본에서 대리기준 음성일의 발동이 없었다는 뜻이다. 실제 지급이100% 적정하거나 취소 예측이 완벽하다는 뜻이 아니다. 높은Precision과 낮은Recall은 보수적인 지급 범위를 나타낸다.

전체 작업군별 이진F1을 비교하면 다음과 같다.

'''+allgroup_f1+'''

현재안이 모든 작업군에서 가장 좋다는 결론은 성립하지 않는다. 예를 들어 시설 작업은 현재F1 0.251로 기존 가중 물리 통합0.264, IF 통합0.340보다 낮다. 공통 경계 강화로R1 지급이 줄어든 영향이 있다. 이는 동일한 외부 위험일 기준과의 비교이며 실제 시설 작업의 손실 보장 적정성은 별도다.

## 단계별 보장

'''+stage_table+'''

수확 외5개 작업군은 이번 표본에서70% 단계 발동이0건이다. 약관에70% 단계를 적어 놓았다는 것과 실제 자료에서 그 단계가 작동한다는 것은 다르다. 수확의 최고단계Recall84.6%를6개 작업군 공통 성능으로 제시하면 안 된다.

## 실제 경보를 기준으로 다시 보면

수확 작업군의 실제 폭염 또는 호우경보와 최종 지급 발동의 일치다. 위 관측 기준의Precision·Recall·F1과 섞지 않는다.

'''+warning_table+'''

현재안은 수확에서 경보 일치F1도 상대적으로 높지만 경보 작업일Recall은21.3%다. 원인별로 폭염R2 Recall19.0%, 호우R1 Recall55.8%였고,6개 작업군에 동일한 충분성을 주장하지 않는다.

현재안의 작업군별 경보 일치 결과:

'''+warning_groups+'''

## 프로젝트에서 말할 수 있는 결론

“점수는 유지하고 공통 지급 경계를 적용한 설계를 고정했다. 수확에서는 강수 단독·단순 통합 대비 위험일 탐지의 상대적 개선이 확인됐지만, 전체 위험일·실제 경보를 충분히 포괄하지 못했다. 정식·살포·시설의 단계별 보장은 더 보수적으로 변했고 일부 통합 모델보다F1이 낮았다. 예상 보험금과 보험료 예시는 계산했으나 실제 취소·손실에 대한 검증과 판매 보험료 산정은 완료하지 않았다.”

이번 작업에서 지급 경계·평가 정답을 추가 변경하지 않았다. 단순 동일비중 비교 모델만 학습자료로 경계를 정해 고정했고, 검증 지표를 높이기 위한 탐색은 하지 않았다. 이 한계를 담은 연구 시제품으로 결과를 마무리한다.

## 파일과 검증

[예상 보험금·보험료72개](final_evaluation_results/expected_payouts_and_premiums.csv), [모델 비교](final_evaluation_results/model_comparison.csv), [단계별 결과](final_evaluation_results/stage_metrics.csv), [실행 노트북](final_evaluation_results/evaluation_report.ipynb)을 제공한다.

코드:`worker/code/step07/evaluate_final_design.py`, `verify_final_design_evaluation.py`, `finalize_final_evaluation.py`. 실행 시 원본·정책 해시, 현재 일별 지급단계96,660개와최종 보험료72개를 재현했다. 저장 예측으로 모델 지표252개와 단계별 지표378개, 예상 보험금72개를 별도 재계산했다. 노트북4개 코드 셀 실행과Step07 테스트38개가 통과했다. 기존 Step06 테스트32개도 통과한 상태다. 원자료와 시설 내부 취소의 정확성을 검증했다는 뜻은 아니다.
'''
    text=text.replace('\n-', '\n- ')
    policy=json.loads((Path(__file__).resolve().parents[1]/'step06/shared_payout_rules.json').read_text(encoding='utf-8'))
    weights=json.loads((Path(__file__).resolve().parents[1]/'step05/weights.json').read_text(encoding='utf-8-sig'))['profiles']['plan2']
    weight_table=table(['작업군','R1 강수','R1 강풍','R1 AI'],[[labels[g]]+[f'{weights[g]["R1"][k]*100:g}%' for k in ['S_R','S_W','S_AI1']] for g in groups])
    def month_table(field):
        values=[]
        for start in range(1,13):
            part=[r for r in money if r['start_month']==str(start)]
            end=(start+1)%12+1
            period=f'{start}~{end}월' if start<=10 else f'{start}~다음 해 {end}월'
            values.append([f'{start}월',period]+[f'{int(r[field]):,}' for r in part])
        return table(['시작월','보장기간']+[labels[g] for g in groups],values)
    policy_intro='''## 최종 기획과 지급 기준

목적은 작업군별 기상 민감도를 점수에 반영하고, 점수가 낮아졌다는 이유로 지급 경계까지 함께 낮추지 않는 것이다. **Recall을 낮추는 것이 최적화 목표는 아니다.** 시설의 비 노출과 작업중단 가능성이 노지와 다르다는 설계 가정에 따라 지급 범위가 달라진다. 실제 시설 작업 취소·임금손실의 위험이 작다는 사실을 데이터로 확정한 것은 아니다.

Step05 plan2 점수 산식과 IF는 유지한다. R1은 강수·강풍·AI, R2는 온열·AI다.

'''+weight_table+'''

R2는6개 모두 온열90%·AI10%다. 시설은 강수 비중을 낮추고 강풍 비중을 높인 구성이므로 모든 날씨에서 시설 점수가 항상 낮아지는 것은 아니다. 시설3개는 현재 가중치가 같다.

| 단계 | R1 강수·강풍 | R2 온열 | 지급률 | 일급142,300원 기준 |
| --- | --- | --- | ---: | ---: |
|미발동|61.1 미만|88 미만|0%|0원|
|1단계|61.1 이상~66.4 미만|88 이상~93.3 미만|20%|28,460원|
|2단계|66.4 이상~73 미만|93.3 이상~98.7 미만|40%|56,920원|
|3단계|73 이상|98.7 이상|70%|99,610원|

각 지수를 별도로 판정한 뒤 높은 단계 하나만 적용한다. 미발동은 두 지수가 모두 첫 경계 미만인 경우다. 실제 취소가 확인돼야 지급하고 미확인·필요 지수 결측은 확인 대기다. 시설R1=45·R2=80이면미지급, R1=45·R2=89이면온열20% 지급이다.

과거 시설R1 경계38.5/41.1/44.1점은 더 이상 현재안에 적용하지 않는다.6개 모두 기존 학습의 수확 참조61.1/66.4/73점을 사용한다. 이전30/60/90% 지급률도 현재안에 적용하지 않는다. 현재 정책 버전은`'''+policy['rule_version']+'''`다.

## 시작월1~12월의3개월 예상 보험금·보험료

월20작업일씩 총60작업일을 보장한다. 취소된 날도 미리 정한 작업 예정일이라면 보장일에 포함한다. 작업군을 번갈아 하면 그20일을 작업군별로 배분한다.6개 보험료를 모두 더해 같은 날 중복 보장한다고 가정하지 않는다.

예상 보험금은 기상 발동일마다 모두 적격 취소라고 가정한 계약 전체의 평균 잠재 지급액이다. 실제 개인 지급 실적이나1회 지급액이 아니다. 예시 보험료=예상 보험금÷0.8이고 부가분20%는 설명용 가정이다. 금액은3개월 계약 전체 금액이며 월납액이 아니다.11·12월은 다음해로 이월하며 월별 계절 평균을 연결했다.

### 예상 보험금 합계(원)

'''+month_table('expected_total_payout_krw')+'''

### 부가분20% 가정 예시 총보험료(원)

'''+month_table('illustrative_total_premium_krw')+'''

0원은 해당2년 표본에서 지급조건 발동이 없었다는 뜻이며 실제 무료 가입 요율이 아니다. 예상 보험금과 보험료는[같은CSV](results/expected_payouts_and_premiums.csv)에 나란히 저장했다. 실제 취소·손실, 운영비·위험자본을 추정한 판매 보험료는 아니다.

## Recall 해석 원칙

시설의 공통 외부 기상위험Recall이 낮아졌다는 사실만으로 모델이 나쁘다고 단정하지 않는다. 예를 들어 노지는 비로 취소되고 시설은 정상 작업했다면 시설 미지급은 의도에 맞지만, 공통 기상위험을 정답으로 쓰면 미탐지로 집계된다. 반대로 필요한 시설 작업중단까지 놓쳐도 괜찮다는 뜻은 아니다.

따라서 아래 지표는 **공통 외부 기상 기준과의 일치도**로 보고하며, 시설의 실제 보장대상 취소·손실Recall은 자료가 없어 측정하지 못한 것으로 표시한다. 지급 범위 축소가 과잉 발동을 줄였는지 필요한 보장을 누락했는지는 구분해서 입증해야 한다. 낮은Recall을 목표로 경계나 정답을 조정하지 않았다.

'''
    text=text.replace('# 현재 최종안: 예상 보험금·보험료와 성능 검증','# 최종 기획·지급 기준·보험료·성능 검증')
    text=text.replace('## 예상 보험금은 무엇인가',policy_intro+'## 예상 보험금 해석 예시')
    text=text.replace('final_evaluation_results/','results/')
    text=text.replace('노트북4개 코드 셀 실행과Step07 테스트38개가 통과했다. 기존 Step06 테스트32개도 통과한 상태다.','노트북4개 코드 셀 실행과 Step06·Step07 단위 테스트가 통과했다.')
    text+='''\n\n## 재현과 Git 적용 범위

저장소 루트에서 다음 순서로 실행한다. 입력 스냅샷과 해시·출처가`worker/code/step07/reference/`에 포함돼 있어 개인PC 경로나 외부 API 로그인 없이 최종 수치를 재현할 수 있다.

```powershell
python -m pip install -r worker/code/step07/requirements.txt
python worker/code/step06/build_payout_rules.py --shared-reference
python worker/code/step07/evaluate_final_design.py
python worker/code/step07/verify_final_design_evaluation.py
python -m unittest discover -s worker/code/step06 -p "test_*.py"
python -m unittest discover -s worker/code/step07 -p "test_*.py"
```

기본 실행 결과는Git에서 제외하는`worker/data/gyeonggi_processed/step07/final_evaluation/`에 저장한다. 기존 출력이 있으면 덮어쓰지 않고 중단하므로 재실행은 새`--output-dir`을 지정하고 검증에도 같은`--result-dir`을 전달한다. 출판용 집계 갱신은 검증기의`--publish-dir worker/docs/step07/results`로 명시하고, 이후`python worker/code/step07/finalize_final_evaluation.py`로 이 문서를 갱신한다.

이번 반영 범위는 연구용 점수·지급정책·비교·보험료 시뮬레이션이다. Step05 가중치는 수정하지 않았다. 운영 적용은별도 새 상품 버전의`index_rules_json`, `payout_rules_json`, `premium_terms`를 함께 맞춰야 한다. 기존 계약 스냅샷을 소급 변경하지 않는다. 과거Step06 설정과IF·ECOD 비교 도구는 역사적 재현용으로 유지하고 현재 실행 진입점과 구분했다.

공식 경보는[기상청 과거 특보](https://data.kma.go.kr/data/weatherReport/wsrList.do), 관측소는[농촌진흥청 기상관측 정보](https://weather.rda.go.kr/weather/observationInfo.do)를 출처로 사용했다. 입력 manifest에 원본·IF 모델·공식경보 연결표의SHA256을 보존했다. 스냅샷에는 공개 기상 파생값만 있고 실제 가입자·사용자·취소·지급 개인정보는 없다.
'''
    text=text.replace('## 프로젝트에서 말할 수 있는 결론',
        '## 여러 작업을 하는 사람에게 적용할 때\n\n'
        '작업군별 금액표는 60일 전부 한 작업군으로 일하는 독립 시나리오다. '
        '한 사람이 작업을 번갈아 하면 날짜별 작업군·지역·작업시간·일급으로 다시 산정해야 한다. '
        '6개 보험료나 최대 보험금을 합산하지 않는다. 현재 공개 스크립트는 단독 작업군 시나리오이며 '
        '혼합 일정의 자동 견적·운영 적용은 구현한 것으로 주장하지 않는다.\n\n'
        '## 프로젝트에서 말할 수 있는 결론')
    if (docs/'COMMON_COHORT_TABLES.md').exists():
        text=text.replace('# 최종 기획·지급 기준·보험료·성능 검증\n',
            '# 최종 기획·지급 기준·보험료·성능 검증\n\n'
            '> 금액표 업데이트(2026-12-01): 평균·최대 잠재 보험금과 판매 제안가의 동일 표본 비교는 '
            '[2020~2025년·12개 관측소 통합표](COMMON_COHORT_TABLES.md)를 따른다. '
            '이 문서의 2024~2025년 금액표는 과거 평가기간 예시이며 성능 지표는 유지한다.\n', 1)
    elif (docs/'TEN_YEAR_PRICING.md').exists():
        text=text.replace('# 최종 기획·지급 기준·보험료·성능 검증\n',
            '# 최종 기획·지급 기준·보험료·성능 검증\n\n'
            '> 보험료 산출 업데이트(2026-12-01): 현재 2016~2025년 보험료·판매 제안가는 '
            '[10년 가격표](TEN_YEAR_PRICING.md)를 기준으로 한다. '
            '이 문서의 2024~2025년 금액표는 과거 평가기간 예시이며 성능 지표는 그대로 유지한다.\n', 1)
    (docs/'FINAL_REPORT.md').write_text(text,encoding='utf-8')
    print('Final performance and expected-payout report written; '+str(len(metrics))+' metric rows.')


if __name__=='__main__':run()
