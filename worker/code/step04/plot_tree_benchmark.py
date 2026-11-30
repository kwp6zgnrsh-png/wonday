"""Make standalone research plots from completed tree-count experiments."""

import argparse
import csv
import json
import os
from pathlib import Path

import numpy as np

os.environ.setdefault("MPLCONFIGDIR", "/private/tmp/wonday-weather-matplotlib")
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib import font_manager
from matplotlib.backends.backend_pdf import PdfPages
from matplotlib.ticker import FixedLocator, ScalarFormatter


def load_results(folder):
    metadata = json.loads((folder / "run_metadata.json").read_text(encoding="utf-8-sig"))
    if metadata.get("status") != "complete":
        raise ValueError("experiment is incomplete")
    with (folder / "summary.csv").open(encoding="utf-8-sig") as stream:
        rows = list(csv.DictReader(stream))
    for row in rows:
        for key in row:
            if key not in ("model", "fold", "accepted", "failed_criteria"):
                row[key] = float(row[key])
    return metadata, rows


def style():
    for path in ("/System/Library/Fonts/Supplemental/AppleGothic.ttf", "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"):
        if Path(path).exists():
            font_manager.fontManager.addfont(path)
            plt.rcParams["font.family"] = font_manager.FontProperties(fname=path).get_name()
            break
    plt.rcParams.update({"font.size":13, "axes.titlesize":15, "axes.labelsize":12,
                         "xtick.labelsize":11, "ytick.labelsize":11, "legend.fontsize":11,
                         "axes.unicode_minus":False, "pdf.fonttype":42,
                         "axes.spines.top":False, "axes.spines.right":False,
                         "axes.edgecolor":"#9ca3af", "axes.linewidth":.7})


def draw_curve(ax, rows, model, metric, trees, factor=1.0, tolerance=None):
    selected = [r for r in rows if r["model"] == model]
    curves = []
    color = {"AI1":"#2864ad", "AI2":"#17866c"}[model]
    for fold, marker, line in (("probe_2022", "o", "--"), ("probe_2023", "s", ":")):
        values = [next(r[metric] for r in selected if r["fold"] == fold and r["trees"] == n) * factor for n in trees]
        curves.append(values)
        ax.plot(trees, values, color=color, marker=marker, linestyle=line, linewidth=1.3, alpha=.6,
                markersize=4, label=fold[-4:])
    means = np.mean(curves, axis=0)
    ax.plot(trees, means, color=color, linewidth=2.5, label="두 분할 평균")
    ax.axvline(300, color="#777777", linewidth=.8, linestyle=":")
    if tolerance is not None:
        ax.axhline(tolerance, color="#a8493e", linewidth=1, linestyle="--", label="사전 허용 기준")
    ax.set_xscale("log")
    ax.xaxis.set_major_locator(FixedLocator(trees))
    ax.xaxis.set_major_formatter(ScalarFormatter())
    ax.minorticks_off()
    ax.set(xlabel="트리 수", ylim=(0, max(max(means)*1.3, (tolerance or 0)*1.25)))
    ax.grid(axis="y", alpha=.18)


def main(folder):
    metadata, rows = load_results(folder)
    style()
    trees = metadata["protocol"]["candidates"]
    with PdfPages(folder / "tree_count_evidence.pdf") as pdf:
        fig, axes = plt.subplots(2, 3, figsize=(14.5, 8.2))
        metrics = [("reference_score_mae_points", "비교 기준과의 전체 점수 차이", "평균 절대 차이 (점)", 1.0),
                   ("reference_upper_tail_mae_points", "90점 이상 구간의 점수 차이", "평균 절대 차이 (점)", 1.0),
                   ("mean_seed_score_sd_points", "난수 시드에 따른 점수 변동", "행별 표준편차의 평균 (점)", None)]
        for i, model in enumerate(("AI1", "AI2")):
            for j, (metric, title, ylabel, tolerance) in enumerate(metrics):
                ax = axes[i,j]
                draw_curve(ax, rows, model, metric, trees, tolerance=tolerance)
                ax.set(title=f"{model} · {title}", ylabel=ylabel)
        axes[0,0].legend(frameon=False)
        fig.suptitle("Isolation Forest 트리 수와 점수 안정성", fontsize=20, y=.98)
        fig.text(.5,.02,"2016~2023년 내부 시간 분할 · 비교 기준: 독립 2,000트리 모델 2개 · 세로 점선: 현재 300개 · 가로축 로그 간격",ha="center",fontsize=10)
        fig.subplots_adjust(left=.065,right=.98,top=.88,bottom=.115,wspace=.32,hspace=.48)
        fig.savefig(folder / "tree_count_stability.png", dpi=180)
        pdf.savefig(fig)
        plt.close(fig)
        fig, axes = plt.subplots(2, 2, figsize=(12.5,8.2))
        for i, model in enumerate(("AI1", "AI2")):
            draw_curve(axes[i,0],rows,model,"reference_threshold_disagreement_rate",trees,factor=100,tolerance=1.0)
            axes[i,0].set(title=f"{model} · 95점 기준의 판정 변동",ylabel="비교 기준과의 불일치율 (%)")
            draw_curve(axes[i,1],rows,model,"total_seconds",trees)
            axes[i,1].set(title=f"{model} · 계산시간",ylabel="학습 + 기준분포 + 내부 추론 (초)")
        axes[0,0].legend(frameon=False)
        fig.suptitle("높은 점수 판정의 안정성과 계산비용",fontsize=20,y=.98)
        fig.text(.5,.02,"95점은 비교용 기준이며 지급·취소 정답이 아님 · 시드 5개 평균 · 파일 I/O 제외 · n_jobs=1",ha="center",fontsize=10)
        fig.subplots_adjust(left=.08,right=.98,top=.88,bottom=.115,wspace=.26,hspace=.48)
        fig.savefig(folder / "tree_count_cost_and_flags.png", dpi=180)
        pdf.savefig(fig)
        plt.close(fig)
    print("Saved plots and PDF:",folder)


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder",type=Path)
    main(parser.parse_args().folder)
