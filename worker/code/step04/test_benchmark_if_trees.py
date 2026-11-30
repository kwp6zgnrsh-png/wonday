"""Known-answer metrics, time leakage guards and independent calibration checks."""

import tempfile
import unittest
from pathlib import Path

import numpy as np
from sklearn.ensemble import IsolationForest

from benchmark_if_trees import (PROTOCOL, acceptance, compare_scores, fit_score,
                                matrix_hash, read_training_rows, seed_stability, select_fold)
from common import AI_FEATURES, write_rows
from pooled_isolation_forest import DEFAULT_PARAMS, percentile
from test_isolation_forest import row


class TreeBenchmarkTests(unittest.TestCase):
    def test_known_metrics_and_threshold_boundaries(self):
        result = compare_scores([0, 60, 90], [0, 50, 100])
        self.assertAlmostEqual(result["reference_score_mae_points"], 20 / 3)
        self.assertEqual(result["reference_upper_tail_mae_points"], 10)
        self.assertAlmostEqual(result["reference_threshold_disagreement_rate"], 1 / 3)
        self.assertEqual(result["reference_threshold_jaccard"], 0)
        self.assertEqual(result["reference_spearman"], 1)
        self.assertEqual(compare_scores([95], [95])["score_ge95_rows"], 1)

    def test_seed_stability_identical_and_disagreeing_predictions(self):
        result = seed_stability([[0, 50, 100], [0, 50, 100]])
        self.assertEqual(result["mean_seed_score_sd_points"], 0)
        self.assertEqual(result["seed_pair_spearman"], 1)
        self.assertEqual(result["seed_pair_threshold_jaccard"], 1)
        self.assertEqual(result["rows_with_any_seed_threshold_flip_rate"], 0)
        result = seed_stability([[0, 50, 94], [0, 50, 96]])
        self.assertAlmostEqual(result["rows_with_any_seed_threshold_flip_rate"], 1 / 3)

    def test_empty_high_sets_and_constant_rank_are_explicit(self):
        result = compare_scores([1, 1], [1, 1])
        self.assertEqual(result["reference_threshold_jaccard"], 1)
        self.assertIsNone(result["reference_spearman"])
        self.assertIsNone(result["reference_upper_tail_mae_points"])

    def test_future_rows_cannot_enter_experimental_matrices(self):
        past = [row("2016-01-01"), row("2021-01-01", temperature=26),
                row("2022-01-01", temperature=28), row("2023-01-01", temperature=30)]
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "features.csv"
            write_rows(p, past)
            original = read_training_rows(p)
            write_rows(p, past + [row("2024-01-01", temperature=90), row("2026-01-01", temperature=99)])
            with_future = read_training_rows(p)
        self.assertEqual(original, with_future)
        for model, columns in AI_FEATURES.items():
            fit, probe = select_fold(with_future, model, "2021-12-31", 2022)
            self.assertEqual([r["work_date"] for r in fit], ["2016-01-01", "2021-01-01"])
            self.assertEqual([r["work_date"] for r in probe], ["2022-01-01"])
            self.assertEqual(matrix_hash(original[:2], columns), matrix_hash(fit, columns))
        with self.assertRaises(ValueError):
            select_fold(original, "AI1", "2023-12-31", 2024)
        with self.assertRaises(ValueError):
            select_fold(original, "AI1", "2022-12-31", 2022)

    def test_model_specific_eligibility_is_not_combined(self):
        rows = [row("2016-01-01"), row("2017-01-01"), row("2022-01-01")]
        rows[0]["ai2_eligible"] = False
        ai1, _ = select_fold(rows, "AI1", "2021-12-31", 2022)
        self.assertEqual(len(ai1), 2)
        with self.assertRaises(ValueError):
            select_fold(rows, "AI2", "2021-12-31", 2022)

    def test_percentile_calibration_uses_fit_rows_only(self):
        x = np.random.default_rng(1).normal(size=(32, 3))
        y = np.array([[80., 90., 100.], [0., 0., 0.]])
        scores, timing = fit_score(x, y, 8, 42)
        estimator = IsolationForest(**dict(DEFAULT_PARAMS, n_estimators=8)).fit(x)
        expected = percentile(np.sort(-estimator.score_samples(x)), -estimator.score_samples(y))
        np.testing.assert_array_equal(scores, expected)
        self.assertTrue(all(t >= 0 for t in timing.values()))

    def test_selection_criteria_cannot_pass_missing_upper_tail(self):
        summary = dict(reference_score_mae_points=.5, reference_upper_tail_mae_points=.5,
                       reference_threshold_disagreement_rate=.005, seed_pair_spearman=.999)
        self.assertTrue(acceptance(summary, PROTOCOL["acceptance"])[0])
        summary["reference_upper_tail_mae_points"] = None
        passed, reasons = acceptance(summary, PROTOCOL["acceptance"])
        self.assertFalse(passed)
        self.assertIn("upper_tail_mae", reasons)


if __name__ == "__main__":
    unittest.main()
