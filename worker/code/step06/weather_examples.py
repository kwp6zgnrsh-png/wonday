"""Describe actual weather examples near each frozen payout boundary.

These are observed combinations, not a unique conversion from score to weather.
Prefer 2024-2025, falling back to training only when the index tier has no cases.
"""

import csv
import json
from pathlib import Path

from build_payout_rules import (HERE, WORKER, OUTPUT, GROUPS, LABELS, COMPONENTS,
                                calculate_index, parse_scores, load_weights, markdown_table,
                                digest)
from payout_rules import weather_rate

SOURCE = WORKER / "data/gyeonggi_processed/step05/rain_recalibrated_2026_v1/weather_ai_scores.csv"
RULES = HERE / "payout_rules.json"
RAW = ("work_rain_mm", "prior_24h_rain_mm", "work_max_wind_mps", "work_rain_minutes",
       "work_strong_wind_minutes", "observed_work_max_1h_rain_mm", "work_max_temp_c",
       "work_mean_humidity_pct", "observed_work_max_apparent_temp_c", "work_heat_minutes_ge31")


def build():
    config = json.loads(RULES.read_text(encoding="utf-8"))
    profiles = load_weights(HERE.parent / "step05/weights.json")
    if digest(HERE.parent / "step05/weights.json") != config["weights_sha256"]:
        raise ValueError("Weights differ from the frozen payout table")
    # The integer rank makes the preference explicit and independent of CSV order.
    best, counts, seen = {}, {}, set()
    with SOURCE.open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            if row["period"] not in ("train", "validation"):
                continue
            if row["comparison_model_id"] != config["comparison_model_id"] or row["algorithm"] != config["algorithm"]:
                raise ValueError("Source model differs from payout model")
            if (row["work_start"], row["work_end"]) != (config["work_start"], config["work_end"]):
                raise ValueError("Different work window")
            key = tuple(row[k] for k in ("station_code", "work_date", "work_start", "work_end", "is_mountain"))
            if key in seen:
                raise ValueError("Duplicate source workday")
            seen.add(key)
            scores = parse_scores(row)
            if any(scores[k] is None for k in COMPONENTS):
                continue
            for profile, groups in profiles.items():
                for group, weights in groups.items():
                    values = {name: calculate_index(scores, name, weights[name])[0] for name in ("R1", "R2")}
                    rule = config["profiles"][profile][group]
                    final_rate = weather_rate(rule, values["R1"], values["R2"])
                    for index in ("R1", "R2"):
                        value = values[index]
                        for stage, threshold in enumerate(rule[index]):
                            # Each row belongs to exactly one index-specific payout tier.
                            if value < threshold or (stage < 2 and value >= rule[index][stage + 1]):
                                continue
                            example_key = (profile, group, index, stage)
                            period_key = (*example_key, row["period"])
                            counts[period_key] = counts.get(period_key, 0) + 1
                            rank = (0 if row["period"] == "validation" else 1, value,
                                    row["work_date"], row["station_code"])
                            if example_key not in best or rank < best[example_key][0]:
                                result = {"weight_profile": profile, "work_group_id": group,
                                          "work_group_name": LABELS[group], "index": index,
                                          "index_stage_rate": (.3, .6, 1)[stage], "threshold": threshold,
                                          "actual_score": value, "period": row["period"],
                                          "work_date": row["work_date"], "station_code": row["station_code"],
                                          "station_name": row["station_name"], **values,
                                          "combined_weather_rate": final_rate,
                                          **{k: row[k] for k in COMPONENTS}, **{k: row[k] for k in RAW}}
                                best[example_key] = rank, result
    if len(best) != 108:
        raise ValueError("Missing example for one of 3 plans x 6 groups x 2 indices x 3 tiers")
    rows = []
    for key, (rank, result) in sorted(best.items()):
        result["validation_tier_days"] = counts.get((*key, "validation"), 0)
        result["training_tier_days"] = counts.get((*key, "train"), 0)
        rows.append(result)
    OUTPUT.mkdir(parents=True, exist_ok=True)
    output = OUTPUT / "weather_tier_examples.csv"
    with output.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    doc = ["# R1·R2 단계별 실제 기상 사례", "",
           "현재 채택안의 사례는 [2안·30%·60%·90% 지급 정리본](adopted_plan2_30_60_90.md)에 있다. 아래는 초기 3개 안과 100% 상한을 사용한 비교 자료다.", "",
           "최신 step06_tail_candidates_v1 지급표의 1·2·3안을 사용한다. 점수를 특정 강수량·기온으로 역산한 표가 아니라 실제 관측 조합의 사례다.", "",
           "각 지수에서 해당 단계의 시작점 이상이며 다음 단계 미만인 사례 중 점수가 가장 낮은 사례를 선택했다. 2024~2025년을 우선하고, 해당 구간에 사례가 없을 때만 2016~2023년으로 대체했다. 점수가 같으면 날짜, 관측소 코드 순이다.", "",
           "- 작업시간: 08:00~17:00(540분). 최고기온과 평균습도는 같은 순간의 관측값이 아니다.",
           "- 최대풍속은 10분 평균풍속의 작업시간 중 최대값이다. 최대순간풍속과 다르다.",
           "- 고온 지속시간은 현재 산식의 체감온도 31°C 이상인 누적 시간이다.",
           "- R1·R2 표의 단계는 해당 지수만 본 단계다. 실제 최종 지급률은 두 지수의 최고 지급률이며, 고용취소 확인도 필요하다.",
           "- 사례 값은 실제 관측 자료에서 선정했다. 실제 작업중단·취소나 임금 손실을 확인한 사례는 아니다.", ""]
    for profile in profiles:
        doc += [f"## R1 — {profile[-1]}안", "", markdown_table(
            ["단계", "작업군", "R1 기준", "사례 R1", "작업 강수 mm", "선행 강수 mm", "최대풍속 m/s", "강수 분", "날짜", "관측소"],
            [(f"{int(rate * 100)}%", LABELS[g], f'{r["threshold"]:.1f}', f'{r["actual_score"]:.4f}',
              r["work_rain_mm"], r["prior_24h_rain_mm"], r["work_max_wind_mps"], r["work_rain_minutes"],
              r["work_date"], r["station_name"])
             for rate in (.3, .6, 1) for g in GROUPS
             for r in rows if r["weight_profile"] == profile and r["work_group_id"] == g
             and r["index"] == "R1" and r["index_stage_rate"] == rate]), ""]
    doc += ["## R2 — 6개 작업군 공통", "",
            "현재 각 안에서 6개 작업군의 R2 가중치와 기준이 같아 선택되는 사례도 동일하다. 아래 표는 노지·시설의 수확·정식·농약 살포 모두에 해당한다.", "",
            markdown_table(["안", "단계", "R2 기준", "사례 R2", "최고기온 °C", "평균습도 %", "최고 체감온도 °C", "체감 31°C 이상 분", "기간", "날짜", "관측소"],
                           [(r["weight_profile"][-1] + "안", f'{int(r["index_stage_rate"] * 100)}%',
                             f'{r["threshold"]:.1f}', f'{r["actual_score"]:.4f}', r["work_max_temp_c"],
                             f'{float(r["work_mean_humidity_pct"]):.1f}', f'{float(r["observed_work_max_apparent_temp_c"]):.2f}',
                             r["work_heat_minutes_ge31"], "학습" if r["period"] == "train" else "적용",
                             r["work_date"], r["station_name"])
                            for r in rows if r["index"] == "R2" and r["work_group_id"] == GROUPS[0]]), "",
            "1·2안의 R2 100% 경계에는 2024~2025년 도달 사례가 없어 학습기간 사례를 표시했다. 이 두 행을 최근 2년의 발동 사례로 해석하지 않는다.", "",
            "원자료: worker/data/gyeonggi_processed/step05/rain_recalibrated_2026_v1/weather_ai_scores.csv. 전체 108개 조합과 R1·R2 점수, 세부 점수, 최종 기상 지급률, 기간별 해당 단계 일수는 weather_tier_examples.csv에 보관했다.", ""]
    doc_path = WORKER / "docs/step06/weather_examples.md"
    doc_path.write_text("\n".join(doc), encoding="utf-8")
    (OUTPUT / "weather_examples_manifest.json").write_text(json.dumps(
        {"source_sha256": digest(SOURCE), "rule_sha256": digest(RULES), "examples": len(rows),
         "selection": "validation_first_then_training; within_index_tier; smallest_score_then_date_then_station",
         "output_sha256": digest(output)}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return {"examples": len(rows), "report": str(doc_path), "data": str(output)}


if __name__ == "__main__":
    print(json.dumps(build(), ensure_ascii=False, indent=2))
