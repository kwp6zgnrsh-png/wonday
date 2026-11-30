"""Apply additional official daily records to 2026 and infer with saved ECOD models."""

import argparse
from collections import Counter, defaultdict
import csv
from datetime import date, datetime, timedelta
import json
import math
from pathlib import Path
import sys
from tempfile import TemporaryDirectory

from composite_risk_scores import DATA_DIR, INPUT
from recalibrate_rain import digest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "step04_comparison"))
from compare_models import load, score_rows
from common import AI_FEATURES, boolean, feature_contract, write_json, write_rows
from prior_rain_reconstruction import load_daily
from weather_ai_features import aggregate, load_points

OUTPUT = DATA_DIR / "step05" / "2026_completed"


def same_number(left, right):
    if left in (None, "") or right in (None, ""):
        return left in (None, "") and right in (None, "")
    return math.isclose(float(left), float(right), rel_tol=1e-12, abs_tol=1e-12)


def complete(official_path, output_dir):
    output_dir = Path(output_dir).resolve()
    if not output_dir.is_relative_to((DATA_DIR / "step05").resolve()):
        raise ValueError("Use a separate STEP05 output directory")
    if output_dir == INPUT.parent.resolve():
        raise ValueError("Output conflicts with saved ECOD source")
    if Path(official_path).resolve() == output_dir / "weather_ai_scores.csv":
        raise ValueError("Output conflicts with official daily input")
    source_hash = digest(INPUT)
    metadata = json.loads(INPUT.with_suffix(".metadata.json").read_text(encoding="utf-8-sig"))
    if source_hash != metadata["scores_sha256"]:
        raise ValueError("Saved ECOD source checksum mismatch")
    models, manifest = load(INPUT.parent)
    model_path = INPUT.parent / "model_metadata.json"
    if digest(model_path) != metadata["models_metadata_sha256"] or manifest["algorithm"] != "ecod":
        raise ValueError("Saved ECOD model metadata mismatch")
    with INPUT.open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        columns = reader.fieldnames
        rows = list(reader)
    if feature_contract(rows) != manifest["feature_contract"]:
        raise ValueError("Input work settings differ from ECOD model")
    if {r["comparison_model_id"] for r in rows} != {manifest["model_id"]}:
        raise ValueError("Source model ID differs from loaded models")
    targets = defaultdict(list)
    for row in rows:
        if row["work_date"].startswith("2026-"):
            if row["period"] != "after_validation":
                raise ValueError("2026 rows must be inference-only")
            targets[row["station_code"]].append(row)
    if not targets:
        raise ValueError("No 2026 workdays")
    daily = load_daily(official_path)
    days = [row["work_date"] for part in targets.values() for row in part]
    first_day = (date.fromisoformat(min(days)) - timedelta(days=1)).isoformat()
    last_day = max(days)
    results = {}
    clean_path = DATA_DIR / "weather_clean.csv"
    print("Reading 2026 observations and the preceding boundary day", flush=True)
    with TemporaryDirectory(prefix="wonday_2026_") as tmp:
        paths = {station: Path(tmp) / f"{station}.csv" for station in targets}
        streams = {}
        try:
            with clean_path.open(encoding="utf-8-sig", newline="") as stream:
                reader = csv.DictReader(stream)
                writers = {}
                for station, path in paths.items():
                    streams[station] = path.open("w", encoding="utf-8-sig", newline="")
                    writers[station] = csv.DictWriter(streams[station], fieldnames=reader.fieldnames)
                    writers[station].writeheader()
                for row in reader:
                    if row["station_code"] in writers and first_day <= row["observed_at"][:10] <= last_day:
                        writers[row["station_code"]].writerow(row)
        finally:
            for stream in streams.values():
                stream.close()
        unchanged_features = [k for columns_ in AI_FEATURES.values() for k in columns_
                              if k != "prior_24h_rain_mm"]
        for station, station_rows in sorted(targets.items()):
            points = load_points(paths[station], require_cumulative=True)
            fresh = [aggregate(points, row, daily) for row in station_rows]
            for old, new in zip(station_rows, fresh):
                if not all(same_number(old[k], new[k]) for k in unchanged_features):
                    raise ValueError(f"Non-prior feature changed: {station}/{old['work_date']}")
            scored = score_rows(fresh, models, manifest)
            for old, new in zip(station_rows, scored):
                if not same_number(old["S_AI2"], new["S_AI2"]):
                    raise ValueError("Heat anomaly changed during rainfall-only extension")
                results[station, old["work_date"]] = new
            print(f"{station}: AI1 {sum(boolean(r['ai1_eligible']) for r in scored)}/{len(scored)}", flush=True)
    output = []
    for row in rows:
        replacement = results.get((row["station_code"], row["work_date"]))
        output.append(row if replacement is None else replacement)
    output_path = output_dir / "weather_ai_scores.csv"
    write_rows(output_path, output, columns)
    write_json(output_path.with_suffix(".metadata.json"), dict(
        scores_sha256=digest(output_path), row_count=len(output),
        models_metadata_sha256=digest(model_path), source_scores_sha256=source_hash,
        official_daily_sha256=digest(official_path),
        inference_period="2026", model_id=manifest["model_id"]))
    summary = Counter()
    for row in output:
        if row["work_date"].startswith("2026-"):
            summary["total"] += 1
            summary["ai1_available"] += row["S_AI1"] not in (None, "")
            summary["ai2_available"] += row["S_AI2"] not in (None, "")
            summary[str(row["prior_rain_status"])] += 1
    write_json(output_dir / "inference_report.json", dict(
        source_scores=str(INPUT.resolve()), output_scores=str(output_path),
        official_daily=str(Path(official_path).resolve()), model_id=manifest["model_id"],
        created_at=datetime.now().isoformat(), summary=dict(summary),
        updated_rows=len(results), training_rows_updated=0))
    if digest(INPUT) != source_hash:
        raise ValueError("Original ECOD input changed during processing")
    return dict(summary)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--official-daily", type=Path,
                        default=OUTPUT / "official_daily_rainfall_extended_2026.csv")
    parser.add_argument("--output-dir", type=Path, default=OUTPUT)
    args = parser.parse_args()
    print(json.dumps(complete(args.official_daily, args.output_dir), ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
