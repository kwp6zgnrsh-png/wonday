"""Training-period-only, preregistered IF tree-count stability/cost experiment.

Does not replace production models. Large-forest references are Monte Carlo
comparison targets, not ground-truth weather risk or cancellation labels.
"""

import argparse
import csv
from datetime import datetime
import hashlib
from itertools import combinations
import json
import os
from pathlib import Path
import platform
from time import perf_counter
import uuid
from zoneinfo import ZoneInfo

import numpy as np
from scipy.stats import spearmanr
from sklearn.ensemble import IsolationForest

from common import (AI_FEATURES, DATA_DIR, boolean, check_rows, feature_contract,
                    row_key, sha256, verify_feature_metadata, write_json, write_rows)
from pooled_isolation_forest import DEFAULT_PARAMS, matrix, percentile, versions

INPUT = DATA_DIR / "step04_official_daily" / "weather_ai_features.csv"
EXPERIMENT_ROOT = DATA_DIR / "step04_tree_benchmark"
PROTOCOL = {
    "schema_version": 1,
    "purpose": "Select a parsimonious tree count by score stability and computational cost, not detection accuracy",
    "candidates": [50, 100, 200, 300, 500, 1000],
    "seeds": [11, 23, 42, 73, 101],
    "reference_trees": 2000,
    "reference_seeds": [20261126, 20261127],
    "folds": [
        {"name": "probe_2022", "fit_end": "2021-12-31", "probe_year": 2022},
        {"name": "probe_2023", "fit_end": "2022-12-31", "probe_year": 2023},
    ],
    "threshold": 95.0,
    "upper_tail_threshold": 90.0,
    "acceptance": {
        "max_reference_score_mae_points": 1.0,
        "max_reference_upper_tail_mae_points": 1.0,
        "max_reference_threshold_disagreement_rate": 0.01,
        "min_seed_pair_spearman": 0.99,
    },
    "selection_rule": "Smallest candidate passing every criterion in every AI/fold case; do not relax after inspecting outcomes",
    "tolerance_note": "Researcher-declared engineering tolerances, not universal statistical or insurance standards",
    "execution_order_seed": 78123,
    "preprocessing": "Original units; same model-specific eligible inputs; no imputation, clipping or rescaling",
    "future_policy": "2024 and later excluded before building any experimental matrices",
}


def read_training_rows(path):
    with Path(path).open(encoding="utf-8-sig", newline="") as stream:
        rows = [r for r in csv.DictReader(stream) if "2016-01-01" <= r["work_date"] <= "2023-12-31"]
    check_rows(rows)
    verify_feature_metadata(path, rows)
    return rows


def select_fold(rows, model, fit_end, probe_year):
    if not "2016-01-01" <= fit_end <= "2022-12-31" or not 2017 <= probe_year <= 2023:
        raise ValueError("experimental folds must stay strictly before 2024")
    if fit_end >= f"{probe_year}-01-01":
        raise ValueError("fit period must precede probe period")
    eligible = [r for r in rows if boolean(r[model.lower() + "_eligible"])]
    fit = sorted([r for r in eligible if "2016-01-01" <= r["work_date"] <= fit_end], key=row_key)
    probe = sorted([r for r in eligible if r["work_date"].startswith(str(probe_year) + "-")], key=row_key)
    if len(fit) < 2 or not probe:
        raise ValueError(f"{model}: insufficient fit/probe rows")
    if set(map(row_key, fit)) & set(map(row_key, probe)):
        raise ValueError("fit/probe overlap")
    return fit, probe


def matrix_hash(rows, columns):
    content = [(r["station_code"], r["work_date"], *[float(r[c]) for c in columns]) for r in rows]
    return hashlib.sha256(json.dumps(content, separators=(",", ":"), allow_nan=False).encode()).hexdigest()


def fit_score(x, y, trees, seed):
    if trees < 1:
        raise ValueError("tree count must be positive")
    start = perf_counter()
    estimator = IsolationForest(**dict(DEFAULT_PARAMS, n_estimators=trees, random_state=seed)).fit(x)
    fit_done = perf_counter()
    reference = np.sort(-estimator.score_samples(x))
    calibration_done = perf_counter()
    raw = -estimator.score_samples(y)
    scores = percentile(reference, raw)
    probe_done = perf_counter()
    return scores, dict(fit_seconds=fit_done-start,
                        calibration_seconds=calibration_done-fit_done,
                        probe_seconds=probe_done-calibration_done,
                        total_seconds=probe_done-start)


def correlation(a, b):
    if len(a) < 2 or np.ptp(a) == 0 or np.ptp(b) == 0:
        return None
    return float(spearmanr(a, b).statistic)


def compare_scores(actual, reference, threshold=95.0, upper_threshold=90.0):
    actual, reference = np.asarray(actual), np.asarray(reference)
    if actual.shape != reference.shape or actual.ndim != 1 or not len(actual):
        raise ValueError("score vectors must be nonempty and aligned")
    if not np.isfinite(actual).all() or not np.isfinite(reference).all():
        raise ValueError("nonfinite scores")
    high_a, high_r = actual >= threshold, reference >= threshold
    union = int(np.count_nonzero(high_a | high_r))
    intersection = int(np.count_nonzero(high_a & high_r))
    upper = reference >= upper_threshold
    return dict(
        reference_score_mae_points=float(np.mean(np.abs(actual-reference))),
        reference_upper_tail_mae_points=float(np.mean(np.abs(actual[upper]-reference[upper]))) if upper.any() else None,
        reference_spearman=correlation(actual, reference),
        reference_threshold_disagreement_rate=float(np.mean(high_a != high_r)),
        reference_threshold_jaccard=intersection / union if union else 1.0,
        reference_upper_tail_rows=int(upper.sum()),
        score_ge95_rows=int(high_a.sum()),
    )


def seed_stability(score_vectors, threshold=95.0):
    values = np.asarray(score_vectors)
    if values.ndim != 2 or len(values) < 2:
        raise ValueError("at least two seed score vectors are required")
    pairs = []
    for a, b in combinations(values, 2):
        pairs.append(compare_scores(a, b, threshold))
    correlations = [p["reference_spearman"] for p in pairs]
    return dict(
        mean_seed_score_sd_points=float(np.std(values, axis=0, ddof=1).mean()),
        mean_seed_score_range_points=float(np.ptp(values, axis=0).mean()),
        seed_pair_spearman=float(np.mean(correlations)) if all(v is not None for v in correlations) else None,
        seed_pair_threshold_disagreement_rate=float(np.mean([p["reference_threshold_disagreement_rate"] for p in pairs])),
        seed_pair_threshold_jaccard=float(np.mean([p["reference_threshold_jaccard"] for p in pairs])),
        rows_with_any_seed_threshold_flip_rate=float(np.mean(
            np.any(values >= threshold, axis=0) != np.all(values >= threshold, axis=0))),
    )


def acceptance(summary, tolerances):
    rules = {
        "score_mae": summary["reference_score_mae_points"] <= tolerances["max_reference_score_mae_points"],
        "upper_tail_mae": summary["reference_upper_tail_mae_points"] is not None and summary["reference_upper_tail_mae_points"] <= tolerances["max_reference_upper_tail_mae_points"],
        "threshold_disagreement": summary["reference_threshold_disagreement_rate"] <= tolerances["max_reference_threshold_disagreement_rate"],
        "seed_rank": summary["seed_pair_spearman"] is not None and summary["seed_pair_spearman"] >= tolerances["min_seed_pair_spearman"],
    }
    return all(rules.values()), "|".join(k for k, v in rules.items() if not v)


def protect_snapshot():
    files = [DATA_DIR / n for n in ("weather_clean.csv", "weather_workday_features.csv", "official_daily_rainfall.csv")]
    for name in ("step03", "step04", "step04_official_daily", "step04_lof", "step04_ecod", "step04_comparison"):
        files.extend(p for p in (DATA_DIR / name).rglob("*") if p.is_file())
    return {str(p): sha256(p) for p in files if p.is_file()}


def report_text(summary, manifest):
    protocol = manifest["protocol"]
    lines = ["# Isolation Forest 트리 수 선정 실험", "",
             "학습기간 내부의 시간 분할에서 점수의 시드 안정성·대규모 숲과의 수렴·계산비용을 비교했다. 실제 취소·피해 탐지 성능의 검증이 아니다.", "",
             "## 실험 설계", "",
             "- 분할 A: 2016~2021년 학습 → 2022년 내부 확인", "- 분할 B: 2016~2022년 학습 → 2023년 내부 확인",
             f"- 후보 트리 수: {protocol['candidates']}", f"- 반복 시드: {protocol['seeds']}",
             f"- 독립 비교 기준: {protocol['reference_trees']:,}개 트리, 시드 {protocol['reference_seeds']}",
             "- 나머지 설정은 기존 IF와 동일하며, 각 모델의 학습 행으로만 백분위 기준을 계산했다.",
             "- 실행 순서는 시드마다 섞고, 모든 측정은 n_jobs=1의 새 모델 학습으로 수행했다.",
             "- 기존 모델과 점수 파일을 교체하지 않았다. 2024~2026년은 실험행렬에서 제외했다.", "",
             "## 사전에 고정한 선택 규칙", "",
             "AI1·AI2 × 두 시간 분할의 모든 경우에서 다음을 충족하는 가장 작은 후보를 선택한다.", "",
             "- 독립 비교 기준 대비 평균 절대 점수 차이 ≤ 1점", "- 비교 기준의 90점 이상 구간에서 평균 절대 점수 차이 ≤ 1점",
             "- 95점 이상 여부의 불일치율 ≤ 1%", "- 시드 쌍의 평균 Spearman 상관계수 ≥ 0.99", "",
             "이 허용치는 실험 설계에서 정한 공학적 기준이며 통계적 유의성·위험 탐지 정확도·보험 적합성의 표준이 아니다. 결과를 보고 기준을 변경하지 않았다.", "",
             "## 시간 분할별 행 수", "",
             "| 모델 | 내부 확인 연도 | 학습 행 | 확인 행 |", "|---|---:|---:|---:|"]
    for case in manifest["cases"]:
        lines.append(f"| {case['model']} | {case['probe_year']} | {case['fit_rows']:,} | {case['probe_rows']:,} |")
    for model in AI_FEATURES:
        lines.extend(["", f"## {model}: 두 시간 분할의 평균", "",
                      "| 트리 수 | 기준 대비 MAE(점) | 상위 구간 MAE(점) | 시드별 점수 SD(점) | 시드 순위 상관 | 95점 판정 불일치 | 총 계산시간(초) | 모든 분할 통과 |",
                      "|---:|---:|---:|---:|---:|---:|---:|---|"])
        for trees in protocol["candidates"]:
            cases = [s for s in summary if s["model"] == model and s["trees"] == trees]
            mean = lambda k: float(np.mean([s[k] for s in cases]))
            lines.append(f"| {trees} | {mean('reference_score_mae_points'):.3f} | {mean('reference_upper_tail_mae_points'):.3f} | {mean('mean_seed_score_sd_points'):.3f} | {mean('seed_pair_spearman'):.5f} | {100*mean('reference_threshold_disagreement_rate'):.3f}% | {mean('total_seconds'):.3f} | {'예' if all(s['accepted'] for s in cases) else '아니오'} |")
        chosen = manifest["selection"][model]
        lines.extend(["", f"이 모델에서 사전 기준을 모두 만족한 최소 후보: **{chosen if chosen else '없음'}**."])
    chosen = manifest["selection"]["shared"]
    lines.extend(["", "## 판단", "", f"두 모델·두 분할에 공통으로 적용할 수 있는 최소 통과 후보: **{chosen if chosen else '없음'}**.",
                  "300개의 타당성은 이 결과와 계산비용의 절충으로 판단해야 한다. 300개가 통과하지 않았다면 기존 설정을 최적이라고 주장할 수 없다.", "",
                  "## 해석 제한", "",
                  "- 2,000개 트리 모델도 정답이 아니다. 두 독립 시드끼리의 차이는 reference_checks.csv에 기록했다.",
                  "- 점수 안정성이 높다고 위험 탐지 성능이 높은 것은 아니다. 취소 라벨이나 독립적인 위험 평가 기준은 사용하지 않았다.",
                  "- 하나의 데이터셋·두 내부 시간 분할·다섯 시드의 결과이며 전 관측소 통합 모델에 대한 결과다.",
                  "- 시드 쌍은 서로 독립인 통계 표본이 아니므로 유의성 검정이나 신뢰구간을 주장하지 않는다.",
                  "- 실행시간에는 모델 학습·학습 점수 기준분포·내부 확인기간 추론이 포함되며 파일 I/O는 제외한다. 하드웨어·열 상태에 영향을 받는다.",
                  "- 이 결과는 기본 트리 수를 소급해 사전에 최적화했다고 주장하는 근거가 아니라, 초기 설정 이후 수행한 추가 검증이다.",
                  "- 기존 2016~2023년 전체 학습 모델의 교체·재학습·2024년 이후 재평가는 수행하지 않았다.", "",
                  "## 근거와 재현", "",
                  "- [scikit-learn IsolationForest](https://scikit-learn.org/stable/modules/generated/sklearn.ensemble.IsolationForest.html)",
                  "- [시간 순서를 보존하는 검증](https://scikit-learn.org/stable/modules/cross_validation.html#cross-validation-of-time-series-data)",
                  f"- 입력 SHA256: `{manifest['features_sha256']}`", f"- 코드 SHA256: `{manifest['script_sha256']}`", ""])
    return "\n".join(lines)


def run(features_path=INPUT):
    # Declare protocol and preserve fingerprints before obtaining any stability outcomes.
    run_id = datetime.now(ZoneInfo("Asia/Seoul")).strftime("%Y%m%d-%H%M%S-") + uuid.uuid4().hex[:8]
    destination = EXPERIMENT_ROOT / run_id
    destination.mkdir(parents=True, exist_ok=False)
    protocol = json.loads(json.dumps(PROTOCOL))
    protocol["base_model_params"] = dict(DEFAULT_PARAMS)
    write_json(destination / "protocol.json", dict(protocol=protocol, declared_at=datetime.now(ZoneInfo("Asia/Seoul")).isoformat()))
    protected = protect_snapshot()
    write_json(destination / "protected_sources.json", protected)
    snapshot = destination / "source_snapshot"
    snapshot.mkdir()
    for name in ("benchmark_if_trees.py", "common.py", "pooled_isolation_forest.py"):
        (snapshot / name).write_bytes((Path(__file__).parent / name).read_bytes())
    rows = read_training_rows(features_path)
    manifest = dict(protocol=protocol, versions=versions(), platform=platform.platform(),
                    cpu_count=os.cpu_count(), features_path=str(Path(features_path).resolve()),
                    features_sha256=sha256(features_path), script_sha256=sha256(__file__),
                    feature_contract=feature_contract(rows), cases=[], selection={}, run_id=run_id)
    write_json(destination / "run_metadata.json", manifest)
    individual, summaries, reference_checks = [], [], []
    order = np.random.default_rng(protocol["execution_order_seed"])
    print(f"Experiment output: {destination}", flush=True)
    for model, columns in AI_FEATURES.items():
        for fold in protocol["folds"]:
            fit, probe = select_fold(rows, model, fold["fit_end"], fold["probe_year"])
            x, y = matrix(fit, columns), matrix(probe, columns)
            case = dict(model=model, fold=fold["name"], fit_end=fold["fit_end"], probe_year=fold["probe_year"],
                        fit_rows=len(fit), probe_rows=len(probe), fit_matrix_sha256=matrix_hash(fit, columns),
                        probe_matrix_sha256=matrix_hash(probe, columns), feature_order=list(columns))
            manifest["cases"].append(case)
            print(f"{model} {fold['name']}: fit={len(fit):,}, probe={len(probe):,}", flush=True)
            references = []
            for seed in protocol["reference_seeds"]:
                ref, _ = fit_score(x, y, protocol["reference_trees"], seed)
                references.append(ref)
            reference_checks.append(dict(model=model, fold=fold["name"],
                                         **compare_scores(references[0], references[1])))
            cache = {n: [] for n in protocol["candidates"]}
            timing = {n: [] for n in protocol["candidates"]}
            for seed in protocol["seeds"]:
                for trees in order.permutation(protocol["candidates"]).tolist():
                    scored, times = fit_score(x, y, trees, seed)
                    cache[trees].append(scored)
                    timing[trees].append(times)
                    for reference_seed, ref in zip(protocol["reference_seeds"], references):
                        individual.append(dict(model=model, fold=fold["name"], trees=trees, seed=seed,
                                               reference_seed=reference_seed, **times,
                                               **compare_scores(scored, ref, protocol["threshold"], protocol["upper_tail_threshold"])))
                print(f"  seed {seed}: finished all {len(protocol['candidates'])} candidates", flush=True)
                write_rows(destination / "individual_results.csv", individual)
            saved = {f"trees_{n}": np.asarray(v) for n, v in cache.items()}
            saved.update(reference_scores=np.asarray(references), query_keys=np.asarray([list(row_key(r)) for r in probe]))
            np.savez_compressed(destination / f"{model.lower()}_{fold['name']}_scores.npz", **saved)
            for trees in protocol["candidates"]:
                evaluations = [r for r in individual if r["model"] == model and r["fold"] == fold["name"] and r["trees"] == trees]
                metrics = {k: float(np.mean([r[k] for r in evaluations])) for k in evaluations[0]
                           if k.startswith("reference_") and k != "reference_seed"}
                times = {k: float(np.mean([t[k] for t in timing[trees]])) for k in timing[trees][0]}
                summary = dict(model=model, fold=fold["name"], trees=trees, fit_rows=len(fit), probe_rows=len(probe),
                               **metrics, **times, **seed_stability(cache[trees], protocol["threshold"]))
                accepted, failed = acceptance(summary, protocol["acceptance"])
                summary.update(accepted=accepted, failed_criteria=failed)
                summaries.append(summary)
            write_rows(destination / "summary.csv", summaries)
            write_rows(destination / "reference_checks.csv", reference_checks)
    for model in (*AI_FEATURES, "shared"):
        matching = [s for s in summaries if model == "shared" or s["model"] == model]
        accepted = [n for n in protocol["candidates"] if all(s["accepted"] for s in matching if s["trees"] == n)]
        manifest["selection"][model] = min(accepted) if accepted else None
    for path, digest in protected.items():
        if sha256(path) != digest:
            raise ValueError(f"protected data/model/result changed: {path}")
    manifest.update(status="complete", completed_at=datetime.now(ZoneInfo("Asia/Seoul")).isoformat(),
                    protected_files_unchanged=len(protected), existing_models_replaced=False)
    write_json(destination / "run_metadata.json", manifest)
    (destination / "report.md").write_text(report_text(summaries, manifest), encoding="utf-8")
    print("Selection:", json.dumps(manifest["selection"]), flush=True)
    print("Completed:", destination, flush=True)
    return destination


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--features", type=Path, default=INPUT)
    args = parser.parse_args()
    run(args.features)
