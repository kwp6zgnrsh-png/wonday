import csv
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from recalibrate_rain import prepare, run, score_rain


def fixture(day, rain, prior, usable="True"):
    return dict(station_code="001", work_date=day, work_start="08:00", work_end="17:00",
                is_mountain="False", period="train" if day[:4] < "2024" else "validation",
                algorithm="ECOD_training_frozen_v1", comparison_model_id="model-1",
                S_R="", S_W="20", S_H="30", S_AI1="90", S_AI2="80",
                work_rain_mm=str(rain), prior_24h_rain_mm=str(prior), work_observation_count="54",
                work_rain_interval_count="54", scheduled_interval_count="54",
                prior_rain_usable=usable, prior_rain_policy="official_daily_midnight_only_v1")


def write_csv(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


class RecalibratedRainTests(unittest.TestCase):
    def test_zero_and_missing_are_distinct(self):
        row = fixture("2024-01-01", 0, 0)
        self.assertEqual(score_rain(prepare(row), None, False), (0, "calculated"))
        row["prior_rain_usable"] = "False"
        self.assertEqual(score_rain(prepare(row), None, False), (None, "missing_rain_input"))
        self.assertEqual(score_rain(prepare(row), None, True), (100, "override"))

    def test_restored_inputs_recover_sr_without_changing_ecod_or_other_components(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "ecod").mkdir()
            (root / "step03").mkdir()
            source = root / "ecod" / "scores.csv"
            original = root / "step03" / "components.csv"
            rows = [fixture("2016-01-01", 1, 2), fixture("2023-12-31", 10, 20),
                    fixture("2024-01-01", 10000, 20000), fixture("2024-01-02", 0, 5, "False")]
            write_csv(source, rows)
            write_csv(original, [dict(station_code=r["station_code"], work_date=r["work_date"],
                                     work_start=r["work_start"], work_end=r["work_end"],
                                     is_mountain=r["is_mountain"], S_R="", S_W="20", S_H="30",
                                     rain_full_score="False") for r in rows])
            before = source.read_bytes(), original.read_bytes()
            report = run(source, original, root / "new")
            self.assertEqual(report["periods"]["validation"]["r1_before"], 0)
            self.assertEqual(report["periods"]["validation"]["r1_after"], 1)
            with (root / "new" / "weather_ai_scores.csv").open(encoding="utf-8-sig", newline="") as f:
                output = list(csv.DictReader(f))
            self.assertEqual(output[2]["S_R"], "100.0")
            self.assertEqual(output[3]["S_R"], "")
            for old, new in zip(rows, output):
                self.assertTrue(all(old[k] == new[k] for k in old if k != "S_R"))
                self.assertEqual(new["S_R_step03"], old["S_R"])
            calibrations = json.loads((root / "new" / "rain_calibrations.json").read_text(encoding="utf-8-sig"))
            calibration = next(iter(calibrations.values()))["calibration"]
            self.assertAlmostEqual(calibration["work_rain_mm"]["p99"], 9.91)
            self.assertEqual(calibration["prior_24h_rain_mm"]["last_valid_date"], "2023-12-31")
            self.assertEqual((source.read_bytes(), original.read_bytes()), before)
            with self.assertRaises(ValueError):
                run(source, original, source.parent)


if __name__ == "__main__":
    unittest.main()
