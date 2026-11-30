"""Calendar-quarter frequencies for the adopted plan; no trigger recalibration."""

import argparse
from collections import Counter, defaultdict
import csv
from datetime import date
import json
import math

from build_payout_rules import (HERE, WORKER, OUTPUT, GROUPS, LABELS, COMPONENTS,
                                PERIODS, calculate_index, parse_scores, load_weights,
                                markdown_table, digest)
from payout_rules import weather_rate

SOURCE = WORKER / "data/gyeonggi_processed/step05/rain_recalibrated_2026_v1/weather_ai_scores.csv"
RULES = HERE / "adopted_payout_rules.json"
QUARTER_LABELS = {1: "1분기(1~3월)", 2: "2분기(4~6월)", 3: "3분기(7~9월)", 4: "4분기(10~12월)"}
COUNT_KEYS = ("valid_days", "trigger_days", "r1_days", "r2_days", "overlap_days", "stage_30", "stage_60", "stage_90")


def quarter(day):
    return (date.fromisoformat(day).month - 1) // 3 + 1


def increment(counter, rule, r1, r2):
    rate = weather_rate(rule, r1, r2)
    if rate is None:
        raise ValueError("Missing indices must be excluded before counting, not set to zero")
    rain_wind, heat = r1 >= rule["R1"][0], r2 >= rule["R2"][0]
    counter["valid_days"] += 1
    counter["r1_days"] += rain_wind
    counter["r2_days"] += heat
    counter["overlap_days"] += rain_wind and heat
    counter["trigger_days"] += rain_wind or heat
    if rate:
        counter["stage_" + str(round(rate * 100))] += 1


def summarize(counter, reference_days):
    n = counter["valid_days"]
    if not n:
        raise ValueError("Cannot estimate frequency from an empty quarter")
    assert counter["trigger_days"] == counter["r1_days"] + counter["r2_days"] - counter["overlap_days"]
    assert counter["trigger_days"] == sum(counter[f"stage_{s}"] for s in (30,60,90))
    return {**{k: counter[k] for k in COUNT_KEYS},
            "r1_rate": counter["r1_days"] / n, "r2_rate": counter["r2_days"] / n,
            "overlap_rate": counter["overlap_days"] / n, "trigger_rate": counter["trigger_days"] / n,
            **{f"stage_{s}_rate": counter[f"stage_{s}"] / n for s in (30,60,90)},
            "reference_workdays": reference_days,
            "reference_events": counter["trigger_days"] / n * reference_days,
            **{f"reference_stage_{s}_events": counter[f"stage_{s}"] / n * reference_days for s in (30,60,90)}}


def write_csv(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def build(reference_days=45):
    if not math.isfinite(reference_days) or reference_days <= 0 or reference_days > 90:
        raise ValueError("Use a positive reference workday count no greater than 90")
    config = json.loads(RULES.read_text(encoding="utf-8"))
    if config["weight_profile"] != "plan2" or config["scheme"] != "graded" or config["rates"] != [.3,.6,.9]:
        raise ValueError("This analysis is scoped to adopted plan2, graded 30/60/90")
    weights_path = HERE.parent / "step05/weights.json"
    if digest(weights_path) != config["weights_sha256"]:
        raise ValueError("Weights differ from the adopted rule version")
    weights = load_weights(weights_path)["plan2"]
    counters, quality, seen = defaultdict(Counter), defaultdict(Counter), set()
    with SOURCE.open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            period = row["period"]
            if period not in PERIODS:
                continue
            year = date.fromisoformat(row["work_date"]).year
            lo, hi = PERIODS[period]
            if not lo <= year <= hi or (row["algorithm"], row["comparison_model_id"]) != (config["algorithm"], config["comparison_model_id"]):
                raise ValueError("Unexpected source period/model")
            if (row["work_start"], row["work_end"]) != (config["work_start"], config["work_end"]):
                raise ValueError("Work windows differ")
            key = tuple(row[k] for k in ("station_code", "work_date", "work_start", "work_end", "is_mountain"))
            if key in seen:
                raise ValueError("Duplicate station/workday")
            seen.add(key)
            q = quarter(row["work_date"])
            scores = parse_scores(row)
            complete = all(scores[k] is not None for k in COMPONENTS)
            for year_key in ("all", str(year)):
                quality[period, year_key, q]["all_days"] += 1
                quality[period, year_key, q]["valid_days"] += complete
            if not complete:
                continue
            for group in GROUPS:
                rule = config["work_groups"][group]
                r1 = calculate_index(scores, "R1", weights[group]["R1"])[0]
                r2 = calculate_index(scores, "R2", weights[group]["R2"])[0]
                for year_key in ("all", str(year)):
                    increment(counters[period, year_key, q, group], rule, r1, r2)
    rows = []
    for (period, year_key, q, group), count in sorted(counters.items()):
        result = summarize(count, reference_days)
        assert result["valid_days"] == quality[period, year_key, q]["valid_days"]
        rows.append({"period": period, "year": year_key, "quarter": q, "quarter_name": QUARTER_LABELS[q],
                     "work_group_id": group, "work_group_name": LABELS[group], **result})
    pooled = [r for r in rows if r["year"] == "all"]
    if len(pooled) != 48:
        raise ValueError("Expected 2 periods x 4 quarters x 6 work groups")
    with (OUTPUT / "adopted_summary.csv").open(encoding="utf-8-sig", newline="") as f:
        controls = list(csv.DictReader(f))
    for control in controls:
        pieces = [r for r in pooled if (r["period"],r["work_group_id"]) == (control["period"],control["work_group_id"])]
        assert len(pieces) == 4
        for field in ("valid_days", "trigger_days", "stage_30", "stage_60", "stage_90"):
            assert sum(r[field] for r in pieces) == int(control[field])
        for piece in pieces:
            yearly = [r for r in rows if r["year"] != "all" and all(r[k] == piece[k] for k in ("period","quarter","work_group_id"))]
            for field in COUNT_KEYS:
                assert sum(r[field] for r in yearly) == piece[field]
    mixed = []
    average_fields = ("r1_rate", "r2_rate", "overlap_rate", "trigger_rate", "stage_30_rate", "stage_60_rate", "stage_90_rate",
                      "reference_events", "reference_stage_30_events", "reference_stage_60_events", "reference_stage_90_events")
    for period in PERIODS:
        for q in range(1,5):
            items = [r for r in pooled if r["period"] == period and r["quarter"] == q]
            assert len(items) == 6 and len({r["valid_days"] for r in items}) == 1
            mixed.append({"period": period, "quarter": q, "quarter_name": QUARTER_LABELS[q],
                          "valid_station_days": items[0]["valid_days"], "reference_workdays": reference_days,
                          **{field: math.fsum(r[field] for r in items) / 6 for field in average_fields}})
    quality_rows = [{"period":p, "year":y, "quarter":q, "all_days":c["all_days"], "valid_days":c["valid_days"],
                     "excluded_days":c["all_days"]-c["valid_days"]} for (p,y,q),c in sorted(quality.items())]
    write_csv(OUTPUT / "adopted_quarterly_frequency.csv", rows)
    write_csv(OUTPUT / "adopted_quarterly_mixed.csv", mixed)
    write_csv(OUTPUT / "adopted_quarterly_quality.csv", quality_rows)
    current = [r for r in mixed if r["period"] == "validation"]
    report = ["# 분기별 기상위험 발동 빈도: 2안·30%·60%·90%", "",
              "## 분석 기준", "",
              "- 1분기 1~3월, 2분기 4~6월, 3분기 7~9월, 4분기 10~12월로 구분한다.",
              "- 본문 결과는 2024~2025년 자료다. 학습기간 2016~2023년의 결과도 별도로 저장했다.",
              "- 현재 채택한 2안의 지급 경계를 모든 분기에 동일하게 적용한다. 분기별로 경계를 재선정하지 않았다.",
              "- 발동=해당 작업군의 R1 첫 경계 이상 또는 R2 90점 이상. 동시에 충족해도 한 번만 센다.",
              "- 지급 단계는 R1·R2에서 해당하는 최고 지급률 하나다. 30%·60%·90% 단계의 빈도는 중복되지 않는다.",
              "- 작업시간은 08:00~17:00이다. 5개 세부 점수가 모두 존재하는 같은 표본에서 작업군을 비교했다.",
              "- 분모는 분석 가능한 관측소×날짜의 수다. 실제 근로일정·취소·개인별 보험금 청구 자료가 아니다.",
              "- 원본 24개 관측소 중 포천시 신북면은 완전한 점수가 있는 날이 없어 비교 표본에는 23개 관측소가 포함된다.", "",
              "## 작업군별 기상 발동률", "",
              "발동률=분기 내 기상조건 충족 관측소 일수÷분기 내 분석 가능 관측소 일수. 기상 발동 뒤 실제 지급에는 보장 대상 고용취소 확인이 필요하다.", "",
              "이 발동률은 하루 기준의 비율이며, 분기 전체에서 적어도 한 번 발동할 확률과 다르다.", "",
              markdown_table(["작업군", *(QUARTER_LABELS[q] for q in range(1,5))],
                  [(LABELS[g], *(f'{next(r["trigger_rate"] for r in pooled if r["period"] == "validation" and r["quarter"] == q and r["work_group_id"] == g):.3%}' for q in range(1,5))) for g in GROUPS]), "",
              "## 6개 작업군 동일 비중: R1·R2 발동률", "",
              "하루에는 하나의 작업군을 수행한다고 가정하고, 6개 작업군의 비율을 각각 1/6로 두었다. 6개 작업군 중 하나라도 발동하는 날을 합집합으로 센 값이 아니다.", "",
              markdown_table(["분기", "분석 가능 N", "R1 발동률", "R2 발동률", "중복", "하나 이상 충족"],
                  [(r["quarter_name"], r["valid_station_days"], *(f'{r[k]:.3%}' for k in ("r1_rate","r2_rate","overlap_rate","trigger_rate"))) for r in current]), "",
              f"## 분기당 {reference_days:g}일 근무 환산 예시", "",
              f"분기당 {reference_days:g}일 근무를 가정한다. 기본값 45일은 연 180일을 4개 분기에 동일하게 배분한 값이다. 각 분기 안에서도 6개 작업군과 관측소·날짜 분포가 분석 표본과 같은 경우의 환산값이다. 실제 농번기 근로일수가 같다고 확인된 것은 아니다.", "",
              markdown_table(["분기", "30% 단계 횟수", "60% 단계 횟수", "90% 단계 횟수", "총 발동 횟수"],
                  [(r["quarter_name"], *(f'{r[k]:.3f}회' for k in ("reference_stage_30_events","reference_stage_60_events","reference_stage_90_events","reference_events"))) for r in current]), "",
              "환산 횟수=발동률×해당 분기 근로일수다. 45일은 비교 가정이며, 계약에서 정한 실제 보장 근로일수로 바꿔야 한다. 표시값은 반올림했지만 합계는 반올림 전 값으로 계산한다.", "",
              f'분기별 동일 근로일수 가정의 합계는 {math.fsum(r["reference_events"] for r in current):.3f}회다. 기존 연간 180일 환산은 분기별 유효 관측 일수로 가중한 값이므로 소폭 다를 수 있다. 분기별 표본을 합친 원시 횟수는 기존 연간 결과와 모두 일치함을 확인했다.', "",
              "## 표본과 결측 제외", "",
              markdown_table(["분기", "전체 관측소 일수", "분석 가능", "제외"],
                  [(QUARTER_LABELS[r["quarter"]], r["all_days"],r["valid_days"],r["excluded_days"]) for r in quality_rows if r["period"] == "validation" and r["year"] == "all"]), "",
              "0%는 이 기간의 분석 표본에서 발동 사례가 없었다는 뜻이며 미래 위험이 없다는 뜻이 아니다. 자료가 없는 날을 미발동으로 계산하지 않았다.", "",
              "## 학습기간 참고: 2016~2023년 혼합 발동률", "",
              markdown_table(["분기", "분석 가능 N", "R1 발동률", "R2 발동률", "하나 이상 충족"],
                  [(r["quarter_name"],r["valid_station_days"],*(f'{r[k]:.3%}' for k in ("r1_rate","r2_rate","trigger_rate"))) for r in mixed if r["period"] == "train"]), "",
              "재현 계산은 worker/code/step06/quarterly_frequency.py다. 결과는 worker/data/gyeonggi_processed/step06/adopted_quarterly_frequency.csv(분기·연도·작업군), adopted_quarterly_mixed.csv(혼합), adopted_quarterly_quality.csv(분모·결측)에 저장했다.", ""]
    report_path = WORKER / "docs/step06/quarterly_frequency.md"
    report_path.write_text("\n".join(report), encoding="utf-8")
    (OUTPUT / "adopted_quarterly_manifest.json").write_text(json.dumps({
        "source_sha256": digest(SOURCE), "adopted_rules_sha256": digest(RULES),
        "weights_sha256": digest(weights_path), "annual_control_sha256": digest(OUTPUT / "adopted_summary.csv"),
        "reference_workdays": reference_days, "quarter_rows":len(pooled),
        "annual_count_reconciliation": True, "yearly_count_reconciliation": True,
        "rules_recalibrated": False,
    }, ensure_ascii=False, indent=2)+"\n", encoding="utf-8")
    return {"report":str(report_path), "mixed_validation": current}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference-workdays", type=float, default=45)
    args = parser.parse_args()
    print(json.dumps(build(args.reference_workdays), ensure_ascii=False, indent=2))
