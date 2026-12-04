"""Verify proposed RabbitMQ messages and selected-index math, NOT a live worker.

Calls only the selected ECOD scorer and cross-checks current predict_records.
Broker/DB/idempotency not tested.
"""
import csv
from datetime import datetime, timedelta, timezone
from decimal import Decimal, ROUND_HALF_UP
import hashlib
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory

import jsonschema
import numpy as np

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]
sys.path.insert(0, str(REPO / "worker/code/pipeline"))
from run_weather_pipeline import normalize, load_points, prepare_features, resources
from ecod_inference import score as ecod_score
from score_ecod_weather import predict_records
from common import weighted, digest
from step03.weather_component_scores import apparent_temperature, heat_intensity

SCHEMA_VERSION = "weather-assessment.amqp.v1"
DECISION_VERSION = "reason_selected_index_20_40_70_v1"
CASES = ["r1-calculated", "r2-calculated", "r2-pending", "r2-missing", "r2-below-threshold"]


def write_csv(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def replay(request):
    """Documentation reference only; consumer/business validation is separate work."""
    target = request["target_index"]
    expected = {"RAIN_WIND": "R1", "HEAT": "R2"}.get(request["cancellation_reason"])
    if target != expected:
        raise ValueError("TARGET_INDEX_MISMATCH")
    loaded = resources()  # Load immutable references; never fit on requests.
    reference = request["model_reference"]
    assert reference["decision_policy_version"] == DECISION_VERSION
    assert reference["threshold_reference_version"] == loaded["policy"]["rule_version"]
    assert reference["model_manifest_sha256"] == loaded["model_manifest_sha256"]
    assert reference["weights_sha256"] == loaded["policy"]["weights_sha256"]
    work = request["work"]
    day = datetime.fromisoformat(work["work_date"]).date()
    kst = timezone(timedelta(hours=9))
    if target == "R1":
        rows = []
        for obs in request["observations"]:
            stamp = datetime.fromisoformat(obs["observed_at"].replace("Z", "+00:00")).astimezone(kst)
            # Required CSV columns are blank, not invented temperature/humidity.
            rows.append({"station_code": request["station_code"], "날짜": stamp.strftime("%Y-%m-%d %H:%M"),
                "기온( ℃ )": None, "습도( % )": None,
                "풍속( m/s )": obs["wind_speed_mps"], "강수량( mm )": obs["rainfall_cumulative_mm"]})
        daily = {(r["station_code"], r["observation_date"]):
                 dict(value=r["daily_rain_mm"], status=r["data_status"].lower(), queries=r["source_reference"])
                 for r in request["official_daily_rainfall"]}
        with TemporaryDirectory(prefix="amqp_r1_reference_") as folder:
            root = Path(folder)
            write_csv(root / "raw.csv", rows)
            normalize([root / "raw.csv"], root / "normal.csv", "rda", {request["station_code"]})
            points = load_points(root / "normal.csv", request["station_code"], "rda", daily)
            f = prepare_features(points, request["station_code"], day, loaded, daily)
        components = dict(S_R=f["S_R"], S_W=f["S_W"], AI1=None)
        model_name = "AI1"
        model_features = {k: f[k] for k in loaded["models"][model_name]["columns"]}
        missing = [k for k, v in model_features.items() if v is None]
        missing += [k for k in ["S_R", "S_W"] if components[k] is None]
        if not f["AI1_model_eligible"] and not missing:
            missing.append(f["AI1_hold_reason"] or "AI1_input_quality_hold")
        quality = dict(work_expected_intervals=54, work_rain_valid_intervals=f["work_rain_interval_count"],
            work_wind_valid_intervals=f["work_wind_interval_count"], prior_expected_intervals=144,
            prior_rain_valid_intervals=f["prior_rain_interval_count"], prior_rain_source=f.get("prior_rain_source", "unavailable"))
    else:
        # No rain/wind features, Step03 rain scoring, or AI1 inference in this branch.
        lookup = {datetime.fromisoformat(o["observed_at"].replace("Z", "+00:00")).astimezone(kst): o
                  for o in request["observations"]}
        start = datetime.combine(day, datetime.min.time(), tzinfo=kst) + timedelta(hours=8)
        shift = [lookup.get(start + (i + 1) * timedelta(minutes=10), {}) for i in range(54)]
        temperatures = [o["temperature_c"] for o in shift if o.get("temperature_c") is not None]
        humidity = [o["humidity_pct"] for o in shift if o.get("humidity_pct") is not None]
        heat = [apparent_temperature(o["temperature_c"], o["humidity_pct"]) for o in shift
                if o.get("temperature_c") is not None and o.get("humidity_pct") is not None]
        maximum = max(heat, default=None)
        duration = 10 * sum(v >= 31 for v in heat) if len(heat) == 54 else None
        sh = 100.0 if maximum is not None and maximum >= 38 else (
            round(100 * (.6 * heat_intensity(maximum) + .4 * min(duration / (540 * .75), 1)), 6)
            if len(heat) == 54 else None)
        components = dict(S_H=sh, AI2=None)
        model_name = "AI2"
        model_features = dict(work_max_temperature_c=max(temperatures) if len(temperatures) == 54 else None,
            work_mean_humidity_pct=sum(humidity) / 54 if len(humidity) == 54 else None,
            work_heat_minutes_ge31=duration)
        missing = [k for k, v in model_features.items() if v is None]
        if sh is None:
            missing.append("S_H")
        quality = dict(work_expected_intervals=54, work_temperature_valid_intervals=len(temperatures),
            work_humidity_valid_intervals=len(humidity), work_heat_valid_intervals=len(heat))
    calls = []
    if not missing:
        model = loaded["models"][model_name]
        matrix = np.asarray([[model_features[k] for k in model["columns"]]], dtype=float)
        components[model_name] = float(ecod_score(matrix, model)[0])
        calls.append(model_name)
    inputs = {("S_" + k if k.startswith("AI") else k): v for k, v in components.items()}
    weights = loaded["weights"][work["work_group_id"]][target]
    result_score = weighted(inputs, weights) if not missing else None
    cuts = loaded["policy"]["work_groups"][work["work_group_id"]][target]
    grade = None if result_score is None else sum(result_score >= c for c in cuts)
    rate = None if grade is None else [0, .2, .4, .7][grade]
    potential = None if rate is None else int((Decimal(str(request["benefit_basis"]["amount_krw"])) * Decimal(str(rate))).quantize(Decimal("1"), rounding=ROUND_HALF_UP))
    confirmed = request["cancellation_confirmed"]
    pending = []
    if confirmed is None:
        claim = dict(status="PENDING", reason="cancellation_unconfirmed", rate=None, amount_krw=None)
        pending.append("cancellation_unconfirmed")
    elif confirmed is False:
        claim = dict(status="NOT_PAYABLE", reason="no_cancellation", rate=0., amount_krw=0)
    elif result_score is None:
        claim = dict(status="PENDING", reason="missing_weather", rate=None, amount_krw=None)
    else:
        claim = dict(status="PAYABLE" if rate else "NOT_PAYABLE", reason="conditions_met" if rate else "weather_below_threshold", rate=rate, amount_krw=potential)
    if claim["status"] == "PENDING" and result_score is None:
        pending.append("missing_weather")
    claim["pending_reasons"] = pending
    quality["missing_features"] = sorted(set(missing))
    shared_features = dict(f) if target == 'R1' else dict(model_features, S_H=sh, AI2_model_eligible=not missing)
    shared_features.update(station_code=request['station_code'],work_date=day.isoformat(),work_start='08:00',work_end='17:00')
    shared = predict_records([shared_features], work['work_group_id'],
        request['benefit_basis']['amount_krw'], confirmed, loaded,
        cancellation_reason=request['cancellation_reason'])[0]
    assert shared['R2' if target == 'R1' else 'R1'] is None
    assert shared[target] == result_score
    assert shared['potential_weather_rate'] == rate
    assert shared['claim_amount_krw'] == claim['amount_krw']
    assert shared['claim_status'] == claim['status'].lower()
    return dict(score=result_score, stage=grade, payout_rate=rate, potential_amount_krw=potential,
                component_scores=components, claim_calculation=claim, data_quality=quality), calls


def validate_all():
    schema = json.loads((HERE / "weather-assessment.messages.schema.json").read_text(encoding="utf-8"))
    for definition in schema["$defs"].values():
        jsonschema.Draft202012Validator.check_schema(definition)
    def validate(name, value):
        root = {"$ref": "#/$defs/" + name, "$defs": schema["$defs"]}
        jsonschema.Draft202012Validator(root, format_checker=jsonschema.FormatChecker()).validate(value)
    results = []
    for name in CASES:
        path = HERE / "examples" / ("request." + name + ".json")
        raw = path.read_bytes()
        request = json.loads(raw)
        response = json.loads(path.with_name("response." + name + ".json").read_text(encoding="utf-8"))
        validate("Request", request)
        validate("Result", response)
        expected, calls = replay(request)
        for key, value in expected.items():
            assert response[key] == value, (name, key)
        assert response["status"] == ("CALCULATED" if expected["score"] is not None else "WAITING_FOR_DATA")
        assert response["audit"]["request_payload_sha256"] == hashlib.sha256(raw).hexdigest()
        assert response["model_reference"] == request["model_reference"]
        assert response["audit"]["threshold_reference_sha256"] == digest(REPO / "worker/code/step06/shared_payout_rules.json")
        assert calls == ([] if response["score"] is None else ["AI1" if request["target_index"] == "R1" else "AI2"])
        assert set(response["component_scores"]) == ({"S_R", "S_W", "AI1"} if request["target_index"] == "R1" else {"S_H", "AI2"})
        results.append(dict(scenario=name, observations=len(request["observations"]), target_index=request["target_index"],
            status=response["status"], claim_status=response["claim_calculation"]["status"], ecod_scorers_called=calls))
    # Explicit mismatches and irrelevant hazard fields must not quietly fall back.
    bad = json.loads((HERE / "examples/request.r2-calculated.json").read_text(encoding="utf-8"))
    bad["target_index"] = "R1"
    try:
        replay(bad)
        raise AssertionError("target mismatch accepted")
    except ValueError as exc:
        assert str(exc) == "TARGET_INDEX_MISMATCH"
    bad["target_index"] = "R2"
    bad["observations"][0]["wind_speed_mps"] = 99
    try:
        validate("Request", bad)
        raise AssertionError("irrelevant R1 input accepted")
    except jsonschema.ValidationError:
        pass
    props = json.loads((HERE / "examples/amqp-properties.r2.json").read_text(encoding="utf-8"))
    for name in ["request", "result"]:
        envelope = props[name]
        body = json.loads((HERE / "examples" / envelope["body_file"]).read_text(encoding="utf-8"))
        assert envelope["correlation_id"] == body["request_id"]
        assert envelope["headers"]["target_index"] == body["target_index"]
        assert envelope["delivery_mode"] == 2
    topology = json.loads((HERE / "rabbitmq-contract.json").read_text(encoding="utf-8"))
    assert len({q["name"] for q in topology["queues"]}) == 8
    assert topology["retry"]["max_attempts"] == 3
    return dict(status="passed", transport="RabbitMQ/AMQP 0-9-1", decision_policy_version=DECISION_VERSION,
        component_schemas_checked=len(schema["$defs"]), scenarios=results, rejected_mismatch=True,
        rejected_irrelevant_hazard_input=True, amqp_envelope_checked=True, broker_integration_tested=False,
        shared_selected_pipeline_checked=True,
        scope="Message schema, selected-index reference and shared pipeline calculations; no HTTP/consumer/publisher/DB implementation.")


if __name__ == "__main__":
    print(json.dumps(validate_all(), indent=2))
