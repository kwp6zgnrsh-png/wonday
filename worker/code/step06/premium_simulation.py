"""Explicit-assumption premium scenarios, not a production insurance tariff."""

from csv import DictReader, DictWriter
from decimal import Decimal, ROUND_CEILING
from itertools import product
import json
from pathlib import Path

from build_payout_rules import HERE, WORKER, OUTPUT, digest, markdown_table

ASSUMPTIONS = HERE / "premium_assumptions.json"
SCHEMES = {"graded": "차등형", "full": "전액형"}
D = lambda value: Decimal(str(value))


def price(weather_payout, subscribers, cancellation_ratio, risk_loading, expense_ratio,
          fixed_expense, rounding_unit=1000):
    if type(subscribers) is not int or subscribers <= 0:
        raise ValueError("Subscriber count must be a positive integer")
    values = [D(v) for v in (weather_payout, cancellation_ratio, risk_loading, expense_ratio,
                            fixed_expense, rounding_unit)]
    if not all(v.is_finite() for v in values):
        raise ValueError("All pricing inputs must be finite")
    weather, q, loading, expenses, fixed, unit = values
    if weather < 0 or not 0 <= q <= 1 or loading < 0 or not 0 <= expenses < 1 or fixed < 0 or unit <= 0:
        raise ValueError("Invalid premium assumptions")
    expected_claims = weather * q
    risk_cost = expected_claims * loading
    fixed_per_person = fixed / subscribers
    raw_premium = (expected_claims + risk_cost + fixed_per_person) / (1 - expenses)
    premium = (raw_premium / unit).to_integral_value(rounding=ROUND_CEILING) * unit
    variable_per_person = premium * expenses
    residual = premium - variable_per_person - expected_claims - risk_cost - fixed_per_person
    if residual < -D("0.00000001"):
        raise AssertionError("Collected premium does not reconcile with the assumed costs")
    return {
        "subscribers": subscribers,
        "weather_reference_payout_krw": weather,
        "cancellation_ratio_assumption": q,
        "risk_loading_assumption": loading,
        "variable_expense_ratio_assumption": expenses,
        "shared_fixed_expense_krw": fixed,
        "expected_claims_per_person_krw": expected_claims,
        "risk_loading_per_person_krw": risk_cost,
        "fixed_expense_per_person_krw": fixed_per_person,
        "unrounded_annual_premium_krw": raw_premium,
        "annual_premium_krw": premium,
        "monthly_equivalent_krw": premium / 12,
        "workday_equivalent_krw": premium / 180,
        "cohort_collected_premium_krw": premium * subscribers,
        "cohort_expected_claims_krw": expected_claims * subscribers,
        "cohort_variable_expenses_krw": variable_per_person * subscribers,
        "cohort_risk_loading_krw": risk_cost * subscribers,
        "cohort_rounding_surplus_krw": residual * subscribers,
        "illustrative_claims_to_premium_ratio": expected_claims / premium if premium else None,
    }


def write_table(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def build():
    assumptions = json.loads(ASSUMPTIONS.read_text(encoding="utf-8"))
    rules_path = HERE / "payout_rules.json"
    rules = json.loads(rules_path.read_text(encoding="utf-8"))
    manifest = json.loads((OUTPUT / "manifest.json").read_text(encoding="utf-8"))
    if digest(rules_path) != manifest["rule_sha256"]:
        raise ValueError("Payout rules no longer match the saved payout results")
    if (assumptions["reference_workdays"], assumptions["reference_daily_wage_krw"],
        assumptions["workdays_each_of_six_groups"]) != (
            rules["method"]["reference_workdays"], rules["assumptions"]["illustrative_daily_wage_krw"],
            rules["assumptions"]["mixed_group_workdays_each"]):
        raise ValueError("Premium exposure assumptions differ from saved payout exposures")
    if assumptions["reference_workdays"] != 180:
        raise ValueError("Rebuild the payout data before changing the 180-day exposure")
    with (OUTPUT / "mixed_summary.csv").open(encoding="utf-8-sig", newline="") as f:
        source = list(DictReader(f))
    expected_keys = {(p, w) for p in ("train", "validation") for w in ("plan1", "plan2", "plan3")}
    if len(source) != len(expected_keys) or {(r["period"], r["weight_profile"]) for r in source} != expected_keys:
        raise ValueError("Expected unique results for both periods and all three plans")
    base, sensitivity = [], []
    for row in source:
        for scheme in SCHEMES:
            payout = row[scheme + "_reference_180_amount_krw"]
            context = {"reference_period": row["period"], "weight_profile": row["weight_profile"], "scheme": scheme}
            for n in assumptions["expected_subscriber_counts"]:
                result = price(payout, n, assumptions["eligible_cancellation_given_weather_trigger"],
                               assumptions["risk_loading_on_expected_claims"],
                               assumptions["variable_expense_share_of_gross_premium"],
                               assumptions["shared_fixed_expense_per_year_krw"],
                               assumptions["annual_premium_round_up_unit_krw"])
                base.append({**context, **result})
            for n, q, loading, fixed in product(assumptions["expected_subscriber_counts"],
                    assumptions["sensitivity"]["eligible_cancellation_given_weather_trigger"],
                    assumptions["sensitivity"]["risk_loading_on_expected_claims"],
                    assumptions["sensitivity"]["shared_fixed_expense_per_year_krw"]):
                sensitivity.append({**context, **price(payout, n, q, loading,
                    assumptions["variable_expense_share_of_gross_premium"], fixed,
                    assumptions["annual_premium_round_up_unit_krw"])})
    write_table(OUTPUT / "premium_scenarios.csv", base)
    write_table(OUTPUT / "premium_sensitivity.csv", sensitivity)
    current = [r for r in base if r["reference_period"] == assumptions["primary_reference_period"]]
    docs = ["# 보험료 산정 시뮬레이션", "",
            "현재 채택안의 보험료 참고값은 [2안·30%·60%·90% 지급 정리본](adopted_plan2_30_60_90.md)에 있다. 아래는 초기 3개 안과 100% 상한을 사용한 비교 자료다.", "",
            "현재 자료에 가정한 비용·위험 할증을 더한 연구용 보험료다. 실제 취소율, 운영비, 자본·재보험 비용으로 검증한 판매 보험료는 아니다.", "",
            "## 기준 자료와 가정", "",
            "- 180일 근무, 일급 120,000원, 6개 작업군 각각 30일의 혼합 예시를 사용한다.",
            "- 주요 표는 최근 대화에서 사용한 2024~2025년의 잠재 지급액에 기반한다. 학습기간 기준 가격은 아래에 별도 표시한다.",
            "- 이 자료의 관측소·계절별 분포와 같은 근로일 분포를 가정한다. 농번기에 집중해 일하는 개인에게 그대로 적용하는 가격이 아니다.",
            "- 기상조건 충족 시 보장 대상 고용취소가 확인될 확률 q=100%를 기본 가정한다. 실제 취소율을 관측한 값이 아니다.",
            f'- 연간 공통 고정비 F={assumptions["shared_fixed_expense_per_year_krw"]:,.0f}원. 가입자 수 N명에 동일 배분한다.',
            f'- 위험 할증 r={assumptions["risk_loading_on_expected_claims"]:.0%}: 가정한 예상 지급액에 곱한다.',
            f'- 변동 사업비율 e={assumptions["variable_expense_share_of_gross_premium"]:.0%}: 납입 보험료에 곱한다. 공통 고정비와 별도다.',
            "- 고정비·사업비율·위험 할증은 모두 실측 또는 업계 표준이 아닌 수정 가능한 가정이다. 별도 이익률은 가정하지 않았다.",
            "- 가입자 수에 따라 기상 위험 할증을 자동으로 낮추지 않았다. 동일 지역의 동시 지급 위험과 자본·재보험 비용은 별도로 측정해야 한다.",
            "- 연 보험료는 1,000원 단위로 올림한다. 월·근로일 환산액은 비교용이며 실제 분납·일별 청구 규칙이 아니다.", "",
            "## 산식", "",
            "L = 기상조건 기준의 1인당 연간 잠재 지급액 × q", "",
            "1인당 연 보험료 = [L × (1+r) + F/N] ÷ (1−e)", "",
            "고정비와 변동 사업비를 구분하는 구조는 [CAS Basic Ratemaking](https://www.casact.org/sites/default/files/2021-03/5_Werner_Modlin.pdf)의 비용 반영 원리를 참고했다. 위의 20%·15%·120만 원은 이 자료에서 제시한 표준값이 아니다.", "",
            "## 가입자 수별 1인당 연 보험료", ""]
    for scheme, label in SCHEMES.items():
        docs += [f"### {label}", "", markdown_table(["안", "가정한 연간 지급액", "10명", "100명", "1,000명"],
            [(profile[-1] + "안", f'{next(r["expected_claims_per_person_krw"] for r in current if r["scheme"] == scheme and r["weight_profile"] == profile):,.0f}원',
              *(f'{next(r["annual_premium_krw"] for r in current if r["scheme"] == scheme and r["weight_profile"] == profile and r["subscribers"] == n):,.0f}원'
                for n in assumptions["expected_subscriber_counts"])) for profile in rules["profiles"]]), ""]
    docs += ["## 1,000명 기준 보험료 구성", "",
             markdown_table(["안", "방식", "예상 지급액 L", "위험 할증", "고정비/인", "올림 전 보험료", "연 보험료", "근로일당 환산"],
                 [(r["weight_profile"][-1]+"안", SCHEMES[r["scheme"]],
                   *(f'{r[k]:,.0f}원' for k in ("expected_claims_per_person_krw", "risk_loading_per_person_krw",
                     "fixed_expense_per_person_krw", "unrounded_annual_premium_krw", "annual_premium_krw", "workday_equivalent_krw")))
                  for r in current if r["subscribers"] == 1000]), "",
             "변동 사업비는 최종 보험료의 15%다. 나머지 85%가 지급액·위험 할증·고정비를 충당하도록 나눗셈으로 계산하며, 단순히 지급액에 15%를 더하는 방식과 다르다.", "",
             "## 취소율 가정 민감도: 1,000명", "",
             "모든 지급 단계에서 같은 q를 적용한 비교다. 실제로는 단계별·작업군별 취소율을 추정해야 한다.", "",
             markdown_table(["안", "방식", "q=50%", "q=75%", "q=100%"],
                 [(profile[-1]+"안", label, *(f'{next(r["annual_premium_krw"] for r in sensitivity if r["reference_period"] == assumptions["primary_reference_period"] and r["weight_profile"] == profile and r["scheme"] == scheme and r["subscribers"] == 1000 and r["cancellation_ratio_assumption"] == D(q) and r["risk_loading_assumption"] == D(assumptions["risk_loading_on_expected_claims"]) and r["shared_fixed_expense_krw"] == D(assumptions["shared_fixed_expense_per_year_krw"])):,.0f}원' for q in (.5,.75,1)))
                  for scheme,label in SCHEMES.items() for profile in rules["profiles"]]), "",
             "## 사용 기간에 따른 차이: 1,000명", "",
             markdown_table(["안", "방식", "2016~2023년 기준 보험료", "2024~2025년 기준 보험료"],
                 [(profile[-1]+"안", label, *(f'{next(r["annual_premium_krw"] for r in base if r["reference_period"] == p and r["weight_profile"] == profile and r["scheme"] == scheme and r["subscribers"] == 1000):,.0f}원' for p in ("train","validation")))
                  for scheme,label in SCHEMES.items() for profile in rules["profiles"]]), "",
             "## 해석 범위", "",
             "- 2024~2025년 지급액으로 산정한 보험료를 같은 기간 지급액과 비교해 독립적인 수익성 검증이라고 주장하지 않는다.",
             "- 위험 할증 20%는 지급여력이나 손실 확률을 보장하지 않는다. 동시 폭우·폭염, 실제 가입자 지역 집중, 연도별 변동을 반영한 자본 검증이 필요하다.",
             "- 기본 q=100%는 관측된 기상 발동일의 취소 여부에 관한 가정이다. 미래 기상 위험 전체에 대한 최대손실 상한이 아니다.",
             "- 표의 N은 가격 산정 당시 예상 가입자 수다. 가입 후 인원이 달라졌다고 기존 계약의 보험료나 지급 조건을 자동 변경하는 구조가 아니다.",
             "- 일급·근로일·작업군·지역·계절 구성이 달라지면 노출량과 잠재 지급액을 먼저 다시 계산한다. 고정비 때문에 총 보험료를 근로일이나 일급 비율로 단순 조정하지 않는다.",
             "- 실제 계약에는 모델·지급표·관측소·작업시간과 함께 적용 보험료 버전과 보장 근로일 범위를 고정한다.", "",
             "## 산출물", "",
             "- 가정: worker/code/step06/premium_assumptions.json",
             "- 재현 계산: worker/code/step06/premium_simulation.py",
             "- 전체 가격표: worker/data/gyeonggi_processed/step06/premium_scenarios.csv",
             "- 가입자 수·취소율·위험 할증·고정비 민감도: worker/data/gyeonggi_processed/step06/premium_sensitivity.csv",
             "- 입력·지급표·가정 해시: worker/data/gyeonggi_processed/step06/premium_manifest.json", "",
             "지수보험의 보장 대상·노출량을 정확히 이해해야 한다는 설계상 한계는 [NAIC의 지수보험 설명](https://content.naic.org/insurance-topics/parametric-disaster-insurance)을 참고했다.", ""]
    doc_path = WORKER / "docs/step06/premium_simulation.md"
    doc_path.write_text("\n".join(docs), encoding="utf-8")
    (OUTPUT / "premium_manifest.json").write_text(json.dumps({
        "assumptions_sha256": digest(ASSUMPTIONS), "payout_rule_sha256": digest(rules_path),
        "mixed_summary_sha256": digest(OUTPUT / "mixed_summary.csv"),
        "scenario_rows": len(base), "sensitivity_rows": len(sensitivity),
        "primary_reference_period": assumptions["primary_reference_period"],
        "expense_reconciliation_passed": True,
        "production_tariff": False,
    }, ensure_ascii=False, indent=2)+"\n", encoding="utf-8")
    return {"scenario_rows": len(base), "sensitivity_rows": len(sensitivity), "report": str(doc_path)}


if __name__ == "__main__":
    print(json.dumps(build(), ensure_ascii=False, indent=2))
