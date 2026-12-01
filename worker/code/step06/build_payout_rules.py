"""Fit historical payout candidates, or build shared boundaries with --shared-reference.

Standard library only. Source weather and Step 05 outputs are never modified.
The shared-reference mode reuses the frozen harvest reference; it does not fit
each work group to the same frequency. Historical outputs stay reproducible.
"""

import argparse
from bisect import bisect_left
from collections import Counter, defaultdict
import csv
from datetime import date
import hashlib
import json
import math
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "step05"))
from composite_risk_scores import COMPONENTS, GROUPS, calculate_index, load_weights, parse_scores
from payout_rules import RATES, validate_thresholds, weather_rate

WORKER = HERE.parents[1]
SOURCE = WORKER / "data/gyeonggi_processed/step05/composite_risk_scores_2026_completed.csv"
WEIGHTS = HERE.parent / "step05/weights.json"
OUTPUT = WORKER / "data/gyeonggi_processed/step06"
DOC = WORKER / "docs/step06/README.md"
LABELS = dict(zip(GROUPS, ("노지 수확", "노지 정식", "노지 농약 살포", "시설 수확", "시설 정식", "시설 농약 살포")))
PERIODS = {"train": (2016, 2023), "validation": (2024, 2025)}
SEASONS = ("봄", "여름", "가을", "겨울")
REFERENCE_DAYS = 180
DAILY_WAGE = 120000


def digest(path):
    h = hashlib.sha256()
    with Path(path).open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def season(day):
    month = int(day[5:7])
    return SEASONS[((month % 12) // 3 - 1) % 4]


def load_base(source):
    """One row per station/date/window, with a strict 18-scenario integrity check."""
    bases, scenarios, models, windows, stations = {}, defaultdict(set), set(), set(), {}
    raw_periods = Counter()
    with Path(source).open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            if row["period"] not in PERIODS:
                raw_periods[row["period"]] += 1
                continue
            year = date.fromisoformat(row["work_date"]).year
            lo, hi = PERIODS[row["period"]]
            if not lo <= year <= hi:
                raise ValueError("Date/period mismatch")
            key = tuple(row[k] for k in ("station_code", "work_date", "work_start", "work_end", "is_mountain"))
            scenario = row["weight_profile"], row["work_group_id"]
            if scenario in scenarios[key]:
                raise ValueError("Duplicate source scenario")
            scenarios[key].add(scenario)
            if scenario == ("plan1", GROUPS[0]):
                bases[key] = row
            models.add((row["algorithm"], row["comparison_model_id"]))
            windows.add((row["work_start"], row["work_end"]))
            stations[row["station_code"]] = row["station_name"]
    expected = {(p, g) for p in ("plan1", "plan2", "plan3") for g in GROUPS}
    if not bases or set(bases) != set(scenarios) or any(s != expected for s in scenarios.values()):
        raise ValueError("Source must contain all 18 scenarios for each workday")
    if len(models) != 1 or len(windows) != 1:
        raise ValueError("Do not pool different models or work windows")
    return list(bases.values()), models.pop(), windows.pop(), stations, raw_periods


def nearest_entry(pairs, target_count):
    """Keep R2=90; select R1 on a 0.1 grid by closest union count."""
    fixed_heat = sum(r2 >= 90 for r1, r2 in pairs)
    remaining = sorted(r1 for r1, r2 in pairs if r2 < 90)
    options = ((abs(fixed_heat + len(remaining) - bisect_left(remaining, k / 10) - target_count),
                -k, k / 10) for k in range(1, 1001))
    return min(options)[2]


def tail_threshold(sorted_values, lower, target_count):
    """Nearest nonempty upper tail, tie -> higher threshold, 0.1-point grid."""
    options = []
    for k in range(round(lower * 10) + 1, 1001):
        count = len(sorted_values) - bisect_left(sorted_values, k / 10)
        if count:
            options.append((abs(count - target_count), -k, k / 10))
    if not options:
        raise ValueError("Insufficient distinct training tail values for three payout tiers")
    return min(options)[2]


def fit_rule(train_pairs):
    if not train_pairs:
        raise ValueError("No training data")
    if sum(r2 >= 90 for r1, r2 in train_pairs) > len(train_pairs) * 2 / REFERENCE_DAYS:
        raise ValueError("R2 alone exceeds the target; cannot meet it while fixing R2=90")
    entry = nearest_entry(train_pairs, len(train_pairs) * 2 / REFERENCE_DAYS)
    rule = {"R1": [entry], "R2": [90.0], "training_hazard_counts": {}}
    for index, name in enumerate(("R1", "R2")):
        values = sorted(pair[index] for pair in train_pairs)
        base_count = len(values) - bisect_left(values, rule[name][0])
        if not base_count:
            raise ValueError("No training cases for one hazard")
        middle = tail_threshold(values, rule[name][0], base_count * 0.5)
        high = tail_threshold(values, middle, base_count * 0.15)
        rule[name].extend((middle, high))
        validate_thresholds(rule[name])
        rule["training_hazard_counts"][name] = [len(values) - bisect_left(values, t) for t in rule[name]]
    return rule


def counter_row(counter, **context):
    n = counter["n"]
    hits = counter["stage_30"] + counter["stage_60"] + counter["stage_100"]
    equivalent = (0.3 * counter["stage_30"] + 0.6 * counter["stage_60"] + counter["stage_100"])
    row = {**context, "valid_days": n,
           "no_trigger_days": n - hits,
           **{k: counter[k] for k in ("stage_30", "stage_60", "stage_100", "r1_full_days", "r2_full_days", "both_full_days")},
           "trigger_days": hits, "trigger_rate": hits / n if n else None,
           "potential_amount_total_krw": equivalent * DAILY_WAGE,
           "potential_per_workday_krw": equivalent * DAILY_WAGE / n if n else None,
           "reference_180_events": hits / n * REFERENCE_DAYS if n else None,
           "reference_180_amount_krw": equivalent / n * REFERENCE_DAYS * DAILY_WAGE if n else None}
    for k in ("stage_30", "stage_60", "stage_100"):
        row[k + "_per_180"] = counter[k] / n * REFERENCE_DAYS if n else None
    return row


def write_csv(path, rows):
    if not rows:
        raise ValueError("Empty output table")
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def markdown_table(headers, rows):
    return "\n".join(("| " + " | ".join(headers) + " |", "| " + " | ".join(["---"] * len(headers)) + " |",
                      *("| " + " | ".join(map(str, row)) + " |" for row in rows)))


def make_report(config, summary, mixed, breakdown, quality, diagnostics):
    rules = config["profiles"]
    report = ["# Step 06 지급 기준 후보와 발동 분포", "",
              "현재 채택안은 [2안·30%·60%·90% 지급 정리본](adopted_plan2_30_60_90.md)이다. 아래는 1·2·3안과 100% 상한을 검토했던 비교 자료다.", "",
              "상태: 연구용 후보. 실제 취소·임금 손실에 대한 보상 적합성은 Step 07에서 검증한다.", "",
              "## 분석 기준", "",
              "- 학습: 2016~2023년. 기준 선정에는 이 기간만 사용했다.",
              "- 적용 결과: 2024~2025년. 이전 논의에서도 살펴본 자료이므로 완전히 독립적인 최종 검증으로 부르지 않는다.",
              "- 2026년 이후 자료는 기준 선정과 본 결과에서 제외했다.",
              "- 원본에는 경기 24개 관측소가 있다. 포천시 신북면은 5개 점수가 모두 갖춰진 날이 없어 비교 표본에는 23개 관측소가 포함된다. 작업시간은 08:00~17:00이며 분석 단위는 관측소×날짜×작업시간이다.",
              "- 현재 저장 점수의 AI 모델은 ECOD_training_frozen_v1이다. Isolation Forest 결과로 해석하지 않는다.",
              "- 일급 120,000원, 연간 180일은 비교 가정이다. 관측된 개인별 연간 근로일수가 아니다.",
              "- 모든 표의 지급액은 기상 발동일마다 약정에 부합하는 고용취소가 확인된다고 가정한 잠재 지급액이다. 보험료가 아니다.",
              "- 같은 관측소·날짜의 6개 작업군은 가상 비교 시나리오다. 실제 6건의 근로·취소 기록이 아니다.", "",
              markdown_table(["기간", "전체 관측소 일수", "분석 가능", "결측 제외", "제외율"],
                             [(q["period"], q["total_days"], q["complete_days"], q["missing_days"], f'{q["missing_rate"]:.2%}')
                              for q in quality if q["dimension"] == "overall"]), "",
              "모든 후보는 5개 세부 점수가 모두 존재하는 동일 표본으로 비교했다. 결측 제외가 무작위라고 가정할 수 없으며, 제외일을 정상·미발동으로 계산하지 않았다.", "",
              "## 기준 선정 방법", "",
              "1. R2 지급 시작점을 90점으로 고정한다. R1 시작점을 0.1점 간격으로 탐색해 학습기간의 OR 발동 빈도가 180일당 2회에 가장 가까운 값을 선택한다.",
              "2. R1과 R2 각각에서 시작점 이상인 학습 사례를 따로 모은다. 그중 상위 약 50%에 해당하는 점수를 60% 경계, 상위 약 15%에 해당하는 점수를 100% 경계로 정한다.",
              "3. 기준은 0.1점 단위다. 목표 횟수와 차이가 같으면 높은 기준을 선택한다. 동점·점수 집중 때문에 비율은 정확히 일치하지 않을 수 있다.",
              "4. 각 위험군의 100% 경계는 학습기간 실제 발동 사례가 있는 값으로 제한한다. 검증기간의 100% 발동을 보장하거나 이를 맞추려고 재조정하지 않는다.", "",
              "50%·15%는 부분 지급과 전액 지급을 나누기 위한 연구 가정이다. 실제 임금 손실률을 학습한 값이나 물리적 작업중단 기준은 아니다. 이 후보는 이전의 x×0.8/x×0.9 방식과 R1·R2를 함께 100점 쪽으로 올리던 방식을 대체한다.", "",
              "## 지급 기준", "", "각 셀은 30% / 60% / 100% 지급 시작점이다. 해당 단계의 R1 또는 R2 조건을 충족하면 그 단계에 해당하며, 최종 지급률은 충족 단계 중 가장 높은 값 하나다.", ""]
    for index in ("R1", "R2"):
        report += [f"### {index}", "", markdown_table(["작업군", "1안", "2안", "3안"],
                    [(LABELS[g], *(" / ".join(f"{x:.1f}" for x in rules[p][g][index]) for p in rules)) for g in GROUPS]), ""]
    report += ["시설 3개 작업군의 값이 같은 이유는 현재 가중치가 같기 때문이다. 실제 시설 작업의 위험이 같다고 검증된 것은 아니다. R2도 각 안 안에서는 작업군별 가중치가 같아 동일한 기준을 얻는다.", ""]
    report += ["### 기준 충족 시 100% 지급하는 비교안", "",
               "동일한 지급 시작점을 사용한다. R1≥R1의 첫 경계 또는 R2≥90이면 100%, 둘 다 미달이면 0%다. 차등형과 최초 발동일은 같고 지급액만 다르다.", "",
               "## 180일 환산 발동 횟수와 잠재 지급액", "",
               "환산 횟수=기상 발동일수÷분석 가능 일수×180. 잠재 지급액=각 단계의 환산 횟수×120,000원×지급률을 합산한 값이다. 횟수는 기상조건 충족 일수의 기대값이며 실제 개인의 지급 횟수가 아니다.", ""]
    for period, label in (("train", "학습기간"), ("validation", "2024~2025년 적용 결과")):
        report += [f"### {label}", "", markdown_table(
            ["작업군", "안", "30% 횟수", "60% 횟수", "100% 횟수", "총 발동", "차등형 잠재액", "전액형 잠재액"],
            [(LABELS[r["work_group_id"]], r["weight_profile"][-1] + "안", f'{r["stage_30_per_180"]:.3f}',
              f'{r["stage_60_per_180"]:.3f}', f'{r["stage_100_per_180"]:.3f}', f'{r["reference_180_events"]:.3f}',
              f'{r["reference_180_amount_krw"]:,.0f}원', f'{r["reference_180_events"] * DAILY_WAGE:,.0f}원')
             for r in summary if r["period"] == period and r["scheme"] == "graded"]), ""]
    report += ["### 6개 작업군을 각 30일씩 일하는 혼합 예시", "",
               "각 작업군에서 근로일의 계절·지역 분포가 분석 표본과 같다는 가정하에 6개 작업군의 환산 결과를 동일 가중 평균했다. 개인별 근로일정이 다르면 이 값도 달라진다.", "",
               markdown_table(["기간", "안", "총 발동", "차등형 잠재액", "전액형 잠재액"],
                              [(r["period"], r["weight_profile"][-1] + "안", f'{r["reference_180_events"]:.3f}회',
                                f'{r["graded_reference_180_amount_krw"]:,.0f}원', f'{r["full_reference_180_amount_krw"]:,.0f}원') for r in mixed]), "",
               "## 100% 경계의 실제 발동 여부", "",
               "1·2·3안의 R1·R2 개별 100% 경계 충족 일수다. 둘이 겹치면 최종 지급에서는 한 번만 센다.", "",
               markdown_table(["작업군", "안", "학습 R1", "학습 R2", "적용 R1", "적용 R2"],
                              [(LABELS[g], profile[-1] + "안", *(next(d["high_hits"] for d in diagnostics if d["weight_profile"] == profile and d["work_group_id"] == g and d["period"] == p and d["index"] == ix)
                                             for p, ix in (("train", "R1"), ("train", "R2"), ("validation", "R1"), ("validation", "R2")))) for profile in rules for g in GROUPS]), "",
               "2024~2025년 R2의 전액 경계 충족은 1안 0일, 2안 0일, 3안 4일이다(작업군별 관측소 일수). 1·2안의 100% 지급 사례는 모두 R1에서 발생한다. 적용기간 결과를 보고 경계를 재조정하지 않았다. 학습기간과 적용기간의 온열 상위 분포 차이는 Step 07에서 확인해야 한다.", "",
               "기상 점수가 낮아도 실제 하루 일급 전액을 잃을 수 있다. 이번 변경은 기존 R1 전액 경계의 학습 발동 0건 문제를 해결한 통계적 후보일 뿐, 차등 지급의 보상 적합성을 입증하지 않는다.", "",
               "## 계절별·지역별 발동 분포", "",
               "아래는 2024~2025년 1·2·3안 각각의 결과다. 각 작업군을 따로 평가한 뒤 6개 작업군의 발동률과 일평균 잠재 지급액을 동일 가중 평균했다. N은 실제 근로자 수가 아닌 해당 구간의 분석 가능 관측소 일수다.", "",
               "계절별 비율은 해당 계절 안에서의 비율이다. 계절마다 180일을 곱해 합산하지 않는다. 개인별 계절 근로일수가 있으면 각 계절의 일평균 값에 그 일수를 곱해 합산한다.", ""]
    for dimension, title in (("season", "계절별"), ("station", "지역별(관측소별)")):
        groups = defaultdict(list)
        for r in breakdown:
            if r["period"] == "validation" and r["scheme"] == "graded" and r["dimension"] == dimension:
                groups[r["weight_profile"], r["stratum"]].append(r)
        strata = {q["stratum"]: q for q in quality if q["period"] == "validation" and q["dimension"] == dimension}
        for profile in rules:
            rows = []
            for name, q in sorted(strata.items(), key=lambda kv: SEASONS.index(kv[0]) if dimension == "season" else kv[0]):
                items = groups.get((profile, name), [])
                n = q["complete_days"]
                display = config["stations"][name] if dimension == "station" else name
                if not n:
                    rows.append((display, 0, q["missing_days"], "분석 불가", "—", "—"))
                    continue
                assert len(items) == 6 and all(i["valid_days"] == n for i in items)
                rate = math.fsum(i["trigger_rate"] for i in items) / 6
                mean_pay = math.fsum(i["potential_per_workday_krw"] for i in items) / 6
                rows.append((display, n, q["missing_days"], f"{rate:.2%}", f"{mean_pay:,.0f}원", f"{rate * DAILY_WAGE:,.0f}원"))
            report += [f"### {title} — {profile[-1]}안", "", markdown_table([title, "N", "결측 제외", "발동률", "차등형 일평균 잠재액", "전액형 일평균 잠재액"], rows), ""]
    report += ["여름에 발동이 집중되므로 연중 기상 표본을 기준으로 한 ‘180일당 약 2회’는 개인별 연간 지급 횟수 보장이 아니다. 여름 근로 비중이 큰 가입자의 예상 발동 횟수는 달라질 수 있다. 지역별 값도 해당 관측소를 사용하는 경우의 기상 발동률이며 실제 현장 취소율은 아니다.", ""]
    report += ["## 지급 판정 규칙", "",
               "1. 가입한 작업일·작업시간·관측소·작업군·가중치 안·모델 버전·점수 산식 버전·지급표 버전을 계약에 고정한다. 이후 학습이나 기준 변경은 기존 계약에 소급하지 않는다.",
               "2. 약정상 보장 대상 고용취소가 확인되지 않으면 지급을 보류한다. 고용취소가 없다고 확인되면 위험점수와 관계없이 미지급이다.",
               "3. 취소가 확인되고 지정 관측소의 두 점수를 계산할 수 있으면 해당 계약의 지급표로 판정한다. 기준과 정확히 같은 점수는 충족에 포함한다.",
               "4. 차등형은 R1·R2와 여러 단계에서 충족한 지급률의 최댓값 하나만 적용한다. 예: R1 60%, R2 30%이면 최종 60%다. 전액형은 하나 이상의 시작 조건 충족 시 100%다.",
               "5. 두 점수 모두 시작 기준 미달이면 0%다. 기상 결측은 0점으로 대체하지 않고 판정을 보류한다. 본 후보는 한쪽 점수만 있어도 두 점수를 확보할 때까지 보류하는 정책이다.",
               "6. 지급액=계약 일급×최종 지급률이다. 일급 120,000원일 때 30%=36,000원, 60%=72,000원, 100%=120,000원이다. 원 미만은 사사오입한다.",
               "7. 서버는 계약·작업일에 대한 중복 청구를 확인하고 이미 지급한 건을 재지급하지 않는다. 제공한 계산 함수는 DB 중복 방지와 송금까지 구현하지 않는다.", "",
               "## 결과 파일", "",
               "- 지급 설정: ../../code/step06/payout_rules.json (연구용 후보, 자동 운영 승인 아님)",
               "- 산출 데이터: ../../data/gyeonggi_processed/step06/", "",
               markdown_table(["파일", "내용"], [("summary.csv", "학습/적용 기간별 18개 시나리오×두 지급 방식의 단계별 일수·환산 횟수·잠재액"),
                          ("mixed_summary.csv", "6개 작업군 동일 근로일수 혼합 예시"),
                          ("breakdown.csv", "각 안·작업군·지급 방식의 계절/관측소/연도/관측소×계절별 결과"),
                          ("data_quality.csv", "전체·계절·관측소·연도별 분석 가능/결측 제외 일수"),
                          ("hazard_diagnostics.csv", "각 지수의 학습/적용 최대값 및 단계별 누적 발동 일수"),
                          ("r1_full_examples.csv", "각 안·작업군별 R1 전액 경계에 가장 가까운 학습/적용 사례(존재할 때)"),
                          ("manifest.json", "입력 해시·모델·표본·방법·결과 검증 기록")]), "",
               "재현 진입점은 worker/code/step06/build_payout_rules.py다. 기존 Step 03·05 모듈을 재사용하므로 Python 3.10 이상이 필요하며, 이번에는 Python 3.14에서 실행했다. 원본 CSV·Step 05 결과·기존 가중치는 수정하지 않았다.", "",
               "## Step 07로 넘길 판단", "",
               "차등형과 전액형은 같은 시작 조건을 쓰므로 최초 발동 탐지 성능은 같다. 차등형의 잠재액 감소만으로 베이시스 리스크 감소를 주장하지 않는다. 실제 취소·임금 손실 또는 모델과 독립적인 위험 평가 자료로 누락 보상과 과잉 보상을 평가해야 한다.", ""]
    return "\n".join(report)


def render_saved_report(output=OUTPUT, rules_path=HERE / "payout_rules.json", doc_path=DOC):
    """Refresh presentation from existing results without recalibrating thresholds."""
    output, rules_path = Path(output), Path(rules_path)
    config = json.loads(rules_path.read_text(encoding="utf-8"))
    manifest = json.loads((output / "manifest.json").read_text(encoding="utf-8"))
    if manifest["rule_sha256"] != digest(rules_path):
        raise ValueError("Saved rules no longer match the computed result manifest")
    text_columns = {"period", "weight_profile", "work_group_id", "work_group_name", "scheme",
                    "dimension", "stratum", "station_name", "index"}

    def read_table(name):
        with (output / (name + ".csv")).open(encoding="utf-8-sig", newline="") as f:
            rows = []
            for row in csv.DictReader(f):
                typed = {}
                for key, value in row.items():
                    if key in text_columns:
                        typed[key] = value
                    elif value == "":
                        typed[key] = None
                    else:
                        number = float(value)
                        typed[key] = int(number) if number.is_integer() else number
                rows.append(typed)
            return rows

    report = make_report(config, *(read_table(n) for n in
                         ("summary", "mixed_summary", "breakdown", "data_quality", "hazard_diagnostics")))
    Path(doc_path).write_text(report, encoding="utf-8")
    return {"report": str(doc_path), "profiles": list(config["profiles"]), "rules_unchanged": True}


def build(source=SOURCE, weights_path=WEIGHTS, output=OUTPUT, rules_path=HERE / "payout_rules.json", doc_path=DOC):
    profiles = load_weights(weights_path)
    base, model, window, stations, ignored = load_base(source)
    if model[0] != "ECOD_training_frozen_v1" or window != ("08:00", "17:00") or len(stations) != 24:
        raise ValueError("This report is scoped to the current 24-station frozen-ECOD, 08:00-17:00 dataset")
    complete, quality_counts = [], defaultdict(Counter)
    for row in base:
        scores = parse_scores(row)
        valid = all(scores[k] is not None for k in COMPONENTS)
        dimensions = (("overall", "all"), ("season", season(row["work_date"])),
                      ("station", row["station_code"]), ("year", row["work_date"][:4]))
        for dimension, stratum in dimensions:
            q = quality_counts[row["period"], dimension, stratum]
            q["total_days"] += 1
            q["complete_days"] += valid
        if valid:
            complete.append((row, scores))
    quality = [{"period": p, "dimension": d, "stratum": s, "total_days": c["total_days"],
                "complete_days": c["complete_days"], "missing_days": c["total_days"] - c["complete_days"],
                "missing_rate": 1 - c["complete_days"] / c["total_days"]}
               for (p, d, s), c in sorted(quality_counts.items())]
    config = {"schema_version": 1, "rule_version": "step06_tail_candidates_v1", "status": "experimental",
              "production_approved": False, "primary_scheme": None,
              "calibration_period": ["2016-01-01", "2023-12-31"],
              "description_period": ["2024-01-01", "2025-12-31"],
              "algorithm": model[0], "comparison_model_id": model[1],
              "work_start": window[0], "work_end": window[1],
              "source_sha256": digest(source), "weights_sha256": digest(weights_path),
              "method": {"reference_workdays": REFERENCE_DAYS, "target_union_events": 2,
                         "r2_entry": 90, "threshold_step": 0.1,
                         "conditional_tail_at_60pct": 0.5, "conditional_tail_at_100pct": 0.15,
                         "fit_period_only": "train", "tie_break": "higher_threshold",
                         "require_nonempty_training_tail": True},
              "schemes": {"graded": {"rates": list(RATES), "combine": "max"},
                          "full": {"rate": 1, "threshold": "first_boundary_of_each_index", "combine": "or"}},
              "claim_policy": {"cancellation_required": True, "unconfirmed_cancellation": "pending",
                               "missing_either_index": "pending", "threshold_comparator": ">=",
                               "simultaneous_hazards": "highest_single_rate", "round_krw": "half_up",
                               "duplicate_claim_key": ["contract_id", "work_date"],
                               "pin_at_contract": ["station_code", "work_date", "work_start", "work_end", "work_group_id",
                                                   "weight_profile", "weights_sha256", "comparison_model_id", "component_score_version", "rule_version", "scheme", "daily_wage"]},
              "assumptions": {"illustrative_daily_wage_krw": DAILY_WAGE, "mixed_group_workdays_each": 30,
                              "all_weather_trigger_days_assumed_eligible_cancellations": True,
                              "actual_cancellation_or_wage_loss_labels_available": False},
              "stations": stations, "profiles": {}}
    summary, breakdown, diagnostics, examples = [], [], [], []
    checked = 0
    for profile, table in profiles.items():
        config["profiles"][profile] = {}
        for group, weight in table.items():
            scored = []
            for row, scores in complete:
                r1 = calculate_index(scores, "R1", weight["R1"])[0]
                r2 = calculate_index(scores, "R2", weight["R2"])[0]
                if profile == "plan1" and group == GROUPS[0]:
                    if (r1, r2) != (float(row["R1"]), float(row["R2"])):
                        raise ValueError("Saved base scores disagree with weights")
                scored.append((row, r1, r2))
            train = [(r1, r2) for row, r1, r2 in scored if row["period"] == "train"]
            rule = fit_rule(train)
            config["profiles"][profile][group] = rule
            counters = defaultdict(Counter)
            for row, r1, r2 in scored:
                p = row["period"]
                dimensions = (("overall", "all"), ("season", season(row["work_date"])),
                              ("station", row["station_code"]), ("year", row["work_date"][:4]),
                              ("station_season", row["station_code"] + ":" + season(row["work_date"])))
                rate = weather_rate(rule, r1, r2)
                full = weather_rate(rule, r1, r2, "full")
                if bool(rate) != bool(full):
                    raise AssertionError("Both schemes must trigger on the same days")
                for scheme, payout_rate in (("graded", rate), ("full", full)):
                    for d, s in dimensions:
                        c = counters[p, scheme, d, s]
                        c["n"] += 1
                        if payout_rate:
                            c["stage_" + str(round(payout_rate * 100))] += 1
                        c["r1_full_days"] += r1 >= rule["R1"][2] if scheme == "graded" else r1 >= rule["R1"][0]
                        c["r2_full_days"] += r2 >= rule["R2"][2] if scheme == "graded" else r2 >= rule["R2"][0]
                        c["both_full_days"] += (r1 >= rule["R1"][2] and r2 >= rule["R2"][2]) if scheme == "graded" else (r1 >= rule["R1"][0] and r2 >= rule["R2"][0])
                checked += 1
            for (p, scheme, d, s), counter in sorted(counters.items()):
                result = counter_row(counter, period=p, weight_profile=profile, work_group_id=group,
                                     work_group_name=LABELS[group], scheme=scheme)
                assert result["stage_100"] == result["r1_full_days"] + result["r2_full_days"] - result["both_full_days"]
                if d == "overall":
                    summary.append(result)
                else:
                    result.update(dimension=d, stratum=s, station_name=stations.get(s.split(":")[0], ""))
                    breakdown.append(result)
            for p in PERIODS:
                selected = [(row, r1, r2) for row, r1, r2 in scored if row["period"] == p]
                for index, name in ((1, "R1"), (2, "R2")):
                    values = [s[index] for s in selected]
                    counts = [sum(v >= t for v in values) for t in rule[name]]
                    if p == "train" and not counts[-1]:
                        raise AssertionError("Empty training full-payout tail")
                    diagnostics.append({"period": p, "weight_profile": profile, "work_group_id": group,
                                        "index": name, "maximum": max(values), "entry": rule[name][0],
                                        "middle": rule[name][1], "high": rule[name][2],
                                        "entry_hits": counts[0], "middle_hits": counts[1], "high_hits": counts[2]})
                candidates = [s for s in selected if s[1] >= rule["R1"][2]]
                if candidates:
                    row, r1, r2 = min(candidates, key=lambda s: (s[1], s[0]["station_code"], s[0]["work_date"]))
                    examples.append({"period": p, "weight_profile": profile, "work_group_id": group,
                                     "station_code": row["station_code"], "station_name": row["station_name"],
                                     "work_date": row["work_date"], "r1_full_threshold": rule["R1"][2],
                                     "R1": r1, "R2": r2, **{k: row[k] for k in COMPONENTS}})
    mixed = []
    for p in PERIODS:
        for profile in profiles:
            items = [s for s in summary if s["period"] == p and s["weight_profile"] == profile and s["scheme"] == "graded"]
            assert len(items) == 6
            events = math.fsum(s["reference_180_events"] for s in items) / 6
            mixed.append({"period": p, "weight_profile": profile, "reference_180_events": events,
                          "graded_reference_180_amount_krw": math.fsum(s["reference_180_amount_krw"] for s in items) / 6,
                          "full_reference_180_amount_krw": events * DAILY_WAGE})
    # Each disjoint partition must reconcile with its overall counts and payout.
    for s in summary:
        for d in ("season", "station", "year", "station_season"):
            pieces = [r for r in breakdown if all(r[k] == s[k] for k in ("period", "weight_profile", "work_group_id", "scheme")) and r["dimension"] == d]
            for k in ("valid_days", "stage_30", "stage_60", "stage_100", "trigger_days"):
                assert sum(r[k] for r in pieces) == s[k]
            assert math.isclose(math.fsum(r["potential_amount_total_krw"] for r in pieces), s["potential_amount_total_krw"], abs_tol=1e-6)
    output, rules_path, doc_path = Path(output), Path(rules_path), Path(doc_path)
    output.mkdir(parents=True, exist_ok=True)
    rules_path.parent.mkdir(parents=True, exist_ok=True)
    doc_path.parent.mkdir(parents=True, exist_ok=True)
    for name, rows in (("summary", summary), ("mixed_summary", mixed), ("breakdown", breakdown),
                       ("data_quality", quality), ("hazard_diagnostics", diagnostics), ("r1_full_examples", examples)):
        write_csv(output / (name + ".csv"), rows)
    rules_path.write_text(json.dumps(config, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    manifest = {"source": str(Path(source).resolve()), "source_sha256": config["source_sha256"],
                "weights_sha256": config["weights_sha256"], "rule_sha256": digest(rules_path),
                "model": model, "work_window": window, "base_rows": len(base), "complete_rows": len(complete),
                "ignored_scenario_rows_by_period": dict(ignored), "scenario_days_evaluated": checked,
                "all_partitions_reconciled": True, "same_entry_days_both_schemes": True,
                "fit_uses_train_only": True, "high_tail_training_nonempty_all_36_hazard_scenarios": True}
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    doc_path.write_text(make_report(config, summary, mixed, breakdown, quality, diagnostics), encoding="utf-8")
    return {"quality": [r for r in quality if r["dimension"] == "overall"], "mixed": mixed,
            "rules": str(rules_path), "report": str(doc_path), "scenario_days_evaluated": checked}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=SOURCE)
    parser.add_argument("--weights", type=Path, default=WEIGHTS)
    parser.add_argument("--output", type=Path, default=OUTPUT)
    parser.add_argument("--report-only", action="store_true", help="Refresh the report from existing verified results")
    parser.add_argument("--shared-reference", action="store_true", help="Build the versioned heat88/20-40-70 shared-score policy instead of fitting per-group frequencies")
    parser.add_argument("--shared-rules", type=Path, default=HERE / "shared_payout_rules.json")
    args = parser.parse_args()
    if args.shared_reference:
        if args.report_only:
            parser.error('--shared-reference and --report-only are separate workflows')
        from build_shared_payout_rules import shared_policy
        legacy_path = HERE / 'adopted_payout_rules.json'
        if args.shared_rules.resolve() in {legacy_path.resolve(),args.weights.resolve(),(HERE/'payout_rules.json').resolve()}:
            parser.error('Use a separate versioned shared-rule file; preserve historical evidence')
        config = shared_policy(json.loads(legacy_path.read_text(encoding='utf-8-sig')),
                               json.loads(args.weights.read_text(encoding='utf-8-sig')),
                               digest(legacy_path),digest(args.weights))
        args.shared_rules.write_text(json.dumps(config,ensure_ascii=False,indent=2),encoding='utf-8',newline='\n')
        result = {'rule_version':config['rule_version'],'shared_rules':str(args.shared_rules)}
    else:
        result = render_saved_report(args.output) if args.report_only else build(args.source, args.weights, args.output)
    print(json.dumps(result, ensure_ascii=False, indent=2))
