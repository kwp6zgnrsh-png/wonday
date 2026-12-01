"""Recalculate STEP05 S_R from saved restored rainfall using 2016-2023 only."""

import argparse
from collections import Counter, defaultdict
import csv
from datetime import date
import hashlib
import json
import math
from pathlib import Path

from composite_risk_scores import DATA_DIR, INPUT
from step03.weather_component_scores import (
    CalibrationUnavailableError, atomic_write, fit_calibration, rain_score,
)

DEFAULT_OUTPUT = DATA_DIR / "step05" / "rain_recalibrated_v1"
EXTRA = ("S_R_step03", "step05_rain_policy", "step05_rain_status", "step05_rain_calibration_key")


def digest(path):
    result = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def flag(value):
    if value in ("True", "true", "1"):
        return True
    if value in ("False", "false", "0"):
        return False
    raise ValueError(f"Invalid boolean: {value!r}")


def key(row):
    return (row["station_code"], row["work_date"], row["work_start"],
            row["work_end"], flag(row["is_mountain"]))


def rainfall(value):
    if value == "":
        return None
    number = float(value)
    if not math.isfinite(number) or number < 0:
        raise ValueError("Expected finite nonnegative rainfall")
    return number


def prepare(row):
    """Keep model-independent valid rain, including zero and approved restoration."""
    work = rainfall(row["work_rain_mm"])
    prior = rainfall(row["prior_24h_rain_mm"])
    if int(row["work_rain_interval_count"]) != int(row["scheduled_interval_count"]):
        work = None
    if not flag(row["prior_rain_usable"]):
        prior = None
    return dict(station_code=row["station_code"], work_date=row["work_date"],
                work_start=row["work_start"], work_end=row["work_end"],
                work_observation_count=int(row["work_observation_count"]),
                work_rain_mm=work, prior_24h_rain_mm=prior)


def score_rain(features, calibration, full_score):
    if full_score:
        return 100.0, "override"
    parts = []
    for column in ("work_rain_mm", "prior_24h_rain_mm"):
        value = features[column]
        if value is None:
            return None, "missing_rain_input"
        if value == 0:
            parts.append(0.0)
        elif calibration is None:
            return None, "missing_training_calibration"
        else:
            parts.append(rain_score(value, calibration[column]))
    return round(100 * (.7 * parts[0] + .3 * parts[1]), 6), "calculated"


def run(input_path, step03_path, output_dir):
    input_path, step03_path, output_dir = map(lambda p: Path(p).resolve(),
                                            (input_path, step03_path, output_dir))
    if any(output_dir == p or output_dir in p.parents or output_dir.is_relative_to(p.parent)
           for p in (input_path, step03_path)):
        raise ValueError("Output must be separate from STEP03 and ECOD source directories")
    with input_path.open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        columns = reader.fieldnames
        required = {"station_code", "work_date", "work_start", "work_end", "is_mountain",
                    "algorithm", "comparison_model_id", "S_R", "S_W", "S_H", "S_AI1", "S_AI2",
                    "work_rain_mm", "prior_24h_rain_mm", "work_observation_count",
                    "work_rain_interval_count", "scheduled_interval_count", "prior_rain_usable",
                    "prior_rain_policy", "period"}
        if not required.issubset(columns or []):
            raise ValueError("Input lacks restored ECOD rainfall fields")
        if set(EXTRA) & set(columns):
            raise ValueError("Choose original ECOD scores as input")
        rows = list(reader)
    if not rows:
        raise ValueError("Empty ECOD input")
    if {r["algorithm"] for r in rows} != {"ECOD_training_frozen_v1"}:
        raise ValueError("Expected frozen ECOD scores")
    if {r["prior_rain_policy"] for r in rows} != {"official_daily_midnight_only_v1"}:
        raise ValueError("Expected official daily restored rainfall policy")
    if len({r["comparison_model_id"] for r in rows}) != 1:
        raise ValueError("Mixed ECOD models")
    source_sha = digest(input_path)
    metadata = input_path.with_suffix(".metadata.json")
    if metadata.exists() and json.loads(metadata.read_text(encoding="utf-8-sig"))["scores_sha256"] != source_sha:
        raise ValueError("ECOD source checksum mismatch")
    source_keys = [key(r) for r in rows]
    if len(set(source_keys)) != len(rows):
        raise ValueError("Duplicate source workday")
    original = {}
    with step03_path.open(encoding="utf-8-sig", newline="") as stream:
        for row in csv.DictReader(stream):
            k = key(row)
            if k in original:
                raise ValueError("Duplicate STEP03 workday")
            original[k] = {c: row[c] for c in ("S_R", "S_W", "S_H", "rain_full_score")}
    if set(original) != set(source_keys):
        raise ValueError("STEP03 and ECOD workday/settings differ")
    grouped = defaultdict(list)
    prepared = []
    for row, k in zip(rows, source_keys):
        date.fromisoformat(row["work_date"])
        if any(row[c] != original[k][c] for c in ("S_R", "S_W", "S_H")):
            raise ValueError(f"Original STEP03 component mismatch: {k}")
        features = prepare(row)
        prepared.append(features)
        group_key = (k[0], k[2], k[3], k[4])
        grouped[group_key].append(features)
    calibrations = {}
    for group, features in sorted(grouped.items()):
        name = "|".join(map(str, group))
        try:
            calibration = fit_calibration(features, date(2016, 1, 1), date(2023, 12, 31))
            calibrations[name] = {"status": "calculated", "calibration": calibration}
        except CalibrationUnavailableError as error:
            calibrations[name] = {"status": str(error), "calibration": None}
    counts = defaultdict(Counter)
    statuses = Counter()
    for row, features, k in zip(rows, prepared, source_keys):
        name = "|".join(map(str, (k[0], k[2], k[3], k[4])))
        period = ("train" if "2016-01-01" <= k[1] <= "2023-12-31" else
                  "validation" if "2024-01-01" <= k[1] <= "2025-12-31" else
                  "after_validation" if k[1] >= "2026-01-01" else "before_train")
        if row["period"] != period:
            raise ValueError("Source period disagrees with work date")
        count = counts[period]
        count["total"] += 1
        count["r1_before"] += all(row[c] != "" for c in ("S_R", "S_W", "S_AI1"))
        old = row["S_R"]
        sr, status = score_rain(features, calibrations[name]["calibration"],
                                flag(original[k]["rain_full_score"]))
        row.update(S_R="" if sr is None else sr, S_R_step03=old,
                   step05_rain_policy="restored_train_2016_2023_v1", step05_rain_status=status,
                   step05_rain_calibration_key=name)
        count["r1_after"] += all(row[c] != "" for c in ("S_R", "S_W", "S_AI1"))
        count["r2_available"] += all(row[c] != "" for c in ("S_H", "S_AI2"))
        statuses[status] += 1
    output_path = output_dir / "weather_ai_scores.csv"
    def write(stream):
        writer = csv.DictWriter(stream, fieldnames=[*columns, *EXTRA])
        writer.writeheader()
        writer.writerows(rows)
    atomic_write(output_path, write)
    atomic_write(output_dir / "rain_calibrations.json", lambda f: json.dump(
        calibrations, f, ensure_ascii=False, indent=2, allow_nan=False))
    report = dict(policy="restored_train_2016_2023_v1", input=str(input_path),
                  input_sha256=source_sha, step03_input=str(step03_path),
                  step03_sha256=digest(step03_path), output_sha256=digest(output_path),
                  periods={p: dict(c) for p, c in counts.items()}, statuses=dict(statuses),
                  row_count=len(rows), training_start="2016-01-01", training_end="2023-12-31")
    atomic_write(output_dir / "rain_recalibration_report.json", lambda f: json.dump(
        report, f, ensure_ascii=False, indent=2, allow_nan=False))
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, default=INPUT)
    parser.add_argument("--step03", type=Path, default=DATA_DIR / "step03" / "weather_component_scores.csv")
    parser.add_argument("--output-dir", type=Path, default=DEFAULT_OUTPUT)
    args = parser.parse_args()
    try:
        report = run(args.input, args.step03, args.output_dir)
    except (ValueError, KeyError, OSError, csv.Error) as error:
        parser.exit(1, f"Error: {error}\n")
    print(json.dumps(report["periods"], ensure_ascii=False, indent=2))
    print(f"Saved: {args.output_dir.resolve()}")


if __name__ == "__main__":
    main()
