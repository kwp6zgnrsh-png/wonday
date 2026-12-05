"""Run new ten-minute weather -> frozen ECOD -> scheduled daily claim calculations.

No training, API calls, premium refitting, cancellation verification or payments.
"""
import argparse
from collections import Counter, defaultdict
import csv
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta
import json
import math
from pathlib import Path
import sys
from tempfile import TemporaryDirectory

CODE = Path(__file__).resolve().parents[1]
# Existing Step07 commands use their local common module.
sys.path.insert(0, str(CODE))
sys.path.insert(0, str(CODE / "step07"))
from common import digest, read, write_csv
from score_ecod_weather import flag, predict_records, resources
from step03.weather_component_scores import (
    apparent_temperature, collect_features, number, partition_stations, score_features,
)
from step04.prior_rain_reconstruction import apply as reconstruct_prior, load_daily
from step06.payout_rules import evaluate_selected_claim, target_for_reason, SELECTED_POLICY_VERSION

VERSION = "raw-weather-frozen-ecod-reason-selected-v2"
STEP = timedelta(minutes=10)
RAW_COLUMNS = {
    "station_code": "station_code", "날짜": "observed_at",
    "기온( ℃ )": "temperature_c", "습도( % )": "humidity_pct",
    "풍속( m/s )": "wind_mps", "강수량( mm )": "daily_cumulative_rain_mm",
}
CLEAN_COLUMNS = ["station_code", "observed_at", "temperature_c", "humidity_pct",
                 "wind_mps", "rain_10min_mm", "gust_mps", "daily_cumulative_rain_mm"]
SCHEDULE_COLUMNS = {"contract_id", "station_code", "work_date", "work_group", "daily_wage", "cancellation_reason"}


def timestamp(text):
    text = text.strip()
    if text.endswith(" 24:00"):
        stamp = datetime.combine(date.fromisoformat(text[:-6]), time()) + timedelta(days=1)
    else:
        stamp = datetime.fromisoformat(text)
    if stamp.tzinfo is not None or stamp.second or stamp.microsecond or stamp.minute % 10:
        raise ValueError("observed_at must be a naive KST ten-minute interval end")
    return stamp


def measurement(text, minimum=None, maximum=None):
    # STEP01 treats malformed/out-of-range sensor values as missing, not zero.
    try:
        return number("" if text is None else str(text), minimum=minimum, maximum=maximum)
    except ValueError:
        return None


def load_schedule(path, loaded):
    rows = read(path)
    if not rows or not SCHEDULE_COLUMNS.issubset(rows[0]):
        raise ValueError("Schedule requires " + ", ".join(sorted(SCHEDULE_COLUMNS)))
    seen = set()
    for row in rows:
        for key in ("contract_id", "station_code", "work_group"):
            row[key] = row[key].strip()
            if not row[key]:
                raise ValueError("Empty schedule " + key)
        row["work_date"] = date.fromisoformat(row["work_date"].strip()).isoformat()
        key = row["contract_id"], row["work_date"]
        if key in seen:
            raise ValueError("Only one work group/station per contract/day is supported: " + str(key))
        seen.add(key)
        if row["work_group"] not in loaded["policy"]["work_groups"]:
            raise ValueError("Unknown work group: " + row["work_group"])
        wage = float(row["daily_wage"])
        if not math.isfinite(wage) or wage <= 0:
            raise ValueError("daily_wage must be positive and finite")
        row["daily_wage"] = wage
        row["cancellation_confirmed"] = flag(row.get("cancellation_confirmed", "unknown"))
        row['target_index'] = target_for_reason(row['cancellation_reason'])
        if row.get("work_start", "08:00") != "08:00" or row.get("work_end", "17:00") != "17:00":
            raise ValueError("Current frozen model requires 08:00-17:00")
        if flag(row.get("is_mountain", "false")) is not False:
            raise ValueError("This frozen pipeline supports the non-mountain reference only")
    return sorted(rows, key=lambda r: (r["contract_id"], r["work_date"]))


def normalize(paths, output, input_format, stations, target_indices=None):
    """Normalize headers only; preserve cumulative readings for conservative recovery."""
    counts = Counter()
    with output.open("w", encoding="utf-8", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=CLEAN_COLUMNS)
        writer.writeheader()
        for path in paths:
            with path.open(encoding="utf-8-sig", newline="") as source:
                reader = csv.DictReader(source)
                required = set(RAW_COLUMNS) if input_format == "rda" else set(CLEAN_COLUMNS[:6])
                if target_indices is not None:
                    required_clean = {'station_code', 'observed_at'}
                    if 'R1' in target_indices: required_clean.update(['wind_mps', 'daily_cumulative_rain_mm' if input_format == 'rda' else 'rain_10min_mm'])
                    if 'R2' in target_indices: required_clean.update(['temperature_c','humidity_pct'])
                    required = {k for k,v in RAW_COLUMNS.items() if v in required_clean} if input_format == 'rda' else required_clean
                if not required.issubset(reader.fieldnames or []):
                    raise ValueError(f"{path}: missing weather columns: {sorted(required - set(reader.fieldnames or []))}")
                for line, source_row in enumerate(reader, 2):
                    counts["input_rows"] += 1
                    if None in source_row or any(v is None for v in source_row.values()):
                        raise ValueError(f"{path}:{line}: wrong column count")
                    if source_row["station_code"].strip() not in stations:
                        continue
                    row = ({dest: source_row.get(src) for src, dest in RAW_COLUMNS.items()}
                           if input_format == "rda" else dict(source_row))
                    row["station_code"] = row["station_code"].strip()
                    try:
                        row["observed_at"] = timestamp(row["observed_at"]).isoformat(sep=" ")
                    except ValueError as exc:
                        raise ValueError(f"{path}:{line}: {exc}") from exc
                    for key in CLEAN_COLUMNS[2:]:
                        value = measurement(row.get(key), 0 if key != "temperature_c" else None,
                                            100 if key == "humidity_pct" else None)
                        if value is None:
                            counts["missing_" + key] += 1
                        row[key] = value
                    writer.writerow({key: row[key] for key in CLEAN_COLUMNS})
                    counts["selected_rows"] += 1
    return dict(counts)


@dataclass(frozen=True)
class Observation:
    rain: float | None
    wind: float | None
    gust: float | None
    apparent_temperature: float | None
    temperature: float | None
    humidity: float | None
    cumulative: float | None


def load_points(path, station, input_format, daily):
    return points_from_rows(read(path), station, input_format, daily)


def points_from_rows(observations, station, input_format, daily):
    """Shared CSV/message conversion; callers validate their own input contract."""
    rows = {}
    for row in observations:
        stamp = timestamp(row["observed_at"])
        values = tuple(measurement(row.get(k), 0 if k != "temperature_c" else None,
                                   100 if k == "humidity_pct" else None) for k in CLEAN_COLUMNS[2:])
        if stamp in rows and rows[stamp] != values:
            raise ValueError(f"Conflicting duplicate weather: {station} {stamp}")
        rows[stamp] = values
    points = {}
    cumulative = {stamp: v[-1] for stamp, v in rows.items()}

    def counter(stamp):
        value = cumulative.get(stamp)
        if stamp.time() == time():
            record = daily.get((station, (stamp.date() - timedelta(days=1)).isoformat()), {})
            if record.get("status") == "valid" and record.get("value") is not None:
                return record["value"]
            # A midnight zero may be the reset, not the previous day's total.
            return value if value is not None and value > 0 else None
        return value

    for stamp, (temperature, humidity, wind, rain, gust, cum) in sorted(rows.items()):
        if input_format == "rda":
            current, previous = counter(stamp), counter(stamp - STEP)
            rain = (cum if stamp.time() == time(0, 10) else
                    current - previous if current is not None and previous is not None else None)
            rain = round(rain, 3) if rain is not None and rain >= 0 else None
        points[stamp] = Observation(rain, wind, gust, apparent_temperature(temperature, humidity),
                                    temperature, humidity, cum)
    return points


def prepare_features(points, station, day, loaded, daily):
    features = collect_features(points, day, station)
    start = datetime.combine(day, time(8))
    shift = [points.get(start + (i + 1) * STEP) for i in range(54)]
    rain = [p.rain for p in shift if p and p.rain is not None]
    prior = [points.get(start - i * STEP) for i in range(144)]
    prior_rain = [p.rain for p in prior if p and p.rain is not None]
    # Match STEP04's original summation order exactly. Tiny float differences at
    # a frozen ECDF tie can change an anomaly percentile, even with the same mm.
    features["work_rain_mm"] = sum(rain) if len(rain) == 54 else None
    features["prior_24h_rain_mm"] = sum(prior_rain) if len(prior_rain) == 144 else None
    temperatures = [p.temperature for p in shift if p and p.temperature is not None]
    humidity = [p.humidity for p in shift if p and p.humidity is not None]
    # Preserve the original reconstruction evidence and observation counts.
    if daily:
        reconstruct_prior(features, points, daily)
    cal = loaded["calibrations"].get(station, {"train_start": "2016-01-01", "train_end": "2023-12-31"})
    physical = score_features(features, cal)
    result = dict(physical)
    result.update(
        work_rain_minutes=10 * sum(p.rain > 0 for p in shift if p and p.rain is not None)
            if features["work_rain_interval_count"] == 54 else None,
        work_max_mean_wind_mps=features["work_max_wind_mps"] if features["work_wind_interval_count"] == 54 else None,
        work_max_temperature_c=max(temperatures) if len(temperatures) == 54 else None,
        work_mean_humidity_pct=sum(humidity) / 54 if len(humidity) == 54 else None,
        S_W=round(physical["S_W"], 6) if physical["S_W"] is not None else None,
        S_H=round(physical["S_H"], 6) if physical["S_H"] is not None else None,
    )
    # Observed duration is not a complete-model feature unless all intervals exist.
    for field, count in (("work_rain_minutes", "work_rain_interval_count"),
                         ("work_strong_wind_minutes", "work_wind_interval_count"),
                         ("work_heat_minutes_ge31", "work_heat_interval_count")):
        if features[count] != 54:
            result[field] = None
    for name, model in loaded["models"].items():
        missing = [key for key in model["columns"] if result.get(key) is None]
        hold = features.get("ai1_policy_exclusion", "") if name == "AI1" else ""
        if name == "AI1" and station == "487915A001":
            hold = "station_excluded_wind_unavailable"
        result[name + "_model_eligible"] = not missing and not hold
        result[name + "_hold_reason"] = hold or "|".join(missing)
    return result


def union_csv(path, rows):
    keys = list(dict.fromkeys(key for row in rows for key in row))
    write_csv(path, [{key: row.get(key) for key in keys} for row in rows])


def run(weather_paths, schedule_path, output_dir, input_format="rda", official_daily=None):
    weather_paths = [Path(path).resolve() for path in weather_paths]
    schedule_path, output_dir = Path(schedule_path).resolve(), Path(output_dir).resolve()
    if output_dir.exists():
        raise ValueError("Choose a new output directory; existing runs are never overwritten")
    if not weather_paths or input_format not in ("rda", "clean"):
        raise ValueError("Provide weather files and input format rda or clean")
    loaded = resources()
    schedule = load_schedule(schedule_path, loaded)
    targets = defaultdict(set)
    for row in schedule:
        targets[row["station_code"]].add(date.fromisoformat(row["work_date"]))
    daily = load_daily(official_daily) if official_daily else {}
    features, predictions = [], []
    output_dir.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(prefix="weather_pipeline_", dir=output_dir.parent) as folder:
        stage = Path(folder)
        counts = normalize(weather_paths, stage / "normalized.csv", input_format, set(targets), {r['target_index'] for r in schedule})
        if counts.get("selected_rows"):
            partitions = partition_stations(stage / "normalized.csv", stage)
        else:
            partitions = {}
        # Missing stations still generate scheduled pending days, never silently disappear.
        clean_path = stage / "weather_clean.csv"
        with clean_path.open("w", encoding="utf-8-sig", newline="") as stream:
            writer = csv.DictWriter(stream, fieldnames=CLEAN_COLUMNS)
            writer.writeheader()
            for station, dates in sorted(targets.items()):
                points = load_points(partitions[station][0], station, input_format, daily) if station in partitions else {}
                for stamp, point in points.items():
                    writer.writerow(dict(zip(CLEAN_COLUMNS, [station, stamp.isoformat(sep=" "), point.temperature,
                        point.humidity, point.wind, point.rain, point.gust, point.cumulative])))
                features.extend(prepare_features(points, station, day, loaded, daily) for day in sorted(dates))
        lookup = {(r["station_code"], r["work_date"]): r for r in features}
        # Batch by work group/wage so ECOD references load once, with no per-query fit.
        batches = defaultdict(list)
        for row in schedule:
            batches[(row["work_group"], row["daily_wage"], row['cancellation_reason'])].append(row)
        for (group, wage, reason), contracts in batches.items():
            unique = {(r["station_code"], r["work_date"]) for r in contracts}
            calculated = predict_records([lookup[key] for key in sorted(unique)], group, wage, loaded=loaded, cancellation_reason=reason)
            by_day = {(r["station_code"], r["work_date"]): r for r in calculated}
            for contract in contracts:
                pred = dict(by_day[(contract["station_code"], contract["work_date"])])
                target = contract['target_index']
                claim = evaluate_selected_claim(loaded["policy"]["work_groups"][group], target, pred[target],
                                       contract["cancellation_confirmed"], wage)
                pred.update(contract_id=contract["contract_id"], daily_wage=wage,
                    cancellation_confirmed=contract["cancellation_confirmed"],
                    claim_status=claim["status"], claim_reason=claim["reason"],
                    claim_rate=claim["rate"], claim_amount_krw=claim["amount_krw"])
                rate = pred["potential_weather_rate"]
                # Reuse the payout rounding rules, independently of cancellation evidence.
                potential = evaluate_selected_claim(loaded["policy"]["work_groups"][group], target, pred[target], True, wage)
                pred["potential_weather_amount_krw"] = potential["amount_krw"] if rate is not None else None
                predictions.append(pred)
        predictions.sort(key=lambda r: (r["contract_id"], r["work_date"]))
        totals = []
        by_contract = defaultdict(list)
        for pred in predictions:
            by_contract[pred["contract_id"]].append(pred)
        for contract_id, rows in sorted(by_contract.items()):
            potential_missing = sum(r["potential_weather_amount_krw"] is None for r in rows)
            pending = sum(r["claim_status"] == "pending" for r in rows)
            totals.append(dict(contract_id=contract_id, scheduled_workdays=len(rows),
                work_groups="|".join(sorted({r["work_group"] for r in rows})), pending_days=pending,
                missing_weather_days=potential_missing,
                known_claim_subtotal_krw=sum(r["claim_amount_krw"] or 0 for r in rows),
                claim_total_krw=None if pending else sum(r["claim_amount_krw"] for r in rows),
                known_potential_subtotal_krw=sum(r["potential_weather_amount_krw"] or 0 for r in rows),
                potential_weather_total_krw=None if potential_missing else sum(r["potential_weather_amount_krw"] for r in rows)))
        union_csv(stage / "weather_features.csv", features)
        union_csv(stage / "predictions.csv", predictions)
        union_csv(stage / "contract_totals.csv", totals)
        names = ["weather_clean.csv", "weather_features.csv", "predictions.csv", "contract_totals.csv"]
        manifest = dict(pipeline_version=VERSION, algorithm=loaded["manifest"]["algorithm"],
            decision_policy_version=SELECTED_POLICY_VERSION, decision_policy_sha256=loaded['decision_policy_sha256'],
            model_manifest_sha256=loaded["model_manifest_sha256"], rule_version=loaded["policy"]["rule_version"],
            policy_sha256=digest(CODE / "step06/shared_payout_rules.json"),
            weights_sha256=digest(CODE / "step05/weights.json"),
            code_sha256={str(p.relative_to(CODE)): digest(p) for p in [Path(__file__),
                CODE / "step03/weather_component_scores.py", CODE / "step04/prior_rain_reconstruction.py",
                CODE / "step07/score_ecod_weather.py", CODE / "step07/ecod_inference.py",
                CODE / "step07/common.py", CODE / "step06/payout_rules.py"]},
            input_format=input_format, inputs=[dict(file=p.name, sha256=digest(p)) for p in weather_paths],
            schedule_sha256=digest(schedule_path), official_daily_sha256=digest(official_daily) if official_daily else None,
            input_quality=counts, scheduled_rows=len(schedule), weather_days=len(features),
            claim_status_counts=dict(Counter(r["claim_status"] for r in predictions)),
            output_sha256={name: digest(stage / name) for name in names},
            scope="Frozen inference only; no retraining, premium quote, cancellation verification or payment.")
        (stage / "run_manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        output_dir.mkdir(exist_ok=False)
        for name in names + ["run_manifest.json"]:
            (stage / name).replace(output_dir / name)
    return manifest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--weather", type=Path, action="append", required=True, help="Repeat for multiple input CSVs")
    parser.add_argument("--input-format", choices=["rda", "clean"], default="rda")
    parser.add_argument("--schedule", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    parser.add_argument("--official-daily", type=Path)
    args = parser.parse_args()
    result = run(args.weather, args.schedule, args.output_dir, args.input_format, args.official_daily)
    print(json.dumps({key: result[key] for key in ["pipeline_version", "scheduled_rows", "claim_status_counts"]}))


if __name__ == "__main__":
    main()
