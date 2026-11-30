"""Publish the selected plan-2 design with 30/60/90% payouts and revised prose.

Original three-plan experiments remain available as historical comparisons.
The selected report is derived from exact stage counts, never rounded frequencies.
"""

from copy import deepcopy
from csv import DictReader, DictWriter
from decimal import Decimal, ROUND_HALF_UP
import json

from build_payout_rules import HERE, WORKER, OUTPUT, GROUPS, LABELS, digest, markdown_table
from payout_rules import weather_rate
from premium_simulation import price

D = lambda value: Decimal(str(value))
RATES = (D("0.3"), D("0.6"), D("0.9"))
VERSION = "plan2_graded_30_60_90_v1"
WAGE, DAYS = D(142300), D(180)


def money(value):
    return f'{D(value).quantize(D(1), rounding=ROUND_HALF_UP):,}원'


def read_csv(name):
    with (OUTPUT / name).open(encoding="utf-8-sig", newline="") as f:
        return list(DictReader(f))


def write_csv(name, rows):
    with (OUTPUT / name).open("w", encoding="utf-8-sig", newline="") as f:
        writer = DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def build():
    original = HERE / "payout_rules.json"
    old_rules = json.loads(original.read_text(encoding="utf-8"))
    manifest = json.loads((OUTPUT / "manifest.json").read_text(encoding="utf-8"))
    if digest(original) != manifest["rule_sha256"]:
        raise ValueError("Historical payout rules differ from the source result manifest")
    selected = {
        "schema_version": 1, "rule_version": VERSION, "status": "selected_design",
        "weight_profile": "plan2", "scheme": "graded", "rates": [.3, .6, .9],
        "thresholds_recalibrated": False, "source_rule_sha256": digest(original),
        "algorithm": old_rules["algorithm"], "comparison_model_id": old_rules["comparison_model_id"],
        "weights_sha256": old_rules["weights_sha256"],
        "work_start": old_rules["work_start"], "work_end": old_rules["work_end"],
        "claim_policy": deepcopy(old_rules["claim_policy"]),
        "premium_assumptions": {
            "status": "illustrative_not_an_approved_tariff", "reference_period": "validation",
            "reference_workdays": int(DAYS), "reference_daily_wage_krw": int(WAGE),
            "each_group_workdays": 30, "eligible_cancellation_given_trigger": 1,
            "risk_loading": .2, "variable_expense_ratio": .15,
            "primary_shared_fixed_expense_krw": 0,
            "hypothetical_fixed_expense_reference_krw": 1200000,
            "annual_round_up_krw": 1000,
            "fixed_expense_note": "Not estimated; omitted from the primary illustration, not assumed to be actually free.",
        },
        "work_groups": {},
    }
    for group in GROUPS:
        rule = deepcopy(old_rules["profiles"]["plan2"][group])
        rule["rates"] = [.3, .6, .9]
        selected["work_groups"][group] = rule
    selected_path = HERE / "adopted_payout_rules.json"
    selected_path.write_text(json.dumps(selected, ensure_ascii=False, indent=2)+"\n", encoding="utf-8")
    summary = []
    for row in read_csv("summary.csv"):
        if row["weight_profile"] != "plan2" or row["scheme"] != "graded":
            continue
        counts = [int(row[k]) for k in ("stage_30", "stage_60", "stage_100")]
        n = D(row["valid_days"])
        assert sum(counts) == int(row["trigger_days"])
        amount = sum(D(count) * rate * WAGE for count, rate in zip(counts, RATES))
        expected = amount * DAYS / n
        # Independent change check: only the former 100% tier loses 10% of the wage.
        before = sum(D(count) * rate * WAGE for count, rate in zip(counts, (D(".3"), D(".6"), D(1))))
        assert amount == before - D(counts[2]) * D(".1") * WAGE
        result = {"period": row["period"], "work_group_id": row["work_group_id"],
                  "work_group_name": row["work_group_name"], "rule_version": VERSION,
                  "reference_daily_wage_krw": int(WAGE),
                  "valid_days": int(n), "stage_30": counts[0], "stage_60": counts[1],
                  "stage_90": counts[2], "trigger_days": sum(counts),
                  "trigger_rate": D(sum(counts)) / n,
                  "events_per_180": D(sum(counts)) * DAYS / n,
                  **{f"stage_{stage}_per_180": D(count) * DAYS / n
                     for stage, count in zip((30, 60, 90), counts)},
                  "potential_total_krw": amount, "potential_per_180_krw": expected}
        summary.append(result)
    if len(summary) != 12 or len({(r["period"], r["work_group_id"]) for r in summary}) != 12:
        raise ValueError("Expected six work groups in each period")
    mixed = []
    for period in ("train", "validation"):
        items = [r for r in summary if r["period"] == period]
        mixed.append({"period": period, "rule_version": VERSION,
                      "reference_daily_wage_krw": int(WAGE),
                      "events_per_180": sum(r["events_per_180"] for r in items) / 6,
                      "potential_per_180_krw": sum(r["potential_per_180_krw"] for r in items) / 6,
                      **{f"stage_{s}_per_180": sum(r[f"stage_{s}_per_180"] for r in items) / 6
                         for s in (30, 60, 90)}})
    examples = []
    for row in read_csv("weather_tier_examples.csv"):
        if row["weight_profile"] != "plan2":
            continue
        rule = selected["work_groups"][row["work_group_id"]]
        old_rate = D(row["index_stage_rate"])
        rate = D(".9") if old_rate == 1 else old_rate
        result = dict(row)
        result["index_stage_rate"] = rate
        result["combined_weather_rate"] = weather_rate(rule, row["R1"], row["R2"])
        result["rule_version"] = VERSION
        examples.append(result)
    if len(examples) != 36:
        raise ValueError("Expected 36 selected index/weather examples")
    premiums = []
    for row in mixed:
        for fixed in (0, 1200000):
            for n in (10, 100, 1000):
                premiums.append({"period": row["period"], "reference_daily_wage_krw": int(WAGE), "fixed_expense_treatment": "omitted" if fixed == 0 else "hypothetical_reference",
                                 **price(row["potential_per_180_krw"], n, 1, .2, .15, fixed)})
    for name, rows in (("adopted_summary.csv", summary), ("adopted_mixed_summary.csv", mixed),
                       ("adopted_weather_examples.csv", examples), ("adopted_premiums.csv", premiums)):
        write_csv(name, rows)
    report = ["## 15. 농업 일용근로자 근무일수와 분석 가정", "",
        markdown_table(["일용근로자 구분", "월평균 근무일수"],
                       [("작물재배 농가에서 근무", "14.3일"), ("축산 농가에서 근무", "13.9일"), ("농업법인에서 근무", "15.4일")]), "",
        "출처: [한국농촌경제연구원 R990, 141~143쪽](https://repository.krei.re.kr/bitstream/2018.oak/30901/1/R990.pdf).", "",
        markdown_table(["연간 일하는 기간 가정", "작물재배 농가의 월 14.3일을 적용한 근로일수"],
                       [("6개월", "약 86일"), ("8개월", "약 114일"), ("10개월", "약 143일"), ("12개월", "약 172일")]), "",
        f"연 180일은 공식적인 개인별 평균 근로일수가 아니라 본 프로젝트의 비교 가정이다. 분석 기준 평균 일급은 사용자 설정값 {money(WAGE)}이며, 작업시간 08:00~17:00을 적용한다. 혼합 근로 예시는 6개 작업군을 각각 30일씩 일하는 경우다. 실제 계약 지급액은 해당 계약의 약정 일급을 적용한다.", "",
        "학습기간은 2016~2023년, 적용 결과 기간은 2024~2025년이다. 점수 경계는 학습기간에서 기상 발동이 180일당 약 2회가 되도록 선정했다. 발동 횟수는 점수 경계에 따라 결정되며, 지급률은 발동 후 보상 금액을 결정한다.", "",
        "## 16. 채택 지급 기준: 2안·차등 지급형", "",
        "최종 선택: 2안의 가중치 및 점수 경계, 지급률 30%·60%·90%. 아래 경계는 모두 이상(≥)을 의미한다.", "",
        "### R1: 강수·강풍", "",
        markdown_table(["작업군", "30% 지급 시작점", "60% 지급 시작점", "90% 지급 시작점"],
                       [(LABELS[g], *(f'{v:.1f}점' for v in selected["work_groups"][g]["R1"])) for g in GROUPS]), "",
        "시설 3개 작업군의 경계가 같은 것은 현재 가중치가 같기 때문이다. 실제 작업 위험이 같다고 검증된 것은 아니다.", "",
        "### R2: 온열", "",
        markdown_table(["작업군", "30% 지급 시작점", "60% 지급 시작점", "90% 지급 시작점"],
                       [(LABELS[g], *(f'{v:.1f}점' for v in selected["work_groups"][g]["R2"])) for g in GROUPS]), "",
        "R2 90.0점은 30% 지급 시작점이고, 98.7점이 90% 지급 시작점이다. 위험점수 90점과 지급률 90%를 구분한다.", "",
        "### 지급액과 판정 규칙", "",
        markdown_table(["단계", "지급률", f"약정 일급 {money(WAGE)} 기준"],
                       [("미발동", "0%", "0원"), *((f"{i}단계", f"{int(rate*100)}%", money(WAGE*rate)) for i, rate in enumerate(RATES, 1))]), "",
        "1. 각 지수에서 해당하는 단계의 지급률을 구하고, R1·R2의 지급률 중 최댓값 하나를 적용한다. 최고 단계부터 확인해 충족 여부를 판정한다.",
        "2. 같은 단계의 R1 또는 R2 조건 중 하나만 충족해도 그 단계의 지급률을 적용한다. 예를 들어 R1은 60%, R2는 30%이면 최종 60%다. 둘 다 90%이면 합산하지 않고 90%만 지급한다.",
        "3. 두 지수가 모두 각자의 첫 경계 미만이면 0%다. 보장 대상 고용취소가 없으면 기상점수가 높아도 지급하지 않는다.",
        "4. 취소 미확인 또는 필요한 기상점수 결측은 판정을 보류한다. 결측을 0점으로 대체하지 않는다.",
        f"5. 최종 보험금=약정 일급×최종 지급률이다. 최고 지급률이 90%이므로 약정 일급 {money(WAGE)}일 때 최고 지급액은 {money(WAGE*RATES[-1])}이다. 남는 10%를 보상한 것으로 해석하지 않는다.",
        "6. 가입 당시의 작업군·관측소·작업시간·가중치·모델·점수 산식·지급표·보험료 조건을 고정한다. 동일 계약·작업일의 중복 지급을 방지한다.", "",
        "<details>", "<summary>기상점수별 실제 기상 사례</summary>", "",
        "점수를 강수량·기온 하나로 역산한 표가 아니라 해당 경계에 가까운 저장 기상자료의 관측 조합이다. 최근 2년에서 해당 구간 사례가 없을 때만 학습기간 자료를 표시했다. 각 표의 단계는 해당 지수만 본 단계이며 최종 지급률은 다른 지수와 취소 확인까지 반영한다.", "",
        "**R1 — 2안**", "",
        markdown_table(["단계", "작업군", "R1 기준", "사례 R1", "작업 강수 mm", "선행 강수 mm", "최대풍속 m/s", "강수 분"],
            [(f'{int(rate*100)}%', LABELS[g], f'{D(r["threshold"]):.1f}', f'{D(r["actual_score"]):.4f}',
              r["work_rain_mm"], r["prior_24h_rain_mm"], r["work_max_wind_mps"], r["work_rain_minutes"])
             for rate in RATES for g in GROUPS for r in examples if r["index"] == "R1"
             and r["work_group_id"] == g and r["index_stage_rate"] == rate]), "",
        "최대풍속은 10분 평균풍속의 작업시간 중 최대값이며 최대순간풍속은 아니다.", "",
        "**R2 — 6개 작업군 공통**", "",
        "현재 2안에서 6개 작업군의 R2 가중치와 경계가 같아 선정 사례도 같다.", "",
        markdown_table(["단계", "R2 기준", "사례 R2", "최고기온 °C", "평균습도 %", "최고 체감온도 °C", "고온 지속 분", "날짜"],
            [(f'{int(r["index_stage_rate"]*100)}%', f'{D(r["threshold"]):.1f}', f'{D(r["actual_score"]):.4f}',
              r["work_max_temp_c"], f'{D(r["work_mean_humidity_pct"]):.1f}', f'{D(r["observed_work_max_apparent_temp_c"]):.2f}',
              r["work_heat_minutes_ge31"], r["work_date"]+(" (학습)" if r["period"] == "train" else ""))
             for r in examples if r["index"] == "R2" and r["work_group_id"] == GROUPS[0]]), "",
        "고온 지속시간은 체감온도 31°C 이상인 누적 시간이다. 최고기온과 평균습도는 같은 순간의 값이 아니다. R2 98.7점 경계는 2024~2025년에 도달 사례가 없어 2019년 학습 사례를 표시했다.", "",
        "</details>", "",
        "## 17. 보험금 산정", "",
        "180일 환산 횟수=해당 단계의 기상 발동 일수÷분석 가능 일수×180. 각 단계의 횟수는 중복되지 않는다.", "",
        "연간 잠재 지급액="+"+".join(f"{money(WAGE*rate)}×{int(rate*100)}% 단계 환산 횟수" for rate in RATES)+".", "",
        "아래는 2024~2025년 적용 결과이며 분석 가능 표본은 관측소 일수 16,111개다. 모든 기상 발동일이 보장 대상 취소에 해당한다는 가정의 잠재액이며 실제 취소·손실을 관측한 지급액은 아니다.", "",
        markdown_table(["작업군", "30% 횟수", "60% 횟수", "90% 횟수", "총 발동", "180일 잠재 지급액"],
            [(r["work_group_name"], *(f'{r[f"stage_{s}_per_180"]:.3f}회' for s in (30,60,90)),
              f'{r["events_per_180"]:.3f}회', money(r["potential_per_180_krw"]))
             for g in GROUPS for r in summary if r["period"] == "validation" and r["work_group_id"] == g]), "",
        "### 6개 작업군을 각각 30일씩 일하는 혼합 예시", "",
        markdown_table(["기간", "총 발동 횟수", "180일 잠재 지급액"],
                       [("2016~2023년 학습" if r["period"] == "train" else "2024~2025년 적용", f'{r["events_per_180"]:.3f}회', money(r["potential_per_180_krw"])) for r in mixed]), "",
        "각 작업군 근로일의 계절·지역 분포가 분석 표본과 같다는 가정이다. 농번기 근로 비중이나 지역이 달라지면 개인별 발동 횟수·금액도 달라진다. 180일당 약 2회는 지급 횟수 보장이 아니다.", "",
        "## 18. 보험 납입금: 비용 가정에 따른 참고 산정", "",
        "30%·60%·90% 지급률로 산출한 잠재 지급액에 위험 할증 20%와 변동 사업비율 15%를 가정해 참고 보험료를 계산한다. 이 비율은 실제 비용·취소율로 검증된 값이 아니다.", "",
        "### 기본 참고값: 공통 고정비 미반영", "",
        "공통 고정비를 정량화한 자료가 없어 기본 계산에 반영하지 않았다. 실제 고정비가 무료라는 뜻은 아니며, 실제 비용이 정해지면 추가 반영해야 한다.", "",
        "L=위의 2024~2025년 혼합 근로 잠재 지급액. 기상 발동일마다 보장 대상 취소 확인을 가정한다.", "",
        "1인당 연간 참고 보험료=[L×1.20]÷(1−0.15). 1,000원 단위로 올림한다.", "",
        markdown_table(["예상 가입자 수", "1인당 연간 참고 보험료"],
                       [(f'{r["subscribers"]:,}명', money(r["annual_premium_krw"])) for r in premiums if r["period"] == "validation" and r["fixed_expense_treatment"] == "omitted"]), "",
        "가입자 수만으로 1인당 지급액이나 위험 할증을 줄이지 않았으며 공통 고정비를 미반영했으므로 이 표에서는 가입자 수에 따른 가격 차이가 없다.", "",
        "### 민감도 예시: 연간 공통 고정비를 120만 원으로 가정할 경우", "",
        "고정비 120만 원은 실제 비용이 아닌 가정이다. 본문 기본값이나 확정 납입금으로 채택한 것이 아니다.", "",
        "1인당 연간 참고 보험료=[L×1.20+1,200,000원÷예상 가입자 수]÷0.85.", "",
        markdown_table(["예상 가입자 수", "1인당 연간 참고 보험료"],
                       [(f'{r["subscribers"]:,}명', money(r["annual_premium_krw"])) for r in premiums if r["period"] == "validation" and r["fixed_expense_treatment"] == "hypothetical_reference"]), "",
        "고정비·변동비를 구분하는 구조는 [CAS Basic Ratemaking](https://www.casact.org/sites/default/files/2021-03/5_Werner_Modlin.pdf)을 참고한 것이며, 위 수치를 업계 표준으로 제시하는 것은 아니다. 실제 취소율·사업비·자본·재보험 비용과 동시 기상 손실을 검증하기 전의 연구용 금액이다.", "",
        "2024~2025년 결과로 보험료를 산정한 뒤 같은 기간의 지급액과 비교하는 것은 독립적인 수익성 검증이 아니다. 최대 보상률을 90%로 낮춘 사실만으로 베이시스 리스크가 감소했다고 해석하지 않는다.", ""]
    report_path = WORKER / "docs/step06/adopted_plan2_30_60_90.md"
    report_path.write_text("\n".join(report), encoding="utf-8")
    (OUTPUT / "adopted_manifest.json").write_text(json.dumps({
        "rule_version": VERSION, "selected_rule_sha256": digest(selected_path),
        "source_summary_sha256": digest(OUTPUT / "summary.csv"),
        "source_examples_sha256": digest(OUTPUT / "weather_tier_examples.csv"),
        "same_thresholds_and_trigger_days": True, "summary_rows": len(summary),
        "reference_daily_wage_krw": int(WAGE),
        "example_rows": len(examples), "main_fixed_expense": "not_included",
        "premium_is_illustrative": True,
    }, ensure_ascii=False, indent=2)+"\n", encoding="utf-8")
    return {"report": str(report_path), "selected_rules": str(selected_path),
            "mixed": [{k: str(v) if isinstance(v, Decimal) else v for k,v in r.items()} for r in mixed]}


if __name__ == "__main__":
    print(json.dumps(build(), ensure_ascii=False, indent=2))
