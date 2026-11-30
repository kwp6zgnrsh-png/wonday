"""Apply three experimental weight tables to saved frozen-ECOD component scores."""

import argparse
from collections import Counter
import csv
from datetime import date
import json
import math
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from step03.weather_component_scores import atomic_write, parse_clock

DATA_DIR = HERE.parents[1] / "data" / "gyeonggi_processed"
INPUT = DATA_DIR / "step04_ecod" / "weather_ai_scores.csv"
OUTPUT = DATA_DIR / "step05" / "composite_risk_scores.csv"
FEATURES = {"R1": ("S_R", "S_W", "S_AI1"), "R2": ("S_H", "S_AI2")}
GROUPS = (
    "OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
    "FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING",
)
CONTEXT = ("station_code", "station_name", "work_date", "work_start", "work_end",
           "is_mountain", "period", "comparison_model_id")
COMPONENTS = ("S_R", "S_W", "S_H", "S_AI1", "S_AI2")
WEIGHT_COLUMNS = ("w_R", "w_W", "w_AI1", "w_H", "w_AI2")
COLUMNS = (*CONTEXT, "algorithm", "weight_profile", "work_group_id", "weight_status",
           *COMPONENTS, *WEIGHT_COLUMNS, "R1", "R1_status", "R1_missing_inputs",
           "R2", "R2_status", "R2_missing_inputs")


def load_weights(path):
    data = json.loads(Path(path).read_text(encoding="utf-8-sig"))
    if data.get("schema_version") != 1 or data.get("status") != "experimental":
        raise ValueError("Expected experimental weight table schema_version=1")
    profiles = data["profiles"]
    if set(profiles) != {"plan1", "plan2", "plan3"}:
        raise ValueError("Weight table must contain plan1, plan2 and plan3")
    for profile, groups in profiles.items():
        if set(groups) != set(GROUPS):
            raise ValueError(f"{profile}: expected all six work groups")
        for group, indices in groups.items():
            if set(indices) != set(FEATURES):
                raise ValueError(f"{profile}/{group}: expected R1 and R2")
            for index, features in FEATURES.items():
                weights = indices[index]
                if set(weights) != set(features):
                    raise ValueError(f"{profile}/{group}/{index}: incorrect score columns")
                if any(type(w) not in (int, float) or not math.isfinite(w) or not 0 <= w <= 1
                       for w in weights.values()) or not math.isclose(
                           math.fsum(weights.values()), 1.0, abs_tol=1e-12, rel_tol=0):
                    raise ValueError(f"{profile}/{group}/{index}: weights must sum to 1")
    return profiles


def parse_scores(row):
    scores = {}
    for name in COMPONENTS:
        value = row[name]
        if value is None or value == "":
            scores[name] = None
            continue
        score = float(value)
        if not math.isfinite(score) or not 0 <= score <= 100:
            raise ValueError(f"{name}: expected finite score between 0 and 100")
        scores[name] = score
    return scores


def calculate_index(scores, index, weights):
    """Return independent status for one index. Observed zero is a valid score."""
    missing = [name for name in FEATURES[index] if scores[name] is None]
    if missing:
        return None, "missing_inputs", "|".join(missing)
    score = math.fsum(scores[name] * weights[name] for name in FEATURES[index])
    return round(score, 6), "calculated", ""


def calculate_rows(row, profiles, groups=GROUPS):
    """Yield hypothetical work-group scenarios for one saved station/workday row."""
    scores = parse_scores(row)
    for profile, table in profiles.items():
        for group in groups:
            weights = table[group]
            result = {name: row[name] for name in CONTEXT}
            result.update(algorithm=row["algorithm"], weight_profile=profile,
                          work_group_id=group, weight_status="experimental", **scores)
            result.update(zip(WEIGHT_COLUMNS, [weights["R1"][name] for name in FEATURES["R1"]]
                              + [weights["R2"][name] for name in FEATURES["R2"]]))
            for index in FEATURES:
                score, status, missing = calculate_index(scores, index, weights[index])
                result.update({index: score, index + "_status": status,
                               index + "_missing_inputs": missing})
            yield result


def run(input_path, output_path, weights_path, groups=GROUPS, period=None):
    input_path, output_path = Path(input_path).resolve(), Path(output_path).resolve()
    weights_path = Path(weights_path).resolve()
    if output_path in {input_path, weights_path}:
        raise ValueError("Output path conflicts with an input file")
    if output_path.is_relative_to(input_path.parent):
        raise ValueError("Choose an output outside the source score directory")
    if not groups or len(set(groups)) != len(groups) or not set(groups) <= set(GROUPS):
        raise ValueError("Select distinct supported work groups")
    profiles = load_weights(weights_path)
    summary = Counter()
    seen = set()
    model_ids = set()

    def write(stream):
        writer = csv.DictWriter(stream, fieldnames=COLUMNS)
        writer.writeheader()
        with input_path.open(encoding="utf-8-sig", newline="") as source:
            reader = csv.DictReader(source)
            required = {*CONTEXT, *COMPONENTS, "algorithm"}
            if not required.issubset(reader.fieldnames or []):
                raise ValueError(f"Missing input columns: {sorted(required - set(reader.fieldnames or []))}")
            for row in reader:
                if row["algorithm"] != "ECOD_training_frozen_v1":
                    raise ValueError("Input must contain frozen ECOD scores")
                if not row["station_code"] or not row["comparison_model_id"]:
                    raise ValueError("Station code and ECOD model ID are required")
                date.fromisoformat(row["work_date"])
                if parse_clock(row["work_start"]) >= parse_clock(row["work_end"]):
                    raise ValueError("Invalid work time window")
                if row["is_mountain"] not in ("True", "False", "true", "false", "0", "1"):
                    raise ValueError("Invalid is_mountain")
                key = tuple(row[name] for name in
                            ("station_code", "work_date", "work_start", "work_end", "is_mountain"))
                if key in seen:
                    raise ValueError(f"Duplicate weather workday: {key}")
                seen.add(key)
                model_ids.add(row["comparison_model_id"])
                if len(model_ids) > 1:
                    raise ValueError("Input mixes ECOD model versions")
                if period and row["period"] != period:
                    continue
                summary["input_rows"] += 1
                for result in calculate_rows(row, profiles, groups):
                    writer.writerow(result)
                    summary["output_rows"] += 1
                    for index in FEATURES:
                        summary[index + "_" + result[index + "_status"]] += 1
        if not summary["input_rows"]:
            raise ValueError("No matching source rows")

    atomic_write(output_path, write)
    return dict(summary)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, default=INPUT, help="Saved ECOD weather_ai_scores.csv")
    parser.add_argument("--output", type=Path, default=OUTPUT)
    parser.add_argument("--weights", type=Path, default=HERE / "weights.json")
    parser.add_argument("--work-group", action="append", choices=GROUPS,
                        help="Repeat to select groups. Default: all six")
    parser.add_argument("--period", choices=("train", "validation", "after_validation", "before_train"))
    args = parser.parse_args()
    try:
        summary = run(args.input, args.output, args.weights, args.work_group or GROUPS, args.period)
    except (ValueError, KeyError, OSError, csv.Error) as error:
        parser.exit(1, f"Error: {error}\n")
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    print(f"Saved: {args.output.resolve()}")
    print("Each row is an experimental weather/work-group/weight scenario. Missing scores remain blank.")


if __name__ == "__main__":
    main()
