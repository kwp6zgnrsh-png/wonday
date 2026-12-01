"""Validate the proposed API examples against schemas and the real file pipeline.

This is a documentation verification tool, NOT an HTTP handler. Authentication,
business mapping, source selection and idempotency must be implemented separately.
"""
import csv
from datetime import datetime, timezone, timedelta
import hashlib
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory

import jsonschema

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]
sys.path.insert(0, str(REPO / "worker/code/pipeline"))
from run_weather_pipeline import read, run


def write_csv(path, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def replay(request):
    """Replay valid documentation examples only; do not expose this as an API."""
    work = request["work"]
    kst = timezone(timedelta(hours=9))
    field_map = {"기온( ℃ )": "temperature_c", "습도( % )": "humidity_pct",
                 "풍속( m/s )": "wind_speed_mps", "강수량( mm )": "rainfall_cumulative_mm"}
    weather = []
    for obs in request["observations"]:
        # Validate offset handling: Z and +09:00 must refer to the same instant.
        stamp = datetime.fromisoformat(obs["observed_at"].replace("Z", "+00:00")).astimezone(kst)
        weather.append(dict(station_code=request["station_code"], 날짜=stamp.strftime("%Y-%m-%d %H:%M"),
                            **{dest: obs[source] for dest, source in field_map.items()}))
    with TemporaryDirectory(prefix="api_contract_replay_") as folder:
        root = Path(folder)
        write_csv(root / "weather.csv", weather)
        write_csv(root / "schedule.csv", [dict(contract_id=str(request["contract_id"]),
            station_code=request["station_code"], work_date=work["work_date"],
            work_group=work["work_group_id"], daily_wage=request["benefit_basis"]["amount_krw"],
            cancellation_confirmed=("unknown" if request["cancellation_confirmed"] is None
                                    else str(request["cancellation_confirmed"]).lower()))])
        official = None
        if request["official_daily_rainfall"]:
            official = root / "daily.csv"
            write_csv(official, [{key: (row[key].lower() if key == "data_status" else row[key])
                for key in ["station_code", "observation_date", "daily_rain_mm", "data_status"]}
                for row in request["official_daily_rainfall"]])
        run([root / "weather.csv"], root / "schedule.csv", root / "result", official_daily=official)
        return (read(root / "result/predictions.csv")[0],
                read(root / "result/weather_features.csv")[0])


def assert_calculation(request, response, raw_bytes):
    pred, features = replay(request)
    for hazard in ["R1", "R2"]:
        expected = None if pred[hazard] == "" else float(pred[hazard])
        assert response["indices"][hazard]["score"] == expected, hazard
        cuts = [61.1, 66.4, 73] if hazard == "R1" else [88, 93.3, 98.7]
        grade = None if expected is None else sum(expected >= cutoff for cutoff in cuts)
        assert response["indices"][hazard]["stage"] == grade
        assert response["indices"][hazard]["payout_rate"] == (None if grade is None else [0, .2, .4, .7][grade])
    for key, source in [("AI1", "S_AI1"), ("AI2", "S_AI2"), ("S_R", "S_R"), ("S_W", "S_W"), ("S_H", "S_H")]:
        value = None if pred[source] == "" else float(pred[source])
        assert response["component_scores"][key] == value, key
    claim = response["claim_calculation"]
    assert claim["status"] == pred["claim_status"].upper()
    assert claim["reason"] == pred["claim_reason"]
    assert claim["amount_krw"] == (None if pred["claim_amount_krw"] == "" else int(pred["claim_amount_krw"]))
    assert claim["rate"] == (None if pred["claim_rate"] == "" else float(pred["claim_rate"]))
    weather = response["weather_payout"]
    assert weather["rate"] == (None if pred["potential_weather_rate"] == "" else float(pred["potential_weather_rate"]))
    assert weather["potential_amount_krw"] == (None if pred["potential_weather_amount_krw"] == "" else int(pred["potential_weather_amount_krw"]))
    assert response["audit"]["request_payload_sha256"] == hashlib.sha256(raw_bytes).hexdigest()
    assert response["model_reference"] == request["model_reference"]
    assert response["benefit_basis"] == request["benefit_basis"]
    source = (REPO / "worker/code/pipeline/run_weather_pipeline.py").read_bytes().replace(b"\r\n", b"\n")
    assert response["audit"]["pipeline_code_sha256"] == hashlib.sha256(source).hexdigest()
    return len(request["observations"])


def main():
    spec = json.loads((HERE / "weather-assessment.openapi.json").read_text(encoding="utf-8"))
    for name in spec["components"]["schemas"]:
        jsonschema.Draft202012Validator.check_schema(spec["components"]["schemas"][name])
    def validate(name, value):
        schema = {"$ref": "#/components/schemas/" + name, "components": spec["components"]}
        jsonschema.Draft202012Validator(schema, format_checker=jsonschema.FormatChecker()).validate(value)
    results = []
    for scenario in ["calculated", "pending", "partial"]:
        path = HERE / "examples" / ("request." + scenario + ".json")
        raw = path.read_bytes()
        request = json.loads(raw)
        response = json.loads(path.with_name("response." + scenario + ".json").read_text(encoding="utf-8"))
        validate("AssessmentRequest", request)
        validate("AssessmentResponse", response)
        n = assert_calculation(request, response, raw)
        results.append(dict(scenario=scenario, observations=n, status=response["status"],
                            claim_status=response["claim_calculation"]["status"]))
    print(json.dumps(dict(status="passed", component_schemas_checked=len(spec["components"]["schemas"]),
        examples=results, note="Schema and file-pipeline replay; no HTTP endpoint invoked."), indent=2))


if __name__ == "__main__":
    main()
