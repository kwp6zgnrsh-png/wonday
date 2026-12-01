"""Export copy/paste Markdown notes from the final policy and verified tables."""
from pathlib import Path
from common import read

HERE=Path(__file__).resolve().parent
DOCS=HERE.parents[1]/'docs'


def table(headers,rows):
    return '| '+' | '.join(headers)+' |\n| '+' | '.join(['---']*len(headers))+' |\n'+'\n'.join('| '+' | '.join(map(str,r))+' |' for r in rows)


def run():
    policy=(DOCS/'step06/FINAL_POLICY.md').read_text(encoding='utf-8')
    policy=policy.split('## 실행 파일')[0]
    lines=policy.splitlines()
    # Use the same substantive policy text; replace the repository navigation intro.
    lines[0]='# 06. 지급 기준 설계 — 최종안'
    lines[2]='정리일: 2026-12-01. Step05 가중치와 Isolation Forest를 유지하고, 6개 작업군에 공통 지급 경계를 적용한다. 현재 지급률은 20·40·70%다.'
    (DOCS/'step06/NOTION.md').write_text('\n'.join(lines).rstrip()+'\n',encoding='utf-8',newline='\n')
    data=DOCS/'step07/results'
    money=read(data/'common_cohort_contract_tables.csv')
    metrics=read(data/'model_comparison.csv')
    groups=list(dict.fromkeys(r['work_group'] for r in money))
    labels={r['work_group']:r['label'] for r in money}
    def prices(field):
        return table(['시작월']+[labels[g] for g in groups],
            [[str(m)+'월']+[f"{int(next(r for r in money if r['start_month']==str(m) and r['work_group']==g)[field]):,}" for g in groups] for m in range(1,13)])
    def metric(group,model,reference='ordinal_weather_proxy'):
        return next(r for r in metrics if r['work_group']==group and r['model']==model and r['period']=='validation' and r['reference']==reference)
    def pct(value):return f'{float(value)*100:.1f}%'
    model_names={'A_rain_only':'강수 단독', 'D_equal_three':'강수·강풍·온열 동일비중 통합',
        'B_unified':'기존 가중 통합·AI 제외','B_split':'R1·R2 분리·AI 제외',
        'C_unified_IF':'기존 가중 통합·IF 추가','C_split_IF':'최종 R1·R2 분리·IF 추가'}
    performance=table(['모델','Precision','Recall','이진 F1','4단계 Macro-F1'],[
        [name,pct(metric(groups[0],m)['precision']),pct(metric(groups[0],m)['recall']),
         f"{float(metric(groups[0],m)['f1']):.3f}",f"{float(metric(groups[0],m)['macro_grade_f1']):.3f}"] for m,name in model_names.items()])
    work_performance=table(['작업군','Precision','Recall','이진 F1'],[
        [labels[g],pct(metric(g,'C_split_IF')['precision']),pct(metric(g,'C_split_IF')['recall']),f"{float(metric(g,'C_split_IF')['f1']):.3f}"] for g in groups])
    warning=table(['모델','경보 일치 Precision','경보 Recall','경보 일치 F1'],[
        [name,pct(metric(groups[0],m,'actual_heat_or_rain_warning')['precision']),pct(metric(groups[0],m,'actual_heat_or_rain_warning')['recall']),
         f"{float(metric(groups[0],m,'actual_heat_or_rain_warning')['f1']):.3f}"] for m,name in model_names.items()])
    text='''# 07. 모델 비교·보험금·보험료 — 최종 정리

정리일: 2026-12-01. 지급 경계·가중치·IF는 Step06 최종안을 유지한다. 성능평가와 금액 산출의 기간·표본은 서로 다르므로 아래처럼 분리해 읽는다.

## 1. 무엇을 평가했는가

| 구분 | 자료와 의미 |
| --- | --- |
| 모델 학습·기준 선정 | 2016~2023년. 기존 모델과 기준을 유지 |
| 성능 비교 | 2024~2025년, 23개 관측소의 공통 유효 관측소·날짜 16,110개. 이미 탐색에 사용한 기간이므로 완전히 미사용인 최종 검증은 아님 |
| 평균·최대·보험료 통합표 | 2020~2025년, 모든 달에 유효일 20개 이상인 12개 관측소로 고정 |

실제 작업 취소·임금 손실 라벨은 없다. Precision·Recall·F1은 관측 기상 위험의 단계별 대리기준 또는 실제 폭염·호우경보와 지급 발동의 일치도를 평가한 것이다. 실제 취소 탐지 성능으로 표현하지 않는다.

## 2. 비교 모델과 평가 지표

단일 강수, 강수·강풍·온열 동일비중 통합, 기존 가중 통합, R1·R2 분리 및 각각의 IF 추가 모델을 비교했다. 동일비중 통합의 경계는 학습자료의 기존 참조 발동 규모에 맞춰 고정했다. 검증 정답으로 가장 좋은 경계를 찾은 것이 아니다. 모델별 발동 예산과 경계가 달라 구조·AI만의 인과효과로 단정하지 않는다.

Precision은 발동한 날 중 위험 기준에 부합한 비율, Recall은 위험 기준일 중 발동한 비율, F1은 둘의 조화평균이다. 단계별 Recall은 기준 1·2·3단계에 각각 20·40·70% 이상을 배정했는지 본다. 4단계 Macro-F1은 미발동·1·2·3단계 각각의 exact F1 평균이며 이진 F1과 다르다.

### 노지 수확: 관측 위험일 기준 모델 비교

'''+performance+'''

현재안의 노지 수확 이진 F1은 강수 단독과 동일비중 통합보다 높았다. 그러나 위험일 1,666개 중 310개만 탐지해 Recall은 18.6%다. Precision이 높다고 넓은 위험 보장이 충분하다는 뜻은 아니다. 최고 3단계 Recall 84.6%는 13개 중 11개이고 실제 경보 Recall이나 6개 작업군 공통 수치가 아니다.

### 현재 모델: 6개 작업군의 관측 위험일 일치

'''+work_performance+'''

시설에도 공통 외부 기상 기준을 적용했다. 시설에서 실제 취소가 작아 미지급한 것인지 필요한 보장을 놓친 것인지는 실제 취소자료가 있어야 구분한다. Recall을 낮추는 것이 설계 목표는 아니다. 현재안이 모든 작업군에서 모든 통합 모델보다 좋은 것도 아니다.

### 노지 수확: 실제 폭염 또는 호우경보와의 일치

'''+warning+'''

최종 수확 모델의 경보 Recall은 21.3%다. 위 최고 3단계 Recall 84.6%와 혼용하지 않는다. 경보는 실제 취소 정답과 같지 않으며, 경보 없는 발동을 과잉 지급으로 확정하지 않는다.

## 3. 금액표의 공통 산출 조건

- 일급 142,300원, 월 20작업일·3개월 총 60작업일. 금액은 3개월 계약 전체이며 월납액이 아니다.
- 마지막 관측소의 유효 점수 최초일은 2019-10-14다. 공통 완전 연도는 2020~2025년이지만 23개 모든 관측소·날짜가 완전한 것은 아니다.
- 2020~2025년 모든 달에 유효일 20개 이상을 가진 12개 관측소로 고정했다. 날짜가 빠른 유효일 20개를 매월 예시 일정으로 선택했다. 지급액이 큰 날을 고르거나 결측을 0원으로 채우지 않았다.
- 평균과 최대는 같은 60일 계약들로 계산했다. 1~10월 시작은 2020~2025년 72계약씩, 11~12월은 다음해 자료가 필요해 2020~2024년 60계약씩이다.
- 실제 취소·지급 실적이 아니다. 기상 발동마다 적격 취소가 발생한다고 가정한 잠재 보험금이다.
- 이전 2016~2025년·23개 관측소 가격표 및 매월 1~20일의 과거 최대표와 구분한다. 2018년 최대 약 115만원은 이번 공통 기간에서 제외된다.

## 4. 잠재 보험금 평균: 단위 원

'''+prices('mean_potential_payout_krw')+'''

## 5. 최대 잠재 보험금: 단위 원

이 표본과 예시 일정에서의 과거 최대다. 미래 최대나 약관상 한도, 실제 수령 실적으로 표현하지 않는다.

'''+prices('max_potential_payout_krw')+'''

## 6. 보험료: 판매 제안가, 단위 원

계산식은 `1,000원 단위 올림[(평균 잠재 보험금 × 1.20 + 2,000원) ÷ 0.80]`이다. 위험할증 20%·보험료 대비 변동사업비 20%·계약 고정비 2,000원은 기획 가정이다. 실측 비용이나 업계 표준에 근거한 확정 요율은 아니다. 실제 판매 전 비용·취소·위험자본 등의 검증이 필요하다.

'''+prices('proposed_sales_premium_krw')+'''

## 7. 보험료와 보험금의 차이

| 용어 | 의미 |
| --- | --- |
| 보험금 | 지급조건과 적격 취소가 확인됐을 때 받는 돈. 1회 28,460·56,920·99,610원 |
| 평균 잠재 보험금 | 기상 발동일마다 적격 취소가 발생한다고 가정한 계약당 평균 지급액. 확정 수령액이 아님 |
| 최대 잠재 보험금 | 동일 표본의 특정 60일 계약에서 가장 크게 계산된 지급액 |
| 부가보험료 | 계약 체결·관리·심사 등 운영비와 이윤 등을 충당하는 보험료 부분 |
| 위험할증 | 지급액 변동에 대비해 평균에 별도로 가산한 기획상 여유분 |
| 판매 제안가 | 가입자가 내는 계약 전체 납입금액의 제안 |

‘부가보험금’이 아니라 ‘부가보험료’가 맞다. 판매 제안가와 평균 잠재 보험금의 차액 전체가 이익은 아니며 위험할증·사업비·올림분이 포함된다. 최저 제안가 3,000원은 고정비와 올림의 결과이지 미관측 위험을 추정한 금액이 아니다. 잠재 보험금 0원도 미래 위험 0이나 무료 보장을 뜻하지 않는다.

1회 산식상 최대는 99,610원이다. 60일 모두 최고단계·적격 취소이고 별도 계약 총한도가 없다는 가정의 합계는 5,976,600원이다. 이론상 합계와 과거 최대 사례를 구분한다.

## 8. 한 사람이 여러 작업을 하는 경우

각 금액표는 60일 모두 같은 작업군으로 일하는 독립 시나리오다. 한 사람이 작업을 번갈아 하면 실제 견적은 달라진다. 6개 보험료나 최대 보험금을 더하지 않는다.

예를 들어 월 노지 수확 10일·노지 정식 5일·시설 수확 5일이면 총 월 20일이다. 혼합 견적에는 날짜별 작업군·지역·작업시간·일급을 반영하고 해당 작업일의 예상 지급액을 합산해야 한다. 한 계약의 고정비는 한 번만 반영하는 설계가 필요하다. 동일 날짜의 여러 작업은 대표군·시간 배분·임금 손실 한도를 별도 규정해야 한다. 현재 공개 계산기는 작업군별 단독 시나리오이며 혼합 일정 자동 견적·운영 반영을 완료한 것은 아니다.

## 9. 최종 해석과 한계

현재 설계는 수확에서 단일지표·단순 통합 대비 상대적 개선을 보였지만 위험일과 실제 경보를 충분히 포괄한다고 주장하지 않는다. 시설에서 지급이 줄어든 사실만으로 베이시스 리스크가 줄었다고 해석하지 않는다. 실제 취소·임금 손실 보장 적정성은 미검증이다.

금액표는 2020~2025년·12개 관측소·예시 일정에 한정된다. 악천후에 결측이 집중됐다면 위험이 낮게 추정될 수 있다. 기간·관측소·일정 변경이 금액 변화에 모두 영향을 준다. 전국 판매 요율로 일반화하지 않는다. 강수·강풍·온열 외 대설·한파를 별도 위험으로 추가하지 않았다.

## 10. 산출물

모델 비교 CSV, 단계별 성능 CSV, 평가 노트북, 평균·최대·판매 제안가 통합 CSV, 관측소 포함·제외 사유 및 일별 계산 근거를 보관한다. Step06은 지급정책을, Step07은 비교 평가와 금액 시뮬레이션을 담당한다.
'''
    (DOCS/'step07/NOTION.md').write_text(text,encoding='utf-8',newline='\n')
    print('Step06 and Step07 Notion copy/paste notes exported from final policy and published aggregates.')


if __name__=='__main__':run()
