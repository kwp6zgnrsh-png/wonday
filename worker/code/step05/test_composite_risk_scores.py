"""Regressions for independent indices, fixed weights and safe CSV processing."""

import csv
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from composite_risk_scores import CONTEXT, COMPONENTS, GROUPS, calculate_rows, load_weights, run

WEIGHTS = Path(__file__).with_name("weights.json")


def example():
    row = dict.fromkeys(CONTEXT, "")
    row.update(station_code="011104F031", work_date="2024-01-01", work_start="08:00",
               work_end="17:00", is_mountain="False", period="validation",
               comparison_model_id="model-1", algorithm="ECOD_training_frozen_v1",
               S_R="80", S_W="40", S_H="90", S_AI1="70", S_AI2="20")
    return row


class CompositeRiskTests(unittest.TestCase):
    def setUp(self):
        self.profiles = load_weights(WEIGHTS)

    def test_approved_three_tables_and_all_six_groups(self):
        results = list(calculate_rows(example(), self.profiles))
        self.assertEqual(len(results), 18)
        by_key = {(r["weight_profile"], r["work_group_id"]): r for r in results}
        self.assertEqual(by_key["plan1", GROUPS[0]]["R1"], 68.5)
        self.assertEqual(by_key["plan1", GROUPS[2]]["R1"], 56.5)
        self.assertEqual(by_key["plan2", GROUPS[2]]["R1"], 55.72)
        self.assertEqual(by_key["plan3", GROUPS[2]]["R1"], 57.28)
        self.assertEqual([by_key[p, GROUPS[0]]["R2"] for p in self.profiles], [79.5, 83.0, 76.0])

    def test_each_index_handles_missing_independently_and_zero_is_valid(self):
        for absent, unavailable, available in (("S_R", "R1", "R2"), ("S_H", "R2", "R1")):
            row = example()
            row[absent] = ""
            result = next(calculate_rows(row, self.profiles))
            self.assertIsNone(result[unavailable])
            self.assertEqual(result[unavailable + "_missing_inputs"], absent)
            self.assertIsNotNone(result[available])
        row = example()
        row.update(dict.fromkeys(COMPONENTS, "0"))
        for result in calculate_rows(row, self.profiles):
            self.assertEqual((result["R1"], result["R2"]), (0, 0))

    def test_invalid_component_cannot_enter_weighted_score(self):
        for value in ("nan", "inf", "-1", "101"):
            row = example()
            row["S_AI1"] = value
            with self.assertRaises(ValueError):
                list(calculate_rows(row, self.profiles))

    def test_csv_preserves_missing_rows_and_prior_output_on_failure(self):
        with TemporaryDirectory() as tmp:
            source = Path(tmp) / "source" / "scores.csv"
            output = Path(tmp) / "output.csv"
            source.parent.mkdir()
            row = example()
            row["S_R"] = ""

            def write(rows):
                with source.open("w", encoding="utf-8-sig", newline="") as f:
                    writer = csv.DictWriter(f, fieldnames=list(row))
                    writer.writeheader()
                    writer.writerows(rows)

            write([row])
            summary = run(source, output, WEIGHTS, [GROUPS[0]], "validation")
            self.assertEqual(summary["output_rows"], 3)
            with output.open(encoding="utf-8-sig", newline="") as f:
                saved = list(csv.DictReader(f))
            self.assertTrue(all(r["R1"] == "" and r["R2"] for r in saved))
            self.assertEqual(saved[0]["station_code"], "011104F031")
            original = output.read_bytes()
            write([row, row])
            with self.assertRaises(ValueError):
                run(source, output, WEIGHTS)
            self.assertEqual(output.read_bytes(), original)
            with self.assertRaises(ValueError):
                run(source, source, WEIGHTS)


if __name__ == "__main__":
    unittest.main()
