"""Quarterly potential benefits from exact stage counts and the adopted wage."""

import csv
from decimal import Decimal, ROUND_HALF_UP, ROUND_CEILING
import json

from build_payout_rules import HERE, WORKER, OUTPUT, GROUPS, LABELS, markdown_table, digest

D = lambda value: Decimal(str(value))
RATES = (D(".3"), D(".6"), D(".9"))
STAGES = (30,60,90)


def calculate_payouts(counts, valid_days, reference_days, daily_wage):
    if len(counts) != 3 or any(type(c) is not int or c < 0 for c in counts):
        raise ValueError("Expected three nonnegative integer stage counts")
    if type(valid_days) is not int or valid_days <= 0 or sum(counts) > valid_days:
        raise ValueError("Invalid observation count or overlapping stages")
    days, wage = D(reference_days), D(daily_wage)
    if not days.is_finite() or not wage.is_finite() or days <= 0 or wage <= 0:
        raise ValueError("Reference workdays and contractual wage must be positive")
    totals = [D(c)*wage*rate for c,rate in zip(counts,RATES)]
    amounts = [amount*days/valid_days for amount in totals]
    return {"reference_workdays": days, "daily_wage_krw": wage,
            "potential_total_krw": sum(totals),
            **{f"stage_{s}_amount_krw": amount for s,amount in zip(STAGES,amounts)},
            "reference_potential_payout_krw": sum(amounts)}


def money(value):
    return f'{value.quantize(D(1),rounding=ROUND_HALF_UP):,}원'


def reference_premium(payout, loading, expense_ratio, rounding_unit=1000):
    loss, loading, expense, unit = map(D,(payout,loading,expense_ratio,rounding_unit))
    if not all(v.is_finite() for v in (loss,loading,expense,unit)) or loss<0 or loading<0 or not 0<=expense<1 or unit<=0:
        raise ValueError("Invalid premium assumptions")
    unrounded=loss*(1+loading)/(1-expense)
    rounded=(unrounded/unit).to_integral_value(rounding=ROUND_CEILING)*unit
    assert rounded*(1-expense)>=loss*(1+loading)-D("0.00000001")
    return unrounded,rounded


def read(name):
    with (OUTPUT/name).open(encoding="utf-8-sig",newline="") as f:
        return list(csv.DictReader(f))


def write(name,rows):
    with (OUTPUT/name).open("w",encoding="utf-8-sig",newline="") as f:
        writer=csv.DictWriter(f,fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def build():
    rule_path=HERE/"adopted_payout_rules.json"
    rules=json.loads(rule_path.read_text(encoding="utf-8"))
    manifest=json.loads((OUTPUT/"adopted_quarterly_manifest.json").read_text(encoding="utf-8"))
    if digest(rule_path)!=manifest["adopted_rules_sha256"] or rules["rates"]!=[.3,.6,.9]:
        raise ValueError("Recompute quarterly frequencies after changing the adopted rules")
    wage=rules["premium_assumptions"]["reference_daily_wage_krw"]
    rows=[]
    for row in read("adopted_quarterly_frequency.csv"):
        counts=[int(row[f"stage_{s}"]) for s in STAGES]
        result=calculate_payouts(counts,int(row["valid_days"]),row["reference_workdays"],wage)
        rows.append({"period":row["period"],"year":row["year"],"quarter":int(row["quarter"]),
                     "quarter_name":row["quarter_name"],"work_group_id":row["work_group_id"],
                     "work_group_name":row["work_group_name"],"valid_days":int(row["valid_days"]),
                     **{f"stage_{s}":count for s,count in zip(STAGES,counts)}, **result})
    pooled=[r for r in rows if r["year"]=="all"]
    assert len(pooled)==48
    for control in read("adopted_summary.csv"):
        parts=[r for r in pooled if r["period"]==control["period"] and r["work_group_id"]==control["work_group_id"]]
        assert sum(r["potential_total_krw"] for r in parts)==D(control["potential_total_krw"])
    mixed=[]
    for period in ("train","validation"):
        for q in range(1,5):
            parts=[r for r in pooled if r["period"]==period and r["quarter"]==q]
            assert len(parts)==6 and len({r["valid_days"] for r in parts})==1
            mixed.append({"period":period,"quarter":q,"quarter_name":parts[0]["quarter_name"],
                          "reference_workdays":parts[0]["reference_workdays"],"daily_wage_krw":D(wage),
                          **{k:sum(r[k] for r in parts)/6 for k in
                             ("stage_30_amount_krw","stage_60_amount_krw","stage_90_amount_krw","reference_potential_payout_krw")}})
    write("adopted_quarterly_payouts.csv",rows)
    write("adopted_quarterly_mixed_payouts.csv",mixed)
    assumptions=rules["premium_assumptions"]
    if assumptions["primary_shared_fixed_expense_krw"]!=0 or assumptions["eligible_cancellation_given_trigger"]!=1:
        raise ValueError("Define quarterly fixed-cost/cancellation allocation before changing these assumptions")
    loading=D(assumptions["risk_loading"])
    expense=D(assumptions["variable_expense_ratio"])
    unit=assumptions["annual_round_up_krw"]
    premiums=[]
    for r in mixed:
        unrounded,rounded=reference_premium(r["reference_potential_payout_krw"],loading,expense,unit)
        premiums.append({"period":r["period"],"quarter":r["quarter"],"quarter_name":r["quarter_name"],
                         "reference_workdays":r["reference_workdays"],"daily_wage_krw":r["daily_wage_krw"],
                         "potential_payout_krw":r["reference_potential_payout_krw"],
                         "risk_loading_assumption":loading,"variable_expense_ratio_assumption":expense,
                         "fixed_expense_included_krw":0,"round_up_unit_krw":unit,
                         "unrounded_quarter_premium_krw":unrounded,"quarter_reference_premium_krw":rounded})
    write("adopted_quarterly_premiums.csv",premiums)
    current=[r for r in mixed if r["period"]=="validation"]
    current_premiums=[r for r in premiums if r["period"]=="validation"]
    equal_quarter_total=sum(r["reference_potential_payout_krw"] for r in current)
    annual=next(D(r["potential_per_180_krw"]) for r in read("adopted_mixed_summary.csv") if r["period"]=="validation")
    document=["# 분기별 잠재 보험금: 2안·30%·60%·90%", "",
        f"일급 {wage:,}원, 분기당 45일 근무, 2024~2025년 적용 결과를 기준으로 한다. 기상 발동일마다 보장 대상 고용취소가 확인된다는 가정의 잠재 지급액이며, 납입 보험료나 확정 수령액이 아니다.","",
        markdown_table(["지급 단계","1회 지급액"],[(f"{int(rate*100)}%",money(D(wage)*rate)) for rate in RATES]),"",
        "## 작업군별 분기당 45일 잠재 지급액", "",
        "각 행은 해당 작업군으로 분기 내 45일을 일하는 시나리오다. 지역·분기 내 날짜 구성이 분석 표본과 같은 경우의 환산값이다.","",
        markdown_table(["작업군","1분기(1~3월)","2분기(4~6월)","3분기(7~9월)","4분기(10~12월)"],
            [(LABELS[g],*(money(next(r["reference_potential_payout_krw"] for r in pooled if r["period"]=="validation" and r["work_group_id"]==g and r["quarter"]==q)) for q in range(1,5))) for g in GROUPS]),"",
        "## 6개 작업군 동일 비중 혼합 예시", "",
        "분기 내 45일을 6개 작업군에 동일한 비중으로 배분한 경우다. 서로 다른 작업군의 보험금을 모두 합산하지 않고 6개 시나리오를 평균했다.","",
        markdown_table(["분기","30% 단계 지급액 기여분","60% 단계 지급액 기여분","90% 단계 지급액 기여분","총 잠재 지급액"],
            [(r["quarter_name"],*(money(r[k]) for k in ("stage_30_amount_krw","stage_60_amount_krw","stage_90_amount_krw","reference_potential_payout_krw"))) for r in current]),"",
        "각 단계의 지급액 기여분은 해당 단계의 반올림 전 환산 횟수×1회 지급액이다. 최종 합계도 반올림 전 값으로 계산했다.","",
        f"4개 분기에 각각 45일씩 근무하는 연 180일 가정의 합계는 {money(equal_quarter_total)}이다. 기존 연간 관측일 분포를 적용한 {money(annual)}과의 차이는 근로일 배분 가중치가 달라서 발생한다. 원시 관측 지급액을 분기별로 합친 값은 기존 연간 결과와 일치함을 확인했다.","",
        "0원은 해당 표본에서 발동 사례가 없었다는 뜻이며 미래 지급 가능성이 없다는 뜻이 아니다. 실제 지급은 해당 근로일의 점수와 보장 대상 취소 확인으로 결정한다.","",
        "## 분기별 참고 납입금", "",
        f"혼합 예시의 분기당 45일 잠재 지급액에 위험 할증 {loading:.0%}, 납입 보험료 대비 변동 사업비율 {expense:.0%}를 가정한다. 공통 고정비와 가입자 수별 위험 할인은 미반영했다. 실제 비용이나 손실 변동성을 측정해 얻은 비율이 아니다.", "",
        "분기 참고 납입금=[분기 잠재 지급액×(1+위험 할증)]÷(1−변동 사업비율). 각 분기별로 1,000원 단위 올림한다.","",
        markdown_table(["분기","잠재 보험금","올림 전 참고 납입금","분기 참고 납입금"],
            [(r["quarter_name"],money(r["potential_payout_krw"]),money(r["unrounded_quarter_premium_krw"]),money(r["quarter_reference_premium_krw"])) for r in current_premiums]),"",
        f'4개 분기를 모두 선택한 참고 납입금 합계는 {money(sum(r["quarter_reference_premium_krw"] for r in current_premiums))}이다. 이는 분기마다 45일 근무하고 각 분기별로 올림한 값의 합계다. 기존 연간 {money(annual)} 잠재 지급액에 한 번만 올림한 연간 참고료와는 근로일 가중치 및 올림 횟수가 다르다.',"",
        "개인별 확정 납입금이나 판매 요율이 아니다. 보장 대상 취소율, 실제 비용, 가입 시점 및 가입자 구성에 따른 위험 부담을 추가 검증해야 한다. 본 표에는 지원금 차감을 적용하지 않았다.","",
        "입력: adopted_quarterly_frequency.csv의 원시 단계 일수와 adopted_payout_rules.json. 출력: adopted_quarterly_payouts.csv(연도·분기·작업군), adopted_quarterly_mixed_payouts.csv(혼합).", ""]
    doc_path=WORKER/"docs/step06/quarterly_payouts.md"
    doc_path.write_text("\n".join(document),encoding="utf-8")
    (OUTPUT/"adopted_quarterly_payout_manifest.json").write_text(json.dumps({
        "daily_wage_krw":wage,"adopted_rule_sha256":digest(rule_path),
        "quarterly_counts_sha256":digest(OUTPUT/"adopted_quarterly_frequency.csv"),
        "annual_payout_reconciliation":True,"equal_quarter_180_day_payout_krw":str(equal_quarter_total),
        "premium_risk_loading_assumption":str(loading),"premium_variable_expense_ratio_assumption":str(expense),
        "premium_round_up_each_quarter_krw":unit,"premium_is_illustrative":True,
    },ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    return {"report":str(doc_path),"mixed_validation":[{k:str(v) if isinstance(v,Decimal) else v for k,v in r.items()} for r in current],
            "equal_quarter_180_day_total_krw":str(equal_quarter_total),
            "reference_premiums_validation":[{k:str(v) if isinstance(v,Decimal) else v for k,v in r.items()} for r in current_premiums]}


if __name__=="__main__":
    print(json.dumps(build(),ensure_ascii=False,indent=2))
