import csv
from datetime import datetime, timedelta
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from run_weather_pipeline import (
    RAW_COLUMNS, resources, run, read, predict_records,
)

STATION = "486803A001"
DAY = "2026-07-15"


def write(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def fixture(folder, *, rain=0.0, reset=False, omit=None, reason='HEAT'):
    """Independent counter fixture: each complete day has 144 equal increments."""
    raw, clean = [], []
    start = datetime(2026, 7, 14, 8)
    for i in range(199):  # previous 08:00 through target 17:00 inclusive
        stamp = start + i * timedelta(minutes=10)
        cumulative = rain * (stamp.hour * 6 + stamp.minute // 10)
        if stamp.hour == stamp.minute == 0 and not reset:
            cumulative = rain * 144
        hot = stamp.date().isoformat() == DAY
        row = dict(station_code=STATION, observed_at=stamp.isoformat(sep=" "),
                   temperature_c=40 if hot else 25, humidity_pct=70, wind_mps=1,
                   rain_10min_mm=rain, gust_mps="", daily_cumulative_rain_mm=cumulative)
        if stamp != omit:
            clean.append(row)
            raw.append({source: row[dest] for source, dest in RAW_COLUMNS.items()})
    write(folder / "weather.csv", raw)
    write(folder / "clean.csv", clean)
    write(folder / "schedule.csv", [dict(contract_id="demo", station_code=STATION,
        work_date=DAY, work_group="OPEN_FIELD_HARVEST", daily_wage=142300,
        cancellation_confirmed="true", cancellation_reason=reason)])
    return raw, clean


class WeatherPipelineTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.loaded = resources()

    def test_raw_and_clean_paths_match_known_full_day_features_and_frozen_inference(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            fixture(root, rain=0.1)
            run([root / "weather.csv"], root / "schedule.csv", root / "raw")
            run([root / "clean.csv"], root / "schedule.csv", root / "clean", "clean")
            feature = read(root / "raw/weather_features.csv")[0]
            self.assertAlmostEqual(float(feature["work_rain_mm"]), 5.4)
            self.assertAlmostEqual(float(feature["prior_24h_rain_mm"]), 14.4)
            self.assertEqual(float(feature["work_heat_minutes_ge31"]), 540)
            self.assertEqual(float(feature["S_W"]), 3.75)
            self.assertEqual(float(feature["S_H"]), 100)
            # Independently prepared full-day query, bypassing pipeline aggregation.
            manual = dict(station_code=STATION, work_date=DAY, work_start="08:00", work_end="17:00",
                S_W=3.75, S_H=100, rain_full_score=False,
                work_rain_mm=sum([0.1] * 54), prior_24h_rain_mm=sum([0.1] * 144),
                work_max_mean_wind_mps=1, work_rain_minutes=540, work_strong_wind_minutes=0,
                work_max_temperature_c=40, work_mean_humidity_pct=70, work_heat_minutes_ge31=540,
                AI1_model_eligible=True, AI2_model_eligible=True)
            expected = predict_records([manual], "OPEN_FIELD_HARVEST", cancellation=True, cancellation_reason='HEAT')[0]
            a = read(root / "raw/predictions.csv")[0]
            b = read(root / "clean/predictions.csv")[0]
            for key in ("S_H", "S_AI2", "R2", "claim_amount_krw"):
                self.assertAlmostEqual(float(a[key]), float(expected[key]), places=6, msg=key)
                self.assertAlmostEqual(float(a[key]), float(b[key]), places=6, msg=key)
            for key in ['R1','S_AI1','S_R','S_W']:
                self.assertEqual(a[key], '')

    def test_ai_aggregation_matches_existing_step04_exactly_including_float_ties(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            fixture(root, rain=0.1)
            run([root / "clean.csv"], root / "schedule.csv", root / "out", "clean")
            code = Path(__file__).resolve().parents[1]
            script = """
import json,sys
from pathlib import Path
sys.path.insert(0,str(Path(sys.argv[1])/'step04'))
from weather_ai_features import load_points,aggregate
target=dict(station_code=sys.argv[3],work_date=sys.argv[4],work_start='08:00',
            work_end='17:00',is_mountain='false',period='after_validation')
print(json.dumps(aggregate(load_points(sys.argv[2]),target)))
"""
            result = subprocess.run([sys.executable, "-c", script, str(code), str(root / "clean.csv"),
                                     STATION, DAY], capture_output=True, text=True, check=True)
            expected = json.loads(result.stdout)
            actual = read(root / "out/weather_features.csv")[0]
            aliases = {"work_max_mean_wind_mps": "work_max_wind_mps",
                       "work_max_temperature_c": "work_max_temp_c"}
            for model in self.loaded["models"].values():
                for field in model["columns"]:
                    self.assertEqual(float(actual[field]), expected[aliases.get(field, field)], field)

    def test_midnight_zero_is_missing_without_official_total_and_recovered_with_evidence(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            fixture(root, rain=0.1, reset=True, reason='RAIN_WIND')
            run([root / "weather.csv"], root / "schedule.csv", root / "held")
            a = read(root / "held/predictions.csv")[0]
            self.assertEqual(a["claim_reason"], "missing_weather")
            write(root / "daily.csv", [dict(station_code=STATION, observation_date="2026-07-14",
                daily_rain_mm=14.4, data_status="valid")])
            run([root / "weather.csv"], root / "schedule.csv", root / "recovered",
                official_daily=root / "daily.csv")
            feature = read(root / "recovered/weather_features.csv")[0]
            self.assertAlmostEqual(float(feature["prior_24h_rain_mm"]), 14.4)
            self.assertEqual(feature["AI1_model_eligible"], "True")
            self.assertNotEqual(read(root / "recovered/predictions.csv")[0]["claim_status"], "pending")

    def test_other_missing_interval_is_not_imputed_by_daily_total(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            fixture(root, rain=0.1, reset=True, omit=datetime(2026, 7, 14, 10), reason='RAIN_WIND')
            write(root / "daily.csv", [dict(station_code=STATION, observation_date="2026-07-14",
                daily_rain_mm=14.4, data_status="valid")])
            run([root / "weather.csv"], root / "schedule.csv", root / "out", official_daily=root / "daily.csv")
            pred = read(root / "out/predictions.csv")[0]
            self.assertEqual(pred["claim_reason"], "missing_weather")
            self.assertEqual(read(root / "out/contract_totals.csv")[0]["claim_total_krw"], "")

    def test_six_groups_and_different_contract_confirmation_are_kept_separate(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            fixture(root)
            contracts = [dict(contract_id=f"contract-{i}", station_code=STATION, work_date=DAY,
                work_group=group, daily_wage=142300, cancellation_confirmed="true", cancellation_reason='HEAT')
                for i, group in enumerate(self.loaded["policy"]["work_groups"])]
            contracts.extend([dict(contracts[0], contract_id="unknown", cancellation_confirmed="unknown"),
                              dict(contracts[0], contract_id="no-cancel", cancellation_confirmed="false")])
            write(root / "schedule.csv", contracts)
            manifest = run([root / "clean.csv"], root / "schedule.csv", root / "out", "clean")
            rows = {r["contract_id"]: r for r in read(root / "out/predictions.csv")}
            self.assertEqual(len(rows), 8)
            self.assertEqual(manifest["weather_days"], 1)
            self.assertEqual(rows["unknown"]["claim_status"], "pending")
            self.assertEqual(rows["no-cancel"]["claim_amount_krw"], "0")
            self.assertEqual({r["work_group"] for r in rows.values()}, set(self.loaded["weights"]))
            totals = {r["contract_id"]: r for r in read(root / "out/contract_totals.csv")}
            self.assertEqual(totals["unknown"]["claim_total_krw"], "")
            self.assertGreater(int(totals["unknown"]["potential_weather_total_krw"]), 0)

    def test_missing_station_and_partial_hot_day_remain_pending(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            fixture(root, omit=datetime(2026, 7, 15, 9))
            schedule = read(root / "schedule.csv")
            schedule.append(dict(schedule[0], contract_id="absent", station_code="unknown-station"))
            write(root / "schedule.csv", schedule)
            run([root / "weather.csv"], root / "schedule.csv", root / "out")
            rows = read(root / "out/predictions.csv")
            self.assertEqual(len(rows), 2)
            self.assertTrue(all(r["claim_status"] == "pending" for r in rows))
            self.assertTrue(all(r["S_AI2"] == "" for r in rows))

    def test_conflicting_duplicate_and_duplicate_contract_day_fail_before_publishing(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            raw, _ = fixture(root)
            write(root / "duplicate.csv", [dict(raw[0], **{"기온( ℃ )": 99})])
            with self.assertRaisesRegex(ValueError, "Conflicting duplicate"):
                run([root / "weather.csv", root / "duplicate.csv"], root / "schedule.csv", root / "out")
            self.assertFalse((root / "out").exists())
            schedule = read(root / "schedule.csv")
            write(root / "schedule.csv", schedule * 2)
            with self.assertRaisesRegex(ValueError, "one work group/station"):
                run([root / "weather.csv"], root / "schedule.csv", root / "out")

    def test_cli_and_no_overwrite(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            fixture(root)
            result = subprocess.run([sys.executable, str(Path(__file__).with_name("run_weather_pipeline.py")),
                "--weather", str(root / "weather.csv"), "--schedule", str(root / "schedule.csv"),
                "--output-dir", str(root / "out")], capture_output=True, text=True, check=True)
            self.assertEqual(json.loads(result.stdout)["scheduled_rows"], 1)
            manifest = json.loads((root / "out/run_manifest.json").read_text(encoding="utf-8"))
            self.assertEqual(len(manifest["output_sha256"]), 4)
            original = (root / "out/predictions.csv").read_bytes()
            with self.assertRaisesRegex(ValueError, "new output directory"):
                run([root / "weather.csv"], root / "schedule.csv", root / "out")
            self.assertEqual((root / "out/predictions.csv").read_bytes(), original)

    def test_heat_only_and_rain_only_headers_do_not_require_other_hazard(self):
        for reason, columns, absent in [
            ('HEAT', ['station_code','observed_at','temperature_c','humidity_pct'], 'R1'),
            ('RAIN_WIND', ['station_code','observed_at','wind_mps','rain_10min_mm'], 'R2')]:
            with tempfile.TemporaryDirectory() as name:
                root=Path(name)
                _,clean=fixture(root,reason=reason)
                write(root/'only.csv',[{k:r[k] for k in columns} for r in clean])
                run([root/'only.csv'],root/'schedule.csv',root/'out','clean')
                pred=read(root/'out/predictions.csv')[0]
                self.assertNotEqual(pred['claim_status'],'pending')
                self.assertEqual(pred[absent],'')

    def test_two_contracts_same_day_use_employer_reason_and_do_not_take_maximum(self):
        with tempfile.TemporaryDirectory() as name:
            root=Path(name)
            fixture(root)
            heat=read(root/'schedule.csv')[0]
            rain=dict(heat,contract_id='rain',cancellation_reason='RAIN_WIND')
            write(root/'schedule.csv',[heat,rain])
            run([root/'clean.csv'],root/'schedule.csv',root/'out','clean')
            rows={r['cancellation_reason']:r for r in read(root/'out/predictions.csv')}
            self.assertEqual(rows['RAIN_WIND']['claim_amount_krw'],'0')
            self.assertEqual(rows['HEAT']['claim_amount_krw'],'99610')
            self.assertEqual(rows['HEAT']['R1'],'')
            self.assertEqual(rows['RAIN_WIND']['R2'],'')

    def test_mixed_schedule_sums_daily_groups_and_wages_without_making_a_premium_quote(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            _, clean = fixture(root)
            # Extend every interval through the next shift, including its prior window.
            start = datetime(2026, 7, 15, 17)
            next_day = [dict(clean[-1], observed_at=(start + i * timedelta(minutes=10)).isoformat(sep=" "))
                        for i in range(1, 145)]
            write(root / "clean.csv", clean + next_day)
            schedule = read(root / "schedule.csv")
            schedule.append(dict(schedule[0], work_date="2026-07-16", work_group="FACILITY_HARVEST",
                                 daily_wage=200000))
            write(root / "schedule.csv", schedule)
            run([root / "clean.csv"], root / "schedule.csv", root / "out", "clean")
            rows = read(root / "out/predictions.csv")
            total = read(root / "out/contract_totals.csv")[0]
            self.assertEqual(len(rows), 2)
            self.assertEqual(total["pending_days"], "0")
            expected = sum(int(row["claim_amount_krw"]) for row in rows)
            self.assertEqual(int(total["claim_total_krw"]), expected)
            self.assertEqual(int(total["known_claim_subtotal_krw"]), expected)
            self.assertGreater(int(rows[1]["claim_amount_krw"]), int(rows[0]["claim_amount_krw"]))
            self.assertNotIn("premium", total)

    def test_2400_normalization_and_exact_overlap_are_supported_but_bad_window_rejected(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            raw, _ = fixture(root, rain=0.1)
            for row in raw:
                if row["날짜"] == "2026-07-15 00:00:00":
                    row["날짜"] = "2026-07-14 24:00"
            write(root / "weather.csv", raw)
            write(root / "overlap.csv", raw[:1])
            run([root / "weather.csv", root / "overlap.csv"], root / "schedule.csv", root / "out")
            self.assertEqual(read(root / "out/weather_features.csv")[0]["prior_rain_interval_count"], "144")
            schedule = read(root / "schedule.csv")
            schedule[0]["work_start"] = "09:00"
            write(root / "schedule.csv", schedule)
            with self.assertRaisesRegex(ValueError, "08:00-17:00"):
                run([root / "weather.csv"], root / "schedule.csv", root / "invalid")


if __name__ == "__main__":
    unittest.main()
